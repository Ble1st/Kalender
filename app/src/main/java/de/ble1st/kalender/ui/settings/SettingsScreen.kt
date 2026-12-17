package de.ble1st.kalender.ui.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.kalender.KalenderApp
import de.ble1st.kalender.R
import de.ble1st.kalender.settings.KalenderPreferences
import de.ble1st.kalender.sync.CalDavSyncEngine
import de.ble1st.kalender.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SYNC_INTERVAL_OPTIONS_MINUTES = listOf(15, 30, 60, 120, 360, 1440)
private val CALENDAR_COLOR_OPTIONS = listOf(0xFF3B4291, 0xFFB23A54, 0xFF2E7D5B, 0xFFB2842E, 0xFF6A4C93).map { it.toInt() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenAccountSetup: () -> Unit, onOpenLizenzen: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as KalenderApp
    val scope = rememberCoroutineScope()

    // Flows einmalig merken – sonst liefert jede Rekomposition einen neuen Flow und das Sammeln
    // beginnt jedes Mal von vorn (samt erneuter Datenbankabfrage).
    val accountFlow = remember { app.database.accountDao().observeAccount() }
    val calendarsFlow = remember { app.repository.observeCalendars() }
    val account by accountFlow.collectAsStateWithLifecycle(initialValue = null)
    val syncInterval by app.preferences.syncIntervalMinutes.collectAsStateWithLifecycle(
        initialValue = KalenderPreferences.DEFAULT_SYNC_INTERVAL_MINUTES,
    )
    val calendars by calendarsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val lastSyncResult by app.syncEngine.lastSyncResult.collectAsStateWithLifecycle()

    var showInfoDialog by remember { mutableStateOf(false) }
    var showIntervalMenu by remember { mutableStateOf(false) }
    var showAddCalendarDialog by remember { mutableStateOf(false) }
    var importExportStatus by remember { mutableStateOf<String?>(null) }

    // Außerhalb des Callbacks auflösen: stringResource folgt Konfigurationswechseln (Sprache),
    // context.getString im Callback nicht (Lint LocalContextGetResourceValueCall).
    val importFailedText = stringResource(R.string.settings_import_failed)
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val targetCalendarId = calendars.firstOrNull { it.accountId == null }?.id ?: calendars.firstOrNull()?.id
        scope.launch {
            importExportStatus = if (targetCalendarId == null) {
                importFailedText
            } else {
                runImport(context, app, targetCalendarId, uri)
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch { importExportStatus = runExport(context, app, uri) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = { showInfoDialog = true }) {
                        Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.action_info))
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_account_section)) },
                supportingContent = {
                    Text(account?.let { "${it.username}@${it.serverUrl}" } ?: stringResource(R.string.settings_no_account))
                },
                modifier = Modifier.fillMaxWidth(),
                trailingContent = { TextButton(onClick = onOpenAccountSetup) { Text(stringResource(R.string.account_setup_title)) } },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_sync_interval_label)) },
                supportingContent = { Text(formatInterval(syncInterval)) },
                modifier = Modifier.fillMaxWidth(),
                trailingContent = {
                    Column {
                        TextButton(onClick = { showIntervalMenu = true }) { Text(formatInterval(syncInterval)) }
                        DropdownMenu(expanded = showIntervalMenu, onDismissRequest = { showIntervalMenu = false }) {
                            SYNC_INTERVAL_OPTIONS_MINUTES.forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text(formatInterval(minutes)) },
                                    onClick = {
                                        showIntervalMenu = false
                                        scope.launch {
                                            app.preferences.setSyncIntervalMinutes(minutes)
                                            SyncScheduler.schedulePeriodic(app, minutes)
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_sync_now)) },
                supportingContent = {
                    when (val result = lastSyncResult) {
                        is CalDavSyncEngine.SyncResult.Success -> Text(stringResource(R.string.sync_success))
                        is CalDavSyncEngine.SyncResult.Failure -> Text(result.message)
                        else -> {}
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                trailingContent = {
                    Button(onClick = { SyncScheduler.triggerImmediateSync(app) }) {
                        Text(stringResource(R.string.settings_sync_now))
                    }
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_import_export_section)) },
                supportingContent = importExportStatus?.let { status -> ({ Text(status) }) },
                modifier = Modifier.fillMaxWidth(),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_import_ics)) },
                modifier = Modifier.fillMaxWidth().clickable {
                    importLauncher.launch(arrayOf("text/calendar", "application/octet-stream", "*/*"))
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_export_ics)) },
                modifier = Modifier.fillMaxWidth().clickable { exportLauncher.launch("kalender-export.ics") },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.calendar_manage_title)) },
                modifier = Modifier.fillMaxWidth(),
                trailingContent = {
                    IconButton(onClick = { showAddCalendarDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add))
                    }
                },
            )
            calendars.forEach { calendar ->
                ListItem(
                    leadingContent = {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier.size(16.dp).background(Color(calendar.colorArgb), CircleShape),
                            )
                        }
                    },
                    headlineContent = { Text(calendar.displayName) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ListItem(
                headlineContent = { Text(stringResource(R.string.lizenzen_title)) },
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenLizenzen),
            )
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text(stringResource(R.string.info_title)) },
            text = { Text(stringResource(R.string.info_body)) },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text(stringResource(R.string.info_close)) } },
        )
    }

    if (showAddCalendarDialog) {
        AddLocalCalendarDialog(
            onDismiss = { showAddCalendarDialog = false },
            onCreate = { name, color ->
                scope.launch { app.repository.createLocalCalendar(name, color) }
                showAddCalendarDialog = false
            },
        )
    }
}

private suspend fun runImport(context: Context, app: KalenderApp, calendarId: Long, uri: Uri): String {
    val text = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
    } ?: return context.getString(R.string.settings_import_failed)
    val result = runCatching { app.repository.importIcs(calendarId, text) }.getOrNull()
        ?: return context.getString(R.string.settings_import_failed)
    return context.getString(R.string.settings_import_success, result.imported, result.updated, result.skipped)
}

private suspend fun runExport(context: Context, app: KalenderApp, uri: Uri): String {
    val (text, count) = app.repository.exportIcs()
    val written = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }.isSuccess
    }
    return if (written) context.resources.getQuantityString(R.plurals.settings_export_success, count, count) else context.getString(R.string.settings_export_failed)
}

private fun formatInterval(minutes: Int): String = when {
    minutes % 1440 == 0 -> "${minutes / 1440} Tag(e)"
    minutes % 60 == 0 -> "${minutes / 60} Std."
    else -> "$minutes Min."
}

@Composable
private fun AddLocalCalendarDialog(onDismiss: () -> Unit, onCreate: (String, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(CALENDAR_COLOR_OPTIONS.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.calendar_manage_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.calendar_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Farbwahl als RadioGroup: 48-dp-Tippfläche je Farbe (vorher 28 dp) und für TalkBack
                // "Farbe 2 von 6, ausgewählt" statt eines stummen, unbeschrifteten Kreises.
                Row(modifier = Modifier.padding(top = 12.dp).selectableGroup()) {
                    CALENDAR_COLOR_OPTIONS.forEachIndexed { index, color ->
                        val isSelected = color == selectedColor
                        val description = stringResource(R.string.calendar_color_option, index + 1, CALENDAR_COLOR_OPTIONS.size)
                        androidx.compose.foundation.layout.Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .selectable(selected = isSelected, role = Role.RadioButton, onClick = { selectedColor = color })
                                .semantics { contentDescription = description },
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .border(if (isSelected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .padding(4.dp)
                                    .background(Color(color), CircleShape),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name, selectedColor) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
