# Bike Studio

A dedicated, big-screen Android home screen for Peloton Bike and Bike+ tablets, built for free riding classes, live cycling stats, and streaming apps.

![Bike Studio Home screen on Peloton Bike+](docs/images/home.png)

> ### Is this for me?
>
> **For Peloton Bike and Bike+ owners:** Bike Studio is designed for riders who are no longer using a Peloton All-Access membership and want to ride with free or third-party cycling, streaming, and music apps instead.
>
> - **Billing is separate:** Installing Bike Studio does not cancel or change your Peloton membership. Manage your subscription directly with Peloton.
> - **Peloton's own classes:** If you turn on optional sleep/wake protection, Peloton's sign-in screen and built-in class screens are turned off rather than deleted, so you will not use Peloton's own classes until you **Restore Peloton Home**.
> - **100% reversible:** No rooting, no permanent changes, and no factory reset needed to switch back. You can **Restore Peloton Home** right on the bike anytime.
> - **Selling your bike later?** Restoring Peloton Home keeps your installed apps, logins, and app data, so sign out of your accounts or factory reset the tablet before selling or giving away the bike.
> - **Other bike tablets:** Bike Studio also runs on other Android 7+ landscape bike tablets (skip the Peloton sleep/wake protection step; non-16:9 screens are untested).

<details>
<summary>More screenshots (All Apps, App Updates, Bike Status, and Customize Home)</summary>

![Compact 6-column All Apps grid](docs/images/all-apps.png)

![App Updates with official releases and release notes](docs/images/updates.png)

![Bike Status with storage headroom and Restore Peloton Home](docs/images/bike-status.png)

![In-place Customize Home editor](docs/images/customize.png)

</details>

---

## What Do You Want to Do?

Pick the riding style that matches how you plan to use your bike:

| Your goal | Recommended setup on the bike | Notes |
|---|---|---|
| **Take free guided classes** | **Bike Studio** + **OpenRide** *(plus **Grupetto** if you also want stats over Netflix/YouTube or watch/Zwift broadcast)* | OpenRide requires Android 10+. |
| **Watch shows with live cycling numbers** | **Bike Studio** + **Grupetto** | Works on Android 7+. Add Netflix, Prime Video, Spotify, or YouTube anytime. |
| **Use your own ride apps (or start simple)** | **Bike Studio** alone | You can install OpenRide or Grupetto later right on the bike from **Updates**. |

### What goes on your bike vs. your computer

You only need a laptop or desktop computer and a **data-capable USB cable** once for initial setup. After that, everyday riding and core ride-app updates happen directly on the bike.

**On your bike:**

