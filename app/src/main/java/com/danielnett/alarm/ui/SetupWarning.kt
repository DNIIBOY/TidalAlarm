package com.danielnett.alarm.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.danielnett.alarm.alarm.SleepMode
import com.danielnett.alarm.tidal.TidalApp
import com.danielnett.alarm.tidal.TidalNowPlaying

/**
 * Something alarms need; shown on the alarm list while missing, and on the account screen.
 * [forSleep] items only matter once Sleep is on or an alarm ends it.
 */
enum class SetupWarning(
    val title: String,
    val okTitle: String,
    val description: String,
    val action: String,
    val forSleep: Boolean = false,
) {
    TIDAL_NOT_INSTALLED(
        "TIDAL app not installed",
        "TIDAL app installed",
        "Alarms play through the TIDAL app. Install it and log in with your subscription.",
        "Get TIDAL",
    ),
    OVERLAY_PERMISSION(
        "Alarms can't open TIDAL",
        "Alarms can open TIDAL on the lock screen",
        "Allow \"Display over other apps\" so an alarm can start TIDAL while the phone is locked.",
        "Allow",
    ),
    NOTIFICATIONS(
        "No alarm notification",
        "Alarm notification allowed",
        "Allow notifications for the \"Alarm playing\" notification and its Stop button.",
        "Allow",
    ),
    NOW_PLAYING_ACCESS(
        "Alarm page can't show the song",
        "Alarm page shows the song playing",
        "Allow \"Notification access\" so the alarm page can show the song and cover TIDAL is playing. " +
            "Notifications aren't read.",
        "Allow",
    ),
    DND_ACCESS(
        "Sleep can't use Do Not Disturb",
        "Sleep can use Do Not Disturb",
        "Allow \"Do Not Disturb access\" for this app.",
        "Allow",
        forSleep = true,
    ),
    SETTINGS_ACCESS(
        "Sleep can't change Battery Saver",
        "Sleep can change Battery Saver and the Glyph lights",
        "Android only allows this after a one-time command from a computer with USB debugging. " +
            "Copy it and run it there.",
        "Copy command",
        forSleep = true,
    );

    companion object {
        fun missing(context: Context): List<SetupWarning> = buildList {
            if (!TidalApp.isInstalled(context)) add(TIDAL_NOT_INSTALLED)
            if (!TidalApp.canOpenFromBackground(context)) add(OVERLAY_PERMISSION)
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                add(NOTIFICATIONS)
            }
            if (!TidalNowPlaying.hasAccess(context)) add(NOW_PLAYING_ACCESS)
            val sleep = SleepMode.get(context)
            if (!sleep.hasDndAccess) add(DND_ACCESS)
            if (!sleep.hasSettingsAccess) add(SETTINGS_ACCESS)
        }
    }
}
