package io.github.carnager.opencal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings as AndroidSettings
import io.github.carnager.opencal.data.Prefill
import java.time.Instant
import java.time.ZoneId
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.carnager.opencal.data.ViewMode
import io.github.carnager.opencal.notify.Reminders
import io.github.carnager.opencal.subscribe.Subscriptions
import io.github.carnager.opencal.widget.Widgets
import java.time.LocalDate
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.MainScreen
import io.github.carnager.opencal.ui.theme.OpenCalTheme
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource

class MainActivity : ComponentActivity() {
    private val vm: CalendarViewModel by viewModels()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermissionResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Reminders.createChannel(this)
        Widgets.scheduleRefresh(this)
        if (savedInstanceState == null) {
            if (!vm.hasPermission || !notificationsAllowed()) requestCalendar()
            openFrom(intent)
        }
        setContent {
            val settings by vm.settings.collectAsState()
            OpenCalTheme(settings.theme, settings.dynamicColor) {
                // Today moves on at midnight even while the app stays open.
                LaunchedEffect(Unit) {
                    while (true) { delay(60_000); vm.refreshToday() }
                }
                if (vm.hasPermission) MainScreen(vm) else PermissionScreen(
                    onGrant = ::requestCalendar,
                    onSettings = {
                        startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A tapped reminder brings its event along. */
    private fun openFrom(intent: Intent?) {
        intent ?: return
        if (openFromOtherApp(intent)) return
        val event = intent.getLongExtra(Reminders.EXTRA_EVENT, -1)
        if (event >= 0) vm.open(event, intent.getLongExtra(Reminders.EXTRA_BEGIN, 0))
        // From a widget: a day, the agenda, or a new event.
        if (intent.hasExtra(Widgets.EXTRA_OPEN_DAY)) {
            vm.selectedDate = LocalDate.ofEpochDay(intent.getLongExtra(Widgets.EXTRA_OPEN_DAY, 0))
            vm.setView(ViewMode.Day)
        }
        if (intent.getBooleanExtra(Widgets.EXTRA_OPEN_AGENDA, false)) vm.setView(ViewMode.Agenda)
        if (intent.hasExtra(Widgets.EXTRA_NEW_EVENT)) {
            vm.pendingNew = LocalDate.ofEpochDay(intent.getLongExtra(Widgets.EXTRA_NEW_EVENT, 0))
        }
    }

    /**
     * What other apps ask a calendar app for: show an event or a date, add an event ("add to
     * calendar"), open an .ics file, or subscribe to a feed. True when [intent] was one of these.
     */
    private fun openFromOtherApp(intent: Intent): Boolean {
        val data = intent.data
        val calendarPath = data?.takeIf { it.scheme == "content" && it.authority == CalendarContract.AUTHORITY }?.pathSegments
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> when {
                // content://com.android.calendar/events/<id>, with the occurrence's start as an extra.
                calendarPath?.size == 2 && calendarPath[0] == "events" -> {
                    val id = calendarPath[1].toLongOrNull() ?: return false
                    val begin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0L)
                    vm.openEvent(id, begin.takeIf { it > 0 })
                    return true
                }
                // content://com.android.calendar/time/<epoch millis>
                calendarPath?.size == 2 && calendarPath[0] == "time" -> {
                    val ms = calendarPath[1].toLongOrNull() ?: return false
                    vm.selectedDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
                    vm.setView(ViewMode.Day)
                    return true
                }
                // EDIT on the events table without an id is how some apps ask for a new event.
                intent.action == Intent.ACTION_EDIT -> { vm.pendingPrefill = Prefill.fromIntent(intent); return true }
                // A calendar feed: webcal:// or a link to an .ics file.
                data?.scheme in FEED_SCHEMES -> { vm.pendingSubscribe = data.toString(); return true }
                // An .ics file, e.g. an invite attached to a mail.
                data != null && calendarPath == null && (data.scheme == "content" || data.scheme == "file") -> { vm.openIcs(data); return true }
            }
            Intent.ACTION_INSERT -> { vm.pendingPrefill = Prefill.fromIntent(intent); return true }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (stream != null && intent.type?.startsWith("text/plain") != true) { vm.openIcs(stream); return true }
                // An address shared from another app.
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                    vm.pendingSubscribe = Subscriptions.findUrl(text) ?: text.trim()
                    return true
                }
            }
        }
        return false
    }

    private fun notificationsAllowed() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    private fun requestCalendar() {
        val wanted = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR) +
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        permissions.launch(wanted.toTypedArray())
    }
}

@androidx.compose.runtime.Composable
private fun PermissionScreen(onGrant: () -> Unit, onSettings: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.CalendarMonth, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.perm_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.perm_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onGrant) { Text(stringResource(R.string.perm_grant)) }
            TextButton(onClick = onSettings) { Text(stringResource(R.string.perm_settings)) }
        }
    }
}

private val FEED_SCHEMES = setOf("webcal", "webcals", "http", "https")
