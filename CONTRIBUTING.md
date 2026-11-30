# Contributing to Relay

Thanks for helping make Relay better. This page explains how to get set up and how to send a change.

## Getting set up

1. Fork the repository and clone your fork.
2. Follow [docs/BUILDING.md](docs/BUILDING.md) to build the Android app (and the Windows app if your change
   touches `shared/`).
3. Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how the modules fit together.

## Ground rules

- **`shared/` stays cross-platform.** Android, Windows and iOS all compile it. No `java.*`, `android.*`
  or `org.json` imports there; use the helpers in `Common.kt` and the `Platform` hooks. Check with
  `./gradlew :ios:compileCommonMainKotlinMetadata`.
- **Platform-only work stays in its module:** Android in `app/`, Windows in `desktop/`, iPhone in `ios/`.
- **Every build keeps working.** Before sending a change, run:

  ```bash
  ./gradlew test :app:assembleRelease
  ./gradlew :desktop:compileKotlin          # if you touched shared/
  ```

- **Keep FEATURES.md current.** When you add or change a feature, update its row in
  [FEATURES.md](FEATURES.md) (what it does and which files hold it) and add a line to the change log.
- **Never commit secrets.** API keys go in `local.properties`, signing details in `keystore.properties`;
  both are git-ignored.

## Code style

- Kotlin official style (`kotlin.code.style=official`), 4-space indents; `.editorconfig` sets the basics.
- Compose: hoist state, keep fast-changing values (progress, positions) out of large composables.
- Comments explain **why**, in plain words, for someone reading the code for the first time.
- User-facing text is short and plain: say what happens, not how it's implemented.

## Sending a change

1. Create a branch from `main`: `git checkout -b feature/short-name`.
2. Make focused commits with clear messages (`Add sleep timer end-of-song option`).
3. Test on a real device where you can, especially for playback, TV and phone–TV changes.
4. Open a pull request and fill in the template: what changed, why, and how you tested it.

## Reporting bugs and ideas

Use the issue templates. For bugs, the Relay version, device and Android version, and the steps
that lead to the problem help most. Please don't post your Telegram phone number, API keys or logs that
contain them. For security problems, see [SECURITY.md](SECURITY.md) instead.
