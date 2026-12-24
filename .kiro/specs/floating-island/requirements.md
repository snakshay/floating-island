# Requirements Document

## Introduction

Floating Island is an original, free and open-source Android app that draws an interactive status pill around the device's camera cutout. The pill shows notifications, media playback, charging, timers, transfers, navigation, calls, recordings and system events, and offers quick controls and gesture shortcuts. The app is written in Kotlin with Jetpack Compose and Material 3, targets Android 10 (API 29) and later, works fully offline and never requests the INTERNET permission.

This document restates the source document "Floating Island for Android: Requirements" (Draft v1, 23 December 2026) as testable EARS acceptance criteria. It covers features F1 to F20, the seven settings screens, platform permissions, privacy, offline operation, performance, and two additions from the user: modern animations and icons, and a minimal app bundle size. F21 (AI assistant and online features) stays excluded.

Requirements 29 to 36 were added after the first device build (24 December 2026). They cover fine-tuning buttons for layout values, showing the island on the lock screen with an unlock animation, a richer charging card, a media card with artwork and an artwork-derived color, an automatic frosted-glass look that replaces the color settings, a stack of several activities, hiding an activity while its own app is open, and a more modern visual style. Requirements 7.6, 19.1, 21.1, 21.2 and 27.2 were revised to match.

Clean-room rule: the implementation is built from these requirements only. No source code, icons, images, text or names are copied from Expressive Island or the referenced GitHub project.

## Glossary

- **Island_App**: The Floating Island Android application as a whole, including its manifest, build output and settings UI.
- **Island_Overlay**: The floating pill window drawn over other apps around the camera cutout.
- **Overlay_Controller**: The component that creates, positions, shows, hides and animates the Island_Overlay window and runs the Island_State_Machine.
- **Island_State_Machine**: The logic that moves the Island_Overlay between the Island_States.
- **Island_State**: One of Resting, Compact, Expanded or Hidden.
- **Resting**: Island_State where the Island_Overlay is a small capsule around the cutout with no content.
- **Compact**: Island_State where the Island_Overlay shows an icon and a short value.
- **Expanded**: Island_State where the Island_Overlay shows a card with details and actions.
- **Hidden**: Island_State where the Island_Overlay is not visible.
- **Island_Event**: A common data model emitted by every Event_Source, carrying a type, source id, priority, content and timestamps.
- **Event_Source**: A module that observes one integration (notifications, media, charging, timers, transfers, navigation, recording, calls, system events) and emits Island_Events.
- **Event_Router**: The priority queue that decides which Island_Event occupies the Island_Overlay.
- **Card**: The visual presentation of one Island_Event type in Compact or Expanded state.
- **Card_Type**: One of Notification, Media, Charging, Timer, Transfer, Navigation, Recording, Call or System.
- **Settings_Store**: The DataStore-backed persistence of all user settings in app-private storage.
- **Settings_UI**: The in-app screens: Onboarding, Home, Appearance, Notifications, Integrations, Gestures and About.
- **Island_Service**: The foreground service that keeps the Island_Overlay and Event_Sources alive.
- **Notification_Listener**: The app's NotificationListenerService implementation.
- **Accessibility_Helper**: The optional AccessibilityService used only for actions without another API (screenshot, overlay above the lock screen where needed).
- **Allow_List**: The set of app packages whose notifications may appear on the Island_Overlay.
- **Excluded_App_List**: The set of app packages in whose foreground the Island_Overlay is Hidden.
- **Gesture**: A tap, long-press, swipe-left, swipe-right or swipe-down on the Island_Overlay.
- **Gesture_Action**: An action assigned to a Gesture: none, expand, launch app, screenshot, torch, assistant, or dismiss.
- **Quick_Controls**: The Expanded panel with volume, brightness, sound mode and torch controls.
- **Haptic_Pattern**: A named vibration pattern selected by the user.
- **Optional_Permission**: Any permission other than the overlay permission: notification access, accessibility, WRITE_SETTINGS, POST_NOTIFICATIONS, contacts, phone state, Bluetooth.
- **Release_APK**: The minified, resource-shrunk release build of the Island_App for a single ABI-independent APK.
- **Animation_Speed**: A user-set multiplier applied to all Island_Overlay animation durations.
- **Accessibility_Overlay**: An overlay window of type `TYPE_ACCESSIBILITY_OVERLAY` added through the Accessibility_Helper. Unlike an app overlay window, it is drawn above the keyguard.
- **Step_Button**: A plus or minus button beside a layout slider that changes the value in whole pixels.
- **Unlock_Animation**: The one-shot animation played when the device is unlocked: a lock glyph opens, the pill grows with a spring and settles back.
- **Glass_Surface**: The frosted background of Expanded Cards: a translucent tint with a soft highlight gradient and a faint light edge. Media Cards add a blurred, enlarged copy of the album artwork beneath the tint.
- **Accent_Color**: A color derived automatically for a Card, from album artwork for Media Cards and from the source app icon for Notification Cards.
- **Activity_Stack**: The ordered list of active Island_Events shown together, highest priority first.
- **Secondary_Bubble**: A small round element beside the Compact pill that shows the second entry of the Activity_Stack.
- **Source_Package**: The package name of the app that caused an Island_Event, such as the media session's app or the notification's app. Events with no single source app (charging, recording, system) have none.
- **Foreground_Package**: The package of the app currently in the foreground, as reported by the Accessibility_Helper.

