<div align="center">

<img src="branding/relay-logo-512.png" alt="Relay logo" width="128" height="128">

# Relay

**Your Telegram chats, played like a streaming service.**

Relay turns the music and films already sitting in your Telegram chats into a Spotify-style music player
and a Netflix-style cinema, on your phone, your TV and your PC. Nothing is uploaded anywhere new:
Relay signs in to your own Telegram account and streams straight from it.

[![Build APK](https://github.com/rakesh-m-g/relay/actions/workflows/build-apk.yml/badge.svg)](https://github.com/rakesh-m-g/relay/actions/workflows/build-apk.yml)
[![Build iOS](https://github.com/rakesh-m-g/relay/actions/workflows/build-ios.yml/badge.svg)](https://github.com/rakesh-m-g/relay/actions/workflows/build-ios.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-UI-4285F4?logo=jetpackcompose&logoColor=white)
![Platforms](https://img.shields.io/badge/platforms-Android%20%C2%B7%20Android%20TV%20%C2%B7%20Windows%20%C2%B7%20iOS%20(wip)-1DB954)

[Features](#features) · [Get Relay](#get-relay) · [Build from source](docs/BUILDING.md) · [Architecture](docs/ARCHITECTURE.md) · [Android TV](docs/ANDROID_TV.md) · [Contributing](CONTRIBUTING.md)

</div>

---

## Why Relay

Many people keep their music and films in Telegram: channels, groups, Saved Messages. Telegram is a
great place to *store* them and a poor place to *enjoy* them. Relay reads those chats and gives you
what a streaming app gives you: a home screen, playlists, mixes, lyrics, a proper player, offline
downloads, a TV app and a remote in your pocket.

- **Streams while it downloads.** Songs start in a moment and seeking jumps the download ahead.
- **One account, every screen.** Likes, playlists, followed artists and watch progress sync between
  your devices through your own Saved Messages. No server, no extra account.
- **No Relay backend.** Relay talks to Telegram, plus a few optional lookup services for lyrics,
  artwork and film details.

## Features

<table>
<tr>
<td width="50%" valign="top">

### 🎵 Music
- Home with Jump back in, **Daily Mixes**, Discover, artists and "forgotten favourites"
- Search, Liked Songs, playlists, artists, language and mood groups
- **Smart Shuffle** with recommendations, song and artist radio, autoplay
- **Synced lyrics** (LRCLIB), tap a line to seek
- Sleep timer, playback speed, equalizer, fades, skip silence
- Offline downloads, keep whole playlists offline
- Picks up exactly where you left off after a restart
- Listening stats ("Wrapped")
- Import playlists from CSV (Exportify, TuneMyMusic)

</td>
<td width="50%" valign="top">

### 🎬 Movies
- Films and series found in your chats, with clean titles, seasons and episodes
- Netflix-style home, hero, rows, search and **My List**
- TMDB / OMDb details and ratings
- Player with gestures, subtitles, intro skip and next-episode countdown
- Profiles ("Who's watching?") with their own Continue watching
- Downloads, and casting to a TV through a local stream server

</td>
</tr>
<tr>
<td valign="top">

### 📺 Android TV
- The same APK becomes a 10-foot app on Android TV / Google TV
- Remote-first design: focus glow, a menu that floats over the artwork, a spotlight that follows
  what you select
- Big synced lyrics, auto-hiding controls, a film player built for the remote

</td>
<td valign="top">

### 📱 Phone + TV, as one player
- Phone and TV on the same Wi-Fi **link by themselves**, verified against your Telegram account
- Send the music to the TV at the same song and second, or take it over from the TV with one press
- The phone becomes the remote, and its **volume buttons control the TV**, even when locked
- Type a search on the phone, see it on the TV

</td>
</tr>
<tr>
<td valign="top">

### 🖥️ Windows
- Native desktop app sharing the library, search, mixes, playlists, lyrics and sync code
- FFmpeg decoding, streaming and seeking while TDLib downloads
- Signs in as its own Telegram device with a QR code

</td>
<td valign="top">

### 🚗 Everywhere else on Android
- Android Auto and "Hey Google, play … on Relay"
- Lock screen and notification controls, home-screen widget, Quick Settings tiles
- Bluetooth, wired and USB output picker
- Adaptive layouts for small phones, foldables and tablets

</td>
</tr>
</table>

The complete list, with the file each feature lives in, is in [FEATURES.md](FEATURES.md).

## Get Relay

| Platform | How |
|---|---|
| **Android phone & Android TV** | Download the latest **Relay-debug-apk** from the [Actions tab](https://github.com/rakesh-m-g/relay/actions/workflows/build-apk.yml) (open the newest green run, then *Artifacts*), or [build it yourself](docs/BUILDING.md#android-phone-and-tv). Android 6.0 or newer. |
| **Windows** | [Build the app or its installer](docs/BUILDING.md#windows) (`.exe` or `.msi`). |
| **iPhone** | In progress. The shared code already compiles and is tested for iOS in CI; see the [iPhone roadmap](FEATURES.md#iphone-ios-version-in-progress). |

On first launch, sign in with your Telegram account (phone number or QR code), then choose which
folders and chats Relay should read music and films from.

> [!NOTE]
> **Builds need Telegram API keys.** Every Telegram client identifies itself with an API ID and hash.
> Builds from this repository don't include any, so they ask for keys on first launch. To make a build
> that only asks people to sign in, add your own keys at build time:
> see [Telegram API keys](docs/BUILDING.md#telegram-api-keys).

## How it works

```mermaid
flowchart LR
    subgraph You["Your Telegram account"]
        Chats["Chats, channels,<br/>Saved Messages"]
    end
    subgraph Relay
        TDLib["TDLib<br/>(official Telegram library)"]
        Shared["shared/<br/>library · search · mixes<br/>playlists · lyrics · sync"]
        Android["app/<br/>Android phone + TV<br/>Media3 · Compose"]
        Desktop["desktop/<br/>Windows<br/>Compose Desktop · FFmpeg"]
        iOS["ios/<br/>iPhone (in progress)"]
    end
    Chats <--> TDLib
    TDLib --> Shared
    Shared --> Android
    Shared --> Desktop
    Shared --> iOS
    Android <-. "Wi-Fi link<br/>(HMAC-verified)" .-> TV["Relay on a TV"]
```

Relay finds audio and video messages through TDLib, streams the bytes into the player as they
download, and keeps your likes and playlists as small files in your Saved Messages so every device sees
the same library. Read more in [ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Project structure

```
relay/
├── app/                  Android phone + Android TV app (Kotlin, Jetpack Compose, Media3)
│   └── src/main/java/com/dote/relay/
│       ├── ui/           Phone screens: Home, Search, Library, Now Playing, Settings
│       ├── player/       Playback service, Telegram streaming, Smart Shuffle, Android Auto
│       ├── cinema/       Movies: catalogue, metadata, video player, stream server
│       ├── tv/           Android TV screens and the phone–TV link
│       ├── data/         Android-only data: downloads, sharing
│       └── profile/      Local profile
├── shared/               Cross-platform core used by every app (pure Kotlin)
├── desktop/              Windows app (Compose Desktop, FFmpeg)
├── ios/                  iPhone module (Kotlin Multiplatform, in progress)
├── website/              Project website (static HTML)
├── branding/             Logo and the script that draws it
├── docs/                 Guides: building, architecture, Android TV
└── .github/              CI workflows, issue and pull request templates
```

## Tech stack

| Area | Technology |
|---|---|
| Language | Kotlin 2.4 (Android, JVM, Kotlin Multiplatform) |
| UI | Jetpack Compose + Material 3 (phone, TV), Compose Multiplatform (Windows) |
| Telegram | [TDLib](https://core.telegram.org/tdlib) through `tdl-coroutines` |
| Playback | AndroidX Media3 (ExoPlayer, MediaSession); FFmpeg + Java Sound on Windows |
| Phone–TV link | Android network service discovery, TCP with JSON lines, HMAC-SHA256 mutual auth, MediaRouter2 |
| Build & CI | Gradle (Kotlin DSL), GitHub Actions (Android on Ubuntu, iOS on macOS) |

## Documentation

| Guide | What's inside |
|---|---|
| [docs/BUILDING.md](docs/BUILDING.md) | Requirements, building every platform, API keys, release signing, installing on a TV |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modules, data flow, streaming, sync, and the rules that keep `shared/` portable |
| [docs/ANDROID_TV.md](docs/ANDROID_TV.md) | The TV app and how the phone and TV work together, protocol included |
| [FEATURES.md](FEATURES.md) | Every feature and where it lives, the roadmap and the change log |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Setting up, code style, and sending a change |
| [SECURITY.md](SECURITY.md) | Reporting a vulnerability, and how Relay treats your account |

## Privacy

- Relay signs in to **your** Telegram account with TDLib, the library behind official Telegram apps.
  Your session stays on your device.
- Sync uses files in your own **Saved Messages**, which only your account can read.
- Optional lookups (lyrics from LRCLIB, film details from TMDB / OMDb, artwork from iTunes) send only a
  song or film title.
- Chats that restrict saving, and self-destructing media, are skipped.

## Contributing

Issues and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) first. The most
important rule: code in `shared/` must stay cross-platform, because Android, Windows and iOS all build it.

## Disclaimer

Relay is an independent project. It is not affiliated with or endorsed by Telegram, Spotify, Netflix,
Google or any other service it mentions. Only play content you have the right to play.
