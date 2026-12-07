package com.danielnett.alarm.alarm

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bedtime: Do Not Disturb and Battery Saver on, and the Glyph lights off on Nothing phones, until
 * the user or an alarm ends it.
 *
 * Since Android 15 an app can't switch off the Do Not Disturb the user turned on, only its own
 * Do Not Disturb rule (created by `setInterruptionFilter`, with the user's Do Not Disturb
 * settings). So Sleep turns on that rule, and an alarm can turn it off again.
 */
class SleepMode private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("sleep", Context.MODE_PRIVATE)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val _active = MutableStateFlow(prefs.getBoolean(KEY_ACTIVE, false))

    val active: StateFlow<Boolean> = _active.asStateFlow()

    /** "Do Not Disturb access" in the system settings; without it Sleep can't start. */
    val hasDndAccess: Boolean
        get() = notifications.isNotificationPolicyAccessGranted

    /** For Battery Saver and the Glyph lights. Only granted from a computer, see [GRANT_COMMAND]. */
    val hasSettingsAccess: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Nothing phones only. */
    val hasGlyphs: Boolean
        get() = Settings.Global.getString(context.contentResolver, GLYPHS) != null

    fun start() {
        if (hasDndAccess) notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        var glyphsWereOn = false
        if (hasSettingsAccess) {
            setGlobal(LOW_POWER_MODE, 1)
            glyphsWereOn = hasGlyphs && Settings.Global.getInt(context.contentResolver, GLYPHS, 0) == 1
            if (glyphsWereOn) setGlobal(GLYPHS, 0)
        }
        save(active = true, glyphsWereOn = glyphsWereOn)
    }

    /** Also turns off a Battery Saver the user switched on; Glyph lights only come back if Sleep turned them off. */
    fun end() {
        if (hasDndAccess) notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        if (hasSettingsAccess) {
            setGlobal(LOW_POWER_MODE, 0)
            if (prefs.getBoolean(KEY_GLYPHS_WERE_ON, false)) setGlobal(GLYPHS, 1)
        }
        save(active = false, glyphsWereOn = false)
    }

    private fun setGlobal(name: String, value: Int) {
        Settings.Global.putInt(context.contentResolver, name, value)
    }

    private fun save(active: Boolean, glyphsWereOn: Boolean) {
        prefs.edit {
            putBoolean(KEY_ACTIVE, active)
            putBoolean(KEY_GLYPHS_WERE_ON, glyphsWereOn)
        }
        _active.value = active
        TileService.requestListeningState(context, ComponentName(context, SleepTileService::class.java))
    }

    companion object {
        const val GRANT_COMMAND = "adb shell pm grant com.danielnett.alarm android.permission.WRITE_SECURE_SETTINGS"

        /** `Settings.Global.LOW_POWER_MODE`, hidden from the SDK: Battery Saver. */
        private const val LOW_POWER_MODE = "low_power"

        /** Nothing OS: the Glyph lights' main switch. */
        private const val GLYPHS = "led_effect_enable"

        private const val KEY_ACTIVE = "active"
        private const val KEY_GLYPHS_WERE_ON = "glyphsWereOn"

        @Volatile private var instance: SleepMode? = null

        fun get(context: Context): SleepMode =
            instance ?: synchronized(this) {
                instance ?: SleepMode(context.applicationContext).also { instance = it }
            }
    }
}
