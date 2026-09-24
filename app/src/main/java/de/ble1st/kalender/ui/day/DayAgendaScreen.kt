package de.ble1st.kalender.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.kalender.KalenderApp
import de.ble1st.kalender.R
import de.ble1st.kalender.data.EventOccurrence
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayAgendaScreen(
    date: LocalDate,
    onBack: () -> Unit,
    onOpenEvent: (objectId: Long, instanceMillis: Long?) -> Unit,
    onNewEvent: (calendarId: Long, date: LocalDate) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as KalenderApp
    val zone = remember { ZoneId.systemDefault() }

    // Tagesgrenzen in der Gerätezeitzone, nicht in UTC – sonst verschieben sich Terminliste und
    // Sichtbarkeit um den UTC-Versatz (z.B. Termine ab 22 Uhr Sommerzeit erscheinen erst am Folgetag).
    val dayStart = remember(date, zone) { date.atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayEnd = remember(date, zone) { date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1 }
    val occurrencesFlow = remember(date, zone) { app.repository.observeOccurrences(dayStart, dayEnd, zone) }
    val occurrences by occurrencesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    // remember: ohne würde jede Rekomposition einen neuen Flow liefern und das Sammeln neu starten.
    val calendarsFlow = remember { app.repository.observeCalendars() }
    val calendars by calendarsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.GERMAN) }

    Scaffold(
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(remember(date) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.GERMAN).format(date) })
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        floatingActionButton = {
            val defaultCalendarId = calendars.firstOrNull { it.accountId == null }?.id ?: calendars.firstOrNull()?.id
            if (defaultCalendarId != null) {
                ExtendedFloatingActionButton(onClick = { onNewEvent(defaultCalendarId, date) }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.action_add), modifier = Modifier.padding(start = 8.dp))
                }
            }
        },
    ) { padding ->
        if (occurrences.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.day_agenda_empty), style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(occurrences, key = { it.calendarObjectId.toString() + "_" + it.startUtcMillis }) { occurrence ->
                    OccurrenceRow(occurrence, timeFormatter, zone, onClick = { onOpenEvent(occurrence.calendarObjectId, occurrence.instanceMillis) })
                }
            }
        }
    }
}

@Composable
private fun OccurrenceRow(occurrence: EventOccurrence, timeFormatter: DateTimeFormatter, zone: ZoneId, onClick: () -> Unit) {
    ListItem(
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.size(12.dp).background(Color(occurrence.calendarColorArgb), CircleShape))
            }
        },
        headlineContent = { Text(occurrence.title.ifBlank { "–" }) },
        supportingContent = {
            Row {
                if (occurrence.allDay) {
                    Text(stringResource(R.string.day_agenda_all_day))
                } else {
                    val startInstant = java.time.Instant.ofEpochMilli(occurrence.startUtcMillis)
                    val endInstant = java.time.Instant.ofEpochMilli(occurrence.endUtcMillis)
                    Text(
                        timeFormatter.withZone(zone).format(startInstant) +
                            " – " + timeFormatter.withZone(zone).format(endInstant),
                    )
                }
                if (!occurrence.location.isNullOrBlank()) {
                    Text(if (!occurrence.allDay) "  ·  ${occurrence.location}" else occurrence.location)
                }
            }
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}
