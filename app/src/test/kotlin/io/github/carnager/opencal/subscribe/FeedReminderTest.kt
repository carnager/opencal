package io.github.carnager.opencal.subscribe

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId

class FeedReminderTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun feed(vararg event: String) = Ics.parse(
        (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT", "UID:x", "SUMMARY:x") + event + listOf("END:VEVENT", "END:VCALENDAR")).joinToString("\r\n")
    ).events.single()

    private val allDay = feed("DTSTART;VALUE=DATE:20261105")
    private val timed = feed("DTSTART;TZID=Europe/Berlin:20261105T093000", "DTEND;TZID=Europe/Berlin:20261105T103000")

    @Test fun alarmsFromTheFeed() {
        val e = feed(
            "DTSTART;TZID=Europe/Berlin:20261105T093000",
            "DTEND;TZID=Europe/Berlin:20261105T103000",
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM",
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;RELATED=END:-PT10M", "END:VALARM",
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;VALUE=DATE-TIME:20261104T170000Z", "END:VALARM",
        )
        // 15 before the start; 10 before the end is 50 after the start; 18:00 the day before is 15.5 h before.
        assertEquals(listOf(15, -50, 930), e.alarms)
        assertEquals(listOf(15, -50, 930), FeedReminder.FromFeed.minutesFor(e, berlin))
    }

    @Test fun dayBefore() {
        // All-day events count from local midnight: 18:00 the day before is 6 h before it.
        assertEquals(listOf(360), FeedReminder.DayBefore(LocalTime.of(18, 0)).minutesFor(allDay, berlin))
        // 18:00 the day before a 9:30 start is 15.5 h before it.
        assertEquals(listOf(930), FeedReminder.DayBefore(LocalTime.of(18, 0)).minutesFor(timed, berlin))
    }

    @Test fun sameDay() {
        assertEquals(listOf(-420), FeedReminder.SameDay(LocalTime.of(7, 0)).minutesFor(allDay, berlin))
        assertEquals(listOf(150), FeedReminder.SameDay(LocalTime.of(7, 0)).minutesFor(timed, berlin))
        // After the event has started there is nothing to remind of.
        assertEquals(emptyList<Int>(), FeedReminder.SameDay(LocalTime.of(12, 0)).minutesFor(timed, berlin))
    }

    @Test fun acrossTheClockChange() {
        // Clocks go back in the night to 25 October 2026: 18:00 on the 24th to 9:00 on the 25th is 16 h.
        val e = feed("DTSTART;TZID=Europe/Berlin:20261025T090000")
        assertEquals(listOf(16 * 60), FeedReminder.DayBefore(LocalTime.of(18, 0)).minutesFor(e, berlin))
    }

    @Test fun codes() {
        for (r in listOf(FeedReminder.None, FeedReminder.FromFeed, FeedReminder.Before(60),
            FeedReminder.DayBefore(LocalTime.of(18, 30)), FeedReminder.SameDay(LocalTime.of(7, 0)))) {
            assertEquals(r, FeedReminder.decode(r.encode()))
        }
        assertEquals(FeedReminder.DEFAULT, FeedReminder.decode(null))
        assertEquals(FeedReminder.DEFAULT, FeedReminder.decode("nonsense"))
    }
}