## Requirements

### Requirement 1: Island positioning and sizing (F1)

**User Story:** As a user, I want to adjust the island's position and size, so that it fits my phone's camera cutout exactly.

#### Acceptance Criteria

1. WHEN the Island_Service starts for the first time on a device, THE Overlay_Controller SHALL place the Island_Overlay centered on the bounding rectangle of the top display cutout reported by the system.
2. IF the system reports no display cutout, THEN THE Overlay_Controller SHALL place the Island_Overlay horizontally centered at the top of the screen.
3. THE Settings_UI SHALL let the user set the Island_Overlay horizontal offset, vertical offset, width, height and alignment (left, center, right).
4. WHEN the user changes a position or size setting, THE Overlay_Controller SHALL apply the new value to the visible Island_Overlay within 100 ms.
5. THE Settings_Store SHALL persist position and size settings separately for portrait and landscape orientation.
6. WHEN the display orientation changes, THE Overlay_Controller SHALL apply the position and size settings saved for the new orientation.
7. THE Settings_UI SHALL clamp width, height and offsets so that the Island_Overlay stays fully on screen.

### Requirement 2: Island state machine

**User Story:** As a user, I want the island to grow and shrink based on what is happening, so that it shows the right amount of information at the right time.

#### Acceptance Criteria

1. WHILE the Event_Router holds no active Island_Event, THE Island_State_Machine SHALL keep the Island_Overlay in Resting state.
2. WHEN the Event_Router selects a new Island_Event, THE Island_State_Machine SHALL move the Island_Overlay to Compact state showing that event's Card.
3. WHEN the user taps the Island_Overlay in Compact state with the tap Gesture_Action set to expand, THE Island_State_Machine SHALL move the Island_Overlay to Expanded state.
4. WHEN the user touches outside the Island_Overlay in Expanded state, THE Island_State_Machine SHALL move the Island_Overlay to Compact state.
5. WHERE auto-collapse is enabled, WHEN the Island_Overlay has been in Expanded state without interaction for the configured auto-collapse delay, THE Island_State_Machine SHALL move the Island_Overlay to Compact state.
6. WHEN the active Island_Event ends, THE Island_State_Machine SHALL move the Island_Overlay to Resting state if no other Island_Event is queued.
7. WHILE a fullscreen app is in the foreground, THE Island_State_Machine SHALL keep the Island_Overlay in Hidden state.
8. WHILE an app in the Excluded_App_List is in the foreground, THE Island_State_Machine SHALL keep the Island_Overlay in Hidden state.
9. WHEN the condition causing Hidden state ends, THE Island_State_Machine SHALL return the Island_Overlay to the state required by the current Event_Router selection.
10. THE Island_State_Machine SHALL accept only the transitions Resting↔Compact, Compact↔Expanded, Expanded→Resting, and any state↔Hidden, and SHALL ignore all other requested transitions.

### Requirement 3: Event routing and priority

**User Story:** As a user, I want the most important activity to win the island, so that I see calls before music and music before a download.

#### Acceptance Criteria

1. THE Event_Router SHALL assign each Island_Event a priority from its Card_Type and the user's card order.
2. WHEN a new Island_Event arrives with a higher priority than the displayed Island_Event, THE Event_Router SHALL display the new Island_Event and keep the previous one queued.
3. WHEN a new Island_Event arrives with equal or lower priority than the displayed Island_Event, THE Event_Router SHALL queue the new Island_Event without replacing the displayed one.
4. WHEN the displayed Island_Event ends or expires, THE Event_Router SHALL display the highest-priority queued Island_Event.
5. WHEN an Event_Source emits an update for an Island_Event already known to the Event_Router, THE Event_Router SHALL replace that event's content in place without creating a duplicate.
6. THE Event_Router SHALL rank Call above Navigation, Navigation above Media and Timer, and Media and Timer above all other Card_Types, unless the user has reordered cards.
7. IF a Card_Type is disabled in the Settings_Store, THEN THE Event_Router SHALL drop Island_Events of that Card_Type.

### Requirement 4: Notification cards (F2, F3)

**User Story:** As a user, I want notifications from chosen apps to appear on the island with my preferred style and duration, so that I can glance at them without pulling down the shade.

#### Acceptance Criteria

1. WHEN the Notification_Listener receives a notification from an app in the Allow_List, THE Event_Router SHALL display a Notification Card within 500 ms.
2. IF a notification comes from an app not in the Allow_List, THEN THE Notification_Listener SHALL ignore it.
3. WHERE the silent filter is enabled, THE Notification_Listener SHALL ignore notifications posted as silent.
4. WHERE the low-priority filter is enabled, THE Notification_Listener SHALL ignore notifications with importance below default.
5. THE Notification_Listener SHALL ignore ongoing notifications that another Event_Source already handles (media, call, progress, navigation, timer).
6. THE Notification Card SHALL show the app icon, title and text in Compact state, and the app icon, title, full text and large image in Expanded state.
7. WHERE the notification style setting is Compact, THE Event_Router SHALL show new Notification Cards in Compact state.
8. WHERE the notification style setting is Expanded, THE Overlay_Controller SHALL show new Notification Cards directly in Expanded state.
9. WHEN a Notification Card has been displayed for the configured display duration, THE Event_Router SHALL end that Island_Event.
10. WHEN a notification is removed from the system, THE Event_Router SHALL end the matching Island_Event.
11. THE Settings_UI SHALL let the user search installed apps and add or remove them from the Allow_List.

