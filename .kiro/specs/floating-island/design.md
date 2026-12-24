# Design Document

## Overview

Floating Island is a single-APK Android app written in Kotlin. It draws a pill-shaped overlay window around the camera cutout and fills it with cards for notifications, media, charging, timers, transfers, navigation, recording, calls and system events. It works offline and holds all notification content in memory.

### Key decisions

| Decision | Choice | Reason |
| --- | --- | --- |
| Module split | `:core` (pure Kotlin/JVM) and `:app` (Android) | State machine, router, filters and math are pure functions. They run in plain JUnit without an emulator or Robolectric, which suits a user who builds on a separate machine. `:core` compiles into the same APK, so the split costs no size. |
| UI | Jetpack Compose for both the overlay and the settings screens | One toolkit, one animation system. Spring animations are built in. |
| Overlay hosting | `ComposeView` inside a `TYPE_APPLICATION_OVERLAY` window added by `Island_Service`. When the Accessibility_Helper is connected, the same view moves to a `TYPE_ACCESSIBILITY_OVERLAY` window (see "Version 2 design"). | Needs the `SYSTEM_ALERT_WINDOW` permission only. The Accessibility_Helper stays optional, and adds lock-screen display when on. |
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
| No Hilt, Room, Coil, Navigation, Lottie, Accompanist, Palette, `material-icons-extended`, or font files. `material-icons-core` arrives only through material3; app code never references `Icons`, so R8 removes it. | dependencies |
| Dependencies kept to: `androidx.core`, `androidx.activity-compose`, `androidx.lifecycle-runtime-compose`, `androidx.compose.{ui,foundation,material3,animation}`, `androidx.datastore-preferences`, `kotlinx-coroutines-android` | `libs.versions.toml` |
| Strip `Log` calls through `-assumenosideeffects` | `proguard-rules.pro` |

The design target is a Release_APK of about 3 to 4 MB, below the 6 MB limit. The CI size check enforces the limit. The first device build measured 2.49 MB. Version 2 adds roughly 30 vector files and a few hundred lines of Kotlin, so it should stay well under 3 MB.

## Version 2 design (Requirements 29 to 36)

Version 2 was planned after the first device build. It keeps the unidirectional pipeline and adds four things: event metadata (source package, artwork, accent, charging power), a foreground-package filter in the router, an activity stack, and a second overlay host for the lock screen.

```mermaid
flowchart LR
    ACC[IslandAccessibilityService\nforegroundPackage, connected] -->|foreground| CTRL
    ACC -->|window manager| HOST
    SRC[Event sources\n+ sourcePackage, artwork, accent, power] --> HUB[IslandHub] --> CTRL[IslandController]
    CTRL -->|RouterConfig.suppressedPackage| ER[EventRouter\nvisible / displayed / stack]
    ER --> CTRL
    CTRL --> HOST{OverlayHost}
    HOST -->|helper off| AO[TYPE_APPLICATION_OVERLAY]
    HOST -->|helper on| AXO[TYPE_ACCESSIBILITY_OVERLAY\nabove keyguard]
    HRD[HideReasonDetector\n+ unlock events] --> CTRL
```

### Key decisions (version 2)

