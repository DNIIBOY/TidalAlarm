package com.danielnett.alarm.tidal

import android.app.Activity
import android.os.Bundle
import android.util.Log

/**
 * Started by the alarm clock. The system lets an alarm clock open an activity from the background;
 * from here, in the foreground, we hand off to the TIDAL app and close again.
 */
class AlarmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TidalApp.onAlarmFired(this)
        val trackId = intent.getStringExtra(EXTRA_TRACK_ID)
        // Before TIDAL starts, so the first second isn't silent.
        AlarmVolumeService.start(this, trackId)
        if (trackId == null || !TidalApp.play(this, trackId)) {
            Log.e(TAG, "Alarm fired but could not open TIDAL (trackId=$trackId)")
        }
        finish()
    }

    companion object {
        const val EXTRA_TRACK_ID = "trackId"
        private const val TAG = "AlarmActivity"
    }
}
