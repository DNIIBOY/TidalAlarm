package com.danielnett.alarm.alarm

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlarmTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val music = Music(MusicType.TRACK, "1", "Song", "Artist", null)

    /** Monday 7 Dec 2026, [hour]:[minute]. */
    private fun monday(hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, 7, hour, minute, 0, 0, zone)

    private fun at(date: String, time: String) = LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(zone)

    private fun weekly(vararg days: java.time.DayOfWeek, skipped: Set<LocalDate> = emptySet()) =
        Alarm(1, LocalTime.of(7, 45), music, repeatDays = days.toSet(), skippedDates = skipped)

    @Test
    fun `recurring alarm rings later today when its time is still ahead`() {
        assertEquals(at("2026-12-07", "07:45"), weekly(MONDAY).nextTrigger(monday(6)))
    }

    @Test
    fun `recurring alarm whose time passed today waits for the next matching weekday`() {
        assertEquals(at("2026-12-08", "07:45"), weekly(MONDAY, TUESDAY).nextTrigger(monday(8)))
        assertEquals(at("2026-12-14", "07:45"), weekly(MONDAY).nextTrigger(monday(7, 45)))
    }

    @Test
    fun `skipped days are passed over`() {
        val alarm = weekly(MONDAY, WEDNESDAY, skipped = setOf(LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-09")))
        assertEquals(at("2026-12-14", "07:45"), alarm.nextTrigger(monday(6)))
    }

    @Test
    fun `skip next targets the day it would ring, after existing skips`() {
        val alarm = weekly(MONDAY, FRIDAY, skipped = setOf(LocalDate.parse("2026-12-07")))
        assertEquals(LocalDate.parse("2026-12-11"), alarm.nextSkippableDay(monday(6)))
        assertEquals(LocalDate.parse("2026-12-11"), alarm.copy(enabled = false).nextSkippableDay(monday(6)))
    }

    @Test
    fun `one-off alarm rings once on its date and never after`() {
        val alarm = Alarm(1, LocalTime.of(7, 45), music, date = LocalDate.parse("2026-12-08"))
        assertEquals(at("2026-12-08", "07:45"), alarm.nextTrigger(monday(22)))
        assertNull(alarm.nextTrigger(at("2026-12-08", "07:45")))
        assertNull(alarm.nextSkippableDay(monday(22)))
    }

    @Test
    fun `disabled alarms do not ring`() {
        assertNull(weekly(MONDAY).copy(enabled = false).nextTrigger(monday(6)))
    }

    @Test
    fun `time missing on the spring-forward day still rings, at the first valid instant`() {
        // 29 Mar 2026: Copenhagen clocks jump from 02:00 to 03:00.
        val alarm = Alarm(1, LocalTime.of(2, 30), music, date = LocalDate.parse("2026-03-29"))
        assertEquals(ZonedDateTime.of(2026, 3, 29, 3, 30, 0, 0, zone), alarm.nextTrigger(ZonedDateTime.of(2026, 3, 28, 22, 0, 0, 0, zone)))
    }

    @Test
    fun `default one-off day is today if the time is ahead, else tomorrow`() {
        assertEquals(LocalDate.parse("2026-12-07"), Alarm.nextDateFor(LocalTime.of(7, 45), monday(6)))
        assertEquals(LocalDate.parse("2026-12-08"), Alarm.nextDateFor(LocalTime.of(7, 45), monday(8)))
    }
}
