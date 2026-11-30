# Relay features

A list of what the **Android app** can do and where each feature lives in the code, plus the
features planned next. Update this file whenever a feature is added or changed: move it from
**Planned** to **Existing**, give its files, and add a line to the **Change log**.

Paths are short forms:

- `app/…` is `app/src/main/java/com/dote/relay/…` (Android only)
- `shared/…` is `shared/src/main/kotlin/com/dote/relay/…`, which is built into **both** the phone
  and Windows apps, so editing it changes desktop too
- `desktop/…` is the Windows app (not covered here)

---

## Existing features

### Sign-in and setup

| Feature | Where |
|---|---|
| Telegram sign-in by phone number or QR code, own API keys when needed | `app/ui/LoginScreens.kt`, `shared/data/Telegram.kt` |
| Intro animation once per launch | `app/ui/Intro.kt` (`IntroState`) |
| Music sources: choose Telegram folders and chats to read songs from | `app/ui/Screens.kt` (`SourcesScreen`), `shared/data/Collections.kt` (`Sources`) |
| Profile (own name and picture in Relay only) | `app/profile/Profile.kt`, `app/ui/ProfileScreen.kt` |
| Background-playback checks (battery optimisation, phone-maker settings) and Home card | `app/ui/Background.kt` |
| App start-up: initialises every store | `app/RelayApp.kt`, `app/MainActivity.kt` |

### Library and browsing

| Feature | Where |
|---|---|
| Finding audio in chats (audio messages and audio documents), song model, quality | `shared/data/Library.kt` (`Library`, `Song`, `Quality`) |
| Home: shortcut grid, Jump back in, Daily Mixes, Discover, artists, "Forgotten favourites", All/Mixes/Artists filter | `app/ui/App.kt` (`HomeScreen`) |
| Language and mood groups (browse tiles, group pages) | `shared/data/Groups.kt`, `app/ui/Browse.kt` (`GroupScreen`) |
| Search | `app/ui/App.kt` (`SearchScreen`), `shared/data/Library.kt` |
| Your Library: playlists and artists, Recents order, filters | `app/ui/Screens.kt` (`LibraryScreen`), `shared/data/Collections.kt` (`Recents`) |
| Liked Songs | `app/ui/Screens.kt` (`LikedScreen`), `shared/data/Library.kt` (`Likes`) |
| Playlists: create, add songs (Suggested / Recent / Liked / All), edit | `app/ui/Screens.kt` (`PlaylistScreen`, `AddSongsScreen`), `shared/data/Collections.kt` (`Playlists`) |
| Artists: pages, A–Z / most songs / most played sort, follow | `app/ui/Screens.kt` (`ArtistScreen`, `ArtistsScreen`), `shared/data/Music.kt` (`Artist`), `shared/data/Collections.kt` (`Follows`) |
| Chat page (every song in one chat) | `app/ui/Screens.kt` (`ChatScreen`) |
| Mixes: Daily Mix per artist, Discover | `shared/data/Collections.kt` (`Mix`), `app/ui/Screens.kt` (`MixScreen`) |
| Recommendations, similar songs, related artists | `shared/data/Music.kt` (`Music.recommended`, `similarTo`, `radio`) |
| Listening history (plays, artist plays, recents) | `shared/data/Music.kt` (`History`) |
| **Listening stats ("Wrapped")**: minutes, plays, top songs and artists, time of day, day of week, by month; this month / last month / this year / all time. Opened from Profile or the app icon | Counting: `app/player/ListeningStats.kt` (fed by `fadeTick` in `PlaybackService.kt`, file `listening.log`); screen: `app/ui/StatsScreen.kt` (`Screen.Stats`); cleared with listening history |
| Song menu: play next, add to queue, add to playlist, download, go to radio / artist | `app/ui/Screens.kt` (song menu, `MenuLine`) |
| Song details: album, release date, genre, artwork (iTunes search, optional) | `app/ui/SongDetails.kt` |

### Playback