### Requirement 5: Notification actions, reply and dismiss (F15)

**User Story:** As a user, I want to act on notifications from the island, so that I can reply or dismiss without opening the app.

#### Acceptance Criteria

1. THE Expanded Notification Card SHALL show up to three action buttons provided by the notification.
2. WHEN the user taps a notification action button, THE Island_App SHALL send that action's PendingIntent.
3. WHERE a notification action accepts remote input, THE Expanded Notification Card SHALL show an inline text field and send button.
4. WHEN the user sends inline reply text, THE Island_App SHALL deliver the text through the action's RemoteInput and end the Island_Event.
5. WHEN the user swipes a Notification Card up, THE Island_App SHALL end the Island_Event and cancel the notification through the Notification_Listener if the notification is clearable.
6. WHEN the user taps the body of a Notification Card in Expanded state, THE Island_App SHALL send the notification's content intent.

### Requirement 6: Media card (F4)

**User Story:** As a user, I want playback controls on the island, so that I can control music without leaving my current app.

#### Acceptance Criteria

1. WHILE an active media session is playing or paused, THE Media Event_Source SHALL emit a Media Island_Event with title, artist, artwork, playback state, position and duration.
2. THE Compact Media Card SHALL show the artwork thumbnail and an animated playback indicator.
3. THE Expanded Media Card SHALL show artwork, title, artist, a progress bar, and previous, play/pause and next buttons.
4. WHEN the user taps play/pause, previous or next, THE Island_App SHALL send the matching transport control to the media session.
5. WHILE the Expanded Media Card is visible and playing, THE Expanded Media Card SHALL update the progress bar at least once per second from the session position without polling the session.
6. WHEN the media session is destroyed or stopped, THE Event_Router SHALL end the Media Island_Event.
7. WHEN the active session reports new metadata, THE Event_Router SHALL update the Media Card in place.

### Requirement 7: Charging card (F5)

**User Story:** As a user, I want a charging indicator when I plug in, so that I can see battery level at a glance.

#### Acceptance Criteria

1. WHEN a charger is connected, THE Charging Event_Source SHALL emit a Charging Island_Event with battery level and charging status.
2. THE Charging Card SHALL show the battery level as a percentage and an animated fill that matches the level.
3. WHEN the battery level changes while charging, THE Charging Card SHALL update the level in place.
4. WHEN the charger is disconnected, THE Event_Router SHALL end the Charging Island_Event within 1 second.
5. WHEN the battery reaches 100% while charging, THE Charging Card SHALL show the full status.
6. THE Charging Event_Source SHALL detect charger connection, disconnection and level changes through battery broadcasts only, and SHALL read the charge current only as specified in Requirement 31.2.

### Requirement 8: Timer and stopwatch (F6)

**User Story:** As a user, I want running timers and stopwatches on the island, so that I can see remaining time from any app.

#### Acceptance Criteria

1. WHEN an allowed clock app posts an ongoing notification with a chronometer, THE Timer Event_Source SHALL emit a Timer Island_Event with the base time and count direction.
2. THE Compact Timer Card SHALL show a timer icon and the remaining or elapsed time in mm:ss or h:mm:ss format.
3. WHILE a Timer Card is visible, THE Timer Card SHALL update its displayed value once per second.
4. WHEN the source notification is removed, THE Event_Router SHALL end the Timer Island_Event.
5. THE Expanded Timer Card SHALL show the notification's actions, such as pause and stop.

### Requirement 9: Download and upload progress (F7)

**User Story:** As a user, I want transfer progress on the island, so that I can track downloads without opening the shade.

#### Acceptance Criteria

1. WHEN an allowed app posts a notification with determinate progress, THE Transfer Event_Source SHALL emit a Transfer Island_Event with progress and maximum.
2. WHEN an allowed app posts a notification with indeterminate progress, THE Transfer Event_Source SHALL emit a Transfer Island_Event flagged as indeterminate.
3. THE Compact Transfer Card SHALL show a circular progress ring with the percentage for determinate progress and an animated ring for indeterminate progress.
4. WHEN the progress notification is removed or reaches its maximum, THE Event_Router SHALL show a completion state for 2 seconds and then end the Transfer Island_Event.

### Requirement 10: Navigation updates (F8)

**User Story:** As a user, I want turn-by-turn hints on the island, so that I can follow directions while using another app.

#### Acceptance Criteria

1. WHEN an allowed navigation app posts an ongoing navigation-category notification, THE Navigation Event_Source SHALL emit a Navigation Island_Event with the notification's title, text and icon.
2. THE Compact Navigation Card SHALL show the turn icon from the notification and the distance text.
3. WHEN the navigation notification updates, THE Event_Router SHALL update the Navigation Card in place.
4. WHEN the navigation notification is removed, THE Event_Router SHALL end the Navigation Island_Event.

### Requirement 11: Voice recording status (F9)

**User Story:** As a user, I want to see when something is recording audio, so that I know the microphone is active.

#### Acceptance Criteria

