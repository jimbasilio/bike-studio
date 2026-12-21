# Bike Studio

A purpose-built Android home screen for Peloton Bike and Bike+ tablets (Android 7+, 21.5"–23.8" landscape touchscreen).

![Bike Studio Home screen on Peloton Bike+](docs/images/home.png)

When using a Peloton tablet with third-party riding apps, standard Android launchers like Lawnchair or Nova are designed for handheld phones rather than a 22-inch landscape screen, and the stock Peloton activation screen can reappear after the tablet sleeps.

**Bike Studio** provides a clean, dedicated home screen tailored for the bike's display:
- **Reversible, non-root setup:** no rooting, no permanent changes, and no factory reset needed to go back. You can return to stock Peloton right on the bike in two steps.
- **Built around open-source riding apps:** launches [OpenRide](https://github.com/digitalducktape/OpenRide) for coached classes, ride history, and a floating metrics card over other apps, and pairs cleanly with [Grupetto](https://github.com/doudar/grupetto) for live overlay metrics and Bluetooth FTMS / ANT+ / DirCon broadcast (Zwift, Garmin, Wahoo, smartwatches).
- **Adaptive Home & Primary Hero:** automatically discovers installed streaming, music, and training apps (including Android TV apps), adapts the left Hero card automatically (`OpenRide` → `Grupetto` → your ride app, or pin any app via **Customize → Change primary app**), and starts with a clean 2×2 grid (3 favorite apps + All Apps) that expands up to 5 favorites using the in-place **Customize** grid editor.
- **Bike Status, Setup Check & Restore Peloton:** checks whether Bike Studio is the default Home screen, runs read-only **Setup Check** diagnostics (sensor driver overlap, Android version compatibility, `/data` storage headroom) with **Ride Setup** quick guides, and includes a guided two-step flow to restore the original Peloton Home screen anytime.
- **In-app Updates, Installs & Changelogs:** checks official GitHub Releases for core ride apps (**OpenRide**, **Grupetto**, **AfferFree**, and **Bike Studio**), verifies APK signing certificates before installing updates, shows combined release notes across every version you're behind, and lets you install or update core apps right from the bike with no computer needed after initial setup.

<details>
<summary>More screenshots (All Apps, App Updates, Bike Status &amp; Customize Home)</summary>

![Compact 6-column All Apps grid](docs/images/all-apps.png)

![App Updates with GitHub Releases and changelogs](docs/images/updates.png)

![Bike Status with storage headroom and Restore Peloton](docs/images/bike-status.png)

![In-place WYSIWYG Customize Home](docs/images/customize.png)

</details>

---

## What You'll Want Installed

You only need a **USB cable** (USB-C for Bike+, Micro-USB for Gen 2 Bike) and a laptop for a one-time ~5-minute setup.

| App | What it does | Link |
|---|---|---|
| **Bike Studio** *(this repo)* | The landscape home screen, app shelf, Bike Status, in-app updates, and Restore Peloton wizard | [Latest Release](https://github.com/jimbasilio/bike-studio/releases/latest) |
| **OpenRide** | Free coached cycling classes (YouTube), ride tracking/history, and a floating metrics card while watching other apps | [digitalducktape/OpenRide](https://github.com/digitalducktape/OpenRide) |
| **Grupetto** *(recommended)* | Live floating metrics bar over any app + Bluetooth FTMS / ANT+ / DirCon broadcast for Zwift, bike computers, or smartwatches | [doudar/grupetto](https://github.com/doudar/grupetto) |
| **AfferFree** *(sensor driver)* | Open-source USB bike sensor driver so OpenRide and Grupetto can read cadence, resistance, and power directly on newer firmware | [doudar/AfferFree](https://github.com/doudar/AfferFree) |
| **OpenPelo** *(optional)* | Point-and-click desktop installer for Mac/Windows if you don't want to touch a terminal | [doudar/Openpelo](https://github.com/doudar/Openpelo) |

Plus everyday streaming and music apps while riding — **Netflix** (often already on the bike), **SmartTube** (ad-free YouTube), **Prime Video**, **Spotify**, Disney+, Firefox, etc. — Bike Studio picks them up automatically as soon as they're installed.

### Compatibility & Tested Hardware

- **Verified on hardware:** Peloton **Bike+** (`PLTN-TTR01`, 23.8" 1080p, Android 9–11).
- **Supported by build (`minSdk 24` / Android 7.0+):** Peloton **Bike Gen 2** (`PLTN-RB1V1`, 21.5" 1080p), **Bike Gen 3** (`PLTN-RB1VQ`, 21.5" 1080p), and newer **Bike+** tablets (`g700` / Android 13). All Bike and Bike+ tablets share the same 1920×1080 landscape layout, so the UI scales to both screen sizes.
- **Note on companion apps on older tablets:** **Grupetto** (`Android 5+`) and **OpenPelo** (`Android 7+`) support older Gen 2 tablets, while **OpenRide** currently requires **Android 10+** (`minSdk 29`) and **AfferFree** requires **Android 8+** (`minSdk 26`).
- **Have a Gen 2, Gen 3, Android 7–8, or Android 13 tablet?** If you try Bike Studio on one of those models, please [open a quick GitHub Issue](https://github.com/jimbasilio/bike-studio/issues) with your tablet model and Android version (shown by `./scripts/bikestudio-ctl doctor`) so we can expand the verified hardware list.

---

## Step 0: One-Time Prep on Your Bike (2 minutes)

Every setup method below starts with turning on Android's built-in USB Debugging (a standard Android developer setting, not rooting):

1. On your Peloton screen, open **Settings → Device Settings → System → About Tablet**.
2. Tap **Build Number** 7 times until it says *"You are now a developer."*
3. Go back one screen to **System → Developer Options** and turn on **USB Debugging**.
4. Connect your laptop to the tablet's USB port (see hardware notes below). When the bike pops up **"Allow USB debugging?"**, check *Always allow from this computer* and tap **Allow**.

### Finding the USB Port (Cable Tips)
- **Peloton Bike+ (USB-C):** Swivel the touchscreen around so you can see the back. There is **no cover panel to remove** — the 3-port oval sits right out in the open underneath the swivel arm, just above the red **PELOTON** tab:
  - **Leave the middle USB-C cable plugged in** (that's the bike's power & sensor connection).
  - Plug your laptop into the **open bottom USB-C port** using a **slim-housing USB-C data cable** (the oval opening is recessed, so thick molded/rugged plugs may not seat fully).
  - Avoid charge-only cables — if `adb devices` shows nothing, try a different data cable first.

![Peloton Bike+ rear USB-C port location and cable connection](docs/images/bike-plus-usbc.jpg)

- **Peloton Bike (Gen 2 / Gen 3, Micro-USB):** The Micro-USB port is on the rear of the touchscreen. Make sure you use a **data-capable** Micro-USB cable (many cheap Micro-USB cords are charge-only).
- *(Optional: once connected over USB, you can switch to Wi-Fi ADB with `adb tcpip 5555`.)*

---

## Getting Set Up (Pick the Path That Fits You)

### Option A: Guided Setup with Your AI Assistant (Easiest — 5-Minute Conversation)

Plug your laptop into the bike and let your local AI assistant run the built-in **[AGENTS.md](AGENTS.md) Day-0 Setup Wizard**. It inspects your tablet's model, Android version, and free storage with `scripts/bikestudio-ctl --json doctor`, asks you 3–4 plain-English questions about how you like to ride and what you watch or listen to, recommends only apps compatible with *your* bike, and waits for your approval before changing anything. Not sure what to pick? Just say **"Give me the standard setup."**

Paste this into your local AI assistant (**Gemini CLI**, **Claude Code**, **OpenAI Codex CLI**, **Antigravity**, or **Cursor**):

> Clone `https://github.com/jimbasilio/bike-studio` and run the Day-0 setup interview in `AGENTS.md` for my Peloton. Inspect my bike first, recommend a compatible setup, and wait for my approval before making changes.

> **Note:** Web-only chat (`chatgpt.com`, `claude.ai`, `gemini.google.com`) can't talk to a USB cable directly — you need a local CLI or IDE assistant.

<details>
<summary>Quick start for local AI assistants (Gemini CLI, Claude Code, Codex, Antigravity/Cursor)</summary>

- **Gemini CLI** *(free tier available with a personal Google account — rate limits/quotas vary, YMMV)*: install Node.js, run `npx @google/gemini-cli`, and sign in with Google.
- **Claude Code** *(paid Claude plan or API key)*: run `claude`.
- **OpenAI Codex CLI** *(paid ChatGPT plan or API key)*: run `codex`.
- **Antigravity / Cursor**: open a workspace and paste the prompt directly.

</details>

### Option B: Point-and-Click with OpenPelo (No Terminal)

1. Download and run [OpenPelo](https://github.com/doudar/Openpelo) on your Mac or Windows PC.
2. Use OpenPelo to install **OpenRide**, **Grupetto**, **AfferFree** (if needed for your firmware), and the **Bike Studio** APK.
3. On the bike, press **Home** (or open **Settings → Apps → Default apps → Home app**) and select **Bike Studio → Always**.
4. *(Optional)* To keep Bike Studio active across sleep/wake without the Peloton activation prompt reappearing, run one command from your computer:
   ```bash
   ./scripts/bikestudio-ctl protect
   ```

### Option C: Manual 4-Command Setup (Terminal / ADB)

Make sure `adb` (`android-platform-tools`) is installed and `adb devices` shows your bike as `device`:

```bash
# 1. Inspect the bike (read-only)
./scripts/bikestudio-ctl doctor

# 2. Install the latest signed Bike Studio APK from Releases (or build from source)
#    Once Bike Studio is installed, you can install OpenRide, Grupetto, and AfferFree right from App Updates on the bike.
./scripts/bikestudio-ctl install bike-studio-v0.9.8.apk

# 3. On the bike screen: set Bike Studio as Default Home (Settings -> Default apps -> Home app)

# 4. Disable the Peloton activation prompt across sleep/wake (refuses to run until Home is verified)
./scripts/bikestudio-ctl protect
```

---

## How OpenRide and Grupetto Fit Together

First-time users often wonder why there are two cycling apps:

- **OpenRide** is where you browse and take free coached classes. It can also show its own built-in stats.
- **Grupetto** runs a richer floating stats bar over *any* app (Netflix, YouTube, OpenRide, etc.) and broadcasts your bike's power/cadence over Bluetooth & ANT+ so watches, bike computers, or Zwift can read your ride.

*(Tip: if you use both, turn off OpenRide's floating stats inside OpenRide Settings so you don't see two sets of numbers at once. If you also have OpenRide Beta installed alongside Standard, you can pick which version **Take a Class** launches right inside **Updates**.)*

### Streaming & Music Apps on Your Bike (Netflix, Spotify, YouTube Music, SmartTube)

Bike Studio’s built-in **Updates** handles your core riding apps (**OpenRide**, **Grupetto**, **AfferFree**, and **Bike Studio**). For everyday streaming and music apps, Peloton tablets don’t ship with Google Play Services — here is the cleanest way to install and keep them updated:

| What you want | How to get & update it | Notes |
|---|---|---|
| **Netflix** | Often pre-installed on Peloton firmware (or via **Aurora Store**) | Bike Studio picks it up automatically; see the mini-window tip below |
| **Spotify, Apple Music, Pandora, SiriusXM** | **Aurora Store** (official F-Droid / AuroraOSS release, or via OpenPelo) | No Google Play Services needed; OpenRide’s built-in MiniPlayer discovers & controls them automatically |
| **Prime Video, Disney+, Max, Audible** | **Aurora Store** | Standard Android apps, no Google Play Services needed |
| **YouTube (TV layout)** | **SmartTube** (official GitHub Releases, OpenPelo, or **Obtainium**) | Purpose-built for big landscape screens |
| **YouTube Music** | **Metrolist** (`Metrolist-foss.apk` via GitHub Releases, **Obtainium**, or **Droid-ify** / IzzyOnDroid) — or `music.youtube.com` in **Firefox** | Official Google YT Music requires Google Play Services and won’t sign in natively. Metrolist integrates natively with OpenRide’s MiniPlayer *(finish its setup wizard once; same third-party YouTube client caveat as SmartTube)* |

Once **Aurora Store**, **Obtainium**, or **Droid-ify / F-Droid** is installed, Bike Studio’s **`+ Get Apps`** button (in **All Apps**) and **`More Apps ↗`** button (in **Updates**) open it in one tap — no computer needed after initial setup.

**Netflix mini-window tip:** When you press Home while watching Netflix, Android normally shrinks Netflix into a small floating video window over Bike Studio and your stats bar. Running `./scripts/bikestudio-ctl protect` turns that mini-window off automatically, or you can toggle it anytime:

```bash
./scripts/bikestudio-ctl netflix-pip off   # keep Home clean when leaving Netflix
./scripts/bikestudio-ctl netflix-pip on    # re-enable Netflix mini-window
```

> **Storage tip:** Peloton Bike and Bike+ tablets have a modest `/data` partition (~4 GB usable app space, much of it used by pre-installed system software). The core **Bike Studio + OpenRide + Grupetto + SmartTube** stack uses ~130 MB, leaving plenty of room for Netflix, Prime Video, and Spotify/Metrolist — just keep **Smart Downloads / Offline Downloads** turned off in those apps and aim to keep at least ~400 MB free for smooth updates. Bike Studio monitors free space automatically in **Bike Status** (tap the Storage card to jump straight to Android's Storage breakdown) and alerts you in the top bar if storage gets low.

---

## Restoring Original Peloton Home (Anytime)

Nothing here roots the tablet or deletes Peloton's software.

- **Right on the bike (no computer needed):** Open **Bike Status** in the top bar and scroll to **Restore Original Peloton Home**. Step 1 opens Peloton's App Info screen where you tap **Enable**; Step 2 opens Android's Home picker where you pick **Peloton → Always**.
- **From a computer (1 command):**
  ```bash
  ./scripts/bikestudio-ctl restore
  ```

> **Note on Peloton updates:** Occasionally a Peloton system update can re-enable Peloton's sign-in screen or reset your Home app. Bike Studio checks live status on every resume — if anything changes, the top **Bike Status** pill immediately turns yellow/red (**Review setup** / **Finish setup**) and tells you what changed.

---

## Building from Source

Requires JDK 17 and the Android SDK (`compileSdk 34`, `minSdk 24`). Pure Kotlin + native Android Views — no analytics, no third-party SDKs, ~2.5 MB APK (uses `INTERNET` and `REQUEST_INSTALL_PACKAGES` strictly for GitHub Release checks and user-approved APK updates).

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## Disclaimer

Bike Studio is an independent, non-commercial open-source project and is **not affiliated with, authorized, or endorsed by Peloton Interactive, Inc.** "Peloton" and "Peloton Bike" are trademarks of their owner, used here only to describe the hardware this app runs on.

This software is provided **as-is, without warranty, and at your own risk** (see [LICENSE](LICENSE)). While setup uses standard non-root Android settings and is designed to be reversible, future firmware updates may change system behavior. Please do not contact Peloton Support for help with Bike Studio or other sideloaded apps.

## License

MIT — see [LICENSE](LICENSE).
