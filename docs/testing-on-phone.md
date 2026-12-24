# Testing Floating Island on your phone (first-time guide)

This guide takes you from "I have the source code" to "the island is running on my phone". It assumes a Windows laptop and an Android phone running Android 10 or later. All commands are for PowerShell.

There are two ways to get the app onto your phone:

- **Path A: build on your laptop with Android Studio.** This is the usual way, and you can see crash logs.
- **Path B: let GitHub build it for you.** Use this if your work laptop can't download Android tools because of a company network or proxy. Gradle failed with an SSL certificate error on this laptop during development, so Path B may be the only option here.

You only need one of them. Part 3 (setting up the phone) and Part 4 (what to test) apply to both.

---

## Part 1, Path A: build on your laptop

### Step 1. Install Android Studio

1. Download Android Studio from <https://developer.android.com/studio> and install it with the default options.
2. Start it. The setup wizard downloads the Android SDK. Accept the licences when asked.
3. In Android Studio, open **More Actions > SDK Manager** (or **Settings > Languages & Frameworks > Android SDK**).
   - **SDK Platforms** tab: tick **Android 16 (API 36)**.
   - **SDK Tools** tab: make sure **Android SDK Build-Tools** and **Android SDK Platform-Tools** are ticked.
   - Click **Apply**.

Android Studio includes its own Java (JDK), so you don't need to install Java separately.

> If the wizard or the SDK Manager fails to download anything, your network is blocking it. Use Path B, a personal laptop, or ask your IT team.

### Step 2. Open the project

1. **File > Open**, select the `floating island` folder (the one that contains `settings.gradle.kts`), and click **OK**.
2. Click **Trust Project** if asked.
3. Wait for the **Gradle sync** to finish (progress bar at the bottom). The first sync downloads Gradle and the libraries and can take 5 to 15 minutes.
4. If the sync fails, open the **Build** tab at the bottom, copy the red error text and send it to Kiro.

Android Studio creates a `local.properties` file that tells Gradle where the SDK is. Don't commit that file.

### Step 3. Make `adb` available in PowerShell

`adb` (Android Debug Bridge) is the command-line tool that talks to your phone. It is in the SDK's `platform-tools` folder. Run this in PowerShell to use it in the current window:

```powershell
$env:Path += ";$env:LOCALAPPDATA\Android\Sdk\platform-tools"
adb version
```

If `adb version` prints a version number, it works. To make it permanent, add that folder to your user `Path` in **Windows Settings > System > About > Advanced system settings > Environment Variables**.

### Step 4. Build from the command line (optional)

Android Studio's Run button (Step 6) builds the app for you, so you can skip this step. To build by hand, open a PowerShell window in the project folder:

```powershell
cd "$env:USERPROFILE\Desktop\floating island"

# Use the Java that ships with Android Studio
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"

# Run the unit tests for the core logic
.\gradlew.bat :core:test

# Build the debug app
.\gradlew.bat assembleDebug
```

- The test report is at `core\build\reports\tests\test\index.html`. Open it in a browser.
- The debug app is at `app\build\outputs\apk\debug\app-debug.apk`.
- If a build fails, copy the error lines (they start with `e:` or `> Task ... FAILED`) and send them to Kiro.

---

## Part 1, Path B: let GitHub build it

The repository has a workflow file, `.github/workflows/build.yml`. It builds the app on GitHub's servers whenever you push code.

1. Create a free account at <https://github.com> and create a new **private** repository (no README, no licence, because the project already has them).
2. In PowerShell, in the project folder:

   ```powershell
   cd "$env:USERPROFILE\Desktop\floating island"
   git init
   git add .
   git commit -m "Initial commit"
   git branch -M main
   git remote add origin https://github.com/<your-user>/<your-repo>.git
   git push -u origin main
   ```

   Replace `<your-user>` and `<your-repo>`. If `git` isn't installed, get it from <https://git-scm.com>.
3. On GitHub, open the **Actions** tab. Wait for the build to finish (green tick, or a red cross if it failed).
4. If it failed, click the run, then the failed step, and copy the red error text to Kiro.
5. If it passed, scroll down to **Artifacts** and download the APK zip. Unzip it to get `app-release.apk`.
6. Copy the APK to your phone (USB cable, Google Drive, or email it to yourself) and open it on the phone to install. Android will ask you to allow installs from that app (Files, Drive or Gmail). Allow it.

