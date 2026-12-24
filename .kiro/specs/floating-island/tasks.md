# Implementation Plan: Floating Island

## Overview

The plan builds the pure Kotlin `:core` module first, with its property tests, then the Android `:app` module. The user compiles on a separate machine, so the plan has checkpoints where the user builds and reports errors. The language is Kotlin, with Gradle Kotlin DSL. Property tests use Kotest Property with at least 200 iterations each.

Tasks marked with `*` are optional and can be skipped for a faster first build. Everything in the task list is code or configuration work. The final checkpoint is the user's device testing.

## Tasks

- [x] 1. Scaffold the Gradle project
  - [x] 1.1 Create root Gradle files and the version catalog
    - Write `settings.gradle.kts` (modules `:core` and `:app`), root `build.gradle.kts`, `gradle.properties` and `gradle/libs.versions.toml` with the pinned versions from the design (Gradle 8.11.1, AGP 8.9.1, Kotlin 2.1.20, Compose BOM 2025.04.01).
    - Add dependencies only from the design's size budget list, plus `kotest-property`, `junit` and `kotlinx-coroutines-test` for tests.
    - _Requirements: 28.1, 28.2, 27.2, 27.3_
  - [x] 1.2 Add the Gradle wrapper
    - Write `gradle/wrapper/gradle-wrapper.properties` for Gradle 8.11.1 and download `gradle-wrapper.jar`, `gradlew` and `gradlew.bat` from the official Gradle repository using PowerShell.
    - If the download fails, record in `docs/` that the user must run `gradle wrapper` on the build machine.
    - _Requirements: 28.1_
  - [x] 1.3 Create the module build files
    - `core/build.gradle.kts`: Kotlin JVM, JUnit and Kotest dependencies, `-Xno-param-assertions` style flags.
    - `app/build.gradle.kts`: `namespace` and `applicationId` `com.floatingisland`, minSdk 29, targetSdk and compileSdk 36, Compose enabled, release type with `isMinifyEnabled` and `isShrinkResources`, `localeFilters`, `dependenciesInfo` off, packaging excludes, debug-key signing fallback for release.
    - `app/proguard-rules.pro` with the `-assumenosideeffects` rule that removes `android.util.Log` calls.
    - _Requirements: 26.3, 27.5, 27.8, 28.1, 28.2_
  - [x] 1.4 Add the licence and repository files
    - `LICENSE` (Apache-2.0 text), `.gitignore` for Android and Gradle, `NOTICE` with a dependency licence list stub.
    - _Requirements: 28.3_

- [x] 2. Core models, settings and limits
  - [x] 2.1 Define the event and card model
    - Create `CardType` (with `defaultOrder`), `IslandEvent`, `CardContent` and its variants, `ActionInfo`, `SystemKind`, `Alignment`, `ThemeMode`, `AnimStyle`, `NotifStyle`, `Gesture`, `GestureAction` in `com.floatingisland.core`.
    - _Requirements: 3.1, 3.6, 15.1, 20.2_
  - [x] 2.2 Define settings and the settings codec
    - Create `Settings`, `LayoutSettings`, `Appearance`, `NotificationSettings`, `CardSettings`, `GestureMap` (with defaults), `HapticSettings`.
    - Create `SettingsCodec.encode` and `decode` to a `Map<String, Any>` form, with defaults for missing or unparseable fields and a delimited string form for sets and lists.
    - _Requirements: 1.5, 17.3, 26.6_
  - [ ]* 2.3 Write property test for settings round trip
    - **Property 2: Settings round trip**
    - **Validates: Requirements 1.5, 17.3**
  - [x] 2.4 Implement `AppearanceLimits` and `AnimationScale`
    - `coerce` for opacity (20 to 100), outline (0 to 4), animation speed (0.5 to 2), auto-collapse (2 to 30 s), display duration (2 to 30 s). `scaledMs(baseMs, speed)`.
    - _Requirements: 19.1, 20.3, 20.5, 23.5_
  - [ ]* 2.5 Write property test for settings coercion
    - **Property 13: Settings coercion stays in range**
    - **Validates: Requirements 19.1, 20.3, 20.5, 23.5**
  - [ ]* 2.6 Write property test for animation duration scaling
    - **Property 14: Animation durations scale with speed**
    - **Validates: Requirements 20.3**

- [x] 3. Island layout calculation
  - [x] 3.1 Implement `IslandLayout.compute` and `LayoutSettings.forOrientation`
    - Inputs: screen size, optional cutout rectangle, layout settings. Alignment, offsets, default size derived from the cutout, and clamping to the screen.
    - _Requirements: 1.1, 1.2, 1.3, 1.5, 1.6, 1.7_
  - [ ]* 3.2 Write property test for placement
    - **Property 1: Placement stays on screen**
    - **Validates: Requirements 1.1, 1.2, 1.7**
  - [ ]* 3.3 Write property test for orientation selection
    - **Property 3: Orientation selects its own layout**
    - **Validates: Requirements 1.6**