| Decision | Choice | Reason |
| --- | --- | --- |
| Lock-screen display | Move the same `ComposeView` to a `TYPE_ACCESSIBILITY_OVERLAY` window while the Accessibility_Helper is connected | App overlay windows sit below the keyguard on Android 10+. Accessibility overlays sit above it and need no extra permission once the helper is on. |
| Foreground app | Accessibility `TYPE_WINDOW_STATE_CHANGED` events, already used for the Excluded_App_List | No polling and no Usage Access permission. The user chose this. |
| Hiding an activity in its own app | A filter in the pure router (`RouterConfig.suppressedPackage`), not a hide reason | Hide reasons hide the whole island. Here only one event disappears and the next one takes the pill. Keeping it in the router makes it property-testable. |
| Glass look | Translucent tint plus a highlight gradient and a 1 dp light edge. Media Cards draw a blurred, enlarged copy of the artwork beneath the tint. | Public APIs give overlay windows only `FLAG_BLUR_BEHIND`, which blurs the whole rectangular window. Rounded card corners would show square frosted edges. Blurring our own artwork (`Modifier.blur` on API 31+, a downscaled bitmap stretched up on 29 and 30) gives the look in the reference screenshot without that defect. |
| Accent color | Own extraction in `:core` (`AccentColor.from(pixels)`) | AndroidX Palette would add a dependency for about 40 lines of code. A pure function is property-testable. |
| Artwork in `:core` | `CardContent.Media` holds an `artworkKey` string. The bitmap lives in an in-memory `ArtworkStore` in `:app`. | `:core` stays free of Android types. Artwork never reaches disk (Requirement 32.1, 26.3). |
| Charge current | Read `BATTERY_PROPERTY_CURRENT_NOW` every 2 s only while a Charging Card is on screen | There is no broadcast for current. Limiting the read to visible cards keeps Requirement 25.2 (no timers in Resting). |
| Stack height | A fixed expanded height per Card_Type, corrected by a measured height that Compose reports | The window must be sized before the expand animation (Requirement 25.4 keeps the window tight). A fixed table makes the first frame right, and the measured height covers the reply field and long text. |

### Data model changes (`:core`)

```kotlin
data class IslandEvent(
    val key: String, val type: CardType, val content: CardContent,
    val postedAtMs: Long, val durationMs: Long?, val startExpanded: Boolean = false,
    val sourcePackage: String? = null,                       // Requirement 35.1
)

enum class PlugType { Ac, Usb, Wireless, Other }
enum class ChargeSpeed { Slow, Normal, Fast }

// Changed variants
data class Notification(..., val accentColor: Int? = null)   // from the app icon (33.5)
data class Media(..., val artworkKey: String? = null, val accentColor: Int? = null, val canSeek: Boolean = false)
data class Charging(val levelPercent: Int, val full: Boolean, val plug: PlugType = PlugType.Other,
                    val voltageMv: Int? = null, val powerMw: Int? = null, val timeToFullMs: Long? = null)

data class RouterConfig(val cardOrder: List<CardType>, val enabled: Set<CardType>,
                        val suppressedPackage: String? = null)           // Requirement 35.2
```

`RouterState` gains two derived views. `displayed` is redefined on top of them, and is unchanged when `suppressedPackage` is null:

```kotlin
fun visible(config: RouterConfig): List<IslandEvent>          // active minus suppressed, in priority order
fun stack(config: RouterConfig, limit: Int = 3): List<IslandEvent> = visible(config).take(limit)
fun hiddenCount(config: RouterConfig, limit: Int = 3): Int = (visible(config).size - limit).coerceAtLeast(0)
fun displayed(config: RouterConfig): IslandEvent? = visible(config).firstOrNull()
```

Suppressed events stay in `active` and keep their expiry, so they come back when the foreground package changes (Requirement 35.3).

### New pure helpers (`:core`)

| Function | Purpose | Requirements |
| --- | --- | --- |
| `LayoutStepper.step(value, delta, min, max): Int` | `(value + delta).coerceIn(min, max)`. Step sizes are `TAP_STEP = 1` and `HOLD_STEP = 5`. `canStep(value, delta, min, max)` drives the disabled state. | 29.2 to 29.5 |
| `ChargePower.watts(currentRaw: Int?, voltageMv: Int?): Float?` | Takes the absolute current. A magnitude of 10 000 or more is read as µA, anything smaller as mA. Returns `|I| × V` in watts, or null when an input is missing, the voltage is not positive, or the result is outside 0.1 to 200 W. | 31.3, 31.4 |
| `ChargeSpeed.of(watts: Float): ChargeSpeed` | Slow below 5 W, Normal below 18 W, Fast from 18 W. | 31.5 |
| `ColorMath.luminance(argb)`, `contrast(a, b)` | WCAG relative luminance and contrast ratio. | 33.6 |
| `ContentColor.on(tint: Int): Int` | White or black, whichever gives the higher contrast. For any opaque color one of them reaches at least 4.58:1. | 33.6 |
| `AccentColor.from(pixels: IntArray): Int?` | Skips transparent, near-white, near-black and grey pixels. Buckets the rest at 4 bits per channel, weights each bucket by count × saturation, and takes the heaviest. Then clamps HSL lightness to 0.18 to 0.42 so white content stays legible. Returns null when no pixel qualifies. | 32.2, 33.5 |
| `GlassTint.alpha(opacityPercent): Float` | Maps the 20 to 100 opacity setting to a tint alpha of 0.55 to 0.92, so text stays readable at the lowest setting. | 33.8 |
| `ForegroundFilter.accept(pkg, ownPackage, ignored): Boolean` | False for the Island_App, `com.android.systemui` and the enabled input methods. | 35.7 |

