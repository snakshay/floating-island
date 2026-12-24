# Design Document

## Overview

Floating Island is a single-APK Android app written in Kotlin. It draws a pill-shaped overlay window around the camera cutout and fills it with cards for notifications, media, charging, timers, transfers, navigation, recording, calls and system events. It works offline and holds all notification content in memory.

### Key decisions

| Decision | Choice | Reason |
| --- | --- | --- |
| Module split | `:core` (pure Kotlin/JVM) and `:app` (Android) | State machine, router, filters and math are pure functions. They run in plain JUnit without an emulator or Robolectric, which suits a user who builds on a separate machine. `:core` compiles into the same APK, so the split costs no size. |
| UI | Jetpack Compose for both the overlay and the settings screens | One toolkit, one animation system. Spring animations are built in. |
| Overlay hosting | `ComposeView` inside a `TYPE_APPLICATION_OVERLAY` window added by `Island_Service` | Needs the `SYSTEM_ALERT_WINDOW` permission only. The Accessibility_Helper stays optional. |
| State model | Unidirectional: `Event_Source` → `Event_Router` → `Island_State_Machine` → `Overlay_Controller` | Each stage is a pure reducer, so each is property-testable. |
| Dependency injection | Manual (one `AppGraph` object created in `Application`) | Hilt and Dagger add size and build time with no benefit at this scale. |
| Navigation | A `sealed interface Screen` held in a `rememberSaveable` state | Avoids the navigation library. Seven screens do not need it. |
| Storage | Preferences DataStore | Matches the source document. Lists are stored as delimited strings, so no serialization library is needed. |
| Icons | Material Symbols Rounded, imported one icon at a time as vector XML | See Requirement 27. Typically 300 to 600 bytes per icon. |
| Animations | Compose `spring`, `Animatable`, `AnimatedContent`, `rememberInfiniteTransition` | No Lottie, GIF or video (Requirement 27.3). |
| Persistence of content | None. Island_Events live only in memory. | Requirement 26.3. |
| Release logging | R8 rule removes all `android.util.Log` calls | Guarantees notification text cannot reach logcat in release (Requirement 26.3). |

### Assumed versions

The AI agent cannot verify the newest versions from this machine, so the plan pins a conservative, mutually compatible set in `gradle/libs.versions.toml`. The user can raise them if the build machine's Android Studio asks for it.

| Tool | Version |
| --- | --- |
| Gradle | 8.11.1 |
| Android Gradle Plugin | 8.9.1 (first version that supports compileSdk 36) |
| Kotlin | 2.1.20 |
| Compose BOM | 2025.04.01 |
| JDK | 17 |

## Architecture

```mermaid
flowchart LR
    subgraph Sources[Event sources]
        NL[Notification_Listener\nclassifier]
        MS[MediaSessionSource]
        CH[ChargingSource]
        RC[RecordingSource]
        SY[SystemEventSource]
    end
    NL --> Hub
    MS --> Hub
    CH --> Hub
    RC --> Hub
    SY --> Hub
    Hub[IslandHub\nSharedFlow of Island_Event actions] --> ER[Event_Router\npure reducer]
    ER --> SM[Island_State_Machine\npure reducer]
    ST[(Settings_Store\nDataStore)] --> ER
    ST --> OC
    SM --> OC[Overlay_Controller]
    OC --> WM[WindowManager\nComposeView overlay]
    WM -->|gestures| GD[GestureDispatcher]
    GD --> AC[Actions: launch, torch,\nassistant, screenshot, controls]
    SVC[Island_Service\nforeground] --- OC
    SVC --- Sources
    UI[Settings_UI\nCompose screens] --> ST
    UI -->|test events| Hub
```

### Process layout

- `IslandApp` (Application) creates `AppGraph`: `SettingsRepository`, `IslandHub`, `EventRouter` holder, haptics and system-control helpers.
- `IslandService` (foreground, type `specialUse`) owns the `OverlayController` and every Event_Source except the notification-based ones.
- `IslandNotificationListener` (system-bound `NotificationListenerService`) classifies notifications and pushes actions into `IslandHub`. It also hosts the `MediaSessionManager` hook, because `getActiveSessions` requires a notification-listener component.
- `IslandAccessibilityService` is optional. It provides the screenshot action and foreground-app detection for the Excluded_App_List.
- `BootReceiver` handles `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.

### State machine

```mermaid
stateDiagram-v2
    [*] --> Resting
    Resting --> Compact: EventSelected
    Compact --> Resting: EventEnded (queue empty)
    Compact --> Expanded: Expand
    Expanded --> Compact: Collapse / AutoCollapse / EventSelected
    Expanded --> Resting: EventEnded (queue empty)
    Resting --> Hidden: HideReason added
    Compact --> Hidden: HideReason added
    Expanded --> Hidden: HideReason added
    Hidden --> Resting: all HideReasons removed, no event
    Hidden --> Compact: all HideReasons removed, event active
