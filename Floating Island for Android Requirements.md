# Floating Island for Android: Requirements

Draft v1 · 23 December 2026 · Akshay

## Goal and scope

Build an original Android overlay that turns the camera cutout area into an interactive status pill, with its own name, visual design and code. Feature ideas come from the public Play Store description of Expressive Island and are restated here. Screenshots were not analysed, so all layout requirements below are proposals.

Out of scope for v1: sports scores, workout app integrations, widgets in the island, online features, iOS.

## Island states

| State | Behaviour |
| --- | --- |
| Resting | Small capsule around the cutout |
| Compact | Icon and short value, such as a timer countdown |
| Expanded | Card with details and actions |
| Hidden | Fullscreen apps, lock screen, or user-excluded apps |

## Functional requirements

| ID | Requirement | Priority |
| --- | --- | --- |
| F1 | Adjust position, width, height and alignment to fit any cutout | P0 |
| F2 | Show notifications as compact or expanded cards | P0 |
| F3 | Per-app allow list, display duration, filter silent and low-priority items | P0 |
| F4 | Media card with artwork, play, pause, skip and progress | P0 |
| F5 | Charging card with level and status; collapses on unplug | P0 |
| F6 | Timer and stopwatch display | P1 |
| F7 | Download and upload progress from notification progress data | P1 |
| F8 | Navigation turn updates | P2 |
| F9 | Voice recording status | P2 |
| F10 | Quick controls: volume, brightness, sound mode, torch | P1 |
| F11 | Tap, long-press and swipe shortcuts: launch app, screenshot, torch, assistant | P1 |
| F12 | Haptic feedback with selectable patterns | P2 |
| F13 | Enable, disable and reorder cards | P1 |
| F14 | Test notification preview in settings | P1 |

## Screens

1. Onboarding: explains each permission before requesting it.
2. Home: master toggle, live preview, permission status.
3. Appearance: size, position, colours, animation speed.
4. Notifications: app picker, style, duration, filters.
5. Integrations: toggle and reorder cards.
6. Gestures: assign actions.
7. About: privacy, feedback, plan.

## Permissions and platform

- Overlay: draw over apps (SYSTEM\_ALERT\_WINDOW), or an accessibility overlay.
- NotificationListenerService for notifications, and media session access for playback.
- Foreground service to keep the island alive; handle battery optimisation by device maker.
- Accessibility Service optional, used only where no other API works. It needs a clear disclosure and must pass Google Play policy review.
- WRITE\_SETTINGS for brightness; POST\_NOTIFICATIONS on Android 13+.
- Proposed minimum: Android 10 (API 29).

## Non-functional requirements

- Smooth animation at 60 fps or better, including on low-end devices.
- No polling while idle; target under 2% battery use per day.
- Notification content stays on the device and is never logged.
- Core features keep working when an optional permission is denied.
- Test on Pixel, Samsung, Xiaomi/POCO and OnePlus, in portrait, landscape and always-on display.

## Proposed architecture

Kotlin with Jetpack Compose. Native code suits this better than React Native because the app is mostly system services and overlay windows.

- Overlay controller: window placement and state machine.
- Event sources: one module per integration, emitting a common event model.
- Priority queue: decides which event occupies the island.
- Settings store: DataStore.

## Plans and milestones

All features are free and open source, with no paid tier, ads or billing.

1. M1: overlay, positioning, state machine.
2. M2: notifications, media, charging.
3. M3: gestures, quick controls, timers.
4. M4: device testing, open-source release.

## Acceptance criteria

- The island aligns with the cutout on all test devices after setup.
- A new allowed notification appears within 500 ms.
- The charging card collapses when the charger is removed.
- The service recovers after a reboot.

## Additional features

These come from the feature list of a GPL-3.0 [GitHub project](https://github.com/adnan781415-spec/poco-expressive-island), restated as behaviour.

| ID | Requirement | Priority |
| --- | --- | --- |
| F15 | Notification actions, inline reply, swipe to dismiss | P1 |
| F16 | Calls: caller name, duration, answer, decline, hang up | P2 |
| F17 | System events: Wi-Fi, Bluetooth, hotspot, VPN, USB, airplane mode, ringer, Do Not Disturb | P2 |
| F18 | Colours, opacity, outline, corner radius, light and dark themes | P1 |
| F19 | Animation style and speed; auto-collapse | P2 |
| F20 | Option to remove the island on the lock screen | P1 |
| F21 | Not included: AI assistant or any online feature | Excluded |

## Privacy requirements

- No analytics, ads or tracking. The app never requests the INTERNET permission.
- Request each permission only when its feature is switched on: contacts and phone state for calls, Bluetooth for accessory events.
- Publish a privacy policy, complete Play’s Data safety form and show a disclosure before enabling accessibility or notification access.

## Clean-room and licensing rules

- Build from this document only. Do not copy or translate source code, icons, images, text or the name from either app.
- If someone who has read the GitHub source writes the code, independence is harder to show; record design decisions and commit history.
- Choose a licence before the first release: Apache-2.0 (permissive) or GPL-3.0 (forks stay open). Check dependency licences.

## Tech stack

| Layer | Choice |
| --- | --- |
| Language and UI | Kotlin, Jetpack Compose, Material 3 |
| Async and state | Coroutines, Flow |
| Storage | DataStore |
| System APIs | WindowManager overlay, NotificationListenerService, MediaSessionManager, AccessibilityService (optional) |
| Build and test | Gradle Kotlin DSL, JUnit, Compose UI tests, GitHub Actions |
| SDK | Minimum 29; target the level Google Play currently requires |

## PC setup before development

The AI agent installs and verifies these before writing code. Commands assume Windows 10 or 11.

| Software | Purpose | Install |
| --- | --- | --- |
| Git | Version control | `winget install Git.Git` |
| Android Studio (stable) | IDE, bundled JDK, emulator | `winget install Google.AndroidStudio` |
| Android SDK Platform 36, Build-Tools, Platform-Tools, Command-line Tools, Emulator, system image | Build, deploy, test | Android Studio SDK Manager |
| Phone USB driver | Run on a real device | From the phone maker, or Google USB Driver for Pixel |

- Gradle and Kotlin need no separate install; use the project’s Gradle wrapper.
- Set `JAVA_HOME` to Android Studio’s `jbr` folder and `ANDROID_HOME` to the SDK folder; add `platform-tools` to `PATH`.
- The user reviews and accepts SDK licences, and enables USB debugging on the phone.
- Verify with `git --version` and `adb devices`. Once the project exists, run `gradlew assembleDebug`, `gradlew test` and `gradlew installDebug`.
- Hardware: 16 GB RAM recommended, about 20 GB free disk, virtualisation enabled for the emulator.

## Offline-only requirement

The app works fully without a network, and its data stays in the phone’s storage.

- No INTERNET permission, including any merged in by a library; CI fails the build if the final manifest contains it.
- No cloud sync, remote config, online crash reporting, in-app updater, web fonts or remote images.
- Settings are stored with DataStore in app-private storage. Notification content is held in memory only.
- Disable Android cloud backup and device transfer for app data.
- Bundle all icons, fonts and animations in the APK.
- Acceptance test: every feature works in airplane mode on a fresh install.

The development PC still needs internet to download tools and dependencies.
