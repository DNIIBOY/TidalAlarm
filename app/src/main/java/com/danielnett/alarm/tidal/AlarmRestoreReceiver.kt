package com.danielnett.alarm.tidal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.danielnett.alarm.alarm.AlarmStore

/** Sets the system alarm again after a reboot or an app update, both of which clear it. */
class AlarmRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            AlarmStore.get(context).reschedule()
        }
    }
}
