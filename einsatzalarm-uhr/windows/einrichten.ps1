# Einsatzalarm-Uhr: Einrichtung von einem Windows-PC aus
#
# Start in der PowerShell mit einer Zeile:
#   irm https://raw.githubusercontent.com/ManuelSaar/first-pr-practice/claude/divera-24-7-knowledge-oyattx/einsatzalarm-uhr/windows/einrichten.ps1 | iex
#
# Was das Skript macht:
#   1. findet den Oracle-Schlüssel und die Firebase-Dateien im Download-Ordner
#   2. lädt die Firebase-Dateien auf den Server und installiert dort den Vermittlungsdienst
#   3. (optional) richtet die Uhr per ADB ein
#   4. schickt einen Probealarm an die Uhr

$ErrorActionPreference = "Stop"
$Branch    = "claude/divera-24-7-knowledge-oyattx"
$RepoUrl   = "https://github.com/ManuelSaar/first-pr-practice.git"
$Downloads = Join-Path $HOME "Downloads"
$SshDir    = Join-Path $HOME ".ssh"
$KeyPath   = Join-Path $SshDir "oracle.key"
$IpFile    = Join-Path $SshDir "einsatzalarm-ip.txt"
$AdbPath   = "C:\platform-tools\adb.exe"

function Titel($text) { Write-Host ""; Write-Host "==> $text" -ForegroundColor Cyan }
function Ok($text)    { Write-Host "    [OK] $text" -ForegroundColor Green }
function Warnung($text) { Write-Host "    [!!] $text" -ForegroundColor Yellow }
function Abbruch($text) {
    Write-Host ""
    Write-Host "FEHLER: $text" -ForegroundColor Red
    Write-Host "Schick einen Screenshot davon an Claude." -ForegroundColor Red
    throw "Abbruch"
}