1. WHEN the system reports an active audio recording configuration, THE Recording Event_Source SHALL emit a Recording Island_Event.
2. THE Compact Recording Card SHALL show a pulsing red indicator and the elapsed recording time.
3. WHEN all active recordings stop, THE Event_Router SHALL end the Recording Island_Event.
4. THE Recording Event_Source SHALL use the AudioManager recording callback and SHALL NOT poll.

### Requirement 12: Calls (F16)

**User Story:** As a user, I want incoming and ongoing calls on the island, so that I can answer or hang up quickly.

#### Acceptance Criteria

1. WHEN a call-style notification is posted for an incoming call, THE Call Event_Source SHALL emit a Call Island_Event with caller name and incoming status.
2. THE Expanded incoming Call Card SHALL show the caller name, an answer button and a decline button.
3. WHEN the user taps answer or decline, THE Island_App SHALL send the matching call notification action.
4. WHILE a call is ongoing, THE Compact Call Card SHALL show a call icon and the call duration updated once per second.
5. THE Expanded ongoing Call Card SHALL show the caller name, call duration and a hang-up button.
6. WHEN the call notification is removed, THE Event_Router SHALL end the Call Island_Event.
7. WHERE the user enables contact names for calls, THE Island_App SHALL request READ_CONTACTS and READ_PHONE_STATE at that moment.
8. IF READ_CONTACTS is denied, THEN THE Call Card SHALL show the name or number provided by the call notification.

### Requirement 13: System events (F17)

**User Story:** As a user, I want brief confirmations of system changes, so that I notice when Wi-Fi, Bluetooth or ringer mode changes.

#### Acceptance Criteria

1. WHEN Wi-Fi, Bluetooth, hotspot, VPN, USB connection, airplane mode, ringer mode or Do Not Disturb changes state, THE System Event_Source SHALL emit a System Island_Event naming the change.
2. THE Compact System Card SHALL show an icon for the subsystem and its new state for 2 seconds.
3. THE Settings_UI SHALL let the user enable or disable each system event type individually.
4. THE System Event_Source SHALL use broadcast receivers and system callbacks and SHALL NOT poll.
5. WHERE Bluetooth device events are enabled on Android 12 or later, THE Island_App SHALL request BLUETOOTH_CONNECT at that moment.
6. IF BLUETOOTH_CONNECT is denied, THEN THE System Event_Source SHALL report Bluetooth on and off without device names.

### Requirement 14: Quick controls (F10)

**User Story:** As a user, I want volume, brightness, sound mode and torch controls on the island, so that I can change them from any app.

#### Acceptance Criteria

1. WHEN the user triggers the Gesture assigned to Quick_Controls, THE Overlay_Controller SHALL show Quick_Controls in Expanded state.
2. WHEN the user drags the volume slider, THE Island_App SHALL set the media stream volume to the slider value.
3. WHILE WRITE_SETTINGS is granted, WHEN the user drags the brightness slider, THE Island_App SHALL set the system screen brightness to the slider value.
4. IF WRITE_SETTINGS is not granted, THEN THE Quick_Controls SHALL show the brightness slider disabled with a button that opens the WRITE_SETTINGS screen.
5. WHEN the user taps the sound mode button, THE Island_App SHALL cycle the ringer mode through normal, vibrate and silent.
6. IF changing to silent requires Do Not Disturb access that is not granted, THEN THE Island_App SHALL skip silent and show a hint to grant access.
7. WHEN the user taps the torch button, THE Island_App SHALL toggle the camera torch through CameraManager.
8. IF the device has no torch, THEN THE Quick_Controls SHALL hide the torch button.

### Requirement 15: Gesture shortcuts (F11)

**User Story:** As a user, I want to assign actions to gestures on the island, so that I can launch apps or toggle the torch quickly.

#### Acceptance Criteria

1. THE Settings_UI SHALL let the user assign one Gesture_Action to each of tap, long-press, swipe-left, swipe-right and swipe-down.
2. WHEN the user performs a Gesture on the Island_Overlay, THE Overlay_Controller SHALL run the assigned Gesture_Action.
3. WHEN the launch app Gesture_Action runs, THE Island_App SHALL start the launcher activity of the chosen app.
4. WHEN the torch Gesture_Action runs, THE Island_App SHALL toggle the camera torch.
5. WHEN the assistant Gesture_Action runs, THE Island_App SHALL start the system assist intent.
6. WHILE the Accessibility_Helper is enabled, WHEN the screenshot Gesture_Action runs, THE Accessibility_Helper SHALL take a screenshot through the global screenshot action.
7. IF the Accessibility_Helper is not enabled, THEN THE Settings_UI SHALL show the screenshot Gesture_Action as unavailable with a link to the accessibility disclosure.

### Requirement 16: Haptic feedback (F12)

**User Story:** As a user, I want optional haptic feedback, so that island interactions feel responsive.

#### Acceptance Criteria

1. WHERE haptics are enabled, WHEN the user performs a Gesture on the Island_Overlay, THE Island_App SHALL play the selected Haptic_Pattern.
2. THE Settings_UI SHALL offer at least four Haptic_Patterns: tick, click, double click and heavy.
3. WHEN the user selects a Haptic_Pattern in the Settings_UI, THE Island_App SHALL play a preview of that pattern.
4. IF the device has no vibrator, THEN THE Settings_UI SHALL hide haptic settings.

