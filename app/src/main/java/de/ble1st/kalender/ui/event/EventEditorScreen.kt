package de.ble1st.kalender.ui.event

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.kalender.R
import de.ble1st.kalender.ical.RepeatRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorScreen(
    objectId: Long?,
    instanceMillis: Long?,
    defaultCalendarId: Long?,
    defaultDate: LocalDate,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
    viewModel: EventEditorViewModel = viewModel(),
) {
    viewModel.initialize(objectId, instanceMillis, defaultCalendarId, defaultDate)
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val isSaved = viewModel.isSaved
    val isDeleted = viewModel.isDeleted
    var showDeleteConfirm by remember { mutableStateOf(false) }
    // null = keine Rückfrage nötig; sonst wird zuerst der Umfang erfragt, bevor gespeichert/gelöscht wird.
    var pendingScopeAction by remember { mutableStateOf<((EditScope) -> Unit)?>(null) }

    // Navigation ist ein Seiteneffekt und darf nicht direkt im Composable-Body laufen: sonst
    // verlässt onSaved()/onDeleted() den Bildschirm mitten in der Komposition und die ComposeView
    // bleibt mit sichtbarkeitslosem, nullgroßem Root hängen (nur per App-Neustart behebbar).
    LaunchedEffect(isSaved) { if (isSaved) onSaved() }
    LaunchedEffect(isDeleted) { if (isDeleted) onDeleted() }

    fun saveClicked() {
        if (viewModel.isRecurringInstance) pendingScopeAction = { scope -> viewModel.save(scope) } else viewModel.save()
    }

    fun deleteClicked() {
        if (viewModel.isRecurringInstance) pendingScopeAction = { scope -> viewModel.delete(scope) } else viewModel.delete()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (objectId == null) R.string.event_new_title else R.string.event_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (objectId != null) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                    IconButton(onClick = ::saveClicked, enabled = viewModel.title.isNotBlank() && viewModel.calendarId != 0L) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.action_save))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = viewModel.title,
                onValueChange = { viewModel.title = it },
                label = { Text(stringResource(R.string.event_title_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = viewModel.location,
                onValueChange = { viewModel.location = it },
                label = { Text(stringResource(R.string.event_location_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = viewModel.description,
                onValueChange = { viewModel.description = it },
                label = { Text(stringResource(R.string.event_description_label)) },
                modifier = Modifier.fillMaxWidth(),
            )

            CalendarDropdown(
                calendars = calendars,
                selectedId = viewModel.calendarId,
                onSelected = { viewModel.calendarId = it },
            )

            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.event_allday_label), modifier = Modifier.weight(1f))
                Switch(checked = viewModel.allDay, onCheckedChange = { viewModel.allDay = it })
            }

            DateTimeRow(
                label = stringResource(R.string.event_start_label),
                date = viewModel.startDate,
                time = viewModel.startTime,
                allDay = viewModel.allDay,
                onDateChange = { viewModel.startDate = it },
                onTimeChange = { viewModel.startTime = it },
            )
            DateTimeRow(
                label = stringResource(R.string.event_end_label),
                date = viewModel.endDate,
                time = viewModel.endTime,
                allDay = viewModel.allDay,
                onDateChange = { viewModel.endDate = it },
                onTimeChange = { viewModel.endTime = it },
            )

            RepeatSection(
                repeat = viewModel.repeat,
                onRepeatChange = { viewModel.repeat = it },
                repeatUntil = viewModel.repeatUntil,
                onRepeatUntilChange = { viewModel.repeatUntil = it },
            )

            ReminderSection(
                reminderMinutes = viewModel.reminderMinutes,
                onReminderChange = { viewModel.reminderMinutes = it },
            )
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.event_delete_confirm_title)) },
            text = { Text(stringResource(R.string.event_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = { showDeleteConfirm = false; deleteClicked() }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    pendingScopeAction?.let { action ->
        EditScopeDialog(
            onDismiss = { pendingScopeAction = null },
            onScopeChosen = { scope -> pendingScopeAction = null; action(scope) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarDropdown(
    calendars: List<de.ble1st.kalender.data.db.CalendarEntity>,
    selectedId: Long,
    onSelected: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = calendars.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.displayName ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.event_calendar_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            calendars.forEach { calendar ->
                DropdownMenuItem(
                    text = { Text(calendar.displayName) },
                    onClick = { onSelected(calendar.id); expanded = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateTimeRow(
    label: String,
    date: LocalDate,
    time: LocalTime,
    allDay: Boolean,
    onDateChange: (LocalDate) -> Unit,
    onTimeChange: (LocalTime) -> Unit,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.GERMAN) }
    val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.GERMAN) }

    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        TextButton(onClick = { showDatePicker = true }) { Text(date.format(dateFormatter)) }
        if (!allDay) {
            TextButton(onClick = { showTimePicker = true }) { Text(time.format(timeFormatter)) }
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onDateChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) {
            DatePicker(state = state)
        }
    }

    if (showTimePicker) {
        val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.event_start_label)) },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = { onTimeChange(LocalTime.of(state.hour, state.minute)); showTimePicker = false }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun RepeatSection(
    repeat: RepeatRule,
    onRepeatChange: (RepeatRule) -> Unit,
    repeatUntil: LocalDate?,
    onRepeatUntilChange: (LocalDate?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val labelFor = @Composable { rule: RepeatRule ->
        when (rule) {
            RepeatRule.NONE -> stringResource(R.string.event_repeat_none)
            RepeatRule.DAILY -> stringResource(R.string.event_repeat_daily)
            RepeatRule.WEEKLY -> stringResource(R.string.event_repeat_weekly)
            RepeatRule.MONTHLY -> stringResource(R.string.event_repeat_monthly)
            RepeatRule.YEARLY -> stringResource(R.string.event_repeat_yearly)
        }
    }

    Column {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.event_repeat_label), modifier = Modifier.weight(1f))
            Button(onClick = { expanded = true }) { Text(labelFor(repeat)) }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            RepeatRule.entries.forEach { rule ->
                DropdownMenuItem(text = { Text(labelFor(rule)) }, onClick = { onRepeatChange(rule); expanded = false })
            }
        }

        if (repeat != RepeatRule.NONE) {
            var showUntilPicker by remember { mutableStateOf(false) }
            val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.GERMAN) }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.event_repeat_until_label), modifier = Modifier.weight(1f))
                TextButton(onClick = { showUntilPicker = true }) {
                    Text(repeatUntil?.format(dateFormatter) ?: "–")
                }
            }
            if (showUntilPicker) {
                val state = androidx.compose.material3.rememberDatePickerState(
                    initialSelectedDateMillis = (repeatUntil ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                )
                DatePickerDialog(
                    onDismissRequest = { showUntilPicker = false },
                    confirmButton = {
                        TextButton(onClick = {
                            state.selectedDateMillis?.let {
                                onRepeatUntilChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                            }
                            showUntilPicker = false
                        }) { Text(stringResource(R.string.action_save)) }
                    },
                    dismissButton = { TextButton(onClick = { showUntilPicker = false }) { Text(stringResource(R.string.action_cancel)) } },
                ) {
                    DatePicker(state = state)
                }
            }
        }
    }
}

