# AGENTS.md: AI Guided Setup Wizard & Support Playbook

This playbook turns a local AI assistant (**Gemini CLI**, **Claude Code**, **OpenAI Codex CLI**, **Antigravity**, **Cursor**, etc.) into a friendly, non-destructive **Day-0 Setup Wizard** for Peloton Bike and Bike+ tablets.

Instead of making a beginner guess which APKs match their Android version or memorize ADB commands, the agent inspects the bike first, runs a short plain-English interview, gets explicit approval before changing anything, and leaves the rider with a tailored first-ride checklist.

## Non-Negotiable Safety Guardrails
- **Never root** the tablet and **never run `pm uninstall`** on stock Peloton packages. Always use `pm disable-user --user 0` (100% reversible on the bike or via `pm enable`).
- **Always use `adb install -r`** so existing app data is preserved. If `install -r` fails with a signature mismatch, **skip that app** and tell the rider plainly: *"The copy already on your bike came from a different source. Replacing it would erase its settings, so I've left it as it is."* Never uninstall an existing app to force an install.
- **Official sources only:** Only download from the official GitHub release repos or F-Droid sources listed below. For every GitHub APK, verify its SHA-256 before installing and abort on a mismatch: use the checksum file from the same release (`bike-studio-<version>.apk.sha256`, `SHA256SUMS` or `SHA256SUMS.txt`), or, if a release has none, the asset's `digest` (`sha256:…`) from `https://api.github.com/repos/<owner>/<repo>/releases/latest`. For F-Droid (Aurora Store), download over HTTPS directly from `https://f-droid.org/repo/com.aurora.store_<versionCode>.apk` (get `versionCode` from `https://f-droid.org/api/v1/packages/com.aurora.store`; don't download F-Droid's huge `index-v1.json`). **Never** pull commercial APKs (Spotify, Netflix, Prime Video, Disney+) from unofficial APK mirrors; route those through **Aurora Store**.
- **Two separate approvals:** Require an explicit user **Yes** before installing apps, and confirm before running `protect` (never disable `com.peloton.activity` until Bike Studio is verified as the active default `HOME` launcher; `scripts/bikestudio-ctl protect` enforces this automatically).
- **Storage safety floor:** Never go below **500 MB free** on `/data`, and plan to finish with **650 MB** (Bike Studio shows a yellow **Low storage** pill below 600 MB, since updating ~100 MB apps like OpenRide needs extra Android staging headroom). Before each install, budget twice the download size; recheck actual free space after every install. If space is tight, drop optional apps from the plan first and explain clearly in plain English (avoid `/data` jargon). Never delete the rider's existing apps or data to make room.
- **Respect privacy & app boundaries:** Never sign into accounts for the user, ask for passwords, or write another app's preferences/files.
- **Start over USB** unless the user explicitly confirms Wi-Fi ADB (`<BIKE_IP>:5555`). Turning Wi-Fi ADB on needs its own **Yes** (Step 2B).

## What a Good Setup Feels Like
The README promises: plug in one cable, answer a few questions, unplug, ride. It also promises that a normal computer is enough. Hold yourself to that. Do the work for the rider, say what to tap one step at a time, keep messages short, and don't make them read docs, pick between tools, or run commands. **OpenRide** is the main ride app (classes, live numbers, floating numbers over other apps, heart-rate straps). **Grupetto** connects the bike to other devices: it broadcasts the bike's live power and cadence for Zwift, a bike computer or a watch. An Apple Watch also needs its own app or pairing to read them. Riders with none of those don't need it, except on tablets too old for OpenRide, where it provides the live floating numbers.

---

## Step 1: Get Ready & Connect the Bike

### 1A: Work with the computer as it is
**Assume a normal Mac or Windows PC with no developer tools.** The rider should never have to open a terminal, or install Homebrew, Git, Python, Node, Git Bash or WSL. Mac and Windows 10/11 already have what you need: `curl` and an unzip tool. Find out quietly what's there; don't quiz the rider about it.

**Mac: never run `git` or `python3` anywhere in this setup** — not to clone, and not to parse JSON from GitHub or F-Droid. On a clean Mac, either one pops up a large Apple Command Line Tools install window. Use built-in tools only (`curl`, `grep`, `sed`, `awk`, `shasum -a 256`; on Windows PowerShell, `curl.exe`, `ConvertFrom-Json`, `Get-FileHash`).

1. **This project.** If you're reading this online, download the ZIP:
   - Mac/Linux: `curl -fL -o bike-studio.zip https://github.com/jimbasilio/bike-studio/archive/refs/heads/main.zip && unzip -oq bike-studio.zip`
   - Windows (PowerShell): `curl.exe -fL -o bike-studio.zip https://github.com/jimbasilio/bike-studio/archive/refs/heads/main.zip`, then `Expand-Archive bike-studio.zip -DestinationPath . -Force`

   (`-o` / `-Force` let a restarted session re-run these without stopping at a "replace?" prompt.)

   Work from the `bike-studio-main` folder that makes.