function Main {
    Write-Host ""
    Write-Host "=============================================" -ForegroundColor Red
    Write-Host "   Einsatzalarm-Uhr - Einrichtung"            -ForegroundColor Red
    Write-Host "=============================================" -ForegroundColor Red

    # ---------------------------------------------------------------- 1. Prüfen
    Titel "Prüfe Werkzeuge und Dateien"
    if (-not (Get-Command ssh -ErrorAction SilentlyContinue) -or -not (Get-Command scp -ErrorAction SilentlyContinue)) {
        Abbruch "ssh/scp fehlt. Windows-Einstellungen -> System -> Optionale Features -> 'OpenSSH-Client' hinzufügen."
    }
    Ok "ssh ist vorhanden"

    $sa = Join-Path $Downloads "service-account.json"
    $gs = Join-Path $Downloads "google-services.json"
    if (-not (Test-Path $sa)) {
        # Firebase benennt die Datei z. B. "einsatzalarm-xxxx-firebase-adminsdk-....json"
        $kandidat = Get-ChildItem $Downloads -Filter "*firebase-adminsdk*.json" -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($kandidat) { $sa = $kandidat.FullName }
    }
    if (-not (Test-Path $gs)) {
        $kandidat = Get-ChildItem $Downloads -Filter "google-services*.json" -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($kandidat) { $gs = $kandidat.FullName }
    }
    if (-not (Test-Path $sa)) { Abbruch "service-account.json nicht im Download-Ordner gefunden." }
    if (-not (Test-Path $gs)) { Abbruch "google-services.json nicht im Download-Ordner gefunden." }
    Ok "Firebase-Dienstkonto: $(Split-Path $sa -Leaf)"
    Ok "google-services:      $(Split-Path $gs -Leaf)"

    # ---------------------------------------------------------------- 2. Schlüssel
    New-Item -ItemType Directory -Force -Path $SshDir | Out-Null
    $neuerSchluessel = Get-ChildItem $Downloads -Filter "ssh-key*.key" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($neuerSchluessel) {
        if (Test-Path $KeyPath) {
            icacls $KeyPath /grant:r "$($env:USERNAME):F" | Out-Null
            Remove-Item $KeyPath -Force
        }
        Copy-Item $neuerSchluessel.FullName $KeyPath -Force
        Ok "Oracle-Schlüssel: $($neuerSchluessel.Name)"
    } elseif (Test-Path $KeyPath) {
        Ok "Oracle-Schlüssel bereits eingerichtet"
    } else {
        Abbruch "Kein Oracle-Schlüssel (ssh-key-....key) im Download-Ordner gefunden."
    }
    icacls $KeyPath /inheritance:r /grant:r "$($env:USERNAME):R" | Out-Null

    # ---------------------------------------------------------------- 3. IP-Adresse
    $altIp = ""
    if (Test-Path $IpFile) { $altIp = (Get-Content $IpFile -Raw).Trim() }
    Write-Host ""
    if ($altIp) {
        $ip = Read-Host "Öffentliche IP-Adresse des Oracle-Servers [Enter = $altIp]"
        if (-not $ip) { $ip = $altIp }
    } else {
        $ip = Read-Host "Öffentliche IP-Adresse des Oracle-Servers (z. B. 130.61.12.34)"
    }
    $ip = $ip.Trim()
    if ($ip -notmatch '^\d{1,3}(\.\d{1,3}){3}$') { Abbruch "'$ip' ist keine gültige IP-Adresse." }
    Set-Content -Path $IpFile -Value $ip
    $ziel = "ubuntu@$ip"
    $sshOpt = @("-i", $KeyPath, "-o", "StrictHostKeyChecking=accept-new", "-o", "ConnectTimeout=20")

    # ---------------------------------------------------------------- 4. Hochladen
    Titel "Lade Firebase-Dateien auf den Server"
    & scp @sshOpt $sa "${ziel}:service-account.json"
    if ($LASTEXITCODE -ne 0) { Abbruch "Hochladen fehlgeschlagen. Stimmt die IP? Läuft der Server ('Running')?" }
    & scp @sshOpt $gs "${ziel}:google-services.json"
    if ($LASTEXITCODE -ne 0) { Abbruch "Hochladen von google-services.json fehlgeschlagen." }
    Ok "Dateien hochgeladen"

    # ---------------------------------------------------------------- 5. Installieren
    Titel "Installiere den Vermittlungsdienst (dauert 2-5 Minuten)"
    Write-Host "    Gleich wird nach deinem DIVERA-Accesskey gefragt:" -ForegroundColor Yellow
    Write-Host "    mit Rechtsklick einfügen (bleibt unsichtbar) und Enter drücken." -ForegroundColor Yellow
    $remote = "sudo apt-get update -qq && sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq git >/dev/null && " +
              "if [ -d first-pr-practice ]; then git -C first-pr-practice pull -q; " +
              "else git clone -q -b $Branch $RepoUrl; fi && " +
              "bash first-pr-practice/einsatzalarm-uhr/relay/setup.sh"
    & ssh -t @sshOpt $ziel $remote
    if ($LASTEXITCODE -ne 0) { Abbruch "Installation auf dem Server fehlgeschlagen (siehe Meldungen oben)." }

    # ---------------------------------------------------------------- 6. Uhr einrichten
    Titel "Uhr einrichten"
    $antwort = Read-Host "Soll die Uhr jetzt eingerichtet werden? Dafür muss 'Debugging über WLAN' an sein. (j/n)"
    if ($antwort -match '^[jJyY]') {
        Uhr-Einrichten $sshOpt $ziel
    } else {
        Warnung "Übersprungen. Später einfach dieses Skript erneut starten."
    }

    # ---------------------------------------------------------------- 7. Probealarm
    Titel "Probealarm"
    $antwort = Read-Host "Probealarm vom Server an die Uhr schicken? (j/n)"
    if ($antwort -match '^[jJyY]') {
        & ssh @sshOpt $ziel "einsatzalarm test"
    }

    Write-Host ""
    Write-Host "Fertig!" -ForegroundColor Green
    Write-Host "Server-Befehle später:  ssh -i `"$KeyPath`" $ziel   dann z. B.  einsatzalarm log"
}

function Uhr-Einrichten($sshOpt, $ziel) {
    if (-not (Test-Path $AdbPath)) {
        Warnung "ADB nicht gefunden unter $AdbPath - Uhr-Einrichtung übersprungen."
        return
    }
    Write-Host "    Auf der Uhr: Einstellungen -> Entwickleroptionen -> Debugging über WLAN."
    Write-Host "    Dort steht oben 'IP-Adresse und Port' (NICHT der Port aus 'Neues Gerät koppeln')."
    $uhr = (Read-Host "IP-Adresse:Port der Uhr (z. B. 192.168.178.78:43325)").Trim()
    if ($uhr -notmatch '^\d{1,3}(\.\d{1,3}){3}:\d+$') { Warnung "Ungültige Eingabe - übersprungen."; return }

    $out = (& $AdbPath connect $uhr) -join " "
    if ($out -notmatch "connected") {
        Warnung "Verbindung fehlgeschlagen ($out). Die Uhr muss neu gekoppelt werden."
        Write-Host "    Auf der Uhr: 'Neues Gerät koppeln' antippen."
        $pair = (Read-Host "IP-Adresse:Port aus 'Neues Gerät koppeln'").Trim()
        & $AdbPath pair $pair
        $out = (& $AdbPath connect $uhr) -join " "
        if ($out -notmatch "connected") { Warnung "Verbindung zur Uhr nicht möglich: $out"; return }
    }
    Ok "Mit der Uhr verbunden"

    $befehle = & ssh @sshOpt $ziel "einsatzalarm uhr" | Where-Object { $_ -match '^adb shell ' }
    if (-not $befehle -or $befehle.Count -lt 1) { Warnung "Konnte die Einrichtungsbefehle nicht vom Server holen."; return }
    foreach ($zeile in $befehle) {
        $rest = $zeile.Substring("adb shell ".Length)
        & $AdbPath -s $uhr shell $rest | Out-Null
    }
    Ok "Uhr eingerichtet - auf der Uhr sollte '✓ Gespeichert' stehen (dort 'Weiter' tippen)."
}

try {
    Main
} catch {
    if ($_.Exception.Message -ne "Abbruch") {
        Write-Host ""
        Write-Host "Unerwarteter Fehler: $($_.Exception.Message)" -ForegroundColor Red
        Write-Host "Schick einen Screenshot davon an Claude." -ForegroundColor Red
    }
}
