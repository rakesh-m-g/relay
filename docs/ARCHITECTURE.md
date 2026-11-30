# Architecture

How Relay is put together: the modules, how a song gets from a Telegram chat to your speakers, how
devices stay in sync, and the rules that keep the shared code portable.

## Modules

```mermaid
flowchart TB
    shared["<b>shared/</b><br/>pure Kotlin core<br/>Telegram · Library · Music · Collections<br/>Lyrics · Sync · Import · Groups"]
    jvm["<b>shared/src/jvmMain</b><br/>Java-only helpers<br/>(web requests, accents)"]
    app["<b>app/</b><br/>Android phone + TV<br/>Compose · Media3"]
    desktop["<b>desktop/</b><br/>Windows<br/>Compose Desktop · FFmpeg"]
    ios["<b>ios/</b><br/>iPhone<br/>Kotlin Multiplatform"]
    shared --> app
    shared --> desktop
    shared --> ios
    jvm --> app
    jvm --> desktop
```

| Module | Built as | Contains |
|---|---|---|
| `shared/src/main/kotlin` | Source folder compiled into **every** app | The data layer: Telegram sign-in, finding songs, search, mixes, playlists, likes, lyrics, sync, CSV import |
| `shared/src/jvmMain/kotlin` | Source folder compiled into Android and Windows | The few helpers that need Java (HTTP, accent folding); iOS has its own |
| `app/` | Android application | Phone UI, TV UI, playback service, Movies, downloads, the phone–TV link |
| `desktop/` | Compose Desktop application | Windows UI and an FFmpeg-based player |
| `ios/` | Kotlin Multiplatform library (`RelayKit`) | iPhone platform layer and tests; the app is in progress |

`shared/` is a source folder rather than a Gradle module, so each app compiles it with its own
settings. Each app fills in `Platform` (settings store, folders, device name) before anything else runs.

### Inside the Android app

| Package | Job |
|---|---|
| `ui/` | Phone screens: Home, Search, Library, playlists, artists, Now Playing, Connect, Settings |
| `player/` | `PlaybackService` (Media3 session, notification, audio focus), `Playback` (the UI's handle on the player), `TelegramDataSource` (streaming), Smart Shuffle, stats, Android Auto, widgets and tiles |
| `cinema/` | Movies: finding films, metadata (TMDB/OMDb), video player, local stream server for casting, downloads, sync |
| `tv/` | Android TV screens (`TvRoot`, `TvMusic`, `TvNowPlaying`, `TvMovies`) and the phone–TV link (`TvLink`, `TvRemote`, `TvRouteService`) |
| `data/` | Android-only data: offline downloads, sharing |
| `MainActivity` | Opens the TV layout on devices with the leanback feature, the phone layout everywhere else |

## From a chat to your speakers

```mermaid
sequenceDiagram
    participant UI as Screen
    participant P as Playback / PlaybackService
    participant DS as TelegramDataSource
    participant T as TDLib
    participant TG as Telegram servers
    UI->>P: play(songs, start)
    P->>DS: open(tdaudio://fileId?song=chat:message)
    DS->>T: look up the message, getFile
    DS->>T: downloadFile(offset, priority 32)
    T->>TG: fetch parts
    TG-->>T: bytes
    T-->>DS: updateFile (downloaded prefix grows)
    DS-->>P: read() returns bytes as they land
    Note over DS,T: A seek asks TDLib for the new offset first,<br/>so playback jumps ahead of the download
```

1. **Finding songs.** `Library` asks TDLib for audio messages and audio documents in the chats you chose,
   turning each into a `Song` (title, artist, duration, file, artwork). Chats that restrict saving and
   self-destructing media are skipped.
2. **Playing.** `Playback` hands Media3 a queue of items whose URIs look like
   `tdaudio://<fileId>?song=<chat>:<message>`.
3. **Streaming.** `TelegramDataSource` opens that URI. It looks up the song's message to get the file's
   current id (Telegram can renumber files after a restart), asks TDLib to download from the requested
   offset at top priority, and returns bytes as soon as they are on disk. A downloaded copy is read
   straight from storage instead.
4. **Windows** does the same with a local HTTP server on `127.0.0.1` that feeds FFmpeg while TDLib
   downloads, then plays through Java Sound.

Playback state (queue, position, shuffle, source) is saved continuously, so Relay resumes after the
app is closed or the phone restarts.

## Sync across devices

There is no Relay server. Likes, followed artists, playlists and play counts live in a small
`relay-sync.json` file in the account's **Saved Messages**:

1. Each device reads the newest copy.
2. It merges it with its own library. Every change carries a timestamp, and deletions leave a
   tombstone, so a removal on one device isn't undone by an older copy on another.
3. It posts the merged result and removes the older file.

Movies keep watch progress and My List the same way (`cinema/MovieSync.kt`).

## Phone and TV

The phone–TV link is a direct connection on the home Wi-Fi, verified against the shared Telegram
account. It's described in full in [ANDROID_TV.md](ANDROID_TV.md#how-the-link-works).

## Keeping `shared/` portable

`shared/src/main/kotlin` is compiled for Android, the JVM (Windows) and iOS. So:

- **No** `java.*`, `android.*` or `org.json` imports there. Use the helpers in `Common.kt`
  (`nowMs()`, `SafeMap`, `SafeSet`, `Files`, `urlEncode`, JSON helpers) and the `Platform` hooks.
- Java-only code goes in `shared/src/jvmMain/kotlin`, with an iOS equivalent in `ios/src/iosMain`.
- Android-only features go in `app/`, Windows-only in `desktop/`.
- Check portability on any OS with `./gradlew :ios:compileCommonMainKotlinMetadata`.

## Performance notes

- **Use release builds day to day.** R8 compiles and shrinks Compose code, which makes scrolling
  several times smoother than a debug build.
- Hot state that changes many times a second (progress bars) is read inside draw lambdas or small
  composables, so it doesn't recompose whole screens.
- TDLib requests use priority 32 for what's about to play and lower priorities for warm-up and
  downloads.
