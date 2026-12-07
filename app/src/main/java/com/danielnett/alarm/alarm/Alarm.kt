package com.danielnett.alarm.alarm

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

enum class MusicType { TRACK, ALBUM, PLAYLIST }

/** Something the TIDAL app can play from a link. */
data class Music(
    val type: MusicType,
    /** Numeric for tracks and albums, a UUID for playlists. */
    val id: String,
    val title: String,
    /** Artists for tracks and albums, owner or track count for playlists. */
    val subtitle: String,
    val imageUrl: String?,
)

data class Alarm(
    val id: Long,
    val time: LocalTime,
    val music: Music,
    val label: String = "",
    val enabled: Boolean = true,
    /** The days a recurring alarm rings; empty for a one-off alarm on [date]. */
    val repeatDays: Set<DayOfWeek> = emptySet(),
    /** The day a one-off alarm rings. Ignored for recurring alarms. */
    val date: LocalDate? = null,
    /** Days a recurring alarm stays silent. */
    val skippedDates: Set<LocalDate> = emptySet(),
    /** Albums and playlists only: start with a random track (TIDAL's links can't shuffle). */
    val shuffle: Boolean = false,
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    /** When it rings, end [SleepMode]: Do Not Disturb and Battery Saver off, Glyph lights back on. */
    val endsSleep: Boolean = false,
) {
    val isRecurring: Boolean
        get() = repeatDays.isNotEmpty()

    /** Plays one random track of its album or playlist, chosen when it rings. */
    val picksRandomTrack: Boolean
        get() = shuffle && music.type != MusicType.TRACK

    /** When this alarm next rings after [now], or null if it never will. */
    fun nextTrigger(now: ZonedDateTime): ZonedDateTime? = if (enabled) nextOccurrence(now) else null

    /**
     * The day "Skip next" skips: the next day a recurring alarm would ring, even while it is
     * switched off. Null for one-off alarms, which are switched off instead.
     */
    fun nextSkippableDay(now: ZonedDateTime): LocalDate? =
        if (isRecurring) nextOccurrence(now)?.toLocalDate() else null

    private fun nextOccurrence(now: ZonedDateTime): ZonedDateTime? {
        if (!isRecurring) {
            val day = date ?: return null
            return day.atTime(time).atZone(now.zone).takeIf { it.isAfter(now) }
        }
        var day = now.toLocalDate()
        // A year and a week covers any set of skipped days a person would enter.
        repeat(MAX_SEARCH_DAYS) {
            if (day.dayOfWeek in repeatDays && day !in skippedDates) {
                val at = day.atTime(time).atZone(now.zone)
                if (at.isAfter(now)) return at
            }
            day = day.plusDays(1)
        }
        return null
    }

    /** Drops skipped days that are already over. */
    fun withoutPastSkips(today: LocalDate): Alarm =
        copy(skippedDates = skippedDates.filterTo(mutableSetOf()) { !it.isBefore(today) })

    companion object {
        const val DEFAULT_SNOOZE_MINUTES = 9
        private const val MAX_SEARCH_DAYS = 372

        /** Today if [time] is still ahead, else tomorrow: the default day of a one-off alarm. */
        fun nextDateFor(time: LocalTime, now: ZonedDateTime): LocalDate =
            if (now.toLocalDate().atTime(time).atZone(now.zone).isAfter(now)) now.toLocalDate()
            else now.toLocalDate().plusDays(1)
    }
}
