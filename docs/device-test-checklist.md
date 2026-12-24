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

Run sections 1 to 6 on each family below. Also verify the vendor-specific steps.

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

## Result summary

| Device | Android | Pass / Fail | Notes |
| --- | --- | --- | --- |
| | | | |