### Components (`:app`)

| Component | Change | Requirements |
| --- | --- | --- |
| `OverlayController` | The window is added through an `OverlayHost` interface (`windowManager`, `windowType`). `AppOverlayHost` uses the service context and `TYPE_APPLICATION_OVERLAY`. `AccessibilityOverlayHost` uses the connected `IslandAccessibilityService` context and `TYPE_ACCESSIBILITY_OVERLAY`. `switchHost(host)` removes the view from the old window manager and adds it to the new one with the same bounds. The `ComposeView` and its lifecycle owner are reused, so Compose state survives. | 30.2, 30.3, 30.9 |
| `IslandAccessibilityService` | Exposes `windowManagerOrNull()`. Filters `foregroundPackage` through `ForegroundFilter` and debounces it by 250 ms, so toasts and the notification shade don't flicker the stack. | 30.2, 35.7 |
| `HideReasonDetector` | Uses `showOnLockScreen` (inverted from the old flag). Adds `unlocks: SharedFlow<Long>`, emitted on `ACTION_USER_PRESENT`. | 21.1, 30.7 |
| `IslandController` | Sets `config.suppressedPackage` from the foreground package when `hideWhileAppOpen` is on. Builds `UiModel.stack`, `hiddenCount`, `secondary` (stack[1] when Compact), `locked` and an `unlockToken`. `rectFor` handles the bubble width in Compact and the stack height in Expanded (fixed table below, then the measured height from `onStackMeasured`, capped at 60% of the screen). Publishes `chargingVisible: StateFlow<Boolean>` for `ChargingSource`. | 30, 34, 35 |
| `ChargingSource` | Reads plug type and voltage from `ACTION_BATTERY_CHANGED`, and `computeChargeTimeRemaining()`. While `chargingVisible` is true and the screen is on, reads `BATTERY_PROPERTY_CURRENT_NOW` every 2 s and resubmits in place when power changes by more than 0.1 W. | 31.1 to 31.4 |
| `MediaSessionSource` | Reads `METADATA_KEY_ALBUM_ART`, then `ART`, then `DISPLAY_ICON`. Scales the artwork to at most 256 px into `ArtworkStore`, computes the accent from a 32 × 32 copy, sets `canSeek` from `ACTION_SEEK_TO`, and sets `sourcePackage` from the controller package. | 32.1, 32.2, 32.5, 35.1 |
| `ArtworkStore` | In-memory map from artwork key to bitmap. It holds one entry per media event and clears the entry when the event ends. | 32.1, 26.3 |
| `IslandNotificationListener` | Sets `sourcePackage = sbn.packageName`. Computes the app-icon accent from a 24 × 24 render of the icon, cached in an LRU of 32 packages. | 33.5, 35.1 |
| `IslandOverlay` | The pill is opaque black in Resting and Compact. Expanded draws the stack of `GlassCard`s. Adds a press scale (0.96), a content reveal once more than half of the size spring is done, the `SecondaryBubble`, the `LockGlyph` and the `UnlockAnimation`. | 30.5, 30.7, 33, 34, 36.2, 36.3 |
| `GlassCard` | Tint (`accent ?: neutral #1C1C1E`) at `GlassTint.alpha`, a top-to-bottom highlight gradient (white 8% to 0%), a 1 dp edge in content color at 20% alpha (or `outlineDp` when it is set), and for Media an underlay of the blurred artwork. | 33.3 to 33.8, 32.6 |
| Cards | New Media (artwork, scrubbable seek bar, elapsed and remaining time, filled transport icons), Charging (speed title, "W • V", large percentage, two-layer wave with bubbles, green when full), plus `RollingNumber` for timers and call durations. | 31.6 to 31.8, 32.3 to 32.7, 36.4, 36.5 |
| `AppearanceScreen` | The color pickers are removed. `StepperSliderRow` replaces `SliderRow` for width, height and both offsets. "Auto" starts from the derived size, computed with `IslandLayout.compute` from the activity's display cutout. | 29, 33.1 |
| `IntegrationsScreen` | Show-on-lock-screen, unlock-animation and hide-while-app-open switches. The two helper-dependent switches show as unavailable without the Accessibility_Helper. | 30.1, 30.4, 30.6, 35.5, 35.6 |
| Settings UI kit | `SettingsGroup` (rounded card with a header) and `SettingRow` (icon in a tonal circle, title, subtitle, trailing control), applied to all screens. | 36.6 |

