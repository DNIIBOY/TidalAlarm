package com.danielnett.alarm.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.danielnett.alarm.tidal.TidalApp

/** Something alarms need; shown on the alarm list while missing, and on the account screen. */
enum class SetupWarning(val title: String, val okTitle: String, val description: String, val action: String) {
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
    );

    companion object {
        fun missing(context: Context): List<SetupWarning> = buildList {
            if (!TidalApp.isInstalled(context)) add(TIDAL_NOT_INSTALLED)
            if (!TidalApp.canOpenFromBackground(context)) add(OVERLAY_PERMISSION)
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                add(NOTIFICATIONS)
            }
        }
    }
}
