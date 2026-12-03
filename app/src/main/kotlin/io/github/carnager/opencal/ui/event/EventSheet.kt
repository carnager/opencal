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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R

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
    val res = context.resources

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
                        titleOf(res, instance),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            InfoRow(Icons.Rounded.Schedule, whenText(res, instance))
            details?.rrule?.let { InfoRow(Icons.Rounded.Repeat, describeRule(res, it)) }
            if (instance.location.isNotEmpty()) {
                InfoRow(Icons.Rounded.Place, instance.location, action = {
                    val uri = Uri.parse("geo:0,0?q=" + Uri.encode(instance.location))
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                })
            }
            details?.let { d ->
                if (d.reminders.isNotEmpty()) {
                    InfoRow(Icons.Rounded.Notifications, d.reminders.joinToString(", ") { reminderLabel(res, it) })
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
                    } + if (d.attendees.size > 8) "\n" + res.getString(R.string.more_count, d.attendees.size - 8) else ""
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
            // The labelled buttons give way when space is short (long words, large text), so the icons always fit.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (writable) {
                        FilledTonalButton(
                            onClick = { details?.let { d -> close { onEdit(d) } } },
                            enabled = details != null,
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.edit), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    OutlinedButton(
                        onClick = { details?.let { d -> close { onDuplicate(d) } } },
                        enabled = details != null,
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.copy), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = {
                        val text = shareText(res, instance, details)
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, titleOf(res, instance))
                            .putExtra(Intent.EXTRA_TEXT, text)
                        runCatching { context.startActivity(Intent.createChooser(send, null)) }
                    }) {
                        Icon(Icons.Rounded.Share, stringResource(R.string.share))
                    }
                }
                if (writable) {
                    IconButton(onClick = { confirmDelete = true }, enabled = details != null) {
                        Icon(Icons.Rounded.Delete, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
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
            title = { Text(stringResource(R.string.delete_event)) },
            confirmButton = { TextButton(onClick = { onDelete(DeleteScope.All) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_series)) },
        text = {
            Column {
                ChoiceRow(stringResource(R.string.only_this)) { onDelete(DeleteScope.ThisOnly) }
                ChoiceRow(stringResource(R.string.this_and_following)) { onDelete(DeleteScope.ThisAndFollowing) }
                ChoiceRow(stringResource(R.string.all_in_series)) { onDelete(DeleteScope.All) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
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

/** The event as a few lines of text, to send to someone. */
private fun shareText(res: android.content.res.Resources, e: EventInstance, d: EventDetails?): String = buildList {
    add(titleOf(res, e))
    add(whenText(res, e))
    d?.rrule?.let { add(describeRule(res, it)) }
    if (e.location.isNotBlank()) add(e.location)
    d?.description?.takeIf { it.isNotBlank() }?.let { add(""); add(it.trim()) }
}.joinToString("\n")
