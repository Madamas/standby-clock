# StandBy Clock

An iPhone-style StandBy mode for Android. Turn the phone sideways and it becomes a bedside
clock with widgets. Built for (and tested on) a Pixel 9 Pro XL running Android 17.

![Clock and today's calendar](docs/screenshots/01-clock-calendar.png)

| | |
| --- | --- |
| ![Analog clock and weather](docs/screenshots/02-analog-weather.png) | ![Next event and Now playing](docs/screenshots/03-now-playing.png) |
| ![World clock and 5-day forecast](docs/screenshots/04-world-forecast.png) | ![Battery and month calendar](docs/screenshots/09-month-battery.png) |
| ![Big clock](docs/screenshots/05-big-clock.png) | ![Big clock, stacked style](docs/screenshots/06-big-clock-stacked.png) |
| ![Photos page](docs/screenshots/07-photos.png) | ![Night mode](docs/screenshots/08-night.png) |

<p>
  <img src="docs/screenshots/10-settings-home.png" alt="Settings" width="320">
  <img src="docs/screenshots/11-settings-appearance.png" alt="Appearance settings" width="320">
</p>

<sub>Screenshots use the debug build's demo mode: the time, events, weather, music and photo are made up.</sub>

## Features

- **Three modes:** auto whenever the phone is landscape, auto only while charging + landscape,
  or on demand from the Quick Settings tile / notification (with pause and resume).
- **Don't start over these apps:** pick apps (videos, games, maps) that keep auto-start away
  while they're on screen. Uses Android's Usage access, only checked when the phone is held sideways.
- **Pages:** two swipeable widget stacks, a photo slideshow, and a full-screen clock
  (bold, stacked, outline or analog) in a choice of fonts.
- **Widgets:** digital and analog clock, today's calendar, month calendar, next event, weather
  now + hourly (with rain alerts and air quality), 5-day forecast, battery, next alarm,
  now playing (full-size album art, controls, wavy progress), world clock (your cities), date.
- **Smart rotate:** stacks switch to the most useful widget, and hold Now playing while music plays.
- **Night mode:** dim red display, automatic from the light sensor, on a schedule, or with
  Do Not Disturb / Bedtime mode. Optionally goes fully black until touched or moved.
- **Photos from the phone or from Immich:** a phone album, or one [Immich](https://immich.app/) album
  through its shared link (password-protected links work too). The app only sees that album and
  keeps the last 200 photos for when the server can't be reached. Tested with Immich v3.4.2.
- **Sunrise:** warm light that brightens the screen before your next alarm.
- **Privacy:** event names, songs and notification text stay hidden while the phone is locked.
- **Notification banners** (optional) for new notifications.
- **Double-tap** to switch night mode or blank the screen.
- **Screen care:** burn-in pixel shift, perceptual brightness, low refresh rate when idle,
  dots that fade, screen off when face-down, sleep on battery after a timeout.
- **Material You** colours in settings and as the default accent.
- **English and Ukrainian**, with Android's per-app language setting.
- **In-app updates** from this repository's releases.

## Data and credits

- Weather and air quality: [Open-Meteo.com](https://open-meteo.com/), licensed
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The app uses Open-Meteo's free,
  non-commercial tier: about one forecast and one air-quality request per 30 minutes while
  StandBy is on screen, well inside its limits. Selling the app or adding ads would need a paid
  Open-Meteo plan.
- Air quality data: [Copernicus Atmosphere Monitoring Service](https://atmosphere.copernicus.eu/),
  via Open-Meteo.
- City search: [GeoNames](https://www.geonames.org/), licensed
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), via Open-Meteo.

The app credits Open-Meteo on every widget that shows its data and links all sources under
Settings → Weather, calendar & units.

## Install

Get `StandByClock-vX.Y.Z.apk` from [Releases](../../releases/latest).

### On the phone

Open the APK from your browser or Files app and allow installing unknown apps when asked.
If Google Play Protect offers to scan the app, **Scan app** is fine: it sends the APK to Google
for checking.

Some phones refuse with **"Install unsuccessful"** (or "App not installed") and no way to continue. That's Play Protect's
[enhanced fraud protection](https://developers.google.com/android/play-protect/warning-dev-guidance):
it blocks apps installed from a browser, messaging app or file manager when they ask for
sensitive permissions, and StandBy Clock asks for notification access (for Now playing and
notification banners). Install it from a computer with adb instead (below). Installs over adb
aren't blocked.

### From a computer with adb

1. **Get adb**, part of Google's
   [SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools):
   - **macOS:** `brew install --cask android-platform-tools`, or download the zip and unpack it.
   - **Linux:** your distribution's package (`sudo apt install adb` on Debian/Ubuntu,
     `sudo dnf install android-tools` on Fedora, `sudo pacman -S android-tools` on Arch), or the zip.
   - **Windows:** `winget install Google.PlatformTools`, or download the zip and unpack it
     (then run `.db.exe` from that folder).
2. **Turn on USB debugging** on the phone: Settings → About phone → tap **Build number** seven
   times, then Settings → System → Developer options → **USB debugging**.
3. **Connect the phone** by USB, run `adb devices` and accept the "Allow USB debugging?" prompt
   on the phone. The phone should then be listed as `device`.
4. **Install** (the same command updates an existing copy and keeps its settings):

   macOS / Linux:

   ```sh
   adb install -r ~/Downloads/StandByClock-vX.Y.Z.apk
   ```

   Windows (PowerShell):

   ```powershell
   adb install -r "$env:USERPROFILE\Downloads\StandByClock-vX.Y.Z.apk"
   ```

   No cable? On Android 11 and later, Developer options → **Wireless debugging** → **Pair device
   with pairing code**, then on the computer `adb pair IP:PORT` (enter the code) and
   `adb connect IP:PORT` with the address shown on that screen.

If adb says `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, the installed copy was signed with a different
key (for example a debug build). Uninstall it first with `adb uninstall app.standbyclock`;
this removes its settings.

### Updates

Settings → **Updates** checks this repository's releases and installs new versions in the app.
On a Pixel 9 Pro XL (Android 17) where Play Protect blocked the first install from the Files app,
in-app updates still installed fine, so adb is only needed once. If Android does block an update,
the app says so: update with the adb command above instead.

## Build

Requirements: JDK 21+ (CI uses 25) and the Android SDK (Android Studio installs both).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # install on a connected phone
./gradlew testDebugUnitTest    # unit tests
```

### Screenshots

Debug builds can open StandBy in demo mode with made-up content and a fixed time, e.g.:

```sh
adb shell am start -n app.standbyclock/.StandByActivity --ez demo true \
  --es page Widgets --es left DigitalClock --es right CalendarToday
```

`page` is `Widgets`, `Photos` or `BigClock`; `left`/`right` are widget names
(see `WidgetType`); `style` picks the big clock style; `--ez force_night true` shows night mode.

## Versioning and releases

Versions follow [semantic versioning](https://semver.org/): `MAJOR.MINOR.PATCH`, tagged `vX.Y.Z`.
The version is never edited by hand; it comes from the tag
(`versionCode` = `MAJOR*10000 + MINOR*100 + PATCH`).

To release, either:

- **Actions → Release → Run workflow**, choosing `patch`, `minor` or `major`.
  The next version is calculated from the latest tag.
- or push a tag yourself: `git tag v1.2.3 && git push origin v1.2.3`.

The workflow builds a signed APK and publishes it as a GitHub release with generated notes.
Every push to `main` and every pull request runs unit tests, lint and a debug build (**CI** workflow).
All versions (Gradle, libraries, GitHub Actions by commit SHA, JDK, runner) are pinned;
Dependabot proposes updates weekly.

### Signing secrets

Release builds are signed with a key that is **not** in this repository. The Release workflow
expects these repository secrets:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | the `.jks` keystore, base64-encoded |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_STORE_PASSWORD` | keystore password |
| `SIGNING_KEY_PASSWORD` | key password |

Keep a backup of the keystore: without it, new releases can't install over existing copies.
