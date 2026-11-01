package io.github.carnager.opencal.ui.screens

import android.content.res.Resources
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.carnager.opencal.R
import io.github.carnager.opencal.subscribe.Subscription
import io.github.carnager.opencal.subscribe.Subscriptions
import io.github.carnager.opencal.subscribe.SyncResult
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.common.ColorDot
import io.github.carnager.opencal.ui.theme.LocalCalColors
import io.github.carnager.opencal.ui.theme.eventFill
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.UnknownHostException

/** Adds a calendar feed from an address typed, pasted, shared, opened as a link, or scanned. */
@Composable
fun SubscribeDialog(vm: CalendarViewModel, initial: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val res = context.resources
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun scan() {
        // Google's scanner needs no camera permission: Play services shows the camera itself.
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { code ->
                val text = code.url?.url ?: code.rawValue.orEmpty()
                url = Subscriptions.findUrl(text) ?: text.trim()
                error = null
            }
            .addOnFailureListener { error = res.getString(R.string.scan_failed) }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text(stringResource(R.string.subscribe_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.subscribe_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = null },
                    label = { Text(stringResource(R.string.subscribe_url)) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.subscribe_name)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = ::scan, enabled = !busy) {
                    Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.scan_qr))
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && Subscriptions.normalize(url) != null,
                onClick = {
                    busy = true
                    scope.launch {
                        vm.subscribe(url, name).fold(
                            onSuccess = { (_, count) ->
                                Toast.makeText(context, res.getQuantityString(R.plurals.subscribed, count, count), Toast.LENGTH_SHORT).show()
                                onDone()
                            },
                            onFailure = { busy = false; error = failureText(res, it) },
                        )
                    }
                },
            ) { Text(stringResource(R.string.subscribe)) }
        },
        dismissButton = { TextButton(onClick = onDone, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

fun failureText(res: Resources, error: Throwable): String = when (error) {
    is Subscriptions.NotACalendar -> res.getString(R.string.error_not_calendar)
    is UnknownHostException -> res.getString(R.string.error_no_connection)
    is IOException -> res.getString(R.string.error_loading, error.message ?: "")
    else -> res.getString(R.string.error_loading, error.message ?: error.javaClass.simpleName)
}

/** One subscription in the settings: its state, and buttons to refresh it now or unsubscribe. */
@Composable
fun SubscriptionRow(vm: CalendarViewModel, sub: Subscription) {
    val cal = LocalCalColors.current
    val context = LocalContext.current
    val res = context.resources
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ColorDot(eventFill(sub.color, cal.dark), size = 12.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(sub.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val status = when {
                sub.error != null -> res.getString(R.string.sync_error, sub.error)
                sub.lastSync != null && System.currentTimeMillis() - sub.lastSync < DateUtils.MINUTE_IN_MILLIS ->
                    res.getString(R.string.synced_now)
                // "vor 5 Minuten" sits mid-sentence, so it starts in lower case.
                sub.lastSync != null -> res.getString(
                    R.string.synced_ago,
                    DateUtils.getRelativeTimeSpanString(sub.lastSync, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        .toString().replaceFirstChar { it.lowercase() },
                )
                else -> sub.url
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (sub.error != null) MaterialTheme.colorScheme.error else cal.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (refreshing) {
            CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = {
                refreshing = true
                scope.launch {
                    val result = vm.refreshSubscription(sub.calendarId)
                    refreshing = false
                    val text = when (result) {
                        is SyncResult.Updated -> res.getQuantityString(R.plurals.subscribed, result.events, result.events)
                        SyncResult.Unchanged -> res.getString(R.string.sync_unchanged)
                        is SyncResult.Failed -> res.getString(R.string.sync_error, result.message)
                    }
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
            }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) }
        }
        IconButton(onClick = { confirm = true }) { Icon(Icons.Rounded.Delete, stringResource(R.string.unsubscribe)) }
    }
    if (confirm) {
        ConfirmRemove(
            title = stringResource(R.string.unsubscribe_title, sub.name),
            text = stringResource(R.string.unsubscribe_text),
            action = stringResource(R.string.unsubscribe),
            onDismiss = { confirm = false },
        ) {
            confirm = false
            scope.launch { vm.unsubscribe(sub.calendarId) }
        }
    }
}

@Composable
fun ConfirmRemove(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