- [x] 4. Island state machine
  - [x] 4.1 Implement `IslandState`, `HideReason`, `MachineState`, `MachineInput` and `reduce`
    - Underlying state plus hide-reason set. Invalid inputs return the state unchanged.
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 21.1_
  - [ ]* 4.2 Write property test for transition legality
    - **Property 4: Transition legality**
    - **Validates: Requirements 2.2, 2.6, 2.10**
  - [ ]* 4.3 Write property test for hidden dominance and restoration
    - **Property 5: Hidden dominates, and unhiding restores**
    - **Validates: Requirements 2.1, 2.7, 2.8, 2.9, 21.1**
  - [ ]* 4.4 Write example tests for expand, collapse and auto-collapse
    - Single-transition tests for 2.3 and 2.4. Auto-collapse test with a virtual clock for 2.5.
    - _Requirements: 2.3, 2.4, 2.5_

- [x] 5. Event router
  - [x] 5.1 Implement `RouterState`, `RouterAction`, `RouterConfig`, `priorityOf` and `reduce`
    - Submit (update in place by key, drop disabled types), End, Tick (expiry), `displayed(config)` and `nextExpiryMs()`.
    - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 4.9, 4.10_
  - [ ]* 5.2 Write property test for priority order
    - **Property 7: Priority follows card order**
    - **Validates: Requirements 3.1, 17.3**
  - [ ]* 5.3 Write property test for the displayed event
    - **Property 6: Displayed event has the highest priority**
    - **Validates: Requirements 2.2, 2.6, 3.2, 3.3, 3.4**
  - [ ]* 5.4 Write property test for update in place
    - **Property 8: Update in place never duplicates**
    - **Validates: Requirements 3.5**
  - [ ]* 5.5 Write property test for disabled card types
    - **Property 9: Disabled card types are dropped**
    - **Validates: Requirements 3.7**
  - [ ]* 5.6 Write property test for expiry
    - **Property 10: Events expire after their duration**
    - **Validates: Requirements 4.9**

- [x] 6. Pure helper functions
  - [x] 6.1 Implement `NotificationInfo`, `NotificationClassifier` and `NotificationActions`
    - `classify` returns Ignore, Notification, Timer, Transfer, Navigation or Call. `visible` returns the first three actions.
    - _Requirements: 4.2, 4.3, 4.4, 4.5, 5.1, 8.1, 9.1, 9.2, 10.1, 12.1_
  - [ ]* 6.2 Write property test for the notification filter
    - **Property 11: Notification filter decision**
    - **Validates: Requirements 4.2, 4.3, 4.4, 4.5**
  - [ ]* 6.3 Write property test for the action cap
    - **Property 12: Action list is capped at three**
    - **Validates: Requirements 5.1**
  - [x] 6.4 Implement `DurationFormat`, `ProgressMath` and `MediaPosition`
    - `format` and `parse`; `percent`, `fillFraction`, `volumeIndex`; `MediaPosition.at`.
    - _Requirements: 6.5, 7.2, 8.2, 9.3, 12.4, 14.2_
  - [ ]* 6.5 Write property test for duration format round trip
    - **Property 15: Duration format round trip**
    - **Validates: Requirements 8.2, 12.4**
  - [ ]* 6.6 Write property test for fraction mappings
    - **Property 16: Fraction mappings stay in range and are monotone**
    - **Validates: Requirements 7.2, 9.3, 14.2**
  - [ ]* 6.7 Write property test for media position
    - **Property 17: Media position extrapolation**
    - **Validates: Requirements 6.5**
  - [x] 6.8 Implement `RingerCycle`, `GestureDispatcher`, `ListReorder` and `LockScreenRedaction`
    - _Requirements: 14.5, 14.6, 15.2, 17.2, 21.2_
  - [ ]* 6.9 Write property test for the ringer cycle
    - **Property 18: Ringer cycle**
    - **Validates: Requirements 14.5, 14.6**
  - [ ]* 6.10 Write property test for gesture dispatch
    - **Property 19: Gesture dispatch matches the assignment**
    - **Validates: Requirements 15.2**
  - [ ]* 6.11 Write property test for reorder
    - **Property 20: Reorder is a permutation**
    - **Validates: Requirements 17.2**
  - [ ]* 6.12 Write property test for lock screen redaction
    - **Property 21: Lock screen redaction**
    - **Validates: Requirements 21.2**

- [x] 7. Checkpoint: core module builds and tests pass
  - Run `gradlew :core:test` if a JDK 17 is available here. Otherwise ask the user to run it on the build machine and report any compile or test failures.

