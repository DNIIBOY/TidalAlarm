package com.danielnett.alarm.tidal

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.danielnett.alarm.alarm.AlarmStore
import com.danielnett.alarm.alarm.SleepMode

/**
 * Started by the alarm clock. The system lets an alarm clock open an activity from the background;
 * from here, in the foreground, we hand off to the TIDAL app and close again.
 */
class AlarmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = AlarmStore.get(this)
        val id = intent.getLongExtra(EXTRA_ALARM_ID, -1)
        val alarm = store.alarm(id)
        // Also sets the system alarm for whatever rings next.
        store.onFired(id, wasSnooze = intent.getBooleanExtra(EXTRA_SNOOZE, false))
        if (alarm == null) {
            Log.e(TAG, "Alarm $id fired but no longer exists")
        } else {
            // First: Battery Saver slows TIDAL's start.
            if (alarm.endsSleep) SleepMode.get(this).end()
            // Before TIDAL starts, so the first second isn't silent. With shuffle the service
            // opens TIDAL itself, once it has looked up a random track.
            AlarmVolumeService.start(this, alarm.id)
            if (!alarm.picksRandomTrack && !TidalApp.play(this, alarm.music)) {
                Log.e(TAG, "Alarm fired but TIDAL is not installed")
            }
        }
        finish()
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarmId"
        const val EXTRA_SNOOZE = "snooze"
        private const val TAG = "AlarmActivity"
    }
}