private val REMINDER_OPTIONS = listOf(null, 5, 15, 60, 24 * 60)

@Composable
private fun reminderLabel(minutes: Int?): String = when (minutes) {
    null -> stringResource(R.string.event_reminder_none)
    5 -> stringResource(R.string.event_reminder_5_min)
    15 -> stringResource(R.string.event_reminder_15_min)
    60 -> stringResource(R.string.event_reminder_60_min)
    24 * 60 -> stringResource(R.string.event_reminder_1_day)
    else -> minutes.toString()
}

@Composable
private fun ReminderSection(reminderMinutes: Int?, onReminderChange: (Int?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.event_reminder_label), modifier = Modifier.weight(1f))
        Button(onClick = { expanded = true }) { Text(reminderLabel(reminderMinutes)) }
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        REMINDER_OPTIONS.forEach { minutes ->
            DropdownMenuItem(text = { Text(reminderLabel(minutes)) }, onClick = { onReminderChange(minutes); expanded = false })
        }
    }
}

/** Fragt bei einem geöffneten Serienvorkommen, ob Speichern/Löschen nur dieses Vorkommen oder die
 * ganze Serie betrifft – ohne diese Rückfrage würde eine Änderung sonst unbemerkt entweder nur lokal
 * an einem Vorkommen oder ungewollt an der gesamten Serie landen. */
@Composable
private fun EditScopeDialog(onDismiss: () -> Unit, onScopeChosen: (EditScope) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.event_scope_dialog_title)) },
        text = {},
        confirmButton = {
            TextButton(onClick = { onScopeChosen(EditScope.WHOLE_SERIES) }) {
                Text(stringResource(R.string.event_scope_whole_series))
            }
        },
        dismissButton = {
            TextButton(onClick = { onScopeChosen(EditScope.THIS_OCCURRENCE) }) {
                Text(stringResource(R.string.event_scope_this_occurrence))
            }
        },
    )
}
