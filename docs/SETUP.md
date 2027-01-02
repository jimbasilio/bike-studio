# Setup details

The quick version is in the [README](../README.md#set-it-up). This page has the extra help: choosing an AI app, cables, Wi-Fi, and setting up without AI.

## Pick an AI app

It has to be an app on your computer. A chat website can't reach a bike plugged into your USB port. All three install like any other app on a Mac or Windows PC. If you already use one, use that one:

- **[Claude](https://claude.com/download):** open the **Code** tab. Needs a paid Claude plan.
- **[ChatGPT](https://chatgpt.com/download/):** choose **Codex** in the sidebar. Check that your plan includes it.
- **[Google Antigravity](https://antigravity.google/download):** works with a free Google account, with usage limits.

If it asks you to choose a folder, make a new empty one called `Bike Studio` and pick that. Then paste the prompt from the [README](../README.md#set-it-up).

**You don't need to install anything else.** Setup uses one small free tool from Google to talk to the bike. Your AI asks first, then downloads it into the Bike Studio folder.

Already use Claude Code, Codex or another coding assistant in a terminal? Those work too. Plans change, so check the current price before you sign up.

## Turn on USB Debugging

Your assistant walks you through this. It's a standard Android setting, not rooting.

1. On the bike, open **Settings → Device Settings → System → About Tablet**.
2. Tap **Build Number** 7 times until it says you're a developer.
3. Go back to **System → Developer Options** and turn on **USB Debugging**.
4. Plug in your computer. When the bike asks **Allow USB debugging?**, tick **Always allow from this computer** and tap **Allow**.

## Find the USB port

- **Bike+ (USB-C):** turn the screen around. Three ports sit in an oval under the swivel arm. **Leave the middle cable plugged in;** it powers the screen and carries the bike's sensor data. Use the open port at the bottom, just above the red PELOTON tab. The opening is recessed, so a thick plug may not fit all the way in.
- **Original Bike (Micro-USB):** the port is on the back of the screen.

![Back of a Bike+ screen: leave the middle cable plugged in and use the open USB-C port below it](images/bike-plus-usbc.jpg)

## My computer can't find the bike

1. **Try another cable.** Many only charge and carry no data. This is the most common cause.
2. **Look at the bike's screen.** Wake it and tap **Allow** if it's asking about USB debugging.
3. **Turn USB Debugging off and on** in Developer Options.
4. **Plug straight into the computer,** not through a hub.
5. **On Windows, it may need a driver.** If nothing above helped, ask your AI to walk you through Google's USB driver, or follow [Google's steps](https://developer.android.com/studio/run/win-usb).

## Go cable-free with Wi-Fi

Your assistant offers this once the bike is connected by USB. To do it yourself, with the bike and computer on the same home network:

```bash
adb shell ip -f inet addr show wlan0    # the bike's address is the number after "inet", without the /24
adb tcpip 5555
adb connect <BIKE_IP>:5555
```

(`adb` is Google's tool; [here's how to get it](#with-a-terminal).)

Once it says `connected`, you can unplug. If the bike asks about debugging again, tap **Allow**.

- **It lasts until the bike restarts.** To get it back, plug in the cable and repeat. Everyday riding and updates don't need it.
- **Use it only on a network you trust.** A computer you haven't allowed before still has to be allowed on the bike's screen.
- **To turn it off,** restart the bike or run `adb -s <BIKE_IP>:5555 usb`.

## Set it up without AI

### Point and click with OpenPelo

[OpenPelo](https://github.com/doudar/Openpelo) is a free app for Mac, Windows and Linux that installs apps on your bike. It comes with everything it needs.

1. [Turn on USB Debugging](#turn-on-usb-debugging), plug in the bike and open OpenPelo.
2. Download the latest [Bike Studio release](https://github.com/jimbasilio/bike-studio/releases/latest). In OpenPelo, click **Install local APK** and choose that file.
3. On the bike, press **Home** and choose **Bike Studio → Always**. If it doesn't ask, on Bike+ open **Settings → Device Settings → Apps → Bike Studio → Advanced → Home app → Bike Studio** (or tap **OPEN**, then tap the red **Finish setup** pill → **Set Bike Studio as Default Home**).
4. In Bike Studio, open **All Apps → + Get Apps** (or tap the yellow **Add a riding app** pill → **Open Get Apps**) and install **OpenRide** (Android 10 or newer). OpenRide doesn't run on older tablets, so expand **Smart Trainer & Hardware** and install **Grupetto** there instead; it floats your live numbers over Netflix and other apps. If asked, follow the on-screen steps to let Bike Studio install apps.

You can ride now. Peloton's sign-in screen may still show up when the bike wakes; just press **Home**. To stop it, use the [`protect` command](#stop-pelotons-sign-in-screen-from-coming-back), which does need a few typed commands.

### With a terminal

This works on a Mac or Windows PC as it comes, with nothing installed first. You download two things: this project, and Google's free [platform-tools](https://developer.android.com/tools/releases/platform-tools), which contains `adb`, the tool that talks to the bike.

**On a Mac,** open **Terminal** and paste:

```bash
cd ~/Downloads
curl -fL -o bike-studio.zip https://github.com/jimbasilio/bike-studio/archive/refs/heads/main.zip
unzip -oq bike-studio.zip && cd bike-studio-main
curl -fLO https://dl.google.com/android/repository/platform-tools-latest-darwin.zip
unzip -oq platform-tools-latest-darwin.zip
./platform-tools/adb devices
```

**On Windows 10 or 11,** open **PowerShell** from the Start menu and paste:

```powershell
cd ~\Downloads
curl.exe -fL -o bike-studio.zip https://github.com/jimbasilio/bike-studio/archive/refs/heads/main.zip
Expand-Archive bike-studio.zip -DestinationPath . -Force
cd bike-studio-main
curl.exe -fLO https://dl.google.com/android/repository/platform-tools-latest-windows.zip
Expand-Archive platform-tools-latest-windows.zip -DestinationPath . -Force
.\platform-tools\adb.exe devices
```

The last line should list your bike. If it says `unauthorized`, tap **Allow** on the bike's screen. Then:

1. Download `bike-studio-….apk` and `bike-studio-….apk.sha256` from the [latest release](https://github.com/jimbasilio/bike-studio/releases/latest) into this folder. To check the download, run `shasum -a 256 -c bike-studio-*.apk.sha256` on a Mac (it should say `OK`), or `Get-FileHash bike-studio-*.apk` on Windows and compare it with the `.sha256` file.
2. Type `./platform-tools/adb install -r ` (on Windows, `.\platform-tools\adb.exe install -r `), drag the downloaded file into the window, and press Enter.
3. Make Bike Studio your home screen: `./platform-tools/adb shell cmd package set-home-activity io.github.jimbasilio.bikestudio/.StudioActivity`. If that's refused, run `./platform-tools/adb shell am start -a android.settings.HOME_SETTINGS` and choose **Bike Studio** on the bike.
4. Do step 4 of [the OpenPelo steps](#point-and-click-with-openpelo).

Wherever these pages say `adb`, use `./platform-tools/adb` on a Mac or `.\platform-tools\adb.exe` on Windows, from this folder.

### Run a helper command

A few extras use the project's helper script. Run it from the `bike-studio-main` folder, and put the command you want at the end. `doctor` only looks at the bike and changes nothing.

On a Mac:

```bash
./scripts/bikestudio-ctl doctor
```

On Windows, the script runs on the bike itself. Copy it over once, then run it:

```powershell
.\platform-tools\adb.exe push scripts/bikestudio-ctl /data/local/tmp/
.\platform-tools\adb.exe shell sh /data/local/tmp/bikestudio-ctl doctor
```

### Stop Peloton's sign-in screen from coming back

Once Bike Studio is your home screen, run the [helper command](#run-a-helper-command) `protect`. On a Mac:

```bash
./scripts/bikestudio-ctl protect
```

This turns off Peloton's sign-in and class app, its separate system screen if your bike has one, and Netflix's floating mini-window if you have Netflix. Nothing is deleted, and you can [undo it anytime](HELP.md#go-back-to-pelotons-home-screen).

If you skip it, everything still works. Bike Studio may show a yellow **Review setup** note as a reminder.
