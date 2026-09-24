package de.ble1st.kalender.ui.month

import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.kalender.ui.theme.KalenderTheme
import java.time.ZoneId
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import de.ble1st.kalender.data.EventOccurrence
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MonthViewScreen(
    onOpenSettings: () -> Unit,
    onNewEvent: (calendarId: Long, date: LocalDate) -> Unit,
    onOpenEvent: (objectId: Long, instanceMillis: Long?) -> Unit,
    viewModel: MonthViewModel = viewModel(),
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val selectedDate by viewModel.selectedDate.collectAsStateWithLifecycle()
    val occurrences by viewModel.occurrences.collectAsStateWithLifecycle()
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val hiddenCalendarIds by viewModel.hiddenCalendarIds.collectAsStateWithLifecycle()

    val today = LocalDate.now()

    val occurrencesByDate = remember(occurrences) {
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

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = stringResource(R.string.calendar_manage_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(16.dp).semantics { heading() },
                )
                HorizontalDivider()
                LazyColumn {
                    items(calendars, key = { it.id }) { cal ->
                        val isVisible = !hiddenCalendarIds.contains(cal.id)
                        // Ganze Zeile ist der Umschalter (Role.Checkbox); die Checkbox selbst ist nur
                        // Anzeige – sonst gäbe es zwei Tippziele mit derselben Wirkung.
                        ListItem(
                            headlineContent = { Text(cal.displayName) },
                            leadingContent = {
                                Box(modifier = Modifier.size(12.dp).background(Color(cal.colorArgb), CircleShape))
                            },
                            trailingContent = { Checkbox(checked = isVisible, onCheckedChange = null) },
                            modifier = Modifier.toggleable(
                                value = isVisible,
                                role = Role.Checkbox,
                                onValueChange = { checked -> viewModel.toggleCalendarVisibility(cal.id, checked) },
                            ),
                        )
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(month.month.getDisplayName(TextStyle.FULL, Locale.GERMAN) + " " + month.year)
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.calendar_manage_title))
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::goToToday) {
                            Icon(Icons.Filled.Today, contentDescription = stringResource(R.string.month_today))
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
                    FloatingActionButton(onClick = { onNewEvent(defaultCalendarId, selectedDate) }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add))
                    }
                }
            },
        ) { padding ->
            val initialPage = PAGE_COUNT / 2
            val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { PAGE_COUNT })

            LaunchedEffect(month) {
                val currentOffset = pagerState.currentPage - initialPage
                val pagerMonth = YearMonth.now().plusMonths(currentOffset.toLong())
                if (pagerMonth != month) {
                    val diff = month.year * 12 + month.monthValue - (YearMonth.now().year * 12 + YearMonth.now().monthValue)
                    pagerState.animateScrollToPage(initialPage + diff)
                }
            }

            LaunchedEffect(pagerState.currentPage) {
                val currentOffset = pagerState.currentPage - initialPage
                val pagerMonth = YearMonth.now().plusMonths(currentOffset.toLong())
                if (pagerMonth != month) {
                    viewModel.setMonth(pagerMonth)
                }
            }

            val dayOccurrences = remember(occurrences, selectedDate, viewModel.zone) {
                occurrences.filter { occ ->
                    val first = EventDates.firstDate(occ.startUtcMillis, occ.allDay, viewModel.zone)
                    val last = EventDates.lastDate(occ.startUtcMillis, occ.endUtcMillis, occ.allDay, viewModel.zone)
                    !selectedDate.isBefore(first) && !selectedDate.isAfter(last)
                }
            }

            val monthGrid: @Composable (Modifier) -> Unit = { modifier ->
                HorizontalPager(state = pagerState, modifier = modifier) { page ->
                    val pageMonth = YearMonth.now().plusMonths((page - initialPage).toLong())
                    MonthGrid(
                        month = pageMonth,
                        today = today,
                        selectedDate = selectedDate,
                        occurrencesByDate = occurrencesByDate,
                        onSelect = viewModel::selectDate,
                    )
                }
            }
            val agenda: @Composable (Modifier) -> Unit = { modifier ->
                DayAgendaList(
                    date = selectedDate,
                    occurrences = dayOccurrences,
                    zone = viewModel.zone,
                    onOpenEvent = onOpenEvent,
                    modifier = modifier,
                )
            }

            // Adaptiv (Audit 2026-09-23, A1): Ab targetSdk 36 ignoriert Android auf großen Displays
            // Orientierungs-/Größenvorgaben. Auf breiten Fenstern (Tablet, Foldable offen, Querformat)
            // stehen Monatsraster und Tagesagenda deshalb nebeneinander statt übereinander – im
            // Querformat hätte das Raster mit seinen hochformatigen Zellen sonst keinen Platz.
            BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding)) {
                val sideBySide = maxWidth >= WIDE_LAYOUT_MIN_WIDTH || maxWidth > maxHeight
                if (sideBySide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        monthGrid(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                        )
                        VerticalDivider()
                        agenda(Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        monthGrid(Modifier.fillMaxWidth())
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        agenda(Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    selectedDate: LocalDate,
    occurrencesByDate: Map<LocalDate, List<Color>>,
    onSelect: (LocalDate) -> Unit,
) {
    val gridDates = remember(month) { monthGridDates(month) }
    Column {
        WeekdayHeader()
        gridDates.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    val dots = occurrencesByDate[date].orEmpty()
                    DayCell(
                        date = date,
                        inCurrentMonth = date.month == month.month,
                        isToday = date == today,
                        isSelected = date == selectedDate,
                        colorDots = dots.distinct().take(4),
                        eventCount = dots.size,
                        onClick = { onSelect(date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayAgendaList(
    date: LocalDate,
    occurrences: List<EventOccurrence>,
    zone: ZoneId,
    onOpenEvent: (objectId: Long, instanceMillis: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val headingFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.GERMAN) }
    val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.GERMAN) }
    Column(modifier = modifier) {
        Text(
            text = headingFormatter.format(date),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        )
        if (occurrences.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.day_agenda_empty), style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(occurrences, key = { it.calendarObjectId.toString() + "_" + it.startUtcMillis }) { occurrence ->
                    AgendaRow(
                        occurrence = occurrence,
                        timeText = if (occurrence.allDay) {
                            stringResource(R.string.day_agenda_all_day)
                        } else {
                            val start = java.time.Instant.ofEpochMilli(occurrence.startUtcMillis)
                            val end = java.time.Instant.ofEpochMilli(occurrence.endUtcMillis)
                            timeFormatter.withZone(zone).format(start) + " – " + timeFormatter.withZone(zone).format(end)
                        },
                        // instanceMillis mitgeben: bei Serien öffnet sich sonst das erste statt des
                        // angetippten Vorkommens (gleiches Verhalten wie DayAgendaScreen).
                        onClick = { onOpenEvent(occurrence.calendarObjectId, occurrence.instanceMillis) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AgendaRow(occurrence: EventOccurrence, timeText: String, onClick: () -> Unit) {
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
            val location = occurrence.location
            Text(if (location.isNullOrBlank()) timeText else "$timeText  ·  $location")
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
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
    isSelected: Boolean,
    colorDots: List<Color>,
    eventCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // TalkBack las bisher nur die nackte Tageszahl; Farbpunkte sind für Screenreader unsichtbar.
    // Deshalb eine vollständige Beschreibung (Datum, Heute, Terminanzahl) und der Auswahlzustand.
    val description = buildString {
        append(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.GERMAN).format(date))
        if (isToday) append(", ").append(stringResource(R.string.month_today))
        if (eventCount > 0) append(", ").append(pluralStringResource(R.plurals.month_event_count, eventCount, eventCount))
    }
    Column(
        modifier = modifier
            .aspectRatio(0.85f)
            .padding(2.dp)
            .background(
                color = if (isSelected && !isToday) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                shape = MaterialTheme.shapes.small
            )
            .selectable(selected = isSelected, onClick = onClick, role = Role.Tab)
            .clearAndSetSemantics { contentDescription = description },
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
                    isSelected && !isToday -> MaterialTheme.colorScheme.onPrimaryContainer
                    inCurrentMonth -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                },
                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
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

private const val PAGE_COUNT = 10_000
private val WIDE_LAYOUT_MIN_WIDTH = 600.dp

@Preview(showBackground = true, widthDp = 360)
@Preview(showBackground = true, widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MonthGridPreview() {
    KalenderTheme {
        val today = LocalDate.of(2026, 9, 23)
        MonthGrid(
            month = YearMonth.of(2026, 9),
            today = today,
            selectedDate = today.plusDays(2),
            occurrencesByDate = mapOf(today to listOf(Color(0xFF3B4291)), today.plusDays(2) to listOf(Color(0xFF2E7D32), Color(0xFFC62828))),
            onSelect = {},
        )
    }
}

@Preview(showBackground = true, fontScale = 1.5f)
@Composable
private fun AgendaRowPreview() {
    KalenderTheme {
        AgendaRow(
            occurrence = EventOccurrence(
                calendarObjectId = 1, calendarId = 1, calendarColorArgb = 0xFF3B4291.toInt(), uid = "p",
                title = "Zahnarzt", location = "Praxis Dr. Muster", description = null,
                startUtcMillis = 0, endUtcMillis = 3_600_000, allDay = false,
            ),
            timeText = "10:00 – 11:00",
            onClick = {},
        )
    }
}
