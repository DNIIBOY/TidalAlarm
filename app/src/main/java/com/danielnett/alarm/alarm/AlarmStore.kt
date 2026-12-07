package com.danielnett.alarm.alarm

import android.content.Context
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A snoozed alarm rings again at [atMillis]. */
data class Snooze(val alarmId: Long, val atMillis: Long)

/** What rings next: an alarm at its own time, or a snoozed one. */
data class Ring(val alarm: Alarm, val at: ZonedDateTime, val isSnooze: Boolean)

/**
 * Every alarm and the pending snooze, kept in `alarms.json`. Each change is saved and the system
 * alarm is set again for whatever rings next.
 */
class AlarmStore private constructor(private val context: Context) {
    private val file = File(context.filesDir, "alarms.json")
    private val _alarms = MutableStateFlow<List<Alarm>>(emptyList())
    private val _snooze = MutableStateFlow<Snooze?>(null)

    val alarms: StateFlow<List<Alarm>> = _alarms.asStateFlow()
    val snooze: StateFlow<Snooze?> = _snooze.asStateFlow()

    init {
        load()
    }

    fun alarm(id: Long): Alarm? = _alarms.value.find { it.id == id }

    fun newId(): Long = (_alarms.value.maxOfOrNull { it.id } ?: 0) + 1

    /** Adds [alarm], or replaces the one with its id. */
    fun upsert(alarm: Alarm) = change { alarms -> alarms.filter { it.id != alarm.id } + alarm }

    fun delete(id: Long) = change { alarms ->
        if (_snooze.value?.alarmId == id) _snooze.value = null
        alarms.filter { it.id != id }
    }

    /** Switching on a one-off alarm whose day has passed moves it to its next possible day. */
    fun setEnabled(id: Long, enabled: Boolean) = edit(id) { alarm ->
        val now = ZonedDateTime.now()
        val moved =
            if (enabled && !alarm.isRecurring && alarm.copy(enabled = true).nextTrigger(now) == null) {
                alarm.copy(date = Alarm.nextDateFor(alarm.time, now))
            } else {
                alarm
            }
        if (!enabled && _snooze.value?.alarmId == id) _snooze.value = null
        moved.copy(enabled = enabled)
    }

    /** Skips the next day a recurring alarm would ring. */
    fun skipNext(id: Long) = edit(id) { alarm ->
        val day = alarm.nextSkippableDay(ZonedDateTime.now()) ?: return@edit alarm
        alarm.copy(skippedDates = alarm.skippedDates + day)
    }

    fun unskip(id: Long, day: LocalDate) = edit(id) { it.copy(skippedDates = it.skippedDates - day) }

    fun snooze(id: Long, minutes: Int) {
        _snooze.value = Snooze(id, System.currentTimeMillis() + minutes * 60_000L)
        saveAndReschedule()
    }

    /** The alarm went off, at its own time or from a snooze. One-off alarms switch off. */
    fun onFired(id: Long, wasSnooze: Boolean) {
        if (wasSnooze) {
            _snooze.value = null
            saveAndReschedule()
        } else {
            edit(id) { alarm -> if (alarm.isRecurring) alarm else alarm.copy(enabled = false) }
        }
    }

    fun cancelSnooze() {
        _snooze.value = null
        saveAndReschedule()
    }

    /** What rings next after [now], if anything. */
    fun nextRing(now: ZonedDateTime = ZonedDateTime.now()): Ring? {
        val scheduled =
            _alarms.value.mapNotNull { alarm -> alarm.nextTrigger(now)?.let { Ring(alarm, it, false) } }
        return (scheduled + listOfNotNull(snoozedRing(now))).minByOrNull { it.at }
    }

    /** The pending snooze, unless its time has passed (e.g. while the phone was off). */
    fun snoozedRing(now: ZonedDateTime = ZonedDateTime.now()): Ring? =
        _snooze.value?.let { snooze ->
            alarm(snooze.alarmId)
                ?.let { Ring(it, Instant.ofEpochMilli(snooze.atMillis).atZone(now.zone), true) }
                ?.takeIf { it.at.isAfter(now) }
        }