### Step button behavior

`RepeatingStepButton` uses `awaitEachGesture`. On press, it waits for the long-press timeout (400 ms). A release before then is a tap: step by ±1. Otherwise it steps by ±5 at once and then every 100 ms until release. Each step writes through `updatePortraitLayout` or `updateLandscapeLayout`, so the live island follows within the 100 ms of Requirement 1.4. The last write is the persisted value (Requirement 29.6). The step haptic uses `Haptics.play(Tick)` when haptics are on.

### Expanded heights

| Card_Type | Height (dp) |
| --- | --- |
| Media | 176 |
| Charging | 104 |
| Call | 120 |
| Notification | 120 (grows with reply field, measured) |
| Navigation, Timer, Transfer, Recording, System | 88 |

Cards are separated by 8 dp. The stack window width is the expanded width (screen width minus 2 × 12 dp, capped at 420 dp).

### Unlock animation

When `unlocks` emits and `unlockAnimation` is on, the controller sets a new `unlockToken`. `IslandOverlay` runs this sequence once:

1. The lock glyph's shackle lifts 2 dp and rotates −25° around its right leg (0 to 300 ms).
2. The pill widens by 30% and springs back (200 to 700 ms, bouncy preset).
3. The glyph fades out (600 to 900 ms).

All times are divided by the Animation_Speed. With system animations off, the sequence is skipped. The glyph is drawn with two Canvas paths (body and shackle), so the morph needs no animated vector file.

If the island was Hidden for LockScreen, `USER_PRESENT` removes that hide reason in the same frame, so the animation plays as the pill appears.

### Secondary bubble placement

The bubble is a circle with the pill's height as its diameter, 6 dp from the pill on the side with more room. The pill stays aligned to the cutout. The Compact window widens to cover pill, gap and bubble. A tap on the bubble runs the tap Gesture_Action, like a tap on the pill.

### Icons (version 2)

Card glyphs are re-imported as Material Symbols Rounded with FILL = 1 and weight 500 (`ic_<name>_fill.xml`). Settings screens keep the outlined set. The equaliser, battery, wave, lock and rings are drawn on Canvas.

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
    val showOnLockScreen: Boolean = false,      // replaces hideOnLockScreen (Requirement 30.10)
    val unlockAnimation: Boolean = true,        // Requirement 30.6
    val hideWhileAppOpen: Boolean = true,       // Requirement 35.5
    val excludedApps: Set<String> = emptySet(),
    val launchPackage: String? = null,
)
data class LayoutSettings(val offsetX: Int = 0, val offsetY: Int = 0, val width: Int = 0, val height: Int = 0, val alignment: Alignment = Alignment.Center)
// background, content and outlineColor were removed in version 2 (Requirement 33.1). Old keys are ignored on decode.
data class Appearance(val opacityPercent: Int = 100, val outlineDp: Int = 0,
                      val cornerRadiusDp: Int, val theme: ThemeMode = ThemeMode.System,
                      val dynamicColor: Boolean = true, val animStyle: AnimStyle = AnimStyle.Smooth,
                      val animSpeed: Float = 1f, val autoCollapse: Boolean = true, val autoCollapseSec: Int = 6)
