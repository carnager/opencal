package io.github.carnager.opencal.ui.views

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.Settings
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
import java.time.temporal.ChronoUnit

fun monthGridStart(month: YearMonth, firstDay: DayOfWeek): LocalDate {
    val first = month.atDay(1)
    return first.minusDays(((first.dayOfWeek.value - firstDay.value + 7) % 7).toLong())
}

fun monthRows(month: YearMonth, firstDay: DayOfWeek): Int {
    val start = monthGridStart(month, firstDay)
    val days = ChronoUnit.DAYS.between(start, month.atEndOfMonth()) + 1
    return ((days + 6) / 7).toInt()
}

@Composable
fun MonthPager(
    vm: CalendarViewModel,
    settings: Settings,
    state: PagerState,
    baseMonth: YearMonth,
    onDay: (LocalDate) -> Unit,
    onNewEvent: (LocalDate) -> Unit,
    contentPadding: PaddingValues,
) {
    val firstDay = settings.firstDayOfWeek
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        // Weekday names stay put while the months slide underneath.
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            if (settings.weekNumbers) Spacer(Modifier.width(WEEK_COLUMN))
            for (d in 0 until 7) {
                val dow = firstDay.plus(d.toLong())
                Text(
                    Fmt.weekdayShort(dow),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) LocalCalColors.current.muted
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        HorizontalPager(state, beyondViewportPageCount = 1, key = { it }, modifier = Modifier.weight(1f)) { page ->
            val month = baseMonth.plusMonths((page - CENTER_PAGE).toLong())
            val start = monthGridStart(month, firstDay)
            val rows = monthRows(month, firstDay)
            LaunchedEffect(month, firstDay) { vm.ensureWeeks(start, rows) }
            MonthPage(
                month = month,
                start = start,
                rows = rows,
                weeks = List(rows) { vm.weeks[start.plusWeeks(it.toLong())] },
                today = vm.today,
                weekNumbers = settings.weekNumbers,
                firstDay = firstDay,
                onDay = onDay,
                onNewEvent = onNewEvent,
            )
        }
    }
}

private val WEEK_COLUMN = 22.dp

@Composable
private fun MonthPage(
    month: YearMonth,
    start: LocalDate,
    rows: Int,
    weeks: List<List<List<EventInstance>>?>,
    today: LocalDate,
    weekNumbers: Boolean,
    firstDay: DayOfWeek,
    onDay: (LocalDate) -> Unit,
    onNewEvent: (LocalDate) -> Unit,
) {
    val cal = LocalCalColors.current
    Column(Modifier.fillMaxSize()) {
        for (w in 0 until rows) {
            val rowStart = start.plusWeeks(w.toLong())
            HorizontalDivider(color = cal.gridLine, thickness = 0.7.dp)
            Row(Modifier.fillMaxWidth().weight(1f)) {
                if (weekNumbers) {
                    Text(
                        rowStart.weekNumber(firstDay).toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = cal.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(WEEK_COLUMN).padding(top = 6.dp),
                    )
                }
                for (d in 0 until 7) {
                    val day = rowStart.plusDays(d.toLong())
                    MonthCell(
                        day = day,
                        inMonth = day.month == month.month,
                        events = weeks[w]?.get(d).orEmpty(),
                        today = today,
                        onClick = { onDay(day) },
                        onLongClick = { onNewEvent(day) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MonthCell(
    day: LocalDate,
    inMonth: Boolean,
    events: List<EventInstance>,
    today: LocalDate,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val cal = LocalCalColors.current
    val isToday = day == today
    val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
    Column(
        modifier
            .dayTarget(day)
            .background(
                when {
                    isToday -> cal.tileToday
                    !inMonth -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.5f)
                    weekend -> cal.tileWeekend.copy(alpha = 0.5f)
                    else -> androidx.compose.ui.graphics.Color.Transparent
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(top = 3.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .then(if (isToday) Modifier.clip(CircleShape).background(cal.todayAccent) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.Bold),
                color = when {
                    isToday -> cal.onTodayAccent
                    !inMonth -> cal.muted.copy(alpha = 0.5f)
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
        Spacer(Modifier.height(2.dp))
        val style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
        FitColumn(
            events, { it.key },
            modifier = Modifier.fillMaxWidth().weight(1f),
            spacing = 1.5.dp,
            more = { MoreLabel(it, style) },
        ) { e ->
            EventLine(
                e, day, style, showTime = false, compact = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (e.allDay || e.multiDay) 0.dp else 1.dp),
            )
        }
    }
}
