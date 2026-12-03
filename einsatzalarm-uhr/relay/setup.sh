#!/usr/bin/env bash
# Installiert den Vermittlungsdienst auf einem Ubuntu-Server (z. B. Oracle Cloud "Always Free").
#
# Vorher in das Home-Verzeichnis hochladen:
#   ~/service-account.json   (Firebase -> Projekteinstellungen -> Dienstkonten -> Neuen privaten Schlüssel generieren)
#   ~/google-services.json   (Firebase -> Projekteinstellungen -> Meine Apps -> Android-App)
#
# Aufruf:  bash setup.sh
set -euo pipefail

INSTALL_DIR=/opt/einsatzalarm-relay
SERVICE_USER=einsatzalarm
SRC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SA_FILE="${SA_FILE:-$HOME/service-account.json}"
GS_FILE="${GS_FILE:-$HOME/google-services.json}"

say()  { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }
fail() { printf '\n\033[1;31mFEHLER: %s\033[0m\n' "$*" >&2; exit 1; }

# Prüft eine hochgeladene JSON-Datei. Fehlt sie, ist das nur ok, wenn sie schon installiert ist.
check_json() {
  local file="$1" installed="$INSTALL_DIR/$2"
  if [ -f "$file" ]; then
    python3 -c 'import json,sys; json.load(open(sys.argv[1]))' "$file" 2>/dev/null || fail "$file ist keine gültige JSON-Datei."
  elif ! sudo test -f "$installed"; then
    fail "$file nicht gefunden. Bitte zuerst hochladen (siehe Anleitung)."
  fi
}
check_json "$SA_FILE" service-account.json
check_json "$GS_FILE" google-services.json

say "Installiere Systempakete"
sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq python3-venv python3-pip >/dev/null
sudo timedatectl set-timezone Europe/Berlin 2>/dev/null || true

say "Lege Benutzer und Ordner an"
id "$SERVICE_USER" >/dev/null 2>&1 || sudo useradd --system --home "$INSTALL_DIR" --shell /usr/sbin/nologin "$SERVICE_USER"
sudo mkdir -p "$INSTALL_DIR"
sudo cp "$SRC_DIR/divera_relay.py" "$SRC_DIR/requirements.txt" "$SRC_DIR/relay.env.example" "$INSTALL_DIR/"
[ -f "$SA_FILE" ] && sudo install -m 600 "$SA_FILE" "$INSTALL_DIR/service-account.json"
[ -f "$GS_FILE" ] && sudo install -m 600 "$GS_FILE" "$INSTALL_DIR/google-services.json"

say "Installiere Python-Bibliotheken"
sudo python3 -m venv "$INSTALL_DIR/venv"
sudo "$INSTALL_DIR/venv/bin/pip" install -q --upgrade pip
sudo "$INSTALL_DIR/venv/bin/pip" install -q -r "$INSTALL_DIR/requirements.txt"

if sudo test -f "$INSTALL_DIR/relay.env" && sudo grep -q '^DIVERA_ACCESSKEY=.\+' "$INSTALL_DIR/relay.env"; then
  say "relay.env existiert bereits – Accesskey wird beibehalten"
else
  say "DIVERA-Accesskey eingeben"
  echo "Den persönlichen Accesskey findest du in der DIVERA-Weboberfläche in deinen Profil-Einstellungen."
  echo "(Die Eingabe wird nicht angezeigt. Mit der rechten Maustaste einfügen, dann Enter.)"
  read -rsp "Accesskey: " ACCESSKEY; echo
  ACCESSKEY="$(printf '%s' "$ACCESSKEY" | tr -d '[:space:]')"
  [ -n "$ACCESSKEY" ] || fail "Kein Accesskey eingegeben."
  sed "s|^DIVERA_ACCESSKEY=.*|DIVERA_ACCESSKEY=$ACCESSKEY|" "$SRC_DIR/relay.env.example" | sudo tee "$INSTALL_DIR/relay.env" >/dev/null
fi

sudo chown -R "$SERVICE_USER:$SERVICE_USER" "$INSTALL_DIR"
sudo chmod 600 "$INSTALL_DIR/relay.env" "$INSTALL_DIR/service-account.json" "$INSTALL_DIR/google-services.json"

say "Richte Systemdienst ein"
sudo tee /etc/systemd/system/einsatzalarm-relay.service >/dev/null <<EOF
[Unit]
Description=Einsatzalarm Vermittlungsdienst (DIVERA -> Uhr)
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=$SERVICE_USER
WorkingDirectory=$INSTALL_DIR
ExecStart=$INSTALL_DIR/venv/bin/python $INSTALL_DIR/divera_relay.py
Restart=always
RestartSec=5
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
ReadWritePaths=$INSTALL_DIR
PrivateTmp=true

[Install]
WantedBy=multi-user.target
EOF

sudo tee /usr/local/bin/einsatzalarm >/dev/null <<EOF
#!/usr/bin/env bash
# Hilfsbefehl für den Vermittlungsdienst
PY="sudo -u $SERVICE_USER $INSTALL_DIR/venv/bin/python $INSTALL_DIR/divera_relay.py"
case "\${1:-}" in
  pruefen|check)   \$PY --check ;;
  test)            \$PY --test ;;
  uhr|watch-setup) sudo -u $SERVICE_USER $INSTALL_DIR/venv/bin/python $INSTALL_DIR/divera_relay.py --watch-setup ;;
  log)             sudo journalctl -u einsatzalarm-relay -n 100 --no-pager -o cat ;;
  live)            sudo journalctl -u einsatzalarm-relay -f -o cat ;;
  status)          systemctl status einsatzalarm-relay --no-pager ;;
  neustart|restart) sudo systemctl restart einsatzalarm-relay && echo "Neu gestartet." ;;
  *) echo "Befehle: einsatzalarm pruefen | test | uhr | log | live | status | neustart" ;;
esac
EOF
sudo chmod 755 /usr/local/bin/einsatzalarm

sudo systemctl daemon-reload
sudo systemctl enable --now einsatzalarm-relay >/dev/null
sudo systemctl restart einsatzalarm-relay

say "Prüfe Einstellungen"
einsatzalarm pruefen || true

say "Fertig!"
cat <<'EOF'
Der Vermittlungsdienst läuft jetzt dauerhaft und startet nach einem Neustart automatisch.

Nützliche Befehle:
  einsatzalarm pruefen    Einstellungen prüfen
  einsatzalarm test       Probealarm an die Uhr schicken
  einsatzalarm uhr        Befehle zum Einrichten der Uhr anzeigen
  einsatzalarm log        letzte Meldungen anzeigen
  einsatzalarm neustart   Dienst neu starten

Jetzt in der Anleitung mit "Uhr-App installieren" weitermachen.
Die Befehle für die Uhr bekommst du mit:  einsatzalarm uhr
EOF

# Hochgeladene Kopien im Home-Verzeichnis entfernen (liegen jetzt geschützt in /opt)
rm -f "$SA_FILE"