| Feature | Where |
|---|---|
| Streaming a Telegram file while it downloads, or from the offline copy | `app/player/TelegramDataSource.kt` |
| Background playback, notification, lock-screen controls | `app/player/PlaybackService.kt` |
| The app's handle on the player: play, queue, next/previous, seek, repeat | `app/player/Playback.kt` |
| Now Playing screen, mini player, queue sheet | `app/ui/Player.kt` |
| Shuffle and **Smart Shuffle** (✨ recommendations every 3 songs, add/hide, Refresh; skip/finish tracking) | `app/player/SmartShuffle.kt` (`SmartShuffle`, `ListeningSignals`), `app/player/Playback.kt`, `app/ui/Player.kt`, `app/ui/Screens.kt` (`SmartShuffleButton`, `smartSongRows`) |
| Autoplay similar songs when the queue ends | `app/player/Playback.kt` (`extendQueue`), setting in `app/ui/Screens.kt` |
| Song radio and artist radio | `app/ui/Screens.kt` (song menu, artist page), `shared/data/Music.kt` (`radio`) |
| **Pick up where you left off**: queue, song, second, repeat/shuffle, source and Smart Shuffle picks come back after Relay is closed, swiped away or the phone restarts; a headset, car or the "resume" media card can restart it | `app/player/QueueMemory.kt` (new), saving in `app/player/PlaybackService.kt` (`rememberQueue`, `onPlaybackResumption`), restoring in `app/player/Playback.kt` (`restore`, `saveExtras`), `MediaButtonReceiver` in `AndroidManifest.xml` |
| Sleep timer: 5 / 10 / 15 / 30 / 45 min, 1 hour, **End of this song**, **Custom** (1–720 min), turn off; fades out | `app/player/Playback.kt` (`sleepIn`, `sleepAtEndOfSong`, `sleepLevel`), `SleepSheet` in `app/ui/Player.kt` |
| **Stay paused after a call**: play/pause follows what you asked for, so pausing during a call (or while a song loads) works; "Paused for a call" shown | `app/player/Playback.kt` (`wantsToPlay`, `toggle`, `heldByCall`), `app/ui/Player.kt`, `app/player/RelayWidget.kt` |
| Synced lyrics (LRCLIB, optional), full-screen view, tap a line to seek | `shared/data/Lyrics.kt`, `app/ui/Player.kt` (`LyricsCard`, `LyricsView`) |
| Pause for calls and other apps, duck for navigation, pause when headphones unplug | `app/player/PlaybackService.kt` (audio focus, "becoming noisy") |
| Output picker: phone speaker, Bluetooth, wired, USB | `app/player/AudioOutput.kt`, Connect sheet in `app/ui/Player.kt` |
| Other Relay devices on the account (Connect list) | `app/ui/Player.kt` (`RelayDevice`) |
| Stop music when swiped from recent apps (option) | `app/player/PlaybackPrefs.kt`, `app/player/PlaybackService.kt` (`onTaskRemoved`) |
| Home-screen widget (play/pause, next, previous) | `app/player/RelayWidget.kt`, `res/layout/widget_player.xml` |
| **Playback speed** 0.5×–2×, remembered per chat (podcasts keep theirs, music stays 1×) | `app/player/PlaybackPrefs.kt` (`speedFor`, `setSpeed`), applied in `app/player/PlaybackService.kt` (`applySpeed`), `Playback.setSpeed`, `SpeedSheet` in `app/ui/Player.kt` |
| **Android Auto**: browse Recently played, Liked Songs, playlists, mixes, downloads and search from the car; a tapped song plays with the rest of its list | `app/player/CarLibrary.kt` (`CarLibrary`, `songItem`), `app/player/PlaybackService.kt` (now a `MediaLibraryService`), `res/xml/automotive_app_desc.xml`, manifest |
| **Voice**: "Hey Google, play … on Relay" (song, artist, playlist, liked songs), also from headset and car voice buttons | `VoiceSearch` in `app/player/CarLibrary.kt`, `onSetMediaItems` in `app/player/PlaybackService.kt`, `app/ui/AppActions.kt`, `MEDIA_PLAY_FROM_SEARCH` filter in the manifest |
| **Quick Settings tiles**: play/pause (shows the song) and next | `app/player/RelayTiles.kt` (`PlayPauseTile`, `NextTile`, `TileState`), manifest |
| **App icon shortcuts**: Liked Songs, Smart Shuffle likes, Downloads, Search, Your stats | `res/xml/shortcuts.xml`, `res/drawable/ic_shortcut_*.xml`, `app/ui/AppActions.kt`, handled in `Shell` (`app/ui/App.kt`) |
| **Play music on a TV / Chromecast / speaker** (this song, or the queue as a playlist) through a cast app; Relay pauses on the phone | `app/player/MusicCast.kt`, songs and M3U playlists served by `app/cinema/StreamServer.kt` (`urlForSong`, `playlistUrl`), "TV or speaker" in `ConnectSheet` (`app/ui/Player.kt`) |