- [x] 8. App foundation
  - [x] 8.1 Write the manifest and static resources
    - Permissions: `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `WRITE_SETTINGS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `QUERY_ALL_PACKAGES` or a `<queries>` launcher intent, and nothing network related. Optional permissions (`READ_CONTACTS`, `READ_PHONE_STATE`, `BLUETOOTH_CONNECT`) are declared and requested at runtime only.
    - Declare services, receivers, `allowBackup="false"`, `dataExtractionRules` and `fullBackupContent` excluding everything, and the accessibility service config XML.
    - Add `strings.xml`, `themes.xml` and notification channel strings.
    - _Requirements: 22.4, 24.1, 24.2, 24.3, 26.1, 26.5_
  - [x] 8.2 Add vector icons and the adaptive launcher icon
    - Import the needed Material Symbols Rounded icons as vector drawable XML (one file each). Create the original launcher foreground, background and monochrome layers in `mipmap-anydpi-v26`.
    - _Requirements: 27.1, 27.4, 27.9_
  - [x] 8.3 Implement `IslandApp`, `AppGraph`, `IslandHub` and `SettingsRepository`
    - DataStore preferences using `SettingsCodec`, typed update functions, default `Settings` on `IOException`.
    - `IslandHub` exposes a `SharedFlow<RouterAction>` and a method for injecting sample events.
    - _Requirements: 17.3, 18.1, 18.3, 26.6_

- [x] 9. Overlay window and rendering
  - [x] 9.1 Implement `OverlayLifecycleOwner` and `OverlayController` window handling
    - Add, update and remove the `ComposeView` window with the flags from the design, cutout lookup for API 29 and 30+, outside-touch handling, focus toggle for inline reply, `BadTokenException` handling.
    - _Requirements: 1.1, 1.2, 1.4, 2.4, 25.4_
  - [x] 9.2 Implement `IslandOverlay` capsule, animation presets and gesture detection
    - Spring size, corner and alpha animation, three presets, speed scaling, snap when system animations are off, tap, long-press and swipe detection, haptic call on gesture.
    - _Requirements: 15.2, 16.1, 20.1, 20.2, 20.3, 20.4, 25.1_
  - [x] 9.3 Implement the Card renderers
    - Compact and Expanded layouts for Notification, Media, Charging, Timer, Transfer, Navigation, Recording, Call and System cards. Playback bars, charging fill, recording pulse and transfer ring drawn as vectors. `AnimatedContent` for content changes. Private-content redaction through `LockScreenRedaction`.
    - _Requirements: 4.6, 6.2, 6.3, 7.2, 7.5, 8.2, 8.3, 8.5, 9.3, 9.4, 10.2, 11.2, 12.2, 12.4, 12.5, 13.2, 20.6, 21.2_
  - [x] 9.4 Detect hide reasons
    - Keyguard state and screen on/off receiver, fullscreen from status-bar window insets, foreground package from the accessibility service for the Excluded_App_List.
    - _Requirements: 2.7, 2.8, 21.1, 21.3_
  - [x] 9.5 Wire the controller loop
    - Combine `Settings`, `RouterState` and `MachineState`. Run one expiry `delay` from `nextExpiryMs()`, the auto-collapse delay, and the initial state for new events from the notification style. Resize the window around state changes.
    - _Requirements: 2.2, 2.5, 2.6, 4.7, 4.8, 4.9, 19.4_

- [x] 10. Foreground service, boot and haptics
  - [x] 10.1 Implement `IslandService`
    - Foreground service with `specialUse` type and a low-importance notification channel, `START_STICKY`, starts the controller and sources, stops all work while the screen is off, removes the overlay on stop.
    - _Requirements: 21.3, 23.2, 23.3, 24.1, 24.4, 25.2_
  - [x] 10.2 Implement `BootReceiver`
    - Start the service on `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` when the master toggle is on.
    - _Requirements: 24.2, 24.3_
  - [x] 10.3 Implement `Haptics`
    - Tick, click, double click and heavy patterns through `VibrationEffect`, preview function, vibrator presence check.
    - _Requirements: 16.1, 16.2, 16.3, 16.4_

