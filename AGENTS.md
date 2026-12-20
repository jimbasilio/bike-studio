# AGENTS.md — AI Agent Setup & Support Playbook

This guide lets an AI agent (Claude Code, Antigravity, Codex, Cursor, etc.) safely set up, verify, troubleshoot, or revert a non-rooted Peloton Bike or Bike+ for a non-technical rider.

## Core Safety Rules
- **Never root** the tablet and **never run `pm uninstall`** on stock Peloton packages. Always use `pm disable-user --user 0` (100% reversible on-device or via `pm enable`).
- **Always use `adb install -r`** for installs/upgrades so existing app data is preserved.
- **Never disable `com.peloton.activity`** until you have verified that Bike Studio is installed AND set as the active default `HOME` launcher (`scripts/bikestudio-ctl protect` enforces this safety gate automatically).
- **Never assume Wi-Fi ADB is already enabled** — start over USB unless the user confirms TCP/IP ADB (`<BIKE_IP>:5555`).

---

## Step-by-Step Setup Playbook

### 1. Verify ADB & Connection
First check that `adb` is installed (`command -v adb`). If it is missing, offer to install `android-platform-tools` for the user's OS (`brew install android-platform-tools` on macOS, `winget install Google.PlatformTools` on Windows, or `sudo apt install adb` on Ubuntu/Debian) before proceeding.

Run `adb devices`.
- If no device appears or it says `unauthorized`, walk the user through:
  1. On the bike: **Settings → Device Settings → System → About Tablet** → tap **Build Number** 7 times.
  2. **System → Developer Options** → enable **USB Debugging**.
  3. Plug in USB cable and tap **Allow** (with *Always allow*) on the bike screen.
- If multiple devices exist, pass `-s <serial>` to all commands below.

### 2. Inspect Current Bike State (Read-Only)
```bash
./scripts/bikestudio-ctl [-s <serial>] --json doctor
```
Check `model`, `android_api` (Bike Gen 2/3 & Bike+ span API 24–33 / Android 7–13), `data_free_mb`, `default_home`, `guard_state`, `openride_installed`, `grupetto_installed`, and `afferfree_installed`. Keep at least ~400 MB free on `/data` (Peloton tablets have a small ~4 GB `/data` partition) — advise the user before installing multiple large commercial streaming APKs. Note companion app floors: **OpenRide** requires API 29+ (Android 10+) and **AfferFree** requires API 26+ (Android 8+); on Android 7–9 tablets, skip incompatible companion apps and focus on **Bike Studio** + **Grupetto** + streaming apps.

### 3. Ask the User What They Want Installed
Before downloading or installing third-party APKs, confirm with the user:
1. **Ride apps & sensor driver:**
   - **OpenRide** (recommended for free coached classes): latest release APK from `https://github.com/digitalducktape/OpenRide/releases`
   - **Grupetto** (recommended for floating HUD over Netflix/YouTube + Bluetooth/ANT+ broadcast to watches/Zwift): latest release APK from `https://github.com/doudar/grupetto/releases`
   - **AfferFree** (open-source USB / SensorData bike sensor driver for newer firmware): latest release APK (`AfferFree-*.apk`, e.g. `AfferFree-0.3.0-test-key.apk`) from `https://github.com/doudar/AfferFree/releases` (also installable directly on the bike from Bike Studio's **Updates** screen)
2. **Optional streaming & music apps:** Netflix is often already pre-installed by Peloton (do not reinstall it); **SmartTube**, **Prime Video**, and **Spotify** work well without Google Play Services (official Google apps like YouTube Music require Play Services and won't sign in natively). Only install official/user-requested APKs; never guess sketchy APK mirrors.
3. **Home shelf layout:** Bike Studio defaults to a clean 3-app shelf (Grupetto, Netflix, SmartTube) alongside OpenRide and All Apps; the user can swap tiles or switch to a 5-app grid anytime right on the bike via **Customize**.

### 4. Build (or Download) & Install Bike Studio
If building from source (requires JDK 17 + Android SDK):
```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
./scripts/bikestudio-ctl [-s <serial>] install app/build/outputs/apk/debug/app-debug.apk
```
Install OpenRide, Grupetto, and AfferFree APKs with `adb [-s <serial>] install -r <apk>` (or let the user install them directly from Bike Studio's **Updates** screen once Bike Studio is running).

### 5. Set Bike Studio as Default Home
You can set default Home directly on Android 10+ (or guide the user via Home Settings):
```bash
adb [-s <serial>] shell cmd package set-home-activity io.github.jimbasilio.bikestudio/.StudioActivity
```
If `set-home-activity` is rejected on an older firmware, open Android Home Settings on the bike (`adb shell am start -a android.settings.HOME_SETTINGS`) and ask the user to tap **Bike Studio → Always**.

Verify with `--json doctor` that `"default_home"` starts with `io.github.jimbasilio.bikestudio/`.

### 6. Disable the Peloton Sign-In Prompt & Netflix Floating Mini-Window
On stock firmware, `com.peloton.activity` listens for idle screen-off events (~30 min) and launches the Peloton sign-in screen behind the sleeping display. Also, if Netflix (`com.netflix.mediaclient`) is already present on the bike (Peloton ships it on newer firmware — do not uninstall or reinstall it), Android's Picture-in-Picture mini-window can float over Bike Studio and Grupetto when pressing Home. Once Bike Studio is confirmed as default Home:
```bash
./scripts/bikestudio-ctl [-s <serial>] protect
```
`protect` handles both cleanly (and skips Netflix if it isn't installed). You can also toggle Netflix Picture-in-Picture independently via `./scripts/bikestudio-ctl netflix-pip off|on|status`. Re-run `./scripts/bikestudio-ctl [-s <serial>] --json doctor` and verify `"guard_state": "protected"` (and `"netflix_pip_disabled": true` if Netflix is present).

### 7. Post-Setup Orientation for the User
Tell the user clearly:
- Press the Home button to confirm Bike Studio opens with a green **Bike Status** pill at the top.
- If they installed both OpenRide and Grupetto, advise turning off OpenRide's floating stats inside OpenRide Settings so they don't see duplicate metrics.
- Mention that future updates (and 1-tap installs for missing core apps) for OpenRide, Grupetto, AfferFree, and Bike Studio can be managed right from the bike via the **Updates** button (after a one-time "Allow from this source" toggle in Android Settings), and that if both OpenRide Standard and Beta are installed, they can switch which one **Take a Class** launches right inside **Updates**.
- Remind them they can switch back to the original Peloton Home screen anytime right on the bike (**Bike Status → Restore Original Peloton Home**) or via `./scripts/bikestudio-ctl restore`.

---

## Rollback / Return to Stock
```bash
./scripts/bikestudio-ctl [-s <serial>] restore
```
This re-enables `com.peloton.activity` and `com.onepeloton.systempluginui` and opens Android's Home Screen picker so the user can choose **Peloton → Always**.

## Development Checks
Before committing changes to this repo:
1. Run unit tests and a debug build:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug
   ```
2. If any UI or user-facing flow changed, recapture README screenshots on a connected bike (`./scripts/capture-screenshots [-s <serial>]`) and sweep `README.md` + `AGENTS.md` so UI labels, commands, and onboarding notes stay accurate.
