package com.danielnett.alarm.alarm

import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.danielnett.alarm.MainActivity
import com.danielnett.alarm.tidal.AlarmActivity

/**
 * Keeps exactly one system alarm clock set: for whatever rings next. [AlarmStore] calls this on
 * every change; the alarm that fires sets the next one.
 */
object AlarmScheduler {
    fun schedule(context: Context, ring: Ring?) {
        // A reused PendingIntent keeps the options it was first created with, so start fresh.
        alarmIntent(context, null, PendingIntent.FLAG_NO_CREATE)?.let {
            context.alarmManager.cancel(it)
            it.cancel()
        }
        if (ring == null) return
        val info = AlarmManager.AlarmClockInfo(ring.at.toInstant().toEpochMilli(), openAppIntent(context))
        context.alarmManager.setAlarmClock(info, alarmIntent(context, ring, PendingIntent.FLAG_CANCEL_CURRENT)!!)
    }

    // The ring travels as extras: extras don't count for PendingIntent identity, so there is only
    // ever one alarm PendingIntent to find and cancel.
    private fun alarmIntent(context: Context, ring: Ring?, flags: Int): PendingIntent? =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, AlarmActivity::class.java).apply {
                if (ring != null) {
                    putExtra(AlarmActivity.EXTRA_ALARM_ID, ring.alarm.id)
                    putExtra(AlarmActivity.EXTRA_SNOOZE, ring.isSnooze)
                }
            },
            flags or PendingIntent.FLAG_IMMUTABLE,
            // The system sends alarms without background-start rights; this lends it ours.
            ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    } else {
                        @Suppress("DEPRECATION") ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }
                )
                .toBundle(),
        )

    private fun openAppIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private val Context.alarmManager
        get() = getSystemService(AlarmManager::class.java)
}
