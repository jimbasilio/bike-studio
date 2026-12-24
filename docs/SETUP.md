# Setup details

The quick version is in the [README](../README.md#set-it-up). This page has the extra help: choosing an assistant, cables, Wi-Fi, and setting up without AI.

## Pick an AI assistant

It has to run on your computer. A chat website can't reach a bike plugged into your USB port. If you already use one of these, use that one:

- **Claude Code:** needs a paid Claude plan or an API key.
- **OpenAI Codex:** needs a ChatGPT plan or an API key.
- **Antigravity:** from Google; works with a free Google account, with usage limits. (Gemini CLI no longer has a free tier.)
- **Cursor:** open an empty folder and paste the prompt into its agent.

On Windows, your assistant also needs Git Bash or WSL for the helper script. It can help you install that.

Plans change, so check the current price before you sign up.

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
4. **Plug straight into the computer,** not through a hub. On Windows, you may need the Google USB driver.

## Go cable-free with Wi-Fi

Your assistant offers this once the bike is connected by USB. To do it yourself, with the bike and computer on the same home network:

```bash
adb tcpip 5555
adb connect <BIKE_IP>:5555
```

Once it says `connected`, you can unplug. If the bike asks about debugging again, tap **Allow**.

- **It lasts until the bike restarts.** To get it back, plug in the cable and repeat. Everyday riding and updates don't need it.
- **Use it only on a network you trust.** A new computer still has to be allowed on the bike's screen.
- **To turn it off,** restart the bike or run `adb -s <BIKE_IP>:5555 usb`.

## Set it up without AI

### Point and click with OpenPelo

[OpenPelo](https://github.com/doudar/Openpelo) is a free app for Mac, Windows and Linux that installs apps on your bike.

1. [Turn on USB Debugging](#turn-on-usb-debugging), plug in the bike and open OpenPelo.
2. Download the latest [Bike Studio release](https://github.com/jimbasilio/bike-studio/releases/latest). In OpenPelo, click **Install local APK** and choose that file.
3. On the bike, press **Home** and choose **Bike Studio → Always**. If it doesn't ask, open **Settings → Apps → Default apps → Home app**.
4. In Bike Studio, tap **Updates** and install **OpenRide** (Android 10 or newer). OpenRide doesn't run on older tablets, so install **Grupetto** there instead; it floats your live numbers over Netflix and other apps.

You can ride now. Peloton's sign-in screen may still show up when the bike wakes; just press **Home**. To stop it, use the [`protect` command](#stop-pelotons-sign-in-screen-from-coming-back), which does need a terminal.

### With a terminal

You need `adb` (Android platform-tools), and a Bash terminal for the helper script (Git Bash or WSL on Windows).

```bash
git clone https://github.com/jimbasilio/bike-studio
cd bike-studio

./scripts/bikestudio-ctl doctor                          # look at the bike; changes nothing
./scripts/bikestudio-ctl install <bike-studio.apk>       # the file from the latest release
```

Then do steps 3 and 4 above. Without Bash, `adb install -r <bike-studio.apk>` installs it too.

### Stop Peloton's sign-in screen from coming back

From the `bike-studio` folder, once Bike Studio is your home screen:

```bash
./scripts/bikestudio-ctl protect
```

This turns off Peloton's sign-in and class screens, and Netflix's floating mini-window if you have Netflix. Nothing is deleted, and you can [undo it anytime](HELP.md#go-back-to-pelotons-home-screen).

If you skip it, everything still works. Bike Studio shows a yellow **Review setup** note as a reminder.
