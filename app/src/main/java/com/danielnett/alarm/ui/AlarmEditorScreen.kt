package com.danielnett.alarm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.danielnett.alarm.alarm.Alarm
import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.alarm.MusicType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

private val SNOOZE_CHOICES = listOf(5, 9, 10, 15, 20, 30)
private val DEFAULT_TIME: LocalTime = LocalTime.of(7, 0)
private const val DAY_MILLIS = 86_400_000L

/** Saves [Music] as its fields; an empty list for no music. */
private val MusicSaver =
    Saver<Music?, List<String>>(
        save = { music ->
            music?.run { listOf(type.name, id, title, subtitle, imageUrl.orEmpty()) } ?: emptyList()
        },
        restore = { fields ->
            if (fields.isEmpty()) null
            else Music(MusicType.valueOf(fields[0]), fields[1], fields[2], fields[3], fields[4].ifEmpty { null })
        },
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditorScreen(
    initial: Alarm?,
    newId: Long,
    onSave: (Alarm) -> Unit,
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
    onTestPlay: (music: Music, shuffle: Boolean) -> Unit,
    musicPicker: @Composable (onPicked: (Music) -> Unit, onDismiss: () -> Unit) -> Unit,
) {
    val now = rememberNow()
    val today = now.toLocalDate()
    val startTime = initial?.time ?: DEFAULT_TIME
    val timeState = rememberTimePickerState(startTime.hour, startTime.minute, is24Hour = true)
    val time = LocalTime.of(timeState.hour, timeState.minute)

    var repeatDays by rememberSaveable { mutableStateOf(initial?.repeatDays ?: emptySet()) }
    // A one-off day the user chose, kept while it is still ahead; null follows the time instead.
    var pickedDate by rememberSaveable {
        mutableStateOf(initial?.date?.takeIf { it.atTime(initial.time).atZone(now.zone).isAfter(now) })
    }
    var skipped by rememberSaveable { mutableStateOf(initial?.skippedDates ?: emptySet()) }
    var music by rememberSaveable(stateSaver = MusicSaver) { mutableStateOf(initial?.music) }
    var shuffle by rememberSaveable { mutableStateOf(initial?.shuffle ?: false) }
    var endsSleep by rememberSaveable { mutableStateOf(initial?.endsSleep ?: false) }
    var snooze by rememberSaveable { mutableStateOf(initial?.snoozeMinutes ?: Alarm.DEFAULT_SNOOZE_MINUTES) }
    var label by rememberSaveable { mutableStateOf(initial?.label ?: "") }

    var pickingMusic by rememberSaveable { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingSkip by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }

    val recurring = repeatDays.isNotEmpty()
    val oneOffDate = pickedDate ?: Alarm.nextDateFor(time, now)
    val passed = !recurring && !oneOffDate.atTime(time).atZone(now.zone).isAfter(now)
    val canShuffle = music?.type.let { it != null && it != MusicType.TRACK }

    fun build(music: Music): Alarm =
        Alarm(
            id = initial?.id ?: newId,
            time = time,
            music = music,
            label = label.trim(),
            enabled = true,
            repeatDays = repeatDays,
            date = if (recurring) null else pickedDate ?: Alarm.nextDateFor(time, ZonedDateTime.now()),
            skippedDates = if (recurring) skipped.filterTo(mutableSetOf()) { it.dayOfWeek in repeatDays } else emptySet(),
            shuffle = shuffle && music.type != MusicType.TRACK,
            endsSleep = endsSleep,
            snoozeMinutes = snooze,
        )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (initial == null) "New alarm" else "Edit alarm") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Discard changes")
                    }
                },
                actions = {
                    val chosen = music
                    TextButton(onClick = { chosen?.let { onSave(build(it)) } }, enabled = chosen != null && !passed) {
                        Text("Save")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                TimePicker(timeState)
            }

            SectionTitle("Repeat", if (recurring) repeatSummary(repeatDays) else "Once")
            FlowRow(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("Every day" to everyDay, "Weekdays" to weekdays, "Weekends" to weekend).forEach { (name, days) ->
                    val selected = repeatDays == days
                    FilterChip(
                        selected = selected,
                        onClick = { repeatDays = if (selected) emptySet() else days },
                        label = { Text(name) },
                    )
                }
            }
            DayToggles(repeatDays, onChange = { repeatDays = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            if (recurring) {
                SectionTitle("Skipped days")
                val upcoming = skipped.filter { it.dayOfWeek in repeatDays && !it.isBefore(today) }.sorted()
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    upcoming.forEach { day ->
                        InputChip(
                            selected = false,
                            onClick = { skipped = skipped - day },
                            label = { Text(relativeDay(day, today)) },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "Don't skip", Modifier.size(InputChipDefaults.IconSize))
                            },
                        )
                    }
                    AssistChip(
                        onClick = { pickingSkip = true },
                        label = { Text("Add day to skip") },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                    )
                }
            } else {
                ListItem(
                    headlineContent = { Text("Date") },
                    supportingContent = {
                        if (passed) {
                            Text("${relativeDay(oneOffDate, today)} · this time has passed", color = MaterialTheme.colorScheme.error)
                        } else {
                            Text(relativeDay(oneOffDate, today))
                        }
                    },
                    leadingContent = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    modifier = Modifier.padding(top = 8.dp).clickable { pickingDate = true },
                )
            }

            SectionTitle("Music")
            MusicCard(
                music = music,
                onPick = { pickingMusic = true },
                onTest = { music?.let { onTestPlay(it, shuffle && canShuffle) } },
            )
            if (canShuffle) {
                ListItem(
                    headlineContent = { Text("Shuffle") },
                    supportingContent = { Text("Starts with a random song from it") },
                    trailingContent = { Switch(checked = shuffle, onCheckedChange = null) },
                    modifier = Modifier.toggleable(value = shuffle, role = Role.Switch, onValueChange = { shuffle = it }),
                )
            }

            ListItem(
                headlineContent = { Text("End Sleep") },
                supportingContent = { Text("Turns off Do Not Disturb and Battery Saver when it rings") },
                trailingContent = { Switch(checked = endsSleep, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = endsSleep, role = Role.Switch, onValueChange = { endsSleep = it }),
            )

            SectionTitle("Snooze", "$snooze minutes")
            val choices = remember(snooze) { (SNOOZE_CHOICES + snooze).distinct().sorted() }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                choices.forEachIndexed { index, minutes ->
                    SegmentedButton(
                        selected = minutes == snooze,
                        onClick = { snooze = minutes },
                        shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                        icon = {},
                        label = { Text("$minutes") },
                    )
                }
            }

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Label") },
                placeholder = { Text("e.g. Work") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 24.dp, end = 16.dp),
            )

            if (onDelete != null) {
                TextButton(
                    onClick = { confirmingDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Delete alarm")
                }
            }
        }
    }

    if (pickingMusic) {
        Dialog(
            onDismissRequest = { pickingMusic = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                musicPicker({ music = it; pickingMusic = false }, { pickingMusic = false })
            }
        }
    }
    if (pickingDate) {
        DayPickerDialog(
            title = "Alarm date",
            initial = oneOffDate,
            minYear = today.year,
            isSelectable = { !it.isBefore(today) },
            onPicked = { pickedDate = it; pickingDate = false },
            onDismiss = { pickingDate = false },
        )
    }
    if (pickingSkip) {
        DayPickerDialog(
            title = "Day to skip",
            initial = null,
            minYear = today.year,
            isSelectable = { day ->
                day.dayOfWeek in repeatDays && day !in skipped &&
                    (day.isAfter(today) || day == today && time.isAfter(now.toLocalTime()))
            },
            onPicked = { skipped = skipped + it; pickingSkip = false },
            onDismiss = { pickingSkip = false },
        )
    }
    if (confirmingDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete alarm?") },
            text = { Text("This alarm will be removed.") },
            confirmButton = {
                TextButton(onClick = { confirmingDelete = false; onDelete() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionTitle(title: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Seven round toggles, Monday first, labelled with the locale's short day names. */
@Composable
private fun DayToggles(selected: Set<DayOfWeek>, onChange: (Set<DayOfWeek>) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEach { day ->
            val on = day in selected
            Surface(
                checked = on,
                onCheckedChange = { onChange(if (it) selected + day else selected - day) },
                modifier = Modifier.weight(1f).aspectRatio(1f),
                shape = CircleShape,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(day.shortName(), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Clip)
                }
            }
        }
    }
}

@Composable
private fun MusicCard(music: Music?, onPick: () -> Unit, onTest: () -> Unit) {
    Card(onClick = onPick, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (music == null) {
                MusicArtwork(url = null, size = 48.dp, icon = Icons.Default.Search)
                Column(Modifier.weight(1f)) {
                    Text("Choose music", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "A track, album or playlist from TIDAL",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                MusicSummary(music, Modifier.weight(1f))
                OutlinedButton(onClick = onTest, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Test")
                }
            }
        }
    }
}

/** A [DatePickerDialog] offering only the days [isSelectable] accepts. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPickerDialog(
    title: String,
    initial: LocalDate?,
    minYear: Int,
    isSelectable: (LocalDate) -> Boolean,
    onPicked: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectableDates = remember {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = isSelectable(utcTimeMillis.toUtcDate())

            override fun isSelectableYear(year: Int) = year >= minYear
        }
    }
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = initial?.let { it.toEpochDay() * DAY_MILLIS },
            selectableDates = selectableDates,
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onPicked(it.toUtcDate()) } },
                enabled = state.selectedDateMillis != null,
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(
            state,
            title = { Text(title, Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
        )
    }
}

/** DatePicker millis are UTC midnights. */
private fun Long.toUtcDate(): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(this, DAY_MILLIS))