### Requirement 17: Card management (F13)

**User Story:** As a user, I want to enable, disable and reorder cards, so that the island shows what matters to me first.

#### Acceptance Criteria

1. THE Integrations screen SHALL list every Card_Type with an enable switch.
2. THE Integrations screen SHALL let the user reorder Card_Types by drag and drop.
3. WHEN the user changes card order or enablement, THE Settings_Store SHALL persist the change and THE Event_Router SHALL apply it to the next routing decision.
4. WHEN the user enables a Card_Type that needs an Optional_Permission not yet granted, THE Settings_UI SHALL show the permission explanation and request that permission.

### Requirement 18: Test notification preview (F14)

**User Story:** As a user, I want to preview cards from settings, so that I can check my appearance changes without waiting for real events.

#### Acceptance Criteria

1. WHEN the user taps "Send test" on the Notifications screen, THE Island_App SHALL inject a sample Notification Island_Event into the Event_Router.
2. THE Integrations screen SHALL offer a preview button for each Card_Type that injects a sample Island_Event of that type.
3. THE Event_Router SHALL treat injected sample events like real events and end them after the configured display duration.
4. THE Home screen SHALL show a live in-app preview of the Island_Overlay that reflects the current appearance settings.

### Requirement 19: Appearance and theming (F18)

**User Story:** As a user, I want to customize colors, opacity, outline and corner radius, so that the island matches my style.

#### Acceptance Criteria

1. THE Appearance screen SHALL let the user set opacity (20% to 100%), outline width (0 dp to 4 dp) and corner radius. Colors are chosen automatically as specified in Requirement 33.
2. THE Appearance screen SHALL offer light, dark and follow-system theme modes for the Island_Overlay and Settings_UI.
3. WHERE the device runs Android 12 or later and dynamic color is enabled, THE Settings_UI SHALL use Material You dynamic colors.
4. WHEN the user changes an appearance setting, THE Overlay_Controller SHALL apply it to the visible Island_Overlay within 100 ms.

### Requirement 20: Animation style, speed and auto-collapse (F19)

**User Story:** As a user, I want smooth, modern animations that I can tune, so that the island feels fluid on my device.

#### Acceptance Criteria

1. THE Overlay_Controller SHALL animate every Island_State change with spring-based size, corner and content transitions.
2. THE Appearance screen SHALL offer at least three animation styles: smooth, bouncy and snappy, each mapping to a spring damping and stiffness pair.
3. THE Overlay_Controller SHALL scale all animation durations by the Animation_Speed setting, from 0.5x to 2x.
4. WHILE the system "remove animations" setting is on, THE Overlay_Controller SHALL replace springs with instant changes.
5. THE Appearance screen SHALL let the user enable auto-collapse and set its delay from 2 to 30 seconds.
6. WHEN content inside a Card changes, THE Card SHALL cross-fade or slide the changed content.

### Requirement 21: Lock screen and always-on display (F20)

**User Story:** As a user, I want to choose whether the island appears on the lock screen, so that I control what shows when my phone is locked.

#### Acceptance Criteria

1. WHERE the show-on-lock-screen option is disabled, WHILE the keyguard is showing, THE Island_State_Machine SHALL keep the Island_Overlay in Hidden state.
2. WHERE the show-on-lock-screen option is enabled, WHILE the keyguard is showing, THE Island_Overlay SHALL hide notification text for apps whose notifications are marked private on the lock screen.
3. WHILE the screen is off, THE Island_Service SHALL pause all animation and timer ticks.

### Requirement 22: Onboarding and permissions

**User Story:** As a user, I want each permission explained before it is requested, so that I understand why the app needs it.

#### Acceptance Criteria

1. WHEN the Island_App starts for the first time, THE Settings_UI SHALL show the Onboarding screen.
2. THE Onboarding screen SHALL explain the overlay permission and notification access, each on its own step, before opening the system screen that grants it.
3. WHEN the user returns from a system permission screen, THE Settings_UI SHALL refresh and show the permission's current status.
4. THE Island_App SHALL request each Optional_Permission only when the user switches on a feature that needs it.
5. WHEN the user enables a feature that needs the Accessibility_Helper, THE Settings_UI SHALL show a prominent disclosure stating what the service accesses and that data stays on the device, and SHALL require explicit consent before opening accessibility settings.
6. IF the overlay permission is not granted, THEN THE Home screen SHALL disable the master toggle and show a button to grant it.
7. IF an Optional_Permission is denied, THEN THE Island_App SHALL keep all features that do not need it working.
8. WHERE the device runs Android 13 or later, THE Island_App SHALL request POST_NOTIFICATIONS before starting the Island_Service.

### Requirement 23: Settings screens

**User Story:** As a user, I want clear settings screens, so that I can configure every part of the island.

#### Acceptance Criteria

