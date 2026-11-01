package io.github.carnager.opencal.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Reads and writes the system calendar store, so everything the phone already syncs (Google,
 * Exchange, CalDAV through DAVx⁵, …) shows up without an account of our own.
 */
class CalendarRepository(context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    /** Emits whenever anything in the calendar store changes, a sync included. */
    fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun calendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.VISIBLE, Calendars.IS_PRIMARY,
            Calendars.OWNER_ACCOUNT,
        )
        resolver.query(Calendars.CONTENT_URI, projection, "${Calendars.SYNC_EVENTS}=1", null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val account = c.getString(2).orEmpty()
                    add(
                        CalendarInfo(
                            id = c.getLong(0),
                            name = c.getString(1) ?: account,
                            accountName = account,
                            accountType = c.getString(3).orEmpty(),
                            color = c.getInt(4),
                            writable = c.getInt(5) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                            visible = c.getInt(6) == 1,
                            isPrimary = c.getInt(7) == 1 || (account.isNotEmpty() && account == c.getString(8)),
                        )
                    )
                }
            }.sortedWith(compareBy({ it.accountName.lowercase() }, { !it.isPrimary }, { it.name.lowercase() }))
        }.orEmpty()
    }

    /**
     * All occurrences touching the days [from] until [until] (exclusive), sorted the way every view
     * lists them: all-day and multi-day first, longest first, then by start.
     */
    suspend fun instances(from: LocalDate, until: LocalDate, hidden: Set<Long>): List<EventInstance> =
        withContext(Dispatchers.IO) {
            val zone = ZoneId.systemDefault()
            // All-day events are stored at UTC midnight, so a day either side catches them in any zone;
            // the exact days are worked out below.
            val begin = from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = until.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val uri = Instances.CONTENT_URI.buildUpon().also {
                ContentUris.appendId(it, begin)
                ContentUris.appendId(it, end)
            }.build()
            val selection = "${Instances.STATUS} IS NULL OR ${Instances.STATUS}!=${Events.STATUS_CANCELED}"
            val result = ArrayList<EventInstance>()
            resolver.query(uri, instanceProjection, selection, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val calendarId = c.getLong(1)
                    if (calendarId in hidden) continue
                    val instance = readInstance(c, zone)
                    if (instance.lastDay < from || instance.firstDay >= until) continue
                    result += instance
                }
            }
            result.sortWith(instanceOrder)
            result
        }

    /** Occurrences whose title, place or description contain [query], soonest first. */
    suspend fun search(query: String, from: LocalDate, until: LocalDate, hidden: Set<Long>): List<EventInstance> =
        withContext(Dispatchers.IO) {
            val zone = ZoneId.systemDefault()
            val uri = Instances.CONTENT_SEARCH_URI.buildUpon().also {
                ContentUris.appendId(it, from.atStartOfDay(zone).toInstant().toEpochMilli())
                ContentUris.appendId(it, until.atStartOfDay(zone).toInstant().toEpochMilli())
                it.appendPath(query)
            }.build()
            resolver.query(uri, instanceProjection, null, null, "${Instances.BEGIN} ASC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        if (c.getLong(1) in hidden) continue
                        if (!c.isNull(11) && c.getInt(11) == Events.STATUS_CANCELED) continue
                        add(readInstance(c, zone))
                    }
                }
            }.orEmpty()
        }

    private val instanceProjection = arrayOf(
        Instances.EVENT_ID, Instances.CALENDAR_ID, Instances.TITLE, Instances.EVENT_LOCATION,
        Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.DISPLAY_COLOR,
        Instances.RRULE, Instances.RDATE, Instances.SELF_ATTENDEE_STATUS, Instances.STATUS,
    )

    private fun readInstance(c: Cursor, zone: ZoneId): EventInstance {
        val begin = c.getLong(4)
        val end = maxOf(c.getLong(5), begin)
        val allDay = c.getInt(6) == 1
        val firstDay: LocalDate
        val lastDay: LocalDate
        var startMinute = 0
        var endMinute = 0
        if (allDay) {
            firstDay = LocalDate.ofEpochDay(Math.floorDiv(begin, DAY_MS))
            val endExclusive = LocalDate.ofEpochDay(Math.floorDiv(end, DAY_MS))
            lastDay = maxOf(firstDay, endExclusive.minusDays(1))
        } else {
            val start = Instant.ofEpochMilli(begin).atZone(zone).toLocalDateTime()
            val stop = Instant.ofEpochMilli(end).atZone(zone).toLocalDateTime()
            firstDay = start.toLocalDate()
            // An event ending at midnight belongs to the day before.
            lastDay = if (end > begin) Instant.ofEpochMilli(end - 1).atZone(zone).toLocalDate() else firstDay
            startMinute = start.hour * 60 + start.minute
            endMinute = if (stop.toLocalDate() > lastDay) 24 * 60 else stop.hour * 60 + stop.minute
        }
        val attendeeStatus = c.getInt(10)
        return EventInstance(
            eventId = c.getLong(0),
            calendarId = c.getLong(1),
            title = c.getString(2)?.takeIf { it.isNotBlank() } ?: "",
            location = c.getString(3).orEmpty(),
            begin = begin,
            end = end,
            allDay = allDay,
            color = c.getInt(7),
            firstDay = firstDay,
            lastDay = lastDay,
            startMinute = startMinute,
            endMinute = endMinute,
            recurring = !c.getString(8).isNullOrEmpty() || !c.getString(9).isNullOrEmpty(),
            declined = attendeeStatus == Attendees.ATTENDEE_STATUS_DECLINED,
            // STATUS_TENTATIVE is 0, so an unset status must not count as one.
            tentative = attendeeStatus == Attendees.ATTENDEE_STATUS_TENTATIVE ||
                (!c.isNull(11) && c.getInt(11) == Events.STATUS_TENTATIVE),
        )
    }

    suspend fun details(eventId: Long): EventDetails? = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            Events._ID, Events.CALENDAR_ID, Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION,
            Events.DTSTART, Events.DTEND, Events.DURATION, Events.ALL_DAY, Events.EVENT_TIMEZONE,
            Events.RRULE, Events.DISPLAY_COLOR, Events.ORGANIZER, Events.AVAILABILITY,
            Events._SYNC_ID,
        )
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, eventId)
        val base = resolver.query(uri, projection, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            EventDetails(
                id = c.getLong(0),
                calendarId = c.getLong(1),
                title = c.getString(2).orEmpty(),
                location = c.getString(3).orEmpty(),
                description = c.getString(4).orEmpty(),
                dtStart = c.getLong(5),
                dtEnd = if (c.isNull(6)) null else c.getLong(6),
                duration = c.getString(7),
                allDay = c.getInt(8) == 1,
                timeZone = c.getString(9),
                rrule = c.getString(10)?.takeIf { it.isNotBlank() },
                color = c.getInt(11),
                reminders = emptyList(),
                organizer = c.getString(12),
                attendees = emptyList(),
                availabilityBusy = c.getInt(13) == Events.AVAILABILITY_BUSY,
                syncId = c.getString(14)?.takeIf { it.isNotEmpty() },
            )
        } ?: return@withContext null
        val reminders = resolver.query(
            Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES), "${Reminders.EVENT_ID}=?",
            arrayOf(eventId.toString()), "${Reminders.MINUTES} ASC",
        )?.use { c -> buildList { while (c.moveToNext()) add(c.getInt(0)) } }.orEmpty()
        val attendees = resolver.query(
            Attendees.CONTENT_URI,
            arrayOf(Attendees.ATTENDEE_NAME, Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_STATUS),
            "${Attendees.EVENT_ID}=?", arrayOf(eventId.toString()), null,
        )?.use { c ->
            buildList { while (c.moveToNext()) add(Attendee(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getInt(2))) }
        }.orEmpty()
        base.copy(reminders = reminders.distinct(), attendees = attendees)
    }

    suspend fun insert(draft: EventDraft): Long? = withContext(Dispatchers.IO) {
        val values = draftValues(draft).apply { put(Events.CALENDAR_ID, draft.calendarId) }
        val uri = resolver.insert(Events.CONTENT_URI, values) ?: return@withContext null
        val id = ContentUris.parseId(uri)
        writeReminders(id, draft.reminders)
        id
    }

    /**
     * Saves [draft] over an event. For a recurring event, [instanceBegin] is the occurrence that was
     * opened: either only it changes, or the whole series moves by as much as that occurrence did.
     */
    suspend fun update(original: EventDetails, instanceBegin: Long, draft: EventDraft, scope: RecurringScope) =
        withContext(Dispatchers.IO) {
            if (original.rrule != null && scope == RecurringScope.ThisOnly) {
                val single = draftValues(draft.copy(rrule = null))
                if (original.syncId != null) {
                    // A proper exception, which the sync adapter sends on as part of the series.
                    single.put(Events.ORIGINAL_INSTANCE_TIME, instanceBegin)
                    val uri = ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, original.id)
                    resolver.insert(uri, single)?.let { writeReminders(ContentUris.parseId(it), draft.reminders) }
                } else {
                    // The provider drops every occurrence of a series that has no sync id once it gets
                    // an exception, so the series is split around the occurrence, which becomes an
                    // event of its own.
                    excludeOccurrence(original, instanceBegin)
                    single.put(Events.CALENDAR_ID, draft.calendarId)
                    resolver.insert(Events.CONTENT_URI, single)?.let { writeReminders(ContentUris.parseId(it), draft.reminders) }
                }
                return@withContext
            }
            val values = draftValues(draft)
            if (original.rrule != null && draft.rrule != null) {
                // Keep the series' own first date and move it by as much as the edited occurrence moved.
                val shift = values.getAsLong(Events.DTSTART) - instanceBegin
                values.put(Events.DTSTART, original.dtStart + shift)
            }
            if (draft.calendarId != original.calendarId) {
                // The store can't move an event between calendars (they may live in different accounts),
                // so it is recreated in the new one.
                values.put(Events.CALENDAR_ID, draft.calendarId)
                val uri = resolver.insert(Events.CONTENT_URI, values) ?: return@withContext
                writeReminders(ContentUris.parseId(uri), draft.reminders)
                resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, original.id), null, null)
                return@withContext
            }
            resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, original.id), values, null, null)
            writeReminders(original.id, draft.reminders)
        }

    suspend fun delete(original: EventDetails, instanceBegin: Long, scope: DeleteScope) = withContext(Dispatchers.IO) {
        val eventUri = ContentUris.withAppendedId(Events.CONTENT_URI, original.id)
        when {
            original.rrule == null || scope == DeleteScope.All -> resolver.delete(eventUri, null, null)
            scope == DeleteScope.ThisOnly && original.syncId != null -> {
                val values = ContentValues().apply {
                    put(Events.ORIGINAL_INSTANCE_TIME, instanceBegin)
                    put(Events.STATUS, Events.STATUS_CANCELED)
                }
                resolver.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, original.id), values)
            }
            // See update(): without a sync id an exception would wipe the series.
            scope == DeleteScope.ThisOnly -> excludeOccurrence(original, instanceBegin)
            else -> endSeriesBefore(original, instanceBegin)
        }
        Unit
    }

    /**
     * Ends the series just before [instanceBegin]. The provider only re-expands a series when an
     * update carries all its timing fields, so they are all written, not just the new RRULE.
     */
    private fun endSeriesBefore(original: EventDetails, instanceBegin: Long) {
        val eventUri = ContentUris.withAppendedId(Events.CONTENT_URI, original.id)
        val rrule = original.rrule ?: return
        if (instanceBegin <= original.dtStart) {
            resolver.delete(eventUri, null, null)
            return
        }
        val values = timingValues(original, Recurrence.endBefore(rrule, instanceBegin, original.allDay))
        resolver.update(eventUri, values, null, null)
    }

    /**
     * Takes the occurrence at [instanceBegin] out of a series without exceptions or EXDATE (both of
     * which the provider mishandles for unsynced events): the series ends before it, and a copy
     * carries on from the next occurrence.
     */
    private fun excludeOccurrence(original: EventDetails, instanceBegin: Long) {
        val rrule = original.rrule ?: return
        // Only a bounded window is expanded: an endless daily series must not fill the store.
        val next = occurrenceTimes(original.id, instanceBegin + 1, instanceBegin + 3 * 366 * DAY_MS).firstOrNull()
        val parts = Recurrence.parse(rrule).toMutableMap()
        // A counted series is short, so counting the occurrences up to this one is cheap.
        val upTo = if (parts["COUNT"] != null) occurrenceTimes(original.id, original.dtStart, instanceBegin + 1).size else 0
        endSeriesBefore(original, instanceBegin)
        if (next == null) return
        parts["COUNT"]?.toIntOrNull()?.let { count ->
            val left = count - upTo
            if (left <= 0) return
            parts["COUNT"] = left.toString()
        }
        val tail = timingValues(original, parts.entries.joinToString(";") { "${it.key}=${it.value}" }).apply {
            put(Events.DTSTART, next)
            put(Events.CALENDAR_ID, original.calendarId)
            put(Events.TITLE, original.title)
            put(Events.EVENT_LOCATION, original.location)
            put(Events.DESCRIPTION, original.description)
            put(Events.AVAILABILITY, if (original.availabilityBusy) Events.AVAILABILITY_BUSY else Events.AVAILABILITY_FREE)
            put(Events.HAS_ALARM, if (original.reminders.isEmpty()) 0 else 1)
        }
        resolver.insert(Events.CONTENT_URI, tail)?.let { writeReminders(ContentUris.parseId(it), original.reminders) }
    }

    private fun timingValues(original: EventDetails, rrule: String) = ContentValues().apply {
        put(Events.DTSTART, original.dtStart)
        put(Events.DURATION, original.duration ?: original.dtEnd?.let { "P${(it - original.dtStart) / 1000}S" } ?: "P3600S")
        putNull(Events.DTEND)
        put(Events.RRULE, rrule)
        put(Events.ALL_DAY, if (original.allDay) 1 else 0)
        put(Events.EVENT_TIMEZONE, original.timeZone ?: if (original.allDay) "UTC" else ZoneId.systemDefault().id)
    }

    /** Begin times of an event's occurrences between [from] and [until], in order. */
    private fun occurrenceTimes(eventId: Long, from: Long, until: Long): List<Long> {
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, until)
        }.build()
        return resolver.query(uri, arrayOf(Instances.BEGIN), "${Instances.EVENT_ID}=?", arrayOf(eventId.toString()), "${Instances.BEGIN} ASC")
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }.orEmpty()
    }

    /** A calendar that lives only on this phone, for people without a synced account. */
    suspend fun createLocalCalendar(name: String, color: Int): Long? = withContext(Dispatchers.IO) {
        val uri = asSyncAdapter(Calendars.CONTENT_URI, LOCAL_ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL)
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, name)
            put(Calendars.CALENDAR_DISPLAY_NAME, name)
            put(Calendars.CALENDAR_COLOR, color)
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
        }
        resolver.insert(uri, values)?.let(ContentUris::parseId)
    }

    /** Deletes one of the app's own local calendars with all its events. */
    suspend fun deleteLocalCalendar(calendarId: Long) = withContext(Dispatchers.IO) {
        val uri = asSyncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId), LOCAL_ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL)
        resolver.delete(uri, null, null)
        Unit
    }

    private fun draftValues(draft: EventDraft): ContentValues = ContentValues().apply {
        val start: Long
        val end: Long
        if (draft.allDay) {
            start = draft.start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            // All-day events end at the midnight after their last day.
            end = maxOf(draft.end.toLocalDate(), draft.start.toLocalDate()).plusDays(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            put(Events.EVENT_TIMEZONE, "UTC")
        } else {
            val zone = ZoneId.systemDefault()
            start = draft.start.atZone(zone).toInstant().toEpochMilli()
            end = maxOf(draft.end.atZone(zone).toInstant().toEpochMilli(), start)
            put(Events.EVENT_TIMEZONE, zone.id)
        }
        put(Events.DTSTART, start)
        put(Events.ALL_DAY, if (draft.allDay) 1 else 0)
        put(Events.TITLE, draft.title)
        put(Events.EVENT_LOCATION, draft.location)
        put(Events.DESCRIPTION, draft.description)
        put(Events.HAS_ALARM, if (draft.reminders.isEmpty()) 0 else 1)
        if (draft.rrule != null) {
            // Recurring events carry a duration instead of an end.
            put(Events.RRULE, draft.rrule)
            put(Events.DURATION, if (draft.allDay) "P${(end - start) / DAY_MS}D" else "P${(end - start) / 1000}S")
            putNull(Events.DTEND)
        } else {
            putNull(Events.RRULE)
            putNull(Events.DURATION)
            put(Events.DTEND, end)
        }
    }

    private fun writeReminders(eventId: Long, minutes: List<Int>) {
        resolver.delete(Reminders.CONTENT_URI, "${Reminders.EVENT_ID}=?", arrayOf(eventId.toString()))
        for (m in minutes.distinct()) {
            resolver.insert(Reminders.CONTENT_URI, ContentValues().apply {
                put(Reminders.EVENT_ID, eventId)
                put(Reminders.MINUTES, m)
                put(Reminders.METHOD, Reminders.METHOD_ALERT)
            })
        }
    }

    private fun asSyncAdapter(uri: Uri, account: String, type: String): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, type)
        .build()

    companion object {
        const val DAY_MS = 86_400_000L
        const val LOCAL_ACCOUNT = "OpenCal"

        val instanceOrder: Comparator<EventInstance> = compareBy<EventInstance>(
            { !(it.allDay || it.multiDay) },
            { it.firstDay },
            { -(it.lastDay.toEpochDay() - it.firstDay.toEpochDay()) },
            { it.begin },
            { -it.end },
            { it.title },
        )
    }
}

