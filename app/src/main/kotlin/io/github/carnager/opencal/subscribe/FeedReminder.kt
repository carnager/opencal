package io.github.carnager.opencal.subscribe

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Which reminders a subscription's events get. Stored on the calendar as a short code. */
sealed interface FeedReminder {
    data object None : FeedReminder
    /** The alarms the feed itself carries. */
    data object FromFeed : FeedReminder
    data class Before(val minutes: Int) : FeedReminder
    /** On the day before the event, at [time]. */
    data class DayBefore(val time: LocalTime) : FeedReminder
    /** On the event's own day, at [time]; for events that start later that day, or last all day. */
    data class SameDay(val time: LocalTime) : FeedReminder

    fun encode(): String = when (this) {
        None -> "none"
        FromFeed -> "feed"
        is Before -> "before:$minutes"
        is DayBefore -> "daybefore:${time.toSecondOfDay() / 60}"
        is SameDay -> "sameday:${time.toSecondOfDay() / 60}"
    }

    /**
     * Minutes before [e]'s start, as the calendar store counts them: from the start for timed
     * events, from local midnight of the first day for all-day ones. Empty when the reminder
     * wouldn't fall before a timed event starts.
     */
    fun minutesFor(e: IcsEvent, zone: ZoneId = ZoneId.systemDefault()): List<Int> = when (this) {
        None -> emptyList()
        FromFeed -> e.alarms
        is Before -> listOf(minutes)
        is DayBefore -> listOf(minutesBefore(e, time, daysBefore = 1, zone))
        is SameDay -> listOf(minutesBefore(e, time, daysBefore = 0, zone)).filter { it >= 0 || e.allDay }
    }

    companion object {
        val DEFAULT: FeedReminder = FromFeed

        fun decode(code: String?): FeedReminder {
            val (kind, value) = (code ?: return DEFAULT).split(':', limit = 2).let { it[0] to it.getOrNull(1)?.toIntOrNull() }
            return when (kind) {
                "none" -> None
                "feed" -> FromFeed
                "before" -> value?.let { Before(it) } ?: DEFAULT
                "daybefore" -> value?.let { DayBefore(LocalTime.ofSecondOfDay(it * 60L)) } ?: DEFAULT
                "sameday" -> value?.let { SameDay(LocalTime.ofSecondOfDay(it * 60L)) } ?: DEFAULT
                else -> DEFAULT
            }
        }

        private fun minutesBefore(e: IcsEvent, time: LocalTime, daysBefore: Long, zone: ZoneId): Int {
            if (e.allDay) {
                // The store fires all-day reminders relative to local midnight at the start of the day.
                return (daysBefore * 24 * 60 - time.toSecondOfDay() / 60).toInt()
            }
            val start = Instant.ofEpochMilli(e.start).atZone(zone)
            val at = start.toLocalDate().minusDays(daysBefore).atTime(time).atZone(zone)
            return Duration.between(at, start).toMinutes().toInt()
        }
    }
}
