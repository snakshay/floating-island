# Design decisions and clean-room log

## Clean-room statement

Floating Island is built from its written requirements only. No source code, icons, images, text or names were copied from Expressive Island or the referenced GitHub project. Contributors must not consult or paste code from those projects.

## Original assets

- Launcher icon (adaptive, with monochrome layer) and animated indicators (playback bars, charging fill, recording pulse) are original vector drawables created for this project.
- Standard UI glyphs come from Material Symbols Rounded (Apache-2.0), imported one vector XML file at a time. The `material-icons-core` and `material-icons-extended` libraries are not used.
- Animations use Compose animation APIs and vector graphics. No Lottie, video or GIF files.
- No font files are bundled. The system default font family is used.

## Decision log

| Date | Decision | Reason |
| --- | --- | --- |
| | Logic lives in a pure Kotlin `:core` module | Unit tests run on the JVM without a device; state machine, router and filters stay free of Android types. |
| | No INTERNET or ACCESS_NETWORK_STATE permission, enforced by `checkNoInternet` | Offline operation and privacy guarantee. |
| | Notification content kept in memory only, no logging | Privacy requirement. |
| | `allowBackup=false` with empty backup and transfer rules | Settings never leave the device. |
| | Accessibility service is optional and off by default, with prominent disclosure | Needed only for screenshot and foreground-app detection. |
| | R8 full mode and resource shrinking, 6 MB size limit via `checkApkSize` | Minimal bundle size. |
| | Privacy policy kept in `docs/privacy-policy.md` and bundled in the app | The About screen must show the full text. |

Add new entries below as decisions are made. Include the date and the reason.

## Icons and launcher icon (task 8.2)

- UI icons in `app/src/main/res/drawable/ic_*.xml` (54 files, about 54 KB total) were downloaded unmodified from the `google/material-design-icons` repository, `symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml` (weight 400, outline, Apache-2.0). The only edit is removal of the `android:tint="?attr/colorControlNormal"` attribute, so the icons load in Compose `painterResource` and are tinted by the caller. The source files lack the final `>` of `</vector>`; it was added.
- Launcher icon layers (`ic_launcher_background`, `ic_launcher_foreground`, `ic_launcher_monochrome` in `drawable/`) are original paths authored for this project: a dark pill (the island) with two dots and three playback bars on a blue background. `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` reference them and include a `<monochrome>` layer (Requirement 27.4, 27.9).

## Filled icon variants (task 23.1)
- 21 filled icons (ic_<name>_fill.xml in pp/src/main/res/drawable/) for play_arrow, pause, skip_next, skip_previous, music_note, bolt, call, call_end, notifications, timer, download, upload, navigation, mic, wifi, bluetooth, airplanemode_active, do_not_disturb_on, vpn_key, usb and lock. They were downloaded unmodified from the google/material-design-icons repository, symbols/android/<name>/materialsymbolsrounded/<name>_wght500fill1_24px.xml (Material Symbols Rounded, FILL=1, weight 500, Apache-2.0). All downloads succeeded, so no paths were authored by hand. The only edit is removal of the ndroid:tint attribute so callers tint the icons (Requirements 36.1, 27.1).