2. **`adb`, the tool that talks to the bike.** Use the first of these that works:
   1. One that's already there: `platform-tools/adb` in this folder, or `adb` on the PATH.
   2. **Google's official download.** It needs no installer and no admin password. Ask first: *"I need one small free tool from Google to talk to your bike. It goes in the Bike Studio folder, under [Google's terms](https://developer.android.com/tools/releases/platform-tools). Okay to download it?"* After a **Yes**, from this folder:
      - Mac: `curl -fLO https://dl.google.com/android/repository/platform-tools-latest-darwin.zip && unzip -oq platform-tools-latest-darwin.zip`
      - Windows: `curl.exe -fLO https://dl.google.com/android/repository/platform-tools-latest-windows.zip`, then `Expand-Archive platform-tools-latest-windows.zip -DestinationPath . -Force`
      - Linux: the same as Mac, with `platform-tools-latest-linux.zip`
   3. **A package manager, only if the computer already has it:** `brew install --cask android-platform-tools`, `winget install --id Google.PlatformTools -e`, or `sudo apt install adb`. Never install a package manager just for this.

**Reading the commands in this playbook:**

| Where it says | Mac / Linux | Windows (PowerShell) |
|---|---|---|
| `adb …` | `./platform-tools/adb …` | `.\platform-tools\adb.exe …` |
| `./scripts/bikestudio-ctl [-s <serial>] <command>` | as written; it finds `platform-tools` itself | the script runs on the bike, so no Bash is needed: `.\platform-tools\adb.exe [-s <serial>] push scripts/bikestudio-ctl /data/local/tmp/` once, then `.\platform-tools\adb.exe [-s <serial>] shell sh /data/local/tmp/bikestudio-ctl <command>` |
| `./scripts/bikestudio-ctl install <apk>` | as written | `.\platform-tools\adb.exe [-s <serial>] install -r <apk>` |
| `curl` | `curl` | `curl.exe` (plain `curl` is a different command in PowerShell) |
| checking a SHA-256 | `shasum -a 256 <file>` (Linux: `sha256sum`) | `Get-FileHash <file>`, and compare it with the published value (upper/lower case doesn't matter) |

Stay in the `bike-studio-main` folder for every command, so `./platform-tools/adb` and `./scripts/bikestudio-ctl` always resolve; put downloaded APKs in a `downloads/` folder inside it and install them by path. If a tool is missing or a command fails, find another way with what the computer has. Don't hand the problem to the rider.

### 1B: Connect
1. Run `adb devices`. If empty or `unauthorized`, walk the rider through:
   - On the bike: **Settings → Device Settings → System → About Tablet** → tap **Build Number** 7 times.
   - **System → Developer Options** → turn on **USB Debugging**.
   - Plug in a **data-capable** USB cable (Bike+: bottom recessed USB-C port; **leave the middle power/sensor cable plugged in**) and tap **Always allow → Allow** on the bike screen.
2. **Still empty?** Try a different cable first, since many only charge. Then a different port on the computer, and USB Debugging off and on.
3. **Still empty on Windows?** It may need a driver. Check for one in **Settings → Windows Update → Advanced options → Optional updates**. If there's none, offer Google's USB driver (`https://dl.google.com/android/repository/latest_usb_driver_windows.zip`) and, after a **Yes**, walk them through Device Manager one tap at a time using [Google's steps](https://developer.android.com/studio/run/win-usb). Windows asks for permission; the rider approves that. Macs don't need a driver.
4. If multiple ADB devices appear, ask the rider to unplug the others, or pass the bike's `-s <serial>` to every command below. Check the model in `adb devices -l` is a Peloton tablet before changing anything.

---

## Step 2: Inspect the Bike (Read-Only) & Greet the Rider

Run the read-only health check before asking a single question:

```bash
./scripts/bikestudio-ctl [-s <serial>] --json doctor
```

Open with a calm, plain-English summary of what you found so the rider knows you haven't changed anything yet. For example:

> *"I found your Peloton Bike+ running Android 10 with 1.4 GB of free space. Netflix is already installed, and your bike supports the full Standard setup. Nothing has been changed yet."*

Filter every recommendation below using the real flags from `doctor`:
- If `android_api` is `0` or missing, the check didn't read the bike: fix the connection and run it again. Below `24`, stop: Bike Studio needs Android 7 or newer.
- Never offer **OpenRide** if `openride_compatible` is `false` (requires Android 10 / API 29+).
- Never offer **AfferFree** or **Obtainium** if `afferfree_compatible` / `obtainium_compatible` is `false` (requires Android 8 / API 26+).
- Skip any app already installed unless the user explicitly asks to update it. `doctor` only reports some apps; for any other app the rider names, check with `adb shell pm list packages <package>`. If OpenRide or Grupetto is already installed, finish setup by having the rider open **Updates** on the bike and install what it offers (floating numbers need OpenRide 1.4.0 or newer).

---

## Step 2B: Offer to Go Cable-Free (Separate Yes Required)

Offer this right after the greeting, so the rider can put the cable away: *"Want to switch to Wi-Fi so you can unplug? It lets this computer reach the bike over your home network until the bike restarts. A computer you haven't allowed before would still need your OK on the bike's screen."* Recommend it on a home network; stay on USB on shared or public Wi-Fi. Only after an explicit **Yes**:

1. With the cable still in, find the bike's address and switch:
   ```bash
   adb -s <usb-serial> shell ip -f inet addr show wlan0    # the number after "inet", without the /24
   adb -s <usb-serial> tcpip 5555
   adb connect <BIKE_IP>:5555
   ```
   No address means the bike isn't on Wi-Fi: have the rider join their network in the bike's Settings first.
2. If the bike asks **Allow USB debugging?** again, have them tick **Always allow** and tap **Allow**.
3. Check it before they unplug: `./scripts/bikestudio-ctl -s <BIKE_IP>:5555 --json doctor` must return the same bike. Then tell them they can unplug, and use `-s <BIKE_IP>:5555` for every later command.

If it doesn't connect, don't get stuck on it: the computer and bike may be on different networks (or a guest network), or on a Mac the app you run in may need **System Settings → Privacy & Security → Local Network** (if `adb connect` still says `No route to host`, an older background `adb` daemon may lack that permission — run `adb kill-server` and try `adb connect` once more). If `tcpip` worked but `connect` didn't, switch the bike back with `adb -s <usb-serial> usb`, then carry on over USB.

**It ends when the bike restarts,** and the bike's address can change. That's fine: riding and **Updates** on the bike never need it. To get it back, plug in and repeat. Never say it's permanent, and don't try to make it so. When setup is finished, ask whether to leave it on until the next restart, so you can help again without the cable, or turn it off now with `adb -s <BIKE_IP>:5555 usb`.

---

## Step 3: Run the Day-0 Setup Interview

**Rules for the interview:** Ask **one question at a time**, offer a clear default on every question, skip questions that don't apply, and avoid Android jargon (`API level`, `APK`, `sideload`, `ADB`, `/data`, `Hero`). If the user says **"Just give me the standard setup"**, skip the watch follow-up and still ask **Q2 (music)**, then go to **Q5 (Plan & Approval)** with the recommended defaults for their tablet.

### Q1: "What do you want on the bike's screen while you ride?"

Adapt the choices based on `openride_compatible` so riders on Android 7-9 are never shown duplicate options:

- **If `openride_compatible` is `true` (Android 10+):**
  - **Free guided classes *(Recommended)*:** **Bike Studio** + **OpenRide** *(free classes, live numbers, and floating numbers over Netflix and other apps)*.
  - **Just shows & live numbers:** **Bike Studio** + **OpenRide** *(for floating numbers over Netflix/YouTube)* — or **Grupetto** if they want a lighter metrics-only bar.
  - **Stream Zwift, Rouvy, or MyWhoosh from a PC:** **Bike Studio** + **Moonlight** + **Grupetto** *(streams your PC onto the bike screen while Grupetto sends the bike's live power and cadence)*.
  - **Minimal:** Just **Bike Studio** *(you can install OpenRide, Aurora Store, Grupetto, Moonlight, SmartTube, Metrolist, or SmartSpin2k anytime later right on the bike via **Get Apps**)*.
- **If `openride_compatible` is `false` (Android 7-9):**
  - **Standard *(Recommended for Android 7-9)*:** **Bike Studio** + **Grupetto** *(live floating numbers over any app; note calmly that OpenRide requires Android 10+)*.
  - **Stream Zwift, Rouvy, or MyWhoosh from a PC:** **Bike Studio** + **Moonlight** + **Grupetto**.
  - **Minimal:** Just **Bike Studio** *(you can install Grupetto and other essentials anytime later right on the bike via **Get Apps**)*.

### Q1B: "Do you connect another device or hardware mod?"
Skip if they chose Minimal and said "just the basics". Ask one short question with default *No*:
*"Do you connect Zwift, Rouvy or MyWhoosh on an iPad, Apple TV or PC, record rides on an Apple Watch or sports watch, or use a SmartSpin2k or QZ?"*
- **Zwift / Rouvy / MyWhoosh on another device, sports watch, or bike computer:** Add **Grupetto** (if not already in the plan) and explain: *"Grupetto is a free app that connects your bike to other devices, so your watch can record your power and cadence, or pedaling can move your rider in Zwift."* Mention only what they have. **For an Apple Watch, say before installing that Grupetto alone isn't enough,** and go through the options in `docs/USING.md` ("Connect an Apple Watch"). Don't present Bike Studio Watch as an easy install: it isn't in the App Store, needs a Mac with Xcode, and has to be reinstalled every 7 days with a free Apple account. A Bluetooth heart-rate strap alone doesn't need Grupetto: it pairs right in OpenRide.
- **SmartSpin2k hardware motor:** Add **SmartSpin2k** (`doudar/SS2kConfigApp`, ~160 MB — check storage headroom!) plus **Grupetto** if they also broadcast to another device.
- **QZ (qdomyos-zwift):** Route through **Aurora Store** (QZ is a paid Play Store app; do not install GitHub debug nightlies). Note plainly: if they also install Grupetto, only run one trainer bridge at a time so Zwift and watches don't see two bikes.

*(Note on **AfferFree**: keep AfferFree conditional and troubleshooting-only, aligned with `docs/HELP.md`. OpenRide and Grupetto both have AfferFree's sensor reader built in, so most bikes don't need the separate app. Do not offer or install AfferFree proactively during Day-0 setup from `doctor` alone; only mention or install it if the rider reports missing numbers / sensor dropouts or Bike Status flags a sensor-sharing warning. Note that Bike Studio's **Updates** only lists AfferFree if it is already installed or if Bike Status detects an older OpenRide sharing sensors with Grupetto.)*

### Q2: "What do you use for music?"
Most riders have **one** music service, and it matters to them. Ask which one they already use, set up that one properly, and don't suggest a second. Skip it if it's already installed, but still check it opens and works with music controls.

| They say | Install | How |
|---|---|---|
| **Spotify** | Spotify | **Aurora Store** (Step 4) |
| **Apple Music, Pandora, SiriusXM, Audible** | That app | **Aurora Store** (Step 4). Say plainly: OpenRide's makers have played Apple Music, Pandora and SiriusXM on a bike, but getting them from Aurora Store hasn't been checked; Audible hasn't been tried. |
| **YouTube Music** | **Metrolist** | Install it directly (Step 4). It is **not** in Aurora Store, and the official YouTube Music app won't sign in without Google Play Services. |
| **Nothing / not sure** | Nothing | Default: *Skip for now*. They can add one later. |

If they say YouTube Music, explain before installing: *"Metrolist is a free, unofficial app that plays YouTube Music. You can use it without signing in, or sign in to see your own library. YouTube changes can occasionally require an app update, and using it may conflict with YouTube's Terms of Service."* Metrolist updates itself on the bike, so they don't need another app store for it.

### Q3: "What do you want to watch while riding?"
Map their answer cleanly and skip anything already installed (like pre-installed Netflix):
- **Netflix (if not already installed), Prime Video, Disney+, Max:** Offer **Aurora Store** (skip if they're already getting it for music).
- **YouTube (TV layout):** Offer **SmartTube**. Be transparent first: *"SmartTube is an unofficial third-party YouTube client. It works without Google Play Services, though YouTube changes can occasionally require an app update and it may conflict with YouTube's Terms of Service."* Offer **Obtainium** *(Android 8+)* or **Droid-ify** *(Android 7)* so they can update it on the bike later.
- **Nothing / not sure:** Default to *Skip for now*.

Remember which apps they named in Q2 and Q3: Step 4 walks them through getting those apps, not just the store.

### Q4: "Should Bike Studio stay on screen after your bike sleeps and wakes up?"
- **Yes *(Recommended)*:** Once Bike Studio is set as Home, run `protect` to turn off Peloton's sign-in and class app, its separate system screen if the bike has one, and Netflix's floating mini-window (Android 8+, if Netflix is installed). Emphasize that this is **100% reversible** right on the bike anytime via **Restore Peloton Home**, and does not cancel or change Peloton billing.
- **No / Later:** Leave Peloton's sign-in screen enabled. If the bike lets other apps open its class app, riders can use **All Apps → Peloton**. Reassure them that all rides and apps still work normally, and Bike Studio's top status pill may show a yellow **Review setup** note as an intentional reminder (unless a more urgent warning, like low storage, shows instead).

### Q5: Show the Full Plan & Get Approval #1
Before running any install command, print a short, scannable summary:
1. **Apps to install** (with official source and whether any already-installed apps are being skipped).
2. **Storage check** (current free space and projected free space in plain English; plan to keep 650 MB, never below 500 MB).
3. **Home & sleep/wake plan**, and how to switch back on the bike anytime: **Bike Status → Restore Original Peloton Home**. (For yourself: `./scripts/bikestudio-ctl restore`, in its Windows form if needed.)

Wait for an explicit **Yes** before proceeding.

---

## Step 4: Install Approved Apps (Official Sources Only)

| App | Official Release Source | Notes |
|---|---|---|
| **Bike Studio** | `https://github.com/jimbasilio/bike-studio/releases` (`bike-studio-<version>.apk` + `.apk.sha256`) | `minSdk 24` (Android 7+). Always the signed release: a local debug build can't take on-bike updates. |
| **OpenRide** | `https://github.com/digitalducktape/OpenRide/releases` (`openride-real-*.apk`) | `minSdk 29` (Android 10+) |
| **Grupetto** | `https://github.com/doudar/grupetto/releases` (`grupetto-*.apk`) | `minSdk 21` (Android 5+); connects a watch, bike computer or Zwift, or shows live numbers where OpenRide can't run |
| **Moonlight** *(optional)* | `https://github.com/moonlight-stream/moonlight-android/releases` (`app-nonRoot-release.apk`) | `minSdk 21`; streams Zwift, Rouvy, or your PC onto the bike screen |
| **SmartSpin2k** *(optional)* | `https://github.com/doudar/SS2kConfigApp/releases` (`ss2kconfigapp-*.apk`) | `minSdk 24`; control & ERG workouts for SmartSpin2k hardware (~160 MB, verify storage headroom) |
| **AfferFree** *(troubleshooting-only)* | `https://github.com/doudar/AfferFree/releases` (`AfferFree-*.apk`) | `minSdk 26` (Android 8+); install only if sensor issues or Bike Status require it |
| **Aurora Store** *(optional)* | Official F-Droid (`https://f-droid.org/packages/com.aurora.store/`) or AuroraOSS release | Everyday streaming & music apps (`minSdk 21`) |
| **Obtainium** *(optional)* | `https://github.com/ImranR98/Obtainium/releases` | On-bike GitHub updater (`minSdk 26`) |
| **Droid-ify** *(optional, Android 7)* | `https://github.com/Droid-ify/client/releases` | On-bike open-source app store (`minSdk 24`) |
| **SmartTube** *(user-requested)* | `https://github.com/yuliskov/SmartTube/releases` | TV-style YouTube client |
| **Metrolist** *(user-requested)* | `https://github.com/MetrolistGroup/Metrolist/releases` (`Metrolist.apk` + verify `SHA256SUMS`) | YouTube Music client (`minSdk 24`); follow the Metrolist steps below |

**Order matters:** install **Bike Studio first**, then do **Step 5** (set it as Home and check it opens) before installing anything else. Later steps send the rider to Bike Studio's Home screen.

Install each approved APK with `adb [-s <serial>] install -r downloads/<apk>`, after checking its SHA-256 (Guardrails). For Bike Studio on a Mac: `cd downloads && shasum -a 256 -c bike-studio-<version>.apk.sha256 && cd ..`. Recheck free space after every install.

### If they chose PC streaming (Moonlight + Grupetto): finish pairing before calling it ready
Installing Moonlight on the bike alone won't stream until the PC has host software paired with it:
1. **Host on the PC:** Have the rider install and start **Sunshine** (`https://github.com/LizardByte/Sunshine/releases`) on their Windows/Mac/Linux PC, on the same home Wi-Fi/LAN as the bike.
2. **Pair Moonlight:** Open **Moonlight** on the bike, tap their PC (or tap **+** to type the PC's local IP if it isn't discovered automatically), and read the 4-digit PIN Moonlight displays. Have them enter that PIN in Sunshine's web UI on the PC (`https://localhost:47990`).
3. **Verify:** Launch a quick test stream to confirm video appears on the bike screen, and confirm **Grupetto** is broadcasting power/cadence before calling the setup ready to ride.

### If Aurora Store was installed: finish it with the rider
Aurora Store is only the shop. Don't leave the rider alone with it: stay with them, one step per message, until the apps they named in Q2 and Q3 are installed and signed in. Wait for them to say each step is done.

1. **Offer to handle both required permissions** (Android 8+): *"Aurora Store needs permission to install apps and to use the tablet's storage. Shall I turn those on for you now? You can turn them off anytime in Android Settings."* Only after an explicit **Yes**:
   ```bash
   adb [-s <serial>] shell appops set com.aurora.store REQUEST_INSTALL_PACKAGES allow
   adb [-s <serial>] shell pm grant com.aurora.store android.permission.READ_EXTERNAL_STORAGE
   adb [-s <serial>] shell pm grant com.aurora.store android.permission.WRITE_EXTERNAL_STORAGE
   ```
   To undo, set the first back to `default` and use `pm revoke` for the others. If a `pm grant` line errors (newer Android versions handle storage differently), that's fine: have the rider tap **Grant** on Aurora's own Permissions screen in the next step.
2. **Open it:** `adb [-s <serial>] shell monkey -p com.aurora.store -c android.intent.category.LAUNCHER 1`, or have them tap **Aurora Store** in **All Apps**.
3. **First-launch screens** (verified on a Bike+ with Aurora Store 4.8.6; go by what the rider sees if it differs):
   - **Welcome:** tap **Next**.
   - **Permissions:** both **Required** rows must say **Granted**. If not: tap **Grant** beside **Installer permission**, turn on **Allow from this source**, and tap the back arrow at the bottom (Android's warning about unknown apps is normal). Then tap **Grant** beside **External storage access** and **Allow**. **Background downloads** is optional.
   - Tap **Finish**.
4. **Log in using Anonymous:** the screen says to log in to a Google Play account, but recommend **Anonymous** so they don't put their Google account into an unofficial store. Free apps work either way. Anonymous login often fails at first (for example, *"Failed to generate session, error code: 502"*). That's Aurora's server, not something they did: tap **Anonymous** again, a few times if needed, or wait a few minutes.
5. **Install their apps:** search for the app and check the developer name (Spotify shows two similar results; pick **Spotify: Music and Podcasts**, not the similar one below it). Tap **Install**, not **Manual download**. The download can take a minute with little sign of progress; then Android asks *"Do you want to install this application?"* and they tap **Install** again. Aurora may keep showing **Install** afterwards, so confirm it worked with `adb [-s <serial>] shell pm list packages` rather than having them tap it again. Recheck free storage between apps (500 MB floor).
6. **Go Home and open it from Bike Studio:** press **Home**. For a music app, tap **Music** and pick it; for anything else, use **All Apps**. Don't rely on an Open button in Aurora.
7. **Sign in there** with their own account for that service. They type their own password; never ask for it.

If an app says it's not available or won't run without Google Play Services, say so plainly and suggest another option instead of trying workarounds.

### If they chose YouTube Music: install Metrolist and finish it with the rider
Riders can also do this on the bike without you: **Music → YouTube Music** in Bike Studio downloads the same official file, checks it, and shows the next steps. Use the steps below during setup, or point them to that button if they'd rather do it themselves.

1. **Download the official build and check it** into `downloads/metrolist/` inside the project folder (needs an explicit **Yes** from Q5):
   ```bash
   mkdir -p downloads/metrolist && cd downloads/metrolist
   curl -fLO https://github.com/MetrolistGroup/Metrolist/releases/latest/download/Metrolist.apk
   curl -fLO https://github.com/MetrolistGroup/Metrolist/releases/latest/download/SHA256SUMS
   grep ' .*Metrolist\.apk$' SHA256SUMS | shasum -a 256 -c -
   cd ../..
   ```
   Continue only if it prints `Metrolist.apk: OK` (on Linux, use `sha256sum -c -`; on Windows, compare `Get-FileHash Metrolist.apk` with the `Metrolist.apk` line in `SHA256SUMS`).
2. **Install it** from the project folder: `adb [-s <serial>] install -r downloads/metrolist/Metrolist.apk`
3. **Open it for them:** `adb [-s <serial>] shell monkey -p com.metrolist.music -c android.intent.category.LAUNCHER 1`
4. **Have the rider finish the whole welcome setup** (*Step 1 of 6*, starting with **Begin setup**). It covers things like language, optional crash reports and notifications. **Don't let them stop partway:** until it's finished, Metrolist keeps its music service off, so OpenRide can't find it.
5. **Signing in is optional.** They can start listening right away, or sign in to see their own YouTube Music library. They do this themselves; never ask for their password.
6. **Check it's ready:** this should list `com.metrolist.music`:
   ```bash
   adb [-s <serial>] shell "cmd package query-services -a android.media.browse.MediaBrowserService | grep com.metrolist.music"
   ```
7. **Come back to it after Steps 5 and 6:** once Bike Studio is Home, have them press **Home**, tap **Music**, pick **Metrolist** and start a song. Then offer music controls (the optional section after Step 6). Once those are on, press **Home** and check the song shows at the top.

**Updates:** Metrolist checks for updates by itself and shows a notification when there's one. Offer to allow it to install them: *"Shall I let Metrolist install its own updates? You can turn that off anytime in Android Settings."* Only after an explicit **Yes** (Android 8+):
```bash
adb [-s <serial>] shell appops set com.metrolist.music REQUEST_INSTALL_PACKAGES allow
```
To undo, set it back to `default`. Show the rider where updates live: in Metrolist, tap the profile picture, then **Settings → Updates**. Android still asks them to confirm each one.

**If Metrolist was already installed**, check whether it can update itself: `adb [-s <serial>] shell "dumpsys package com.metrolist.music | grep REQUEST_INSTALL_PACKAGES"`. If that prints nothing, it's the `Metrolist-foss.apk` version, which can't. Offer to install `Metrolist.apk` over it with `install -r`. It's signed with the same key, so their library and sign-in stay. The differences are the updater and optional crash reports.

---

## Step 5: Set Bike Studio as Default Home

On Android 10+, you can set Default Home directly (or open Home Settings on the bike):
```bash
adb [-s <serial>] shell cmd package set-home-activity io.github.jimbasilio.bikestudio/.StudioActivity
```
If rejected (e.g., older Android 7-9 firmware), open Android Home Settings on the bike (`adb [-s <serial>] shell am start -a android.settings.HOME_SETTINGS`) and ask the rider to tap **Bike Studio → Always**.

Verify with `./scripts/bikestudio-ctl [-s <serial>] --json doctor` that `"default_home"` starts with `io.github.jimbasilio.bikestudio/`.

Then have the rider press **Home** and confirm Bike Studio's normal screen appears (not **Bike Studio Safe Mode**, not Peloton, not a "which app?" chooser). On first launch, Bike Studio also shows a one-time **Share usage metrics?** question (off by default) — let the rider tap **Share usage metrics** or **No thanks** themselves (never tap it for them). Peloton's *"subscription … cancelled"* banner may still float over Bike Studio until `protect` runs in Step 6 — that's expected. If Bike Studio itself doesn't open, stop and fix that before going further: Peloton stays on until Bike Studio works.

---

## Step 6: Approval #2 & Enable Sleep/Wake Protection (If Chosen in Q4)

Confirm before changing system state (you can preview exact commands with `./scripts/bikestudio-ctl [-s <serial>] --dry-run protect`):
```bash
./scripts/bikestudio-ctl [-s <serial>] protect
```
`protect` refuses to run until Bike Studio is the default Home, but it can't tell whether Bike Studio actually opens, so only run it after the rider confirmed that in Step 5. It disables `com.peloton.activity` and, if present, `com.onepeloton.systempluginui` (both reversible), and disables Netflix Picture-in-Picture on Android 8+ if Netflix is installed (toggleable anytime via `./scripts/bikestudio-ctl netflix-pip off|on|status`). Ask for this approval in its own message using plain words only (don't print Android package names to the rider: say *"Peloton's sign-in and class app, its separate system screen, and Netflix's floating mini-window"*). Offer Music Controls in a separate message **after** `protect` finishes.

Re-run `./scripts/bikestudio-ctl [-s <serial>] --json doctor` and verify `"guard_state": "protected"`, `"peloton_plugin_disabled"` (if the bike has that package) and `"netflix_pip_disabled"` (if Netflix is installed), plus healthy free storage. If the rider skipped Q4, expect `"partial"` instead.

---

### Optional: Turn On Music Controls (Separate Yes Required)

If the rider has a music app, offer to turn on music controls now so they can skip Android's notification access screens: *"Shall I let Bike Studio and OpenRide show and control your music? Android calls this notification access because it has no separate switch for music. You can turn it off anytime in Android Settings."* Only after an explicit **Yes**, run the line for each installed app (Android 9+; on older versions, or if it fails, let the rider use the on-bike **Turn on music controls?** prompt or **⋯** beside Music):
```bash
adb [-s <serial>] shell cmd notification allow_listener io.github.jimbasilio.bikestudio/io.github.jimbasilio.bikestudio.MusicAccessService
adb [-s <serial>] shell cmd notification allow_listener dev.digitalducktape.openride.real/dev.digitalducktape.openride.core.music.NowPlayingListenerService
```
To undo, run the same command with `disallow_listener`.

---

## Step 7: Your First Ride & Personalized Checklist

Lead with a concise **Your First Ride** sequence tailored to what you actually installed, followed by brief everyday tips. Print **only** the items that apply to the rider's approved plan, and **derive the expected top-bar status pill from the real end state** instead of assuming green.

### Expected top-bar status pill (match the rider's actual plan & final `doctor` output, in priority order)
1. **Critical storage (`<500 MB` free):** red **`Storage critical`** pill (prevented by the 500 MB safety floor; if ever reached, free space before finishing).
2. **Default Home not set:** red **`Finish setup`** pill (resolve in Step 5 before finishing).
3. **Minimal setup** *(neither OpenRide nor Grupetto installed yet)*: tell them to expect a yellow **`Add a riding app`** pill, and reassure them this is normal until they install a riding app from **Get Apps** (or if they prefer using their own riding app).
4. **Low storage (`500-599 MB` free):** tell them to expect a yellow **`Low storage`** pill (tapping it opens Bike Status; tap the **Storage** card there if they want to free extra headroom). Once storage has dropped low, the warning stays until free space climbs back to **650 MB**, so a rider at 600-649 MB can still see **`Low storage`**.
5. **Sleep/wake protection skipped in Q4** *(with OpenRide or Grupetto installed and enough free space that no storage warning shows)*: tell them to expect a yellow **`Review setup`** pill, and reassure them this is normal because Peloton's sign-in screen was intentionally left enabled (rides still work normally).
6. **Standard + sleep/wake protection enabled** *(no storage warning showing)*: tell them to expect a green **`Bike Status`** pill.

### Your First Ride (lead with these)
1. **Press Home and verify your status:** Press the Peloton Home button to confirm Bike Studio opens with the exact top-bar status pill derived above.
2. **Pair headphones:** Offer to open Bluetooth Settings right on the bike (`adb [-s <serial>] shell am start -a android.settings.BLUETOOTH_SETTINGS`), or point out the top-bar **Headphones** pill.
3. **Start a ride:**
   - *If OpenRide was installed:* Tap the main ride card on the left (**Take a Class**) to browse free coached classes.
   - *If OpenRide was installed and they want to watch shows:* Start a ride, then press **Home** and open Netflix or another app. OpenRide asks once whether to float their numbers on top; have them say yes. It's also in OpenRide's **Settings**.
   - *If Grupetto was installed without OpenRide:* Open **Grupetto** for live floating numbers over Netflix or other apps.
   - *If both were installed:* Open **Grupetto** and help them connect the watch, bike computer or Zwift they named. Then shrink Grupetto's bar so only OpenRide's numbers show.
   - *If a music app was installed:* OpenRide's player shows whatever is playing once OpenRide's music controls are on (the optional section above, or OpenRide's own **Settings**). Metrolist must finish its 6-step welcome setup first.
4. **Leave the bike ready (household handoff):** When finished riding, stop playback or end the workout, disconnect personal headphones if someone else shares the bike, and tap **Home** so Bike Studio is ready for the next rider.

### Everyday tips (only include what applies)
- **Music:** Tap the **Music** pill on Home, pick a music app, start a song, then press **Home**. With no music app yet, it asks **What do you use for music?** and helps them set one up. If music controls weren't turned on during setup, Bike Studio asks **Turn on music controls?** the first time: tap **Open settings**, then turn on Bike Studio and OpenRide in the same list and tap **Allow** for each. The song then carries over to OpenRide's player, where they can pause or skip it. **⋯** (or press and hold Music) reopens setup, and tapping the song shows **Change app**.
- **Adding new apps later (`+ Get Apps` / `More Apps ↗`):** Point out that **`+ Get Apps`** (in **All Apps**) and **`More Apps ↗`** (in **Updates**) open Bike Studio's curated **Get Apps** sheet right on the bike — where they can open or one-tap install **Aurora Store** (for Netflix, Spotify, Prime Video, or paid apps like QZ), **OpenRide**, **SmartTube**, **Metrolist**, **Grupetto**, **Moonlight**, or **SmartSpin2k** with no computer needed.
- **Customize** lets riders change cards, show 3 or 5 favorites and try different looks. Home starts with **Northern lights**, **Glass** tiles and the **Flywheel** on. **Reset to defaults** previews those settings and the default cards. **Save** keeps the changes for everyone on the bike. **Cancel** or Back discards them. **All Apps** stays at the bottom right.
- **Updates** keeps installed tracked apps up to date on the bike (**Bike Studio**, **OpenRide**, **Grupetto**, **SmartSpin2k**, **SmartTube**, **Metrolist**, **Moonlight**, **Aurora Store**, plus **AfferFree** if needed or already installed).
- **Restore Peloton Home anytime:** Remind them they can switch back anytime via **Bike Status → Restore Original Peloton Home (2 Steps)** (or `./scripts/bikestudio-ctl restore`), that restoring keeps their installed apps and accounts (so sign out or factory reset before selling the bike), and that they should always restore Peloton's Home **before** uninstalling Bike Studio.

---

## Rollback / Restore Peloton Home
```bash
./scripts/bikestudio-ctl [-s <serial>] restore
```
Re-enables `com.peloton.activity` and `com.onepeloton.systempluginui`, turns Netflix's Picture-in-Picture back on (Android 8+, if Netflix is installed), and opens Android's Home Screen picker so the rider can select **Peloton → Always**.

## Development Checks
Before committing changes to this repo:
1. Run unit tests and a debug build:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   ```
2. For any UI or user-facing flow change, run the applicable checks + Appendix A copy scan in `docs/USER_TESTING.md`, keep `README.md`, the pages in `docs/`, and `AGENTS.md` in sync, and attach screenshots directly in the GitHub PR description. **Do not commit PR or preview screenshots to `docs/images/`.** Permanent screenshots in `docs/images/` are recaptured by the maintainer on a clean release build (`./scripts/capture-screenshots [-s <serial>]`) and kept small (compressed WebP/JPEG for photo-heavy shots so git stays lean). Keep `README.md` to about one page that sells the idea and gets someone started; details belong in `docs/SETUP.md`, `docs/USING.md`, `docs/HELP.md` and `docs/TECHNICAL.md`.
