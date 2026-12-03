package io.github.carnager.opencal.ui.event

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.carnager.opencal.R
import io.github.carnager.opencal.subscribe.IcsEvent
import io.github.carnager.opencal.ui.CalendarViewModel

/** Asks which calendar the events of an .ics file go into, then adds them. */
@Composable
fun ImportDialog(vm: CalendarViewModel, events: List<IcsEvent>, onDone: () -> Unit) {
    val calendars by vm.calendars.collectAsState()
    val settings by vm.settings.collectAsState()
    val writable = calendars.filter { it.writable }
    val res = LocalContext.current.resources
    val shown = writable.filter { it.id !in settings.hiddenCalendars }
    var picked by remember { mutableStateOf<Long?>(null) }
    val calendarId = picked
        ?: settings.defaultCalendar?.takeIf { id -> shown.any { it.id == id } }
        ?: shown.firstOrNull { it.isPrimary }?.id
        ?: shown.firstOrNull()?.id
    var importing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!importing) onDone() },
        title = { Text(pluralStringResource(R.plurals.import_title, events.size, events.size)) },
        text = {
            Column {
                when {
                    writable.isEmpty() -> Text(stringResource(R.string.import_no_calendar), style = MaterialTheme.typography.bodyMedium)
                    shown.isEmpty() -> Text(stringResource(R.string.all_calendars_hidden), style = MaterialTheme.typography.bodyMedium)
                    else -> CalendarPicker(shown, calendarId) { picked = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = calendarId != null && !importing,
                onClick = {
                    val id = calendarId ?: return@TextButton
                    importing = true
                    vm.launch {
                        val added = vm.importEvents(events, id)
                        vm.toast(res.getQuantityString(R.plurals.import_done, added, added))
                        onDone()
                    }
                },
            ) { Text(stringResource(R.string.import_action)) }
        },
        dismissButton = {
            TextButton(onClick = onDone, enabled = !importing) { Text(stringResource(R.string.cancel)) }
        },
    )
}
