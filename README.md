# Bike Studio

### Your Peloton still rides without the subscription.

Take free classes. Watch Netflix with your numbers on screen. Play your own music. Bike Studio puts it all on one simple home screen, and an AI assistant sets it up for you.

![Bike Studio's home screen: a big Take a Class button, Netflix and other apps beside it, and music along the top](docs/images/home.png)

**[Set it up](#set-it-up)** · free · no rooting · go back to Peloton's screen anytime

## What you get

- **Free classes.** Tap **Take a Class** to open [OpenRide](https://github.com/digitalducktape/OpenRide): free cycling classes, your live numbers, games you play by pedaling, and a history of every ride.
- **Your shows.** Start a ride, then open Netflix. Your numbers float on top.
- **Your music.** Start a song on the home screen, and it's still there when you ride.
- **Make Home yours.** Home starts with Northern lights and Glass tiles. [Change the wallpaper, tiles or spinning wheel](docs/USING.md#make-the-home-screen-yours) in **Customize**.
- **Updates on the bike.** New versions of Bike Studio and OpenRide install from the **Updates** button. No computer needed.

## Set it up

You need a normal Mac or Windows PC, a USB cable that carries data, and an AI app that can work on your computer: Claude, ChatGPT or Google Antigravity. [Which one should I use?](docs/SETUP.md#pick-an-ai-app)

No coding tools needed. If your computer is missing something, the AI gets it for you.

**1. Plug your computer into the bike.** On a Bike+, use the open port at the bottom and leave the middle cable where it is.

![Back of a Bike+ screen: leave the middle cable plugged in and use the open USB-C port below it](docs/images/bike-plus-usbc.jpg)

**2. Paste this into your AI app:**

```text
Set up Bike Studio on my Peloton. Download and unzip https://github.com/jimbasilio/bike-studio/archive/refs/heads/main.zip, then follow its AGENTS.md. I have a normal computer with no coding tools, so do the technical parts for me. Ask me before you change anything.
```

**3. Answer a few questions.** It shows you what to tap, asks how you like to ride and what music you use, then does the rest.

**4. Unplug and ride.** Your assistant can switch to Wi-Fi early on, so you can put the cable away and finish from the bike.

No AI app? [Set it up yourself](docs/SETUP.md#set-it-up-without-ai) with a point-and-click app.

## Good questions

**Can I go back?** Yes. On the bike, open **Bike Status → Restore Original Peloton Home**. Nothing from Peloton is deleted.

**Does this cancel my membership?** No. Billing is between you and Peloton, so cancel with them if you want to stop paying.

**Can I still take Peloton's own classes?** If you leave Peloton enabled and your bike lets other apps open it, tap **All Apps → Peloton**. The recommended sleep/wake protection turns it off. You can [restore Peloton Home](docs/HELP.md#go-back-to-pelotons-home-screen) anytime.

**Will it work on my bike?** It's tested on the Bike+. It's also built for the original Bike's touchscreen, but nobody has confirmed that yet. OpenRide needs Android 10 or newer; your assistant checks before it installs anything.

**Can I use my Apple Watch, heart rate strap or Zwift?** Yes.

- **Heart rate strap:** pair it right in OpenRide.
- **Zwift:** add [Grupetto](https://github.com/doudar/grupetto), a free app on the bike that connects it to other devices. Pedaling then moves your rider.
- **Apple Watch:** you need Grupetto on the bike and a way for your watch to read it. [See your options](docs/USING.md#connect-an-apple-watch).

## More help

- [Using Bike Studio](docs/USING.md): music, streaming apps, Apple Watch and Zwift, and changing your home screen
- [Fix a problem](docs/HELP.md): missing numbers, Peloton's screen coming back, storage, going back
- [Setup details](docs/SETUP.md): cables, Wi-Fi, and setup without AI
- [Technical details](docs/TECHNICAL.md): tested hardware, security and building from source
- [Usage metrics & privacy](docs/TELEMETRY.md): optional anonymous metrics (off until you agree) and everything sent or never sent

Stuck? [Open an issue](https://github.com/jimbasilio/bike-studio/issues).

## Support

Bike Studio is free. If it saved you some money or made your rides better, you can [leave a tip on PayPal](https://paypal.me/jimbasilio).

---

Bike Studio is a free, independent project under the [MIT License](LICENSE). It is **not affiliated with, authorized, or endorsed by Peloton Interactive, Inc.**; "Peloton" is their trademark, used here only to describe the hardware. It comes as-is, without warranty, and you use it at your own risk. Please don't contact Peloton Support about it.
