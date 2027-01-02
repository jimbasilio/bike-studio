# Using Bike Studio

## Everyday riding

- **Take a class:** tap **Take a Class** to open OpenRide.
- **Watch something:** start a ride in OpenRide, then press **Home** and open Netflix or another app. Your numbers float on top. The first time, OpenRide asks if you want this; you can change it later in OpenRide's **Settings**. On tablets older than Android 10, open **Grupetto** instead for floating numbers.
- **Pair headphones:** tap **Headphones** at the top.
- **Update your apps:** tap **Updates** at the top. It checks and updates your installed apps (Bike Studio, OpenRide, Grupetto, SmartSpin2k, SmartTube, Metrolist, Moonlight, Aurora Store and more).
- **Add new apps later:** tap **All Apps → + Get Apps** (or **Updates → More Apps ↗**) to install curated essentials right on the bike with no computer needed.
- **Check the bike:** tap **Bike Status** at the top. It turns yellow or red when something needs you, and says what to do.
- **Sharing the bike?** Everyone sees the same home screen. When you finish, stop your music, disconnect your headphones and press **Home**.

## Make the home screen yours

Home starts with **Northern lights**, **Glass** tiles and the **Flywheel** on. If you've already saved a look, you'll keep it when you update.

Tap **Customize** to change the main card or show 3 or 5 favorites. You can also press and hold a card to swap or remove it. Apps you install show up in **All Apps**.

1. Tap a picture under **Wallpaper** to try Canyon highway, Alpine pass, Coast road or Northern lights. Swipe the pictures sideways if you can't see all of them. **Classic** brings back the original dark background.
2. Choose **Glass** to see the scenery through the tiles or **Solid** for opaque cards. Use **Flywheel** to show or hide the spinning wheel on the main card.
3. Tap **Save** to keep the changes for everyone on the bike. **Cancel** or Back discards the preview. **Reset to defaults** previews the default cards, Northern lights, Glass tiles and the spinning wheel. Tap **Save** to confirm.

![Changing the cards on the home screen](images/customize.png)

![All Apps](images/all-apps.png)

### Open Peloton

Look for **Peloton** in **All Apps** if you left the bike's class app enabled. It appears when the bike lets other apps open it. If you also installed the separate **Peloton App**, it has its own tile. You can pin either one with **Customize**.

