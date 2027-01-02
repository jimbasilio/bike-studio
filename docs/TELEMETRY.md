# Usage metrics in Bike Studio

Bike Studio can send anonymous usage metrics. Sharing is **off until you say yes**. The app asks once on Home, and you can change your mind anytime.

We use these counts to see which Peloton tablet models and Android versions are active, whether on-bike updates work reliably, and which home screen features are worth improving. That is all it is for.

## Turning it on or off

Open **Bike Status** on the top bar and scroll to **Privacy → Share usage metrics**.

- **Off by default:** Nothing is sent until you tap **Share usage metrics**. Choosing **No thanks** or pressing Back dismisses the one-time prompt permanently, and Bike Studio never asks again.
- **Instant stop:** Turning the switch off stops sending immediately and clears any events still queued in memory. Nothing is saved to disk.

## Who processes it

Usage metrics go to [Aptabase](https://aptabase.com) (US region, `https://us.aptabase.com/api/v0/events`) using a lightweight built-in client with zero third-party SDKs.

- Events within a single visit share a temporary random session ID that resets after 1 hour idle and is never tied to a person or tablet.
- Per [Aptabase's privacy policy](https://aptabase.com/privacy), US-region data is processed and stored in the United States, and IP addresses are processed in memory only (for approximate country/daily uniqueness) and are never stored. Bike Studio has no access to IP addresses.

## What is collected

Every event carries a UTC timestamp, temporary session ID, and standard environment properties: app version, build number, Android OS version, tablet hardware model (for example `PLTN-TTR01`), language tag, SDK label (`bike-studio@<version>`), and whether it is a debug/development build.

Every custom property comes from a fixed list — never free text and never arbitrary third-party package names.

| Event | Properties | Why |
| --- | --- | --- |
| `telemetry_enabled` | `source`: `first_run`, `bike_status` | How riders opt in |
| `app_started` | `trigger`: `cold`, `resume`<br>`guard_state`: `protected`, `partial`, `needs_setup`<br>`has_openride`: `true`, `false`<br>`has_grupetto`: `true`, `false`<br>`home_layout`: `three_apps`, `five_apps`<br>`wallpaper`: `classic`, `alpine_pass`, `canyon_highway`, `coast_road`, `northern_lights`<br>`glass`: `true`, `false`<br>`flywheel`: `true`, `false`<br>`beta_updates`: `true`, `false` | Active tablet models, Android versions, sleep-protection adoption, and Home layout preferences (sent at most once per 1-hour session) |
| `hero_launched` | `bucket`: `openride`, `openride_beta`, `grupetto`, `streaming`, `ride_sim`, `other` | Which general ride flow riders launch from the main card |
| `app_install` | `app_id`: curated slug (`bike_studio`, `openride`, `openride_beta`, `grupetto`, `grupetto_beta`, `afferfree`, `smarttube`, `metrolist`, `moonlight`, `obtainium`, `droidify`, `aurora_store`, `smartspin2k`, or `other`)<br>`kind`: `update`, `install`<br>`result`: `succeeded`, `cancelled`, `failed` | Whether on-bike app updates and installs succeed across tablet models |
| `update_check_failed` | `reason`: `rate_limit`, `network`, `server` | Catching update-server rate limits or connection issues on manual Refresh |
| `safe_mode_entered` | `reason`: `crash_loop`, `startup_error` | Catching startup regressions if Safe Mode opens (only sent if already opted in) |

## What is never sent

- Names, emails, accounts, advertising IDs, or persistent device identifiers (no Android ID or serial number)
- Arbitrary third-party apps you installed outside the supported list
- Bluetooth headphone names, Wi-Fi names/IPs, songs, artists, or shows watched
- Ride telemetry (power, cadence, heart rate, resistance, or workout history)
- File paths, error messages, or stack traces

## Building from source

Debug builds and local `-dev.*` test builds automatically tag events as `isDebug = true` so they never mix with production counts. To compile without any Aptabase key, pass `-PaptabaseAppKey=""` to Gradle (or set `APTABASE_APP_KEY=""`).

The full implementation lives in [StudioAnalytics.kt](../app/src/main/java/io/github/jimbasilio/bikestudio/StudioAnalytics.kt). Questions or concerns? [Open an issue](https://github.com/jimbasilio/bike-studio/issues).
