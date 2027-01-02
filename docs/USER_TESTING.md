# Everyday Rider User Testing & Release Readiness Checklist

A consumer-appliance usability and QA playbook for **Bike Studio** on Peloton Bike and Bike+ tablets.

**North-star acceptance test:**
> Hand the bike to someone who did *not* install Bike Studio. Ask them to start a workout, connect their own headphones, watch or listen to something with live metrics, recover from an interruption, and leave the bike ready for the next person — with **zero verbal instructions**. If they can do that comfortably, independently, and again the next morning, Bike Studio is working like a consumer appliance.

---

## 1. Evidence Tiers (Never Conflate Code Review with Rider Testing)

| Evidence Tier | What It Can Prove | What It Cannot Prove |
|---|---|---|
| **Static / AI Review** | Copy clarity, missing UI states, screenshot drift, developer-jargon leaks, logic regressions. | Whether a real rider discovers, understands, or can comfortably tap a control while pedaling. |
| **Live Device QA** | Navigation, permissions, installs, audio/metrics, persistence across sleep/reboot, recovery. | First-time comprehension or unprompted discoverability by someone unfamiliar with the app. |
| **Observed Beginning Rider** | Discoverability, mental model, hesitation, first wrong tap, seated reach, confidence. | Full hardware matrix coverage across Android versions. |

### Result Codes
- **PASS:** Completes independently within the stated criteria.
- **FRICTION:** Completes independently, but with hesitation, wrong turns, repeated taps, or avoidable confusion.
- **FAIL:** Needs help, abandons the task, hits a dead end, or lands in an incorrect/unsafe state.
- **BLOCKED:** Prerequisite or external service unavailable.
- **NOT TESTED:** No valid evidence collected *(never infer a pass for untested hardware)*.
- **N/A:** Explicitly inapplicable to this tablet/Android version (record reason).

