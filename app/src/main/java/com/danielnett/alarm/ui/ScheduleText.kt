package com.danielnett.alarm.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.danielnett.alarm.alarm.Alarm
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.delay

internal val everyDay: Set<DayOfWeek> = DayOfWeek.entries.toSet()
internal val weekdays: Set<DayOfWeek> = DayOfWeek.entries.take(5).toSet()
internal val weekend: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM")
private val dateYearFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

/** 24-hour "07:45". */
internal fun LocalTime.hhmm(): String = format(timeFormat)

/** The locale's short day name, e.g. "Mon". */
internal fun DayOfWeek.shortName(): String = getDisplayName(TextStyle.SHORT, Locale.getDefault())

/** E.g. "Tue 8 Dec", with the year when it isn't [today]'s year. */
internal fun shortDate(day: LocalDate, today: LocalDate): String =
    day.format(if (day.year == today.year) dateFormat else dateYearFormat)

/** For use mid-sentence: "today", "tomorrow" or e.g. "Tue 8 Dec". */
internal fun dayPhrase(day: LocalDate, today: LocalDate): String =
    when (day) {
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> shortDate(day, today)
    }

/** "Today", "Tomorrow" or e.g. "Tue 8 Dec". */
internal fun relativeDay(day: LocalDate, today: LocalDate): String =
    dayPhrase(day, today).replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** "Every day", "Weekdays", "Weekends" or the days in week order, e.g. "Mon, Wed, Fri". */
internal fun repeatSummary(days: Set<DayOfWeek>): String =
    when (days) {
        everyDay -> "Every day"
        weekdays -> "Weekdays"
        weekend -> "Weekends"
        else -> DayOfWeek.entries.filter { it in days }.joinToString { it.shortName() }
    }

/** How often or on which day [alarm] rings. */
internal fun scheduleSummary(alarm: Alarm, today: LocalDate): String =
    if (alarm.isRecurring) repeatSummary(alarm.repeatDays)
    else alarm.date?.let { relativeDay(it, today) } ?: "Once"

/** Time left until [to], rounded up to the minute: "2 d 3 h", "8 h 12 min", "8 h" or "12 min". */
internal fun durationText(from: ZonedDateTime, to: ZonedDateTime): String {
    val seconds = Duration.between(from, to).seconds.coerceAtLeast(0)
    val minutes = (seconds + 59) / 60
    val days = minutes / (24 * 60)
    val hours = minutes % (24 * 60) / 60
    val rest = minutes % 60
    return when {
        days > 0 -> if (hours > 0) "$days d $hours h" else "$days d"
        hours > 0 -> if (rest > 0) "$hours h $rest min" else "$hours h"
        else -> "$rest min"
    }
}

/** The current time, refreshed at every minute boundary while the screen is started. */
@Composable
internal fun rememberNow(): ZonedDateTime {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = ZonedDateTime.now()
                delay(60_000L - System.currentTimeMillis() % 60_000L)
            }
        }
    }
    return now
}
