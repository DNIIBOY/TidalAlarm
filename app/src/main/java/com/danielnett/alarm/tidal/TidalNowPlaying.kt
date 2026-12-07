package com.danielnett.alarm.tidal

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A track as TIDAL's media session describes it. The cover is a bitmap, or else a URI. */
data class NowPlaying(val title: String, val artist: String?, val cover: Bitmap?, val coverUri: String?)

/**
 * Only here so the user can grant "Notification access": with it, apps can read other apps' media
 * sessions. It doesn't read any notifications.
 */
class MediaSessionAccessService : NotificationListenerService()

/**
 * Follows what TIDAL plays, through its media session. TIDAL refuses media browser connections
 * from other apps, so this needs notification access ([hasAccess]).
 */
class TidalNowPlaying(private val context: Context) {
    private val _current = MutableStateFlow<NowPlaying?>(null)
    val current: StateFlow<NowPlaying?> = _current.asStateFlow()

    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val accessComponent = ComponentName(context, MediaSessionAccessService::class.java)
    private var controller: MediaController? = null

    private val metadataCallback =
        object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                publish(metadata)
            }
        }

    // TIDAL's session may only appear once the alarm has opened it.
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { follow(it) }

    fun connect() {
        if (!hasAccess(context)) return
        sessions.addOnActiveSessionsChangedListener(sessionsListener, accessComponent, Handler(Looper.getMainLooper()))
        follow(sessions.getActiveSessions(accessComponent))
    }

    fun disconnect() {
        if (!hasAccess(context)) return
        sessions.removeOnActiveSessionsChangedListener(sessionsListener)
        controller?.unregisterCallback(metadataCallback)
        controller = null
    }

    private fun follow(active: List<MediaController>?) {
        val tidal = active?.firstOrNull { it.packageName == TidalApp.PACKAGE } ?: return
        if (tidal.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(metadataCallback)
        controller = tidal.also { it.registerCallback(metadataCallback) }
        publish(tidal.metadata)
    }

    private fun publish(metadata: MediaMetadata?) {
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        _current.value =
            NowPlaying(
                title = title,
                artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
                cover =
                    metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                        ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
                coverUri =
                    metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
                        ?: metadata.getString(MediaMetadata.METADATA_KEY_ART_URI)
                        ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI),
            )
    }

    companion object {
        /** "Notification access" in the system settings. */
        fun hasAccess(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(context, MediaSessionAccessService::class.java))

        fun accessSettingsIntent(context: Context): Intent =
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, MediaSessionAccessService::class.java).flattenToString(),
                )
    }
}
