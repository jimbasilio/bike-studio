# Technical details

## Compatibility & Tested Hardware

- **Verified on hardware:** Peloton **Bike+** (`PLTN-TTR01`, 23.8" 1080p, Android 9-11).
- **Supported by build (`minSdk 24` / Android 7.0+):** Peloton **Bike Gen 2** (`PLTN-RB1V1`, 21.5" 1080p), **Bike Gen 3** (`PLTN-RB1VQ`, 21.5" 1080p), and newer **Bike+** tablets (`g700` / Android 13). All Peloton Bike and Bike+ tablets share a 1920×1080 landscape layout, so the UI scales across both screen sizes. Other Android 7+ landscape bike tablets are supported by build, though non-16:9 aspect ratios are untested.
- **Companion app minimum Android versions:** **Grupetto** requires Android 5+ (`minSdk 21`), **OpenPelo** supports Android 7+, **AfferFree** requires Android 8+ (`minSdk 26`), **Obtainium** requires Android 8+ (`minSdk 26`), and **OpenRide** requires Android 10+ (`minSdk 29`).
- **Have a Gen 2, Gen 3, Android 7-8, or Android 13 tablet?** If you try Bike Studio on one of those models, please [open a quick GitHub Issue](https://github.com/jimbasilio/bike-studio/issues) with your tablet model and Android version (shown by `./scripts/bikestudio-ctl doctor`) so we can expand the verified hardware list.

## Broadcast Protocols & Sensor Architecture

- **Grupetto** broadcasts the bike's power, cadence and speed to Zwift, Garmin, Wahoo and compatible smartwatches over Bluetooth (FTMS and power meter), DirCon over Wi-Fi, and ANT+ on tablets that support it. On Bike+, it also accepts resistance and target-power commands from apps such as Zwift.
- **AfferFree** provides an open-source USB bike sensor driver for newer firmware or multi-app sensor sharing on Android 8+.
- Bike Studio's read-only Setup Check and `./scripts/bikestudio-ctl doctor` inspect `/data` free space, default `HOME` activity, Peloton package state, and installed companion apps without modifying device state.

## Security, Signing & Permissions

- Pure Kotlin + native Android Views with no analytics, no telemetry, and no third-party SDKs.
- Permissions: `INTERNET` + `REQUEST_INSTALL_PACKAGES` for official GitHub release checks and user-approved APK installs; `QUERY_ALL_PACKAGES` to list your apps; `POST_NOTIFICATIONS` for update notices; and an optional notification-listener service, used only to read media sessions for the Music controls (it never reads your notifications).
- Checks the downloaded package name and GitHub's SHA-256 digest when one is published, and compares signing certificates with the installed app when Android provides them. Android itself refuses any update signed with a different key.

## Building from Source

Requires JDK 17 and the Android SDK (`compileSdk 34`, `minSdk 24`):

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./scripts/bikestudio-ctl [-s <serial>] install app/build/outputs/apk/debug/app-debug.apk
```

**Developers only.** A debug build is signed with a different key from the official releases, so that copy can't take updates from **Updates**, and switching it back to a release means uninstalling it (restore Peloton's Home first). Never put one on a rider's bike.
