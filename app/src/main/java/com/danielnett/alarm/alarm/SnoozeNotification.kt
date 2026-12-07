package com.danielnett.alarm.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.danielnett.alarm.MainActivity
import java.time.format.DateTimeFormatter

/**
 * "Alarm snoozed" notification with a countdown and a button to cancel the snooze, shown while a
 * snooze is pending. Android 14+ lets users swipe away even ongoing notifications, so a dismissed
 * one is posted again at once: it only goes away with the snooze.
 */
object SnoozeNotification {
    // Default importance keeps it out of the collapsed "Silent" section; the channel itself is quiet.
    private const val CHANNEL_ID = "snooze"
    private const val NOTIFICATION_ID = 2

    fun update(context: Context, ring: Ring?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (ring == null) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Snoozed alarm", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
        val alarm = ring.alarm
        val time = ring.at.format(DateTimeFormatter.ofPattern("HH:mm"))
        val notification =
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(alarm.label.ifBlank { "Alarm" } + " snoozed until $time")
                .setContentText(alarm.music.title)
                // Counts down to the ring time.
                .setWhen(ring.at.toInstant().toEpochMilli())
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setOnlyAlertOnce(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        0,
                        Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                )
                .setDeleteIntent(receiverIntent(context, SnoozeReceiver.ACTION_DISMISSED))
                .addAction(
                    Notification.Action.Builder(null, "Cancel snooze", receiverIntent(context, SnoozeReceiver.ACTION_CANCEL))
                        .build()
                )
                .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun receiverIntent(context: Context, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SnoozeReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE,
        )
}

/** Handles the snooze notification's Cancel button, and puts it back when swiped away. */
class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = AlarmStore.get(context)
        when (intent.action) {
            ACTION_CANCEL -> store.cancelSnooze()
            ACTION_DISMISSED -> SnoozeNotification.update(context, store.snoozedRing())
        }
    }

    companion object {
        const val ACTION_CANCEL = "com.danielnett.alarm.CANCEL_SNOOZE"
        const val ACTION_DISMISSED = "com.danielnett.alarm.SNOOZE_NOTIFICATION_DISMISSED"
    }
}
