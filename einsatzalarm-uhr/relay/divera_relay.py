#!/usr/bin/env python3
"""Vermittlungsdienst: DIVERA 24/7 -> Firebase Cloud Messaging -> Uhr-App.

Der Dienst
  * hält eine Echtzeit-Verbindung (WebSocket) zu DIVERA und wird bei neuen
    Alarmen sofort benachrichtigt,
  * fragt zusätzlich regelmäßig nach (Sicherheitsnetz, falls die
    Echtzeit-Verbindung gerade getrennt ist),
  * schickt jeden neuen Alarm als Push-Nachricht mit hoher Priorität an die Uhr,
  * schickt regelmäßig ein "Lebenszeichen", damit die Uhr merkt, wenn der
    Dienst ausgefallen ist.

Konfiguration über die Datei ``relay.env`` (siehe ``relay.env.example``).

Befehle:
  divera_relay.py              Dienst starten (läuft dauerhaft)
  divera_relay.py --check      Einstellungen prüfen (DIVERA + Firebase)
  divera_relay.py --test       Probealarm an die Uhr schicken
  divera_relay.py --watch-setup
                               ADB-Befehle zum Einrichten der Uhr ausgeben
"""

from __future__ import annotations

import argparse
import asyncio
import hashlib
import json
import logging
import os
import shlex
import signal
import sys
import time
from pathlib import Path
from typing import Any

import httpx

DIVERA_API = "https://app.divera247.com/api"
DIVERA_WS = "wss://ws.divera247.com/ws"
FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
APP_PACKAGE = "de.einsatzalarm.uhr"
USER_AGENT = "einsatzalarm-uhr-relay/1.0"

# Größenbegrenzung: eine FCM-Datennachricht darf max. 4 KB groß sein.
MAX_TEXT_LEN = 1200
MAX_OPTIONS = 6

log = logging.getLogger("relay")


# --------------------------------------------------------------------------
# Konfiguration
# --------------------------------------------------------------------------

def load_env_file(path: Path) -> None:
    """Liest einfache KEY=VALUE-Zeilen und setzt sie als Umgebungsvariablen.

    Bereits gesetzte Umgebungsvariablen (z. B. von systemd) haben Vorrang.
    """
    if not path.is_file():
        return
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        key = key.strip()
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        os.environ.setdefault(key, value)


class Settings:
    def __init__(self, base_dir: Path) -> None:
        def path_setting(name: str, default: str) -> Path:
            p = Path(os.environ.get(name, default)).expanduser()
            return p if p.is_absolute() else base_dir / p

        self.access_key = os.environ.get("DIVERA_ACCESSKEY", "").strip()
        self.service_account = path_setting("FIREBASE_SERVICE_ACCOUNT", "service-account.json")
        self.google_services = path_setting("GOOGLE_SERVICES_JSON", "google-services.json")
        self.state_file = path_setting("STATE_FILE", "state.json")
        self.poll_interval = int(os.environ.get("POLL_INTERVAL", "10"))
        self.poll_interval_ws = int(os.environ.get("POLL_INTERVAL_WS", "30"))
        self.heartbeat_minutes = int(os.environ.get("HEARTBEAT_MINUTES", "30"))
        self.max_alarm_age_minutes = int(os.environ.get("MAX_ALARM_AGE_MINUTES", "30"))
        self.only_addressed = os.environ.get("ONLY_ADDRESSED", "1").strip() not in ("0", "false", "no", "nein")
        self.use_websocket = os.environ.get("USE_WEBSOCKET", "1").strip() not in ("0", "false", "no", "nein")

    def validate(self) -> list[str]:
        problems = []
        if not self.access_key:
            problems.append("DIVERA_ACCESSKEY fehlt in relay.env")
        if not self.service_account.is_file():
            problems.append(f"Firebase-Dienstkonto-Datei nicht gefunden: {self.service_account}")
        return problems


def topic_for(access_key: str) -> str:
    """Push-Thema, das Uhr und Dienst beide aus dem Accesskey ableiten.

    Muss exakt zu ``Config.topicFor`` in der Uhr-App passen.
    """
    digest = hashlib.sha256(access_key.strip().encode("utf-8")).hexdigest()
    return "alarm_" + digest[:32]


# --------------------------------------------------------------------------
# DIVERA
# --------------------------------------------------------------------------