- [x] 11. Event sources
  - [x] 11.1 Implement `IslandNotificationListener`
    - Map `StatusBarNotification` to `NotificationInfo`, call the classifier, build events for Notification, Timer, Transfer, Navigation and Call (including the completion state and the call-name fallback), end events on removal, call `requestRebind` on disconnect. No logging of content.
    - _Requirements: 4.1, 4.9, 4.10, 8.1, 8.4, 9.1, 9.2, 9.4, 10.1, 10.3, 10.4, 12.1, 12.6, 12.8, 24.5, 26.3_
  - [x] 11.2 Implement notification actions, reply, dismiss and content intent
    - Send action `PendingIntent`s, deliver `RemoteInput` text, swipe-up cancel through the listener, body tap sends the content intent. Call answer, decline and hang-up use the same action path.
    - _Requirements: 5.2, 5.3, 5.4, 5.5, 5.6, 12.3_
  - [x] 11.3 Implement `MediaSessionSource`
    - Active session listener, controller callback, metadata and playback state to `CardContent.Media`, transport commands, end on session stop.
    - _Requirements: 6.1, 6.4, 6.6, 6.7_
  - [x] 11.4 Implement `ChargingSource`
    - Battery broadcasts only. Emit on connect, update level in place, end on disconnect, full status at 100%.
    - _Requirements: 7.1, 7.3, 7.4, 7.5, 7.6_
  - [x] 11.5 Implement `RecordingSource`
    - `AudioManager` recording callback. Emit on first active recording and end when none remain.
    - _Requirements: 11.1, 11.3, 11.4_
  - [x] 11.6 Implement `SystemEventSource`
    - Wi-Fi, Bluetooth (with and without device names), hotspot, USB, airplane mode, ringer mode and Do Not Disturb receivers, per-type enable switches, VPN from the system VPN notification.
    - _Requirements: 13.1, 13.3, 13.4, 13.5, 13.6_

- [x] 12. Quick controls and gesture actions
  - [x] 12.1 Implement `QuickControls` and its panel
    - Volume, brightness (disabled with a settings button when `WRITE_SETTINGS` is missing), ringer cycle with a DND hint, torch (hidden when there is no flash unit).
    - _Requirements: 14.1, 14.2, 14.3, 14.4, 14.5, 14.6, 14.7, 14.8_
  - [x] 12.2 Implement `GestureActions` and `IslandAccessibilityService`
    - Launch app, torch, assistant, expand, dismiss and screenshot. The accessibility service handles screenshots and foreground-package events and stays off by default.
    - _Requirements: 15.3, 15.4, 15.5, 15.6, 15.7_

- [x] 13. Checkpoint: app code compiles on the build machine
  - Ask the user to run `gradlew assembleDebug` on the build machine and report compile errors. Fix every reported error before continuing.

- [x] 14. Settings screens
  - [x] 14.1 Implement the navigation shell and theme
    - `sealed interface Screen`, bottom or rail navigation, Material 3 theme with light, dark, system and dynamic color.
    - _Requirements: 19.2, 19.3, 23.1_
  - [x] 14.2 Implement onboarding and the permission helper
    - Stepwise explanation before each system permission screen, status refresh on return, accessibility disclosure with required consent, `POST_NOTIFICATIONS` before the first service start on Android 13 and later.
    - _Requirements: 22.1, 22.2, 22.3, 22.4, 22.5, 22.7, 22.8_
  - [x] 14.3 Implement the Home screen
    - Master toggle (disabled without the overlay permission), live preview built from the real `IslandOverlay` composable, permission status rows, battery-optimization button, maker-specific background instructions.
    - _Requirements: 18.4, 22.6, 23.1, 23.2, 23.3, 24.6, 24.7_
  - [x] 14.4 Implement the Appearance screen
    - Size, position, alignment sliders for portrait and landscape, colors, opacity, outline, corner radius, theme mode, animation style, speed and auto-collapse.
    - _Requirements: 1.3, 1.7, 19.1, 19.2, 19.4, 20.2, 20.3, 20.5, 23.4_
  - [x] 14.5 Implement the Notifications screen
    - Searchable app picker for the Allow_List, style, display duration, filters, "Send test" button. Excluded_App_List editor (unavailable without accessibility).
    - _Requirements: 4.11, 18.1, 23.5, 23.9, 23.10_
  - [x] 14.6 Implement the Integrations screen
    - Card enable switches, drag-and-drop reorder through `ListReorder`, per-card preview button, system event toggles, permission explanation when enabling a card that needs one, lock-screen option.
    - _Requirements: 13.3, 17.1, 17.2, 17.3, 17.4, 18.2, 21.1, 23.6_
  - [x] 14.7 Implement the Gestures screen
    - Gesture-to-action assignment, haptic toggle, pattern picker with preview, hidden when there is no vibrator, screenshot marked unavailable without accessibility.
    - _Requirements: 15.1, 15.7, 16.2, 16.3, 16.4, 23.7_
  - [x] 14.8 Implement the About screen
    - Version, licence, full privacy policy text, feedback through an email intent.
    - _Requirements: 23.8, 26.9_

