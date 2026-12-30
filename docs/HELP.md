# Fix a problem

The quickest fix is often to ask the AI assistant that set up your bike: connect the bike and tell it what's wrong.

**On this page:** [missing numbers](#my-numbers-are-missing) · [Peloton's screen came back](#pelotons-sign-in-screen-came-back) · [Bike Studio won't open](#bike-studio-wont-open) · [storage](#running-low-on-storage) · [go back to Peloton](#go-back-to-pelotons-home-screen) · [computer can't find the bike](SETUP.md#my-computer-cant-find-the-bike)

## My numbers are missing

1. **Pedal for a few seconds** to wake the sensors. If the bike asks about USB access, tap **OK**.
2. **Update your apps.** Tap **Updates**; Peloton software updates sometimes change how apps read the bike.
3. **Look at Bike Status.** If it says **Sharing the bike sensor**, tap **Open App Updates** and install **AfferFree** (Android 8 or newer).

OpenRide and Grupetto already have sensor support built in, so most bikes never need AfferFree as a separate app.

## Peloton's sign-in screen came back

A Peloton system update can switch your bike back to Peloton's screens.

- **Pressing Home shows Peloton:** on a Bike+, open **Settings → Device Settings → Apps → Bike Studio → Advanced → Home app → Bike Studio** (or tap **OPEN**, then the red **Finish setup** pill → **Set Bike Studio as Default Home**). Or plug in your computer and ask your AI assistant to *"set Bike Studio as Home again"*.
- **Red `Finish setup` pill:** tap it, tap **Set Bike Studio as Default Home**, and choose **Bike Studio → Always**.
- **Yellow `Review setup` pill** (or a Peloton *"subscription cancelled"* banner floating over Bike Studio): Bike Studio is still your Home screen, but Peloton's screens are still enabled and may appear after sleep. Rides still work. To hide them, ask your AI assistant to run `protect` again ([details](SETUP.md#stop-pelotons-sign-in-screen-from-coming-back)).

## Bike Studio won't open

If you see **Bike Studio Safe Mode**, tap **Retry Bike Studio**. Still stuck? Tap **Enable Peloton**, then **Switch Home Screen** and choose **Peloton**. Then ask your AI assistant for help, or [open an issue](https://github.com/jimbasilio/bike-studio/issues).

**Removing Bike Studio?** [Go back to Peloton's home screen](#go-back-to-pelotons-home-screen) first, so the bike always has a home screen.

## Running low on storage

Peloton Bike and Bike+ tablets have a modest amount of usable app storage (~4 GB total, much of it used by built-in system software). OpenRide alone is about 100 MB, so install only what you'll use.

- Keep **Smart Downloads / Offline Downloads** turned off inside Netflix, Prime Video, and music apps so offline videos do not fill the tablet.
- Aim to keep at least **600 MB free** so larger app updates (like OpenRide) install smoothly.
- Bike Studio monitors free space automatically in **Bike Status** and alerts you in the top bar if space runs low. Tap the Storage card in **Bike Status** to jump straight to Android's Storage settings and clear downloads or unused apps.

![Bike Status, with free storage and the way back to Peloton's home screen](images/bike-status.png)

## Go back to Peloton's home screen

Nothing in Bike Studio roots your tablet or deletes Peloton's software. You can switch back to the original Peloton Home screen anytime:

- **Right on the bike (no computer needed):** Open **Bike Status** and scroll to **Restore Original Peloton Home**. Tap **Enable Peloton App**, then **Enable**, and press Back. If you also see **Enable Peloton System Screen**, do the same for it. Then tap **Open Home Screen Picker** and choose **Peloton → Always**.
- **From a computer:** run the [helper command](SETUP.md#run-a-helper-command) `restore`. On a Mac:
  ```bash
  ./scripts/bikestudio-ctl restore
  ```
  This re-enables Peloton's packages, turns Netflix's default floating mini-window setting back on (Android 8+, if Netflix is installed), and opens the Home picker on the bike so you can choose **Peloton → Always**.

**What stays vs. what changes:**
- Restoring brings back Peloton's Home screen and sign-in flow. (If you restored right on the bike and previously turned off Netflix's floating mini-window, you can turn it back on in Android's Netflix App Info → Picture-in-Picture or by running `./scripts/bikestudio-ctl netflix-pip on`.)
- Restoring **keeps your installed third-party apps, accounts, and app data**. If you plan to sell or give away the bike, sign out of your apps or perform a factory reset first.
