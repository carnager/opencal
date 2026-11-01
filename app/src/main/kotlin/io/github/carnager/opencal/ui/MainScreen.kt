package io.github.carnager.opencal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CalendarViewDay
import androidx.compose.material.icons.rounded.CalendarViewMonth
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.ViewMode
import io.github.carnager.opencal.data.weekNumber
import io.github.carnager.opencal.data.weekStart
import io.github.carnager.opencal.ui.common.CENTER_PAGE
import io.github.carnager.opencal.ui.common.PAGE_COUNT
import io.github.carnager.opencal.ui.common.rememberViewSteps
import io.github.carnager.opencal.ui.common.DayTargets
import io.github.carnager.opencal.ui.common.LocalDayTargets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import io.github.carnager.opencal.ui.event.EditorTarget
import io.github.carnager.opencal.ui.event.EventEditor
import io.github.carnager.opencal.ui.event.EventSheet
import io.github.carnager.opencal.ui.screens.SearchScreen
import io.github.carnager.opencal.ui.screens.SettingsScreen
import io.github.carnager.opencal.ui.screens.SubscribeDialog
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.views.AgendaList
import io.github.carnager.opencal.ui.views.DayPager
import io.github.carnager.opencal.ui.views.MonthPager
import io.github.carnager.opencal.ui.views.WeekPager
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R

private enum class Overlay { Settings, Search }

