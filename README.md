# NAS Mixes

Android-App, die MP3s von einer Samba-Freigabe scannt, nach ID3-Genre täglich neue Mixe von ca. einer Stunde zusammenstellt und sie für die Offline-Wiedergabe aufs Gerät lädt.

## Bauen

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest      # Mix-Generator + Genre-Normalisierung
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # R8-minifiziert, mit Debug-Key signiert
```

compileSdk ist 37.1 (wird von Compose 1.13 / Coil 3.7 verlangt; AGP lädt die Plattform automatisch), targetSdk 37, minSdk 31.

## Einrichtung in der App

Einstellungen → Samba-Freigabe. Ins Server-Feld kann auch eine komplette URL wie `smb://nas.local/Musik/Alben` oder `192.168.1.10:445/Musik` – sie wird beim Speichern/Testen in Server, Freigabe und Unterordner zerlegt. Das Passwort wird mit einem AES-Schlüssel aus dem Android Keystore verschlüsselt (StrongBox, falls vorhanden, sonst TEE).

**Transportsicherheit:** Standardmäßig ist „Nur verschlüsselte Verbindung“ aktiv – die App spricht dann nur SMB 3.x, verlangt Signierung und bricht ab, wenn die Sitzung nicht verschlüsselt ist. Der Verbindungstest zeigt Protokoll und Cipher (z. B. „SMB 3.1.1, verschlüsselt (AES-128-GCM)“). Serverseitig dazu in der `smb.conf`: `server min protocol = SMB3` und `server smb encrypt = required`. Für Zugriff nur zum Lesen einen eigenen Samba-Benutzer mit `read list` anlegen.

## Aufbau

| Bereich | Dateien |
|---|---|
| Mix-Algorithmus (reines Kotlin, getestet) | `domain/MixGenerator.kt`, `domain/GenreNormalizer.kt` |
| SMB (smbj) | `data/smb/SmbSource.kt`, `data/smb/SmbMediaDataSource.kt` (Tags lesen ohne Volldownload) |
| Sync | `work/SyncWorker.kt` (Scan → Mixe → Download → alte Mixe ersetzen), `work/SyncScheduler.kt` (nachts, WLAN) |
| Live Updates | `work/SyncNotifications.kt` (`ProgressStyle`, Semantic Colors ab Android 17) |
| Wiedergabe | `playback/PlaybackService.kt` (Media3 `MediaLibraryService`, Fortsetzen nach Neustart) |
| UI | `ui/` – Compose, Material 3 Expressive, Predictive Back |

## Hinweise

- Downloads lesen in 64-KB-Blöcken und nie über das Dateiende hinaus – das ist kompatibel auch mit älteren NAS-Firmwares/SMB 2.0.2.
- Die Medien-Anzeige an der Kamera / in der Statusleiste steuert Android selbst über die MediaSession; Apps können dafür keinen eigenen Chip anfordern. Als Live Update (Statusleisten-Chip) erscheint der Download-Fortschritt.
- Ein Genre mit weniger als ~57 Minuten Musik ergibt einen entsprechend kürzeren Mix.
