# Relay on Android TV

The same APK that runs on phones turns into a 10-foot app on Android TV and Google TV. It reuses the
phone's player, library, sync and Movies code, with screens built for a remote. Installing it on a TV
is covered in [BUILDING.md](BUILDING.md#installing-on-an-android-tv).

## The TV app

| Part | What it does | Code |
|---|---|---|
| Menu | Icons float over the page; reaching the menu fades in a soft shadow, labels slide out, the page dims, a dot marks the current page | `TvRoot.kt` (`Rail`, `RailItem`) |
| Home | A spotlight at the top describes whatever is selected over its blurred artwork; Jump back in tiles; shelves that lock to one line as you move between rows | `TvMusic.kt` (`TvHome`) |
| Mini player | Top right of every page (↑ from the top row). Shows music playing on your phone and takes it over with OK | `TvRoot.kt` (`MiniPlayer`) |
| Now Playing | Blurred cover backdrop, big synced lyrics; without lyrics the song moves to the centre; controls fade after 5 s and any key brings them back | `TvNowPlaying.kt` |
| Movies | Header that follows the selected poster, rows, film details, seasons and episodes, a player with remote controls | `TvMovies.kt` |
| Focus | The selected card grows 10% with a white outline, Android TV's strongest focus scale | `TvKit.kt` (`tvClick`) |
| Back | Pages, then the menu, then Home, then out of the app | `TvRoot.kt` (`TvShell`) |

## Phone and TV together

When Relay runs on a phone and a TV on the same Wi-Fi, signed in to the same Telegram account, they
link by themselves and behave like one player.

| You do | What happens |
|---|---|
| Play music on the phone | The TV's mini player shows "On *your phone* · *song*". Press OK and the TV carries on at the same second |
| Tap the TV in the phone's **Connect** sheet | The queue moves to the TV at the same second; the phone pauses and becomes a remote |
| Start music on either device | The other one pauses: one player per account |
| Press the phone's volume buttons | The TV's volume changes, even with Relay in the background or the phone locked |
| Type in **Search on TV** on the phone | The TV opens Search with your words |
| Tap **Move back here**, or **To phone** on the TV | The music returns to the phone at the same second |

Requirements: the same Relay version on both, the same Wi-Fi, and a router that doesn't isolate
devices from each other ("AP isolation" or "client isolation" must be off).

## How the link works

```mermaid
sequenceDiagram
    participant Phone
    participant TV
    TV->>TV: listen on TCP 47311, advertise _relaytv._tcp (NSD)
    Phone->>TV: discover (or dial the last known address)
    TV->>Phone: hello {nonce_tv, name}
    Phone->>TV: auth {HMAC(key, "phone|"+nonce_tv), nonce_phone, name}
    TV->>Phone: ok {HMAC(key, "tv|"+nonce_phone)}
    Note over Phone,TV: both proved they hold the account's key
    Phone-->>TV: state {playing, title, artist}
    TV-->>Phone: tvstate {playing, title, artist, vol, vmax, pos, len}
    Phone->>TV: play {keys, pos, source}
    Phone->>TV: control / volume / type / handback
    TV->>Phone: takeover / takeback {keys, pos}
```

- **Discovery.** The TV listens on TCP port **47311** and advertises `_relaytv._tcp` with Android's
  network service discovery. The phone finds it, and remembers its address so it can dial straight
  away next time, even while discovery is paused with the screen off.
- **Authentication.** Both devices hold a 32-byte secret stored as `relay-link.key` in the account's
  Saved Messages (the oldest copy wins if two are posted at once). Each side sends a random nonce and
  the other answers with an HMAC-SHA256 of it, so a stranger on the Wi-Fi can't control your TV or
  pretend to be it.
- **Messages.** One JSON object per line over the TCP connection. Songs travel as
  `chat:message` keys, which each device resolves against its own Telegram session.
- **Volume buttons.** While the TV has the music, the phone publishes the TV as an Android sound output
  (`TvRouteService`, a `MediaRoute2ProviderService`), routes to it, and runs a remote-volume media
  session. That's what lets Android 12+ send the phone's volume buttons to Relay in the background.

| Message | From | Meaning |
|---|---|---|
| `hello`, `auth`, `ok` | both | The handshake above |
| `state` | phone | What the phone is playing |
| `tvstate` | TV | What the TV is playing, its volume and position (every 2 s, and at once on change) |
| `play` | phone | Play these songs from this position |
| `takeover` | TV | The TV asks the playing phone for its music |
| `control` | phone | `toggle`, `next`, `prev` or `seek` |
| `volume` | phone | Step the TV volume up or down, or set it |
| `type` | phone | Text typed for the TV's search |
| `handback` / `takeback` | phone / TV | Move the music back to the phone, with its queue and position |