@Composable
fun MainScreen(vm: CalendarViewModel) {
    val settings by vm.settings.collectAsState()
    var sheet by remember { mutableStateOf<EventInstance?>(null) }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var picking by remember { mutableStateOf(false) }
    val firstDay = settings.firstDayOfWeek
    val today = vm.today

    // One pager per view, each centred on a fixed date; the selected date decides the page.
    val baseWeek = remember(firstDay) { today.weekStart(firstDay) }
    val baseMonth = remember { YearMonth.from(today) }
    val baseDay = remember { today }
    fun weekPage(d: LocalDate) = CENTER_PAGE + ChronoUnit.WEEKS.between(baseWeek, d.weekStart(firstDay)).toInt()
    fun monthPage(d: LocalDate) = CENTER_PAGE + ChronoUnit.MONTHS.between(baseMonth, YearMonth.from(d)).toInt()
    fun dayPage(d: LocalDate) = CENTER_PAGE + ChronoUnit.DAYS.between(baseDay, d).toInt()

    val weekState = rememberPagerState(weekPage(vm.selectedDate)) { PAGE_COUNT }
    val monthState = rememberPagerState(monthPage(vm.selectedDate)) { PAGE_COUNT }
    val dayState = rememberPagerState(dayPage(vm.selectedDate)) { PAGE_COUNT }

    FollowSelection(weekState, vm.selectedDate, ::weekPage) { page ->
        vm.selectedDate = vm.selectedDate.plusWeeks((page - weekPage(vm.selectedDate)).toLong())
    }
    FollowSelection(monthState, vm.selectedDate, ::monthPage) { page ->
        val m = baseMonth.plusMonths((page - CENTER_PAGE).toLong())
        vm.selectedDate = if (m == YearMonth.from(vm.today)) vm.today else m.atDay(1)
    }
    FollowSelection(dayState, vm.selectedDate, ::dayPage) { page ->
        vm.selectedDate = baseDay.plusDays((page - CENTER_PAGE).toLong())
    }

    LaunchedEffect(vm.pendingOpen) {
        vm.pendingOpen?.let { sheet = it; vm.pendingOpen = null }
    }
    LaunchedEffect(vm.pendingNew) {
        vm.pendingNew?.let { editor = EditorTarget.New(it, null); vm.pendingNew = null }
    }

    val mode = vm.viewMode
    BackHandler(enabled = mode == ViewMode.Day && editor == null && overlay == null && sheet == null) {
        vm.setView(settings.lastView.takeIf { it != ViewMode.Day } ?: ViewMode.Week)
    }

    val openDay: (LocalDate) -> Unit = { d -> vm.selectedDate = d; vm.setView(ViewMode.Day) }
    val newEvent: (LocalDate, LocalTime?) -> Unit = { d, t ->
        editor = EditorTarget.New(d, t)
    }

    // Title follows the page under the finger, not just the settled one.
    val shownDate: LocalDate = when (mode) {
        ViewMode.Week -> baseWeek.plusWeeks((weekState.currentPage - CENTER_PAGE).toLong())
        ViewMode.Month -> baseMonth.plusMonths((monthState.currentPage - CENTER_PAGE).toLong()).atDay(1)
        ViewMode.Day -> baseDay.plusDays((dayState.currentPage - CENTER_PAGE).toLong())
        ViewMode.Agenda -> vm.selectedDate
    }

    val dayTargets = remember { DayTargets() }
    // A Surface rather than a plain background, so icons get the theme's content colour.
    CompositionLocalProvider(LocalDayTargets provides dayTargets) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(
                mode = mode,
                shown = shownDate,
                weekNumbers = settings.weekNumbers,
                firstDay = firstDay,
                today = today,
                onTitle = { picking = true },
                onToday = { vm.selectedDate = vm.today },
                onSearch = { overlay = Overlay.Search },
                onAdd = {
                    val d = if (mode == ViewMode.Day) shownDate else if (vm.selectedDate == today) today else vm.selectedDate
                    newEvent(d, null)
                },
                onView = vm::setView,
                onSettings = { overlay = Overlay.Settings },
            )
            val zoomIn = { start: Offset ->
                // Into the day the gesture started on, when it started on one.
                dayTargets.at(start)?.let { vm.selectedDate = it }
                if (mode == ViewMode.Month) vm.setView(ViewMode.Week) else if (mode == ViewMode.Week) vm.setView(ViewMode.Day)
                vm.updateSettings { it.copy(gestureHintSeen = true) }
            }
            val zoomOut = {
                if (mode == ViewMode.Day) vm.setView(ViewMode.Week) else if (mode == ViewMode.Week) vm.setView(ViewMode.Month)
                vm.updateSettings { it.copy(gestureHintSeen = true) }
            }
            // Month, week and day don't scroll up and down, so a vertical swipe is free to change the view.
            val gestures = rememberViewSteps(zoomIn, zoomOut, vertical = mode != ViewMode.Agenda)
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    val inward = initialState.ordinal < targetState.ordinal
                    (fadeIn(tween(180)) + scaleIn(tween(220), initialScale = if (inward) 0.94f else 1.06f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(tween(220), targetScale = if (inward) 1.04f else 0.96f))
                },
                modifier = Modifier
                    .weight(1f)
                    .then(gestures)
                    .then(if (settings.showViewBar) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)),
                label = "view",
            ) { m ->
                val pad = PaddingValues(0.dp)
                when (m) {
                    ViewMode.Month -> MonthPager(vm, settings, monthState, baseMonth, openDay, { newEvent(it, null) }, pad)
                    ViewMode.Week -> WeekPager(vm, settings, weekState, baseWeek, openDay, { newEvent(it, null) }, { sheet = it }, pad)
                    ViewMode.Day -> DayPager(vm, firstDay, dayState, baseDay, newEvent, { sheet = it }, pad)
                    ViewMode.Agenda -> AgendaList(vm, { sheet = it }, PaddingValues(bottom = 16.dp))
                }
            }
            if (settings.showViewBar) ViewBar(mode, onSelect = vm::setView)
        }

        AnimatedVisibility(
            visible = !settings.gestureHintSeen && (mode == ViewMode.Week || mode == ViewMode.Month) &&
                editor == null && overlay == null && sheet == null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            GestureHint(onDismiss = { vm.updateSettings { it.copy(gestureHintSeen = true) } })
        }

        sheet?.let { instance ->
            EventSheet(
                vm = vm,
                instance = instance,
                onDismiss = { sheet = null },
                onEdit = { details -> sheet = null; editor = EditorTarget.Existing(instance, details) },
                onDuplicate = { details -> sheet = null; editor = EditorTarget.Copy(instance, details) },
            )
        }

        AnimatedVisibility(
            visible = editor != null,
            enter = slideInVertically(tween(260)) { it / 6 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it / 6 } + fadeOut(tween(160)),
        ) {
            // Keep the last target while the editor animates away.
            val target = remember { mutableStateOf(editor) }
            if (editor != null) target.value = editor
            target.value?.let { EventEditor(vm, it, settings, onClose = { editor = null }) }
        }

        AnimatedVisibility(
            visible = overlay != null,
            enter = slideInVertically(tween(240)) { it / 8 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it / 8 } + fadeOut(tween(160)),
        ) {
            val shown = remember { mutableStateOf(overlay) }
            if (overlay != null) shown.value = overlay
            when (shown.value) {
                Overlay.Settings -> SettingsScreen(vm, onClose = { overlay = null })
                Overlay.Search -> SearchScreen(vm, onClose = { overlay = null }, onEvent = { sheet = it }, onDay = { d ->
                    overlay = null
                    openDay(d)
                })
                null -> {}
            }
        }
    } } }

    vm.pendingSubscribe?.let { initial ->
        SubscribeDialog(vm, initial, onDone = { vm.pendingSubscribe = null })
    }

    if (picking) DatePick(vm.selectedDate, onDismiss = { picking = false }) { vm.selectedDate = it; picking = false }
}

