# TidalAlarm

An Android alarm clock that wakes you up with music from TIDAL.

At the alarm time, the app opens the track, album or playlist in the official TIDAL app, which plays it in full length on your own subscription. A full-screen alarm page shows over the lock screen with **Snooze** and **Stop**.

## Features

- Multiple alarms, each with its own time, music, shuffle setting and snooze length
- Recurring alarms on chosen weekdays, or one-off alarms on a specific date
- Skip a recurring alarm on specific days: "Skip next" on the alarm list, or pick dates in the editor
- Music picker: search TIDAL, your playlists, your favourite tracks and albums, or paste a share link
- Snoozed alarms show a notification with a countdown and **Cancel snooze**; it comes back if swiped away
- **Sleep**: Do Not Disturb and Battery Saver on, Glyph lights off (Nothing phones), from the app or a Quick Settings tile; alarms can end it when they ring
- Alarms work with the app closed and the phone locked
- Alarms are set again after a reboot (once the phone has been unlocked) or an app update
- Plays at your alarm volume: the music volume is raised while the alarm plays and put back when the music stops, so it works on a muted phone
- Full-screen alarm page over the lock screen with the song and cover TIDAL is playing, plus an "Alarm playing" notification with a Stop button
- If TIDAL can't start, the phone's alarm sound plays instead

## Requirements

- Android 15 or newer (minSdk 35)
- The [TIDAL app](https://play.google.com/store/apps/details?id=com.aspiro.tidal), logged in with a subscription
- A TIDAL developer app from the [TIDAL Developer Platform](https://developer.tidal.com/), with:
  - a redirect URI, for example `https://localhost/alarm-login` (it never has to exist; the app intercepts it)
  - the scopes `user.read`, `search.read`, `playlists.read` and `collection.read`

## Setup

Add your TIDAL app credentials to `local.properties` in the project root (this file is git-ignored):

```properties
tidal.clientid=YOUR_CLIENT_ID
tidal.redirecturi=https://localhost/alarm-login
# Optional:
tidal.clientsecret=YOUR_CLIENT_SECRET
tidal.scopes=user.read search.read playlists.read collection.read
```

The redirect URI must match the one on the developer platform exactly.

Then build and install:

```sh
./gradlew :app:installDebug
```

## Usage

1. Tap **+** to add an alarm: pick a time, the days it repeats (or a date for a one-off alarm), and the music.
2. Searching works right away. To pick from your own playlists and favourites, log in to TIDAL from the picker or the account screen.
3. The alarm list shows anything missing for alarms to work. The first time, allow:
   - **Display over other apps**: Android only lets an app open other apps from the background with this permission.
   - **Notifications**: for the "Alarm playing" notification and its Stop button.
   - **Notification access**: lets the alarm page read TIDAL's media session to show the song playing. TIDAL doesn't let other apps connect to its media browser. Without it, the page shows the alarm's own music.

**Test** in the editor plays the chosen music right away.

### Sleep

**Sleep** turns on Do Not Disturb and Battery Saver at bedtime, and turns off the Glyph lights on Nothing phones. Switch it on from the alarm list or the **Sleep** Quick Settings tile. An alarm with **End Sleep** turns it all back when it rings. Sleep needs:

- **Do Not Disturb access**, from the alarm list.
- For Battery Saver and the Glyph lights, a permission that Android only grants from a computer with USB debugging:

  ```sh
  adb shell pm grant com.danielnett.alarm android.permission.WRITE_SECURE_SETTINGS
  ```

## How it works

- `AlarmStore` keeps the alarms in `alarms.json`. `AlarmScheduler` always sets one `AlarmManager.setAlarmClock` alarm, for whatever rings next; when it fires, the next one is set.
- The alarm opens `https://tidal.com/browse/<track|album|playlist>/<id>?play=true` in the TIDAL app, which starts the music.
- The music picker uses the [TIDAL API](https://tidal-music.github.io/tidal-api-reference/).
- `AlarmVolumeService` raises the music volume to the alarm volume's level and shows the alarm page. It also binds TIDAL's player service with `BIND_INCLUDE_CAPABILITIES`. On Android 15 an app needs a foreground capability to get audio focus, and TIDAL starting behind the lock screen doesn't have it; the binding lends it ours. If TIDAL still isn't playing after 20 seconds, the phone's alarm sound plays instead. The volume is restored when the music stops.
- `AlarmRestoreReceiver` sets the saved alarm again after a reboot or app update.
- `SnoozeNotification` shows the snoozed alarm. Its delete intent posts it again, since Android 14+ lets users swipe away ongoing notifications.
- `SleepMode` turns on the app's own Do Not Disturb rule with `setInterruptionFilter`: Android 15 gives each app one rule, which copies your Do Not Disturb settings. It writes the global settings `low_power` (Battery Saver) and, on Nothing phones, `led_effect_enable` (Glyph lights), which needs `WRITE_SECURE_SETTINGS`.

## Limitations

- The TIDAL SDK player can't be used: TIDAL's `trackManifests` endpoint returns HTTP 500 for third-party client IDs, and TIDAL has said full-length playback is not allowed for external apps. Playback therefore goes through the official TIDAL app.
- The `?play=true` link is undocumented TIDAL behavior and may change with TIDAL app updates.
- TIDAL's links can't shuffle, so **Shuffle** plays one random track from the album or playlist, picked through the TIDAL API when the alarm rings (from its first 200 tracks). Without network, it plays the album or playlist from the top.
- After a reboot, the alarm is only restored once the phone has been unlocked for the first time.
- Force-stopping the app in Settings cancels its alarms until the app is opened again.
- If Do Not Disturb blocks media, TIDAL will be silent. The fallback alarm sound uses the alarm channel, which Do Not Disturb allows by default.
- Since Android 15, apps can't turn off the Do Not Disturb you switch on yourself. An alarm can only end the Do Not Disturb that **Sleep** turned on.

## License

[MIT](LICENSE)
