package io.github.carnager.opencal.subscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class IcsTest {
    private fun millis(local: String, zone: String) = LocalDateTime.parse(local).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
    private fun day(d: String) = LocalDate.parse(d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private val feed = listOf(
        "BEGIN:VCALENDAR",
        "VERSION:2.0",
        "X-WR-CALNAME:Schule",
        "X-WR-TIMEZONE:Europe/Berlin",
        "BEGIN:VTIMEZONE",
        "TZID:Europe/Berlin",
        "BEGIN:STANDARD",
        "DTSTART:19701025T030000",
        "END:STANDARD",
        "END:VTIMEZONE",
        "BEGIN:VEVENT",
        "UID:ferien-1",
        "SUMMARY:Herbstferien",
        "DTSTART;VALUE=DATE:20261026",
        "DTEND;VALUE=DATE:20261031",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:sport",
        "SUMMARY:Sport\\, Halle 2",
        "DESCRIPTION:Erste Zeile\\nzweite Zeile mit einem sehr langen Text, der in der Datei umgebro",
        " chen ist",
        "LOCATION:Turnhalle",
        "DTSTART;TZID=Europe/Berlin:20261020T080000",
        "DURATION:PT1H30M",
        "RRULE:FREQ=WEEKLY;BYDAY=TU",
        "EXDATE;TZID=Europe/Berlin:20261027T080000,20261103T080000",
        "BEGIN:VALARM",
        "TRIGGER:-PT15M",
        "SUMMARY:not the event",
        "END:VALARM",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:sport",
        "RECURRENCE-ID;TZID=Europe/Berlin:20261110T080000",
        "SUMMARY:Sport (verlegt)",
        "DTSTART;TZID=Europe/Berlin:20261110T100000",
        "DTEND;TZID=Europe/Berlin:20261110T113000",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:outlook",
        "SUMMARY:Elternabend",
        "DTSTART;TZID=\"W. Europe Standard Time\":20261105T190000",
        "DTEND;TZID=\"W. Europe Standard Time\":20261105T210000",
        "STATUS:CONFIRMED",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:utc",
        "SUMMARY:Call",
        "DTSTART:20261106T150000Z",
        "DTEND:20261106T153000Z",
        "TRANSP:TRANSPARENT",
        "END:VEVENT",
        "END:VCALENDAR",
    ).joinToString("\r\n")

    @Test fun calendarName() = assertEquals("Schule", Ics.parse(feed).name)

    @Test fun allDay() {
        val e = Ics.parse(feed).events.first { it.uid == "ferien-1" }
        assertTrue(e.allDay)
        assertEquals(day("2026-10-26"), e.start)
        assertEquals(day("2026-10-31"), e.end)
        assertEquals("UTC", e.timeZone)
    }

    @Test fun recurringWithExceptions() {
        val events = Ics.parse(feed).events.filter { it.uid == "sport" }
        assertEquals(2, events.size)
        val master = events.first { it.recurrenceId == null }
        assertEquals("Sport, Halle 2", master.title)
        assertEquals("Erste Zeile\nzweite Zeile mit einem sehr langen Text, der in der Datei umgebrochen ist", master.description)
        assertEquals(millis("2026-10-20T08:00", "Europe/Berlin"), master.start)
        assertEquals(90 * 60_000L, master.end - master.start)
        assertEquals("FREQ=WEEKLY;BYDAY=TU", master.rrule)
        assertEquals(
            listOf(millis("2026-10-27T08:00", "Europe/Berlin"), millis("2026-11-03T08:00", "Europe/Berlin")),
            master.exdates,
        )
        val moved = events.first { it.recurrenceId != null }
        assertEquals(millis("2026-11-10T08:00", "Europe/Berlin"), moved.recurrenceId)
        assertEquals(millis("2026-11-10T10:00", "Europe/Berlin"), moved.start)
    }

    @Test fun windowsZone() {
        val e = Ics.parse(feed).events.first { it.uid == "outlook" }
        assertEquals("Europe/Berlin", e.timeZone)
        assertEquals(millis("2026-11-05T19:00", "Europe/Berlin"), e.start)
    }

    @Test fun utcAndTransparency() {
        val e = Ics.parse(feed).events.first { it.uid == "utc" }
        assertEquals(millis("2026-11-06T15:00", "UTC"), e.start)
        assertTrue(e.transparent)
        assertNull(e.rrule)
    }

    @Test fun webcalAddresses() {
        assertEquals("https://example.org/a.ics", Subscriptions.normalize("webcal://example.org/a.ics"))
        assertEquals("https://example.org/a.ics", Subscriptions.normalize("example.org/a.ics"))
        assertEquals("http://example.org/a.ics", Subscriptions.normalize("http://example.org/a.ics"))
        assertNull(Subscriptions.normalize("ftp://example.org/a.ics"))
        assertEquals("webcal://x.org/cal.ics", Subscriptions.findUrl("Hier: webcal://x.org/cal.ics danke"))
    }
}