1. THE Home screen SHALL show the master toggle, a live Island_Overlay preview and the status of each permission.
2. WHEN the user turns the master toggle on, THE Island_App SHALL start the Island_Service.
3. WHEN the user turns the master toggle off, THE Island_App SHALL stop the Island_Service and remove the Island_Overlay.
4. THE Appearance screen SHALL contain the size, position, shape, theme and animation settings.
5. THE Notifications screen SHALL contain the Allow_List picker, notification style, display duration (2 to 30 seconds) and filters.
6. THE Integrations screen SHALL contain card enablement, card order and system event toggles.
7. THE Gestures screen SHALL contain Gesture_Action assignments and haptic settings.
8. THE About screen SHALL show the app version, licence, privacy statement, and a feedback option that opens an email intent without needing network access in the Island_App.
9. THE Settings_UI SHALL let the user add and remove apps in the Excluded_App_List.
10. IF the Accessibility_Helper is not enabled, THEN THE Settings_UI SHALL show the Excluded_App_List as unavailable with a link to the accessibility disclosure.

### Requirement 24: Service lifecycle and reliability

**User Story:** As a user, I want the island to stay running, so that it keeps working after reboots and in the background.

#### Acceptance Criteria

1. WHILE the master toggle is on, THE Island_Service SHALL run as a foreground service with a low-importance persistent notification.
2. WHEN the device finishes booting and the master toggle is on, THE Island_App SHALL start the Island_Service.
3. WHEN the Island_App is updated and the master toggle is on, THE Island_App SHALL restart the Island_Service.
4. IF the system kills the Island_Service, THEN THE Island_Service SHALL request a sticky restart.
5. WHEN the Notification_Listener is disconnected by the system, THE Notification_Listener SHALL request a rebind.
6. THE Home screen SHALL detect battery optimization for the Island_App and offer a button to request exemption.
7. WHERE the device maker is Xiaomi, Samsung, OnePlus or another maker with aggressive background limits, THE Home screen SHALL show maker-specific instructions to allow background running.

### Requirement 25: Performance and battery

**User Story:** As a user, I want the island to be smooth and light on battery, so that it does not slow down my phone.

#### Acceptance Criteria

1. THE Island_Overlay SHALL render state animations at 60 fps or better on a device with a Snapdragon 6-series or equivalent processor.
2. WHILE the Island_Overlay is in Resting state with no active Island_Event, THE Island_App SHALL run no periodic timers, polling loops or wake locks.
3. THE Island_App SHALL use less than 2% of daily battery in a 24-hour test with typical notification volume.
4. THE Island_Overlay window SHALL occupy only the bounds of the island plus its shadow, so that touches outside it reach the app underneath.

### Requirement 26: Privacy and offline operation

**User Story:** As a user, I want my notification content to stay on my phone, so that my private data is never shared.

#### Acceptance Criteria

1. THE Island_App merged release manifest SHALL NOT contain the INTERNET or ACCESS_NETWORK_STATE permission.
2. IF the merged release manifest contains the INTERNET permission, THEN THE build SHALL fail.
3. THE Island_App SHALL hold notification content in memory only and SHALL NOT write it to disk or to logs.
4. THE Island_App SHALL include no analytics, advertising, crash-reporting, remote-config or update libraries.
5. THE Island_App manifest SHALL set allowBackup to false and SHALL exclude all data from cloud backup and device transfer.
6. THE Settings_Store SHALL store settings only in app-private storage.
7. THE Island_App SHALL bundle all icons, fonts and animations in the APK.
8. WHILE the device is in airplane mode on a fresh install, THE Island_App SHALL provide every feature in this document.
9. THE About screen SHALL contain the full privacy policy text.

### Requirement 27: Modern icons and minimal bundle size

**User Story:** As a user, I want a small app with crisp, modern icons and animations, so that it installs fast and looks current.

#### Acceptance Criteria

1. THE Island_App SHALL use Material Symbols Rounded (Apache-2.0) for standard UI glyphs, imported one icon at a time as vector drawable XML files.
2. THE Island_App SHALL NOT depend on the androidx.compose.material:material-icons-extended library, and THE Island_App source code SHALL NOT reference the `Icons` object from material-icons-core, which is present only as a transitive dependency of material3.
3. THE Island_App SHALL implement all animations with Compose animation APIs and vector graphics, without Lottie or bundled video or GIF files.
4. THE Island_App SHALL provide an adaptive launcher icon with a monochrome layer for themed icons.
5. THE Release_APK SHALL be built with R8 full mode code shrinking and resource shrinking enabled.
6. THE Release_APK SHALL be 6 MB or smaller.
7. THE Island_App SHALL use the system default font family and SHALL NOT bundle font files.
8. THE build SHALL restrict packaged resource locales to the locales the Island_App supports.
9. THE Island_App SHALL use original vector drawables created for this project for the launcher icon and the animated island indicators (playback bars, charging fill, recording pulse).

### Requirement 28: Build, licensing and test

**User Story:** As a developer, I want a reproducible build and clear licensing, so that I can compile on another machine and publish the app as open source.

#### Acceptance Criteria

1. THE Island_App SHALL build with the Gradle wrapper and Gradle Kotlin DSL using `gradlew assembleDebug` and `gradlew assembleRelease` on a machine with only a JDK 17+ and the Android SDK installed.
2. THE Island_App SHALL set minSdk to 29 and targetSdk and compileSdk to 36.
3. THE repository SHALL contain an Apache-2.0 LICENSE file and a dependency licence list.
4. THE repository SHALL contain a GitHub Actions workflow that runs unit tests, builds the Release_APK, checks the merged manifest for INTERNET and checks the Release_APK size limit.
5. THE Island_App SHALL pass `gradlew test` with unit tests for the Island_State_Machine, Event_Router and notification filtering.

