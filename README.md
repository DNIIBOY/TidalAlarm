# TidalAlarm

An Android alarm clock that wakes you up with a song from TIDAL.

At the alarm time, the app opens the track in the official TIDAL app, which plays it in full length on your own subscription. A full-screen alarm page shows over the lock screen with **Snooze (9 min)** and **Stop**.

## Features

- Alarm works with the app closed and the phone locked
- Alarm is set again after a reboot (once the phone has been unlocked) or an app update
- Plays at your alarm volume: the music volume is raised while the alarm plays and put back when the music stops, so it works on a muted phone
- Full-screen alarm page over the lock screen, plus an "Alarm playing" notification with a Stop button

## Requirements

- Android 15 or newer (minSdk 35)
- The [TIDAL app](https://play.google.com/store/apps/details?id=com.aspiro.tidal), logged in with a subscription
- A TIDAL developer app from the [TIDAL Developer Platform](https://developer.tidal.com/), with:
  - a redirect URI, for example `https://localhost/alarm-login` (it never has to exist; the app intercepts it)
  - the scopes `user.read` and `playback`

## Setup

Add your TIDAL app credentials to `local.properties` in the project root (this file is git-ignored):

```properties
tidal.clientid=YOUR_CLIENT_ID
tidal.redirecturi=https://localhost/alarm-login
# Optional:
tidal.clientsecret=YOUR_CLIENT_SECRET
tidal.scopes=user.read playback
```

The redirect URI must match the one on the developer platform exactly.

Then build and install:

```sh
./gradlew :app:installDebug
```

## Usage

1. Open the app and log in to TIDAL.
2. Enter a track ID: the number at the end of a TIDAL share link, `https://tidal.com/browse/track/<id>`.
3. Pick a time and tap **Set alarm**. The first time, allow:
   - **Display over other apps**: Android only lets an app open other apps from the background with this permission.
   - **Notifications**: for the "Alarm playing" notification and its Stop button.

**Play in TIDAL now** plays the track right away, for testing.

## How it works

- `AlarmManager.setAlarmClock` fires an activity that opens `https://tidal.com/browse/track/<id>?play=true` in the TIDAL app, which starts the track.
- `AlarmVolumeService` raises the music volume to the alarm volume's level and shows the alarm page. It also binds TIDAL's player service with `BIND_INCLUDE_CAPABILITIES`. On Android 15 an app needs a foreground capability to get audio focus, and TIDAL starting behind the lock screen doesn't have it; the binding lends it ours. If TIDAL still isn't playing after 20 seconds, the phone's alarm sound plays instead. The volume is restored when the music stops.
- `AlarmRestoreReceiver` sets the saved alarm again after a reboot or app update.

## Limitations

- **The TIDAL player SDK path does not play.** The app also logs in and plays through the [TIDAL Android SDK](https://github.com/tidal-music/tidal-sdk-android) player, but TIDAL's `trackManifests` endpoint currently returns HTTP 500 for third-party client IDs, and TIDAL has said full-length playback is not allowed for external apps. Playback therefore goes through the official TIDAL app.
- The `?play=true` link is undocumented TIDAL behavior and may change with TIDAL app updates.
- After a reboot, the alarm is only restored once the phone has been unlocked for the first time.
- Force-stopping the app in Settings cancels the alarm.
- If Do Not Disturb blocks media, TIDAL will be silent. The fallback alarm sound uses the alarm channel, which Do Not Disturb allows by default.

## License

[MIT](LICENSE)
