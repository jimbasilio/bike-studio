# Fix a problem

The quickest fix is often to ask the AI assistant that set up your bike: connect the bike and tell it what's wrong.

**On this page:** [missing numbers](#my-numbers-are-missing) · [Peloton's screen came back](#pelotons-sign-in-screen-came-back) · [storage](#running-low-on-storage) · [go back to Peloton](#go-back-to-pelotons-home-screen) · [computer can't find the bike](SETUP.md#my-computer-cant-find-the-bike)

## My numbers are missing

1. **Pedal for a few seconds** to wake the sensors. If the bike asks about USB access, tap **OK**.
2. **Update your apps.** Tap **Updates**; Peloton software updates sometimes change how apps read the bike.
3. **Look at Bike Status.** If it says **Sharing the bike sensor**, tap **Open App Updates** and install **AfferFree** (Android 8 or newer).

OpenRide and Grupetto already have sensor support built in, so most bikes never need AfferFree as a separate app.

## Peloton's sign-in screen came back

Occasionally a Peloton system update resets your Home app or turns Peloton's sign-in screen back on. Bike Studio checks live status every time it opens:

- **Red `Finish setup` pill:** Bike Studio is no longer set as your default Home screen. Tap the pill (or go to **Settings → Apps → Default apps → Home app**) and choose **Bike Studio → Always**.
- **Yellow `Review setup` pill:** Bike Studio is still your Home screen, but Peloton's sign-in screen is enabled again and may appear after sleep. Your rides still work normally; whenever convenient, reconnect your computer and run [`./scripts/bikestudio-ctl protect`](SETUP.md#stop-pelotons-sign-in-screen-from-coming-back).

## Running low on storage

Peloton Bike and Bike+ tablets have a modest amount of usable app storage (~4 GB total, much of it used by built-in system software). OpenRide alone is about 100 MB, so install only what you'll use.

- Keep **Smart Downloads / Offline Downloads** turned off inside Netflix, Prime Video, and music apps so offline videos do not fill the tablet.
- Aim to keep at least **400 MB free** so app updates install smoothly.
- Bike Studio monitors free space automatically in **Bike Status** and alerts you in the top bar if space runs low. Tap the Storage card in **Bike Status** to jump straight to Android's Storage settings and clear downloads or unused apps.

![Bike Status, with free storage and the way back to Peloton's home screen](images/bike-status.png)

## Go back to Peloton's home screen

Nothing in Bike Studio roots your tablet or deletes Peloton's software. You can switch back to the original Peloton Home screen anytime:

- **Right on the bike (no computer needed):** Open **Bike Status** in the top bar and scroll to **Restore Original Peloton Home (2 Steps)**. Step 1 opens Peloton's App Info screen where you tap **Enable**; Step 2 opens Android's Home picker where you pick **Peloton → Always**.
- **From a computer:** run the [helper command](SETUP.md#run-a-helper-command) `restore`. On a Mac:
  ```bash
  ./scripts/bikestudio-ctl restore
  ```
  This re-enables Peloton's packages, turns Netflix's default floating mini-window setting back on (Android 8+, if Netflix is installed), and opens the Home picker on the bike so you can choose **Peloton → Always**.

**What stays vs. what changes:**
- Restoring brings back Peloton's Home screen and sign-in flow. (If you restored right on the bike and previously turned off Netflix's floating mini-window, you can turn it back on in Android's Netflix App Info → Picture-in-Picture or by running `./scripts/bikestudio-ctl netflix-pip on`.)
- Restoring **keeps your installed third-party apps, accounts, and app data**. If you plan to sell or give away the bike, sign out of your apps or perform a factory reset first.
