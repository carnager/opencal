package io.github.carnager.opencal.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import java.util.Locale

enum class ThemeMode { System, Light, Dark }

enum class ViewMode { Month, Week, Day, Agenda }

/** How the week's seven tiles fill the grid. */
enum class WeekLayout {
    /** Monday to Thursday down the left, the rest down the right, as in a paper planner. */
    Columns,
    /** Two days per row, read like text. */
    Rows,
}

@Immutable
data class Settings(
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    /** Null follows the locale. */
    val firstDayOfWeekOverride: DayOfWeek? = null,
    val weekNumbers: Boolean = true,
    val weekLayout: WeekLayout = WeekLayout.Columns,
    val hiddenCalendars: Set<Long> = emptySet(),
    val defaultReminder: Int? = 15,
    val defaultDurationMinutes: Int = 60,
    val defaultCalendar: Long? = null,
    val lastView: ViewMode = ViewMode.Week,
    /** Off when another calendar app already shows the reminders, to avoid getting each twice. */
    val reminderNotifications: Boolean = true,
    /** The gestures do the switching; the bar is for those who prefer to tap. */
    val showViewBar: Boolean = false,
    val gestureHintSeen: Boolean = false,
) {
    val firstDayOfWeek: DayOfWeek
        get() = firstDayOfWeekOverride ?: WeekFields.of(Locale.getDefault()).firstDayOfWeek
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<Settings> = state.asStateFlow()

    fun update(change: (Settings) -> Settings) {
        val next = change(state.value)
        if (next == state.value) return
        state.value = next
        prefs.edit().apply {
            putString("theme", next.theme.name)
            putBoolean("dynamicColor", next.dynamicColor)
            putString("firstDay", next.firstDayOfWeekOverride?.name)
            putBoolean("weekNumbers", next.weekNumbers)
            putString("weekLayout", next.weekLayout.name)
            putStringSet("hidden", next.hiddenCalendars.mapTo(HashSet()) { it.toString() })
            putInt("defaultReminder", next.defaultReminder ?: -1)
            putInt("defaultDuration", next.defaultDurationMinutes)
            putLong("defaultCalendar", next.defaultCalendar ?: -1)
            putString("lastView", next.lastView.name)
            putBoolean("reminderNotifications", next.reminderNotifications)
            putBoolean("showViewBar", next.showViewBar)
            putBoolean("gestureHintSeen", next.gestureHintSeen)
        }.apply()
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            theme = enumOr(prefs.getString("theme", null), d.theme),
            dynamicColor = prefs.getBoolean("dynamicColor", d.dynamicColor),
            firstDayOfWeekOverride = prefs.getString("firstDay", null)?.let { runCatching { DayOfWeek.valueOf(it) }.getOrNull() },
            weekNumbers = prefs.getBoolean("weekNumbers", d.weekNumbers),
            weekLayout = enumOr(prefs.getString("weekLayout", null), d.weekLayout),
            hiddenCalendars = prefs.getStringSet("hidden", null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() },
            defaultReminder = prefs.getInt("defaultReminder", d.defaultReminder ?: -1).takeIf { it >= 0 },
            defaultDurationMinutes = prefs.getInt("defaultDuration", d.defaultDurationMinutes),
            defaultCalendar = prefs.getLong("defaultCalendar", -1).takeIf { it >= 0 },
            lastView = enumOr(prefs.getString("lastView", null), d.lastView),
            reminderNotifications = prefs.getBoolean("reminderNotifications", d.reminderNotifications),
            showViewBar = prefs.getBoolean("showViewBar", d.showViewBar),
            gestureHintSeen = prefs.getBoolean("gestureHintSeen", d.gestureHintSeen),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
}