| Role | App | What it does | Link |
|---|---|---|---|
| **Required** | **Bike Studio** *(this repo)* | Big-screen home screen, app shelf, Bike Status, on-bike updates for core ride apps, and guided **Restore Peloton Home** | [Latest Release](https://github.com/jimbasilio/bike-studio/releases/latest) |
| **Recommended** | **OpenRide** | Free coached cycling classes, ride history, and built-in music controls (Android 10+) | [digitalducktape/OpenRide](https://github.com/digitalducktape/OpenRide) |
| **Recommended** | **Grupetto** | Live floating cycling numbers over any app, plus broadcast to smartwatches, bike computers, or Zwift (Android 5+) | [doudar/grupetto](https://github.com/doudar/grupetto) |

**On your computer (one time):**
- Choose **one** setup tool: [OpenPelo](https://github.com/doudar/Openpelo) (point-and-click Mac/Windows installer), a **local AI assistant** (using [AGENTS.md](AGENTS.md)), or a **manual terminal** (`adb`).
- Need Netflix, Spotify, Prime Video, or YouTube on the bike? See [Adding Netflix, Spotify & YouTube](#adding-netflix-spotify--youtube) below. Most bikes do not need a separate sensor driver (if your numbers ever go missing, see [Troubleshooting & Storage](#troubleshooting--storage)).

### How OpenRide and Grupetto fit together

First-time riders often ask why there are two cycling apps:

- **OpenRide** is where you browse and take free coached classes. It also includes its own built-in metrics display.
- **Grupetto** runs a floating live stats bar over *any* app (Netflix, YouTube, Prime Video, OpenRide, etc.) and sends your ride metrics to smartwatches, bike computers, or Zwift.

If you install both, turn off OpenRide's floating stats inside OpenRide Settings so two stat bars do not overlap. If you also install OpenRide Beta alongside Standard, you can pick which version **Take a Class** launches inside **Updates**.

---

## Choose Your Setup Path

| Setup path | Best for | What you need | Sleep/wake protection |
|---|---|---|---|
| **1. Point-and-Click with OpenPelo** *(Recommended)* | Non-technical riders who do not want to use a terminal | Mac or Windows PC + USB data cable | Optional (needs a Bash terminal + cloned repo; see below) |
| **2. Guided AI Assistant (`AGENTS.md`)** | Riders who already use a local CLI or IDE AI assistant | Local USB-capable AI assistant + Mac/Linux or Windows (Git Bash/WSL) + USB data cable | Included as an optional guided step |
| **3. Manual Terminal (ADB)** | Technical users who prefer direct command-line control | `adb` (`android-platform-tools`) + USB data cable; Bash (Mac/Linux or Git Bash/WSL on Windows) for `bikestudio-ctl` | Optional (`./scripts/bikestudio-ctl protect`) |

---

## Step 0: Prepare Your Bike (All Setup Paths)

Every setup path starts by turning on Android's built-in USB Debugging (a standard Android developer setting, not rooting):

1. On your Peloton screen, open **Settings → Device Settings → System → About Tablet**.
2. Tap **Build Number** 7 times until it says *"You are now a developer."*
3. Go back one screen to **System → Developer Options** and turn on **USB Debugging**.
4. Connect your computer to the tablet's USB port using the cable tips below. When the bike pops up **"Allow USB debugging?"**, check *Always allow from this computer* and tap **Allow**.

### Finding the USB port (cable tips)

> **Important (Peloton Bike+):** **Leave the middle USB-C cable plugged in.** That middle cable powers the screen and carries the bike's sensor data. Plug your computer into the **open bottom USB-C port** instead.

- **Peloton Bike+ (USB-C):** Swivel the touchscreen around so you can see the back. There is no cover panel to remove. The 3-port oval sits out in the open underneath the swivel arm, just above the red **PELOTON** tab. Use a **slim-housing USB-C data cable** because the oval opening is recessed and thick molded plugs may not seat fully.

![Peloton Bike+ rear USB-C port location and cable connection](docs/images/bike-plus-usbc.jpg)

- **Peloton Bike (Gen 2 / Gen 3, Micro-USB):** The Micro-USB port is on the rear of the touchscreen. Use a **data-capable** Micro-USB cable (many inexpensive cords are charge-only).

### My computer can't find the bike

If OpenPelo or `adb devices` does not see your bike:

1. **Try a different USB cable:** Many USB-C and Micro-USB cords are charge-only and carry no data. On Bike+, also make sure a bulky plug is not stopped by the recessed oval housing.
2. **Check the bike screen for the permission prompt:** Wake the screen and look for **"Allow USB debugging?"**. Tap *Always allow from this computer* and **Allow**.
3. **Confirm USB Debugging is still on:** Open **Settings → Device Settings → System → Developer Options** and toggle **USB Debugging** off and back on.
4. **Try a different USB port on your computer:** Plug directly into the laptop or PC instead of an unpowered USB hub. On Windows, if Device Manager shows an unrecognized Android device, install the standard Google USB / Android ADB driver.

<details>
<summary>Advanced: Optional Wi-Fi ADB after USB setup</summary>

Start over USB first. Once `adb devices` recognizes your bike over USB, you can optionally switch to Wi-Fi ADB on the same local network:

```bash
adb tcpip 5555
adb connect <BIKE_IP>:5555
```

</details>

---

## Install Bike Studio (Pick One Path)

### Path 1: Point-and-Click with OpenPelo (Best for Most Riders)

1. Download and open [OpenPelo](https://github.com/doudar/Openpelo) on your Mac or Windows computer with your bike plugged in.
2. Download the latest Bike Studio APK from [Latest Release](https://github.com/jimbasilio/bike-studio/releases/latest).
3. Use OpenPelo to install **Bike Studio**, plus **OpenRide** (Android 10+) and/or **Grupetto** based on the setup you picked above.
4. Continue to [Make Bike Studio Your Home Screen](#make-bike-studio-your-home-screen) below.

### Path 2: Guided Setup with a Local AI Assistant (`AGENTS.md`)

If you already use a local CLI or IDE AI assistant (**Gemini CLI**, **Claude Code**, **OpenAI Codex CLI**, **Antigravity**, or **Cursor**), it can run the built-in [AGENTS.md](AGENTS.md) Day-0 Setup Wizard. It inspects your bike read-only first, asks 3-4 plain-English questions about how you want to ride and what you watch or listen to, recommends only apps compatible with your tablet, and waits for your approval before making any changes. Not sure what to pick? Just say **"Give me the standard setup."**

Paste this into your local AI assistant:

> Clone `https://github.com/jimbasilio/bike-studio` and run the Day-0 setup interview in `AGENTS.md` for my Peloton. Inspect my bike first, recommend a compatible setup, and wait for my approval before making changes.

> **Note:** Web-only chat (`chatgpt.com`, `claude.ai`, `gemini.google.com`) cannot talk to a USB cable directly. You need a local CLI or IDE assistant, plus a Bash shell (Mac/Linux terminal, or Git Bash/WSL on Windows) for the helper script.

<details>
<summary>Quick start for local AI assistants (Gemini CLI, Claude Code, Codex, Antigravity/Cursor)</summary>

- **Gemini CLI** *(free tier available with a personal Google account; rate limits and quotas vary)*: install Node.js, run `npx @google/gemini-cli`, and sign in with Google.
- **Claude Code** *(paid Claude plan or API key)*: run `claude`.
- **OpenAI Codex CLI** *(paid ChatGPT plan or API key)*: run `codex`.
- **Antigravity / Cursor**: open a workspace and paste the prompt directly.

</details>

### Path 3: Manual Terminal Setup (ADB)

Make sure `adb` (`android-platform-tools`) is installed and `adb devices` shows your bike as `device`. Download the latest Bike Studio APK from [Latest Release](https://github.com/jimbasilio/bike-studio/releases/latest).

On **Mac, Linux, or Windows (Git Bash / WSL)** with this repository cloned:

```bash
# 1. Inspect the bike (read-only)
./scripts/bikestudio-ctl doctor

# 2. Install the Bike Studio APK you downloaded from Latest Release
#    Once Bike Studio is installed, you can install and update OpenRide and Grupetto right from Updates on the bike.
./scripts/bikestudio-ctl install <downloaded-bike-studio.apk>
```

*(If you are on Windows PowerShell or Command Prompt without Bash, you can install the downloaded APK directly with `adb install -r <downloaded-bike-studio.apk>`.)*

Then continue to [Make Bike Studio Your Home Screen](#make-bike-studio-your-home-screen) below.

---

## Make Bike Studio Your Home Screen

1. On the bike screen, press the **Home** button (or open **Settings → Apps → Default apps → Home app**).
2. Select **Bike Studio → Always**.
3. If you installed Bike Studio by itself, open **Updates** in the top bar on the bike to install **OpenRide** (Android 10+) and/or **Grupetto** with no computer needed.

### Optional: Stop Peloton's sign-in screen from reappearing after sleep

This step is **optional**. If you skip it:
- Bike Studio still works as your Home screen, all your riding and streaming apps work normally, and pressing Home always brings you back to Bike Studio.
- Peloton's sign-in screen may reappear after the tablet sleeps, and Bike Studio's top status pill will show a yellow **Review setup** note once you have OpenRide or Grupetto installed (before that, it shows **Add a riding app**).

To keep Bike Studio on screen after sleep and wake (and automatically turn off Netflix's floating mini-window on Android 8+ if Netflix is installed), run one command from a **Bash terminal** (Mac/Linux terminal, or **Git Bash / WSL** on Windows) inside the cloned repository:

```bash
./scripts/bikestudio-ctl protect
```

`protect` refuses to run until Bike Studio is verified as your default Home screen. It turns off Peloton's sign-in screen non-destructively (nothing is deleted or rooted) and can be reversed anytime via [Restore Peloton Home](#restore-peloton-home-anytime).

---

## Your First Ride

Once Bike Studio is on your screen, you can unplug the USB cable and put your computer away.

1. **Take a guided class:** Tap the main ride card on the left (**Take a Class** in OpenRide) to browse and start a free coached ride.
2. **Watch Netflix or shows with live cycling numbers:** Start **Grupetto** so your floating stats bar is running, then tap **Netflix**, **Prime Video**, **YouTube**, or any other streaming app from your Home favorites (or **All Apps**). Press **Home** anytime to return cleanly to Bike Studio.
3. **Pair your headphones:** Tap the **Headphones** pill in the top bar to open Bluetooth settings and pair your earbuds or headphones. Once connected, the pill shows your headphones' name.
4. **Make Home yours:** Bike Studio starts with a clean 2×2 grid (3 favorite apps + **All Apps**). Tap **Customize** anytime to expand to 5 favorites or tap any card to change it (picking an app already on Home swaps their spots). You can also press and hold any app card on Home for quick options — change the main card, replace, or remove, with advanced Android app settings at the bottom of that menu.
5. **Sharing the bike with someone else:** When you finish a ride, stop playback or end your workout, disconnect your headphones if another rider uses their own pair, and tap **Home** so Bike Studio is ready for the next rider. Favorites and Home layout are shared across the tablet, and every installed app is always reachable in **All Apps**.

---

## Adding Netflix, Spotify & YouTube

Bike Studio's built-in **Updates** handles your core riding apps (**OpenRide**, **Grupetto**, and **Bike Studio**, plus **AfferFree** if needed or already installed). Because Peloton tablets do not include Google Play Services, everyday streaming, music, and community apps are installed and updated through on-bike app stores instead.

### Which on-bike store does what

| On-bike store | Best for | Examples | Tablet requirement |
|---|---|---|---|
| **Aurora Store** ([F-Droid](https://f-droid.org/packages/com.aurora.store/)) | Everyday streaming & music apps | Netflix (if not already pre-installed), Spotify, Prime Video, Disney+, Max, Apple Music, Audible, Pandora, SiriusXM | Android 5+ |
| **Obtainium** ([GitHub Releases](https://github.com/ImranR98/Obtainium/releases)) | Community apps and one-tap GitHub updates | SmartTube (TV-layout YouTube) | Android 8+ |
| **Droid-ify** ([GitHub Releases](https://github.com/Droid-ify/client/releases)) | Open-source app store on older Android 7 tablets | Aurora Store, Metrolist (via IzzyOnDroid), Firefox | Android 7+ |

Once **Aurora Store**, **Obtainium**, or **Droid-ify** is installed (via OpenPelo, the AI setup wizard, or ADB), Bike Studio's **`+ Get Apps`** button (in **All Apps**) and **`More Apps ↗`** button (in **Updates**) open it in one tap right on the bike with no computer needed.

### Which music app?

You only need one. Pick the app for the music service you already use:

| Music app | What it plays | Get it from | On a Peloton |
|---|---|---|---|
| **Spotify** | Your Spotify music and podcasts | **Aurora Store** | Installs and opens to its login screen on a Bike+ |
| **Apple Music** | Your Apple Music subscription and library | **Aurora Store** | Listed in Aurora Store, but not yet tested on a bike |
| **Metrolist** | YouTube Music, with no ads | [Bike Studio's **Music** button](#get-metrolist-for-youtube-music) | Works with Home and OpenRide's music controls on a Bike+ |

**Metrolist** is a free, unofficial app for YouTube Music. All of its music comes from YouTube Music. It can import playlists from some other services, but it doesn't play from your Spotify or Apple Music account. You can listen without signing in; sign in to see your own YouTube Music library. See the [heads-up on third-party YouTube clients](#notes-on-popular-apps) before you choose it.

Pandora and SiriusXM are also in Aurora Store. Whichever you pick, [start it from Home](#start-music-from-home) so it carries over to OpenRide.

**To set it up on the bike,** tap **Music** at the top of Home. Bike Studio asks **What do you use for music?** and shows each next step until your song is playing. If you already have a music app, tap **⋯** beside Music, then **Change app → Set up another music app**.

### Get Metrolist for YouTube Music

Metrolist isn't in Aurora Store, but Bike Studio can install it for you:

1. Tap **Music**, then **YouTube Music**.
2. If asked, let Bike Studio install apps: turn on the switch, then tap the back arrow at the bottom.
3. Tap **Install Metrolist**, then **Install** when Android asks. Bike Studio downloads it from Metrolist's official releases and checks the file first.
4. Tap **Open Metrolist**, then **Begin setup**, and finish all 6 steps. OpenRide can't find Metrolist until you do.
5. Start a song, then press **Home**. Signing in is optional; it shows your own YouTube Music library.

**Prefer to use a computer?** With the bike connected as in [Choose Your Setup Path](#choose-your-setup-path), pick one way, then do steps 4 and 5 (open it from **All Apps**):

- **AI assistant:** say *"I use YouTube Music. Set up Metrolist on my bike."* It follows [AGENTS.md](AGENTS.md).
- **OpenPelo:** download **`Metrolist.apk`** from [Metrolist's releases page](https://github.com/MetrolistGroup/Metrolist/releases/latest). In OpenPelo, click **Install local APK** and choose that file.
- **Terminal:** download the same file, then run `adb install -r Metrolist.apk`.

**Updating it:** Metrolist checks for updates and tells you when there's one. To look yourself, tap your profile picture, then **Settings → Updates**. The first time, Android may ask you to let Metrolist install apps.

Already have `Metrolist-foss.apk`? That version can't update itself. Install `Metrolist.apk` over it from a computer; your library and sign-in stay.

### First time in Aurora Store

Aurora Store is where you get apps like Spotify. Its first launch asks a few questions:

1. Tap **Next**. Beside **Installer permission**, tap **Grant**, turn on the switch, then tap the back arrow at the bottom. Android's warning about unknown apps is normal.
2. Beside **External storage access**, tap **Grant**, then **Allow**. Background downloads are optional. Tap **Finish**.
3. Under **Log in using**, choose **Anonymous**. Free apps work without your Google account. If you see an error, tap **Anonymous** again; it can take a few tries.
4. If you picked Spotify or Apple Music in Bike Studio, press **Home** and pick it again; this time Aurora opens its page. Otherwise, search for your app; for Spotify, pick **Spotify: Music and Podcasts**. Tap **Install**. Wait for the download, then tap **Install** again when Android asks.
5. Press **Home**, open your app and sign in with your own account for that service. Music apps are under **Music**; everything else is in **All Apps**. Aurora may still say **Install** even though it worked.

Some apps need Google Play Services and may not run on a Peloton tablet.

### Start music from Home

1. Tap **Music** beside BIKE STUDIO and pick your music app, or [set one up](#which-music-app). Start a song, then press **Home**.
2. The first time you come back, Bike Studio asks **Turn on music controls?** Tap **Open settings**, turn on **Bike Studio** and **OpenRide** (tap **Allow** for each), then press **Home**.
3. Open OpenRide. The same song is already in its player, so you can pause or skip there too.

Android warns that these apps can read notifications because it has no separate switch for music. Bike Studio doesn't read them. You can skip this step: Music still opens your app, and **⋯** (or press and hold Music) brings the setup back anytime.

On Home, use the play/pause and next buttons, or tap the song for more controls and **Change app**. Netflix and YouTube video never appear in Bike Studio's music controls.

### Notes on popular apps

- **Netflix:** Often pre-installed on Peloton tablets (or available via **Aurora Store**). Bike Studio detects it automatically. Optional sleep/wake protection (`./scripts/bikestudio-ctl protect`) disables Netflix's floating mini-window automatically on Android 8+ so pressing Home returns cleanly to Bike Studio.
- **Spotify, Apple Music, Pandora, SiriusXM:** Install from **Aurora Store**. Once music controls are on, OpenRide's built-in MiniPlayer is designed to find and control them while you ride.
- **YouTube (SmartTube) & YouTube Music (Metrolist):** The official Google YouTube Music app requires Google Play Services and will not sign in natively on Peloton tablets. Riders typically use [SmartTube](https://github.com/yuliskov/SmartTube/releases) for TV-layout YouTube and [Metrolist](https://github.com/MetrolistGroup/Metrolist/releases) (`Metrolist.apk`) for YouTube Music (or `music.youtube.com` in Firefox). Open Metrolist once to finish its welcome wizard (signing in is optional) so OpenRide's MiniPlayer can find it.
  > **Heads-up on third-party YouTube clients:** SmartTube and Metrolist are unofficial third-party YouTube clients. They work without Google Play Services, though YouTube changes can occasionally require an app update and third-party clients may conflict with YouTube's Terms of Service.

<details>
<summary>Optional: Manually toggle Netflix's floating mini-window</summary>

When you press Home while watching Netflix on Android 8+, Android normally shrinks Netflix into a small floating video window over Bike Studio and your stats bar. Running `./scripts/bikestudio-ctl protect` turns that mini-window off automatically. You can also toggle it manually anytime from a Bash terminal with this repo cloned:

```bash
./scripts/bikestudio-ctl netflix-pip off     # keep Home clean when leaving Netflix
./scripts/bikestudio-ctl netflix-pip on      # re-enable Netflix mini-window
./scripts/bikestudio-ctl netflix-pip status  # check current setting
```

</details>

---

## Troubleshooting & Storage

### My cycling numbers are missing or dropping out (AfferFree)

Most Peloton bikes work out of the box with OpenRide and Grupetto's built-in sensor support. If your cadence, resistance, or power does not show up:

1. **Pedal briefly to wake the bike sensors**, and accept any USB sensor permission prompt on screen.
2. **Check for duplicate overlays:** If you run both OpenRide and Grupetto, turn off OpenRide's floating stats inside OpenRide Settings so two stat bars do not overlap.
3. **Check Bike Status:** Open **Bike Status** in the top bar to see if Setup Check reports a sensor-sharing warning.
4. **Only if needed, install AfferFree:** Some newer Peloton firmware blocks direct sensor access, or older OpenRide versions need a shared sensor driver when running alongside Grupetto. If **Bike Status** shows a sensor-sharing warning, tap **Open App Updates** to install [AfferFree](https://github.com/doudar/AfferFree/releases) (Android 8+) right on the bike. Otherwise, **Updates** only lists AfferFree once it is installed, so install it from your computer via OpenPelo or ADB if needed (after that, **Updates** keeps it up to date automatically).

### Peloton's sign-in screen came back

Occasionally a Peloton system update resets your Home app or turns Peloton's sign-in screen back on. Bike Studio checks live status every time it opens:

- **Red `Finish setup` pill:** Bike Studio is no longer set as your default Home screen. Tap the pill (or go to **Settings → Apps → Default apps → Home app**) and choose **Bike Studio → Always**.
- **Yellow `Review setup` pill:** Bike Studio is still your Home screen, but Peloton's sign-in screen is enabled again and may appear after sleep (if OpenRide and Grupetto are not installed yet, or storage is low, those notices appear in the pill first). Your rides still work normally; whenever convenient, reconnect your computer and run `./scripts/bikestudio-ctl protect`.

### Running low on storage

Peloton Bike and Bike+ tablets have a modest amount of usable app storage (~4 GB total, much of it used by built-in system software). Bike Studio + OpenRide + Grupetto + SmartTube together use only ~130 MB, leaving plenty of room for Netflix, Prime Video, and Spotify or Metrolist.

- Keep **Smart Downloads / Offline Downloads** turned off inside Netflix, Prime Video, and music apps so offline videos do not fill the tablet.
- Aim to keep at least **400 MB free** so app updates install smoothly.
- Bike Studio monitors free space automatically in **Bike Status** and alerts you in the top bar if space runs low. Tap the Storage card in **Bike Status** to jump straight to Android's Storage settings and clear downloads or unused apps.

---

## Restore Peloton Home (Anytime)

Nothing in Bike Studio roots your tablet or deletes Peloton's software. You can switch back to the original Peloton Home screen anytime:

- **Right on the bike (no computer needed):** Open **Bike Status** in the top bar and scroll to **Restore Original Peloton Home (2 Steps)**. Step 1 opens Peloton's App Info screen where you tap **Enable**; Step 2 opens Android's Home picker where you pick **Peloton → Always**.
- **From a computer (1 command, Bash + cloned repo):**
  ```bash
  ./scripts/bikestudio-ctl restore
  ```
  This re-enables Peloton's packages, turns Netflix's default floating mini-window setting back on (Android 8+, if Netflix is installed), and opens the Home picker on the bike so you can choose **Peloton → Always**.

**What stays vs. what changes:**
- Restoring brings back Peloton's Home screen and sign-in flow. (If you restored right on the bike and previously turned off Netflix's floating mini-window, you can turn it back on in Android's Netflix App Info → Picture-in-Picture or by running `./scripts/bikestudio-ctl netflix-pip on`.)
- Restoring **keeps your installed third-party apps, accounts, and app data**. If you plan to sell or give away the bike, sign out of your apps or perform a factory reset first.

---

<details>
<summary>Technical Details (Hardware Compatibility, Protocols, Security, and Building from Source)</summary>

### Compatibility & Tested Hardware

- **Verified on hardware:** Peloton **Bike+** (`PLTN-TTR01`, 23.8" 1080p, Android 9-11).
- **Supported by build (`minSdk 24` / Android 7.0+):** Peloton **Bike Gen 2** (`PLTN-RB1V1`, 21.5" 1080p), **Bike Gen 3** (`PLTN-RB1VQ`, 21.5" 1080p), and newer **Bike+** tablets (`g700` / Android 13). All Peloton Bike and Bike+ tablets share a 1920×1080 landscape layout, so the UI scales across both screen sizes. Other Android 7+ landscape bike tablets are supported by build, though non-16:9 aspect ratios are untested.
- **Companion app minimum Android versions:** **Grupetto** requires Android 5+ (`minSdk 21`), **OpenPelo** supports Android 7+, **AfferFree** requires Android 8+ (`minSdk 26`), **Obtainium** requires Android 8+ (`minSdk 26`), and **OpenRide** requires Android 10+ (`minSdk 29`).
- **Have a Gen 2, Gen 3, Android 7-8, or Android 13 tablet?** If you try Bike Studio on one of those models, please [open a quick GitHub Issue](https://github.com/jimbasilio/bike-studio/issues) with your tablet model and Android version (shown by `./scripts/bikestudio-ctl doctor`) so we can expand the verified hardware list.

### Broadcast Protocols & Sensor Architecture

- **Grupetto** supports Bluetooth FTMS, ANT+, and DirCon broadcast for Zwift, Garmin, Wahoo, and compatible smartwatches.
- **AfferFree** provides an open-source USB bike sensor driver for newer firmware or multi-app sensor sharing on Android 8+.
- Bike Studio's read-only Setup Check and `./scripts/bikestudio-ctl doctor` inspect `/data` free space, default `HOME` activity, Peloton package state, and installed companion apps without modifying device state.

### Security, Signing & Permissions

- Pure Kotlin + native Android Views with no analytics, no telemetry, and no third-party SDKs (~2.5 MB APK).
- Uses `INTERNET` and `REQUEST_INSTALL_PACKAGES` strictly for official GitHub Release checks and user-approved APK updates.
- Verifies APK signing certificates before installing updates so a tampered or mismatched package cannot overwrite an installed app.

### Building from Source

Requires JDK 17 and the Android SDK (`compileSdk 34`, `minSdk 24`):

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

</details>

---

## Disclaimer

Bike Studio is an independent, non-commercial open-source project and is **not affiliated with, authorized, or endorsed by Peloton Interactive, Inc.** "Peloton" and "Peloton Bike" are trademarks of their owner, used here only to describe the hardware this app runs on.

This software is provided **as-is, without warranty, and at your own risk** (see [LICENSE](LICENSE)). While setup uses standard non-root Android settings and is designed to be reversible, future firmware updates may change system behavior. Please do not contact Peloton Support for help with Bike Studio or other sideloaded apps.

## License

MIT. See [LICENSE](LICENSE).