### Requirement 29: Fine-tuning buttons for layout values

**User Story:** As a user, I want plus and minus buttons beside the size and position sliders, so that I can line the island up with my camera cutout to the exact pixel.

#### Acceptance Criteria

1. THE Appearance screen SHALL show a minus Step_Button and a plus Step_Button beside each width, height, horizontal position and vertical position slider, for both portrait and landscape layouts.
2. WHEN the user taps a Step_Button, THE Settings_UI SHALL change the value by 1 px in the button's direction.
3. WHEN the user long-presses a Step_Button, THE Settings_UI SHALL change the value by 5 px in the button's direction, and SHALL repeat the 5 px change every 100 ms until the user releases the button.
4. THE Settings_UI SHALL clamp every value changed by a Step_Button to the same limits that apply to the slider.
5. WHILE a value is at its limit in a Step_Button's direction, THE Settings_UI SHALL show that Step_Button as disabled.
6. WHEN the user releases a Step_Button, THE Settings_Store SHALL persist the final value.
7. WHEN a width or height value set to "Auto" is changed by a Step_Button, THE Settings_UI SHALL start from the current derived size in pixels.

### Requirement 30: Island on the lock screen and unlock animation

**User Story:** As a user, I want to choose to see the island on my lock screen, and I want a short animation when I unlock my phone, so that the island feels part of the system.

#### Acceptance Criteria

1. THE Integrations screen SHALL offer a show-on-lock-screen switch, off by default.
2. WHILE the Accessibility_Helper is connected, THE Overlay_Controller SHALL host the Island_Overlay in an Accessibility_Overlay window.
3. WHILE the Accessibility_Helper is not connected, THE Overlay_Controller SHALL host the Island_Overlay in an app overlay window.
4. IF the Accessibility_Helper is not enabled, THEN THE Integrations screen SHALL show the show-on-lock-screen switch as unavailable with a link to the accessibility disclosure.
5. WHERE the show-on-lock-screen option is enabled, WHILE the keyguard is showing and no Island_Event is displayed, THE Island_Overlay SHALL show a closed lock glyph in the pill.
6. THE Integrations screen SHALL offer an unlock-animation switch, on by default.
7. WHERE the unlock-animation option is enabled, WHEN the device is unlocked, THE Overlay_Controller SHALL play the Unlock_Animation once the Island_Overlay is visible.
8. THE Unlock_Animation SHALL complete within 900 ms multiplied by the inverse of the Animation_Speed.
9. WHEN the Accessibility_Helper connects or disconnects while the Island_Service runs, THE Overlay_Controller SHALL move the Island_Overlay to the matching window type without losing the current Island_State.
10. WHEN the Settings_Store holds a value saved under the earlier hide-on-lock-screen option, THE Settings_Store SHALL read it as the inverse show-on-lock-screen value.

### Requirement 31: Charging power details

**User Story:** As a user, I want the charging card to show charging power and speed, so that I can tell whether my charger is fast-charging.

#### Acceptance Criteria

1. THE Charging Island_Event SHALL carry battery level, charging status, charger type (AC, USB or wireless), battery voltage, charge current, charging power and estimated time to full, where the device reports them.
2. WHILE a Charging Card is displayed, THE Charging Event_Source SHALL read the charge current at most once every 2 seconds, and SHALL NOT read it while no Charging Card is displayed or while the screen is off.
3. THE Charging Event_Source SHALL compute charging power from the absolute charge current and the battery voltage, accepting current reported in either microamperes or milliamperes.
4. IF the charge current or voltage is missing, or the computed power is outside 0.1 W to 200 W, THEN THE Charging Card SHALL hide the power, current and voltage values.
5. THE Charging Card SHALL label the charging speed as Slow below 5 W, Normal from 5 W to below 18 W, and Fast from 18 W.
6. THE Expanded Charging Card SHALL show the title with the speed label, the power and voltage in the form "7.4 W • 3.9 V", the battery percentage in large type, and an animated wave fill whose height matches the battery level.
7. THE Compact Charging Card SHALL show a battery glyph filled to the battery level, the percentage and a charging bolt.
8. WHEN the battery reaches 100% while charging, THE Charging Card SHALL show the full status in a green accent.

### Requirement 32: Media card with artwork and controls

**User Story:** As a user, I want to see the album art and control playback from the island, so that I can manage music from any app without opening the player.

#### Acceptance Criteria

1. THE Media Island_Event SHALL carry the album artwork from the media session metadata, held in memory only.
2. WHEN artwork is available, THE Island_App SHALL derive the Media Card's Accent_Color from the artwork.
3. WHEN the user taps a Compact Media Card with the tap Gesture_Action set to expand, THE Island_State_Machine SHALL move the Island_Overlay to Expanded state showing the artwork, title, artist, seek bar, elapsed time, remaining time, and previous, play/pause and next buttons.
4. WHILE the user drags the seek bar, THE Expanded Media Card SHALL show the target position, and WHEN the user releases the seek bar, THE Island_App SHALL send a seek command to that position.
5. IF the media session does not support seeking, THEN THE Expanded Media Card SHALL show the seek bar as progress only, without a drag handle.
6. THE Expanded Media Card SHALL use a Glass_Surface tinted with the Accent_Color, or a neutral tint and a music glyph placeholder when no artwork is available.
7. THE Compact Media Card SHALL show the artwork as a rounded thumbnail and an animated equaliser tinted with the Accent_Color.