### Sound

| Feature | Where |
|---|---|
| Equalizer (phone presets or own bands), bass boost, volume levelling, fades between songs, skip silence | `app/player/AudioFx.kt`, `app/ui/SoundScreen.kt`, fades in `app/player/PlaybackService.kt` (`fadeTick`) |

### Downloads and storage

| Feature | Where |
|---|---|
| Download songs for offline play, Downloaded list | `app/data/Downloads.kt`, `app/ui/Screens.kt` (`DownloadsScreen`) |
| Keep a playlist or Liked Songs offline, including songs added later | `app/data/Downloads.kt` (`keepOffline`, `wantedKeys`), `app/ui/Screens.kt` (`OfflineToggle`) |
| Download on Wi-Fi only (option), clear streaming cache, remove all downloads | `app/data/Downloads.kt`, settings in `app/ui/Screens.kt` |

### Sharing and sync

| Feature | Where |
|---|---|
| Import playlists from CSV (Exportify, TuneMyMusic…), matched to your chats | `shared/data/Import.kt`, `app/ui/ImportScreen.kt` |
| Share a playlist as CSV | `app/data/Share.kt` |
| Sync likes, playlists and follows between phones and Windows through Saved Messages | `shared/data/Sync.kt` |
| Privacy: clear listening history, sign out | `app/ui/Screens.kt` (`SettingsScreen`) |

### Movies (Cinema side)

| Feature | Where |
|---|---|
| Switch between Music and Movies | `app/cinema/Movies.kt`, `app/cinema/CinemaUi.kt`, `ModeReveal` in `app/ui/App.kt` |
| Finding films and series in chats, clean titles, seasons/episodes | `app/cinema/Movies.kt` |
| Movie Home, featured hero, rows, See all, search, chats, My List | `app/cinema/CinemaUi.kt` |
| TMDB / OMDb details and ratings, "Wrong match" fix | `app/cinema/Meta.kt`, `app/cinema/CinemaUi.kt` |
| Video player: gestures, subtitles (file or chat), intro skip, next-episode countdown | `app/cinema/Player.kt` |
| Viewers ("Who's watching?") with their own Continue watching and My List | `app/cinema/Movies.kt`, `app/cinema/CinemaUi.kt` |
| Open in VLC / MX Player or cast to a TV through a local stream server | `app/cinema/StreamServer.kt`, `app/cinema/CinemaUi.kt` |
| Film downloads | `app/cinema/MovieDownloads.kt` |
| Pre-loading the start of likely films | `app/cinema/Warmup.kt` |
| Watch progress and My List synced across devices | `app/cinema/MovieSync.kt` |

### Screen sizes

| Feature | Where |
|---|---|
| Window size known everywhere (small phone, phone, sideways, foldable, tablet; follows split screen) | `app/ui/Adaptive.kt` (`WindowLayout`, `LocalWindow`, `ProvideWindow`), provided in `RelayRoot` (`app/ui/App.kt`) |
| Tabs become a rail on the left on tablets and phones held sideways | `SideTabs` in `app/ui/App.kt` |
| Lists and text kept to a readable width (760dp) and centred on tablets; Home and Search use the full width | `fullWidth` and `Shell` in `app/ui/App.kt` |
| Home shortcut tiles, Search's artist and group tiles: 2, 3 or 4 columns | `HomeScreen`, `SearchScreen` in `app/ui/App.kt`, `groupGrid` in `app/ui/Browse.kt` |
| Shelf cards, list header covers, sign-in QR code sized to the window | `cardSize`, `headerCover` in `app/ui/Adaptive.kt`; `ShelfCard`, `ListHeader`, `QrStep` |
| Now Playing: cover beside the controls when wide; cover limited to half the height when upright | `NowPlaying` in `app/ui/Player.kt` |
| Movies: poster grids fit the width, hero and details images limited by height, player panels fit small phones | `app/cinema/CinemaUi.kt`, `app/cinema/Player.kt` |

### Android TV

The same APK installs on Android TV / Google TV and shows its own remote-friendly layout there (chosen in `MainActivity` when the device has the leanback feature). It reuses the phone's player, library, sync and Movies code.

