package io.github.carnager.opencal.data

import android.content.Intent
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import io.github.carnager.opencal.subscribe.IcsEvent
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * A new event that arrives with its details already filled in: from another app's "add to
 * calendar", or from an .ics file. Times are local, as the editor shows them; for all-day events
 * [end] is the last day (inclusive) at midnight. A null [end] or [reminders] means the defaults.
 */
data class Prefill(
    val title: String = "",
    val location: String = "",
    val description: String = "",
    val allDay: Boolean = false,
    val start: LocalDateTime,
    val end: LocalDateTime? = null,
    val rrule: String? = null,
    val reminders: List<Int>? = null,
) {
    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /**
         * The extras of an ACTION_INSERT (or ACTION_EDIT without an event) as CalendarContract
         * documents them. Without a start, the next full hour.
         */
        fun fromIntent(intent: Intent): Prefill {
            val zone = ZoneId.systemDefault()
            val allDay = intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
            val begin = intent.longExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME)
            val endMs = intent.longExtra(CalendarContract.EXTRA_EVENT_END_TIME)
            val (start, end) = if (begin == null) {
                val next = LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)
                next to null
            } else times(begin, endMs, allDay, zone)
            return Prefill(
                title = intent.getStringExtra(Events.TITLE).orEmpty().trim(),
                location = intent.getStringExtra(Events.EVENT_LOCATION).orEmpty().trim(),
                description = intent.getStringExtra(Events.DESCRIPTION).orEmpty().trim(),
                allDay = allDay,
                start = start,
                end = end,
                rrule = intent.getStringExtra(Events.RRULE)?.removePrefix("RRULE:")?.takeIf { it.isNotBlank() },
            )
        }

        /** One event from an .ics file; its alarms become its reminders. */
        fun fromIcs(e: IcsEvent): Prefill {
            val (start, end) = times(e.start, e.end, e.allDay, ZoneId.systemDefault())
            return Prefill(
                title = e.title.trim(),
                location = e.location.trim(),
                description = e.description.trim(),
                allDay = e.allDay,
                start = start,
                end = end,
                rrule = e.rrule?.removePrefix("RRULE:"),
                reminders = e.alarms.filter { it >= 0 }.takeIf { it.isNotEmpty() },
            )
        }

        private fun times(begin: Long, endMs: Long?, allDay: Boolean, zone: ZoneId): Pair<LocalDateTime, LocalDateTime?> {
            if (!allDay) {
                val start = Instant.ofEpochMilli(begin).atZone(zone).toLocalDateTime()
                val end = endMs?.takeIf { it >= begin }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
                return start to end
            }
            // All-day times should be UTC midnights, but apps often send local ones instead.
            fun day(ms: Long): LocalDate =
                if (ms % DAY_MS == 0L) LocalDate.ofEpochDay(ms / DAY_MS) else Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            val first = day(begin)
            // The end is the midnight after the last day.
            val last = endMs?.let { maxOf(first, day(it).minusDays(1)) } ?: first
            return first.atStartOfDay() to last.atStartOfDay()
        }

        /** Apps put times in as longs, sometimes as ints or strings. */
        private fun Intent.longExtra(name: String): Long? {
            @Suppress("DEPRECATION")
            return when (val v = extras?.get(name)) {
                is Long -> v
                is Int -> v.toLong()
                is String -> v.toLongOrNull()
                else -> null
            }
        }
    }
}