Sleep/wake protection turns off the bike's class app. To return to Peloton's original setup, [restore Peloton Home](HELP.md#go-back-to-pelotons-home-screen).

### Pin a game from OpenPelo Streams

If you set up PC game streaming with OpenPelo Streams and Moonlight, each game you enable appears as its own tile in **All Apps**. To pin one, tap **Customize**, tap a favorite or the main card, choose the game, then tap **Save**. You can pin several games at once, and each streamed tile shows **Moonlight** underneath.

## Music

### Which music app?

You only need one. Pick the app for the music service you already use:

| Music app | What it plays | Get it from | On a Peloton |
|---|---|---|---|
| **Spotify** | Your Spotify music and podcasts | **Aurora Store** | Installs and opens to its login screen on a Bike+ |
| **Apple Music** | Your Apple Music subscription and library | **Aurora Store** | OpenRide's makers have tried it on a bike; installing it from Aurora Store hasn't been tested with Bike Studio yet |
| **Metrolist** | YouTube Music, with no ads | [Bike Studio's **Music** button](#get-metrolist-for-youtube-music) | Works with Home and OpenRide's music controls on a Bike+ |

**Metrolist** is a free, unofficial app for YouTube Music. All of its music comes from YouTube Music. It can import playlists from some other services, but it doesn't play from your Spotify or Apple Music account. You can listen without signing in; sign in to see your own YouTube Music library. See the [heads-up on unofficial YouTube apps](#youtube) before you choose it.

Pandora and SiriusXM are also in Aurora Store. Whichever you pick, [start it from Home](#start-music-from-home) so it carries over to OpenRide.

**To set it up on the bike,** tap **Music** at the top of Home. Bike Studio asks **What do you use for music?** and shows each next step until your song is playing. Spotify and Apple Music come from Aurora Store, which Bike Studio can install right on the bike through **Get Apps** (no computer needed). If you already have a music app, tap the song or press and hold **Music**, then **Change app → Set up another music app**.

#### Get Metrolist for YouTube Music

Metrolist isn't in Aurora Store, but Bike Studio can install it for you:

1. Tap **Music**, then **YouTube Music**.
2. If asked, let Bike Studio install apps: follow the on-screen steps, then tap the back arrow at the bottom.
3. Tap **Install Metrolist**, then **Install** when Android asks. Bike Studio downloads it from Metrolist's official releases and checks the file when GitHub publishes a checksum.
4. Tap **Open Metrolist**, then **Begin setup**, and finish all 6 steps. OpenRide can't find Metrolist until you do.
5. Start a song, then press **Home**. Signing in is optional; it shows your own YouTube Music library.

**Prefer to use a computer?** With the [bike connected](SETUP.md), pick one way, then do steps 4 and 5 (open it from **All Apps**):

- **AI assistant:** say *"I use YouTube Music. Set up Metrolist on my bike."* It follows [AGENTS.md](../AGENTS.md).
- **OpenPelo:** download **`Metrolist.apk`** from [Metrolist's releases page](https://github.com/MetrolistGroup/Metrolist/releases/latest). In OpenPelo, click **Install local APK** and choose that file.
- **Terminal:** download the same file, then run `adb install -r Metrolist.apk`.

**Updating it:** Metrolist checks for updates and tells you when there's one. To look yourself, tap your profile picture, then **Settings → Updates**. The first time, Android may ask you to let Metrolist install apps.

Already have `Metrolist-foss.apk`? That version can't update itself. Install `Metrolist.apk` over it from a computer; your library and sign-in stay.

### Start music from Home

1. Tap **Music** beside BIKE STUDIO and pick your music app, or [set one up](#which-music-app). Start a song, then press **Home**.
2. The first time you come back, Bike Studio asks **Turn on music controls?** Tap **Open settings**, turn on **Bike Studio** and **OpenRide** (tap **Allow** for each), then press **Home**.
3. Open OpenRide. The same song is already in its player, so you can pause or skip there too.

Android warns that these apps can read notifications because it has no separate switch for music. Bike Studio doesn't read them. You can skip this step: Music still opens your app, but neither Bike Studio nor OpenRide can show or control the song. Press and hold Music to bring the setup back anytime.

On Home, use the play/pause and next buttons, or tap the song for more controls and **Change app**. Netflix and YouTube video never appear in Bike Studio's music controls.

## Streaming and other apps

Tap **All Apps → + Get Apps** (or **Updates → More Apps ↗**) anytime to add apps right on the bike — no computer needed.

- **Essentials** (shown right away): **Aurora Store** (for Netflix, Spotify, Prime Video, Disney+, Plex and QZ — installs in one tap if you don't have it yet), **OpenRide**, **SmartTube** (TV-style YouTube), and **Metrolist** (YouTube Music).
- **Smart Trainer & Hardware** (collapsed by default; opens automatically if you already have one installed): **Grupetto**, **Moonlight** (stream Zwift, Rouvy or your PC), **SmartSpin2k**, and **QZ** (opens in Aurora Store).
- **Using OpenPelo too?** Bike Studio is the curated day-to-day home screen and updater; OpenPelo is the power-user toolbox. If you installed apps through OpenPelo from the same official upstream releases, Bike Studio updates them seamlessly (and shows an **OpenPelo** shortcut in **Get Apps** if the OpenPelo app is installed). If an app on your bike was signed with a different key, **Updates** marks it **Managed elsewhere** so it never overwrites your settings.

| On-bike source | Best for | Examples | Tablet requirement |
|---|---|---|---|
| **Bike Studio → Get Apps** | Curated ride essentials & one-tap Aurora Store bootstrap | OpenRide, Aurora Store, SmartTube, Metrolist, Grupetto, Moonlight, SmartSpin2k | Android 7+ (OpenRide needs Android 10+) |
| **Aurora Store** ([F-Droid](https://f-droid.org/packages/com.aurora.store/)) | Everyday streaming, music & paid apps | Netflix (if not already pre-installed), Spotify, Prime Video, Disney+, Max, Apple Music, Audible, Pandora, SiriusXM, QZ | Android 6+ |
| **OpenPelo** | Power-user toolbox & extra community apps | Legacy/Gen 1 builds, extra browsers, file managers, niche utilities | Varies by app |

### First time in Aurora Store

Aurora Store is where you get apps like Spotify. Its first launch asks a few questions:

1. Tap **Next**. Beside **Installer permission**, tap **Grant**, turn on the switch, then tap the back arrow at the bottom. Android's warning about unknown apps is normal.
2. Beside **External storage access**, tap **Grant**, then **Allow**. Background downloads are optional. Tap **Finish**.
3. Under **Log in using**, choose **Anonymous**. Free apps work without your Google account. If you see an error, tap **Anonymous** again; it can take a few tries.
4. If you picked Spotify or Apple Music in Bike Studio, press **Home** and pick it again; this time Aurora opens its page. Otherwise, search for your app; for Spotify, pick **Spotify: Music and Podcasts**. Tap **Install**. Wait for the download, then tap **Install** again when Android asks.
5. Press **Home**, open your app and sign in with your own account for that service. Music apps are under **Music**; everything else is in **All Apps**. Aurora may still say **Install** even though it worked.

Some apps need Google Play Services and may not run on a Peloton tablet.

### Netflix

It's often on the bike already, and Bike Studio finds it by itself. If not, get it from Aurora Store. If a small Netflix window stays on screen when you press **Home**, setup's [`protect` step](SETUP.md#stop-pelotons-sign-in-screen-from-coming-back) turns that off. To change only that setting, run the [helper command](SETUP.md#run-a-helper-command) `netflix-pip off` from a computer. On a Mac:

```bash
./scripts/bikestudio-ctl netflix-pip off     # or: on, status
```

### YouTube

Google's own YouTube Music app won't sign in without Google Play Services. Riders usually use [SmartTube](https://github.com/yuliskov/SmartTube/releases) for YouTube and [Metrolist](#get-metrolist-for-youtube-music) for YouTube Music.

> **Heads-up:** SmartTube and Metrolist are unofficial. YouTube changes can occasionally require an app update, and using them may conflict with YouTube's Terms of Service.

## Apple Watch, bike computers and Zwift

**Grupetto** is a free app that connects your bike to other devices. It reads the bike's live numbers and shares them over Bluetooth. Install it from **Get Apps → Smart Trainer & Hardware**, then open it to connect.

| You have | What Grupetto adds |
|---|---|
| **Apple Watch** | Your watch can record the bike's power and cadence with your workout. It takes one more step; see [Connect an Apple Watch](#connect-an-apple-watch). |
| **Another sports watch** | The same, if your watch can pair with Bluetooth or ANT+ power sensors. |
| **Bike computer** (Garmin, Wahoo) | Your indoor ride shows up on it with power and cadence, like an outdoor ride with sensors. |
| **Zwift** | Pedaling your bike moves your rider. On a Bike+, Grupetto is also built to let Zwift change the resistance, though we haven't tried that. |
| **Only a heart rate strap** | Nothing you need. Pair the strap right in OpenRide. |

If you have none of these, you can skip Grupetto. OpenRide already shows your numbers, including on top of Netflix. On tablets older than Android 10, OpenRide can't run, so keep Grupetto for your live numbers.

Grupetto also has its own floating numbers. If you use both apps, shrink Grupetto's bar so you only see OpenRide's.

### Connect an Apple Watch

Grupetto broadcasts the bike's numbers, but your watch won't pick them up by itself. With Grupetto open on the bike, choose one:

- **[Bike Studio Watch](https://github.com/jimbasilio/bike-studio-watch):** our own watch app, made for this. It shows power, cadence and heart rate on your wrist, sends your heart rate back to the bike, and saves the ride to Apple Fitness. **It isn't in the App Store yet:** you install it from a Mac with Xcode. A free Apple account works, but you have to reinstall the app every 7 days.
- **Apple's Workout app:** needs watchOS 10 or newer. On the watch, open **Settings → Bluetooth**, pair the bike, then start an **Indoor Cycle** workout. Results are mixed: [one rider got correct power and cadence but the wrong speed, and another saw no power at all](https://github.com/doudar/grupetto/issues/17).
- **Another app from the App Store:** some watch apps, such as the free [CaPowHr](https://apps.apple.com/us/app/capowhr/id6753906103), read indoor bikes over Bluetooth. We haven't tried it with Grupetto.

Pick one. If you paired the bike in the watch's Bluetooth settings, choose **Forget This Device** there before using Bike Studio Watch.

If you just want heart rate on the bike's screen, a Bluetooth strap paired with OpenRide is the simplest way.
