package io.github.carnager.opencal.data

import androidx.compose.runtime.Immutable
import java.time.LocalDate

@Immutable
data class CalendarInfo(
    val id: Long,
    val name: String,
    val accountName: String,
    val accountType: String,
    val color: Int,
    /** Whether the user may add and change events in it. */
    val writable: Boolean,
    /** The system's own visibility flag; the app's hidden set is applied on top. */
    val visible: Boolean,
    val isPrimary: Boolean,
)

/**
 * One occurrence of an event, as the views draw it. Everything a view needs to show is worked out
 * while loading, off the main thread, so drawing a week never formats a date.
 */
@Immutable
data class EventInstance(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val location: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val color: Int,
    val firstDay: LocalDate,
    /** The last day the instance touches, inclusive. */
    val lastDay: LocalDate,
    /** Minutes after midnight on [firstDay] and [lastDay]; meaningless for all-day events. */
    val startMinute: Int,
    val endMinute: Int,
    val recurring: Boolean,
    val declined: Boolean,
    val tentative: Boolean,
) {
    val multiDay: Boolean get() = lastDay != firstDay
    val key: String get() = "$eventId@$begin"
}

/** The parts of an event the editor and the detail sheet show, beyond what an instance carries. */
data class EventDetails(
    val id: Long,
    val calendarId: Long,
    val title: String,
    val location: String,
    val description: String,
    val dtStart: Long,
    val dtEnd: Long?,
    val duration: String?,
    val allDay: Boolean,
    val timeZone: String?,
    val rrule: String?,
    val color: Int,
    val reminders: List<Int>,
    val organizer: String?,
    val attendees: List<Attendee>,
    val availabilityBusy: Boolean,
    /** Set once a sync adapter has uploaded the event; local events never get one. */
    val syncId: String? = null,
)

data class Attendee(val name: String, val email: String, val status: Int)

/** What the editor hands back to be saved. Times are local; all-day events ignore the clock. */
data class EventDraft(
    val calendarId: Long,
    val title: String,
    val location: String,
    val description: String,
    val allDay: Boolean,
    val start: java.time.LocalDateTime,
    val end: java.time.LocalDateTime,
    val rrule: String?,
    val reminders: List<Int>,
)

enum class RecurringScope { ThisOnly, All }