### Requirement 33: Automatic glass appearance

**User Story:** As a user, I want the island to color itself automatically with a frosted-glass look, so that it matches whatever I am doing without manual color settings.

#### Acceptance Criteria

1. THE Appearance screen SHALL NOT offer background color, content color or outline color settings.
2. THE Island_Overlay SHALL draw Resting and Compact states with an opaque black fill, so that the pill blends with the camera cutout.
3. THE Island_Overlay SHALL draw every Expanded Card on a Glass_Surface with rounded corners that match the corner radius setting.
4. WHILE a Media Card with artwork is Expanded, THE Island_Overlay SHALL draw a blurred, enlarged copy of the artwork beneath the Glass_Surface tint.
5. THE Island_Overlay SHALL tint each Expanded Card with its Accent_Color when one exists, and with a neutral dark tint otherwise.
6. THE Island_Overlay SHALL choose white or black content color for each Card so that the contrast ratio against the Card's tint is at least 4.5:1.
7. THE Island_Overlay SHALL draw the outline in the content color at 20% alpha, using the outline width setting.
8. THE Island_Overlay SHALL apply the opacity setting to the Glass_Surface tint of Expanded Cards.
9. WHEN the Settings_Store holds values saved under the earlier color settings, THE Settings_Store SHALL ignore them.

### Requirement 34: Activity stack

**User Story:** As a user, I want to see every running activity when several are active, so that music and charging can both be visible at once.

#### Acceptance Criteria

1. WHILE the Activity_Stack holds two or more Island_Events and the Island_Overlay is in Compact state, THE Island_Overlay SHALL show the first Island_Event in the pill and the second in a Secondary_Bubble beside the pill.
2. WHEN the user taps the pill or the Secondary_Bubble with the tap Gesture_Action set to expand, THE Island_State_Machine SHALL move the Island_Overlay to Expanded state showing up to three Expanded Cards from the Activity_Stack, stacked vertically in priority order.
3. WHILE the Activity_Stack holds more than three Island_Events in Expanded state, THE Island_Overlay SHALL show a label with the number of Island_Events not shown.
4. THE Event_Router SHALL order the Activity_Stack by priority, with ties going to the newest postedAtMs and then the key, so that its first entry is the displayed Island_Event.
5. THE Island_Overlay SHALL let the user operate the controls of every Card in the Activity_Stack independently.
6. WHEN an Island_Event in the Activity_Stack ends while the Island_Overlay is Expanded, THE Island_Overlay SHALL animate that Card out and move the remaining Cards into place with a spring.
7. IF the stacked Cards are taller than 60% of the screen height, THEN THE Island_Overlay SHALL make the stack scrollable.

### Requirement 35: Hide an activity while its app is open

**User Story:** As a user, I want the island to hide an activity while I am in the app it comes from, so that I do not see the Spotify card while Spotify is open.

#### Acceptance Criteria

1. THE Event_Sources SHALL set the Source_Package of each Island_Event that comes from a single app, including Media, Notification, Timer, Transfer, Navigation and Call events.
2. WHERE the hide-while-app-open option is enabled, WHILE the Foreground_Package equals an Island_Event's Source_Package, THE Event_Router SHALL leave that Island_Event out of the displayed Island_Event and the Activity_Stack, and SHALL keep it active.
3. WHEN the Foreground_Package changes to a package other than an Island_Event's Source_Package, THE Island_Overlay SHALL show that Island_Event again within 500 ms.
4. WHILE every active Island_Event is left out under criterion 2, THE Island_State_Machine SHALL keep the Island_Overlay in Resting state.
5. THE Integrations screen SHALL offer a hide-while-app-open switch, on by default.
6. IF the Accessibility_Helper is not enabled, THEN THE Integrations screen SHALL show the hide-while-app-open switch as unavailable with a link to the accessibility disclosure, and THE Event_Router SHALL leave out no Island_Event.
7. THE Accessibility_Helper SHALL ignore window changes from the system UI, input methods and the Island_App itself when updating the Foreground_Package.

### Requirement 36: Modern visual style and motion

**User Story:** As a user, I want the island to look and move like a modern system component, so that it feels polished.

#### Acceptance Criteria

1. THE Island_Overlay SHALL use filled Material Symbols Rounded glyphs for Card icons.
2. WHEN the Island_Overlay changes between Compact and Expanded state, THE Island_Overlay SHALL morph size and corner radius with a spring and SHALL fade and scale Card content in after the size change is more than half complete.
3. WHILE the user presses the Island_Overlay, THE Island_Overlay SHALL scale down to 96% and SHALL spring back on release.
4. THE Cards SHALL animate their indicators: an equaliser for playing media, a moving wave with rising bubbles for charging, a pulsing ring for recording, a sweeping ring for transfers, and rolling digits for timers and call durations.
5. THE Island_Overlay SHALL render numbers with tabular figures in the system font.
6. THE Settings_UI SHALL group settings into rounded cards with section headers, and SHALL show each setting icon inside a tonal circle.
7. WHILE the system "remove animations" setting is on, THE Island_Overlay SHALL show the animated indicators of criterion 4 as static images.