- [x] 15. Build checks, CI and documentation
  - [x] 15.1 Add Gradle verification tasks
    - `checkNoInternet` (merged release manifest has no `INTERNET` or `ACCESS_NETWORK_STATE`, and fails the build otherwise), `checkApkSize` (6 MB limit), `checkDependencies` (deny list: `material-icons`, Lottie, analytics and crash-reporting groups), and a check that no font files are in the APK.
    - _Requirements: 26.1, 26.2, 26.4, 27.2, 27.3, 27.6, 27.7_
  - [x] 15.2 Add the GitHub Actions workflow
    - Run `gradlew test`, `assembleRelease`, `checkNoInternet`, `checkDependencies` and `checkApkSize` on push and pull request.
    - _Requirements: 28.4_
  - [x] 15.3 Write the documentation
    - `README.md` with build steps for the build machine, `docs/device-test-checklist.md` (cutout alignment, 500 ms latency, airplane mode, reboot recovery, lock screen, always-on display, Pixel, Samsung, Xiaomi/POCO and OnePlus), `docs/design-decisions.md` clean-room log, and the privacy policy text used by the About screen.
    - _Requirements: 26.8, 26.9, 28.1, 28.3_

- [ ] 16. Example unit tests
  - [ ]* 16.1 Write example tests for mappings and fallbacks
    - Default card order (3.6), notification style to initial state (4.7, 4.8), call-name fallback (12.8), Bluetooth without names (13.6), haptic pattern list (16.2), animation presets (20.2), manufacturer to instruction key (24.7), sticky restart return value (24.4), first-run onboarding flag (22.1).
    - _Requirements: 3.6, 4.7, 4.8, 12.8, 13.6, 16.2, 20.2, 22.1, 24.4, 24.7, 28.5_

- [x] 17. Version 2: dependency check
  - [x] 17.1 Narrow the icon rule and add a source check
    - The `checkDependencies` deny list now bans `material-icons-extended` only. This change is already in `app/build.gradle.kts`, so check it.
    - Add `checkNoIconsImport`, which fails if any file under `app/src` references `androidx.compose.material.icons`. Run it from `check`, and add it to the CI workflow and the README table.
    - _Requirements: 27.2_

- [x] 18. Version 2: core models and helpers
  - [x] 18.1 Extend the models and settings, and keep `:app` compiling
    - In `Model.kt`:
      - Add `IslandEvent.sourcePackage`, and the enums `PlugType` and `ChargeSpeed`.
      - Add `Notification.accentColor`.
      - Add `Media.artworkKey`, `Media.accentColor` and `Media.canSeek`.
      - Add `Charging.plug`, `Charging.voltageMv`, `Charging.powerMw` and `Charging.timeToFullMs`.
      - Give every new field a default.
    - In `EventRouter.kt`, add `RouterConfig.suppressedPackage`.
    - In `Settings.kt`:
      - Replace `hideOnLockScreen` with `showOnLockScreen` (default false).
      - Add `unlockAnimation` (default true) and `hideWhileAppOpen` (default true).
      - Remove `Appearance.background`, `Appearance.content` and `Appearance.outlineColor`.
    - In `SettingsCodec`:
      - Read the legacy `hideOnLockScreen` key as its inverse when `showOnLockScreen` is missing.
      - Ignore the legacy color keys.
    - Update every `:app` use of the removed or renamed fields so the app still compiles:
      - `HideReasonDetector`, `IslandOverlay`, the cards, `AppearanceScreen`, `IntegrationsScreen` and `SettingsRepository`.
      - Use a fixed black fill and white content in the overlay for now.
      - Rename `setHideOnLockScreen` to `setShowOnLockScreen`, and add setters for the two new switches.
    - _Requirements: 21.1, 30.10, 33.1, 33.9, 35.1, 35.5_
  - [ ]* 18.2 Write example tests for the settings migration
    - Decoding a map with only `hideOnLockScreen = true` gives `showOnLockScreen = false`, and decoding `false` gives `true`.
    - Decoding a map that still has the legacy color keys succeeds and returns the defaults for everything else.
    - _Requirements: 30.10, 33.9_
  - [x] 18.3 Add `visible`, `stack` and `hiddenCount` to `RouterState`, and build `displayed` on `visible`
    - `visible` returns the active events minus those whose `sourcePackage` equals `config.suppressedPackage`, in priority order (ties: newest `postedAtMs`, then key).
    - Existing behavior must not change when `suppressedPackage` is null.
    - _Requirements: 34.2, 34.3, 34.4, 35.2, 35.3, 35.4_
  - [ ]* 18.4 Write property test for the activity stack order
    - **Property 23: Activity stack order**
    - **Validates: Requirements 34.1, 34.2, 34.3, 34.4**
  - [ ]* 18.5 Write property test for foreground suppression
    - **Property 24: Foreground suppression**
    - **Validates: Requirements 35.2, 35.3, 35.4, 35.6**
  - [x] 18.6 Implement the version 2 pure helpers
    - The design's "New pure helpers" table lists them:
      - `LayoutStepper`: `step`, `canStep`, `TAP_STEP`, `HOLD_STEP`, plus `stepsForHold(heldMs, timeoutMs = 400, intervalMs = 100)`.
      - `ChargePower.watts` and `ChargeSpeed.of`.
      - `ColorMath`, `ContentColor.on`, `AccentColor.from`, `GlassTint.alpha` and `ForegroundFilter.accept`.
    - _Requirements: 29.2, 29.3, 29.4, 29.5, 31.3, 31.4, 31.5, 32.2, 33.5, 33.6, 33.8, 35.7_
  - [ ]* 18.7 Write property test for layout stepping
    - **Property 22: Layout stepping stays in range**
    - **Validates: Requirements 29.2, 29.3, 29.4, 29.5**
  - [ ]* 18.8 Write property test for content color legibility
    - **Property 25: Content color is legible**
    - **Validates: Requirements 32.2, 33.5, 33.6**
  - [ ]* 18.9 Write property test for charging power normalization
    - **Property 26: Charging power normalization**
    - **Validates: Requirements 31.3, 31.4, 31.5**