```

Hidden is not a stored state. The machine stores an underlying state (Resting, Compact or Expanded) and a set of hide reasons. The effective state is Hidden whenever the set is non-empty. Events keep updating the underlying state while hidden, so removing the last hide reason restores the correct state (Requirement 2.9).

## Components and Interfaces

### `:core` module (pure Kotlin)

All types live in `com.floatingisland.core`.

```kotlin
enum class CardType { Call, Navigation, Media, Timer, Recording, Transfer, Charging, Notification, System }

data class IslandEvent(
    val key: String,              // stable id: "notif:<sbn key>", "media", "charging", ...
    val type: CardType,
    val content: CardContent,
    val postedAtMs: Long,
    val durationMs: Long?,        // null = lives until ended by its source
    val startExpanded: Boolean = false,
)

sealed interface CardContent {
    data class Notification(val appPackage: String, val title: String, val text: String,
                            val isPrivate: Boolean, val actions: List<ActionInfo>, val hasImage: Boolean) : CardContent
    data class Media(val title: String, val artist: String, val playing: Boolean,
                     val positionMs: Long, val positionUpdatedAtMs: Long, val speed: Float, val durationMs: Long) : CardContent
    data class Charging(val levelPercent: Int, val full: Boolean) : CardContent
    data class Timer(val baseTimeMs: Long, val countDown: Boolean) : CardContent
    data class Transfer(val progress: Int, val max: Int, val indeterminate: Boolean, val done: Boolean) : CardContent
    data class Navigation(val title: String, val text: String) : CardContent
    data class Recording(val startedAtMs: Long) : CardContent
    data class Call(val displayName: String, val incoming: Boolean, val connectedAtMs: Long?) : CardContent
    data class System(val kind: SystemKind, val label: String, val on: Boolean) : CardContent
}
```

#### EventRouter (Requirements 3, 4.9, 4.10, 17.3)

A pure reducer. No clock and no coroutines inside.

```kotlin
data class RouterConfig(val cardOrder: List<CardType>, val enabled: Set<CardType>)
data class RouterState(val active: Map<String, IslandEvent> = emptyMap(), val expiresAt: Map<String, Long> = emptyMap()) {
    fun displayed(config: RouterConfig): IslandEvent?     // highest priority; ties go to the newest postedAtMs, then key
    fun nextExpiryMs(): Long?
}
sealed interface RouterAction {
    data class Submit(val event: IslandEvent, val nowMs: Long) : RouterAction   // add or update in place by key
    data class End(val key: String) : RouterAction
    data class Tick(val nowMs: Long) : RouterAction                            // removes expired events
}
fun reduce(state: RouterState, action: RouterAction, config: RouterConfig): RouterState
fun priorityOf(type: CardType, order: List<CardType>): Int
```

Queued events are simply the other entries in `active`. The displayed one is derived, so there is no separate queue to keep in sync. `Submit` of a disabled card type returns the state unchanged.

Expiry has no polling. The `OverlayController` reads `nextExpiryMs()` and runs one `delay` until then. It re-arms the delay after every state change.

Default order, highest first: Call, Navigation, Media, Timer, Recording, Transfer, Charging, Notification, System. This satisfies Requirement 3.6 (Call > Navigation > Media and Timer > the rest).

#### IslandStateMachine (Requirement 2, 21.1)

```kotlin
enum class IslandState { Resting, Compact, Expanded, Hidden }
enum class HideReason { Fullscreen, ExcludedApp, LockScreen }
data class MachineState(val underlying: IslandState = IslandState.Resting, val hide: Set<HideReason> = emptySet()) {
    val effective: IslandState get() = if (hide.isEmpty()) underlying else IslandState.Hidden
}
sealed interface MachineInput {
    object EventSelected; object EventEndedQueueEmpty; object Expand; object Collapse; object AutoCollapse
    data class HideAdded(val reason: HideReason); data class HideRemoved(val reason: HideReason)
}
fun reduce(state: MachineState, input: MachineInput): MachineState
```

Inputs that are not valid for the current underlying state return the state unchanged (Requirement 2.10). `underlying` is never `Hidden`.

#### Pure helpers

| Function | Purpose | Requirements |
| --- | --- | --- |
| `IslandLayout.compute(screen, cutout?, LayoutSettings): IntRect` | First-start placement, alignment, offsets, and clamping to the screen. Alignment means the island's left, center or right edge lines up with the cutout's same edge before offsets apply. | 1.1, 1.2, 1.7 |
| `LayoutSettings.forOrientation(...)` | Picks the portrait or landscape values. | 1.5, 1.6 |
| `NotificationClassifier.classify(info, filters, allowList): Decision` | Decides: ignore, or which Event_Source handles it (Notification, Timer, Transfer, Navigation, Call). Media-style notifications are ignored here because the media source handles them. | 4.2 to 4.5, 8.1, 9.1, 10.1, 12.1 |
| `NotificationActions.visible(actions): List<ActionInfo>` | First three actions in order. | 5.1 |
| `ProgressMath.percent(progress, max)`, `fillFraction(level)`, `volumeIndex(fraction, min, max)` | Integer and fraction conversions that stay in range. | 7.2, 9.3, 14.2 |
| `MediaPosition.at(nowMs, content)` | Extrapolates playback position from the last report, clamped to the duration. | 6.5 |
| `DurationFormat.format(totalSeconds)` and `parse(text)` | `m:ss` below one hour, `h:mm:ss` from one hour. | 8.2, 12.4 |
| `RingerCycle.next(current, dndGranted)` | normal → vibrate → silent → normal. Skips silent without DND access. | 14.5, 14.6 |
| `GestureDispatcher.actionFor(map, gesture)` | Lookup of the assigned Gesture_Action. | 15.2 |
| `ListReorder.move(list, from, to)` | Returns a permutation of the list. | 17.2 |
| `AppearanceLimits.coerce(settings)` | Clamps opacity 20 to 100, outline 0 to 4 dp, animation speed 0.5 to 2, auto-collapse 2 to 30 s, display duration 2 to 30 s. | 19.1, 20.3, 20.5, 23.5 |
| `AnimationScale.scaledMs(baseMs, speed)` | `baseMs / coerce(speed)`, rounded. | 20.3 |
| `LockScreenRedaction.apply(content, keyguardShowing)` | Replaces title and text for private notifications while the keyguard shows. | 21.2 |
| `SettingsCodec.encode/decode` | Settings object to and from the key-value form stored in DataStore. | 1.5, 17.3 |

### `:app` module (Android)

| Component | Responsibility | Requirements |
| --- | --- | --- |
| `IslandService` | Foreground service. Starts sources, the controller and the screen-state receiver. Returns `START_STICKY`. Pauses ticks and animation while the screen is off. | 21.3, 24.1, 24.4 |
| `OverlayController` | Adds, updates and removes the overlay window. Collects `Settings`, `RouterState` and `MachineState`, drives Compose, schedules the expiry delay and the auto-collapse delay. | 1, 2, 19.4, 20 |
| `IslandOverlay` (Compose) | The capsule, Card renderers, gesture detection (tap, long-press, swipes) and animations. | 4.6, 6 to 12, 14, 15 |
| `OverlayLifecycleOwner` | Small class implementing `LifecycleOwner`, `SavedStateRegistryOwner` and `ViewModelStoreOwner`, because a `ComposeView` outside an activity needs them. | 1, 2 |
| `IslandNotificationListener` | Maps `StatusBarNotification` to `NotificationInfo`, calls the classifier, builds events, and handles actions, reply and cancel. Requests rebind in `onListenerDisconnected`. | 4, 5, 8 to 10, 12, 24.5 |
| `MediaSessionSource` | `OnActiveSessionsChangedListener` plus a `MediaController.Callback` on the active session. Sends transport commands. | 6 |
| `ChargingSource` | Registers for `ACTION_BATTERY_CHANGED`, `ACTION_POWER_CONNECTED` and `ACTION_POWER_DISCONNECTED`. | 7 |
| `RecordingSource` | `AudioManager.registerAudioRecordingCallback`. | 11 |
| `SystemEventSource` | Broadcast receivers for Wi-Fi, Bluetooth, hotspot, USB, airplane mode, ringer mode and Do Not Disturb. VPN is covered under Risks. | 13 |
| `QuickControls` | Volume (`AudioManager`), brightness (`Settings.System`, needs `WRITE_SETTINGS`), ringer (`AudioManager`), torch (`CameraManager.setTorchMode`, no permission). | 14 |
| `GestureActions` | Launch app, torch, assistant (`ACTION_ASSIST`), screenshot (through the accessibility service). | 15 |
| `Haptics` | `VibrationEffect` predefined effects (tick, click, double click, heavy click) with a waveform fallback. | 16 |
| `IslandAccessibilityService` | Screenshot (`GLOBAL_ACTION_TAKE_SCREENSHOT`) and foreground-package events for the Excluded_App_List. Disabled by default. | 2.8, 15.6 |
| `BootReceiver` | Starts the service after boot and after an app update when the master toggle is on. | 24.2, 24.3 |
| `SettingsRepository` | DataStore wrapper exposing `Flow<Settings>` and typed update functions. | 1.5, 17.3, 26.6 |
| Settings screens | `OnboardingScreen`, `HomeScreen`, `AppearanceScreen`, `NotificationsScreen`, `IntegrationsScreen`, `GesturesScreen`, `AboutScreen`. | 17, 18, 19, 22, 23 |

### Overlay window details

- Window type `TYPE_APPLICATION_OVERLAY`. Flags: `FLAG_NOT_FOCUSABLE`, `FLAG_LAYOUT_IN_SCREEN`, `FLAG_LAYOUT_NO_LIMITS`, `FLAG_NOT_TOUCH_MODAL`, `FLAG_WATCH_OUTSIDE_TOUCH`. Format `TRANSLUCENT`. `layoutInDisplayCutoutMode` is `ALWAYS` so the window can sit over the cutout.
- Window bounds follow the target state's size. The controller grows the window before an expand animation starts and shrinks it after a collapse animation ends. Compose animates the capsule inside the window. Touches outside the window go to the app below (Requirement 25.4).
- A tap outside the Expanded card arrives as `ACTION_OUTSIDE`, which sends `Collapse` (Requirement 2.4).
- For inline reply, the controller clears `FLAG_NOT_FOCUSABLE` while the text field is active and restores it afterward, so the keyboard can appear.
- Fullscreen detection reads status-bar visibility from the overlay's window insets. This needs checking on real devices (see Risks). The Accessibility_Helper reports the foreground package when enabled, which also feeds the Excluded_App_List.
- Cutout rectangle comes from `WindowManager.currentWindowMetrics.windowInsets.displayCutout` (API 30+) and `display.cutout` on API 29.

### Animation design

- State size, corner radius and alpha animate with `spring`. Three presets map to damping and stiffness: smooth (`DampingRatioNoBouncy`, `StiffnessMediumLow`), bouncy (`DampingRatioMediumBouncy`, `StiffnessMedium`) and snappy (`DampingRatioNoBouncy`, `StiffnessHigh`).
- Springs have no fixed duration. Animation_Speed scales stiffness by the speed factor, and fixed-duration tweens use `AnimationScale.scaledMs`.
- Card content swaps use `AnimatedContent` with a short fade plus vertical slide.
- Playback bars, the recording pulse and the indeterminate transfer ring use `rememberInfiniteTransition`. They exist in composition only while their Card is visible, so Resting costs nothing.
- Animated values are read inside `graphicsLayer` or `drawBehind` lambdas, so animation frames do not trigger recomposition.
- When the system animator duration scale is 0, springs are replaced by `snap()`.

### Size budget (Requirement 27)

| Technique | Where |
| --- | --- |
| R8 full mode, `isMinifyEnabled = true`, `isShrinkResources = true` | release build type |
| `androidResources.localeFilters += "en"` plus the other supported locales | app module |
| Kotlin flags `-Xno-param-assertions -Xno-call-assertions -Xno-receiver-assertions` | both modules |
| `dependenciesInfo { includeInApk = false }` | app module |
| `packaging.resources.excludes` for `META-INF` license and Kotlin metadata files | app module |
| No Hilt, Room, Coil, Navigation, Lottie, Accompanist, `material-icons-*`, or font files | dependencies |
| Dependencies kept to: `androidx.core`, `androidx.activity-compose`, `androidx.lifecycle-runtime-compose`, `androidx.compose.{ui,foundation,material3,animation}`, `androidx.datastore-preferences`, `kotlinx-coroutines-android` | `libs.versions.toml` |
| Strip `Log` calls through `-assumenosideeffects` | `proguard-rules.pro` |

The design target is a Release_APK of about 3 to 4 MB, below the 6 MB limit. The CI size check enforces the limit.

## Data Models

### Settings

```kotlin
data class Settings(
    val masterOn: Boolean = false,
    val onboardingDone: Boolean = false,
    val layoutPortrait: LayoutSettings = LayoutSettings(),
    val layoutLandscape: LayoutSettings = LayoutSettings(),
    val appearance: Appearance = Appearance(),
    val notifications: NotificationSettings = NotificationSettings(),
    val cards: CardSettings = CardSettings(),
    val gestures: GestureMap = GestureMap.Default,
    val haptics: HapticSettings = HapticSettings(),
    val system: Set<SystemKind> = SystemKind.entries.toSet(),
    val hideOnLockScreen: Boolean = true,
    val excludedApps: Set<String> = emptySet(),
)
data class LayoutSettings(val offsetX: Int = 0, val offsetY: Int = 0, val width: Int = 0, val height: Int = 0, val alignment: Alignment = Alignment.Center)
data class Appearance(val background: Int, val content: Int, val opacityPercent: Int = 100, val outlineDp: Int = 0,
                      val outlineColor: Int, val cornerRadiusDp: Int, val theme: ThemeMode = ThemeMode.System,
                      val dynamicColor: Boolean = true, val animStyle: AnimStyle = AnimStyle.Smooth,
                      val animSpeed: Float = 1f, val autoCollapse: Boolean = true, val autoCollapseSec: Int = 6)