> If you installed this way, read the "Restricted settings" note in Part 3 before you grant permissions.

---

## Part 2: connect your phone (Path A only)

### Step 1. Turn on Developer options

1. On the phone, open **Settings > About phone**.
2. Tap **Build number** seven times. On Xiaomi/POCO, tap **MIUI version** or **OS version**. On Samsung, the path is **About phone > Software information > Build number**.
3. Enter your PIN if asked. You'll see "You are now a developer".

### Step 2. Turn on USB debugging

1. Open **Settings > System > Developer options** (on Samsung and Xiaomi it is near the bottom of the main Settings list).
2. Turn on **USB debugging**.
3. Xiaomi/POCO only: also turn on **Install via USB** and **USB debugging (Security settings)**. This needs a Mi account.

### Step 3. Connect and authorise

1. Plug the phone into the laptop with a USB cable that carries data (some charge-only cables don't).
2. On the phone, tap **Allow** in the "Allow USB debugging?" dialog. Tick **Always allow from this computer**.
3. In PowerShell:

   ```powershell
   adb devices
   ```

   You should see a line ending in `device`. `unauthorized` means you still need to accept the dialog on the phone. An empty list means try another cable or USB port.

### Step 4. Install the app

From Android Studio, pick your phone in the device dropdown at the top and click the green **Run** (▶) button. Or from PowerShell:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`-r` replaces an older copy, keeping its settings. To start fresh, uninstall first:

```powershell
adb uninstall com.floatingisland
```

### Optional: wireless debugging (Android 11 and later)

The phone counts as charging while it's on the USB cable, which gets in the way of the charging tests. You can connect over Wi-Fi instead (the laptop and phone must be on the same network):

1. **Developer options > Wireless debugging**, turn it on, then tap **Pair device with pairing code**.
2. In PowerShell, using the IP, ports and code the phone shows:

   ```powershell
   adb pair 192.168.1.23:37000     # the pairing port, then type the 6-digit code
   adb connect 192.168.1.23:41000  # the port shown on the main Wireless debugging screen
   adb devices
   ```

3. Unplug the cable.

---

## Part 3: first run and permissions

1. Open **Floating Island** from the app drawer.
2. The onboarding walks you through each permission. Grant these:
   - **Display over other apps** (required, draws the island).
   - **Notification access** (required for notification, media, timer, call and navigation cards).
   - **Notifications** (Android 13 and later, for the small "Floating Island is running" notification).
   - **Battery optimisation exemption** (recommended, keeps the island alive in the background).
   - **Accessibility** (optional, only needed for the screenshot gesture, showing the island on the lock screen, and hiding an activity while its app is open, for example the Spotify card while Spotify is open). Without it those two switches show as unavailable on the Integrations screen.
3. On the Home screen, turn on the master toggle. The island should appear around your camera cutout.

### Restricted settings (Android 13 and later)

If you installed the APK by opening the file on the phone (Path B), Android may grey out **Notification access** and **Accessibility** with a "Restricted setting" message. To unlock them:

1. **Settings > Apps > Floating Island**.
2. Tap the **⋮** menu in the top right and choose **Allow restricted settings**. Confirm with your PIN.
3. Go back to the app and grant the permission again.

Apps installed with `adb install` (Path A) usually aren't affected.

### Granting permissions with adb (shortcut)

If you can't find a setting on your phone, these commands grant the two main permissions directly:

```powershell
# Display over other apps
adb shell appops set com.floatingisland SYSTEM_ALERT_WINDOW allow

# Notification access
adb shell cmd notification allow_listener com.floatingisland/com.floatingisland.IslandNotificationListener
```

### Phone maker settings

Samsung, Xiaomi/POCO, OnePlus and Huawei phones may kill background apps. The Home screen shows instructions for your phone. The usual fixes are:

- **Samsung:** Settings > Battery > Background usage limits, then add Floating Island to **Never sleeping apps**.
- **Xiaomi/POCO:** App info > **Autostart** on, and Battery saver set to **No restrictions**.
- **OnePlus:** App info > Battery > **Allow background activity**.

---

## Part 4: what to test

Work through these and note what goes wrong. The full checklist for a release is in [device-test-checklist.md](device-test-checklist.md).

| Feature | How to trigger it | adb shortcut |
| --- | --- | --- |
| Notification card | Settings > Notifications > **Send test**, or get a message from an app in your allow list | |
| Media card | Play music in Spotify, YouTube Music or similar | |
| Charging card | Plug in or unplug a charger | `adb shell dumpsys battery unplug`, then `adb shell dumpsys battery set ac 1`. Undo with `adb shell dumpsys battery reset` |
| Battery level | Charging card shows the level | `adb shell dumpsys battery set level 42` |
| Timer card | Start a timer in the Clock app | |
| Recording card | Start a voice recorder app | |
| Call card | Ask someone to call you | |
| Navigation card | Start directions in Google Maps | |
| System events | Toggle Wi-Fi, Bluetooth, airplane mode or Do Not Disturb | `adb shell cmd connectivity airplane-mode enable` / `disable` |
| Previews | Settings > Integrations > preview button next to each card | |
| Gestures | Tap, long-press and swipe on the island | |
| Quick controls | Long-press the island (the default gesture) | |
| Lock screen | Press the power button, then wake the phone | `adb shell input keyevent 26` |
| Fullscreen | Play a YouTube video fullscreen. The island should hide | |
| Reboot recovery | Restart the phone. The island should come back without opening the app | `adb reboot` |
| Appearance | Settings > Appearance, change size and position with the slider and the minus and plus buttons (hold a button to repeat). Rotate the phone. Colours are automatic | |
| Lock screen (helper on) | Turn on the Accessibility helper, then **Integrations > Show on lock screen**. Lock the phone. A lock glyph shows in the pill, or the current activity. Repeat with the helper off: the switch is unavailable and nothing shows | `adb shell input keyevent 26` |
| Unlock animation | **Integrations > Unlock animation** on. Lock, wake and unlock the phone. A short animation plays once | |
| Charging power | Plug in different chargers (slow USB, standard, fast, wireless). Expand the card and compare the speed label, watts and volts | Wireless debugging helps, because the USB cable counts as a charger. Fake values: `adb shell dumpsys battery set ac 1` |
| Media artwork and accent | Play a song in Spotify. The card shows the artwork and takes its colour from it. Skip to a song with different art | |
| Seek scrubbing | Expand the media card. Drag the seek bar, release, and check that Spotify jumps to that point | |
| Activity stack | Play music, then plug in a charger. Two activities show (pill and bubble). Tap to expand both. Unplug to see one card animate out | |
| Hide while app is open | Helper on, **Integrations > Hide while the app is open** on. Play music, then open Spotify. The card hides. Leave Spotify and it returns | |

---

## Part 5: when something goes wrong

### Get the crash log

If the app closes by itself, run this right after the crash and send the output to Kiro:

```powershell
adb logcat -d -b crash
```

To watch the app's log live while you reproduce a problem (Ctrl+C to stop):

```powershell
adb logcat --pid=$(adb shell pidof com.floatingisland)
```

The app is running only if `adb shell pidof com.floatingisland` prints a number. The app doesn't write notification content to the log, so these logs are safe to share.

### Common problems

| Problem | Fix |
| --- | --- |
| `adb` is not recognised | Run the `$env:Path += ...` line from Part 1, Step 3 again in this window |
| `adb devices` is empty | Try another cable or USB port, and check USB debugging is on |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | A copy signed with a different key is installed. Run `adb uninstall com.floatingisland`, then install again |
| `INSTALL_FAILED_USER_RESTRICTED` (Xiaomi) | Turn on **Install via USB** in Developer options |
| Master toggle is greyed out | Grant **Display over other apps** |
| No notification cards | Check Notification access is on, and that the sending app is in the allow list on the Notifications screen |
| Island disappears after a while | Apply the phone maker settings from Part 3 |
| Gradle sync or build fails | Copy the first red error and send it to Kiro |

### Useful commands

```powershell
adb devices                                   # list connected phones
adb install -r app\build\outputs\apk\debug\app-debug.apk   # install or update
adb uninstall com.floatingisland              # remove the app and its settings
adb shell am force-stop com.floatingisland    # stop the app
adb shell monkey -p com.floatingisland 1      # open the app
adb shell dumpsys battery reset               # undo fake battery states
adb shell screencap -p /sdcard/island.png     # take a screenshot on the phone
adb pull /sdcard/island.png                   # copy it to the laptop
```
