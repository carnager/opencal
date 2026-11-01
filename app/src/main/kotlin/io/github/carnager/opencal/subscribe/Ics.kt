package io.github.carnager.opencal.subscribe

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One VEVENT, with its times already turned into what the calendar store wants. */
data class IcsEvent(
    val uid: String,
    val title: String,
    val location: String,
    val description: String,
    val allDay: Boolean,
    /** Start in epoch millis; all-day events start at UTC midnight, as the store keeps them. */
    val start: Long,
    val end: Long,
    val timeZone: String,
    val rrule: String?,
    /** Occurrences the series leaves out, as the epoch millis they would have started at. */
    val exdates: List<Long>,
    /** For a changed occurrence of a series: the start it replaces. */
    val recurrenceId: Long?,
    val cancelled: Boolean,
    val transparent: Boolean,
    /** The event's own alarms (VALARM), as minutes before its start; negative ones come after it. */
    val alarms: List<Int> = emptyList(),
)

data class IcsCalendar(val name: String?, val color: Int?, val events: List<IcsEvent>)

/**
 * A small iCalendar (RFC 5545) reader: enough for the feeds people subscribe to (holidays, sports,
 * school terms, shared work calendars), and forgiving where those feeds aren't quite to spec.
 */
object Ics {
    fun parse(text: String): IcsCalendar {
        val lines = unfold(text)
        var calName: String? = null
        var calColor: Int? = null
        var defaultZone: ZoneId = ZoneId.systemDefault()
        val events = ArrayList<IcsEvent>()
        // Only properties directly inside a VEVENT count; alarms and time zones nest their own.
        val stack = ArrayList<String>()
        var props: MutableList<Prop>? = null
        var triggers: MutableList<Prop>? = null
        for (line in lines) {
            val p = parseLine(line) ?: continue
            when (p.name) {
                "BEGIN" -> {
                    stack += p.value.uppercase()
                    if (p.value.equals("VEVENT", true)) { props = ArrayList(); triggers = ArrayList() }
                }
                "END" -> {
                    if (p.value.equals("VEVENT", true)) {
                        props?.let { runCatching { toEvent(it, triggers.orEmpty(), defaultZone) }.getOrNull()?.let(events::add) }
                        props = null
                        triggers = null
                    }
                    if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                }
                else -> when {
                    stack.lastOrNull() == "VEVENT" -> props?.add(p)
                    // An alarm inside an event; only its trigger matters here.
                    stack.lastOrNull() == "VALARM" && p.name == "TRIGGER" -> triggers?.add(p)
                    stack.lastOrNull() == "VCALENDAR" -> when (p.name) {
                        "X-WR-CALNAME", "NAME" -> calName = unescape(p.value).trim().ifEmpty { null }
                        "X-WR-TIMEZONE" -> zoneOf(p.value)?.let { defaultZone = it }
                        "X-APPLE-CALENDAR-COLOR", "COLOR" -> calColor = colorOf(p.value)
                    }
                }
            }
        }
        return IcsCalendar(calName, calColor, events)
    }

    private data class Prop(val name: String, val params: Map<String, String>, val value: String)

    private fun unfold(text: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        for (raw in text.split('\n')) {
            val line = raw.removeSuffix("\r")
            if (line.startsWith(" ") || line.startsWith("\t")) {
                current.append(line, 1, line.length)
            } else {
                if (current.isNotEmpty()) out += current.toString()
                current.setLength(0)
                current.append(line)
            }
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    /** NAME;PARAM=VALUE;PARAM="quoted:value":VALUE — the first colon outside quotes ends the name. */
    private fun parseLine(line: String): Prop? {
        var quoted = false
        var colon = -1
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '"') quoted = !quoted
            else if (ch == ':' && !quoted) { colon = i; break }
        }
        if (colon <= 0) return null
        val head = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val parts = head.split(';')
        val params = HashMap<String, String>()
        for (part in parts.drop(1)) {
            val eq = part.indexOf('=')
            if (eq > 0) params[part.substring(0, eq).uppercase()] = part.substring(eq + 1).trim('"')
        }
        return Prop(parts[0].uppercase(), params, value)
    }

