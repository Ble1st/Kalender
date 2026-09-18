package de.ble1st.kalender.ui.month

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.kalender.R
import de.ble1st.kalender.data.EventDates
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthViewScreen(
    onOpenDay: (LocalDate) -> Unit,
    onOpenSettings: () -> Unit,
    onNewEvent: (calendarId: Long, date: LocalDate) -> Unit,
    onOpenEvent: (objectId: Long) -> Unit,
    viewModel: MonthViewModel = viewModel(),
) {
    val month by viewModel.month.collectAsState()
    val occurrences by viewModel.occurrences.collectAsState()
    val calendars by viewModel.calendars.collectAsState()
    val today = LocalDate.now()

    val occurrencesByDate = remember(occurrences) {
        // In der Gerätezeitzone gruppieren, damit ein Termin auf demselben Tag steht wie in Tages-
        // und Editor-Ansicht; mehrtägige Termine bekommen ihren Punkt an jedem berührten Tag.
        val byDate = HashMap<LocalDate, MutableList<Color>>()
        occurrences.forEach { occurrence ->
            val first = EventDates.firstDate(occurrence.startUtcMillis, occurrence.allDay, viewModel.zone)
            val last = EventDates.lastDate(occurrence.startUtcMillis, occurrence.endUtcMillis, occurrence.allDay, viewModel.zone)
            var day = first
            while (!day.isAfter(last)) {
                byDate.getOrPut(day) { mutableListOf() }.add(Color(occurrence.calendarColorArgb))
                day = day.plusDays(1)
            }
        }
        byDate
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(month.month.getDisplayName(TextStyle.FULL, Locale.GERMAN) + " " + month.year)
                },
                actions = {
                    IconButton(onClick = viewModel::previousMonth) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = null)
                    }
                    IconButton(onClick = viewModel::goToToday) {
                        Icon(Icons.Filled.Today, contentDescription = stringResource(R.string.month_today))
                    }
                    IconButton(onClick = viewModel::nextMonth) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = null)
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings))
                    }
                },
            )
        },
        floatingActionButton = {
            val defaultCalendarId = calendars.firstOrNull { it.accountId == null }?.id ?: calendars.firstOrNull()?.id
            if (defaultCalendarId != null) {
                FloatingActionButton(onClick = { onNewEvent(defaultCalendarId, today) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add))
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            WeekdayHeader()
            val gridDates = remember(month) { monthGridDates(month) }
            gridDates.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { date ->
                        DayCell(
                            date = date,
                            inCurrentMonth = date.month == month.month,
                            isToday = date == today,
                            colorDots = occurrencesByDate[date].orEmpty().distinct().take(4),
                            onClick = { onOpenDay(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekdayHeader() {
    val days = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        days.forEach { day ->
            Text(
                text = day.getDisplayName(TextStyle.SHORT, Locale.GERMAN),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    inCurrentMonth: Boolean,
    isToday: Boolean,
    colorDots: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .aspectRatio(0.85f)
            .padding(2.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(
                    color = if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    inCurrentMonth -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                },
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 2.dp)) {
            colorDots.forEach { color ->
                Box(modifier = Modifier.size(4.dp).background(color, CircleShape))
            }
        }
    }
}

private fun monthGridDates(month: YearMonth): List<LocalDate> {
    val firstOfMonth = month.atDay(1)
    val leadingDays = ((firstOfMonth.dayOfWeek.value - DayOfWeek.MONDAY.value) + 7) % 7
    val gridStart = firstOfMonth.minusDays(leadingDays.toLong())
    return (0 until 42).map { gridStart.plusDays(it.toLong()) }
}
