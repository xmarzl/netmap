<p align="center"><img src="docs/icon.png" width="96" alt="NetMap"></p>

# NetMap

**NetMap** ist eine Android-App, die auf einer Weltkarte zeigt, wohin dein Handy Verbindungen aufbaut: nach App, Land, Server und Zeit.
Sie kann Verbindungen auch sperren. Alles bleibt auf dem Gerät.

*English: NetMap is an Android app that shows on a world map where your phone connects to, per app, country, server and time, and lets you block connections. It runs a local VPN, needs no root and no account, and keeps all data on the device. Source-available under the PolyForm Noncommercial License 1.0.0: private and noncommercial use only, no resale.*

- Kein Root, kein Konto, keine Cloud, kein Tracking, keine Werbung, keine Google-Dienste.
- Android 10 bis 17 (minSdk 29, targetSdk 36).
- Lizenz: [PolyForm Noncommercial 1.0.0](LICENSE). Privat nutzbar, **keine kommerzielle Nutzung, kein Weiterverkauf**. Mehr dazu [unten](#lizenz).

## Screenshots

Aufgenommen im Emulator mit harmlosen Demo-Verbindungen.

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-karte.png" width="230"><br><sub>Karte: wohin verbindet das Handy</sub></td>
    <td align="center"><img src="docs/screenshots/02-heatmap.png" width="230"><br><sub>Heatmap der Verbindungen</sub></td>
    <td align="center"><img src="docs/screenshots/03-logs.png" width="230"><br><sub>Logs mit Verbindungsart und Ort</sub></td>
    <td align="center"><img src="docs/screenshots/04-legende.png" width="230"><br><sub>Apps mit Tracker-Bewertung</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/05-server.png" width="230"><br><sub>Server mit Land und Datenmenge</sub></td>
    <td align="center"><img src="docs/screenshots/06-detail.png" width="230"><br><sub>Was wurde gesendet</sub></td>
    <td align="center"><img src="docs/screenshots/07-verlauf.png" width="230"><br><sub>Verlauf, Hintergrundverkehr, Wochenvergleich</sub></td>
    <td align="center"><img src="docs/screenshots/08-sperren.png" width="230"><br><sub>Sperren und Regeln</sub></td>
  </tr>
</table>

## Funktionen

| Bereich | Was NetMap kann |
|---|---|
| Karte | Verbindungen als Punkte nach App-Farbe oder Zweck, Heatmap, Linien, Gruppierung beim Herauszoomen, flüssig auch bei sehr vielen Punkten |
| Server | Ansicht nach Server mit Land, Verbindungsarten (HTTPS, QUIC, HTTP, DNS, Push …), Apps und Datenmenge hoch und runter |
| Zweck | Jede Verbindung bekommt einen Zweck: Werbung, Tracker, Analyse, Update, Cloud. Die Regeln liegen in `app/src/main/assets/purposes.tsv` |
| Tracker-Bewertung | Automatische Bewertung von 0 bis 100 je App, aus dem Anteil der Verbindungen und Daten zu Werbung, Tracker und Analyse |
| Was wurde gesendet | Zielname, Verbindungsart, ALPN, bei unverschlüsseltem HTTP die erste Anfragezeile. Verschlüsselten Inhalt entschlüsselt NetMap nicht |
| Sperren | Pro App, IP, Land oder Domain. Blockliste oder Allowlist. Nur WLAN oder Mobilfunk, nur im Vordergrund oder Hintergrund, Zeitplan, Ablauf. Listen-Import (Hosts-Format, Domainzeilen, AdBlock-Zeilen) |
| Fragen | Auf Wunsch eine Benachrichtigung bei einer neuen Verbindung mit „Sperren“ und „Erlauben“ (standardmäßig aus) |
| Verlauf | Zeitleiste, Filter „Handy gesperrt“ und „Nur Hintergrund“, Hintergrundverkehr je App, Vergleich dieser Woche mit der letzten |
| Mobilfunk | Verbrauch je App seit Monatsbeginn, optionale Warnung bei einem Limit (standardmäßig aus) |
| Berichte | Optionaler Wochenbericht als Benachrichtigung (standardmäßig aus) |
| Export | CSV und JSON der Logs. Optional ein PCAP-Mitschnitt (kürzt Pakete auf 96 Byte, standardmäßig aus) |
| Bedienung | Widget und Schnellkachel zum Ein- und Ausschalten, Zähler für Verbindungen |
| DNS | Upstream per UDP oder verschlüsselt über TLS (DoT) |
| Speicher | Anzeige des Speicherverbrauchs, automatisches Löschen nach Wunsch (standardmäßig aus) |

## Funktionsweise

NetMap startet ein lokales VPN (`VpnService`). Es gibt zwei Modi.

| Modus | Was durch den Tunnel läuft | Was NetMap sieht | Akku |
|---|---|---|---|
| Nur DNS (Phase 1) | nur die virtuelle DNS-Adresse `10.111.222.53` (+ IPv6) | App, angefragte Domain, aufgelöste IPs | sehr gering |
| Alle Verbindungen (Phase 2) | aller Verkehr außer lokalen Netzen | jede TCP/UDP/ICMP-Verbindung: Ports, Bytes hoch/runter, Dauer, Status, SNI/Host | gering bis mittel |

### Ablauf eines Pakets

1. Eine App sendet ein Paket. Android leitet es ins TUN-Gerät von NetMap.
2. Der Lese-Thread holt es in einen Puffer aus einem festen Pool.
3. Der Engine-Thread zerlegt es (IPv4/IPv6, UDP/TCP/ICMP) und ordnet es einer Sitzung zu.
4. Die Sitzung öffnet einen echten Socket zum Ziel. NetMap selbst ist vom VPN ausgenommen (`addDisallowedApplication` + `protect()`).
5. Antworten baut die Engine als IP-Paket mit korrekten Prüfsummen zurück ins TUN.
6. Der Recorder ermittelt die App (`getConnectionOwnerUid`), Domain (DNS-Antwort oder SNI) und Ort (DB-IP) und schreibt gebündelt in Room.

### Eigener Netzwerk-Stack (Phase 2)

- Kotlin, kein nativer Code. Grund: reproduzierbar baubar, auf der JVM testbar.
- TCP: Handshake, Fenster, FIN/RST in beide Richtungen, Neuübertragung (Go-Back-N), Fensterprobe.
- Ohne Window-Scaling und SACK. Der Weg App ↔ TUN ist lokal, 32 KB Puffer je Richtung reichen.
- UDP: eine `DatagramChannel`-Sitzung pro Fluss. DNS-Sitzungen enden nach der Antwort.
- ICMP-Echo (Ping) über unprivilegierte Ping-Sockets.
- Keine Allokation pro Paket. Gemessen: 2,9 Byte pro Paket im Schnitt (`EngineBenchmarkTest`).
- Servername: TLS-ClientHello über mehrere Segmente (SNI) oder HTTP-Host.

## Grenzen

- DNS-Modus: DNS über HTTPS (DoH) und fest eingebaute IP-Adressen sind unsichtbar.
- DNS-Modus: Android speichert DNS-Antworten zwischen. Wiederholte Verbindungen erscheinen nur einmal.
- „Privates DNS“ (DNS-over-TLS) verdeckt Abfragen. Für volle Abdeckung ausschalten.
- Vollmodus: QUIC/HTTP3 verschlüsselt den Servernamen. Die Domain kommt dann nur aus der DNS-Zuordnung.
- Vollmodus: Eingehende Verbindungen (Server-Sockets) laufen nicht durch das VPN. Sichtbar ist nur der Antwortverkehr.
- Ping (ICMP) hat keine App-Zuordnung. Android liefert dafür keine UID.
- Orte sind ungefähr: IP-Geolokalisierung zeigt oft den Sitz des Netzbetreibers oder des CDN-Knotens.
- Nur ein VPN gleichzeitig: Ein anderes VPN beendet NetMap und umgekehrt.

## Installation

### Fertige APK

1. Unter [Releases](../../releases) die Datei `NetMap-<Version>.apk` laden. Die Prüfsumme steht in der Release-Beschreibung.
2. Installation aus unbekannten Quellen für den Browser oder Dateimanager erlauben.
3. App öffnen, Einrichtung durchgehen, „Start“ tippen, VPN-Anfrage bestätigen.

Die Release-APK ist mit einem Entwicklungsschlüssel des Build-Servers signiert. Jede Version hat deshalb eine andere Signatur, und Android erlaubt ein Update nur bei gleicher Signatur. Deinstalliere die alte Version vor einem Update (die Logs gehen dann verloren). Mit einem festen Schlüssel als Repository-Secret (siehe `.github/workflows/build.yml`) bleiben Updates möglich.

### Selbst bauen

Voraussetzungen: JDK 17 oder neuer, Android SDK (Plattform 37).

```sh
./gradlew test assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Signatur:

| Fall | Ergebnis |
|---|---|
| Umgebungsvariablen `NETMAP_KEYSTORE_FILE`, `NETMAP_KEYSTORE_PASSWORD`, `NETMAP_KEY_ALIAS`, `NETMAP_KEY_PASSWORD` gesetzt | mit eigenem Schlüssel signiert |
| keine Variablen | mit dem lokalen Debug-Schlüssel signiert (installierbar, nicht für Veröffentlichung) |
| `-Pnetmap.unsigned=true` oder `NETMAP_UNSIGNED=1` | unsigniert (zum Signieren mit eigenem Werkzeug) |

Ein Wechsel des Schlüssels erfordert Deinstallation (Android prüft die Signatur bei Updates).

### Tests

| Befehl | Inhalt |
|---|---|
| `./gradlew test` | über 80 JVM-Tests: Parser, Fuzzing, Prüfsummen, TCP/UDP-Engine gegen echte Sockets (auch IPv6, Sperren, DNS), Regel-Logik, Zweck-Zuordnung, PCAP, Recorder, GeoIP, Repository, Export |
| `./gradlew connectedDebugAndroidTest` | auf Gerät/Emulator: SQL-Abfragen, VPN-Start mit DNS-Erfassung, Widget-Layout |

### CI

`.github/workflows/build.yml` führt bei jedem Push die Tests aus und baut eine APK (Artefakt `netmap-apk`). Diese APK ist nur zum Testen.

## Xiaomi / HyperOS

HyperOS beendet Hintergrund-Apps sehr streng. Ohne diese Einstellungen stoppt die Aufzeichnung.

| Einstellung | Wo | Wert |
|---|---|---|
| Autostart | Sicherheit → Berechtigungen → Autostart → NetMap | an |
| Akkusparmodus | Einstellungen → Apps → NetMap → Akkusparmodus | Keine Einschränkungen |
| Durchgehend aktives VPN | Einstellungen → Verbindung → VPN → NetMap | an (optional, am zuverlässigsten) |
| Privates DNS | Einstellungen → Verbindung → Privates DNS | aus (für DNS-Modus) |
| App sperren | Letzte Apps → NetMap gedrückt halten → Schloss | optional |

Die Einrichtung beim ersten Start öffnet die passenden Bildschirme direkt. Später: Einstellungen → Gerät & Akku.

## Datenschutz

- Alle Einträge liegen in einer Room-Datenbank im privaten App-Speicher.
- Sicherungen (Cloud und Gerät-zu-Gerät) sind ausgeschlossen.
- Automatisches Löschen alter Einträge ist einstellbar (standardmäßig aus).
- NetMap selbst verbindet sich nur mit:
  - `download.db-ip.com` – GeoIP-Datenbank, nur auf Wunsch.
  - `tile.openstreetmap.org` – Kartenbilder.
  - `208.67.222.222` (OpenDNS) – öffentliche IP für den eigenen Standort, nur wenn eingeschaltet.
  - Der eingestellte DNS-Server (Standard Quad9, `9.9.9.9`), auch verschlüsselt über TLS, wenn du DoT wählst.

## Akkuverbrauch messen

- In der App: Einstellungen → Leistung zeigt CPU-Zeit, Pakete und Verbindungen.
- Genau: `adb shell dumpsys batterystats --reset`, eine Stunde normal nutzen, dann `adb shell dumpsys batterystats org.netmap`.

## Aufbau

| Modul | Inhalt |
|---|---|
| `:core:model` | Datenklassen (ConnectionEvent, Rule, Filter), Regel-Logik (`RuleEngine`), Zweck-Zuordnung, Tracker-Bewertung, `GeoResolver`-Interface |
| `:core:data` | Room, DAO, Repository-Interfaces und -Implementierung, Einstellungen, Export |
| `:core:ui` | Theme (hell/dunkel, Material You), App-Farben, Flaggen, Formatierung |
| `:capture` | VpnService, Paket-Parser, TCP/UDP/ICMP-Engine, Sperr-Eingriff, DNS-Weiterleitung (UDP/DoT), PCAP-Schreiber, Recorder, UID→App |
| `:geo` | MMDB-Resolver (maxmind-db), Download mit Fortsetzung, öffentliche IP |
| `:feature:map` | Karte (osmdroid), Clustering, Puls, Linien, Bottom-Sheet |
| `:feature:logs` | Logs mit Paging, Suche, Detail („Was wurde gesendet“), Whois-Links, Export |
| `:feature:legend` | Apps, Länder und Server, Filter, Sortierung, Zeitraum, Verlauf, Wochenvergleich |
| `:app` | Start, Navigation, manuelle Dependency Injection, Einstellungen, Sperr-Regeln, Widget, Schnellkachel |

Module kennen sich nur über Interfaces aus `:core`. Feature-Module kennen sich gegenseitig nicht.

## Lizenz

NetMap steht unter der [PolyForm Noncommercial License 1.0.0](LICENSE).

| Erlaubt | Verboten |
|---|---|
| Privat benutzen, ausprobieren, studieren | Kommerzielle Nutzung jeder Art |
| Quelltext lesen und für den eigenen Gebrauch ändern | Verkaufen, Weiterverkaufen, Einbauen in ein bezahltes Produkt oder einen bezahlten Dienst |
| Nichtkommerzielle Weitergabe (mit Lizenztext) | Vertrieb gegen Entgelt |

Wichtig:

- Das ist eine „source-available“-Lizenz. Sie ist **keine Open-Source-Lizenz im Sinne der Open Source Initiative**, weil sie kommerzielle Nutzung ausschließt.
- Deshalb ist NetMap nicht in F-Droid, dessen Katalog nur freie Lizenzen akzeptiert.
- Der verbindliche Text ist die englische Lizenzdatei. Bei Fragen zu kommerzieller Nutzung bitte vorher beim Eigentümer melden (Issue im Repository).

## Lizenzen und Datenquellen

Für die Bestandteile gelten ihre eigenen Lizenzen.

| Bestandteil | Lizenz |
|---|---|
| NetMap | PolyForm Noncommercial 1.0.0 (`LICENSE`) |
| DB-IP „IP to City Lite“ | CC BY 4.0 – „IP Geolocation by DB-IP“, https://db-ip.com |
| OpenStreetMap-Kartendaten | ODbL 1.0 – © OpenStreetMap-Mitwirkende |
| osmdroid | Apache 2.0 |
| MaxMind DB Reader | Apache 2.0 |
| AndroidX, Jetpack Compose, Room, Paging, Navigation | Apache 2.0 |
| Kotlin, kotlinx.coroutines | Apache 2.0 |

Die GeoIP-Datenbank liegt nicht im Repository. Die App lädt sie beim ersten Start (ca. 60 MB) und auf Wunsch monatlich neu.
Die Kartenbilder kommen vom öffentlichen OpenStreetMap-Server. Beachte dessen [Nutzungsrichtlinie](https://operations.osmfoundation.org/policies/tiles/).
