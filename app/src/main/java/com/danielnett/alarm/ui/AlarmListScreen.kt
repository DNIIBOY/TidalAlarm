package com.danielnett.alarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.danielnett.alarm.alarm.Alarm
import com.danielnett.alarm.alarm.Ring
import java.time.LocalDate
import java.time.ZonedDateTime

private const val DISABLED_ALPHA = 0.5f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(
    alarms: List<Alarm>,
    nextRing: Ring?,
    warnings: List<SetupWarning>,
    sleeping: Boolean,
    sleepTurnsOffGlyphs: Boolean,
    onSleepChange: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onOpen: (id: Long) -> Unit,
    onToggle: (id: Long, enabled: Boolean) -> Unit,
    onSkipNext: (id: Long) -> Unit,
    onUnskip: (id: Long, day: LocalDate) -> Unit,
    onFixWarning: (SetupWarning) -> Unit,
    onOpenAccount: () -> Unit,
) {
    val now = rememberNow()
    val sorted = remember(alarms) { alarms.sortedWith(compareBy({ it.time }, { it.id })) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Alarms") },
                actions = {
                    IconButton(onClick = onOpenAccount) {
                        Icon(Icons.Default.AccountCircle, contentDescription = "TIDAL account")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = "Add alarm") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            // Bottom room so the FAB never covers the last card's switch.
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(warnings, key = { it.name }) { warning -> WarningCard(warning, onFix = { onFixWarning(warning) }) }
            item(key = "sleep") { SleepCard(sleeping, sleepTurnsOffGlyphs, onSleepChange) }
            if (sorted.isEmpty()) {
                item(key = "empty") { EmptyState() }
            } else {
                item(key = "next") { NextRingLine(nextRing, now) }
                items(sorted, key = { it.id }) { alarm ->
                    AlarmCard(
                        alarm = alarm,
                        now = now,
                        onOpen = { onOpen(alarm.id) },
                        onToggle = { onToggle(alarm.id, it) },
                        onSkipNext = { onSkipNext(alarm.id) },
                        onUnskip = { onUnskip(alarm.id, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WarningCard(warning: SetupWarning, onFix: () -> Unit) {
    Card(
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Warning, contentDescription = null)
                Text(warning.title, style = MaterialTheme.typography.titleMedium)
            }
            Text(
                warning.description,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, end = 8.dp),
            )
            TextButton(onClick = onFix, modifier = Modifier.align(Alignment.End)) { Text(warning.action) }
        }
    }
}

@Composable
private fun SleepCard(sleeping: Boolean, turnsOffGlyphs: Boolean, onChange: (Boolean) -> Unit) {
    val effects = if (turnsOffGlyphs) "Do Not Disturb and Battery Saver on, Glyph lights off" else "Do Not Disturb and Battery Saver on"
    Card(Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text("Sleep") },
            supportingContent = { Text("$effects, until you or an alarm set to end it turns it off") },
            trailingContent = { Switch(checked = sleeping, onCheckedChange = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.toggleable(value = sleeping, role = Role.Switch, onValueChange = onChange),
        )
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("No alarms yet", style = MaterialTheme.typography.titleLarge)
        Text(
            "Tap + to wake up to your favourite track, album or playlist on TIDAL.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NextRingLine(ring: Ring?, now: ZonedDateTime) {
    val text =
        when {
            ring == null || !ring.at.isAfter(now) -> "No alarms on"
            ring.isSnooze -> "Snoozed until ${ring.at.toLocalTime().hhmm()} · in ${durationText(now, ring.at)}"
            else -> "Next alarm in ${durationText(now, ring.at)} · ${ringDay(ring.at.toLocalDate(), now.toLocalDate())} ${ring.at.toLocalTime().hhmm()}"
        }
    Row(
        Modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

/** "Today", "Tomorrow", the weekday within the coming week, or the full date after that. */
private fun ringDay(day: LocalDate, today: LocalDate): String =
    if (day.isAfter(today.plusDays(1)) && day.isBefore(today.plusDays(7))) day.dayOfWeek.shortName()
    else relativeDay(day, today)

@Composable
private fun AlarmCard(
    alarm: Alarm,
    now: ZonedDateTime,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkipNext: () -> Unit,
    onUnskip: (LocalDate) -> Unit,
) {
    val today = now.toLocalDate()
    val alpha = if (alarm.enabled) 1f else DISABLED_ALPHA
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).alpha(alpha)) {
                    Text(alarm.time.hhmm(), style = MaterialTheme.typography.displayMedium)
                    if (alarm.label.isNotBlank()) Text(alarm.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        scheduleSummary(alarm, today),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = alarm.enabled, onCheckedChange = onToggle)
            }
            MusicSummary(alarm.music, Modifier.alpha(alpha), artworkSize = 40.dp, shuffle = alarm.picksRandomTrack)
            if (alarm.isRecurring) SkipChips(alarm, now, alpha, onSkipNext, onUnskip)
        }
    }
}

@Composable
private fun SkipChips(
    alarm: Alarm,
    now: ZonedDateTime,
    alpha: Float,
    onSkipNext: () -> Unit,
    onUnskip: (LocalDate) -> Unit,
) {
    val today = now.toLocalDate()
    val skipped = alarm.skippedDates.filter { !it.isBefore(today) }.sorted()
    val next = if (alarm.enabled) alarm.nextSkippableDay(now) else null
    if (skipped.isEmpty() && next == null) return
    FlowRow(Modifier.alpha(alpha), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        skipped.forEach { day ->
            InputChip(
                selected = false,
                onClick = { onUnskip(day) },
                label = { Text("Skipping ${dayPhrase(day, today)}") },
                trailingIcon = {
                    Icon(Icons.Default.Close, contentDescription = "Don't skip", Modifier.size(InputChipDefaults.IconSize))
                },
            )
        }
        if (next != null) AssistChip(onClick = onSkipNext, label = { Text("Skip ${dayPhrase(next, today)}") })
    }
}