data class NotificationSettings(val allowList: Set<String> = emptySet(), val style: NotifStyle = NotifStyle.Compact,
                                val displaySec: Int = 5, val filterSilent: Boolean = true, val filterLowPriority: Boolean = true)
data class CardSettings(val order: List<CardType> = CardType.defaultOrder, val enabled: Set<CardType> = CardType.entries.toSet())
```

A width or height of 0 means "derive from the cutout". `GestureMap` holds one `GestureAction` for each of Tap, LongPress, SwipeLeft, SwipeRight and SwipeDown. Default: Tap = expand, LongPress = quick controls, SwipeDown = expand, others none. Quick controls are a Gesture_Action in the same enum so Requirement 14.1 uses the same path as every other action.

### DataStore keys

Each field becomes one key: ints, booleans, floats and strings. Sets and lists use a `\u001F`-delimited string. `SettingsCodec` converts between `Settings` and the key map. A field that is missing or fails to parse takes its default.

Version 2 migration: when `showOnLockScreen` is missing and the legacy `hideOnLockScreen` key is present, `decode` sets `showOnLockScreen = !hideOnLockScreen`. The legacy color keys (`appearance.background`, `appearance.content`, `appearance.outlineColor`) are ignored, and `encode` no longer writes them.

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
| Accessibility_Helper disconnects (version 2) | `OverlayController.switchHost(AppOverlayHost)`. Foreground package becomes null, so no event is suppressed and the lock-screen option shows as unavailable. |
| Adding the accessibility overlay fails | Caught. The controller stays on the app overlay host. |
| Artwork missing or too large to decode | `artworkKey = null`, neutral tint and music placeholder. Bitmaps are scaled to at most 256 px. |
| `CURRENT_NOW` unsupported (returns `Int.MIN_VALUE` or 0) | `ChargePower.watts` returns null and the Charging Card hides power values. |
| App icon cannot be loaded for an accent | `accentColor = null`, neutral tint. |

## Testing Strategy

The testing strategy has four layers.

1. **Property tests in `:core`** with Kotest Property (`io.kotest:kotest-property`), run through JUnit 4 and `runBlocking`. Each property test runs at least 200 iterations (`PropTestConfig(iterations = 200)`) and carries a comment `Feature: floating-island, Property N: <title>`. Generators build random `IslandEvent` lists, settings, screen sizes and cutout rectangles.
2. **Example unit tests** for single transitions and mappings, with fakes for Android types (via `NotificationInfo`, `ActionInfo`, and small interfaces such as `Clock`, `Vibrator`). Covers auto-collapse with a virtual clock (`kotlinx-coroutines-test`), default card order, haptic pattern list, system event mapping, ringer fallback, call-name fallback and the sticky-restart return value.
3. **Build and manifest checks** run by Gradle tasks and the GitHub Actions workflow. They cover Requirements 26 and 27 and 28:
   - merged release manifest has no `INTERNET` or `ACCESS_NETWORK_STATE`, and `allowBackup="false"`;
   - dependency list has no `material-icons-extended`, Lottie, analytics or crash libraries, and no app source file references `androidx.compose.material.icons`;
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

### Property 22: Layout stepping stays in range

*For any* value, step delta (±1 or ±5) and range `min ≤ max`, `LayoutStepper.step` returns a value inside `[min, max]` that never moves against the delta's direction and moves by at most `|delta|`. `canStep` is false exactly when the step would return the input value unchanged.

**Validates: Requirements 29.2, 29.3, 29.4, 29.5**

### Property 23: Activity stack order

*For any* router state, card order and limit from 1 to 5, `stack` contains no duplicate keys and at most `limit` events, is sorted by priority with ties going to the newest `postedAtMs` and then the key, and its first entry equals `displayed`. `stack.size + hiddenCount` equals the number of visible events.

**Validates: Requirements 34.1, 34.2, 34.3, 34.4**

### Property 24: Foreground suppression

*For any* router state and suppressed package `p`, no event in `visible`, `stack` or `displayed` has `sourcePackage == p`, and every suppressed event is still in `active`. *For any* package that is no event's source package, and for null, `visible` equals the result with no suppression.

**Validates: Requirements 35.2, 35.3, 35.4, 35.6**

### Property 25: Content color is legible

*For any* opaque tint color, `ContentColor.on(tint)` is white or black and its contrast with the tint is at least 4.5:1. *For any* pixel array, `AccentColor.from` returns null or an opaque color whose `ContentColor.on` is white.

**Validates: Requirements 32.2, 33.5, 33.6**

### Property 26: Charging power normalization

*For any* raw current in µA or mA of either sign and any voltage in millivolts, `ChargePower.watts` returns null or a value between 0.1 and 200 W. When it returns a value, that value equals the absolute current in amperes times the voltage in volts within 1%. `ChargeSpeed.of` never decreases as power increases.

**Validates: Requirements 31.3, 31.4, 31.5**

The settings round-trip property (number 2) also covers the new fields `showOnLockScreen`, `unlockAnimation` and `hideWhileAppOpen`. The legacy-key migration (Requirements 30.10 and 33.9) is an edge case covered by example tests.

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
| 29 Step buttons | `LayoutStepper`, `RepeatingStepButton`, `StepperSliderRow`. Property 22. Example test for the repeat cadence with a virtual clock. |
| 30 Lock screen and unlock | `OverlayHost`, `AccessibilityOverlayHost`, `HideReasonDetector.unlocks`, `LockGlyph`, `UnlockAnimation`, codec migration. Device tests and migration examples. |
| 31 Charging power | `ChargePower`, `ChargeSpeed`, `ChargingSource` sampling, Charging Card. Property 26. Device tests. |
| 32 Media artwork | `MediaSessionSource`, `ArtworkStore`, `AccentColor`, Media Card seek bar. Property 25. Device tests. |
| 33 Glass look | `GlassCard`, `GlassTint`, `ContentColor`, Appearance screen without color pickers. Property 25. Device tests. |
| 34 Activity stack | `RouterState.stack`, `hiddenCount`, `SecondaryBubble`, stack sizing in `IslandController`. Property 23. Device tests. |
| 35 Hide in source app | `RouterConfig.suppressedPackage`, `ForegroundFilter`, `sourcePackage` in sources. Property 24. Example for the filter. |
| 36 Modern style | Filled icons, `RollingNumber`, indicator animations, settings UI kit. Device review. |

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
8. **Accessibility overlay behavior (version 2).** `TYPE_ACCESSIBILITY_OVERLAY` windows show above the keyguard on stock Android. Some makers may still hide them on the lock screen. Inline reply needs the window focusable, which accessibility overlays allow, but this needs a device test. If the helper is disabled while the island is Expanded, the view moves back to an app overlay window.
9. **Charge current units and sign.** Phones report `CURRENT_NOW` in µA or mA, and some use a negative sign while charging. `ChargePower` handles both. Phones that report 0 or a constant show no power values, which is the Requirement 31.4 fallback.
10. **Foreground detection noise.** Popups, toasts and the notification shade can produce window events from other packages. `ForegroundFilter` and a 250 ms debounce cover the common cases. Launchers count as foreground apps, which is correct for Requirement 35.
11. **Real backdrop blur.** Public APIs cannot blur behind an overlay window inside rounded corners, so the Glass_Surface uses tint, highlight and blurred artwork instead (see Version 2 key decisions).
7. **Unverified on device.** The author cannot compile or run the app. Every task that touches Android APIs needs a build on the user's machine, and the user reports compile errors back for fixing.
