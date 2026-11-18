# NetMap

Android-App, die auf einer Weltkarte zeigt, wohin das Handy Verbindungen aufbaut –
nach App, Land, Domain und Zeit. Alles bleibt auf dem Gerät.

- Kein Root, kein Konto, keine Cloud, kein Tracking, keine Werbung, keine Google-Dienste.
- Lizenz: GPL-3.0-or-later. Nur freie Abhängigkeiten, F-Droid-tauglich.
- Android 10 bis 17 (minSdk 29, targetSdk 36).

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

1. `app-release.apk` aufs Handy laden.
2. Installation aus unbekannten Quellen für den Browser oder Dateimanager erlauben.
3. App öffnen, Einrichtung durchgehen, „Start“ tippen, VPN-Anfrage bestätigen.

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
| `-Pnetmap.unsigned=true` oder `NETMAP_UNSIGNED=1` | unsigniert (für F-Droid) |

Ein Wechsel des Schlüssels erfordert Deinstallation (Android prüft die Signatur bei Updates).

### Tests

| Befehl | Inhalt |
|---|---|
| `./gradlew test` | 54 JVM-Tests: Parser, Fuzzing, Prüfsummen, TCP/UDP-Engine gegen echte Sockets, Recorder, GeoIP, Repository, Export |
| `./gradlew connectedDebugAndroidTest` | auf Gerät/Emulator: SQL-Abfragen, VPN-Start mit DNS-Erfassung, Widget-Layout |

### CI (Codeberg/Forgejo)

`.forgejo/workflows/build.yml` baut bei jedem Push Tests und signierte Release-APK (Artefakt `netmap-release-apk`).
Secrets: `NETMAP_KEYSTORE_BASE64`, `NETMAP_KEYSTORE_PASSWORD`, `NETMAP_KEY_ALIAS`, `NETMAP_KEY_PASSWORD`.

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
- Automatische Bereinigung nach 30 Tagen (einstellbar).
- NetMap selbst verbindet sich nur mit:
  - `download.db-ip.com` – GeoIP-Datenbank, nur auf Wunsch.
  - `tile.openstreetmap.org` – Kartenbilder.
  - `208.67.222.222` (OpenDNS) – öffentliche IP für den eigenen Standort, nur wenn eingeschaltet.

## Akkuverbrauch messen

- In der App: Einstellungen → Leistung zeigt CPU-Zeit, Pakete und Verbindungen.
- Genau: `adb shell dumpsys batterystats --reset`, eine Stunde normal nutzen, dann `adb shell dumpsys batterystats org.netmap`.

## Aufbau

| Modul | Inhalt |
|---|---|
| `:core:model` | Datenklassen (ConnectionEvent, GeoInfo, AppInfo, Filter), `GeoResolver`-Interface |
| `:core:data` | Room, DAO, Repository-Interfaces und -Implementierung, Einstellungen, Export |
| `:core:ui` | Theme (hell/dunkel, Material You), App-Farben, Flaggen, Formatierung |
| `:capture` | VpnService, Paket-Parser, TCP/UDP/ICMP-Engine, Recorder, UID→App |
| `:geo` | MMDB-Resolver (maxmind-db), Download mit Fortsetzung, öffentliche IP |
| `:feature:map` | Karte (osmdroid), Clustering, Puls, Linien, Bottom-Sheet |
| `:feature:logs` | Logs mit Paging, Suche, Detail, Whois-Links, Export |
| `:feature:legend` | Apps und Länder, Filter, Sortierung, Zeitraum |
| `:app` | Start, Navigation, manuelle Dependency Injection, Einstellungen, Widget |

Module kennen sich nur über Interfaces aus `:core`. Feature-Module kennen sich gegenseitig nicht.

## Lizenzen und Datenquellen

| Bestandteil | Lizenz |
|---|---|
| NetMap | GPL-3.0-or-later (`LICENSE`) |
| DB-IP „IP to City Lite“ | CC BY 4.0 – „IP Geolocation by DB-IP“, https://db-ip.com |
| OpenStreetMap-Kartendaten | ODbL 1.0 – © OpenStreetMap-Mitwirkende |
| osmdroid | Apache 2.0 |
| MaxMind DB Reader | Apache 2.0 |
| AndroidX, Jetpack Compose, Room, Paging, Navigation | Apache 2.0 |
| Kotlin, kotlinx.coroutines | Apache 2.0 |

Die GeoIP-Datenbank liegt nicht im Repository. Die App lädt sie beim ersten Start (ca. 60 MB) und auf Wunsch monatlich neu.
