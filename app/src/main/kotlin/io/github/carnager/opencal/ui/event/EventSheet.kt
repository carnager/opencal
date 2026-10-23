package io.github.carnager.opencal.ui.event

import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract.Attendees
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.carnager.opencal.data.DeleteScope
import io.github.carnager.opencal.data.EventDetails
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.common.ColorDot
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventSheet(
    vm: CalendarViewModel,
    instance: EventInstance,
    onDismiss: () -> Unit,
    onEdit: (EventDetails) -> Unit,
    onDuplicate: (EventDetails) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val details by produceState<EventDetails?>(null, instance.eventId) { value = vm.details(instance.eventId) }
    val calendars by vm.calendars.collectAsState()
    val calendar = calendars.firstOrNull { it.id == instance.calendarId }
    var confirmDelete by remember { mutableStateOf(false) }
    val cal = LocalCalColors.current
    val context = LocalContext.current

    fun close(after: () -> Unit = {}) {
        scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); after() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .size(18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(eventFill(instance.color, cal.dark))
                )
                Spacer(Modifier.width(14.dp))
                SelectionContainer {
                    Text(
                        instance.title.ifEmpty { "(ohne Titel)" },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            InfoRow(Icons.Rounded.Schedule, whenText(instance))
            details?.rrule?.let { InfoRow(Icons.Rounded.Repeat, describeRule(it)) }
            if (instance.location.isNotEmpty()) {
                InfoRow(Icons.Rounded.Place, instance.location, action = {
                    val uri = Uri.parse("geo:0,0?q=" + Uri.encode(instance.location))
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                })
            }
            details?.let { d ->
                if (d.reminders.isNotEmpty()) {
                    InfoRow(Icons.Rounded.Notifications, d.reminders.joinToString(", ") { reminderLabel(it) })
                }
                if (d.attendees.isNotEmpty()) {
                    val shown = d.attendees.take(8).joinToString("\n") { a ->
                        val name = a.name.ifEmpty { a.email }
                        val status = when (a.status) {
                            Attendees.ATTENDEE_STATUS_ACCEPTED -> " ✓"
                            Attendees.ATTENDEE_STATUS_DECLINED -> " ✗"
                            Attendees.ATTENDEE_STATUS_TENTATIVE -> " ?"
                            else -> ""
                        }
                        name + status
                    } + if (d.attendees.size > 8) "\n+${d.attendees.size - 8} weitere" else ""
                    InfoRow(Icons.Rounded.People, shown)
                }
                if (d.description.isNotBlank()) {
                    InfoRow(Icons.AutoMirrored.Rounded.Notes, d.description.trim(), selectable = true)
                }
            }
            if (calendar != null) {
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { ColorDot(eventFill(calendar.color, cal.dark), size = 12.dp) }
                    Spacer(Modifier.width(16.dp))
                    Text(
                        if (calendar.accountName.isNotEmpty() && calendar.accountName != calendar.name) "${calendar.name} · ${calendar.accountName}" else calendar.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            val writable = calendar?.writable == true
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (writable) {
                    FilledTonalButton(onClick = { details?.let { d -> close { onEdit(d) } } }, enabled = details != null) {
                        Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Bearbeiten")
                    }
                }
                OutlinedButton(onClick = { details?.let { d -> close { onDuplicate(d) } } }, enabled = details != null) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Kopieren")
                }
                if (writable) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { confirmDelete = true }, enabled = details != null) {
                        Icon(Icons.Rounded.Delete, "Löschen", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    val d = details
    if (confirmDelete && d != null) {
        DeleteDialog(
            recurring = d.rrule != null,
            onDismiss = { confirmDelete = false },
            onDelete = { scope ->
                confirmDelete = false
                close()
                vm.launch { vm.delete(d, instance.begin, scope) }
            },
        )
    }
}

@Composable
private fun InfoRow(icon: ImageVector, text: String, selectable: Boolean = false, action: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(if (action != null) Modifier.clickable(onClick = action) else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, null, tint = LocalCalColors.current.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        val content = @Composable {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = if (action != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (selectable) SelectionContainer { content() } else content()
    }
}

@Composable
private fun DeleteDialog(recurring: Boolean, onDismiss: () -> Unit, onDelete: (DeleteScope) -> Unit) {
    if (!recurring) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Termin löschen?") },
            confirmButton = { TextButton(onClick = { onDelete(DeleteScope.All) }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Serientermin löschen") },
        text = {
            Column {
                ChoiceRow("Nur diesen Termin") { onDelete(DeleteScope.ThisOnly) }
                ChoiceRow("Diesen und alle folgenden") { onDelete(DeleteScope.ThisAndFollowing) }
                ChoiceRow("Alle Termine der Serie") { onDelete(DeleteScope.All) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
fun ChoiceRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
    )
}

/** "Freitag, 23. Oktober · 09:00 – 10:30", or the day range for longer events. */
fun whenText(e: EventInstance): String {
    val first = Fmt.weekdayDayMonth.format(e.firstDay)
    return when {
        e.allDay && !e.multiDay -> "$first · Ganztägig"
        e.allDay -> "${Fmt.weekdayDayMonth.format(e.firstDay)} – ${Fmt.weekdayDayMonth.format(e.lastDay)}"
        e.multiDay -> "$first, ${Fmt.minutes(e.startMinute)} –\n${Fmt.weekdayDayMonth.format(e.lastDay)}, ${Fmt.minutes(e.endMinute)}"
        else -> "$first\n${Fmt.minutes(e.startMinute)} – ${Fmt.minutes(e.endMinute)}"
    }
}