/** Keeps a pager on the selected date, and the selected date on the pager's page once it settles. */
@Composable
private fun FollowSelection(state: PagerState, selected: LocalDate, pageOf: (LocalDate) -> Int, onSettled: (Int) -> Unit) {
    LaunchedEffect(selected, pageOf(selected)) {
        val target = pageOf(selected)
        if (state.currentPage != target && !state.isScrollInProgress) {
            if (abs(state.currentPage - target) <= 3) state.animateScrollToPage(target) else state.scrollToPage(target)
        }
    }
    val current by rememberUpdatedState(selected)
    val currentPageOf by rememberUpdatedState(pageOf)
    val settle by rememberUpdatedState(onSettled)
    LaunchedEffect(state) {
        snapshotFlow { state.settledPage }.distinctUntilChanged().collect { page ->
            if (page != currentPageOf(current)) settle(page)
        }
    }
}

@Composable
private fun TopBar(
    mode: ViewMode,
    shown: LocalDate,
    weekNumbers: Boolean,
    firstDay: java.time.DayOfWeek,
    today: LocalDate,
    onTitle: () -> Unit,
    onToday: () -> Unit,
    onSearch: () -> Unit,
    onAdd: () -> Unit,
    onView: (ViewMode) -> Unit,
    onSettings: () -> Unit,
) {
    val cal = LocalCalColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onTitle)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                val title = when (mode) {
                    ViewMode.Week -> {
                        val end = shown.plusDays(6)
                        if (end.month == shown.month) Fmt.monthYear.format(shown)
                        else "${Fmt.month.format(shown).take(3)} – ${Fmt.monthShortYear.format(end)}"
                    }
                    ViewMode.Agenda -> stringResource(R.string.view_agenda)
                    else -> Fmt.monthYear.format(shown)
                }
                Text(
                    title.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                val sub = when (mode) {
                    ViewMode.Week -> if (weekNumbers) stringResource(R.string.calendar_week, shown.weekNumber(firstDay)) else null
                    ViewMode.Day -> null
                    else -> null
                }
                if (sub != null) Text(sub, style = MaterialTheme.typography.labelMedium, color = cal.muted)
            }
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = cal.muted, modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, stringResource(R.string.search)) }
        // Today, showing today's date, like a tear-off calendar.
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onToday),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .border(1.8.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    today.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, stringResource(R.string.new_event)) }
        ViewMenu(mode, onView, onSettings)
    }
}

private fun iconOf(mode: ViewMode): ImageVector = when (mode) {
    ViewMode.Month -> Icons.Rounded.CalendarViewMonth
    ViewMode.Week -> Icons.Rounded.CalendarViewWeek
    ViewMode.Day -> Icons.Rounded.CalendarViewDay
    ViewMode.Agenda -> Icons.Rounded.ViewAgenda
}

@Composable
private fun labelOf(mode: ViewMode): String = stringResource(
    when (mode) {
        ViewMode.Month -> R.string.view_month
        ViewMode.Week -> R.string.view_week
        ViewMode.Day -> R.string.view_day
        ViewMode.Agenda -> R.string.view_agenda
    }
)

/** Shows the current view; opens the others, and the settings. */
@Composable
private fun ViewMenu(mode: ViewMode, onView: (ViewMode) -> Unit, onSettings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(iconOf(mode), stringResource(R.string.change_view)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (m in ViewMode.entries) {
                val current = m == mode
                DropdownMenuItem(
                    text = { Text(labelOf(m), fontWeight = if (current) FontWeight.Bold else null) },
                    leadingIcon = {
                        Icon(iconOf(m), null, tint = if (current) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                    },
                    trailingIcon = if (current) ({ Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
                    onClick = { open = false; onView(m) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings)) },
                leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                onClick = { open = false; onSettings() },
            )
        }
    }
}

/** Shown once, until the gestures have been seen or used. */
@Composable
private fun GestureHint(onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 6.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(16.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.gesture_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.got_it), color = MaterialTheme.colorScheme.inversePrimary)
            }
        }
    }
}

@Composable
private fun ViewBar(mode: ViewMode, onSelect: (ViewMode) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .height(58.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewItem(Icons.Rounded.CalendarViewMonth, stringResource(R.string.view_month), mode == ViewMode.Month) { onSelect(ViewMode.Month) }
            ViewItem(Icons.Rounded.CalendarViewWeek, stringResource(R.string.view_week), mode == ViewMode.Week) { onSelect(ViewMode.Week) }
            ViewItem(Icons.Rounded.CalendarViewDay, stringResource(R.string.view_day), mode == ViewMode.Day) { onSelect(ViewMode.Day) }
            ViewItem(Icons.Rounded.ViewAgenda, stringResource(R.string.view_agenda), mode == ViewMode.Agenda) { onSelect(ViewMode.Agenda) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ViewItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (selected) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 3.dp),
        ) {
            Icon(icon, null, tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePick(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / 86_400_000L)) } ?: onDismiss()
            }) { Text(stringResource(R.string.jump)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state, showModeToggle = true)
    }
}
