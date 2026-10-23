package io.github.carnager.opencal.ui.views

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.Settings
import io.github.carnager.opencal.data.WeekLayout
import io.github.carnager.opencal.data.weekNumber
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.common.CENTER_PAGE
import io.github.carnager.opencal.ui.common.EventLine
import io.github.carnager.opencal.ui.common.FitColumn
import io.github.carnager.opencal.ui.common.MoreLabel
import io.github.carnager.opencal.ui.common.dayTarget
import io.github.carnager.opencal.ui.theme.LocalCalColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R

/**
 * The week as seven tiles in a grid rather than seven thin columns: every tile is wide enough for
 * whole titles. Rows grow with the busier of their two days, so a full Tuesday gets the room a
 * quiet Saturday doesn't need. The eighth cell holds the month, for jumping anywhere.
 */
@Composable
fun WeekPager(
    vm: CalendarViewModel,
    settings: Settings,
    state: PagerState,
    baseWeek: LocalDate,
    onDay: (LocalDate) -> Unit,
    onNewEvent: (LocalDate) -> Unit,
    onEvent: (EventInstance) -> Unit,
    contentPadding: PaddingValues,
) {
    HorizontalPager(state, beyondViewportPageCount = 1, key = { it }) { page ->
        val week = baseWeek.plusWeeks((page - CENTER_PAGE).toLong())
        LaunchedEffect(week) { vm.ensureWeeks(week) }
        WeekPage(
            week = week,
            events = vm.weeks[week],
            today = vm.today,
            layout = settings.weekLayout,
            weekNumbers = settings.weekNumbers,
            firstDay = settings.firstDayOfWeek,
            onDay = onDay,
            onNewEvent = onNewEvent,
            onEvent = onEvent,
            onJump = { vm.selectedDate = it },
            modifier = Modifier.fillMaxSize().padding(contentPadding),
        )
    }
}

@Composable
private fun WeekPage(
    week: LocalDate,
    events: List<List<EventInstance>>?,
    today: LocalDate,
    layout: WeekLayout,
    weekNumbers: Boolean,
    firstDay: DayOfWeek,
    onDay: (LocalDate) -> Unit,
    onNewEvent: (LocalDate) -> Unit,
    onEvent: (EventInstance) -> Unit,
    onJump: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val columns = if (landscape) 4 else 2
    val rows = 8 / columns
    // Which day sits in which cell; -1 is the month cell.
    val cells = remember(layout, columns) {
        List(rows) { r ->
            List(columns) { c ->
                val index = if (layout == WeekLayout.Columns && !landscape) c * rows + r else r * columns + c
                if (index < 7) index else -1
            }
        }
    }
    val gap = 6.dp
    Column(modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in cells) {
            // A row is as tall as its busiest day asks for, within limits, so no day starves.
            val load = row.maxOf { i -> if (i < 0) 2 else (events?.getOrNull(i)?.size ?: 0) }
            val weight = 2.4f + minOf(load, 7) * 0.55f
            Row(Modifier.fillMaxWidth().weight(weight), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (i in row) {
                    val cellModifier = Modifier.weight(1f).fillMaxSize()
                    if (i < 0) {
                        MonthCell(week, today, firstDay, weekNumbers, onJump, cellModifier)
                    } else {
                        val day = week.plusDays(i.toLong())
                        DayTile(
                            day = day,
                            events = events?.getOrNull(i).orEmpty(),
                            today = today,
                            onClick = { onDay(day) },
                            onLongClick = { onNewEvent(day) },
                            onEvent = onEvent,
                            modifier = cellModifier,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayTile(
    day: LocalDate,
    events: List<EventInstance>,
    today: LocalDate,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEvent: (EventInstance) -> Unit,
    modifier: Modifier,
) {
    val cal = LocalCalColors.current
    val isToday = day == today
    val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
    val past = day < today
    val ground = when {
        isToday -> cal.tileToday
        weekend -> cal.tileWeekend
        else -> cal.tile
    }
    Column(
        modifier
            .dayTarget(day)
            .clip(RoundedCornerShape(14.dp))
            .background(ground)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val numberColor = when {
                isToday -> cal.onTodayAccent
                past -> cal.muted
                else -> MaterialTheme.colorScheme.onSurface
            }
            Box(
                Modifier
                    .size(26.dp)
                    .then(if (isToday) Modifier.clip(CircleShape).background(cal.todayAccent) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    day.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                    color = numberColor,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                Fmt.weekdayLong(day.dayOfWeek),
                style = MaterialTheme.typography.labelMedium,
                color = if (isToday) cal.todayAccent else cal.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (day.dayOfMonth == 1) {
                Text(
                    Fmt.month.format(day),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.size(3.dp))
        val style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp)
        // With few events, titles get a second line rather than being cut.
        val lines = if (events.size <= 2) 2 else 1
        FitColumn(
            events, { it.key },
            modifier = Modifier.fillMaxWidth().weight(1f),
            spacing = 3.dp,
            more = { MoreLabel(it, MaterialTheme.typography.labelMedium) },
        ) { e ->
            EventLine(
                e, day, style,
                maxLines = lines,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .combinedClickable(onClick = { onEvent(e) }, onLongClick = onLongClick),
            )
        }
    }
}

/** The month around the week, with the week marked; tapping a day goes there. */
@Composable
private fun MonthCell(
    week: LocalDate,
    today: LocalDate,
    firstDay: DayOfWeek,
    weekNumbers: Boolean,
    onJump: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val cal = LocalCalColors.current
    // The month most of the week falls in.
    val month = YearMonth.from(week.plusDays(3))
    val first = month.atDay(1)
    val gridStart = first.minusDays(((first.dayOfWeek.value - firstDay.value + 7) % 7).toLong())
    val weekEnd = week.plusDays(6)
    val small = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp)
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                Fmt.month.format(month),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            if (weekNumbers) {
                Text(
                    stringResource(R.string.week_short, week.weekNumber(firstDay)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.size(2.dp))
        Column(Modifier.fillMaxWidth().weight(1f)) {
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                for (d in 0 until 7) {
                    Text(
                        Fmt.weekdayNarrow(firstDay.plus(d.toLong())),
                        style = small, color = cal.muted, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            for (w in 0 until 6) {
                val rowStart = gridStart.plusWeeks(w.toLong())
                if (w == 5 && rowStart.month != month.month) break
                val current = rowStart == week
                Row(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(5.dp))
                        .then(if (current) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier),
                ) {
                    for (d in 0 until 7) {
                        val date = rowStart.plusDays(d.toLong())
                        val inMonth = date.month == month.month
                        val isToday = date == today
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .then(if (isToday) Modifier.background(cal.todayAccent) else Modifier)
                                .clickable(interactionSource = null, indication = null) { onJump(date) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                date.dayOfMonth.toString(),
                                style = small.copy(fontWeight = if (date in week..weekEnd) FontWeight.ExtraBold else FontWeight.Medium),
                                color = when {
                                    isToday -> cal.onTodayAccent
                                    current -> MaterialTheme.colorScheme.onPrimaryContainer
                                    !inMonth -> cal.muted.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
