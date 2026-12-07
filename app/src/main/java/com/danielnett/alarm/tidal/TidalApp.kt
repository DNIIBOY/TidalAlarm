package com.danielnett.alarm.tidal

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.media.MediaBrowserService
import androidx.core.net.toUri
import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.alarm.MusicType

/**
 * Full-length playback through the official TIDAL app, which plays with the user's own
 * subscription. TIDAL's SDK player is not available to third-party apps.
 */
object TidalApp {
    const val PACKAGE = "com.aspiro.tidal"

    /**
     * `play=true` makes the TIDAL app start the music itself instead of only showing it. Albums
     * and playlists start at their first track: TIDAL ignores shuffle in links, and its own
     * shuffle setting doesn't carry over either.
     */
    fun playIntent(music: Music): Intent {
        val path =
            when (music.type) {
                MusicType.TRACK -> "track"
                MusicType.ALBUM -> "album"
                MusicType.PLAYLIST -> "playlist"
            }
        return Intent(Intent.ACTION_VIEW, "https://tidal.com/browse/$path/${music.id}?play=true".toUri())
            .setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** @return false when the TIDAL app isn't installed. */
    fun play(context: Context, music: Music): Boolean =
        try {
            context.startActivity(playIntent(music))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }

    fun isInstalled(context: Context): Boolean =
        try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    /** TIDAL's player: a MediaBrowserService, so other apps can reach its media session. */
    fun playerService(context: Context): ComponentName? =
        context.packageManager
            .resolveService(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(PACKAGE), 0)
            ?.serviceInfo
            ?.let { ComponentName(it.packageName, it.name) }

    fun storeIntent(): Intent =
        Intent(Intent.ACTION_VIEW, "market://details?id=$PACKAGE".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Android only lets an alarm open TIDAL from the background when this app may draw over other
     * apps ("Display over other apps").
     */
    fun canOpenFromBackground(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun backgroundPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
}
