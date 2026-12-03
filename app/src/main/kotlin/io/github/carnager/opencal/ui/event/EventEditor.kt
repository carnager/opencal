package io.github.carnager.opencal.ui.event

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.carnager.opencal.data.CalendarInfo
import io.github.carnager.opencal.data.EventDetails
import io.github.carnager.opencal.data.EventDraft
import io.github.carnager.opencal.data.Prefill
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.Recurrence
import io.github.carnager.opencal.data.RecurringScope
import io.github.carnager.opencal.data.Settings
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.common.ColorDot
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R
import androidx.compose.ui.platform.LocalContext

sealed interface EditorTarget {
    data class New(val day: LocalDate, val time: LocalTime?) : EditorTarget
    data class Existing(val instance: EventInstance, val details: EventDetails) : EditorTarget
    data class Copy(val instance: EventInstance, val details: EventDetails) : EditorTarget
    /** A new event with its details handed over, e.g. by another app's "add to calendar". */
    data class Prefilled(val prefill: Prefill) : EditorTarget
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EventEditor(vm: CalendarViewModel, target: EditorTarget, settings: Settings, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val calendars by vm.calendars.collectAsState()
    val writable = calendars.filter { it.writable }
    val scope = rememberCoroutineScope()
    val cal = LocalCalColors.current
    val res = LocalContext.current.resources

    val existing = (target as? EditorTarget.Existing)?.details
    val source = when (target) {
        is EditorTarget.Existing -> target.instance to target.details
        is EditorTarget.Copy -> target.instance to target.details
        is EditorTarget.New, is EditorTarget.Prefilled -> null
    }
    val prefill = (target as? EditorTarget.Prefilled)?.prefill

    var title by remember(target) { mutableStateOf(source?.second?.title ?: prefill?.title.orEmpty()) }
    var location by remember(target) { mutableStateOf(source?.second?.location ?: prefill?.location.orEmpty()) }
    var description by remember(target) { mutableStateOf(source?.second?.description ?: prefill?.description.orEmpty()) }
    var allDay by remember(target) { mutableStateOf(source?.first?.allDay ?: prefill?.allDay ?: false) }
    var start by remember(target) {
        mutableStateOf(
            when (target) {
                is EditorTarget.New -> {
                    val now = LocalDateTime.now()
                    val time = target.time ?: if (target.day == now.toLocalDate()) {
                        now.toLocalTime().plusHours(1).withMinute(0).withSecond(0).withNano(0)
                            .takeIf { now.hour < 23 } ?: LocalTime.of(23, 0)
                    } else LocalTime.of(9, 0)
                    target.day.atTime(time)
                }
                is EditorTarget.Prefilled -> target.prefill.start
                else -> source!!.first.let { it.firstDay.atTime(it.startMinute / 60, it.startMinute % 60) }
            }
        )
    }
    var end by remember(target) {
        mutableStateOf(
            when (target) {
                is EditorTarget.New -> start.plusMinutes(settings.defaultDurationMinutes.toLong())
                is EditorTarget.Prefilled -> target.prefill.end
                    ?: if (target.prefill.allDay) start else start.plusMinutes(settings.defaultDurationMinutes.toLong())
                else -> source!!.first.let {
                    if (it.endMinute >= 24 * 60) it.lastDay.plusDays(1).atStartOfDay()
                    else it.lastDay.atTime(it.endMinute / 60, it.endMinute % 60)
                }
            }
        )
    }
    val originalRule = source?.second?.rrule ?: prefill?.rrule
    val ruleChoice = remember(target) { mutableStateOf(Recurrence.simple(originalRule)) }
    val reminders = remember(target) {
        mutableStateListOf<Int>().apply {
            when {
                source != null -> addAll(source.second.reminders)
                prefill?.reminders != null -> addAll(prefill.reminders)
                else -> settings.defaultReminder?.let { add(it) }
            }
        }
    }
    // Events go only into calendars shown here, so nothing lands out of sight; an event being
    // edited may stay where it is.
    val choices = writable.filter { it.id !in settings.hiddenCalendars || it.id == existing?.calendarId }
    fun fallbackCalendar() = choices.firstOrNull { it.isPrimary }?.id ?: choices.firstOrNull()?.id
    var calendarId by remember(target) {
        mutableStateOf(
            source?.second?.calendarId?.takeIf { id -> choices.any { it.id == id } }
                ?: settings.defaultCalendar?.takeIf { id -> choices.any { it.id == id } }
                ?: fallbackCalendar()
        )
    }
    LaunchedEffect(choices) {
        if (choices.none { it.id == calendarId }) calendarId = fallbackCalendar()
    }

    var askScope by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun draft(): EventDraft? {
        val id = calendarId ?: return null
        val rule = when (val c = ruleChoice.value) {
            null -> originalRule // Something the editor can't show: kept as it was.
            else -> c.rule
        }
        return EventDraft(
            calendarId = id,
            title = title.trim(),
            location = location.trim(),
            description = description.trim(),
            allDay = allDay,
            start = start,
            end = if (end < start) start else end,
            rrule = rule,
            reminders = reminders.toList(),
        )
    }

    fun save(scopeChoice: RecurringScope) {
        val d = draft() ?: return
        saving = true
        scope.launch {
            val begin = source?.first?.begin ?: 0L
            val ok = vm.save(existing, begin, d, scopeChoice)
            saving = false
            if (ok) onClose() else error = res.getString(R.string.save_failed)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
                Text(
                    when (target) {
                        is EditorTarget.Existing -> stringResource(R.string.edit_event)
                        is EditorTarget.Copy -> stringResource(R.string.copy_of_event)
                        is EditorTarget.New, is EditorTarget.Prefilled -> stringResource(R.string.new_event)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { if (existing?.rrule != null) askScope = true else save(RecurringScope.All) },
                    enabled = !saving && calendarId != null,
                    modifier = Modifier.padding(end = 8.dp),
                ) { Text(stringResource(R.string.save)) }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 24.dp),
            ) {
                val focus = remember { FocusRequester() }
                if (target is EditorTarget.New) LaunchedEffect(Unit) { focus.requestFocus() }
                PlainField(
                    value = title,
                    onValue = { title = it },
                    placeholder = stringResource(R.string.title),
                    big = true,
                    modifier = Modifier.focusRequester(focus).padding(start = 40.dp),
                )

                when {
                    writable.isEmpty() -> NoCalendarHint(vm)
                    choices.isEmpty() -> Text(
                        stringResource(R.string.all_calendars_hidden),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    else -> CalendarPicker(choices, calendarId) { calendarId = it }
                }
                Divider()

                Row(Modifier.fillMaxWidth().clickable { allDay = !allDay }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Schedule, null, tint = cal.muted)
                    Spacer(Modifier.width(20.dp))
                    Text(stringResource(R.string.all_day), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = allDay, onCheckedChange = { allDay = it })
                }
                DateTimeRow(
                    date = start.toLocalDate(), time = start.toLocalTime(), showTime = !allDay,
                    onDate = { d ->
                        val length = Duration.between(start, end)
                        start = d.atTime(start.toLocalTime()); end = start.plus(length)
                    },
                    onTime = { t ->
                        val length = Duration.between(start, end)
                        start = start.toLocalDate().atTime(t); end = start.plus(length)
                    },
                )
                DateTimeRow(
                    date = end.toLocalDate(), time = end.toLocalTime(), showTime = !allDay,
                    error = end < start,
                    onDate = { d -> end = d.atTime(end.toLocalTime()) },
                    onTime = { t -> end = end.toLocalDate().atTime(t) },
                )
                Divider()

                RecurrencePicker(ruleChoice.value, originalRule) { ruleChoice.value = it }
                Divider()

                IconLine(Icons.Rounded.Notifications) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (m in reminders.sorted()) {
                            InputChip(
                                selected = false,
                                onClick = { reminders.remove(m) },
                                label = { Text(reminderLabel(res, m)) },
                                trailingIcon = { Icon(Icons.Rounded.Close, stringResource(R.string.remove), Modifier.size(16.dp)) },
                            )
                        }
                        var open by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { open = true }) {
                                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                                Text(stringResource(if (reminders.isEmpty()) R.string.reminder else R.string.add_more))
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                for (m in reminderChoices.filter { it !in reminders }) {
                                    DropdownMenuItem(text = { Text(reminderLabel(res, m)) }, onClick = { reminders.add(m); open = false })
                                }
                            }
                        }
                    }
                }
                Divider()
                IconLine(Icons.Rounded.Place) {
                    PlainField(location, { location = it }, stringResource(R.string.place))
                }
                IconLine(Icons.AutoMirrored.Rounded.Notes) {
                    PlainField(description, { description = it }, stringResource(R.string.notes), singleLine = false)
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }

    if (askScope) {
        AlertDialog(
            onDismissRequest = { askScope = false },
            title = { Text(stringResource(R.string.change_series)) },
            text = {
                Column {
                    ChoiceRow(stringResource(R.string.only_this)) { askScope = false; save(RecurringScope.ThisOnly) }
                    ChoiceRow(stringResource(R.string.all_in_series)) { askScope = false; save(RecurringScope.All) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { askScope = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(start = 56.dp), color = LocalCalColors.current.gridLine)

@Composable
private fun IconLine(icon: ImageVector, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = LocalCalColors.current.muted, modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun PlainField(
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    singleLine: Boolean = true,
) {
    val style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge
    TextField(
        value = value,
        onValueChange = onValue,
        placeholder = { Text(placeholder, style = style) },
        textStyle = style,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun CalendarPicker(calendars: List<CalendarInfo>, selected: Long?, onPick: (Long) -> Unit) {
    val cal = LocalCalColors.current
    var open by remember { mutableStateOf(false) }
    val current = calendars.firstOrNull { it.id == selected }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                ColorDot(eventFill(current?.color ?: 0xFF888888.toInt(), cal.dark), size = 14.dp)
            }
            Spacer(Modifier.width(20.dp))
            Column {
                Text(current?.name ?: stringResource(R.string.choose_calendar), style = MaterialTheme.typography.bodyLarge)
                if (current != null && current.accountName != current.name) {
                    Text(current.accountName, style = MaterialTheme.typography.bodySmall, color = cal.muted)
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (c in calendars) {
                DropdownMenuItem(
                    leadingIcon = { ColorDot(eventFill(c.color, cal.dark), size = 12.dp) },
                    text = {
                        Column {
                            Text(c.name)
                            if (c.accountName != c.name) Text(c.accountName, style = MaterialTheme.typography.bodySmall, color = cal.muted)
                        }
                    },
                    onClick = { onPick(c.id); open = false },
                )
            }
        }
    }
}

@Composable
private fun NoCalendarHint(vm: CalendarViewModel) {
    val scope = rememberCoroutineScope()
    val localName = stringResource(R.string.local_calendar_name)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.no_writable_calendar),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { scope.launch { vm.createLocalCalendar(localName, 0xFF3F7DD8.toInt()) } }) {
            Text(stringResource(R.string.create_local_calendar))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateTimeRow(
    date: LocalDate,
    time: LocalTime,
    showTime: Boolean,
    error: Boolean = false,
    onDate: (LocalDate) -> Unit,
    onTime: (LocalTime) -> Unit,
) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            Fmt.weekdayShortDate.format(date),
            style = MaterialTheme.typography.bodyLarge,
            color = color,
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { pickDate = true }.padding(vertical = 12.dp, horizontal = 4.dp),
        )
        if (showTime) {
            Text(
                Fmt.time.format(time),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = color,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { pickTime = true }.padding(vertical = 12.dp, horizontal = 12.dp),
            )
        }
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onDate(LocalDate.ofEpochDay(it / 86_400_000L)) }
                    pickDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(time.hour, time.minute, is24Hour = Fmt.is24h)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { onTime(LocalTime.of(state.hour, state.minute)); pickTime = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.cancel)) } },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state) } },
        )
    }
}

@Composable
private fun RecurrencePicker(choice: Recurrence.Simple?, original: String?, onPick: (Recurrence.Simple) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val res = LocalContext.current.resources
    Box {
        Row(
            Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Repeat, null, tint = LocalCalColors.current.muted)
            Spacer(Modifier.width(20.dp))
            Text(
                choice?.let { recurrenceLabel(res, it) } ?: original?.let { describeRule(res, it) } ?: stringResource(R.string.repeat_none),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (s in Recurrence.Simple.entries) {
                DropdownMenuItem(text = { Text(recurrenceLabel(res, s)) }, onClick = { onPick(s); open = false })
            }
        }
    }
}