    /**
     * Sets the system alarm for whatever rings next, and shows or removes the snooze notification
     * to match. Called on every change, and after a reboot, which clears both.
     */
    fun reschedule() {
        AlarmScheduler.schedule(context, nextRing())
        SnoozeNotification.update(context, snoozedRing())
    }

    private fun edit(id: Long, transform: (Alarm) -> Alarm) = change { alarms ->
        alarms.map { if (it.id == id) transform(it) else it }
    }

    @Synchronized
    private fun change(transform: (List<Alarm>) -> List<Alarm>) {
        val today = LocalDate.now()
        _alarms.value = transform(_alarms.value).map { it.withoutPastSkips(today) }
        saveAndReschedule()
    }

    @Synchronized
    private fun saveAndReschedule() {
        val json =
            JSONObject()
                .put("alarms", JSONArray(_alarms.value.map { it.toJson() }))
                .put("snooze", _snooze.value?.let { JSONObject().put("alarmId", it.alarmId).put("at", it.atMillis) })
        // Write-then-rename, so a crash mid-write cannot lose every alarm.
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(file)
        reschedule()
    }

    private fun load() {
        if (!file.exists()) return
        val json = JSONObject(file.readText())
        val alarms = json.getJSONArray("alarms")
        _alarms.value = (0 until alarms.length()).map { alarms.getJSONObject(it).toAlarm() }
        _snooze.value =
            json.optJSONObject("snooze")?.let { Snooze(it.getLong("alarmId"), it.getLong("at")) }
    }

    companion object {
        @Volatile private var instance: AlarmStore? = null

        fun get(context: Context): AlarmStore =
            instance ?: synchronized(this) {
                instance ?: AlarmStore(context.applicationContext).also { instance = it }
            }
    }
}

private fun Alarm.toJson(): JSONObject =
    JSONObject()
        .put("id", id)
        .put("time", time.toString())
        .put("label", label)
        .put("enabled", enabled)
        .put("repeatDays", JSONArray(repeatDays.map { it.value }))
        .put("date", date?.toString())
        .put("skippedDates", JSONArray(skippedDates.map { it.toString() }))
        .put("shuffle", shuffle)
        .put("snoozeMinutes", snoozeMinutes)
        .put("endsSleep", endsSleep)
        .put(
            "music",
            JSONObject()
                .put("type", music.type.name)
                .put("id", music.id)
                .put("title", music.title)
                .put("subtitle", music.subtitle)
                .put("imageUrl", music.imageUrl),
        )

private fun JSONObject.toAlarm(): Alarm {
    val music = getJSONObject("music")
    val repeatDays = getJSONArray("repeatDays")
    val skipped = getJSONArray("skippedDates")
    return Alarm(
        id = getLong("id"),
        time = LocalTime.parse(getString("time")),
        label = getString("label"),
        enabled = getBoolean("enabled"),
        repeatDays = (0 until repeatDays.length()).mapTo(mutableSetOf()) { DayOfWeek.of(repeatDays.getInt(it)) },
        date = optString("date").takeIf { it.isNotEmpty() && it != "null" }?.let(LocalDate::parse),
        skippedDates = (0 until skipped.length()).mapTo(mutableSetOf()) { LocalDate.parse(skipped.getString(it)) },
        shuffle = optBoolean("shuffle"),
        snoozeMinutes = getInt("snoozeMinutes"),
        endsSleep = optBoolean("endsSleep"),
        music =
            Music(
                type = MusicType.valueOf(music.getString("type")),
                id = music.getString("id"),
                title = music.getString("title"),
                subtitle = music.getString("subtitle"),
                imageUrl = music.optString("imageUrl").takeIf { it.isNotEmpty() && it != "null" },
            ),
    )
}
