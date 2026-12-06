package com.danielnett.alarm.tidal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Sets the saved alarm again after a reboot or an app update, both of which clear alarms. */
class AlarmRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            TidalApp.restoreAlarm(context)
        }
    }
}
