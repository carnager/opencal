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
import io.github.carnager.opencal.notify.Reminders
import io.github.carnager.opencal.ui.CalendarViewModel
import io.github.carnager.opencal.ui.MainScreen
import io.github.carnager.opencal.ui.theme.OpenCalTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: CalendarViewModel by viewModels()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermissionResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Reminders.createChannel(this)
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
        val event = intent?.getLongExtra(Reminders.EXTRA_EVENT, -1) ?: -1
        if (event >= 0) vm.open(event, intent!!.getLongExtra(Reminders.EXTRA_BEGIN, 0))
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
            Text("Zugriff auf deine Kalender", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "OpenCal zeigt die Kalender, die dein Telefon schon synchronisiert – Google, Exchange, CalDAV. " +
                    "Deine Termine bleiben auf dem Gerät; die App hat keinen Internetzugriff.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onGrant) { Text("Zugriff erlauben") }
            TextButton(onClick = onSettings) { Text("App-Einstellungen öffnen") }
        }
    }
}
