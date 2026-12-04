# Einsatzalarm auf der Galaxy Watch (DIVERA 24/7)

Eigene Uhr-App für die **Galaxy Watch Ultra** (und andere Wear-OS-Uhren ab Galaxy Watch 4).
Sie bekommt DIVERA-Alarme **direkt über die eSIM** – auch wenn das Handy nicht in der Nähe ist –
und gibt deine Rückmeldung („Komme“ / „Komme nicht“) direkt an DIVERA weiter.

```
DIVERA ──Echtzeit──► Vermittlungsdienst ──Push (Firebase)──► Uhr-App
  ▲                  (kostenloser Server)                    │ Ton + Vibration
  └──────────────── Rückmeldung „Komme“ ◄──────────────────────┘ Vollbild-Alarm
```

**Was die Uhr beim Alarm macht**

- Vollbild mit Stichwort, Uhrzeit, Einsatzort und Meldung
- lauter Alarmton in Dauerschleife über den Wecker-Kanal (auch bei lautloser Uhr) + Dauervibration.
  Wählbar: **Martinshorn** („Lalü-lala“, Standard) oder hoher Doppelton – in der App unter „Alarmton“ antippen
- Knöpfe für die Rückmelde-Optionen deiner Einheit (z. B. „Komme“, „Komme nicht“), dazu „Stumm“
- Ton/Vibration enden nach 2 Minuten automatisch (einstellbar)
- Warnung auf der Uhr, wenn der Server länger als 3 Stunden nichts von sich hören lässt

**Weitere Funktionen (ab Version 2.0)**

- **Termine:** anstehende DIVERA-Termine mit Zusage / Unsicher / Absage direkt von der Uhr
- **Mein Status:** eigenen Status setzen (z. B. „Verfügbar“ / „Nicht verfügbar“)
- **Infos:** Mitteilungen deiner Einheit lesen
- **Kachel:** Auf dem Zifferblatt zur Seite wischen → Bereit-Status, eigener Status und nächster Termin.
  Falls sie nicht erscheint: Zifferblatt lange drücken bzw. ganz nach rechts wischen → „+ Kachel hinzufügen“ → „Einsatzalarm“.

Termine, Status und Mitteilungen holt die Uhr direkt bei DIVERA (über WLAN oder LTE) – am Server
muss dafür nichts geändert werden. Sie werden beim Öffnen der App und stündlich aktualisiert.

> ⚠️ **Wichtig:** Das ist ein privates Hilfsmittel und **kein Ersatz** für Pager oder die offizielle
> DIVERA-App. Sprich die Nutzung mit deiner Wehrführung ab – Alarmdaten (z. B. Einsatzort) laufen
> über deinen Server und Google Firebase.

---

## Was du brauchst

| | |
|---|---|
| Uhr | Galaxy Watch mit Wear OS (bei dir: Galaxy Watch Ultra LTE, SM-L705F) |
| PC | Windows 10/11 (für die einmalige Installation der App) |
| Konten | Google-Konto (Firebase, kostenlos), Oracle-Cloud-Konto (kostenlos, Kreditkarte nur zur Prüfung) |
| DIVERA | deinen persönlichen Accesskey (normaler Benutzer reicht) |
| Zeit | ca. 1–2 Stunden beim ersten Mal |

