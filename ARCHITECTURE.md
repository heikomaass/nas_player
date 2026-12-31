# Architektur von NAS Mixes

NAS Mixes ist eine Android-App. Sie liest MP3s von einer Samba-Freigabe, stellt daraus etwa einstündige Mixe nach Genre zusammen, lädt diese aufs Gerät und spielt sie offline ab.

Dieses Dokument beschreibt den Aufbau der App. Die Diagramme sind in [Mermaid](https://mermaid.js.org/) geschrieben, GitHub stellt sie direkt als Grafik dar.

> [!NOTE]
> Wie man die App baut und einrichtet, steht in der [README](README.md). Hier geht es nur um die Struktur des Codes.

## Inhalt

1. [Überblick](#überblick)
2. [Schichten und Pakete](#schichten-und-pakete)
3. [Abhängigkeiten zwischen den Klassen](#abhängigkeiten-zwischen-den-klassen)
4. [Datenmodell](#datenmodell)
5. [Synchronisierung: vom NAS zum Mix](#synchronisierung-vom-nas-zum-mix)
6. [Lebenszyklus einer Playlist](#lebenszyklus-einer-playlist)
7. [Wiedergabe](#wiedergabe)
8. [Likes](#likes)
9. [Oberfläche und Navigation](#oberfläche-und-navigation)
10. [Sicherheit](#sicherheit)
11. [Dateien auf dem Gerät](#dateien-auf-dem-gerät)
12. [Technik im Überblick](#technik-im-überblick)

---

## Überblick

Die App hat zwei Seiten: **Hintergrundarbeit** (Scannen, Mixe bauen, Herunterladen) und **Wiedergabe**. Beide teilen sich eine lokale Datenbank. Die Wiedergabe braucht kein Netzwerk, sie spielt nur Dateien ab, die schon auf dem Gerät liegen.

```mermaid
flowchart LR
    NAS[("🗄️ Samba-Freigabe<br/>MP3s mit ID3-Tags")]

    subgraph Phone["📱 Android-Gerät"]
        direction TB
        Sync["⚙️ SyncWorker<br/>(WorkManager)"]
        DB[("🗃️ Room-Datenbank<br/>Titel · Playlists")]
        Files[("📁 filesDir<br/>music/ · covers/ · art/")]
        UI["🖼️ Compose-Oberfläche"]
        Service["🎵 PlaybackService<br/>(Media3)"]
        System["🔔 System-UI<br/>Benachrichtigung · Sperrbildschirm<br/>Schnelleinstellungen · Bluetooth"]
    end

    NAS -- "SMB 3, verschlüsselt<br/>Tags lesen · MP3s laden" --> Sync
    Sync -- "Titel, Mixe, Status" --> DB
    Sync -- "MP3s, Cover" --> Files
    DB -- "Flows" --> UI
    UI -- "MediaController" --> Service
    Files -- "lokale Dateien" --> Service
    Service -- "MediaSession" --> System
```

---

## Schichten und Pakete

Der Code liegt im Paket `de.maass.nasmixes`. Die Schichten hängen nur nach unten voneinander ab: Die Oberfläche kennt die Datenschicht, umgekehrt nicht.

```mermaid
flowchart TB
    subgraph ui["ui/ — Oberfläche (Jetpack Compose)"]
        direction LR
        home["home/"]
        genres["genres/"]
        playlist["playlist/"]
        player["player/"]
        settingsUi["settings/"]
        components["components/"]
        theme["theme/"]
    end

    subgraph playback["playback/ — Wiedergabe"]
        direction LR
        PlaybackService
        PlayerConnection
        ActiveQueue
        PlaceholderArt
    end

    subgraph work["work/ — Hintergrund & Anwendungslogik"]
        direction LR
        SyncWorker
        SyncScheduler
        LibraryScanner
        MixRepository
        Downloader
        PlaylistEditor
        LikesRepository
        SyncNotifications
    end

    subgraph domain["domain/ — reine Logik, ohne Android"]
        direction LR
        MixGenerator
        MixPlan
        MixAllocation
        GenreNormalizer
        MixText
    end

    subgraph data["data/ — Datenquellen"]
        direction LR
        db["db/<br/>Room"]
        smb["smb/<br/>smbj"]
        settingsData["settings/<br/>DataStore · Keystore"]
    end

    di["di/AppModule<br/>(Hilt)"]

    ui --> playback
    ui --> work
    playback --> work
    work --> domain
    work --> data
    playback --> data
    di -.stellt bereit.-> data
```

| Paket | Aufgabe | Wichtige Dateien |
|---|---|---|
| `data/db` | Lokale Datenbank: Titel, Genres, Playlists | `Entities.kt`, `Daos.kt`, `AppDatabase.kt` |
| `data/smb` | Zugriff auf die Samba-Freigabe, Verschlüsselungsprüfung, Netzwerk-Berechtigung | `SmbSource.kt`, `SmbMediaDataSource.kt`, `LocalNetworkAccess.kt` |
| `data/settings` | Einstellungen und verschlüsseltes Passwort | `SettingsRepository.kt`, `CredentialCipher.kt` |
| `domain` | Mix-Algorithmus, Planung und Verteilung der Mixe auf Genres, Genre-Erkennung, ohne Android-Abhängigkeiten (Unit-Tests) | `MixGenerator.kt`, `MixPlan.kt`, `MixAllocation.kt`, `GenreNormalizer.kt`, `MixText.kt` |
| `work` | Sync-Ablauf, Scannen, Herunterladen, Playlists bearbeiten, Likes | `SyncWorker.kt`, `LibraryScanner.kt`, `Downloader.kt`, `MixRepository.kt`, `PlaylistEditor.kt`, `LikesRepository.kt` |
| `playback` | Player-Dienst, Verbindung der Oberfläche zum Player, Ersatz-Cover | `PlaybackService.kt`, `PlayerConnection.kt`, `ActiveQueue.kt`, `PlaceholderArt.kt` |
| `ui` | Bildschirme, ViewModels, Gesten, Theme | `AppRoot.kt`, `*Screen.kt`, `*ViewModel.kt` |
| `di` | Hilt-Modul für Datenbank, DAOs und WorkManager | `AppModule.kt` |

---

## Abhängigkeiten zwischen den Klassen

Alle Klassen werden über **Hilt** verbunden (Konstruktor-Injektion). Das Diagramm zeigt, welche Klassen der Anwendungslogik von wem benutzt werden. Die Zugriffe auf die Datenquellen stehen darunter in einer Tabelle, damit das Bild lesbar bleibt.

```mermaid
flowchart TB
    subgraph VM["ViewModels (ui/)"]
        direction LR
        HomeVM[HomeViewModel]
        GenresVM[GenresViewModel]
        PlaylistVM[PlaylistViewModel]
        PlayerVM[PlayerViewModel]
        SettingsVM[SettingsViewModel]
    end

    subgraph Bg["Hintergrund (work/)"]
        direction LR
        Scheduler[SyncScheduler] --> Worker[SyncWorker]
        Worker --> Scanner[LibraryScanner]
        Worker --> MixRepo[MixRepository]
        Worker --> Downloader
    end

    subgraph Edit["Bearbeiten (work/)"]
        direction LR
        Likes[LikesRepository] --> Editor[PlaylistEditor]
    end

    subgraph Play["Wiedergabe (playback/)"]
        direction LR
        Conn[PlayerConnection] -. MediaController .-> Service[PlaybackService]
        Service --> Queue[ActiveQueue]
    end

    HomeVM --> Scheduler
    HomeVM --> Conn
    GenresVM --> MixRepo
    GenresVM --> Scheduler
    PlaylistVM --> Conn
    PlaylistVM --> Editor
    PlaylistVM --> Likes
    PlaylistVM --> Scheduler
    PlayerVM --> Likes
    SettingsVM --> Scheduler
    SettingsVM --> Downloader
    Editor --> Downloader
    Service --> Likes
    Downloader --> Queue
```

**Wer greift auf welche Datenquelle zu:**

| Klasse | `TrackDao` | `PlaylistDao` | `SettingsRepository` | `SmbSource` |
|---|:-:|:-:|:-:|:-:|
| `HomeViewModel` | | ✓ | | |
| `GenresViewModel` | | | ✓ | |
| `PlaylistViewModel` | | ✓ | | |
| `SettingsViewModel` | | | ✓ | ✓ |
| `SyncWorker` | | ✓ | ✓ | ✓ |
| `LibraryScanner` | ✓ | | | |
| `MixRepository` | ✓ | ✓ | | |
| `Downloader` | ✓ | ✓ | | |
| `PlaylistEditor` | | ✓ | | |
| `LikesRepository` | ✓ | ✓ | | |
| `PlaybackService` | ✓ | | | |

---

## Datenmodell

Die Datenbank (`AppDatabase`, Room) hat vier Tabellen. Ein Titel wird über seinen **Pfad in der Freigabe** eindeutig erkannt. Ein Titel kann in mehreren Playlists stehen, seine Datei liegt trotzdem nur einmal auf dem Gerät.

```mermaid
erDiagram
    tracks ||--o{ track_genres : "hat Genres"
    tracks ||--o{ playlist_tracks : "steht in"
    playlists ||--o{ playlist_tracks : "enthält"

    tracks {
        string path PK "Pfad in der Freigabe"
        long size "für den inkrementellen Scan"
        long lastModified "für den inkrementellen Scan"
        string title
        string artist
        string album
        string genreRaw "ID3-Genre wie gelesen"
        long durationMs
        string coverPath "extrahiertes Cover, optional"
        string localPath "heruntergeladene Datei, null = nicht auf dem Gerät"
        long lastMixedAt "für frische Mixe"
    }
    track_genres {
        string path FK
        string genre "normalisiert, z. B. (17) → Rock"
    }
    playlists {
        long id PK
        string name
        string subtitle "Künstlerzeile"
        string genres "mit | getrennt"
        enum kind "GENRE · COMBINED · CUSTOM · LIKES"
        long createdAt
        long generation "Nummer der Neuerstellung"
        bool pinned
        enum status "PENDING · DOWNLOADING · READY · FAILED"
        long totalDurationMs
        int trackCount
        string coverPaths "bis zu 4, für die Collage"
        int downloadedCount
    }
    playlist_tracks {
        long playlistId PK, FK
        int position PK
        string trackPath FK
    }
```

**Arten von Playlists (`PlaylistKind`):**

| Art | Entsteht durch | Wird bei der Neuerstellung ersetzt? |
|---|---|---|
| `GENRE` | Sync: ein oder mehrere Mixe pro gewähltem Genre, je nach Musikmenge | ja, außer angepinnt |
| `COMBINED` | Sync: „Dein Mix“ aus allen gewählten Genres | ja, außer angepinnt |
| `CUSTOM` | „Mix erstellen“ auf dem Genres-Bildschirm | nein |
| `LIKES` | Herz-Button, eine Playlist pro Kalendermonat | nein |

Die Einstellungen liegen nicht in der Datenbank, sondern in **DataStore** (`SettingsRepository`): SMB-Zugang, gewählte Genres, Intervall und Bedingungen der Neuerstellung. Das Passwort ist mit einem Schlüssel aus dem Android Keystore verschlüsselt.

---

## Synchronisierung: vom NAS zum Mix

Der `SyncWorker` läuft über **WorkManager**, entweder regelmäßig (standardmäßig täglich, nur im WLAN, optional nur beim Laden) oder sofort über „Neu mischen“. Es gibt drei Modi:

- `MODE_FULL`: scannen, neue Mixe bauen, herunterladen, alte Mixe ersetzen
- `MODE_SCAN`: nur die Bibliothek scannen
- `MODE_DOWNLOAD`: nur ausstehende Playlists laden (z. B. einen gerade erstellten eigenen Mix)

```mermaid
sequenceDiagram
    autonumber
    participant WM as WorkManager
    participant W as SyncWorker
    participant S as SmbSource
    participant NAS as Samba-Freigabe
    participant Sc as LibraryScanner
    participant M as MixRepository
    participant G as MixGenerator
    participant D as Downloader
    participant DB as Room

    WM->>W: doWork(MODE_FULL)
    W->>S: open(Einstellungen)
    S->>NAS: Verbindung SMB 3.x, Verschlüsselung verlangt
    NAS-->>S: Sitzung (z. B. SMB 3.1.1, AES-128-GCM)
    Note over S: Ist die Verbindung unverschlüsselt und<br/>„Nur verschlüsselt“ an → Abbruch

    W->>Sc: scan(handle)
    Sc->>NAS: Verzeichnisse durchlaufen (*.mp3)
    Sc->>DB: bekannte Titel (Pfad, Größe, Änderungszeit)
    loop nur neue oder geänderte Dateien
        Sc->>NAS: Teile der Datei lesen (SmbMediaDataSource)
        Note over Sc: MediaMetadataRetriever liest Tags und Cover,<br/>GenreNormalizer vereinheitlicht das Genre
        Sc->>DB: Titel + Genres speichern
    end

    W->>M: generateMixes(Einstellungen, neue Generation)
    M->>M: MixPlan: Genres, eigene Mixe pro Genre (MixAllocation), „Dein Mix“ ja/nein
    loop pro geplantem Mix (+ „Dein Mix“)
        M->>DB: Kandidaten des Genres
        M->>G: generate(Kandidaten)
        G-->>M: Titelliste ≈ 60 min
        M->>DB: Playlist (PENDING) + Titel
    end

    W->>D: downloadPending()
    loop pro Titel ohne lokale Datei
        D->>NAS: Datei in 64-KB-Blöcken lesen
        D->>D: in .part schreiben, dann umbenennen
        D->>DB: localPath setzen, Fortschritt
    end
    Note over W: Fortschritt als Live Update in der Statusleiste

    alt alle Downloads erfolgreich
        W->>DB: alte Mixe der Arten GENRE/COMBINED löschen (nicht angepinnt)
    else ein Download fehlgeschlagen
        Note over W: alte Mixe bleiben, damit immer etwas offline spielbar ist
    end
    W->>D: cleanup()
    Note over D: löscht Dateien ohne Playlist,<br/>außer Titel in der laufenden Warteschlange
```

### Wie viele Mixe pro Genre?

Die Zahl der Mixe pro Neuerstellung ist einstellbar (4, 6, 8 oder 12, Standard 8). `MixPlan` (in `domain/`) legt fest, was die nächste Neuerstellung anlegt. Der Genres-Bildschirm zeigt genau diesen Plan als Vorschau an.

- **Welche Genres:** die Auswahl auf dem Genres-Bildschirm, ohne Auswahl die vier größten (ohne „Unbekannt“).
- **Eigene Mixe aus:** Pro Genre lässt sich „Eigene Mixe“ abschalten (`MixSettings.noOwnMix`). Das Genre bekommt dann keinen eigenen Mix, seine Titel kommen aber weiter in „Dein Mix“. Hat kein Genre eigene Mixe, wird „Dein Mix“ in jedem Fall angelegt.
- **Wie viele pro Genre:** `MixAllocation` verteilt die Mixe auf die Genres mit eigenen Mixen:

1. Jedes dieser Genres mit Musik bekommt einen Mix, auch wenn das die Zahl übersteigt.
2. Die übrigen Mixe werden einzeln vergeben, jeweils an das Genre mit der meisten Musik pro bisherigem Mix (D'Hondt-Verfahren, wie bei der Sitzverteilung im Parlament).
3. Ein Genre bekommt höchstens so viele Mixe, wie es volle Stunden Musik hat. So wiederholen sich die Titel nicht einfach.

```mermaid
xychart-beta
    title "Beispiel: 8 Mixe, Dance 40 Std., Rock 5 Std., Jazz 3 Std."
    x-axis ["Dance", "Rock", "Jazz"]
    y-axis "Mixe" 0 --> 7
    bar [6, 1, 1]
```

Die Mixe werden reihum angelegt (erst alle ersten, dann alle zweiten …), dadurch ist der Anfang des Karussells auf der Startseite gemischt. Titel, die in dieser Runde schon verwendet wurden, landen weiter hinten, „Dance Mix 2“ unterscheidet sich also von „Dance Mix“.

### Der Mix-Algorithmus

`MixGenerator` (in `domain/`, ohne Android-Abhängigkeiten, mit Unit-Tests) baut aus den Kandidaten eines Genres eine Liste von etwa 60 Minuten:

```mermaid
flowchart TD
    A["Kandidaten des Genres"] --> B["Filtern: 30 s bis 15 min,<br/>Doppelte entfernen"]
    B --> Small{"Alles zusammen<br/>≤ 63 min?"}
    Small -- ja --> Spread
    Small -- nein --> C["Gewichtet mischen:<br/>je öfter ein Titel in letzten Mixen war,<br/>desto weiter hinten landet er.<br/>Bei mehreren Genres: jedes Genre<br/>für sich mischen, dann reihum"]
    C --> D["Der Reihe nach übernehmen, bis ≥ 57 min:<br/>• höchstens 2 Titel pro Künstler<br/>• Gesamtdauer bleibt ≤ 63 min"]
    D --> Short{"unter 57 min?"}
    Short -- "ja (zu wenige Künstler)" --> D2["Noch einmal ohne<br/>Künstler-Grenze"]
    Short -- nein --> Fit
    D2 --> Fit{"Dauer zwischen<br/>57 und 63 min?"}
    Fit -- nein --> Swap["Einen Titel ergänzen oder<br/>einen gegen einen unbenutzten tauschen,<br/>möglichst nah an 60 min"]
    Fit -- ja --> Spread
    Swap --> Spread["Reihenfolge so ordnen, dass<br/>kein Künstler direkt zweimal folgt"]
    Spread --> H(["fertiger Mix"])
```

**Mixe aus mehreren Genres** („Dein Mix“, Einmal-Mixe mit mehreren Genres) nutzen `generateBalanced`: Jedes Genre wird für sich gemischt, dann kommen die Genres reihum dran. Ohne das würde das Genre mit den meisten Titeln fast die ganze Stunde füllen, zumal die Titel kleiner Genres meist schon in deren eigenen Mixen stecken und deshalb nach hinten sortiert werden.

Gibt ein Genre weniger als etwa eine Stunde Musik her, wird der Mix entsprechend kürzer.

---

## Lebenszyklus einer Playlist

```mermaid
stateDiagram-v2
    [*] --> PENDING: Mix erstellt
    PENDING --> DOWNLOADING: Download startet
    DOWNLOADING --> READY: alle Titel lokal
    DOWNLOADING --> FAILED: Fehler (z. B. WLAN weg)
    FAILED --> DOWNLOADING: nächster Sync / „Erneut versuchen“
    READY --> READY: Titel entfernt (PlaylistEditor)
    READY --> [*]: ersetzt bei der nächsten Neuerstellung (GENRE/COMBINED, nicht angepinnt)
    READY --> [*]: vom Nutzer gelöscht (CUSTOM, LIKES, angepinnt)
    READY --> [*]: letzter Like entfernt (LIKES)
    PENDING --> [*]: unfertig beim nächsten Sync verworfen
```

Like-Playlists werden direkt als `READY` angelegt, weil gelikte Titel schon auf dem Gerät liegen.

---

## Wiedergabe

Die Wiedergabe läuft in einem eigenen **`MediaLibraryService`** (Media3). Die Oberfläche spricht nur über einen `MediaController` mit ihm. So laufen Benachrichtigung, Sperrbildschirm, Schnelleinstellungen, Bluetooth-Tasten und die Fortsetzung nach einem Neustart über denselben Weg wie die App.

```mermaid
flowchart LR
    subgraph App["App-Prozess"]
        subgraph UIside["Oberfläche"]
            Screens["Mini-Player · Vollbild-Player<br/>Playlist-Ansicht"]
            Conn["PlayerConnection<br/>StateFlow&lt;PlayerUiState&gt;"]
        end
        subgraph Svc["PlaybackService"]
            Exo["ExoPlayer<br/>Audio-Fokus · Kopfhörer-Ausstecken"]
            Session["MediaLibrarySession<br/>Buttons: ❤️ · 🔀 · 🔁"]
            Queue["ActiveQueue"]
            Prefs["SharedPreferences<br/>Warteschlange + Position"]
        end
    end
    Files[("filesDir/music/*.mp3")]
    Art[("filesDir/art/<br/>Ersatz-Cover")]
    SysUI["System-UI"]

    Screens <--> Conn
    Conn -- "MediaController" --> Session
    Session --- Exo
    Exo -- "liest" --> Files
    Session -- "Metadaten + Cover" --> SysUI
    Art -. "für Titel ohne Cover" .-> Session
    Exo -- "Warteschlange geändert" --> Queue
    Exo -- "Titelwechsel, Pause" --> Prefs
```

**Was der Dienst zusätzlich übernimmt:**

- **Fortsetzen:** Die Warteschlange und die Position werden gespeichert. Nach einem Neustart oder über eine Kopfhörer-Taste spielt die App dort weiter, Titel ohne Datei werden dabei ausgelassen.
- **Schutz beim Aufräumen:** `ActiveQueue` kennt die Titel der laufenden Warteschlange. `Downloader.cleanup()` löscht deren Dateien nicht, auch wenn ihr Mix gerade ersetzt wurde.
- **Fehlende Dateien:** Meldet der Player „Datei nicht gefunden“, entfernt der Dienst alle Einträge ohne Datei aus der Warteschlange und spielt weiter.
- **Ersatz-Cover:** Für Titel ohne Cover rendert `PlaceholderArt` einmalig Farbverläufe als PNG. Die System-UI braucht ein echtes Bild, die App selbst zeichnet ihren Platzhalter direkt.

---

## Likes

Ein Titel gilt als geliked, solange er in irgendeiner Playlist der Art `LIKES` steht. Es gibt keine eigene Tabelle dafür.

```mermaid
flowchart TD
    Start(["❤️ Herz angetippt<br/>Vollbild-Player · Titelmenü · Benachrichtigung"]) --> Q{"Titel schon in<br/>einer LIKES-Playlist?"}
    Q -- nein --> M{"LIKES-Playlist für den<br/>aktuellen Monat vorhanden?"}
    M -- nein --> N["„Likes Dezember 2026“ anlegen<br/>(READY)"]
    M -- ja --> P
    N --> P["Titel oben einfügen,<br/>Zusammenfassung neu berechnen"]
    Q -- ja --> R["Titel aus allen LIKES-Playlists entfernen"]
    R --> E{"Monat jetzt leer?"}
    E -- ja --> X["Monats-Playlist löschen"]
    E -- nein --> S["Zusammenfassung neu berechnen"]
    P --> F["Flow likedPaths aktualisiert<br/>→ Herz in App und Benachrichtigung"]
    X --> F
    S --> F
```

Like-Playlists werden nie automatisch ersetzt. Ihre Dateien bleiben, weil `cleanup()` nur Dateien löscht, die in keiner Playlist mehr stehen.

---

## Oberfläche und Navigation

Die Oberfläche ist komplett in **Jetpack Compose** mit Material 3 Expressive geschrieben. Es gibt eine einzige Activity (`MainActivity`). Die Navigation nutzt Navigation Compose mit typsicheren Routen (`ui/Routes.kt`).

```mermaid
flowchart TB
    Main["MainActivity<br/>Berechtigungen: Benachrichtigungen, lokales Netzwerk"] --> Root["AppRoot<br/>Scaffold · NavigationBar · Mini-Player"]

    Root --> NavHost{{"NavHost"}}
    NavHost --> Home["HomeRoute<br/>Deine Mixe · Schnellauswahl<br/>Deine Likes · Behalten"]
    NavHost --> Genres["GenresRoute<br/>Genre-Chips · Vorschau mit „Eigene Mixe“<br/>Einmal-Mix · Neu mischen"]
    NavHost --> Settings["SettingsRoute<br/>SMB-Zugang · Verbindungstest<br/>Intervall · Speicher"]
    NavHost --> Playlist["PlaylistRoute(id)<br/>Titelliste · Anpinnen · Löschen"]

    Home -- "Mix antippen" --> Playlist
    Genres -- "Mix erstellt" --> Playlist

    Root --> Mini["Mini-Player"]
    Mini -- "antippen / nach oben wischen" --> Full["Vollbild-Player<br/>(Overlay über allem)"]
    Full -- "nach unten wischen / Zurück" --> Mini
    Full --> QueueSheet["Warteschlange<br/>(Bottom Sheet)"]
```

Jeder Bildschirm hat ein eigenes **ViewModel** (Hilt). Die ViewModels lesen die Datenbank als `Flow` und geben einen `StateFlow` an die Oberfläche weiter. Die Bildschirme halten außer Animations- und Gestenzustand keine eigenen Daten.

**Gesten:**

| Wo | Geste | Ergebnis | Code |
|---|---|---|---|
| Mini-Player | nach oben wischen | Vollbild-Player öffnen | `PlayerViews.kt` |
| Vollbild-Player | nach unten wischen | schließen | `AppRoot.kt` |
| Playlist-Kopf (Cover) | nach unten ziehen | zurück zur Übersicht | `PullDownToDismiss.kt` |
| Titel in der Liste | nach links wischen | aus dem Mix entfernen (mit Rückgängig) | `PlaylistScreen.kt` |
| Titel in der Liste | lange drücken | Menü: Gefällt mir · Entfernen | `PlaylistScreen.kt` |
| überall | Zurück-Geste | Vorschau der vorigen Seite (Predictive Back) | `AppRoot.kt` |

---

## Sicherheit

```mermaid
flowchart LR
    subgraph Device["Gerät"]
        PW["Passwort-Eingabe"] --> Cipher["CredentialCipher<br/>AES-256-GCM"]
        Key["🔑 Schlüssel im Android Keystore<br/>StrongBox, sonst TEE"] --- Cipher
        Cipher --> DS[("DataStore<br/>nur verschlüsselter Text")]
        Perm["Berechtigung<br/>ACCESS_LOCAL_NETWORK<br/>(Android 17)"]
    end
    subgraph Net["Heimnetz"]
        Conn["SMB 3.0 / 3.0.2 / 3.1.1<br/>Verschlüsselung + Signierung verlangt"]
    end
    NAS[("Samba<br/>Benutzer „music“, nur Leserecht")]

    DS -- "beim Verbinden entschlüsselt" --> Conn
    Perm -. "ohne sie: klare Fehlermeldung,<br/>kein Netzwerkzugriff" .-> Conn
    Conn --> NAS
```

- **Passwort:** Es verlässt den Keystore-Schlüssel nie im Klartext Richtung Speicher. Der Schlüssel selbst ist nicht exportierbar.
- **Verbindung:** Mit „Nur verschlüsselte Verbindung“ (Standard) lässt die App nur SMB 3.x zu und bricht ab, wenn der Server nicht verschlüsselt. Der Verbindungstest zeigt Protokoll und Verfahren an.
- **NAS-Seite:** Empfohlen ist ein eigener Samba-Benutzer nur mit Leserecht und `server smb encrypt = required`. Die nötigen `smb.conf`-Einträge nennt die README.

---

## Dateien auf dem Gerät

Alles liegt im privaten App-Speicher (`filesDir`), andere Apps haben keinen Zugriff.

```mermaid
flowchart LR
    root["filesDir/"] --> music["music/<br/>&lt;sha1(Pfad)&gt;.mp3<br/>heruntergeladene Titel"]
    root --> covers["covers/<br/>&lt;sha1&gt;.jpg<br/>aus den Tags extrahierte Cover"]
    root --> art["art/<br/>placeholder_v2_0…5.png<br/>Ersatz-Cover für die System-UI"]
    root --> ds["datastore/<br/>Einstellungen"]
    db[("databases/<br/>Room")]
```

**Wann Dateien gelöscht werden:** `Downloader.cleanup()` läuft nach jedem Sync, nach dem Löschen einer Playlist und nach dem Entfernen eines Titels. Es löscht jede MP3, die in keiner Playlist mehr steht und nicht in der laufenden Warteschlange ist, sowie Dateien in `music/`, die die Datenbank nicht kennt.

---

## Technik im Überblick

| Bereich | Technik |
|---|---|
| Sprache, Build | Kotlin 2.4, Gradle Kotlin DSL mit Version Catalog, AGP 9.3, KSP |
| Android | compileSdk 37.1, targetSdk 37, minSdk 31 |
| Oberfläche | Jetpack Compose, Material 3 Expressive (1.5), Dynamic Color, Navigation Compose, Coil 3 |
| Wiedergabe | Media3 1.11 (ExoPlayer, MediaLibraryService, MediaController) |
| Daten | Room 2.8, DataStore, Android Keystore |
| Hintergrund | WorkManager, Live Updates (`ProgressStyle`) für den Fortschritt |
| Netzwerk | smbj 0.15 (SMB 2/3) |
| Abhängigkeiten | Hilt 2.61 |
| Tests | JUnit für `MixGenerator`, `MixPlan`, `MixAllocation` und `GenreNormalizer` (`app/src/test/`) |
