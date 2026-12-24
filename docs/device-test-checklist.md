# Device test checklist

Run these checks on a release build (`gradlew assembleRelease`, signed with a local key) before each release. Record device, Android version, build number and result for each row.

Test record: Device ______ / Android ______ / App version ______ / Tester ______ / Date ______

## 1. Cutout alignment

- [ ] With the island collapsed, the pill is centred on the camera cutout in portrait.
- [ ] Alignment holds in landscape (both rotations).
- [ ] Alignment holds with display size and font size at smallest and largest settings.
- [ ] Manual X/Y offset and size adjustments move the pill as expected and persist after restart.
- [ ] Touches outside the pill reach the app underneath.
- [ ] Pill does not cover the status bar clock or icons in an unwanted way.

## 2. Latency (500 ms)

- [ ] Post a notification from another app. The island shows it within 500 ms (measure with a 240 fps video or screen recording, count frames from the post to the first visible change).
- [ ] Start and pause media. The card updates within 500 ms.
- [ ] Plug in and unplug a charger. The charging card appears within 500 ms.
- [ ] Repeat each with the screen on after 10 minutes idle.

## 3. Airplane mode

- [ ] Fresh install, airplane mode on, Wi-Fi and Bluetooth off. Complete onboarding.
- [ ] Every feature works: notifications, media, charging, timers, quick controls, gestures, appearance, test preview.
- [ ] No network permission appears in the app info screen.
- [ ] About screen opens and shows the privacy policy text.

## 4. Reboot recovery

- [ ] Master toggle on, reboot. The island returns without opening the app (after first unlock where required).
- [ ] Force-stop the app, then post a notification. The listener rebinds and the island works.
- [ ] Kill the app from recents. The island keeps running or recovers.
- [ ] Toggle off, reboot. The island stays off.

## 5. Lock screen

- [ ] Setting "show on lock screen" on: the island appears on the lock screen.
- [ ] Setting off: the island is hidden while locked and returns after unlock.
- [ ] Private notification content follows the lock screen privacy setting.
- [ ] Gesture actions that need an unlocked device do not run while locked.

## 6. Always-on display

- [ ] With always-on display active, animations and timer ticks are paused.
- [ ] No visible burn-in-prone static element is drawn on the always-on display.
- [ ] Waking the screen resumes animations and the correct timer value.
- [ ] Battery drain over 1 hour with screen off shows no abnormal usage for the app.

## 7. Vendor-specific checks

Run sections 1 to 6 and 8 on each family below. Also verify the vendor-specific steps.

### Pixel (stock Android)

- [ ] Overlay permission and notification access can be granted from onboarding.
- [ ] Display cutout alignment correct on a punch-hole model.
- [ ] Screenshot gesture works after enabling the accessibility helper.

### Samsung (One UI)

- [ ] Home screen shows Samsung background instructions; follow them (battery: Unrestricted, remove from "Sleeping apps").
- [ ] Island survives Device care automatic optimisation.
- [ ] Overlay is drawn above Edge panels and the lock screen as configured.
- [ ] Always-on display behaves per section 6.

### Xiaomi / POCO (MIUI, HyperOS)

- [ ] Autostart enabled and battery saver set to "No restrictions" following the in-app instructions.
- [ ] "Display pop-up windows while running in the background" permission is granted if required.
- [ ] Island survives clearing recents and a reboot.

### OnePlus (OxygenOS)

- [ ] Battery optimisation disabled and "Allow background activity" on, per in-app instructions.
- [ ] Island survives clearing recents and a reboot.
- [ ] Notification access is not revoked after an idle night.

## 8. Version 2 checks

Run these on the build that includes Requirements 29 to 36. The lock-screen, media-in-Spotify and hide-while-open checks need the Accessibility_Helper, so test them with it on and off where stated.

### Lock screen and unlock animation (Requirements 30, 35)

