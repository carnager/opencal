package io.github.carnager.opencal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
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
        // A calendar feed: webcal:// or .ics links, or an address shared from another app.
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme in FEED_SCHEMES }?.let {
                vm.pendingSubscribe = it.toString()
                return
            }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                vm.pendingSubscribe = Subscriptions.findUrl(text) ?: text.trim()
                return
            }
        }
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