    private fun unescape(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (val next = s[i + 1]) {
                    'n', 'N' -> out.append('\n')
                    else -> out.append(next)
                }
                i += 2
            } else {
                out.append(ch); i++
            }
        }
        return out.toString()
    }

    private fun toEvent(props: List<Prop>, triggers: List<Prop>, defaultZone: ZoneId): IcsEvent? {
        fun one(name: String) = props.firstOrNull { it.name == name }
        val startProp = one("DTSTART") ?: return null
        val start = timeOf(startProp, defaultZone) ?: return null
        val endProp = one("DTEND")
        val end = endProp?.let { timeOf(it, defaultZone) }
        val duration = one("DURATION")?.value?.let(::durationOf)
        val endMillis = when {
            end != null -> end.millis
            duration != null -> start.millis + duration.toMillis()
            start.allDay -> start.millis + DAY
            else -> start.millis
        }
        val exdates = props.filter { it.name == "EXDATE" }.flatMap { p ->
            p.value.split(',').mapNotNull { v -> timeOf(p.copy(value = v.trim()), defaultZone)?.millis }
        }
        val recurrenceId = one("RECURRENCE-ID")?.let { timeOf(it, defaultZone)?.millis }
        val uid = one("UID")?.value?.trim()?.ifEmpty { null }
            ?: "${start.millis}-${one("SUMMARY")?.value.orEmpty().hashCode()}"
        return IcsEvent(
            uid = uid,
            title = one("SUMMARY")?.value?.let(::unescape)?.trim().orEmpty(),
            location = one("LOCATION")?.value?.let(::unescape)?.trim().orEmpty(),
            description = one("DESCRIPTION")?.value?.let(::unescape)?.trim().orEmpty(),
            allDay = start.allDay,
            start = start.millis,
            end = maxOf(endMillis, start.millis),
            timeZone = if (start.allDay) "UTC" else start.zone.id,
            rrule = one("RRULE")?.value?.trim()?.removePrefix("RRULE:")?.ifEmpty { null },
            exdates = exdates,
            recurrenceId = recurrenceId,
            cancelled = one("STATUS")?.value.equals("CANCELLED", true),
            transparent = one("TRANSP")?.value.equals("TRANSPARENT", true),
            alarms = triggers.mapNotNull { alarmMinutes(it, start.millis, maxOf(endMillis, start.millis), defaultZone) }.distinct(),
        )
    }

    /** A TRIGGER as minutes before the start: relative to the start (the default) or the end, or absolute. */
    private fun alarmMinutes(p: Prop, start: Long, end: Long, defaultZone: ZoneId): Int? {
        val at = if (p.params["VALUE"].equals("DATE-TIME", true)) {
            timeOf(p, defaultZone)?.millis ?: return null
        } else {
            val offset = durationOf(p.value) ?: return null
            (if (p.params["RELATED"].equals("END", true)) end else start) + offset.toMillis()
        }
        return ((start - at) / 60_000L).toInt()
    }

    private class Time(val millis: Long, val allDay: Boolean, val zone: ZoneId)

    private val DATE = DateTimeFormatter.BASIC_ISO_DATE
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    private fun timeOf(p: Prop, defaultZone: ZoneId): Time? {
        val v = p.value.trim()
        if (p.params["VALUE"].equals("DATE", true) || (v.length == 8 && v.all(Char::isDigit))) {
            val d = runCatching { LocalDate.parse(v.take(8), DATE) }.getOrNull() ?: return null
            return Time(d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true, ZoneOffset.UTC)
        }
        val utc = v.endsWith("Z", true)
        val local = runCatching { LocalDateTime.parse(v.removeSuffix("Z").removeSuffix("z").take(15), DATE_TIME) }.getOrNull()
            ?: return null
        val zone: ZoneId = when {
            utc -> ZoneOffset.UTC
            p.params["TZID"] != null -> zoneOf(p.params.getValue("TZID")) ?: defaultZone
            else -> defaultZone
        }
        return Time(local.atZone(zone).toInstant().toEpochMilli(), false, zone)
    }

    /** Olson names as they are, Outlook's Windows names for the common zones, and "/mozilla.org/…" prefixes stripped. */
    private fun zoneOf(raw: String): ZoneId? {
        val name = raw.trim().trim('"').substringAfter("/mozilla.org/20050126_1/").substringAfter("/softwarestudio.org/Olson_20011030_5/")
        runCatching { return ZoneId.of(name) }
        WINDOWS_ZONES[name]?.let { return ZoneId.of(it) }
        WINDOWS_ZONES.entries.firstOrNull { it.key != "UTC" && name.contains(it.key, true) }?.let { return ZoneId.of(it.value) }
        // Long forms such as "(UTC+01:00) Amsterdam, Berlin, Bern, Rome": first by the cities, then,
        // losing daylight saving, by the offset.
        CITY_ZONES.entries.firstOrNull { name.contains(it.key, true) }?.let { return ZoneId.of(it.value) }
        Regex("UTC([+-]\\d{2}):?(\\d{2})").find(name)?.let { m ->
            return runCatching { ZoneOffset.of(m.groupValues[1] + ":" + m.groupValues[2]) }.getOrNull()
        }
        return null
    }

    private val CITY_ZONES = mapOf(
        "Berlin" to "Europe/Berlin", "Vienna" to "Europe/Vienna", "Paris" to "Europe/Paris",
        "Brussels" to "Europe/Brussels", "Prague" to "Europe/Prague", "Warsaw" to "Europe/Warsaw",
        "London" to "Europe/London", "Dublin" to "Europe/Dublin", "Helsinki" to "Europe/Helsinki",
        "Athens" to "Europe/Athens", "Moscow" to "Europe/Moscow", "Istanbul" to "Europe/Istanbul",
        "Eastern Time" to "America/New_York", "Central Time" to "America/Chicago",
        "Mountain Time" to "America/Denver", "Pacific Time" to "America/Los_Angeles",
        "Tokyo" to "Asia/Tokyo", "Beijing" to "Asia/Shanghai", "Sydney" to "Australia/Sydney",
    )

    private fun durationOf(raw: String): Duration? {
        val s = raw.trim()
        val negative = s.startsWith("-")
        val body = s.removePrefix("-").removePrefix("+")
        // java.time knows days but not weeks.
        val weeks = Regex("^P(\\d+)W$").find(body)?.groupValues?.get(1)?.toLongOrNull()
        val d = if (weeks != null) Duration.ofDays(weeks * 7) else runCatching { Duration.parse(body) }.getOrNull() ?: return null
        return if (negative) d.negated() else d
    }

    private fun colorOf(raw: String): Int? {
        val hex = raw.trim().removePrefix("#")
        return when (hex.length) {
            6 -> hex.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
            8 -> hex.take(6).toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
            else -> null
        }
    }

    private const val DAY = 86_400_000L

    private val WINDOWS_ZONES = mapOf(
        "W. Europe Standard Time" to "Europe/Berlin",
        "Central Europe Standard Time" to "Europe/Budapest",
        "Romance Standard Time" to "Europe/Paris",
        "Central European Standard Time" to "Europe/Warsaw",
        "GMT Standard Time" to "Europe/London",
        "Greenwich Standard Time" to "Atlantic/Reykjavik",
        "E. Europe Standard Time" to "Europe/Chisinau",
        "FLE Standard Time" to "Europe/Kiev",
        "GTB Standard Time" to "Europe/Bucharest",
        "Russian Standard Time" to "Europe/Moscow",
        "Turkey Standard Time" to "Europe/Istanbul",
        "Eastern Standard Time" to "America/New_York",
        "Central Standard Time" to "America/Chicago",
        "Mountain Standard Time" to "America/Denver",
        "US Mountain Standard Time" to "America/Phoenix",
        "Pacific Standard Time" to "America/Los_Angeles",
        "Alaskan Standard Time" to "America/Anchorage",
        "Hawaiian Standard Time" to "Pacific/Honolulu",
        "Atlantic Standard Time" to "America/Halifax",
        "E. South America Standard Time" to "America/Sao_Paulo",
        "India Standard Time" to "Asia/Kolkata",
        "China Standard Time" to "Asia/Shanghai",
        "Tokyo Standard Time" to "Asia/Tokyo",
        "Korea Standard Time" to "Asia/Seoul",
        "Singapore Standard Time" to "Asia/Singapore",
        "AUS Eastern Standard Time" to "Australia/Sydney",
        "New Zealand Standard Time" to "Pacific/Auckland",
        "Arabian Standard Time" to "Asia/Dubai",
        "Israel Standard Time" to "Asia/Jerusalem",
        "South Africa Standard Time" to "Africa/Johannesburg",
        "UTC" to "UTC",
        "Coordinated Universal Time" to "UTC",
    )
}