- [ ] Integrations screen: "Show on lock screen" is off by default and "Unlock animation" is on by default.
- [ ] Helper off: the lock-screen and hide-while-app-open switches show as unavailable, with a button that opens the accessibility disclosure.
- [ ] Helper off, lock the phone: the island is not shown on the lock screen, and the app still works as an app overlay when unlocked.
- [ ] Helper on, "Show on lock screen" on, lock the phone with no activity running: a closed lock glyph shows in the pill.
- [ ] Helper on, "Show on lock screen" on, start music, then lock the phone: the media card shows on the lock screen.
- [ ] Helper on, "Show on lock screen" off: the island is hidden while locked and returns after unlock.
- [ ] Unlock with "Unlock animation" on: the animation plays once and finishes in about 0.9 s (longer if the animation speed is slowed).
- [ ] Unlock with "Unlock animation" off: no animation plays.
- [ ] Turn the helper on and off in Accessibility settings while the island is showing an activity. The island keeps its current state and does not flicker or vanish.
- [ ] Upgrading from version 1: a previous "hide on lock screen" setting reads as the opposite "show on lock screen" value.

### Charging power (Requirement 31)

Test on at least three chargers, for example a slow USB port, a standard charger and a fast charger or wireless pad. Write the reading for each in the notes.

- [ ] Charger 1 ______: the expanded card shows speed label, power and voltage (for example "7.4 W • 3.9 V").
- [ ] Charger 2 ______: the speed label matches the power (Slow below 5 W, Normal from 5 W to below 18 W, Fast from 18 W).
- [ ] Charger 3 ______: same checks as above.
- [ ] Wireless charger, if available: the charger type is wireless.
- [ ] If the device does not report current or voltage, the power, current and voltage values are hidden and the card still works.
- [ ] The compact card shows the battery glyph filled to the level, the percentage and a charging bolt.
- [ ] At 100% the card shows the full status in green (use `adb shell dumpsys battery set level 100`).
- [ ] With the screen off or no charging card shown, battery use from the app shows no abnormal drain.

### Media artwork and accent with Spotify (Requirement 32)

- [ ] Play a song in Spotify. The compact card shows the artwork as a rounded thumbnail with an animated equaliser tinted with the artwork accent.
- [ ] The expanded card shows artwork, title, artist, seek bar, elapsed and remaining time, and previous, play/pause and next buttons, on a glass surface tinted with the accent and a blurred copy of the artwork.
- [ ] Skip to a song with different artwork. The accent and artwork change in place.
- [ ] Play something with no artwork. The card shows a neutral tint and a music glyph.
- [ ] Text stays readable on bright and dark artwork.

### Seek scrubbing (Requirement 32)

- [ ] Drag the seek bar in the expanded card. The target time shows while dragging.
- [ ] Release the bar. Spotify jumps to that position.
- [ ] With a player that does not support seeking, the bar is progress only, with no drag handle.
- [ ] Previous, play/pause and next work from the card.

### Activity stack with media plus charging (Requirement 34)

- [ ] Play music, then plug in a charger. The pill shows the first activity and a second bubble beside it shows the other.
- [ ] The order follows priority (media above charging unless you reordered cards).
- [ ] Tap the pill or the bubble: both cards show stacked in the expanded view, in priority order.
- [ ] Use the controls of each card independently (seek on media, and the charging card at the same time).
- [ ] Unplug the charger while expanded. The charging card animates out and the media card moves into place.
- [ ] With more than three activities, a label shows how many are not shown.
- [ ] With a very tall stack (or a large font size), the stack scrolls.

### Hide while Spotify is open (Requirement 35)

- [ ] Integrations screen: "Hide while the app is open" is on by default (and unavailable without the helper).
- [ ] Helper on, play music, then open Spotify. The media card hides and the island rests.
- [ ] Leave Spotify. The media card returns within about 0.5 s.
- [ ] With music from Spotify and charging at the same time, open Spotify. Only the charging card remains.
- [ ] Open the keyboard, pull down the notification shade and open the app's own screen. None of them change what is hidden.
- [ ] Helper off: no activity is hidden, whichever app is open.

### Appearance and layout (Requirements 29, 33)

- [ ] The Appearance screen has no background, content or outline color settings.
- [ ] Minus and plus buttons on each slider: a tap steps by 1 px, and holding steps 5 px at once and then every 100 ms, with a tick haptic if haptics are on.
- [ ] A button is disabled at its limit.
- [ ] With "Auto" width or height, the first step starts from the current size in pixels.

## Result summary

| Device | Android | Pass / Fail | Notes |
| --- | --- | --- | --- |
| | | | |