enum class DeleteScope { ThisOnly, ThisAndFollowing, All }

/** The few RRULEs the editor offers, and the bits of RRULE handling the app needs. */
object Recurrence {
    enum class Simple(val rule: String?) {
        None(null), Daily("FREQ=DAILY"), Weekdays("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"),
        Weekly("FREQ=WEEKLY"), Biweekly("FREQ=WEEKLY;INTERVAL=2"), Monthly("FREQ=MONTHLY"), Yearly("FREQ=YEARLY"),
    }

    /** The editor's choice for [rrule], or null when it is something the editor can't show. */
    fun simple(rrule: String?): Simple? {
        if (rrule == null) return Simple.None
        val parts = parse(rrule)
        val base = parts.filterKeys { it != "WKST" && it != "UNTIL" && it != "COUNT" }
        // A weekly rule naming just the event's own weekday is what other apps write for "weekly".
        val normalized = if (base["FREQ"] == "WEEKLY" && base["BYDAY"]?.contains(',') == false) base - "BYDAY" else base
        return Simple.entries.firstOrNull { it.rule != null && parse(it.rule) == normalized }
    }

    fun parse(rrule: String): Map<String, String> = rrule.removePrefix("RRULE:").split(';')
        .mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].uppercase() to it[1] } }
        .toMap()

    /** [rrule] cut so its last occurrence is the one before [instanceBegin]. */
    fun endBefore(rrule: String, instanceBegin: Long, allDay: Boolean): String {
        val parts = parse(rrule).toMutableMap()
        parts.remove("COUNT")
        val until = Instant.ofEpochMilli(instanceBegin - 1000).atZone(ZoneOffset.UTC)
        parts["UNTIL"] = if (allDay) {
            until.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE)
        } else {
            until.format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"))
        }
        return parts.entries.joinToString(";") { "${it.key}=${it.value}" }
    }
}
