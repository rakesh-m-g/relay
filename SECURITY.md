# Security policy

## Reporting a vulnerability

Please **don't open a public issue** for security problems. Report them privately through GitHub:
open the repository's **Security** tab and choose **Report a vulnerability**. Include what you found,
how to reproduce it, and what an attacker could do with it.

You'll get a reply as soon as possible, and credit in the fix's change log if you'd like it.

## Supported versions

Only the latest version on `main` receives security fixes.

## How Relay treats your account

- **Telegram session.** Relay signs in with TDLib. The session and its database stay on your device
  (Android app storage, or `%APPDATA%\Relay` on Windows). Relay has no server and never sends your
  session anywhere.
- **API keys.** Builds may contain the publisher's Telegram API ID and hash. These identify the app,
  not you, and can't be used to reach your account.
- **Sync.** Likes, playlists and watch progress are stored as files in your own Saved Messages.
- **Phone–TV link.** Devices link only after both prove, with HMAC-SHA256 challenges, that they hold a
  secret kept in the same account's Saved Messages. The link works only on your local network.
- **Online lookups.** Optional lyrics, artwork and film metadata lookups send only a song or film title.

## Secrets in this repository

Keys and signing material are never committed: `local.properties`, `keystore.properties`, `*.jks` and
`*.keystore` are git-ignored. If you find a secret in the history, please report it as above.
