package io.github.carnager.opencal.ui.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import java.time.LocalDate
import java.time.YearMonth

private sealed interface AgendaRow {
    val key: Any
    data class MonthHeader(val month: YearMonth) : AgendaRow { override val key get() = "m$month" }
    data class Day(val day: LocalDate, val events: List<EventInstance>) : AgendaRow { override val key get() = day }
    data class Empty(val day: LocalDate) : AgendaRow { override val key get() = "e$day" }
}

/** Everything coming up, day by day, without the empty days in between. Scrolls on for ever. */
@Composable
fun AgendaList(
    vm: CalendarViewModel,
    onEvent: (EventInstance) -> Unit,
    contentPadding: PaddingValues,
) {
    val anchor = remember { vm.weekStartOf(vm.selectedDate) }
    var weeksBefore by remember { mutableIntStateOf(0) }
    var weeksAfter by remember { mutableIntStateOf(12) }
    val first = anchor.minusWeeks(weeksBefore.toLong())
    val count = weeksBefore + weeksAfter
    LaunchedEffect(first, count) {
        var w = 0
        while (w < count) { vm.ensureWeeks(first.plusWeeks(w.toLong()), minOf(6, count - w)); w += 6 }
    }
    val today = vm.today
    val rows by remember(first, count, today) {
        derivedStateOf {
            buildList<AgendaRow> {
                var lastMonth: YearMonth? = null
                for (w in 0 until count) {
                    val week = first.plusWeeks(w.toLong())
                    val days = vm.weeks[week] ?: continue
                    for (d in 0 until 7) {
                        val day = week.plusDays(d.toLong())
                        val events = days[d]
                        if (events.isEmpty() && day != today) continue
                        val month = YearMonth.from(day)
                        if (month != lastMonth) { add(AgendaRow.MonthHeader(month)); lastMonth = month }
                        add(if (events.isEmpty()) AgendaRow.Empty(day) else AgendaRow.Day(day, events))
                    }
                }
            }
        }
    }
    val list = rememberLazyListState()
    var scrolledToStart by remember { mutableStateOf(false) }
    LaunchedEffect(rows.isNotEmpty()) {
        if (rows.isEmpty() || scrolledToStart) return@LaunchedEffect
        val start = maxOf(today, vm.selectedDate)
        val index = rows.indexOfFirst { (it is AgendaRow.Day && it.day >= start) || (it is AgendaRow.Empty && it.day >= start) }
        // One more for the "earlier" button; one less to keep the month's heading in view.
        if (index > 0) list.scrollToItem(index + 1 - if (rows[index - 1] is AgendaRow.MonthHeader) 1 else 0)
        scrolledToStart = true
    }
    // Load further weeks as the end comes into view.
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 8 && weeksAfter < 520) weeksAfter += 8 }
    }
    LazyColumn(state = list, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
        item(key = "earlier") {
            TextButton(onClick = { weeksBefore += 8 }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text("Frühere Termine")
            }
        }
        items(rows, key = { it.key }, contentType = { it::class }) { row ->
            when (row) {
                is AgendaRow.MonthHeader -> Text(
                    Fmt.monthYear.format(row.month),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp),
                )
                is AgendaRow.Day -> AgendaDay(row.day, row.events, today, onEvent)
                is AgendaRow.Empty -> AgendaDay(row.day, emptyList(), today, onEvent)
            }
        }
    }
}

@Composable
private fun AgendaDay(day: LocalDate, events: List<EventInstance>, today: LocalDate, onEvent: (EventInstance) -> Unit) {
    val cal = LocalCalColors.current
    val isToday = day == today
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.width(52.dp).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                Fmt.weekdayShort(day.dayOfWeek),
                style = MaterialTheme.typography.labelMedium,
                color = if (isToday) cal.todayAccent else cal.muted,
            )
            Box(
                Modifier.size(34.dp).then(if (isToday) Modifier.clip(CircleShape).background(cal.todayAccent) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    day.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (isToday) cal.onTodayAccent else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (events.isEmpty()) {
                Text(
                    "Keine Termine",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cal.muted,
                    modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                )
            }
            for (e in events) AgendaEvent(e, day, onEvent)
        }
    }
}

@Composable
private fun AgendaEvent(e: EventInstance, day: LocalDate, onEvent: (EventInstance) -> Unit) {
    val cal = LocalCalColors.current
    val solid = eventFill(e.color, cal.dark)
    val ground = solid.copy(alpha = if (cal.dark) 0.22f else 0.13f).compositeOver(MaterialTheme.colorScheme.surface)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ground)
            .clickable { onEvent(e) }
            .padding(start = 0.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(48.dp).background(solid))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                e.title.ifEmpty { "(ohne Titel)" },
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                timeText(e, day) + if (e.location.isNotEmpty()) " · ${e.location}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How an occurrence's time reads on [day]: "Ganztägig", "09:00 – 10:30", "bis 14:00", … */
fun timeText(e: EventInstance, day: LocalDate): String = when {
    e.allDay && e.multiDay -> "Ganztägig · Tag ${day.toEpochDay() - e.firstDay.toEpochDay() + 1} von ${e.lastDay.toEpochDay() - e.firstDay.toEpochDay() + 1}"
    e.allDay -> "Ganztägig"
    e.multiDay && day == e.firstDay -> "ab ${Fmt.minutes(e.startMinute)}"
    e.multiDay && day == e.lastDay -> "bis ${Fmt.minutes(e.endMinute)}"
    e.multiDay -> "Ganztägig"
    else -> "${Fmt.minutes(e.startMinute)} – ${Fmt.minutes(e.endMinute)}"
}