- [x] 19. Checkpoint: core module builds and tests pass (version 2)
  - Ask the user to run `gradlew :core:test` and `gradlew assembleDebug` on the build machine and report failures. Fix every reported error before continuing.

- [x] 20. Version 2: overlay hosting and lock screen
  - [x] 20.1 Add `OverlayHost` and move the window when the Accessibility_Helper connects
    - `OverlayHost` interface with `AppOverlayHost` (`TYPE_APPLICATION_OVERLAY`) and `AccessibilityOverlayHost` (the connected service's `WindowManager`, `TYPE_ACCESSIBILITY_OVERLAY`).
    - `OverlayController.switchHost(host)` reuses the `ComposeView` and the lifecycle owner. If adding to the new host fails, it stays on the old host.
    - `IslandAccessibilityService` exposes `windowManagerOrNull()`, filters `foregroundPackage` through `ForegroundFilter` and debounces it by 250 ms.
    - The controller follows `IslandAccessibilityService.connected`.
    - _Requirements: 30.2, 30.3, 30.9, 35.7_
  - [x] 20.2 Implement the lock glyph and the Unlock_Animation
    - `HideReasonDetector` uses `showOnLockScreen` and exposes `unlocks: SharedFlow<Long>` from `ACTION_USER_PRESENT`.
    - The controller adds `locked` and `unlockToken` to `UiModel`, respecting the `unlockAnimation` setting.
    - In `IslandOverlay`, `LockGlyph` uses two Canvas paths (body and shackle). `UnlockAnimation` runs the three-step sequence from the design, divided by the Animation_Speed, and is skipped when system animations are off.
    - _Requirements: 21.1, 30.5, 30.7, 30.8_

- [x] 21. Version 2: source metadata
  - [x] 21.1 Add artwork, accent, seek support and source package to `MediaSessionSource`
    - Read the artwork from the album art, art or display icon metadata, scaled to at most 256 px. Store it in a new in-memory `ArtworkStore`, which clears the entry when the event ends.
    - Compute the accent from a 32 × 32 copy with `AccentColor.from`.
    - Set `canSeek` from `ACTION_SEEK_TO`, and `sourcePackage` from the controller's package.
    - _Requirements: 32.1, 32.2, 32.5, 35.1_
  - [x] 21.2 Add source package and app-icon accent to `IslandNotificationListener`
    - Set `sourcePackage = sbn.packageName` for every event type the listener builds.
    - Compute the accent from a 24 × 24 render of the app icon, kept in a 32-entry LRU cache. Use null on failure.
    - _Requirements: 33.5, 35.1_
  - [x] 21.3 Add charger type, voltage, power and time to full to `ChargingSource`
    - Read the plug type and voltage from `ACTION_BATTERY_CHANGED`, and the time to full from `computeChargeTimeRemaining()`.
    - While `chargingVisible` (a `StateFlow<Boolean>` passed in from the controller) is true and the screen is on, read `BATTERY_PROPERTY_CURRENT_NOW` every 2 s. Compute power with `ChargePower.watts`, and resubmit in place only when it changes by more than 0.1 W.
    - _Requirements: 31.1, 31.2, 31.3, 31.4_

- [x] 22. Version 2: stack, suppression and glass
  - [x] 22.1 Wire suppression, the stack and window sizing in `IslandController`
    - Set `config.suppressedPackage` from the foreground package when `hideWhileAppOpen` is on and the helper is connected.
    - Add `stack`, `hiddenCount` and `secondary` (stack[1] while Compact) to `UiModel`.
    - In `rectFor`:
      - The Compact width covers the pill, a 6 dp gap and the bubble, on the side with more room.
      - The Expanded height comes from the design's height table plus 8 dp gaps, corrected by `onStackMeasured(px)` and capped at 60% of the screen.
    - Publish `chargingVisible` and pass it to `ChargingSource` in `IslandService`.
    - _Requirements: 34.1, 34.2, 34.7, 35.2, 35.3, 35.4, 31.2_
  - [x] 22.2 Implement `GlassCard` and the opaque pill
    - Create the new file `overlay/cards/GlassCard.kt`:
      - Tint (accent or neutral `#1C1C1E`) at `GlassTint.alpha(opacity)`.
      - A white 8%-to-0% highlight gradient.
      - A 1 dp edge in content color at 20% alpha, or `outlineDp` when set.
      - An optional artwork underlay drawn with `Modifier.blur(40.dp)` on API 31+, and a 16 px downscaled bitmap stretched up on API 29 and 30.
      - Content color from `ContentColor.on`.
    - Draw the pill in `IslandOverlay` opaque black in Resting and Compact.
    - _Requirements: 33.2, 33.3, 33.4, 33.5, 33.6, 33.7, 33.8_
  - [x] 22.3 Render the Secondary_Bubble and the stacked Expanded Cards in `IslandOverlay`
    - Show the bubble beside the Compact pill. A tap on it runs the tap Gesture_Action.
    - In Expanded state, show up to three `GlassCard`s in priority order:
      - Cards enter and leave with `AnimatedVisibility` and move into place with a spring.
      - Show a "+N more" label when `hiddenCount` is above 0.
      - Use `verticalScroll` beyond 60% of the screen height, and report the measured height through `onStackMeasured`.
    - Each card has independent callbacks. Swipe up on a Notification Card ends only that event.
    - Add a press scale to 0.96 with a spring back, and fade and scale content in once more than half of the size spring is done.
    - _Requirements: 34.1, 34.2, 34.3, 34.5, 34.6, 34.7, 36.2, 36.3_

- [x] 23. Version 2: card redesign
  - [x] 23.1 Import the filled card icons
    - Download Material Symbols Rounded (FILL = 1, weight 500) as `ic_<name>_fill.xml` for these icons:
      - play_arrow, pause, skip_next, skip_previous
      - music_note, bolt, call, call_end
      - notifications, timer, download, upload, navigation, mic
      - wifi, bluetooth, airplanemode_active, do_not_disturb_on, vpn_key, usb, lock
    - Remove the tint attribute and record the source in `docs/design-decisions.md`. If downloads fail, author the paths and record that instead.
    - _Requirements: 36.1, 27.1_
  - [x] 23.2 Rebuild the Media Card in a new file, `overlay/cards/MediaCard.kt`
    - Compact layout: rounded artwork thumbnail, plus a four-bar equaliser with random phases, tinted with the accent.
    - Expanded layout:
      - Artwork, title and artist on a `GlassCard` with the artwork underlay.
      - A seek bar that keeps a local position while dragging and sends `onSeekTo` on release. It is progress-only when `canSeek` is false.
      - Elapsed time and remaining time (shown as `-m:ss`).
      - Filled previous, play/pause and next buttons, with play/pause in a large white circle.
    - Use a music placeholder when there is no artwork.
    - Remove the old Media renderer from `Cards.kt`.
    - _Requirements: 32.3, 32.4, 32.5, 32.6, 32.7_
  - [x] 23.3 Rebuild the Charging Card in a new file, `overlay/cards/ChargingCard.kt`
    - Compact layout: battery glyph filled to the level, the percentage and a bolt.
    - Expanded layout:
      - The title "Charging", "Fast charging" or "Slow charging" from `ChargeSpeed`, and "W • V" when power is known.
      - The large percentage.
      - Two sine-wave layers drifting in opposite directions, at a height matching the level, with rising bubbles.
      - Orange accent, or green when full.
    - Hide the values when power is null.
    - Remove the old Charging renderer from `Cards.kt`.
    - _Requirements: 31.5, 31.6, 31.7, 31.8_
  - [x] 23.4 Add `RollingNumber` and modernize the remaining indicators
    - `RollingNumber` has per-digit vertical slide and uses tabular figures (`fontFeatureSettings = "tnum"`).
    - Use it in the Timer, Call and Recording cards.
    - Add a pulsing ring for Recording and a gradient sweep ring for Transfer, and switch all cards to the filled icons.
    - With system animations off, show every indicator as a static image.
    - _Requirements: 36.4, 36.5, 36.7_

- [x] 24. Version 2: settings screens
  - [x] 24.1 Add the settings UI kit and apply it to every screen
    - `SettingsGroup` (rounded card with header) and `SettingRow` (icon in a tonal circle, title, subtitle, trailing slot), in `ui/components/`.
    - Apply them to Home, Appearance, Notifications, Integrations, Gestures and About.
    - _Requirements: 36.6_
  - [x] 24.2 Remove the color pickers and add Step_Buttons on the Appearance screen
    - Remove the color section and its strings.
    - `StepperSliderRow` combines the slider with minus and plus `RepeatingStepButton`s, using `LayoutStepper`:
      - A tap steps 1 px.
      - A hold steps 5 px at once and then every 100 ms, with a tick haptic when haptics are on.
      - A button is disabled at its limit, and every step is written through the layout updaters.
    - "Auto" width and height start from the size derived with `IslandLayout.compute` from the activity's display cutout.
    - _Requirements: 29.1, 29.2, 29.3, 29.4, 29.5, 29.6, 29.7, 33.1_
  - [x] 24.3 Add the version 2 switches to the Integrations screen
    - Show on lock screen, unlock animation, and hide while the app is open.
    - Without the Accessibility_Helper, the lock-screen and hide-while-open switches show as unavailable, with a button to the accessibility disclosure.
    - _Requirements: 30.1, 30.4, 30.6, 35.5, 35.6_
  - [ ]* 24.4 Write an example test for the hold cadence
    - `LayoutStepper.stepsForHold`: 0 steps before 400 ms, 1 step at 400 ms, and 1 more for every further 100 ms.
    - _Requirements: 29.3_
  - [x] 24.5 Update the device documentation
    - Add the version 2 checks to `docs/device-test-checklist.md` and `docs/testing-on-phone.md`:
      - lock-screen display with the helper on and off, and the unlock animation;
      - charging power on several chargers;
      - media artwork and accent with Spotify;
      - seek scrubbing;
      - the stack with media plus charging;
      - hiding the card while Spotify is open.
    - _Requirements: 30.2, 31.1, 32.1, 34.1, 35.2_

- [x] 25. Final checkpoint: release build and device tests
  - Ask the user to run `gradlew test` and `gradlew assembleRelease` on the build machine, confirm the APK size check passes, and work through `docs/device-test-checklist.md`. Fix every reported problem.

## Notes

- Each property test task maps to exactly one property in the design and carries the comment `Feature: floating-island, Property N: <title>`.
- Tasks that use Android APIs cannot be compiled on this machine. Checkpoints 13, 19 and 25 are where the user builds and reports problems.
- Tasks 17 to 24 are version 2 (Requirements 29 to 36), added after the first device build.
- Risks listed in the design (VPN detection, fullscreen detection, Gradle wrapper download) have fallbacks noted in tasks 1.2 and 11.6.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["1.2", "1.3", "1.4"] },
    { "id": 2, "tasks": ["2.1"] },
    { "id": 3, "tasks": ["2.2", "4.1", "5.1", "6.1", "6.4"] },
    { "id": 4, "tasks": ["2.3", "2.4", "3.1", "4.2", "4.3", "4.4", "5.2", "5.3", "5.4", "5.5", "5.6", "6.2", "6.3", "6.5", "6.6", "6.7", "6.8"] },
    { "id": 5, "tasks": ["2.5", "2.6", "3.2", "3.3", "6.9", "6.10", "6.11", "6.12", "16.1"] },
    { "id": 6, "tasks": ["7"] },
    { "id": 7, "tasks": ["8.1", "8.2", "8.3", "15.1", "15.3"] },
    { "id": 8, "tasks": ["9.1", "10.3", "11.1", "11.4", "11.5", "11.6", "15.2"] },
    { "id": 9, "tasks": ["9.2", "11.2", "11.3", "12.2"] },
    { "id": 10, "tasks": ["9.3", "9.4", "12.1"] },
    { "id": 11, "tasks": ["9.5"] },
    { "id": 12, "tasks": ["10.1"] },
    { "id": 13, "tasks": ["10.2"] },
    { "id": 14, "tasks": ["13"] },
    { "id": 15, "tasks": ["14.1"] },
    { "id": 16, "tasks": ["14.2", "14.3", "14.4", "14.5", "14.6", "14.7", "14.8"] },
    { "id": 17, "tasks": ["17.1", "18.1"] },
    { "id": 18, "tasks": ["18.2", "18.3", "18.6"] },
    { "id": 19, "tasks": ["18.4", "18.5", "18.7", "18.8", "18.9"] },
    { "id": 20, "tasks": ["19"] },
    { "id": 21, "tasks": ["20.1", "21.1", "21.2", "21.3", "22.2", "23.1", "24.1"] },
    { "id": 22, "tasks": ["20.2", "23.2", "23.3", "24.2", "24.3"] },
    { "id": 23, "tasks": ["22.1", "23.4", "24.4"] },
    { "id": 24, "tasks": ["22.3", "24.5"] },
    { "id": 25, "tasks": ["25"] }
  ]
}
```
