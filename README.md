# StandBy Clock

An iPhone-style StandBy mode for Android. Turn the phone sideways and it becomes a bedside
clock with widgets. Built for (and tested on) a Pixel 9 Pro XL running Android 17.

## Features

- **Three modes:** auto whenever the phone is landscape, auto only while charging + landscape,
  or on demand from the Quick Settings tile / notification.
- **Pages:** two swipeable widget stacks, a photo slideshow, and a full-screen clock
  (bold, stacked, outline or analog).
- **Widgets:** digital and analog clock, today's calendar, month calendar, next event, weather
  now + hourly, 5-day forecast, battery, next alarm, now playing (with controls), world clock, date.
- **Smart rotate:** stacks switch to the most useful widget, and hold Now playing while music plays.
- **Night mode:** dim red display, automatic from the light sensor or on a schedule.
- **Screen care:** burn-in pixel shift, perceptual brightness, dots that fade, screen off when face-down,
  sleep on battery after a timeout.
- **Material You** colours in settings and as the default accent.
- **English and Ukrainian**, with Android's per-app language setting.

Weather data comes from [Open-Meteo](https://open-meteo.com/) (free, no account).

## Install

Download the latest `StandByClock-vX.Y.Z.apk` from
[Releases](../../releases) and open it on the phone (allow installing from your browser/files app).

## Build

Requirements: JDK 21 and the Android SDK (Android Studio installs both).

```sh
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug      # install on a connected phone
```

## Versioning and releases

Versions follow [semantic versioning](https://semver.org/): `MAJOR.MINOR.PATCH`, tagged `vX.Y.Z`.
The version is never edited by hand; it comes from the tag
(`versionCode` = `MAJOR*10000 + MINOR*100 + PATCH`).

To release, either:

- **Actions → Release → Run workflow**, choosing `patch`, `minor` or `major`.
  The next version is calculated from the latest tag.
- or push a tag yourself: `git tag v1.2.3 && git push origin v1.2.3`.

The workflow builds a signed APK and publishes it as a GitHub release with generated notes.
Every push to `main` and every pull request also runs a debug build (**CI** workflow).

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
