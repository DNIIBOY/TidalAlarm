package com.danielnett.alarm.tidal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Runs while the alarm plays in TIDAL. TIDAL plays on the music volume, which may be 0 while the
 * alarm volume is not: this raises the music volume to the alarm volume's level, shows
 * [AlarmRingingActivity] once the music is playing, and puts the volume back when the music stops
 * (Stop/Snooze, the notification, or pausing anywhere else).
 */
class AlarmVolumeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var previousMusicVolume: Int? = null
    private var trackId: String? = null
    private var startedAt = 0L
    private var heardMusic = false
    private var silentPolls = 0

    private val poll =
        object : Runnable {
            override fun run() {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                if (audio.isMusicActive) {
                    if (!heardMusic) {
                        heardMusic = true
                        // TIDAL had to come to the front to start the track; now cover it.
                        startActivity(ringingPageIntent())
                    }
                    silentPolls = 0
                } else {
                    silentPolls++
                }
                val stopped = heardMusic && silentPolls >= STOPPED_AFTER_SILENT_POLLS
                val neverStarted = !heardMusic && elapsed > START_TIMEOUT_MS
                if (stopped || neverStarted || elapsed > MAX_DURATION_MS) {
                    finish()
                } else {
                    handler.postDelayed(this, POLL_MS)
                }
            }
        }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
            finish()
            return START_NOT_STICKY
        }
        trackId = intent?.getStringExtra(EXTRA_TRACK_ID)
        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        // A second alarm while one is still playing must not overwrite the volume to restore.
        if (previousMusicVolume == null) {
            previousMusicVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, alarmLevelMusicVolume(), 0)
        }
        _ringing.value = true
        startedAt = SystemClock.elapsedRealtime()
        heardMusic = false
        silentPolls = 0
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, POLL_MS)
        return START_NOT_STICKY
    }

    /** The alarm volume's position in its range, mapped onto the music range; at least 1. */
    private fun alarmLevelMusicVolume(): Int {
        val alarm = audio.getStreamVolume(AudioManager.STREAM_ALARM).toFloat()
        val alarmMax = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val musicMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        return (alarm / alarmMax * musicMax).roundToInt().coerceIn(1, musicMax)
    }

    private fun finish() {
        restoreVolume()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun restoreVolume() {
        handler.removeCallbacks(poll)
        previousMusicVolume?.let { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        previousMusicVolume = null
        _ringing.value = false
    }

    private fun ringingPageIntent() =
        Intent(this, AlarmRingingActivity::class.java)
            .putExtra(AlarmRingingActivity.EXTRA_TRACK_ID, trackId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Alarm playing", NotificationManager.IMPORTANCE_LOW)
        )
        val stop =
            PendingIntent.getService(
                this,
                0,
                Intent(this, AlarmVolumeService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val open =
            PendingIntent.getActivity(this, 0, ringingPageIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Alarm playing")
            .setContentText("Music volume is raised until the music stops")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    override fun onDestroy() {
        // Also covers the system killing the service: the user still gets their volume back.
        restoreVolume()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_STOP = "com.danielnett.alarm.STOP_ALARM"
        private const val EXTRA_TRACK_ID = "trackId"
        private const val CHANNEL_ID = "alarm_playing"
        private const val NOTIFICATION_ID = 1
        private const val POLL_MS = 2_000L
        private const val STOPPED_AFTER_SILENT_POLLS = 3
        private const val START_TIMEOUT_MS = 60_000L
        private const val MAX_DURATION_MS = 3 * 60 * 60 * 1_000L

        private val _ringing = MutableStateFlow(false)

        /** True from the alarm firing until the music stops; [AlarmRingingActivity] closes on false. */
        val ringing: StateFlow<Boolean> = _ringing.asStateFlow()

        fun start(context: Context, trackId: String?) {
            context.startForegroundService(
                Intent(context, AlarmVolumeService::class.java).putExtra(EXTRA_TRACK_ID, trackId)
            )
        }

        /** Pauses TIDAL and restores the volume. */
        fun stop(context: Context) {
            context.startService(Intent(context, AlarmVolumeService::class.java).setAction(ACTION_STOP))
        }
    }
}
