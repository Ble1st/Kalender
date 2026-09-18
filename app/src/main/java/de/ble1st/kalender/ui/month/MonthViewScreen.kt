package de.ble1st.kalender.ui.month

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
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.material3.LargeTopAppBar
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.kalender.KalenderApp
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
    onOpenDay: (LocalDate) -> Unit, // we can keep it for signature but maybe not use it
    onOpenSettings: () -> Unit,
    onNewEvent: (calendarId: Long, date: LocalDate) -> Unit,
    onOpenEvent: (objectId: Long) -> Unit,
    viewModel: MonthViewModel = viewModel(),
) {
    val month by viewModel.month.collectAsState()
    val selectedDate by viewModel.selectedDate.collectAsState()
    val occurrences by viewModel.occurrences.collectAsState()
    val calendars by viewModel.calendars.collectAsState()
    val hiddenCalendarIds by viewModel.hiddenCalendarIds.collectAsState()
    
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
                    text = "Kalender", // we might not have a string for this, just fallback
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(16.dp)
                )
                HorizontalDivider()
                LazyColumn {
                    items(calendars) { cal ->
                        val isVisible = !hiddenCalendarIds.contains(cal.id)
                        ListItem(
                            headlineContent = { Text(cal.displayName) },
                            leadingContent = {
                                Box(modifier = Modifier.size(12.dp).background(Color(cal.colorArgb), CircleShape))
                            },
                            trailingContent = {
                                Checkbox(
                                    checked = isVisible,
                                    onCheckedChange = { checked ->
                                        viewModel.toggleCalendarVisibility(cal.id, checked)
                                    }
                                )
                            },
                            modifier = Modifier.clickable {
                                viewModel.toggleCalendarVisibility(cal.id, !isVisible)
                            }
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
                            Icon(Icons.Filled.Menu, contentDescription = "Menu")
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
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                
                val initialPage = 10000 / 2
                val pagerState = rememberPagerState(
                    initialPage = initialPage,
                    pageCount = { 10000 }
                )
                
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

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth()
                ) { page ->
                    val offset = page - initialPage
                    val pageMonth = YearMonth.now().plusMonths(offset.toLong())
                    val gridDates = remember(pageMonth) { monthGridDates(pageMonth) }
                    
                    Column {
                        WeekdayHeader()
                        gridDates.chunked(7).forEach { week ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                week.forEach { date ->
                                    DayCell(
                                        date = date,
                                        inCurrentMonth = date.month == pageMonth.month,
                                        isToday = date == today,
                                        isSelected = date == selectedDate,
                                        colorDots = occurrencesByDate[date].orEmpty().distinct().take(4),
                                        onClick = { viewModel.selectDate(date) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                
                // Bottom Agenda
                Text(
                    text = "${selectedDate.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.GERMAN)}, ${selectedDate.dayOfMonth}.${selectedDate.monthValue}.${selectedDate.year}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )

                val dayOccurrences = remember(occurrences, selectedDate, viewModel.zone) {
                    occurrences.filter { occ ->
                        val first = EventDates.firstDate(occ.startUtcMillis, occ.allDay, viewModel.zone)
                        val last = EventDates.lastDate(occ.startUtcMillis, occ.endUtcMillis, occ.allDay, viewModel.zone)
                        !selectedDate.isBefore(first) && !selectedDate.isAfter(last)
                    }
                }

                val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.GERMAN) }

                if (dayOccurrences.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.day_agenda_empty), style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(dayOccurrences, key = { it.calendarObjectId.toString() + it.startUtcMillis }) { occurrence ->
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
                                                timeFormatter.withZone(viewModel.zone).format(startInstant) +
                                                    " – " + timeFormatter.withZone(viewModel.zone).format(endInstant),
                                            )
                                        }
                                        if (!occurrence.location.isNullOrBlank()) {
                                            Text(if (!occurrence.allDay) "  ·  ${occurrence.location}" else occurrence.location)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().clickable(onClick = {
                                    onOpenEvent(occurrence.calendarObjectId) // wait, what about instanceMillis? MonthViewScreen's onOpenEvent takes only objectId
                                }),
                            )
                        }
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
    isSelected: Boolean,
    colorDots: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .aspectRatio(0.85f)
            .padding(2.dp)
            .background(
                color = if (isSelected && !isToday) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                shape = MaterialTheme.shapes.small
            )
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
