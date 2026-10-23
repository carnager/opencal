package io.github.carnager.opencal.ui.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.weekNumber
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.common.CENTER_PAGE
import io.github.carnager.opencal.ui.common.EventLine
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R
import androidx.compose.ui.platform.LocalContext
import io.github.carnager.opencal.ui.event.relativeDay

private val HOUR = 60.dp
private val GUTTER = 48.dp

@Composable
fun DayPager(
    vm: CalendarViewModel,
    firstDay: DayOfWeek,
    state: PagerState,
    baseDay: LocalDate,
    onNewEvent: (LocalDate, LocalTime?) -> Unit,
    onEvent: (EventInstance) -> Unit,
    contentPadding: PaddingValues,
    headerGesture: Modifier = Modifier,
) {
    HorizontalPager(state, beyondViewportPageCount = 1, key = { it }) { page ->
        val day = baseDay.plusDays((page - CENTER_PAGE).toLong())
        val week = vm.weekStartOf(day)
        LaunchedEffect(week) { vm.ensureWeeks(week) }
        val events = vm.weeks[week]?.get((day.toEpochDay() - week.toEpochDay()).toInt()).orEmpty()
        DayPage(day, events, vm.today, firstDay, onNewEvent, onEvent, headerGesture, Modifier.fillMaxSize().padding(contentPadding))
    }
}

@Composable
private fun DayPage(
    day: LocalDate,
    events: List<EventInstance>,
    today: LocalDate,
    firstDay: DayOfWeek,
    onNewEvent: (LocalDate, LocalTime?) -> Unit,
    onEvent: (EventInstance) -> Unit,
    headerGesture: Modifier,
    modifier: Modifier,
) {
    val cal = LocalCalColors.current
    val allDay = remember(events) { events.filter { it.allDay || it.multiDay } }
    val timed = remember(events) { events.filter { !it.allDay && !it.multiDay } }
    Column(modifier) {
        // The timeline scrolls up and down, so here only the header takes the swipe back out to the week.
        Box(headerGesture) { DayHeader(day, today, firstDay) }
        if (allDay.isNotEmpty()) {
            var expanded by remember(day) { mutableStateOf(false) }
            val shown = if (expanded || allDay.size <= 3) allDay else allDay.take(2)
            Column(
                Modifier.fillMaxWidth().padding(start = GUTTER, end = 10.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                for (e in shown) {
                    EventLine(
                        e, day, MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { onEvent(e) },
                    )
                }
                if (shown.size < allDay.size) {
                    Text(
                        stringResource(R.string.more_count, allDay.size - shown.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { expanded = true }.padding(4.dp),
                    )
                }
            }
        }
        HorizontalDivider(color = cal.gridLine)
        Timeline(day, timed, day == today, onNewEvent, onEvent)
    }
}

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate, firstDay: DayOfWeek) {
    val cal = LocalCalColors.current
    val isToday = day == today
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).then(if (isToday) Modifier.clip(CircleShape).background(cal.todayAccent) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.dayOfMonth.toString(),
                style = MaterialTheme.typography.headlineSmall,
                color = if (isToday) cal.onTodayAccent else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(Fmt.weekdayLong(day.dayOfWeek), style = MaterialTheme.typography.titleMedium, color = if (isToday) cal.todayAccent else MaterialTheme.colorScheme.onSurface)
            Text(
                stringResource(R.string.date_week, Fmt.dayMonth.format(day), day.weekNumber(firstDay)),
                style = MaterialTheme.typography.bodySmall,
                color = cal.muted,
            )
        }
        val relative = relativeDay(LocalContext.current.resources, day, today)
        if (relative != null) {
            Text(relative, style = MaterialTheme.typography.labelMedium, color = cal.muted)
        }
    }
}

/** Where each timed event goes: side by side with the ones it overlaps, full width otherwise. */
private data class Slot(val e: EventInstance, val column: Int, val columns: Int)

private fun layoutSlots(events: List<EventInstance>): List<Slot> {
    val sorted = events.sortedWith(compareBy({ it.startMinute }, { -it.endMinute }))
    val result = ArrayList<Slot>(sorted.size)
    var cluster = ArrayList<Pair<EventInstance, Int>>()
    val columnEnds = ArrayList<Int>()
    var clusterEnd = -1
    fun flush() {
        val n = columnEnds.size
        for ((e, c) in cluster) result += Slot(e, c, n)
        cluster = ArrayList()
        columnEnds.clear()
    }
    for (e in sorted) {
        val start = e.startMinute
        val end = maxOf(e.endMinute, start + 20)
        if (start >= clusterEnd && cluster.isNotEmpty()) flush()
        var col = columnEnds.indexOfFirst { it <= start }
        if (col < 0) { col = columnEnds.size; columnEnds += end } else columnEnds[col] = end
        cluster += e to col
        clusterEnd = maxOf(clusterEnd, end)
    }
    if (cluster.isNotEmpty()) flush()
    return result
}