class DiveraError(RuntimeError):
    pass


class Divera:
    def __init__(self, access_key: str) -> None:
        self.access_key = access_key
        self.http = httpx.AsyncClient(timeout=20, headers={"User-Agent": USER_AGENT})

    async def close(self) -> None:
        await self.http.aclose()

    async def _get(self, path: str) -> dict[str, Any]:
        try:
            r = await self.http.get(f"{DIVERA_API}/{path}", params={"accesskey": self.access_key})
        except httpx.HTTPError as exc:
            raise DiveraError(f"DIVERA nicht erreichbar ({exc.__class__.__name__})") from exc
        if r.status_code in (401, 403):
            raise DiveraError(f"DIVERA lehnt den Accesskey ab (HTTP {r.status_code})")
        if r.status_code >= 400:
            raise DiveraError(f"DIVERA antwortet mit HTTP {r.status_code}")
        try:
            data = r.json()
        except ValueError as exc:
            raise DiveraError("DIVERA hat keine gültige Antwort geschickt") from exc
        if not data.get("success", False):
            raise DiveraError(f"DIVERA meldet einen Fehler: {str(data.get('errors') or data)[:200]}")
        return data

    async def alarms(self) -> dict[str, dict[str, Any]]:
        """Alle nicht archivierten Alarme, die der Benutzer sehen darf."""
        data = (await self._get("v2/alarms")).get("data") or {}
        items = data.get("items") or {}
        if isinstance(items, list):  # DIVERA liefert [] statt {} wenn leer
            items = {str(a.get("id")): a for a in items if isinstance(a, dict)}
        return {str(k): v for k, v in items.items() if isinstance(v, dict)}

    async def pull_all(self) -> dict[str, Any]:
        return await self._get("v2/pull/all")

    async def jwt(self) -> str:
        data = (await self._get("v2/auth/jwt")).get("data") or {}
        token = data.get("jwt")
        if not isinstance(token, str) or not token:
            raise DiveraError("DIVERA hat kein Token für die Echtzeit-Verbindung geliefert")
        return token


def extract_status_options(pull: dict[str, Any]) -> list[dict[str, Any]]:
    """Rückmelde-Optionen ("Komme", "Komme nicht", ...) der Einheit."""
    cluster = (pull.get("data") or {}).get("cluster") or {}
    status = cluster.get("status") or {}
    if isinstance(status, list):
        status = {str(s.get("id")): s for s in status if isinstance(s, dict)}
    status = {str(k): v for k, v in status.items() if isinstance(v, dict)}

    order = list(cluster.get("statussorting_alarm") or [])
    if not order:
        order = [v.get("id") or k for k, v in status.items() if v.get("show_on_alarm")]
    if not order:
        order = list(cluster.get("statussorting") or [])

    options = []
    for sid in order:
        s = status.get(str(sid))
        if not s or s.get("hidden"):
            continue
        try:
            sid_int = int(sid)
        except (TypeError, ValueError):
            continue
        options.append({
            "id": sid_int,
            "n": str(s.get("name") or f"Status {sid}")[:30],
            "c": str(s.get("color_hex") or ""),
        })
    return options[:MAX_OPTIONS]


def alarm_timestamp(alarm: dict[str, Any]) -> int:
    for key in ("date", "ts_create", "ts_update"):
        value = alarm.get(key)
        try:
            if value:
                return int(value)
        except (TypeError, ValueError):
            continue
    return 0


def is_relevant(alarm: dict[str, Any], now: float, max_age_s: int, only_addressed: bool) -> bool:
    if alarm.get("deleted") or alarm.get("closed") or alarm.get("hidden"):
        return False
    if only_addressed and alarm.get("ucr_self_addressed") is False:
        return False
    ts = alarm_timestamp(alarm)
    if ts and now - ts > max_age_s:
        return False
    return True


