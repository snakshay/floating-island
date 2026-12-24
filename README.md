# Floating Island

Floating Island is a free, open-source (Apache-2.0) Android app that draws an interactive status pill around the camera cutout. It shows notifications, media playback, charging, timers, transfers, navigation, calls, recordings and system events. It works fully offline and never requests the INTERNET permission.

## Requirements for the build machine

| Tool | Version |
| --- | --- |
| JDK | 17 or later |
| Android SDK | Platform 36 (`platforms;android-36`) and matching build-tools |
| Gradle | Provided by the wrapper (`gradlew`), no separate install |

The app uses minSdk 29 (Android 10) and targetSdk/compileSdk 36.

## Setup

1. Install JDK 17 and set `JAVA_HOME` to it.
2. Install the Android SDK (command-line tools or Android Studio) with platform 36.
3. Point Gradle at the SDK, either by setting `ANDROID_HOME` or by creating `local.properties` in the repository root:

   ```
   sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk
   ```

   Do not commit `local.properties`.
4. Accept the SDK licences once: `sdkmanager --licenses`.

## Build commands

Use `gradlew.bat` on Windows and `./gradlew` on macOS and Linux.

| Command | Purpose |
| --- | --- |
| `gradlew assembleDebug` | Build the debug APK (`app/build/outputs/apk/debug`) |
| `gradlew assembleRelease` | Build the minified, resource-shrunk Release_APK (`app/build/outputs/apk/release`) |
| `gradlew test` | Run the `:core` unit tests (state machine, event router, notification filtering) |
| `gradlew checkNoInternet` | Fail if the merged release manifest contains INTERNET or ACCESS_NETWORK_STATE |
| `gradlew checkDependencies` | Fail if a banned dependency (analytics, ads, crash reporting, Lottie, material-icons-extended) is present |
| `gradlew checkNoIconsImport` | Fail if any file under `app/src` references `androidx.compose.material.icons` |
| `gradlew checkApkSize` | Fail if the Release_APK is larger than 6 MB |

The release build is signed with the debug key until you configure your own signing key, so it installs for testing but is not ready to publish. Do not commit keystores.

## Repository layout

- `core/` pure Kotlin module: models, state machine, event router, notification classifier, settings codec. Unit tested on the JVM.
- `app/` Android app: overlay, services, Compose settings UI.
- `docs/testing-on-phone.md` first-time guide to building, installing and testing on a phone.
- `docs/device-test-checklist.md` manual tests to run on real devices.
- `docs/design-decisions.md` clean-room and design decision log.
- `docs/privacy-policy.md` privacy policy text. The same text is bundled in the app and shown on the About screen.
- `LICENSE`, `NOTICE` Apache-2.0 licence and dependency licence list.

## Privacy

The app has no network permission, no analytics and no crash reporting. Notification content stays in memory and is never written to disk or logs. Backup and device transfer are disabled. See [docs/privacy-policy.md](docs/privacy-policy.md).

## Licence

Apache-2.0. See `LICENSE` and `NOTICE`.