Die Einrichtung hat 6 Teile:
1. [DIVERA-Accesskey holen](#1-divera-accesskey-holen)
2. [Firebase einrichten (Push-Dienst)](#2-firebase-einrichten-push-dienst)
3. [Kostenlosen Server bei Oracle einrichten](#3-kostenlosen-server-bei-oracle-einrichten)
4. [Uhr-App installieren](#4-uhr-app-installieren)
5. [Uhr einrichten](#5-uhr-einrichten)
6. [Testen](#6-testen)

---

## 1. DIVERA-Accesskey holen

1. Am PC bei <https://app.divera247.com> anmelden.
2. Oben rechts auf dein Profil → **Einstellungen** → Reiter **Debug** (je nach Version auch „Schnittstellen“).
3. Dort steht dein **Accesskey** (lange Zeichenkette). Den brauchst du in Teil 3.

> 🔒 Der Accesskey ist wie ein Passwort zu deinem DIVERA-Konto. Niemals weitergeben oder in Chats posten.

---

## 2. Firebase einrichten (Push-Dienst)

Firebase ist Googles kostenloser Dienst für Push-Nachrichten. Der kostenlose „Spark“-Tarif reicht, keine Kreditkarte nötig.

1. <https://console.firebase.google.com> öffnen und mit deinem Google-Konto anmelden.
2. **Projekt erstellen** → Name z. B. `einsatzalarm` → Google Analytics **ausschalten** → Projekt erstellen.
3. Auf der Projektseite auf das **Android-Symbol** klicken („App hinzufügen“).
   - **Android-Paketname:** `de.einsatzalarm.uhr` ← genau so!
   - Spitzname: `Uhr` (beliebig), SHA-1 leer lassen → **App registrieren**
   - **google-services.json herunterladen** → speichern.
   - Die weiteren Schritte („Firebase SDK hinzufügen“ usw.) einfach mit **Weiter** überspringen.
4. Zahnrad oben links → **Projekteinstellungen** → Reiter **Dienstkonten** →
   **Neuen privaten Schlüssel generieren** → Datei speichern und in **`service-account.json`** umbenennen.
5. Reiter **Cloud Messaging** prüfen: „Firebase Cloud Messaging API (V1)“ muss **Aktiviert** sein.

Du hast jetzt zwei Dateien im Download-Ordner: `google-services.json` und `service-account.json`.

> 🔒 `service-account.json` erlaubt, Push-Nachrichten an deine Uhr zu senden. Nicht weitergeben.

---

## 3. Kostenlosen Server bei Oracle einrichten

### 3.1 Konto und Server anlegen

1. Bei <https://www.oracle.com/de/cloud/free/> registrieren. Als **Home-Region „Germany Central (Frankfurt)“** wählen
   (lässt sich später nicht ändern). Die Kreditkarte wird nur geprüft, nicht belastet.
2. In der Oracle-Konsole: Menü ☰ → **Compute** → **Instanzen** → **Instanz erstellen**.
   - **Image:** *Canonical Ubuntu 24.04* (über „Image ändern“)
   - **Shape:** *VM.Standard.E2.1.Micro* („Always Free-fähig“)
   - **SSH-Schlüssel hinzufügen:** „Schlüsselpaar für mich generieren“ → **Private Key speichern** (Datei gut aufbewahren!)
   - **Erstellen** klicken und warten, bis der Status „Wird ausgeführt“ ist.
3. Die **öffentliche IP-Adresse** der Instanz notieren (z. B. `130.61.12.34`).

> 💡 **Tipp:** Oracle kann kostenlose Server, die kaum Rechenleistung brauchen, als „ungenutzt“ stoppen.
> Das lässt sich vermeiden, indem man das Konto auf **„Pay As You Go“** umstellt (Abrechnung → Upgrade).
> Solange du nur „Always Free“-Ressourcen nutzt, bleibt es kostenlos. Die Uhr warnt dich außerdem
> automatisch, wenn der Server ausfällt.

### 3.2 Vom PC aus verbinden

Öffne am PC die **PowerShell** (Startmenü → „PowerShell“). Ersetze in den Befehlen
`130.61.12.34` durch deine IP und `ssh-key-2026-12-03.key` durch den Namen deiner Schlüsseldatei.

```powershell
# Schlüssel an einen sicheren Ort verschieben und schützen
mkdir $HOME\.ssh -Force
move $HOME\Downloads\ssh-key-2026-12-03.key $HOME\.ssh\oracle.key
icacls $HOME\.ssh\oracle.key /inheritance:r /grant:r "$($env:USERNAME):R"

# Die beiden Firebase-Dateien auf den Server hochladen
scp -i $HOME\.ssh\oracle.key $HOME\Downloads\service-account.json $HOME\Downloads\google-services.json ubuntu@130.61.12.34:~

# Mit dem Server verbinden
ssh -i $HOME\.ssh\oracle.key ubuntu@130.61.12.34
```

Bei der ersten Verbindung fragt SSH „Are you sure you want to continue connecting?“ → `yes` eingeben.

### 3.3 Vermittlungsdienst installieren

Jetzt bist du auf dem Server. Diese Befehle eingeben (einfügen mit Rechtsklick):

```bash
sudo apt-get update && sudo apt-get install -y git
git clone -b claude/divera-24-7-knowledge-oyattx https://github.com/ManuelSaar/first-pr-practice.git
bash first-pr-practice/einsatzalarm-uhr/relay/setup.sh
```

> Sobald der Code in den Hauptzweig übernommen wurde, kann `-b claude/divera-24-7-knowledge-oyattx` entfallen.

Das Skript fragt nach deinem **DIVERA-Accesskey** (Eingabe ist unsichtbar → Rechtsklick zum Einfügen → Enter).
Am Ende prüft es alles. So sollte es aussehen:

```
  [OK]  DIVERA-Accesskey funktioniert (0 aktuelle Alarme sichtbar)
  [OK]  Rückmelde-Optionen: Komme (ID 123), Komme nicht (ID 124)
  [OK]  Echtzeit-Verbindung (WebSocket) möglich
  [OK]  Firebase-Dienstkonto funktioniert (Projekt einsatzalarm-xxxxx)
```

Der Dienst läuft ab jetzt dauerhaft, auch nach einem Neustart des Servers.

**Nützliche Befehle auf dem Server**

| Befehl | Wirkung |
|---|---|
| `einsatzalarm pruefen` | Einstellungen prüfen |
| `einsatzalarm test` | Probealarm an die Uhr schicken |
| `einsatzalarm uhr` | Befehle zum Einrichten der Uhr anzeigen |
| `einsatzalarm log` | letzte Meldungen anzeigen |
| `einsatzalarm live` | Meldungen live mitlesen (Beenden mit Strg+C) |
| `einsatzalarm neustart` | Dienst neu starten |

---

## 4. Uhr-App installieren

### 4.1 Dateien herunterladen (PC)

1. **Uhr-App:** <https://github.com/ManuelSaar/first-pr-practice/releases/latest> →
   `einsatzalarm-uhr.apk` herunterladen.
2. **ADB-Werkzeug von Google:** <https://developer.android.com/tools/releases/platform-tools> →
   „SDK Platform-Tools for Windows“ herunterladen und nach `C:\platform-tools` entpacken.

### 4.2 Entwickleroptionen auf der Uhr einschalten

1. Uhr: **Einstellungen → Info zur Uhr → Software → Softwareversion** 5× antippen
   → „Entwicklermodus aktiviert“.
2. Uhr mit dem **gleichen WLAN** wie der PC verbinden (Einstellungen → Verbindungen → WLAN).
3. **Einstellungen → Entwickleroptionen**:
   - **ADB-Debugging** einschalten
   - **Debugging über WLAN** (Drahtloses Debugging) einschalten → bestätigen
   - Antippen → **Neues Gerät koppeln** → es erscheinen **IP-Adresse:Port** und ein **Kopplungscode**.

### 4.3 Koppeln und installieren (PowerShell am PC)

```powershell
cd C:\platform-tools

# 1) Koppeln: IP:Port und Code aus "Neues Gerät koppeln" auf der Uhr
.\adb pair 192.168.178.50:37123
#    -> Kopplungscode eingeben

# 2) Verbinden: IP:Port aus der Hauptansicht "Debugging über WLAN" (anderer Port als beim Koppeln!)
.\adb connect 192.168.178.50:41567

# 3) App installieren
.\adb install -r $HOME\Downloads\einsatzalarm-uhr.apk
```

„Success“ bedeutet: die App ist drauf. Auf der Uhr erscheint „Einsatzalarm“ in der App-Liste.

---

## 5. Uhr einrichten

1. Auf dem **Server** (SSH-Fenster aus Teil 3) eingeben:
   ```bash
   einsatzalarm uhr
   ```
   Es erscheinen vier Befehle, die mit `adb shell …` beginnen.
2. Diese vier Zeilen kopieren und in der **PowerShell am PC** (im Ordner `C:\platform-tools`) ausführen –
   dabei vor jedes `adb` ein `.\` setzen, also `.\adb shell …`.
3. Auf der Uhr erscheint **„✓ Gespeichert“** → **Weiter**.
4. Die Startseite der App sollte zeigen: **„✓ Push-Empfang aktiv“** (kann ein paar Sekunden dauern;
   App ggf. schließen und neu öffnen).

Die vier Befehle machen Folgendes:
- Accesskey und Firebase-Werte in der App speichern
- Benachrichtigungen erlauben
- Vollbild-Alarm erlauben
- die App von der Akku-Optimierung ausnehmen (damit Alarme sofort durchkommen)

Optional – Klingeldauer ändern (Sekunden, Standard 120):
```powershell
.\adb shell am start -n de.einsatzalarm.uhr/.SetupActivity --es ring_seconds 180
```

**Danach:** Auf der Uhr **Debugging über WLAN wieder ausschalten** (spart Akku). Für Updates einfach wieder einschalten.

---

## 6. Testen

1. **Nur Uhr:** In der App auf **„Probe“** (roter Blitz) tippen → Ton, Vibration, Vollbild.
2. **Über den Server:** Auf dem Server `einsatzalarm test` → die Uhr klingelt nach wenigen Sekunden.
   Bei Probealarmen wird **nichts** an DIVERA gesendet.
3. **Ohne Handy:** Bluetooth am Handy ausschalten (Uhr nutzt dann die eSIM/LTE) und Test 2 wiederholen.
4. **Echter Test:** Lass dir von deiner Führung / dem DIVERA-Admin einen **Probealarm über DIVERA** schicken.
   Achtung: Eine Rückmeldung von der Uhr ist dann eine **echte Rückmeldung** in DIVERA.

Teste auch: Uhr gesperrt, Uhr im „Nicht stören“-Modus, Uhr im Schlafmodus.

---

## Fehlerbehebung

| Problem | Lösung |
|---|---|
| `einsatzalarm pruefen`: „DIVERA lehnt den Accesskey ab“ | Accesskey falsch kopiert → `sudo nano /opt/einsatzalarm-relay/relay.env` korrigieren, dann `einsatzalarm neustart` |
| „Keine Rückmelde-Optionen gefunden“ | Deine Einheit hat keine Status für Alarme hinterlegt – die Uhr zeigt dann nur „Stumm“ |
| App zeigt „✗ Push-Anmeldung fehlt“ | Uhr hat kein Internet, oder Firebase-Werte falsch → „Erneut anmelden“; sonst Teil 5 wiederholen |
| `einsatzalarm test` klappt, aber Uhr klingelt nicht | In der App die roten/gelben Hinweise beachten (Benachrichtigungen, Vollbild, Akku). Die 3 `adb shell`-Befehle aus Teil 5 (ohne den ersten) erneut ausführen |
| Kein Ton, nur Vibration | Uhr-Einstellungen → Töne → Lautstärke „Wecker/Alarm“ prüfen; „Nicht stören“ mit Option „Alarme“ erlauben |
| Echte DIVERA-Alarme kommen nicht | `einsatzalarm log` prüfen. Erscheint „übersprungen (… nicht an mich adressiert)“, ggf. `ONLY_ADDRESSED=0` in `/opt/einsatzalarm-relay/relay.env` setzen und neu starten |
| Uhr warnt „keine Verbindung“ | Server prüfen: `einsatzalarm status` / `einsatzalarm log`. In der Oracle-Konsole nachsehen, ob die Instanz läuft |
| Rückmeldung: „Fehler … HTTP 403“ | Dein Accesskey darf keine Rückmeldung senden – bitte beim DIVERA-Admin nachfragen |
| Unten in der App steht „DIVERA: …“ mit Fehler | Uhr hat gerade kein Internet, oder der Accesskey ist falsch (Teil 5 wiederholen). Termine/Status werden dann nicht aktualisiert – Alarme kommen trotzdem über den Server |
| Termin-Zusage oder Status: „Fehler … HTTP 403“ | Deine Rechte in DIVERA erlauben das nicht – beim DIVERA-Admin nachfragen |
| `adb pair` klappt nicht | Uhr und PC müssen im selben WLAN sein; Kopplungsfenster auf der Uhr offen lassen |

## Updates

- **Uhr-App:** Neue `einsatzalarm-uhr.apk` herunterladen und wie in 4.3 mit `.\adb install -r …` installieren.
  Die Einrichtung bleibt erhalten.
- **Server:**
  ```bash
  cd ~/first-pr-practice && git pull && bash einsatzalarm-uhr/relay/setup.sh
  ```
  (Accesskey und Firebase-Dateien bleiben erhalten.)

## Technische Details

- **Vermittlungsdienst** (`relay/divera_relay.py`, Python):
  - hält eine WebSocket-Verbindung zu `wss://ws.divera247.com/ws` (Anmeldung mit JWT aus `GET /api/v2/auth/jwt`)
  - bei `cluster-pull` mit Typ `alarm` sofortiger Abruf von `GET /api/v2/alarms`
  - zusätzlich Abfrage alle 30 s (alle 10 s, wenn der WebSocket getrennt ist)
  - neue Alarme gehen als FCM-Datennachricht mit hoher Priorität (HTTP v1 API) an das Thema
    `alarm_<sha256(accesskey)[:32]>`, alle 30 Min. folgt ein Lebenszeichen mit normaler Priorität
  - Rückmelde-Optionen stammen aus `GET /api/v2/pull/all` → `cluster.status` / `statussorting_alarm`
- **Uhr-App** (`wear-app/`, Kotlin, minSdk 30 / targetSdk 34):
  - `AlarmMessagingService`: empfängt Push, verhindert Doppelalarme
  - `AlarmService`: Vordergrund-Dienst; Ton per `AudioTrack` (USAGE_ALARM, max. Wecker-Lautstärke), Vibration mit `USAGE_ALARM`
  - `AlarmActivity`: Vollbild; Rückmeldung per `POST /api/v2/alarms/confirm/{id}` mit `{"Status":{"id":…}}`
  - `SetupActivity`: Einrichtung per ADB, durch die Berechtigung `DUMP` geschützt (nur die ADB-Shell darf sie öffnen)
  - `HeartbeatWorker`: stündliche Prüfung, ob der Server sich gemeldet hat
  - Firebase wird zur Laufzeit mit den gespeicherten Werten gestartet; deshalb enthält die APK keine persönlichen Daten.
  - Der Signaturschlüssel liegt bewusst im Repository (`keystore/`), damit Updates ohne Neueinrichtung
    installiert werden können. Die App wird nur per ADB installiert.
- **Build:** GitHub Actions (`.github/workflows/einsatzalarm-uhr.yml`) baut die APK und veröffentlicht sie als Release.
- **Tests:** `cd relay && python -m pytest`, `cd wear-app && ./gradlew testReleaseUnitTest`
- **Schrift:** Inter (SIL Open Font License 1.1, siehe `wear-app/FONT-LICENSE-Inter.txt`).
