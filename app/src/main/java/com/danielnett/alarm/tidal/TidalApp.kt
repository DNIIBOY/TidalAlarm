package com.danielnett.alarm.tidal

import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import com.danielnett.alarm.MainActivity

/**
 * Full-length playback through the official TIDAL app, which plays with the user's own
 * subscription. The SDK player can't do that for third-party client IDs.
 */
object TidalApp {
    private const val PACKAGE = "com.aspiro.tidal"

    /** `?play=true` makes the TIDAL app start the track itself instead of only showing it. */
    fun playIntent(trackId: String): Intent =
        Intent(Intent.ACTION_VIEW, "https://tidal.com/browse/track/${trackId.trim()}?play=true".toUri())
            .setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** @return false when the TIDAL app isn't installed. */
    fun play(context: Context, trackId: String): Boolean =
        try {
            context.startActivity(playIntent(trackId))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }

    /**
     * Android only lets an alarm open TIDAL from the background when this app may draw over other
     * apps ("Display over other apps").
     */
    fun canOpenFromBackground(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun backgroundPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())

    /** Replaces any previously set alarm; shows up as the system's next alarm clock. */
    fun setAlarm(context: Context, trackId: String, triggerAtMillis: Long) {
        // A reused PendingIntent keeps the options it was first created with, so start fresh.
        cancelAlarm(context)
        context.alarmPrefs.edit().putString(KEY_TRACK_ID, trackId).putLong(KEY_TRIGGER_AT, triggerAtMillis).apply()
        schedule(context, trackId, triggerAtMillis)
    }

    fun cancelAlarm(context: Context) {
        context.alarmPrefs.edit().clear().apply()
        alarmIntent(context, trackId = null, PendingIntent.FLAG_NO_CREATE)?.let {
            context.alarmManager.cancel(it)
            it.cancel()
        }
    }

    /** The alarm went off; it is one-shot, so forget it. */
    fun onAlarmFired(context: Context) {
        context.alarmPrefs.edit().clear().apply()
    }

    /**
     * Android drops all alarms on reboot and app update; set the saved one again. An alarm whose
     * time passed while the phone was off is dropped.
     */
    fun restoreAlarm(context: Context) {
        val prefs = context.alarmPrefs
        val trackId = prefs.getString(KEY_TRACK_ID, null) ?: return
        val triggerAt = prefs.getLong(KEY_TRIGGER_AT, 0)
        if (triggerAt > System.currentTimeMillis()) {
            schedule(context, trackId, triggerAt)
        } else {
            prefs.edit().clear().apply()
        }
    }

    private fun schedule(context: Context, trackId: String, triggerAtMillis: Long) {
        val info = AlarmManager.AlarmClockInfo(triggerAtMillis, openAppIntent(context))
        val operation = alarmIntent(context, trackId, PendingIntent.FLAG_CANCEL_CURRENT)!!
        context.alarmManager.setAlarmClock(info, operation)
    }

    /** Trigger time of this app's pending alarm, or null. */
    fun nextAlarmMillis(context: Context): Long? =
        context.alarmPrefs.getLong(KEY_TRIGGER_AT, 0).takeIf { it > System.currentTimeMillis() }

    // The track ID travels as an extra: extras don't count for PendingIntent identity, so there
    // is only ever one alarm PendingIntent to find and cancel.
    private fun alarmIntent(context: Context, trackId: String?, flags: Int): PendingIntent? =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, AlarmActivity::class.java).putExtra(AlarmActivity.EXTRA_TRACK_ID, trackId),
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
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private val Context.alarmManager
        get() = getSystemService(AlarmManager::class.java)

    private val Context.alarmPrefs
        get() = getSharedPreferences("alarm", Context.MODE_PRIVATE)

    private const val KEY_TRACK_ID = "trackId"
    private const val KEY_TRIGGER_AT = "triggerAt"
}