@Composable
private fun Timeline(
    day: LocalDate,
    events: List<EventInstance>,
    isToday: Boolean,
    onNewEvent: (LocalDate, LocalTime?) -> Unit,
    onEvent: (EventInstance) -> Unit,
) {
    val cal = LocalCalColors.current
    val density = LocalDensity.current
    val hourPx = with(density) { HOUR.toPx() }
    // Open where the day starts to matter: now, the first event, or the morning.
    val initialHour = remember(day) {
        val first = events.minOfOrNull { it.startMinute }?.div(60)
        when {
            isToday -> maxOf(0, LocalTime.now().hour - 1)
            first != null -> maxOf(0, minOf(first, 8) - 1)
            else -> 7
        }
    }
    val scroll = rememberScrollState((initialHour * hourPx).toInt())
    val slots = remember(events) { layoutSlots(events) }
    val nowMinute by produceState(LocalTime.now().let { it.hour * 60 + it.minute }, isToday) {
        while (isToday) {
            delay(30_000)
            value = LocalTime.now().let { it.hour * 60 + it.minute }
        }
    }
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp)
    Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Box(Modifier.fillMaxWidth().height(HOUR * 24)) {
            // Hour lines and labels.
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(day) {
                        detectTapGestures { pos ->
                            val minutes = (pos.y / hourPx * 60).toInt()
                            val rounded = (minutes / 30) * 30
                            onNewEvent(day, LocalTime.of(minOf(rounded / 60, 23), rounded % 60))
                        }
                    },
            ) {
                val left = GUTTER.toPx()
                for (h in 1 until 24) {
                    val y = h * hourPx
                    drawLine(cal.gridLine, Offset(left, y), Offset(size.width, y), strokeWidth = 1f)
                }
            }
            for (h in 1 until 24) {
                Text(
                    Fmt.hourLabel(h),
                    style = labelStyle,
                    color = cal.muted,
                    modifier = Modifier.offset(x = 10.dp, y = HOUR * h - 7.dp),
                )
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = GUTTER + 2.dp, end = 8.dp)) {
                val width = maxWidth
                for (s in slots) {
                    val e = s.e
                    val top = HOUR * (e.startMinute / 60f)
                    val height = maxOf(HOUR * ((e.endMinute - e.startMinute) / 60f), 22.dp)
                    val colWidth = width / s.columns
                    EventBlock(
                        s,
                        colWidth,
                        Modifier
                            .offset(x = colWidth * s.column, y = top)
                            .width(colWidth - 2.dp)
                            .height(height - 2.dp)
                            .clickable { onEvent(e) },
                    )
                }
            }
            if (isToday) {
                val y = HOUR * (nowMinute / 60f)
                Canvas(Modifier.fillMaxWidth().height(10.dp).offset(y = y - 5.dp)) {
                    val left = GUTTER.toPx() - 4.dp.toPx()
                    drawCircle(cal.nowLine, radius = 4.dp.toPx(), center = Offset(left, size.height / 2))
                    drawLine(cal.nowLine, Offset(left, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2.dp.toPx())
                }
            }
        }
    }
}

@Composable
private fun EventBlock(slot: Slot, width: Dp, modifier: Modifier) {
    val cal = LocalCalColors.current
    val e = slot.e
    val solid = eventFill(e.color, cal.dark)
    val ground = solid.copy(alpha = if (cal.dark) 0.32f else 0.2f).compositeOver(MaterialTheme.colorScheme.surface)
    val minutes = e.endMinute - e.startMinute
    Row(modifier.clip(RoundedCornerShape(6.dp)).background(ground)) {
        Box(Modifier.width(3.5.dp).fillMaxHeight().background(if (e.tentative) solid.copy(alpha = 0.5f) else solid))
        Column(Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(
                e.title.ifEmpty { stringResource(R.string.untitled) },
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (minutes >= 60) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (minutes >= 45) {
                val time = "${Fmt.minutes(e.startMinute)} – ${Fmt.minutes(e.endMinute)}"
                Text(
                    if (e.location.isNotEmpty() && width > 140.dp) "$time · ${e.location}" else time,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
