package io.github.carnager.opencal.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import android.provider.CalendarContract
import io.github.carnager.opencal.data.CalendarRepository
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.ThemeMode
import io.github.carnager.opencal.data.WeekLayout
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import io.github.carnager.opencal.ui.event.timeText
import io.github.carnager.opencal.ui.event.titleOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R
import androidx.compose.ui.platform.LocalContext

@Composable
private fun ScreenFrame(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: CalendarViewModel, onClose: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val calendars by vm.calendars.collectAsState()
    val subscriptions by vm.subscriptions.collectAsState()
    val subscribed = subscriptions.map { it.calendarId }.toSet()
    val cal = LocalCalColors.current
    val scope = rememberCoroutineScope()
    val res = LocalContext.current.resources
    ScreenFrame(stringResource(R.string.settings), onClose) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 24.dp),
        ) {
            Section(stringResource(R.string.section_calendars))
            if (calendars.isEmpty()) {
                Text(
                    stringResource(R.string.no_calendars),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            var lastAccount: String? = null
            for (c in calendars) {
                if (c.accountName != lastAccount) {
                    lastAccount = c.accountName
                    Text(
                        c.accountName.ifEmpty { stringResource(R.string.no_account) },
                        style = MaterialTheme.typography.labelMedium,
                        color = cal.muted,
                        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 2.dp),
                    )
                }
                val shown = c.id !in settings.hiddenCalendars
                val color = eventFill(c.color, cal.dark)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            vm.updateSettings { s ->
                                s.copy(hiddenCalendars = if (shown) s.hiddenCalendars + c.id else s.hiddenCalendars - c.id)
                            }
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = shown,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color),
                        modifier = Modifier.padding(12.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                        val note = when {
                            c.id in subscribed -> stringResource(R.string.subscription)
                            !c.writable -> stringResource(R.string.read_only)
                            else -> null
                        }
                        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = cal.muted)
                    }
                    // The app's own local calendars can go again; synced ones belong to their account.
                    val own = c.accountType == CalendarContract.ACCOUNT_TYPE_LOCAL && c.accountName == CalendarRepository.LOCAL_ACCOUNT
                    if (own && c.id !in subscribed) {
                        var confirm by remember { mutableStateOf(false) }
                        IconButton(onClick = { confirm = true }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete_calendar)) }
                        if (confirm) {
                            ConfirmRemove(
                                title = stringResource(R.string.delete_calendar_title, c.name),
                                text = stringResource(R.string.delete_calendar_text),
                                action = stringResource(R.string.delete),
                                onDismiss = { confirm = false },
                            ) {
                                confirm = false
                                scope.launch { vm.deleteLocalCalendar(c.id) }
                            }
                        }
                    }
                }
            }
            TextButton(
                onClick = { scope.launch { vm.createLocalCalendar(res.getString(R.string.local_calendar_name), 0xFF3F7DD8.toInt()) } },
                modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            ) { Text(stringResource(R.string.create_local_calendar)) }

            Section(stringResource(R.string.section_subscriptions))
            if (subscriptions.isEmpty()) {
                Text(
                    stringResource(R.string.no_subscriptions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            for (sub in subscriptions) SubscriptionRow(vm, sub)
            TextButton(
                onClick = { vm.pendingSubscribe = "" },
                modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            ) { Text(stringResource(R.string.subscribe_title)) }

            Section(stringResource(R.string.section_week_view))
            ChipRow {
                Choice(stringResource(R.string.layout_columns), settings.weekLayout == WeekLayout.Columns) { vm.updateSettings { it.copy(weekLayout = WeekLayout.Columns) } }
                Choice(stringResource(R.string.layout_rows), settings.weekLayout == WeekLayout.Rows) { vm.updateSettings { it.copy(weekLayout = WeekLayout.Rows) } }
            }
            SwitchRow(stringResource(R.string.show_week_numbers), settings.weekNumbers) { v -> vm.updateSettings { it.copy(weekNumbers = v) } }

            Section(stringResource(R.string.section_week_starts))
            ChipRow {
                Choice(stringResource(R.string.automatic), settings.firstDayOfWeekOverride == null) { vm.updateSettings { it.copy(firstDayOfWeekOverride = null) } }
                for (d in listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)) {
                    Choice(Fmt.weekdayLong(d), settings.firstDayOfWeekOverride == d) { vm.updateSettings { it.copy(firstDayOfWeekOverride = d) } }
                }
            }

            Section(stringResource(R.string.section_appearance))
            ChipRow {
                Choice(stringResource(R.string.theme_system), settings.theme == ThemeMode.System) { vm.updateSettings { it.copy(theme = ThemeMode.System) } }
                Choice(stringResource(R.string.theme_light), settings.theme == ThemeMode.Light) { vm.updateSettings { it.copy(theme = ThemeMode.Light) } }
                Choice(stringResource(R.string.theme_dark), settings.theme == ThemeMode.Dark) { vm.updateSettings { it.copy(theme = ThemeMode.Dark) } }
            }
            SwitchRow(stringResource(R.string.dynamic_color), settings.dynamicColor) { v -> vm.updateSettings { it.copy(dynamicColor = v) } }
            SwitchRow(stringResource(R.string.show_view_bar), settings.showViewBar) { v -> vm.updateSettings { it.copy(showViewBar = v) } }

            Section(stringResource(R.string.section_reminders))
            SwitchRow(stringResource(R.string.show_reminders), settings.reminderNotifications) { v ->
                vm.updateSettings { it.copy(reminderNotifications = v) }
            }
            Text(
                stringResource(R.string.show_reminders_hint),
                style = MaterialTheme.typography.bodySmall,
                color = cal.muted,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            Section(stringResource(R.string.section_new_events))
            Text(stringResource(R.string.default_reminder), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
            ChipRow {
                Choice(stringResource(R.string.none), settings.defaultReminder == null) { vm.updateSettings { it.copy(defaultReminder = null) } }
                for (m in listOf(0, 10, 15, 30, 60)) {
                    Choice(if (m == 0) res.getString(R.string.reminder_at_start) else shortDuration(res, m), settings.defaultReminder == m) { vm.updateSettings { it.copy(defaultReminder = m) } }
                }
            }
            Text(stringResource(R.string.default_duration), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            ChipRow {
                for (m in listOf(15, 30, 45, 60, 90, 120)) {
                    Choice(shortDuration(res, m), settings.defaultDurationMinutes == m) {
                        vm.updateSettings { it.copy(defaultDurationMinutes = m) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.settings_tip),
                style = MaterialTheme.typography.bodySmall,
                color = cal.muted,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/** "10 min", "1 h": short enough for a chip. */
private fun shortDuration(res: android.content.res.Resources, minutes: Int): String =
    if (minutes < 60 || minutes % 60 != 0) res.getString(R.string.minutes_short, minutes)
    else res.getString(R.string.hours_short, minutes / 60)

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SearchScreen(vm: CalendarViewModel, onClose: () -> Unit, onEvent: (EventInstance) -> Unit, onDay: (java.time.LocalDate) -> Unit) {
    BackHandler(onBack = onClose)
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<EventInstance>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val cal = LocalCalColors.current
    val res = LocalContext.current.resources
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        if (query.isBlank()) { results = emptyList(); searched = false; return@LaunchedEffect }
        delay(200)
        results = vm.search(query.trim())
        searched = true
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear)) } },
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp).focusRequester(focus),
                )
            }
            if (searched && results.isEmpty()) {
                Text(stringResource(R.string.nothing_found), color = cal.muted, modifier = Modifier.padding(24.dp))
            }
            val today = vm.today
            val firstUpcoming = results.indexOfFirst { it.lastDay >= today }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), state = remember(results) {
                androidx.compose.foundation.lazy.LazyListState(maxOf(0, firstUpcoming))
            }) {
                items(results, key = { it.key }) { e ->
                    val solid = eventFill(e.color, cal.dark)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onEvent(e) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.width(64.dp).clip(RoundedCornerShape(8.dp)).clickable { onDay(e.firstDay) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Fmt.weekdayShort(e.firstDay.dayOfWeek), style = MaterialTheme.typography.labelSmall, color = cal.muted)
                            Text(e.firstDay.dayOfMonth.toString(), style = MaterialTheme.typography.titleLarge, color = if (e.lastDay < today) cal.muted else MaterialTheme.colorScheme.onSurface)
                            Text(Fmt.monthShortYear.format(e.firstDay), style = MaterialTheme.typography.labelSmall, color = cal.muted)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(width = 4.dp, height = 40.dp).clip(RoundedCornerShape(2.dp)).background(solid))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                titleOf(res, e),
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                timeText(res, e, e.firstDay) + if (e.location.isNotEmpty()) " · ${e.location}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