> **Moderator rule:** Never tell a test participant where to tap (e.g., don't say *"Open All Apps and tap + Get Apps"*). Give only the **Rider Task**, and record their **first wrong tap** and **exact words** — those are more diagnostic than any proposed fix.

---

## 2. Lightweight Rider Personas

Test across these three mindsets whenever running observed sessions (include varied seated reach and corrective glasses when possible):

| Persona | Primary Goal |
|---|---|
| **First-time rider** | *"I have 20 minutes before work — tell me what to tap to start a guided workout."* |
| **Entertainment rider** | *"I want Netflix or music, my headphones, and my live cycling numbers."* |
| **Second household rider** | *"My partner set this up — I don't know what any of these apps are called."* |

---

## 3. Mandatory On-Bike Physical Usability Check

**A screenshot cannot pass this section.** Run core daily tasks physically on the bike:
- Seated normally at riding distance, pedaling at an easy cadence, **one hand on the handlebars**.
- Slightly damp fingertip (post-warmup), realistic room lighting/glare, normal glasses if worn.

| Check | Target |
|---|---|
| **Reach** | Frequent controls reachable without standing, leaning dangerously, or letting go with both hands. |
| **Touch accuracy** | ≥9 of 10 intended taps succeed on the first try for Home, top bar, and modal controls. |
| **Legibility** | Critical labels, numbers, and warnings are readable from seated riding distance. |
| **Glanceability** | Rider identifies the primary ride action within 5 seconds. |
| **Accidental input** | Double taps, slight finger drift, and unintended long presses — including a resting hand on the main card mid-ride — cause zero destructive changes. |
| **Status recognition** | Ready / warning / action-needed states are distinguishable by text + icon, not color alone. |
| **Icons** | Check Music, Headphones, All Apps, and the edit and lock badges in both Customize layouts. Verify the icons appear without missing-character boxes and the release notes arrow changes direction when tapped. |
| **Overlay clearance** | Video controls, navigation, and floating metrics remain reachable when shown together. |

---

## 4. P0 Flows — Daily Riding & Appliance Reliability (Release-Blocking)

*(Note: Bike Studio cannot control every third-party app's internal behavior. Log third-party bugs against the responsible app while still verifying whether the rider can recover cleanly to Home.)*

### F1 — First Launch & Ambiguous Starting States
- **Requires:** Live device (test 3 starting states: Bike Studio alone; Grupetto only; OpenRide + Grupetto).
- **Rider task:** *"You have 20 minutes before work. Start a guided workout."*
- **Pass criteria:**
  - Home immediately looks ready with no blocking multi-step onboarding wizard.
  - Rider identifies the right action — or understands plainly what riding app is missing — without being taught app names like "OpenRide" or "Grupetto".
  - Top `Bike Status` pill surfaces the most urgent missing prerequisite (Home setup, critical storage, or missing ride app).

### F2 — Complete Daily Ride (Start, Audio, Metrics, and Finish)
- **Requires:** Physical bike, Bluetooth headphones, active workout.
- **Rider task:** *"Pair your headphones, start a ride with your numbers visible, then end the workout and leave the bike ready for the next rider."*
- **Pass criteria:**
  - Launch preferred ride app from Home in **1 tap**; find an installed streaming app in **≤2 taps**; locate headphone pairing within **10 seconds**.
  - Headphone pill truthfully reflects connected device name in green.
  - Rider can cleanly stop playback, finish the workout, and return to Bike Studio in **1 Home tap**.

### F3 — The Next Morning (Sleep, Overnight Idle, Reboot & Power Cycle)
- **Requires:** Physical bike.
- **Test:** Let bike sleep 35–60 min, then overnight; wake it. Reboot the tablet. Unplug and replug power while idle.
- **Pass criteria:** Bike Studio remains default Home; no unexpected Peloton activation screen, Android launcher chooser, lost favorites, or repeated setup prompts.

### F4 — Accidental Home / Back Mid-Ride
- **Requires:** Physical bike, active workout (class or Netflix + live metrics).
- **Moderator action:** Two minutes into a ride, press **Home**, **Back**, then **Home** twice.
- **Rider task:** *"You accidentally left your workout. Get back to it."*
- **Pass criteria:** Rider returns independently within 15 seconds; no duplicate workout, trapped overlay, inaccessible audio, or unintended loss of progress.

### F5 — Headphones Fail or Audio Conflicts Mid-Ride
- **Requires:** Physical bike, 2 pairs of Bluetooth headphones (or disconnect/reconnect), music + class app.
- **Test:** Pair earbuds → start playback → disconnect & reconnect → swap headset → start with volume muted → switch between music (e.g., Metrolist/Spotify) and a coached class.
- **Pass criteria:** Rider can tell where audio is going, adjust volume, silence competing audio, and recover without rebooting; top-bar headphone status stays truthful.

### F6 — Wi-Fi Disappears (Offline & Mid-Action Drop)
- **Requires:** Live device.
- **Test:** Boot/wake with Wi-Fi off; test Wi-Fi connected with no internet; drop Wi-Fi during a class/stream and during an app update download; restore Wi-Fi.
- **Pass criteria:** Home remains responsive; **Updates** never falsely claims *"up to date"* when checks fail and shows a plain-English Wi-Fi retry message; offline recovery works without rebooting.

### F7 — First-Time Permissions & Denial Recovery
- **Requires:** Fresh install or reset app permissions.
- **Test:** Encounter install-unknown-apps, Bluetooth, overlay, and USB sensor prompts. Deny each once, back out of Android Settings early, then retry.
- **Pass criteria:** Rider understands why permission is needed and how to retry; zero permanent dead ends, prompt loops, or false-success states.

### F8 — "My Bike Isn't Showing My Numbers"
- **Requires:** Physical bike + OpenRide / Grupetto.
- **Test:** Pedal with metrics enabled; test denied USB/sensor permission, missing sensor driver, and both OpenRide + Grupetto overlays enabled simultaneously.
- **Pass criteria:** Working metrics respond live to cadence/resistance changes; rider can tell missing data from a genuine zero, spot duplicate overlays, and reach a working fix via **Bike Status**.

### F9 — Updating Ride Apps & Handling Failed Updates
- **Requires:** Live device.
- **Test:** Run online update check, partial failure (1 app fails, others succeed), mid-download interruption, low-storage failure (blocked before downloading), cancelling Android's installer, self-updating Bike Studio, switching OpenRide Standard/Beta, and an app signed with a different key (`Managed elsewhere`).
- **Pass criteria:** **Updates** shows installed apps only (plus the AfferFree sensor-sharing repair offer when Bike Status detects an older OpenRide sharing sensors with Grupetto, with no general discovery clutter), excludes `Managed elsewhere` apps from the badge count, failed or cancelled updates **never** break an already-working app or Home screen, and `More Apps ↗` opens **Get Apps**.

### F10 — Surviving a Peloton System Update (OTA Recovery + Combined Warnings)
- **Requires:** Live device (simulate Peloton launcher reset, re-enabled Peloton sign-in, and simultaneous `<600 MB` storage warning).
- **Starting state:** Start on the unexpected Peloton login/home screen — not already inside Bike Studio.
- **Pass criteria:**
  - Rider can get back to Bike Studio and restore default Home where possible.
  - Combined warnings surface the most severe issue (critical storage / Home reset) on the top pill.
  - On-bike fixes have direct buttons; computer-only steps explain plainly *"your rides still work — needs a quick one-time step from a computer"* with terminal commands tucked behind **Show computer instructions**.

---

## 5. P1 Flows — Household, Discovery, Customization & Exit Ramp

### F11 — Unprompted App Discovery (Getting Netflix, Spotify, YouTube, or Trainer Apps)
- **Rider task:** *"You'd like to listen to Spotify (or YouTube Music), or connect Zwift on this bike. Show me how you'd get it."* (Do not hint at All Apps or Updates.)
- **Also verify functional states:**
  - Rider checks **Updates** first (`More Apps ↗`) or **All Apps** (`+ Get Apps`) — both open the instant curated **Get Apps** sheet with zero network delay.
  - **Essentials** shows **Aurora Store** first (`Open` if installed, 1-tap `Install` from F-Droid if missing), plus **OpenRide**, **SmartTube** (shows third-party disclosure before first install), and **Metrolist**.
  - **Smart Trainer & Hardware** starts collapsed on casual bikes (and auto-expands when Grupetto, Moonlight, SmartSpin2k, or QZ is installed), with clear Zwift/Rouvy/MyWhoosh keywords in its subtitle.
  - Tapping **QZ** (or Spotify/Apple Music from Music) without Aurora Store installed offers 1-tap Aurora Store install first, then deep-links into Aurora Store.
  - Newly installed apps auto-sort into their category in **All Apps**.

### F12 — "My Spouse Used the Bike" (Shared Household Handoff)
- **Test:** Rider A edits favorites, connects their earbuds, starts Netflix, and walks away. Rider B wakes the bike with different headphones and wants a coached class.
- **Pass criteria:** Rider B starts independently, sees whose headphones are connected, understands shared layout changes, and doesn't accidentally wipe Rider A's setup.

### F13 — "I'm Lost — Get Me Out of Here" (Universal Escape)
- **Test:** Drop the rider into Android Settings, Aurora Store, an installer prompt, an unfamiliar dialog, a frozen third-party app, and the Restore Peloton dialog.
- **Rider task:** *"Get back to your bike home screen without changing anything."*
- **Pass criteria:** Rider reliably escapes back to recognizable Bike Studio Home without accidentally completing a restore or altering system settings. Opening **Android app settings…** from the options menu and pressing Back returns cleanly to Bike Studio Home.

### F14 — Customizing the Home Screen (Invariants & Recovery)
- **Rider task:** *"Someone rearranged your Home screen. Put Netflix back where you can easily reach it."*
- **Invariants:**
  - Cancel restores the exact prior layout; Home/Back during editing behaves predictably.
  - Start fresh or upgrade from a version without wallpaper settings. Before opening Customize, check that Northern lights is visible behind Glass tiles and the flywheel is spinning. An upgrade must keep the same app choices. Change only the wallpaper and verify automatically selected favorites stay automatic.
  - Preview all four scenes in both layouts. Check Glass and Solid on Home and in All Apps. Keep the labels legible, icons sharp and All Apps locked in the bottom right while editing.
  - Save Glass with a landscape, restart Bike Studio and open All Apps immediately. Leave it open while the picture loads. The glass and picture should match what you see if you close and reopen All Apps.
  - Save Classic with Solid tiles and Flywheel off. Restart and check that all three choices persist. Switch scenes quickly and try Reset to defaults. Cancel and Back must restore the saved look. Save the reset and check that Northern lights, Glass and the spinning flywheel return after restart.
  - Switching between 3 and 5 favorites preserves selections; saved layout survives sleep & reboot.
  - With multiple games enabled in OpenPelo Streams, check that each has its own name and icon in **All Apps**. Pin two games to Home, change one, and verify the other still opens the correct game.
  - Check **All Apps** with the bike's class app enabled and launchable. **Peloton** and the separately installed **Peloton App** should open their own apps and only appear on Home if pinned. Verify the stock tile disappears when disabled, the separate app remains available and Peloton's system screens stay hidden.
  - Uninstalling a pinned app (or primary Hero app) falls back cleanly with zero broken tiles.
  - Long-press on the main card, a Home tile, or an All Apps tile opens the same Bike Studio options sheet; no long-press ever opens an Android system screen directly. Cancel or tapping outside returns with no change, picking an app already on Home swaps their spots automatically, Replace / Change main card / Remove all offer Undo, and **All Apps** always remains reachable.

### F15 — Low Storage Resolution (End-to-End)
- **Rider task:** *"The bike says it is running low on space. Free up enough room to update your riding app without losing anything important."*
- **Pass criteria:** Rider reaches Storage Settings from Bike Status, identifies replaceable downloads/cache, returns to Bike Studio, sees the warning clear once headroom recovers, and completes the update.

### F16 — Returning to Stock Peloton (Interruptions & Resale Distinction)
- **Test:** Accidental entry + Cancel; complete Step 1 (**Enable Peloton App**, plus **Enable Peloton System Screen** when it shows) → press Back and verify Step 2 (**Open Home Screen Picker**) automatically reappears ready to tap; test both a bike with only the Peloton app disabled and one with both packages disabled; test choosing "Just once" vs. "Always"; test reboot after restore; test switching back to Bike Studio afterward.
- **Resale note:** Confirm riders understand restoring Peloton Home preserves their personal accounts/apps/downloads (a seller still needs to sign out or factory reset before selling).

---

## 6. Hardware Compatibility Matrix

Record real device coverage for every release — **never infer a pass** for untested hardware:

| Hardware / OS | Mandatory Focus |
|---|---|
| **Bike Gen 2 (Android 7, 21.5")** | Grupetto hero fallback, no OpenRide/AfferFree confusion, legacy Settings/installer, 2 GB RAM responsiveness. |
| **Bike Gen 3 / Early Bike+ (Android 8–9)** | Grupetto + AfferFree sensor path, legacy Home picker, overlay permissions. |
| **Bike Gen 2 (Android 11, 21.5")** | Stripped system fonts (bundled vector icons render cleanly with zero missing-glyph boxes), OpenRide compatibility, tight storage headroom. |
| **Bike+ `TTR01` (Android 10–11, 23.8")** | Full ride, streaming, music, metrics, Bluetooth, protection, OTA recovery, and restore lifecycle. |
| **Newer Bike+ `g700` (Android 13, 23.8")** | Modern Bluetooth/notification permissions, installer restrictions, background services, sleep/wake. |

---

## 7. Release Gate & Test Log Template

| Cadence | Required Coverage |
|---|---|
| **Every release candidate** | On-bike physical check + F1–F6, F8–F10 (applicable P0s) + Static Hygiene Check (Appendix A). |
| **When relevant area changes** | F7 (permissions), F11 (app discovery), F14 (customize), F15 (storage), F16 (restore). |
| **Before major releases** | Full hardware matrix, overnight idle (F3), household handoff (F12), and 3–5 observed rider sessions. |

**Block ship if:** any applicable P0 fails; rider can get trapped away from Home; a protected bike wakes to Peloton activation; a change loses layout/workout state; a failed update breaks Home or an existing ride app; or a required P0 hardware check is unreviewed `NOT TESTED`.

```markdown
| Build / Tag | Bike / Android | Flow | Evidence Tier | Result | First Wrong Tap / Notes |
|---|---|---|---|---|---|
| v0.9.9 | Bike+ TTR01 / Android 10 | F11 | Live Device QA | PASS | ... |
```

---

## Home Music

- **First-time setup:** clear Bike Studio's data and turn notification access off for Bike Studio and OpenRide. Tap Music, choose an app, start a song, and press Home. Verify the setup offer appears once, lists both apps, and updates after one visit to the settings list. Choose **Not now** on a second run and verify it doesn't reappear by itself, while **⋯** still offers it.
- With no music app installed, verify Music asks **What do you use for music?** With Aurora Store installed, pick Spotify, go Home, then pick Apple Music. Verify each shows the short Aurora steps, then opens to **that** app's page. Install one and return Home; verify Bike Studio offers to open it. The same steps also show once from **+ Get Apps**.
- On a bike where Aurora Store has never been opened, follow only the on-screen steps and verify a new rider can install a music app, sign in, and start it from Music. Check the steps still match Aurora's current screens.
- **YouTube Music rider:** on a bike without Metrolist, tap **Music → YouTube Music** and follow only the screens. Verify Metrolist installs, the rider finishes all 6 welcome steps, and each return Home shows the next step until a song plays. Stop partway through the welcome steps once and verify **Finish setting up Metrolist** appears. Also cancel Android's install prompt, try with Wi-Fi off, and close the screen mid-download; verify each can be retried. Repeat once following only `AGENTS.md`.
- Start a song in Metrolist, Spotify, or SiriusXM and return Home. Verify title, artwork, pause/resume, next/previous where supported, and the Open app action.
- Verify the header positions stay stable when a long song title changes to a short title. Controls are at least 56 dp, and Next is omitted when space is tight.
- With a track showing, make the header crowded (updates available, long Bluetooth headphone name, or larger system font). Verify the Music pill shrinks and the date and clock stay fully visible.
- Pause music, launch Netflix, start a show, and return Home. Verify the music title remains if its session is still active, and Netflix never appears.
- Start music from Home, open OpenRide and verify its MiniPlayer shows the same song. Pause it there, return Home, and verify the pill shows it paused. Revoke Bike Studio notification access and verify the Music pill still opens the chosen app.
- Repeat the permission, layout and Metrolist install checks on Android 7 and Android 10. Android 7.0 doesn't recognize GitHub's download servers by itself, so also install or update one app from **Updates** there. An emulator works if no bike is available; raise its app memory limit (`dalvik.vm.heapgrowthlimit`) to a tablet's value first, or Metrolist runs out of memory.
- On a bike where Aurora Store has never been opened, pick Spotify. After Aurora's welcome screens it shows its front page; verify pressing Home and picking Spotify again opens Spotify's page.

## Appendix A — Static Copy & Hygiene Check (Pre-Release)

Verify no rider-facing UI string leaks developer jargon (`adb`, `pm `, `HTTP`, `API`, `GitHub`, `APK`, `changelog`, `Plugin UI`) outside intentional collapsed **Show computer instructions** disclosures or internal constants, and that Home surfaces do not use `"App info"` or `"primary app"`:

```bash
grep -rnE '"[^"]*(adb |pm |HTTP|API |GitHub|APK|changelog|Plugin UI|App info|primary app)' app/src/main/java \
  | grep -vE 'api\.github|USER_AGENT|fullChangelogRegex|command = |openIntent\('
```

*(Also confirm README screenshots in `docs/images/` match the build tag being tested so documentation never contradicts the live UI.)*
