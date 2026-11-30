# Building Relay

This guide covers building every part of Relay from source: the Android app (phone and TV), the
Windows app, and the iPhone module. For what each part does, see the [README](../README.md); for how
the code fits together, see [ARCHITECTURE.md](ARCHITECTURE.md).

- [Requirements](#requirements)
- [Telegram API keys](#telegram-api-keys)
- [Android phone and TV](#android-phone-and-tv)
- [Release signing](#release-signing)
- [Installing on an Android TV](#installing-on-an-android-tv)
- [Windows](#windows)
- [iPhone](#iphone)
- [Tests](#tests)
- [Continuous integration](#continuous-integration)
- [Troubleshooting](#troubleshooting)

## Requirements

| Tool | Version | Needed for |
|---|---|---|
| JDK | 17 or 21 (Temurin recommended) | Everything |
| Android SDK | Platform 37, Build-tools 36 | Android app |
| Android Studio | Recent stable (optional) | Editing and running on a device |
| Git | Any | Cloning |
| macOS + Xcode | Recent | iPhone only (CI does this for you) |

Gradle downloads itself through the wrapper (`gradlew` / `gradlew.bat`), so no separate install is needed.

```bash
git clone https://github.com/rakesh-m-g/relay.git
cd relay
```

## Telegram API keys

Every Telegram client identifies itself to Telegram with an **API ID** and **API hash**. Relay reads
them at build time and builds them into the app, the way Telegram Desktop and other clients do, so
people who install your build only need to sign in.

1. Sign in at <https://my.telegram.org>, open **API development tools**, and create an app.
2. Give the keys to the build in **one** of two ways:

   - **On your machine:** add them to `local.properties` in the project root. Git ignores this file.

     ```properties
     sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk
     TG_API_ID=1234567
     TG_API_HASH=0123456789abcdef0123456789abcdef
     ```

   - **In CI or a shell:** set environment variables `TG_API_ID` and `TG_API_HASH`.

3. Build as usual. Both the Android and Windows apps pick them up.

A build **without** keys still works: it asks for keys on first launch. If Telegram ever limits the
built-in keys, the app offers to enter other ones, which then take priority on that device.

> [!WARNING]
> Never commit keys. Anyone can read keys out of a published app; Telegram accepts that for every
> client, but you answer for how your keys are used.

### Optional keys

| Key | What it adds | Without it |
|---|---|---|
| `TMDB_API_KEY` | Film posters, details and cast from [TMDB](https://www.themoviedb.org/settings/api) | The app asks for a key in Movies settings |
| `OMDB_API_KEY` | IMDb / Rotten Tomatoes ratings from [OMDb](https://www.omdbapi.com/apikey.aspx) | No outside ratings |

They are read the same way as the Telegram keys (`local.properties` or environment variables).

## Android phone and TV

One APK serves phones, tablets, Android TV and Google TV. On a TV it opens the remote-friendly layout.

```bash
# Debug build: quick to build, slower UI
./gradlew :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk

# Release build: shrunk with R8, much smoother; use this day to day
./gradlew :app:assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

On Windows use `gradlew.bat` and set `JAVA_HOME` to your JDK first, for example
`set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21`.

Install on a phone connected over USB or Wi-Fi debugging:

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

With Android Studio: open the project folder, let Gradle sync, choose the `app` configuration and
press **Run**.

## Release signing

Release builds use your release key when one is configured, and fall back to the local debug key
otherwise (handy while developing, since a release build then installs over a debug build).

1. Create a key once and keep it safe; losing it means you can't update the app:

   ```bash
   keytool -genkeypair -v -keystore relay-release.jks -alias relay -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Point the build at it with `keystore.properties` in the project root (git-ignored):

   ```properties
   storeFile=relay-release.jks
   storePassword=…
   keyAlias=relay
   keyPassword=…
   ```

   or with environment variables `RELAY_KEYSTORE_FILE`, `RELAY_KEYSTORE_PASSWORD`, `RELAY_KEY_ALIAS`
   and `RELAY_KEY_PASSWORD`.

3. Build with `./gradlew :app:assembleRelease` (APK) or `./gradlew :app:bundleRelease` (Play Store bundle).

Before publishing a new version, raise `versionCode` and `versionName` in `app/build.gradle.kts`.

> [!IMPORTANT]
> An app signed with one key can't be updated by an APK signed with another. Switching from the debug
> key to a release key means uninstalling the old copy first (which clears its data).

## Installing on an Android TV

1. On the TV: **Settings → Device Preferences → About**, press **Build** seven times to unlock
   developer options, then turn on **USB debugging** (and **Network debugging** if offered) under
   **Developer options**.
2. Find the TV's IP address in its network settings.
3. From your computer:

   ```bash
   adb connect 192.168.1.50:5555
   adb -s 192.168.1.50:5555 install -r app/build/outputs/apk/release/app-release.apk
   ```

4. Accept the debugging prompt on the TV the first time. Relay appears in the TV's apps row.

Signing in on the TV: a QR code appears by itself; scan it with Telegram on your phone
(**Settings → Devices → Link Desktop Device**). See [ANDROID_TV.md](ANDROID_TV.md) for the phone–TV link.

## Windows

The `desktop` module is Relay for Windows. It doesn't need the Android SDK.

```bat
gradlew.bat :desktop:run                    :: run from source
gradlew.bat :desktop:createDistributable    :: portable app folder
gradlew.bat :desktop:packageExe             :: installer (.exe)
gradlew.bat :desktop:packageMsi             :: installer (.msi)
```

| Output | Where |
|---|---|
| Portable app | `desktop/build/compose/binaries/main/app/Relay/Relay.exe` (copy the whole `Relay` folder) |
| Installers | `desktop/build/compose/binaries/main/exe/` and `…/msi/` (Gradle downloads WiX by itself) |

`gradlew.bat :desktop:test -Prelay.smoke=true` also checks that TDLib and FFmpeg load and that streaming
and seeking work.

The Windows app keeps its settings and TDLib database in `%APPDATA%\Relay` and streamed songs in
`%LOCALAPPDATA%\Relay\cache`. It signs in as its own Telegram device by QR code. Keyboard: Space plays or
pauses, Ctrl+←/→ skip, Ctrl+F searches, Alt+← goes back.

## iPhone

iOS code compiles only on a Mac, so the [Build iOS](../.github/workflows/build-ios.yml) workflow runs it
on GitHub's macOS machines: it tests the shared code in the iPhone simulator and builds the `RelayKit`
framework. On a Mac you can run the same tasks:

```bash
./gradlew :ios:iosSimulatorArm64Test
./gradlew :ios:linkReleaseFrameworkIosArm64
```

On Windows or Linux, `./gradlew :ios:compileCommonMainKotlinMetadata` checks that `shared/` is still
cross-platform. The iPhone app itself is in progress; see the roadmap in
[FEATURES.md](../FEATURES.md#iphone-ios-version-in-progress).

## Tests

```bash
./gradlew test                     # every module's unit tests
./gradlew :app:testDebugUnitTest   # Android app only
```

Tests cover Smart Shuffle, listening stats and the shared data code (sync, playlist import, language and mood groups).
The shared tests run for Android, Windows and, in CI, the iPhone simulator.

## Continuous integration

| Workflow | Runs on | Does |
|---|---|---|
| [Build APK](../.github/workflows/build-apk.yml) | Every push and pull request, Ubuntu | Android unit tests, then a debug APK uploaded as **Relay-debug-apk** |
| [Build iOS](../.github/workflows/build-ios.yml) | Every push, macOS | Shared code tested in the iPhone simulator, `RelayKit` framework |

CI builds carry no Telegram keys, so they ask for keys on first launch.

## Troubleshooting

| Problem | Fix |
|---|---|
| `SDK location not found` | Set `sdk.dir` in `local.properties`, or the `ANDROID_HOME` environment variable |
| `Failed to find target android-37` | Install **Android SDK Platform 37** in the SDK Manager |
| Android refuses to update the app | The new APK is signed with a different key; uninstall the old one first |
| The app asks for API keys | The build had no `TG_API_ID` / `TG_API_HASH`; see [Telegram API keys](#telegram-api-keys) |
| Release build crashes but debug works | A class used by reflection was removed by R8; add a rule to `app/proguard-rules.pro` |
| Phone and TV don't link | Both need the same Relay version and Wi-Fi; routers with "AP / client isolation" block it |