data class NotificationSettings(val allowList: Set<String> = emptySet(), val style: NotifStyle = NotifStyle.Compact,
                                val displaySec: Int = 5, val filterSilent: Boolean = true, val filterLowPriority: Boolean = true)
data class CardSettings(val order: List<CardType> = CardType.defaultOrder, val enabled: Set<CardType> = CardType.entries.toSet())
```

A width or height of 0 means "derive from the cutout". `GestureMap` holds one `GestureAction` for each of Tap, LongPress, SwipeLeft, SwipeRight and SwipeDown. Default: Tap = expand, LongPress = quick controls, SwipeDown = expand, others none. Quick controls are a Gesture_Action in the same enum so Requirement 14.1 uses the same path as every other action.

### DataStore keys

Each field becomes one key: ints, booleans, floats and strings. Sets and lists use a `\u001F`-delimited string. Colors are ints. `SettingsCodec` converts between `Settings` and the key map. A field that is missing or fails to parse takes its default.

### In-memory only

`RouterState`, `MachineState`, Card content and notification text are never written to DataStore, files or logs.

## Error Handling

| Situation | Handling |
| --- | --- |
| Overlay permission revoked while running | `addView` or `updateViewLayout` throws `BadTokenException`. The controller catches it, stops the service and sets `masterOn = false`. Home shows the grant button. |
| Notification access revoked | Listener stops delivering. Home shows status "needs access". Other sources keep working (Requirement 22.7). |
| Notification listener disconnected | `onListenerDisconnected` calls `requestRebind`. |
| Malformed or missing notification fields | `NotificationInfo` mapping uses empty strings and `null`. A notification with no title and no text is ignored. |
| Media session ends or throws `DeadObjectException` | Source catches it and sends `End("media")`. |
| Torch or camera unavailable | `CameraAccessException` is caught. The torch button hides when the device has no flash unit. |
| `WRITE_SETTINGS` not granted | Brightness slider disabled with a button to the system screen (Requirement 14.4). |
| Silent mode without DND access | `RingerCycle` skips silent and the UI shows a hint (Requirement 14.6). |
| Accessibility service off | Screenshot action and Excluded_App_List show as unavailable with a link to the disclosure. |
| `BLUETOOTH_CONNECT` or `READ_CONTACTS` denied | Fallback labels (Requirements 12.8, 13.6). |
| DataStore read failure (`IOException`) | Emit default `Settings`. |
| Service killed by the system | `START_STICKY` restart. After a restart, `OverlayController` recreates the window from `Settings`. |
| Exception in one Event_Source | Caught per source and the other sources continue. The error is not logged with content. |

## Testing Strategy

The testing strategy has four layers.

1. **Property tests in `:core`** with Kotest Property (`io.kotest:kotest-property`), run through JUnit 4 and `runBlocking`. Each property test runs at least 200 iterations (`PropTestConfig(iterations = 200)`) and carries a comment `Feature: floating-island, Property N: <title>`. Generators build random `IslandEvent` lists, settings, screen sizes and cutout rectangles.
2. **Example unit tests** for single transitions and mappings, with fakes for Android types (via `NotificationInfo`, `ActionInfo`, and small interfaces such as `Clock`, `Vibrator`). Covers auto-collapse with a virtual clock (`kotlinx-coroutines-test`), default card order, haptic pattern list, system event mapping, ringer fallback, call-name fallback and the sticky-restart return value.
3. **Build and manifest checks** run by Gradle tasks and the GitHub Actions workflow. They cover Requirements 26 and 27 and 28:
   - merged release manifest has no `INTERNET` or `ACCESS_NETWORK_STATE`, and `allowBackup="false"`;
   - dependency list has no `material-icons-*`, Lottie, analytics or crash libraries;
   - APK size is 6 MB or smaller;
   - no `*.ttf` or `*.otf` files in the APK;
   - the adaptive icon has a `<monochrome>` layer.
4. **Manual device tests** by the user on the separate build machine, for everything that needs a real device: cutout alignment, 500 ms notification latency, 60 fps, battery use, media and call actions, reply, torch, screenshot, boot recovery, airplane mode, and the lock screen and always-on display. A short checklist file in the repo lists these.

Compose UI tests are optional. The settings screens are standard Material 3 components, and layout checks on a device give more value than emulator-based UI tests the user cannot easily run.

Property-based testing applies here because the core logic is pure and has large input spaces. It does not apply to the overlay rendering, framework integrations, manifest checks or timing and battery targets, which use examples, build checks and device tests as listed above.

## Correctness Properties

A property is a statement that must hold for all valid inputs. Each property below becomes one Kotest property test.

### Property 1: Placement stays on screen

*For any* screen size, any display cutout rectangle (or none) and any layout settings, the rectangle returned by `IslandLayout.compute` lies fully inside the screen. When no clamping is needed and the settings are the defaults, the rectangle is centered on the cutout, or horizontally centered at the top if there is no cutout.

**Validates: Requirements 1.1, 1.2, 1.7**

### Property 2: Settings round trip

*For any* valid `Settings` value, `SettingsCodec.decode(SettingsCodec.encode(s))` equals `s`, and changing only the landscape layout leaves the portrait layout unchanged.

**Validates: Requirements 1.5, 17.3**

### Property 3: Orientation selects its own layout

*For any* `Settings` with different portrait and landscape layouts and any orientation, `forOrientation` returns exactly the layout saved for that orientation.

**Validates: Requirements 1.6**

### Property 4: Transition legality

*For any* `MachineState` and any sequence of `MachineInput`, every step either leaves the underlying state unchanged or makes one of the allowed transitions (Resting↔Compact, Compact↔Expanded, Expanded→Resting), and `underlying` is never Hidden.

**Validates: Requirements 2.2, 2.6, 2.10**

### Property 5: Hidden dominates, and unhiding restores

*For any* sequence of inputs, the effective state is Hidden if and only if the hide-reason set is non-empty. Applying `HideAdded(r)` and then `HideRemoved(r)` between any two inputs yields the same final underlying state as the same sequence without them.

**Validates: Requirements 2.1, 2.7, 2.8, 2.9, 21.1**

### Property 6: Displayed event has the highest priority

*For any* sequence of `Submit`, `End` and `Tick` actions and any card order, the displayed event is the active event with the highest priority, and no other active event has a higher priority. After the displayed event ends, the displayed event is the highest-priority remaining event, or none if there are none.

**Validates: Requirements 2.2, 2.6, 3.2, 3.3, 3.4**

### Property 7: Priority follows card order

*For any* permutation of card types used as the order, `priorityOf` ranks card types exactly in that order, and reordering the list changes which of two events of different types is displayed accordingly.

**Validates: Requirements 3.1, 17.3**

### Property 8: Update in place never duplicates

*For any* event and any number of repeated `Submit` actions with the same key and different content, the router holds exactly one event with that key and its content equals the last submitted content.

**Validates: Requirements 3.5**

### Property 9: Disabled card types are dropped

*For any* router state and any event whose card type is not enabled, `Submit` leaves the state unchanged.

**Validates: Requirements 3.7**

### Property 10: Events expire after their duration

*For any* event with a duration and any `Tick` at a time at or after `postedAt + duration`, the event is no longer active. For any `Tick` before that time, the event is still active.

**Validates: Requirements 4.9**

### Property 11: Notification filter decision

*For any* `NotificationInfo`, allow list and filter settings, `classify` ignores the notification if and only if its package is not in the allow list, or the silent filter is on and it is silent, or the low-priority filter is on and its importance is below default, or it is an ongoing notification of a kind handled by another source.

**Validates: Requirements 4.2, 4.3, 4.4, 4.5**

### Property 12: Action list is capped at three

*For any* list of notification actions, `visible` returns the first `min(3, size)` actions in their original order.

**Validates: Requirements 5.1**

### Property 13: Settings coercion stays in range

*For any* `Settings` values, including out-of-range ones, `AppearanceLimits.coerce` returns opacity in 20 to 100, outline in 0 to 4 dp, animation speed in 0.5 to 2, auto-collapse delay in 2 to 30 s and display duration in 2 to 30 s. Values already in range are unchanged.

**Validates: Requirements 19.1, 20.3, 20.5, 23.5**

### Property 14: Animation durations scale with speed

*For any* base duration and any speed, `scaledMs` equals the base divided by the speed clamped to 0.5 to 2 (rounded), so the result lies between half and twice the base duration, and a higher speed never produces a longer duration.

**Validates: Requirements 20.3**

### Property 15: Duration format round trip

*For any* non-negative number of seconds, `parse(format(n))` equals `n`, and the formatted text uses `m:ss` below 3600 seconds and `h:mm:ss` from 3600 seconds.

**Validates: Requirements 8.2, 12.4**

### Property 16: Fraction mappings stay in range and are monotone

*For any* progress and maximum with a positive maximum, `percent` is an integer from 0 to 100 and does not decrease as progress increases. *For any* battery level, `fillFraction` is between 0 and 1 and equals level/100 within the valid range. *For any* slider fraction and stream range, `volumeIndex` lies in `[min, max]` and does not decrease as the fraction increases.

**Validates: Requirements 7.2, 9.3, 14.2**

### Property 17: Media position extrapolation

*For any* media content and any `now` at or after the last update, `MediaPosition.at` equals the reported position plus elapsed time times speed while playing (the reported position while paused), clamped to the range 0 to duration, and does not decrease over time while playing.

**Validates: Requirements 6.5**

### Property 18: Ringer cycle

*For any* starting ringer mode, applying `next` three times with DND access returns to the starting mode and visits all three modes. Without DND access, `next` never returns silent.

**Validates: Requirements 14.5, 14.6**

### Property 19: Gesture dispatch matches the assignment

*For any* gesture map and any gesture, `actionFor` returns exactly the action assigned to that gesture.

**Validates: Requirements 15.2**

### Property 20: Reorder is a permutation

*For any* list and valid indices, `move` returns a list with the same elements (same multiset and size), the moved element at the target index, and the remaining elements in their original relative order.

**Validates: Requirements 17.2**

### Property 21: Lock screen redaction

*For any* notification content and keyguard state, `LockScreenRedaction.apply` replaces title and text if and only if the keyguard is showing and the content is private. All other fields, and all non-private content, are unchanged.

**Validates: Requirements 21.2**

## Requirement Coverage

| Requirement | Covered by |
| --- | --- |
| 1 Positioning | `IslandLayout`, `OverlayController`, Appearance screen. Properties 1 to 3. |
| 2 State machine | `IslandStateMachine`, `OverlayController`. Properties 4, 5. Examples for 2.3 to 2.5. |
| 3 Routing | `EventRouter`. Properties 6 to 9. |
| 4 Notification cards | `NotificationClassifier`, `IslandNotificationListener`. Properties 10, 11. |
| 5 Actions and reply | `NotificationActions`, listener. Property 12. Device tests for 5.2, 5.4 to 5.6. |
| 6 Media | `MediaSessionSource`, `MediaPosition`. Property 17. |
| 7 Charging | `ChargingSource`. Property 16. |
| 8 Timer | Listener and classifier, `DurationFormat`. Property 15. |
| 9 Transfer | Classifier, `ProgressMath`. Property 16. |
| 10 Navigation | Classifier, listener. Examples. |
| 11 Recording | `RecordingSource`. Examples. |
| 12 Calls | Classifier, listener, `DurationFormat`. Property 15. Examples. |
| 13 System events | `SystemEventSource`. Examples. |
| 14 Quick controls | `QuickControls`, `RingerCycle`, `ProgressMath`. Properties 16, 18. |
| 15 Gestures | `GestureDispatcher`, `GestureActions`, accessibility service. Property 19. |
| 16 Haptics | `Haptics`. Examples. |
| 17 Card management | Integrations screen, `ListReorder`, settings. Properties 2, 7, 20. |
| 18 Test preview | `IslandHub` injection from Settings_UI. Examples. |
| 19 Appearance | Appearance screen, `AppearanceLimits`. Property 13. |
| 20 Animation | `IslandOverlay` animation specs, `AnimationScale`. Properties 13, 14. |
| 21 Lock screen | State machine hide reasons, `LockScreenRedaction`. Properties 5, 21. |
| 22 Onboarding and permissions | Onboarding and Home screens. Examples and device tests. |
| 23 Settings screens | Seven screens. Examples. |
| 24 Service lifecycle | `IslandService`, `BootReceiver`, listener rebind. Device tests. |
| 25 Performance | Window sizing, no-polling architecture, animation design. Device tests. |
| 26 Privacy and offline | Manifest, backup rules, `Log` stripping, CI checks. |
| 27 Icons and size | Size budget table, Material Symbols vectors, CI size check. |
| 28 Build and licensing | Gradle Kotlin DSL, wrapper, LICENSE, GitHub Actions workflow, `:core` tests. |

## Project Structure

```text
floating island/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/ (gradle-wrapper.properties and gradle-wrapper.jar)
├── gradlew, gradlew.bat
├── LICENSE (Apache-2.0)
├── .github/workflows/ci.yml
├── docs/ (device-test checklist, privacy policy text, design decision log)
├── core/
│   ├── build.gradle.kts
│   └── src/{main,test}/kotlin/com/floatingisland/core/
└── app/
    ├── build.gradle.kts, proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── kotlin/com/floatingisland/{service,overlay,sources,controls,settings,ui}/
        └── res/{drawable (Material Symbols vectors), mipmap-anydpi-v26, xml (backup rules, accessibility config), values}