def build_alarm_message(alarm: dict[str, Any], options: list[dict[str, Any]], test: bool = False) -> dict[str, str]:
    """Baut die Push-Daten (nur Strings, max. 4 KB)."""
    text = str(alarm.get("text") or "")
    if len(text) > MAX_TEXT_LEN:
        text = text[: MAX_TEXT_LEN - 1] + "…"
    answerable = alarm.get("answerable")
    msg = {
        "type": "alarm",
        "id": str(alarm.get("id") or ""),
        "title": str(alarm.get("title") or "Alarm")[:200],
        "text": text,
        "address": str(alarm.get("address") or "")[:300],
        "date": str(alarm_timestamp(alarm) or int(time.time())),
        "priority": "1" if alarm.get("priority") else "0",
        "answerable": "0" if answerable is False else "1",
        "self_status": str(alarm.get("ucr_self_status_id") or ""),
        "options": json.dumps(options, ensure_ascii=False, separators=(",", ":")),
        "test": "1" if test else "0",
    }
    # Sicherheitshalber kürzen, falls die Nachricht zu groß wird.
    while len(json.dumps(msg, ensure_ascii=False).encode("utf-8")) > 3800 and len(msg["text"]) > 50:
        msg["text"] = msg["text"][: len(msg["text"]) // 2] + "…"
    return msg


# --------------------------------------------------------------------------
# Firebase Cloud Messaging
# --------------------------------------------------------------------------

class FcmSender:
    def __init__(self, service_account_file: Path) -> None:
        from google.oauth2 import service_account  # erst hier importieren: schnellere --help-Ausgabe

        self.credentials = service_account.Credentials.from_service_account_file(
            str(service_account_file), scopes=[FCM_SCOPE]
        )
        self.project_id = self.credentials.project_id
        self.http = httpx.AsyncClient(timeout=20, headers={"User-Agent": USER_AGENT})
        self._lock = asyncio.Lock()

    async def close(self) -> None:
        await self.http.aclose()

    async def _token(self) -> str:
        async with self._lock:
            if not self.credentials.valid:
                import google.auth.transport.requests

                await asyncio.to_thread(self.credentials.refresh, google.auth.transport.requests.Request())
            return self.credentials.token

    async def send(self, topic: str, data: dict[str, str], *, high: bool, ttl_s: int,
                   collapse_key: str | None = None) -> None:
        android: dict[str, Any] = {"priority": "HIGH" if high else "NORMAL", "ttl": f"{ttl_s}s"}
        if collapse_key:
            android["collapse_key"] = collapse_key
        body = {"message": {"topic": topic, "data": data, "android": android}}
        url = f"https://fcm.googleapis.com/v1/projects/{self.project_id}/messages:send"
        last_exc: Exception | None = None
        for attempt in range(4):
            try:
                r = await self.http.post(url, json=body, headers={"Authorization": f"Bearer {await self._token()}"})
                if r.status_code < 300:
                    return
                if r.status_code in (400, 403, 404):
                    raise RuntimeError(f"Firebase lehnt die Nachricht ab: HTTP {r.status_code} {r.text[:300]}")
                last_exc = RuntimeError(f"Firebase HTTP {r.status_code}")
            except httpx.HTTPError as exc:
                last_exc = exc
            await asyncio.sleep(0.5 * (2 ** attempt))
        raise RuntimeError(f"Push konnte nicht gesendet werden: {last_exc}")


# --------------------------------------------------------------------------
# Dienst
# --------------------------------------------------------------------------

class Relay:
    def __init__(self, settings: Settings, divera: Divera | None = None, fcm: FcmSender | None = None) -> None:
        self.s = settings
        self.divera = divera or Divera(settings.access_key)
        self.fcm = fcm or FcmSender(settings.service_account)
        self.topic = topic_for(settings.access_key)
        self.check_now = asyncio.Event()
        self.ws_ok = False
        self.seen: set[str] = set()
        self.initialized = False
        self.options: list[dict[str, Any]] = []
        self.options_ts = 0.0
        self.fail_count = 0
        self._check_lock = asyncio.Lock()

    # --- Zustand ---------------------------------------------------------
    def load_state(self) -> None:
        try:
            data = json.loads(self.s.state_file.read_text(encoding="utf-8"))
            self.seen = set(map(str, data.get("seen", [])))
            self.initialized = True
            log.info("Zustand geladen (%d bekannte Alarme)", len(self.seen))
        except FileNotFoundError:
            self.initialized = False
        except (OSError, ValueError) as exc:
            log.warning("Zustandsdatei unlesbar (%s) – starte neu", exc)
            self.initialized = False

    def save_state(self) -> None:
        seen = sorted(self.seen, key=lambda x: (len(x), x))[-500:]
        tmp = self.s.state_file.with_suffix(".tmp")
        tmp.write_text(json.dumps({"seen": seen}), encoding="utf-8")
        tmp.replace(self.s.state_file)

    # --- Rückmelde-Optionen ----------------------------------------------
    async def status_options(self) -> list[dict[str, Any]]:
        if self.options and time.time() - self.options_ts < 3600:
            return self.options
        try:
            self.options = extract_status_options(await self.divera.pull_all())
            self.options_ts = time.time()
            log.info("Rückmelde-Optionen: %s", ", ".join(o["n"] for o in self.options) or "(keine)")
        except DiveraError as exc:
            log.warning("Rückmelde-Optionen nicht abrufbar: %s", exc)
        return self.options

    # --- Alarme prüfen ---------------------------------------------------
    async def check(self, reason: str) -> None:
        async with self._check_lock:
            try:
                alarms = await self.divera.alarms()
            except DiveraError as exc:
                self.fail_count += 1
                if self.fail_count in (1, 3, 10) or self.fail_count % 60 == 0:
                    log.warning("Abruf fehlgeschlagen (%dx): %s", self.fail_count, exc)
                return
            if self.fail_count:
                log.info("DIVERA wieder erreichbar")
                self.fail_count = 0

            if not self.initialized:
                # Erster Start: vorhandene Alarme nicht erneut auslösen.
                self.seen.update(alarms.keys())
                self.initialized = True
                self.save_state()
                log.info("Erster Start: %d vorhandene Alarme werden ignoriert", len(alarms))
                return

            now = time.time()
            new = [a for aid, a in alarms.items() if aid not in self.seen]
            new.sort(key=alarm_timestamp)
            changed = False
            for alarm in new:
                aid = str(alarm.get("id"))
                if not is_relevant(alarm, now, self.s.max_alarm_age_minutes * 60, self.s.only_addressed):
                    self.seen.add(aid)
                    changed = True
                    log.info("Alarm %s übersprungen (alt, beendet oder nicht an mich adressiert)", aid)
                    continue
                options = await self.status_options()
                msg = build_alarm_message(alarm, options)
                try:
                    await self.fcm.send(self.topic, msg, high=True, ttl_s=600)
                except Exception as exc:  # noqa: BLE001
                    log.error("Alarm %s konnte NICHT an die Uhr gesendet werden: %s", aid, exc)
                    continue  # beim nächsten Durchlauf erneut versuchen
                self.seen.add(aid)
                changed = True
                log.info("ALARM %s an die Uhr gesendet (%s): %s", aid, reason, msg["title"])
            if changed:
                self.save_state()

    # --- Schleifen -------------------------------------------------------
    async def poll_loop(self) -> None:
        while True:
            interval = self.s.poll_interval_ws if self.ws_ok else self.s.poll_interval
            try:
                await asyncio.wait_for(self.check_now.wait(), timeout=interval)
                reason = "Echtzeit"
            except asyncio.TimeoutError:
                reason = "Abfrage"
            self.check_now.clear()
            await self.check(reason)

    async def ws_loop(self) -> None:
        import websockets

        backoff = 1.0
        first_attempt = True
        while True:
            try:
                token = await self.divera.jwt()
                async with websockets.connect(DIVERA_WS, ping_interval=25, ping_timeout=20,
                                              open_timeout=20, close_timeout=5) as ws:
                    await ws.send(json.dumps({"type": "authenticate", "payload": {"jwt": token}}))
                    async for raw in ws:
                        try:
                            event = json.loads(raw)
                        except (TypeError, ValueError):
                            continue
                        etype = event.get("type")
                        if etype == "init":
                            if not self.ws_ok:
                                log.info("Echtzeit-Verbindung zu DIVERA steht")
                            self.ws_ok = True
                            backoff = 1.0
                            self.check_now.set()
                        elif etype == "jwtExpired":
                            token = await self.divera.jwt()
                            await ws.send(json.dumps({"type": "authenticate", "payload": {"jwt": token}}))
                        elif etype == "cluster-pull":
                            pull = (event.get("payload") or {}).get("pull") or {}
                            if pull.get("type") == "alarm":
                                self.check_now.set()
            except asyncio.CancelledError:
                raise
            except Exception as exc:  # noqa: BLE001
                if self.ws_ok or first_attempt or backoff >= 60:
                    log.warning("Echtzeit-Verbindung getrennt (%s: %s) – nutze Abfrage alle %ds",
                                exc.__class__.__name__, str(exc)[:120], self.s.poll_interval)
            first_attempt = False
            self.ws_ok = False
            await asyncio.sleep(backoff)
            backoff = min(120.0, backoff * 2)

    async def heartbeat_loop(self) -> None:
        if self.s.heartbeat_minutes <= 0:
            return
        while True:
            try:
                await self.fcm.send(self.topic, {"type": "heartbeat", "ts": str(int(time.time())),
                                                 "ws": "1" if self.ws_ok else "0"},
                                    high=False, ttl_s=self.s.heartbeat_minutes * 60 * 2,
                                    collapse_key="heartbeat")
                log.debug("Lebenszeichen gesendet")
            except Exception as exc:  # noqa: BLE001
                log.warning("Lebenszeichen fehlgeschlagen: %s", exc)
            await asyncio.sleep(self.s.heartbeat_minutes * 60)

    async def run(self) -> None:
        self.load_state()
        log.info("Vermittlungsdienst gestartet (Firebase-Projekt %s)", self.fcm.project_id)
        await self.check("Start")
        await self.status_options()
        tasks = [asyncio.create_task(self.poll_loop()), asyncio.create_task(self.heartbeat_loop())]
        if self.s.use_websocket:
            tasks.append(asyncio.create_task(self.ws_loop()))
        stop = asyncio.Event()
        loop = asyncio.get_running_loop()
        for sig in (signal.SIGINT, signal.SIGTERM):
            try:
                loop.add_signal_handler(sig, stop.set)
            except NotImplementedError:  # Windows
                pass
        await stop.wait()
        log.info("Beende …")
        for t in tasks:
            t.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        await self.divera.close()
        await self.fcm.close()


# --------------------------------------------------------------------------
# Hilfsbefehle
# --------------------------------------------------------------------------

async def cmd_check(s: Settings) -> int:
    ok = True
    print("Prüfe Einstellungen …\n")
    divera = Divera(s.access_key)
    try:
        alarms = await divera.alarms()
        print(f"  [OK]  DIVERA-Accesskey funktioniert ({len(alarms)} aktuelle Alarme sichtbar)")
        opts = extract_status_options(await divera.pull_all())
        if opts:
            print("  [OK]  Rückmelde-Optionen: " + ", ".join(f"{o['n']} (ID {o['id']})" for o in opts))
        else:
            print("  [!!]  Keine Rückmelde-Optionen gefunden – die Uhr zeigt dann nur 'Stumm'")
        try:
            await divera.jwt()
            print("  [OK]  Echtzeit-Verbindung (WebSocket) möglich")
        except DiveraError as exc:
            print(f"  [!!]  Echtzeit-Verbindung nicht möglich ({exc}) – es wird nur abgefragt")
    except DiveraError as exc:
        ok = False
        print(f"  [FEHLER] {exc}")
    finally:
        await divera.close()

    try:
        fcm = FcmSender(s.service_account)
        await fcm._token()
        print(f"  [OK]  Firebase-Dienstkonto funktioniert (Projekt {fcm.project_id})")
        await fcm.close()
    except Exception as exc:  # noqa: BLE001
        ok = False
        print(f"  [FEHLER] Firebase: {exc}")

    print(f"\n  Push-Thema für die Uhr: {topic_for(s.access_key)}")
    print("\nAlles in Ordnung." if ok else "\nBitte die Fehler oben beheben.")
    return 0 if ok else 1


async def cmd_test(s: Settings) -> int:
    divera = Divera(s.access_key)
    try:
        options = extract_status_options(await divera.pull_all())
    except DiveraError as exc:
        print(f"Hinweis: Rückmelde-Optionen nicht abrufbar ({exc}), nutze Beispielwerte.")
        options = []
    finally:
        await divera.close()
    if not options:
        options = [{"id": 1, "n": "Komme", "c": "#2e7d32"}, {"id": 2, "n": "Komme nicht", "c": "#c62828"}]
    alarm = {
        "id": f"test-{int(time.time())}",
        "title": "PROBEALARM",
        "text": "Dies ist ein Probealarm vom Vermittlungsdienst. Rückmeldungen werden NICHT an DIVERA gesendet.",
        "address": "Musterstraße 1, Musterstadt",
        "date": int(time.time()),
        "priority": True,
        "answerable": True,
    }
    fcm = FcmSender(s.service_account)
    try:
        await fcm.send(topic_for(s.access_key), build_alarm_message(alarm, options, test=True), high=True, ttl_s=120)
    finally:
        await fcm.close()
    print("Probealarm gesendet – die Uhr sollte in wenigen Sekunden klingeln.")
    return 0


def cmd_watch_setup(s: Settings) -> int:
    try:
        gs = json.loads(s.google_services.read_text(encoding="utf-8"))
    except FileNotFoundError:
        print(f"Datei nicht gefunden: {s.google_services}")
        print("Lade google-services.json aus der Firebase-Konsole herunter und lege sie dort ab.")
        return 1
    project = gs.get("project_info") or {}
    client = None
    for c in gs.get("client") or []:
        if ((c.get("client_info") or {}).get("android_client_info") or {}).get("package_name") == APP_PACKAGE:
            client = c
            break
    if client is None:
        print(f"In google-services.json gibt es keine Android-App mit dem Paketnamen {APP_PACKAGE}.")
        print("Bitte die App in Firebase genau mit diesem Paketnamen registrieren.")
        return 1
    values = {
        "accesskey": s.access_key,
        "fb_project_id": project.get("project_id", ""),
        "fb_app_id": (client.get("client_info") or {}).get("mobilesdk_app_id", ""),
        "fb_api_key": ((client.get("api_key") or [{}])[0]).get("current_key", ""),
        "fb_sender_id": project.get("project_number", ""),
    }
    missing = [k for k, v in values.items() if not v]
    if missing:
        print("Fehlende Werte: " + ", ".join(missing))
        return 1
    extras = " ".join(f"--es {k} {shlex.quote(str(v))}" for k, v in values.items())
    print("Führe diese Befehle auf dem PC aus, während die Uhr per ADB verbunden ist:\n")
    print(f"adb shell am start -n {APP_PACKAGE}/.SetupActivity {extras}")
    print(f"adb shell pm grant {APP_PACKAGE} android.permission.POST_NOTIFICATIONS")
    print(f"adb shell appops set {APP_PACKAGE} USE_FULL_SCREEN_INTENT allow")
    print(f"adb shell dumpsys deviceidle whitelist +{APP_PACKAGE}")
    print("\nACHTUNG: Der erste Befehl enthält deinen DIVERA-Accesskey – nicht weitergeben.")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="DIVERA 24/7 -> Uhr Vermittlungsdienst")
    parser.add_argument("--env", default=None, help="Pfad zur relay.env (Standard: neben diesem Skript)")
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--check", action="store_true", help="Einstellungen prüfen")
    group.add_argument("--test", action="store_true", help="Probealarm an die Uhr senden")
    group.add_argument("--watch-setup", action="store_true", help="ADB-Befehle zum Einrichten der Uhr ausgeben")
    parser.add_argument("-v", "--verbose", action="store_true", help="ausführliche Ausgabe")
    args = parser.parse_args()

    base_dir = Path(__file__).resolve().parent
    env_file = Path(args.env).expanduser() if args.env else base_dir / "relay.env"
    load_env_file(env_file)
    if args.env:
        base_dir = env_file.resolve().parent

    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.INFO,
        format="%(asctime)s %(levelname)s %(message)s",
        datefmt="%Y-%m-%d %H:%M:%S",
    )
    logging.getLogger("httpx").setLevel(logging.WARNING)
    logging.getLogger("websockets").setLevel(logging.WARNING)

    s = Settings(base_dir)
    if args.watch_setup:
        if not s.access_key:
            print("DIVERA_ACCESSKEY fehlt in relay.env")
            return 1
        return cmd_watch_setup(s)

    problems = s.validate()
    if problems:
        for p in problems:
            print(f"FEHLER: {p}", file=sys.stderr)
        return 2

    if args.check:
        return asyncio.run(cmd_check(s))
    if args.test:
        return asyncio.run(cmd_test(s))
    asyncio.run(Relay(s).run())
    return 0


if __name__ == "__main__":
    sys.exit(main())
