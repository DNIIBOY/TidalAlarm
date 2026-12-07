package com.danielnett.alarm.alarm

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.danielnett.alarm.MainActivity

/** Quick Settings tile for [SleepMode]. Without Do Not Disturb access it opens the app instead. */
class SleepTileService : TileService() {
    override fun onStartListening() {
        update()
    }

    override fun onClick() {
        val sleep = SleepMode.get(this)
        when {
            sleep.active.value -> sleep.end()
            sleep.hasDndAccess -> sleep.start()
            else ->
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                )
        }
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        tile.state = if (SleepMode.get(this).active.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