```

The design decision log in `docs/` supports the clean-room requirement in the source document.

## Risks and Open Items

1. **Gradle wrapper jar.** `gradle-wrapper.jar` is a binary that cannot be authored as text. The first implementation task downloads it from the official Gradle repository with PowerShell. If that fails, the user runs `gradle wrapper` on the build machine, or opens the project in Android Studio.
2. **VPN event and Requirement 26.1.** Reading VPN state through `ConnectivityManager` needs `ACCESS_NETWORK_STATE`, which Requirement 26.1 forbids. The design derives the VPN event from the system's "VPN active" notification seen by the Notification_Listener. This depends on the device maker and may not work everywhere. If it proves unreliable, the user can relax 26.1 to allow only `ACCESS_NETWORK_STATE`, which grants no network access.
3. **Fullscreen detection.** Reading status-bar insets from an overlay window works on stock Android. Some makers do not deliver insets to overlay windows. The fallback is the Accessibility_Helper foreground events. This needs a device test.
4. **Foreground service from boot.** `specialUse` is permitted at boot on Android 15. Google Play requires a declaration for `specialUse`. Open-source sideloading is not affected.
5. **Excluded_App_List needs accessibility.** Detecting the foreground app without polling or `PACKAGE_USAGE_STATS` needs the Accessibility_Helper. The Excluded_App_List shows as unavailable until the user enables it (Requirement 23.10).
6. **Release signing.** Without a keystore, release builds are signed with the debug key so the user can install them for testing. A real keystore is needed before publishing.
7. **Unverified on device.** The author cannot compile or run the app. Every task that touches Android APIs needs a build on the user's machine, and the user reports compile errors back for fixing.