| Feature | Where |
|---|---|
| On the TV home screen with a banner; no touchscreen needed | `AndroidManifest.xml` (`LEANBACK_LAUNCHER`, `uses-feature`, `android:banner`), `res/drawable-xhdpi/tv_banner.png`, `MainActivity.kt` |
| Remote controls: the selected card grows 10% with a white outline (Android TV's strongest focus scale), OK to open, hold OK for a song's menu | `app/tv/TvKit.kt` (`tvClick`, `TvButton`, `TvIconButton`, `FocusFirst`, `SquareCard`) |
| Sign-in: a QR code comes up by itself (scan with Telegram on the phone), or phone number, code and 2-step password | `app/tv/TvSignIn.kt` |
| Slim menu with no panel: icons float on the page; reaching it fades a soft shadow in from the left, the labels drift out, the focused item glows, the page dims; a dot marks the page you're on; entering always lands on that page; page artwork runs under it | `app/tv/TvRoot.kt` (`Rail`, `RailItem`), `bleedLeft` in `app/tv/TvKit.kt` |
| Back: through the pages, then to the menu, then Home, then out of the app | `BackHandler` in `TvShell` (`app/tv/TvRoot.kt`) |
| Mini player at the top right of every page (↑ from the top row); shows music playing on a linked phone and takes it over with OK | `MiniPlayer` in `app/tv/TvRoot.kt` |
| Music Home: a spotlight at the top on whatever is focused (title, details, what OK does) over its blurred artwork; six Jump back in tiles; Made for you, Recently played, New in your chats, artists, playlists, languages and moods; the row in use slides to the same line and the others dim | `TvHome`, `Spot`, `SpotBackdrop`, `SpotText`, `Tile` in `app/tv/TvMusic.kt` |
| Search, Your Library (Liked, Downloaded, playlists, followed artists, chats), playlist / artist / mix / chat / group pages with Play and Shuffle | `app/tv/TvMusic.kt` |
| Song menu: play next, add to queue, like, add to playlist, song radio, go to artist | `SongMenu` in `app/tv/TvMusic.kt` |
| Now Playing: the cover's colours blurred behind everything, big synced lyrics beside the song; with no lyrics the song moves to the middle; controls fade after 5 s without a key and any key brings them back; play/pause, previous/next, ±10 s, shuffle, repeat, like, Up next, send to phone | `app/tv/TvNowPlaying.kt` |
| Movies: Home rows with a fixed header that follows the selected poster, rows lock to one line and dim, See all, film details (Resume, Start over, My List), series seasons and episodes | `app/tv/TvMovies.kt` |
| Film player with TV controls (OK, seek with arrows, subtitles and audio track), progress saved and synced, next episode plays by itself | `TvMoviePlayer` in `app/tv/TvMovies.kt` |
| Settings: sync, lyrics, autoplay, sleep timer (30 min), reload music, log out | `TvSettings` in `app/tv/TvMusic.kt` |

### Phone and TV together

Relay on the phone and Relay on a TV on the same Wi-Fi work as one. Both need this version installed.

| Feature | Where |
|---|---|
| The TV offers itself on the Wi-Fi; phones find it and link by themselves (Android network service discovery, `_relaytv._tcp`) | `app/tv/TvLink.kt` (`startTv`, `advertise`, `startPhone`, `resolveNext`), `CHANGE_WIFI_MULTICAST_STATE` in the manifest |
| Only devices on the same Telegram account can link: both prove they hold a secret kept in Saved Messages (`relay-link.key`, HMAC-SHA256 both ways), so a neighbour on the Wi-Fi can't control the TV | `key()`, `servePhone`, `linkTo` in `app/tv/TvLink.kt` |
| The TV shows what the phone is playing (mini player "On <phone>") and takes it over with OK, at the same song and second; Now Playing opens | `takeOver`, `arrived` in `TvLink.kt`; `MiniPlayer` in `app/tv/TvRoot.kt` |
| The phone's Connect sheet lists "Relay on your TV": tap to send the queue there at the same second; the phone pauses | `playOnTv` in `TvLink.kt`, `ConnectSheet` in `app/ui/Player.kt` |
| While the TV plays, the phone shows a remote in place of its mini player: play/pause, previous/next, TV volume, a keyboard that searches on the TV, and "Move back here" | `app/tv/TvRemote.kt` (`TvRemoteCard`), shown in `Shell` (`app/ui/App.kt`) |
| Moving music back: "Move back here" on the phone or "To phone" on the TV's Now Playing; the phone carries on from the same second | `moveBack`, `sendToPhone`, `handBack`, `takeback` in `TvLink.kt` |
| Short notes on the TV for what the phone did ("Linked with …", "Moved here from …", "Typed on …") | `TvLinkToasts` in `app/tv/TvRoot.kt` |
| One player for the account: when one device starts playing, the other pauses and the phone becomes the TV's remote (whenever the TV has music and the phone is quiet, not only after sending it) | `onPhoneMessage` ("state") and `onTvMessage` ("tvstate") in `TvLink.kt` |
| The link survives restarts: the TV listens on fixed port 47311 and the phone keeps redialling the last TV it saw; the phone sends its current song as soon as it links | `startTv`, `connect`, `linkTo` in `TvLink.kt` |
| The phone's mini player device button turns into an accent TV icon while a TV is linked | `MiniPlayer` in `app/ui/Player.kt` |
| Connect sheet kept short: "Listening on" (this phone, a Bluetooth device or the TV), "Play on" with every other place one tap away (Relay TV, Bluetooth, speaker; "This phone" brings the music back from the TV), then "Pair Bluetooth" and "Other TV (cast app)" as two small buttons and one line naming your other Relay devices | `ConnectSheet`, `ConnectRow` in `app/ui/Player.kt` |
| TV volume from the phone: the phone's volume buttons turn the TV up and down while the TV has the music, with Relay open, in the background or with the phone locked; the TV reports its level, which drives Android's own volume panel (the remote card has no volume bar of its own). On Android 11+ the TV is published as a system sound output and the phone moves to it while the TV plays, which is what lets Android 12+ give the buttons to Relay's remote-volume session | `dispatchKeyEvent` in `MainActivity.kt`; `app/tv/TvRouteService.kt` (MediaRoute2ProviderService, manifest, `res/values*/route_service.xml`); `systemOutput`, `volumeKeys`, `setVolume`, "vol"/"vmax" in `tvstate` in `TvLink.kt`; `TvRemoteCard` |
| The phone remembers the TV's address and dials it at once on start, instead of waiting for Wi-Fi discovery (which Android holds back while the screen is off) | `dial`, `startPhone` in `TvLink.kt` |

### Tests

| What | Where |
|---|---|
| Smart Shuffle tests | `app/src/test/kotlin/com/dote/relay/player/SmartShuffleTest.kt` |
| Listening stats tests | `app/src/test/kotlin/com/dote/relay/player/ListeningStatsTest.kt` |
| Shared data tests (also run by desktop) | `app/src/test/java/com/dote/relay/data/` |

---

## iPhone (iOS) version: in progress

Goal: the full app (Music and Movies) on iPhone, sharing code with Android and Windows (Kotlin Multiplatform). iOS is compiled only on a Mac, so it builds on GitHub's macOS machines (`.github/workflows/build-ios.yml`). Installing needs a paid Apple Developer account (TestFlight).

**Rule from now on:** `shared/src/main/kotlin` must stay plain cross-platform Kotlin: no `java.*`, `android.*` or `org.json`. Use `nowMs()`, `SafeMap`/`SafeSet`, `Files`, `urlEncode`, the JSON helpers in `shared/.../Common.kt`, and `Platform` hooks (`foldAccents`, `httpGet`). `:ios:compileCommonMainKotlinMetadata` checks this on Windows. Java-only helpers go in `shared/src/jvmMain/kotlin` (used by Android and Windows).

| Step | What | Where | Status |
|---|---|---|---|
| 1 | Shared code made cross-platform; Android and Windows unchanged in behaviour | `shared/src/main/kotlin` (`Common.kt` new; `Sync`, `Lyrics`, `Collections`, `Library`, `Groups`, `Import`, `Music`, `Telegram`, `Platform`), `shared/src/jvmMain/kotlin/.../JvmPlatform.kt` | ✅ 2026-11-07, all Android, Windows and new tests pass |
| 2 | iOS module and iPhone setup: settings store, folders, accents, web requests | `ios/build.gradle.kts`, `ios/src/commonMain/.../JsonFileStore.kt`, `ios/src/iosMain/.../IosPlatform.kt`, tests in `ios/src/commonTest` | 🟨 written; store and shared tests pass on Windows; iOS-only file not yet compiled (needs the Mac build) |
| 3 | Cloud Mac build | `.github/workflows/build-ios.yml` | 🟨 written; needs the project on GitHub to run |
| 4 | iPhone screens (Compose Multiplatform, from the Android UI) | `ios/src/...` | ⬜ |
| 5 | iPhone player: AVPlayer streaming from Telegram, background audio, lock screen, CarPlay | `ios/src/iosMain` | ⬜ |
| 6 | Movies on iPhone | | ⬜ |
| 7 | Xcode app, signing, TestFlight | `ios/iosApp` | ⬜ needs an Apple Developer account |

---

## Planned

Mobile app only unless noted. Status: ⬜ not started · 🟨 in progress · ✅ done (then move it to Existing).

| # | Feature | What it does | Size | Status |
|---|---|---|---|---|
| 1 | Pick up where you left off | Save the queue, current song and position so they come back after Android closes Relay or the phone restarts | Small | ✅ 2026-11-07 (see Playback) |
| 2 | Android Auto | Browse Liked Songs, playlists and recents from the car screen (needs a `MediaLibraryService`) | Medium | ✅ 2026-11-07 (see Playback) |
| 3 | Listening stats ("Wrapped") | Top songs, top artists, minutes listened, time of day, by month or year | Medium | ✅ 2026-11-07 (see Library) |
| 4 | Sleep timer: end of song and custom time | Add "End of this song" and a custom number of minutes | Small | ✅ 2026-11-07 (see Playback) |
| 5 | Playback speed | 0.5× to 2×, remembered per song or chat | Small | ✅ 2026-11-07, per chat (see Playback) |
| 6 | Voice commands | "Hey Google, play … on Relay", and voice buttons on Bluetooth headsets and cars | Small–medium | ✅ 2026-11-07 (see Playback) |
| 7 | App icon shortcuts | Long-press the icon: Liked Songs, Smart Shuffle my likes, Downloads, Search | Small | ✅ 2026-11-07, plus Your stats (see Playback) |
| 8 | Quick Settings tile | Play/pause and next from the pull-down panel | Small | ✅ 2026-11-07, two tiles (see Playback) |
| 9 | Auto-download playlists | Playlists marked offline download new songs by themselves | Medium | ✅ **Already existed**: the download switch on a playlist (`OfflineToggle`) with the "Wi-Fi only" setting. Possible extra: download only while charging |
| 10 | Play music on TV / Chromecast | Send music to a TV or speaker, as the movie side can for films | Large | ✅ 2026-11-07 through a cast app, like Movies. Possible extra: built-in Chromecast button (Google Cast SDK) |
| 11 | Stay paused after a call | Let the play/pause button work during a call, so music doesn't resume when it ends if you paused it | Tiny | ✅ 2026-11-07 (see Playback) |

---

## Change log

- **2026-11-30**: **Ready for GitHub** (public repository `rakesh-m-g/relay`). New README with features, project structure, architecture diagram and tech stack; new guides `docs/BUILDING.md`, `docs/ARCHITECTURE.md`, `docs/ANDROID_TV.md`; `CONTRIBUTING.md`, `SECURITY.md`, issue and pull request templates, `.editorconfig`, `.gitattributes`. Release builds now use a real release key from `keystore.properties` or `RELAY_KEYSTORE_*` variables when present, else the debug key as before (`app/build.gradle.kts`). The Build APK workflow also runs the unit tests, builds pull requests and cancels superseded runs. Release build, all tests, desktop and iOS-metadata compiles pass.

- **2026-11-30**: Removed the TV volume bar from the phone's remote card; the phone's volume buttons control the TV instead. Changed: `app/tv/TvRemote.kt`.

- **2026-11-30**: **Fix: saved queue failed after an update or restart** ("Telegram did not report a size for this file", or stuck on "Loading from Telegram…"). The queue keeps each song's Telegram file number, which Telegram can renumber when it restarts; now, when a song opens, Relay looks up its message ("chat:message", already in the link) and uses the file it carries now. Changed: `app/player/TelegramDataSource.kt` (`open`). Tried: TV app updated and reopened, restored queue played and skipped to the next song; the phone's restored queue loaded without the error. Unit tests pass.

- **2026-11-30**: **Phone volume buttons reach the TV in the background and when locked** (see Phone and TV together). New `app/tv/TvRouteService.kt` publishes the linked TV as an Android output; the phone moves to it (MediaRouter2) while the TV plays and back after; the remote-volume session got the callback Android needs before it delivers volume requests; the phone saves and redials the TV's address. Fixed on the phone: a crash on Android 13 (`MediaRoute2Info.Builder.setType` exists only on 14+). Tried on the Redmi Note 10 Pro (Android 13) with the TV: volume up ×3 with Relay in the background 7→10, volume down ×4 with the phone locked 10→6. Known: the link starts when Relay's screen opens, so it isn't up if Relay is only restarted in the background.

- **2026-11-30**: **Short Connect sheet, TV volume from the phone's buttons** (see Phone and TV together). Connect went from five sections (TV, Play on, Pair, cast app with two rows and a note, device list and sync note) to "Listening on", "Play on" and a line of extras. Changed: `app/ui/Player.kt`, `app/tv/TvLink.kt`, `TvRemote.kt`, `MainActivity.kt`. Tried with the real phone (Redmi Note 10 Pro) and the TV over adb at once: automatic link, TV shows "On Redmi Note 10 Pro", Connect sheet, sending music to the TV (same song and second, Now Playing opens, phone becomes the remote), play/next from the phone, phone volume buttons 9→11 on the TV. Known gaps: with Relay in the background the phone's volume buttons don't reach the TV (newer Android needs the TV registered as a system media route); the TV's queue restored after an app update fails with "Telegram did not report a size for this file" until something new is played.

- **2026-11-30**: **Phone–TV sync fixes** (see Phone and TV together). Your phone did link to the TV, but: the phone told the TV its song only when it changed, so the TV never showed it; the phone's remote appeared only after sending music from the phone; after the TV app restarted the phone did not link again. Now: current song sent on link, one-player-at-a-time pausing, remote shown whenever the TV has music, fixed port and redialling, "Linked with …" note on the TV, TV icon in the phone's mini player. Also fixed: the TV's no-lyrics Now Playing pushed the bottom button row off screen (cover 200→156 dp). Changed: `app/tv/TvLink.kt`, `TvNowPlaying.kt`, `app/ui/Player.kt`. Tried on the TV with the stand-in phone: TV pauses when the phone starts playing; TV listens on 47311. Not yet tried: a real phone with this APK.

- **2026-11-29**: **TV redesign and phone–TV link** (see Android TV, Phone and TV together). Design worked out in a clickable demo first, from Android TV's layout and focus guidance and patterns in Google TV, Spotify, Prime Video and Netflix. New files: `app/tv/TvLink.kt`, `app/tv/TvRemote.kt`. Changed: `app/tv/TvRoot.kt`, `TvMusic.kt`, `TvNowPlaying.kt`, `TvMovies.kt`, `TvKit.kt`, `app/ui/App.kt` (phone looks for TVs; remote card), `app/ui/Player.kt` (TV in Connect), `RelayApp.kt`, manifest. `shared/` and desktop unchanged; all 37 unit tests pass. Tried on the TCL TV: new menu, Home spotlight and row lock, mini player, Now Playing with lyrics and auto-hiding controls, Next. The link was tested with a stand-in phone script on a PC: both-way key check, phone music shown on the TV, takeover at the same second, pause/play/next/volume, typing a search, moving music back. Not yet tried: a real phone (needs this APK installed on it), the no-lyrics layout on the TV.

- **2026-11-29**: **Android TV version** (see Android TV). One APK for phones and TVs; on a TV it opens a 10-foot layout driven by the remote. New files: `app/tv/TvKit.kt`, `TvRoot.kt`, `TvSignIn.kt`, `TvMusic.kt`, `TvNowPlaying.kt`, `TvMovies.kt`, `res/drawable-xhdpi/tv_banner.png`. Changed: `AndroidManifest.xml`, `MainActivity.kt`. Phone layout, `shared/` and desktop unchanged. Tried on a TCL Android 14 TV (32-bit ARM, 960×540 dp) with the remote: music Home, a mix, Liked Songs, Now Playing (play, next), Search with the TV keyboard, Movies Home, film details, playing a film (pause, controls, subtitles shown), and progress saved on Back. Fixed on the set: Now Playing fitted to the screen, Movies header follows the selected poster and no longer scrolls away, film page buttons moved up, film controls drawn by Relay (the release build strips Media3's own control bar). Not yet tried: sign-in on the TV, series episodes, next-episode autoplay, the song menu, Settings.

Newest first.

- **2026-11-08**: Website update: a **Movies** section (Movie Home, details and ratings, player, Who's watching, downloads and sync, plus a phone that switches Music ↔ Movies with the app's circle reveal) and three movie how-tos. Animations now start when each part scrolls into view. A menu button opens the sections on phones and tablets. Everything is more compact, and the phone mock-ups scale down on small screens. Checked at 320, 375, 768, 1024, 1440 and 1920 px wide. No app code changed.

- **2026-11-08**: **Website** in `website/` (`index.html`, `styles.css`, `script.js`, logo in `assets/`): a static portfolio page showing the features above and how to use them. Android is shown as available and Windows, Linux and Android TV as coming later. The APK button links to `website/downloads/Relay.apk`. Put the built APK there before you publish the site. No app code changed.

- **2026-11-07**: **iPhone version, steps 1–3** (see iPhone section). Shared code no longer uses Java-only parts, so the same files compile for iOS; the Windows app (`desktop/`) got small matching edits (`Main.kt`, `ui/Settings.kt`, `build.gradle.kts`). New `:ios` module and iOS cloud build. Android: 37 tests pass; Windows: 19 tests pass; iOS module: 3 tests pass on the JVM. iOS itself not yet compiled.

- **2026-11-07**: **Layouts for every screen size** (see Screen sizes) and **speed work**: Now Playing and full-screen lyrics no longer redraw the whole screen five times a second for the seek bar (`Progress` state in `app/ui/Player.kt`); song rows redraw only for their own song's download progress and like (`DownloadMark`, `LikeButton`, `SaveButton`, `QuickTile`); Home's language page is worked out once rather than on every redraw (`languageRows` in `app/ui/Browse.kt`). New file `app/ui/Adaptive.kt`. Desktop unchanged. Built and unit tests pass; not yet seen on a tablet or emulator.

- **2026-11-07**: Added the rest of the plan: **#2 Android Auto**, **#3 listening stats**, **#5 playback speed**, **#6 voice commands**, **#7 app icon shortcuts**, **#8 Quick Settings tiles**, **#10 music on a TV**. The player service is now a `MediaLibraryService`. New files: `app/player/CarLibrary.kt`, `ListeningStats.kt`, `MusicCast.kt`, `RelayTiles.kt`, `app/ui/AppActions.kt`, `StatsScreen.kt`, `res/xml/shortcuts.xml`, `automotive_app_desc.xml`, shortcut icons, `ListeningStatsTest.kt`. Changed: `PlaybackService.kt`, `Playback.kt`, `PlaybackPrefs.kt`, `cinema/StreamServer.kt`, `MainActivity.kt`, `ui/App.kt`, `ui/Player.kt`, `ui/ProfileScreen.kt`, `ui/Screens.kt`, `strings.xml`, manifest. Desktop unchanged. Built and unit tests pass; not yet tried on a phone, car or TV.

- **2026-11-07**: Added **#1 Pick up where you left off**, **#4 sleep timer "End of this song" and custom time** (plus 5 and 10 minute options in a menu), and **#11 stay paused after a call** (play/pause also works while a song is loading now). Files: `app/player/QueueMemory.kt` (new), `app/player/PlaybackService.kt`, `app/player/Playback.kt`, `app/player/RelayWidget.kt`, `app/ui/Player.kt`, `app/src/main/AndroidManifest.xml`. Desktop unchanged. Built and unit tests pass; not yet tried on a phone.

- **2026-11-07**: Created this file.
- **2026-11-07**: Added **Smart Shuffle** (three-state shuffle button, ✨ recommendations every 3 songs, add/hide, Refresh, taste-weighted order with artists spread out, skip and finish tracking). Files: `app/player/SmartShuffle.kt` (new), `app/player/Playback.kt`, `app/player/PlaybackPrefs.kt`, `app/RelayApp.kt`, `app/ui/App.kt`, `app/ui/Player.kt`, `app/ui/Screens.kt`, `app/ui/Theme.kt`, tests in `app/src/test/kotlin/…/SmartShuffleTest.kt`. Desktop unchanged.
