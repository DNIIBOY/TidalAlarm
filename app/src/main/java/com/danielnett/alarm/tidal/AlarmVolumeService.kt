package com.danielnett.alarm.tidal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.media.MediaBrowserService
import android.util.Log
import android.view.KeyEvent
import com.danielnett.alarm.alarm.AlarmStore
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs while the alarm rings. TIDAL plays on the music volume, which may be 0 while the alarm
 * volume is not: this raises the music volume to the alarm volume's level, shows
 * [AlarmRingingActivity], and puts the volume back when the music stops (Stop/Snooze, the
 * notification, or pausing anywhere else).
 *
 * On Android 15, an app only gets audio focus with the foreground-audio-control capability. On a
 * locked phone TIDAL starts its player from the background and does not have it, so it loads the
 * track but stays silent. This service has it (the alarm starts it from the foreground), and binds
 * TIDAL's player service with [Context.BIND_INCLUDE_CAPABILITIES], which lends it to TIDAL. If
 * TIDAL still is not playing after [FALLBACK_AFTER_MS], the phone's alarm sound plays instead.
 */
class AlarmVolumeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TidalAlarm:ringing")
            .apply { setReferenceCounted(false) }
    }
    private var previousMusicVolume: Int? = null
    private var alarmId = -1L
    private var fallbackSound: MediaPlayer? = null
    private var tidalBound = false
    private var startedAt = 0L
    private var heardMusic = false
    private var silentPolls = 0

    /** Holding the binding is the point; TIDAL's binder itself is not used. */
    private val tidalConnection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }

    private val poll =
        object : Runnable {
            override fun run() {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                if (audio.isMusicActive) {
                    if (!heardMusic) {
                        heardMusic = true
                        startActivity(ringingPageIntent())
                    }
                    silentPolls = 0
                    stopFallbackSound()
                    _status.value = AlarmStatus.PLAYING_TIDAL
                } else if (heardMusic) {
                    silentPolls++
                } else if (elapsed >= RINGING_PAGE_AFTER_MS) {
                    // Not before: covering TIDAL while it starts keeps it from loading the track.
                    // Brought back while needed, as TIDAL's own screens can open on top of it.
                    if (!AlarmRingingActivity.inFront) startActivity(ringingPageIntent())
                    if (elapsed >= FALLBACK_AFTER_MS) startFallbackSound()
                }
                val stopped = heardMusic && silentPolls >= STOPPED_AFTER_SILENT_POLLS
                val maxDuration = if (fallbackSound != null) FALLBACK_MAX_MS else MAX_DURATION_MS
                if (stopped || elapsed > maxDuration) {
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
        alarmId = intent?.getLongExtra(EXTRA_ALARM_ID, -1) ?: -1
        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        bindTidal()
        AlarmStore.get(this).alarm(alarmId)?.takeIf { it.picksRandomTrack }?.let { alarm ->
            scope.launch {
                val music = TidalCatalog(TidalAccount.get(this@AlarmVolumeService)).playable(alarm.music, shuffle = true)
                if (!TidalApp.play(this@AlarmVolumeService, music)) Log.e(TAG, "Alarm fired but TIDAL is not installed")
            }
        }
        // Keeps the poll running if the screen goes off; released in finish().
        wakeLock.acquire(MAX_DURATION_MS)
        // A second alarm while one is still playing must not overwrite the volume to restore.
        if (previousMusicVolume == null) {
            previousMusicVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, alarmLevelMusicVolume(), 0)
        }
        _status.value = AlarmStatus.STARTING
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

    /** Lends TIDAL this service's foreground capabilities, audio focus among them. */
    private fun bindTidal() {
        if (tidalBound) return
        val player =
            packageManager
                .resolveService(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(TidalApp.PACKAGE), 0)
                ?.serviceInfo
        if (player == null) {
            Log.w(TAG, "TIDAL's player service not found")
            return
        }
        tidalBound =
            bindService(
                Intent(MediaBrowserService.SERVICE_INTERFACE).setComponent(ComponentName(player.packageName, player.name)),
                tidalConnection,
                BIND_AUTO_CREATE or BIND_INCLUDE_CAPABILITIES,
            )
        Log.i(TAG, "Bound TIDAL's player service: $tidalBound")
    }

    private fun unbindTidal() {
        if (!tidalBound) return
        unbindService(tidalConnection)
        tidalBound = false
    }

    /** The phone's alarm sound on the alarm stream, which Do Not Disturb lets through. */
    private fun startFallbackSound() {
        if (fallbackSound != null) return
        Log.w(TAG, "TIDAL did not start, playing the alarm sound instead")
        fallbackSound =
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmVolumeService, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                isLooping = true
                prepare()
                start()
            }
        _status.value = AlarmStatus.FALLBACK_SOUND
    }

    private fun stopFallbackSound() {
        fallbackSound?.release()
        fallbackSound = null
    }

    private fun finish() {
        release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun release() {
        handler.removeCallbacks(poll)
        stopFallbackSound()
        unbindTidal()
        previousMusicVolume?.let { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        previousMusicVolume = null
        if (wakeLock.isHeld) wakeLock.release()
        _status.value = AlarmStatus.OFF
    }

    private fun ringingPageIntent() =
        Intent(this, AlarmRingingActivity::class.java)
            .putExtra(AlarmRingingActivity.EXTRA_ALARM_ID, alarmId)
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
        scope.cancel()
        // Also covers the system killing the service: the user still gets their volume back.
        release()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    enum class AlarmStatus { OFF, STARTING, PLAYING_TIDAL, FALLBACK_SOUND }

    companion object {
        private const val TAG = "AlarmVolumeService"
        private const val ACTION_STOP = "com.danielnett.alarm.STOP_ALARM"
        private const val EXTRA_ALARM_ID = "alarmId"
        private const val CHANNEL_ID = "alarm_playing"
        private const val NOTIFICATION_ID = 1
        private const val POLL_MS = 2_000L
        private const val STOPPED_AFTER_SILENT_POLLS = 3
        private const val RINGING_PAGE_AFTER_MS = 8_000L
        private const val FALLBACK_AFTER_MS = 20_000L
        private const val FALLBACK_MAX_MS = 10 * 60 * 1_000L
        private const val MAX_DURATION_MS = 3 * 60 * 60 * 1_000L

        private val _status = MutableStateFlow(AlarmStatus.OFF)

        /** [AlarmStatus.OFF] once the alarm has ended; [AlarmRingingActivity] closes on it. */
        val status: StateFlow<AlarmStatus> = _status.asStateFlow()

        fun start(context: Context, alarmId: Long) {
            context.startForegroundService(
                Intent(context, AlarmVolumeService::class.java).putExtra(EXTRA_ALARM_ID, alarmId)
            )
        }

        /** Pauses TIDAL, silences the fallback sound and restores the volume. */
        fun stop(context: Context) {
            context.startService(Intent(context, AlarmVolumeService::class.java).setAction(ACTION_STOP))
        }
    }
}
