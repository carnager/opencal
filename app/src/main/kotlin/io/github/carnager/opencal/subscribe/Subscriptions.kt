package io.github.carnager.opencal.subscribe

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.util.Base64
import io.github.carnager.opencal.data.CalendarRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.ZoneId

/** A subscribed iCalendar feed, as kept on its calendar's row. */
data class Subscription(
    val calendarId: Long,
    val name: String,
    val url: String,
    val color: Int,
    val lastSync: Long?,
    val error: String?,
    val reminder: FeedReminder = FeedReminder.DEFAULT,
)

sealed interface SyncResult {
    data class Updated(val events: Int) : SyncResult
    data object Unchanged : SyncResult
    data class Failed(val message: String) : SyncResult
}

/**
 * Calendar subscriptions. Each feed becomes a read-only calendar in the phone's calendar store, in
 * the app's local account; the feed's address and sync state live in that calendar's sync columns,
 * so the calendar is the subscription and deleting it unsubscribes.
 */
class Subscriptions(context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    suspend fun list(): List<Subscription> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.CAL_SYNC1, Calendars.CALENDAR_COLOR,
            Calendars.CAL_SYNC4, Calendars.CAL_SYNC5, Calendars.CAL_SYNC7,
        )
        resolver.query(Calendars.CONTENT_URI, projection, OURS + " AND ${Calendars.CAL_SYNC1} IS NOT NULL", OURS_ARGS, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Subscription(
                        calendarId = c.getLong(0),
                        name = c.getString(1).orEmpty(),
                        url = c.getString(2).orEmpty(),
                        color = c.getInt(3),
                        lastSync = c.getString(4)?.toLongOrNull(),
                        error = c.getString(5)?.ifEmpty { null },
                        reminder = FeedReminder.decode(c.getString(6)),
                    )
                )
            }
        }.orEmpty()
    }

    /** Adds a feed and loads it once; on failure nothing is left behind. */
    suspend fun subscribe(
        rawUrl: String, name: String?, color: Int, reminder: FeedReminder = FeedReminder.DEFAULT,
    ): Result<Pair<Long, Int>> = withContext(Dispatchers.IO) {
        var url = normalize(rawUrl) ?: return@withContext Result.failure(IOException("invalid"))
        val download = runCatching { fetch(url, null, null) }.getOrElse { first ->
            // webcal:// doesn't say whether the server speaks https; some only speak http.
            if (!rawUrl.trim().startsWith("webcal://", true)) return@withContext Result.failure(first)
            val plain = "http://" + url.removePrefix("https://")
            runCatching { fetch(plain, null, null) }.getOrElse { return@withContext Result.failure(first) }
                .also { url = plain }
        }
        val body = (download as? Download.Body) ?: return@withContext Result.failure(IOException("empty"))
        if (!body.text.contains("BEGIN:VCALENDAR", ignoreCase = true)) return@withContext Result.failure(NotACalendar())
        val parsed = runCatching { Ics.parse(body.text) }.getOrElse { return@withContext Result.failure(it) }
        val title = name?.trim()?.ifEmpty { null } ?: parsed.name ?: Uri.parse(url).host ?: url
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, CalendarRepository.LOCAL_ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, url)
            put(Calendars.CALENDAR_DISPLAY_NAME, title)
            put(Calendars.CALENDAR_COLOR, parsed.color ?: color)
            // Read only: the feed is the source, edits would be overwritten by the next sync.
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_READ)
            put(Calendars.OWNER_ACCOUNT, CalendarRepository.LOCAL_ACCOUNT)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
            put(Calendars.CAL_SYNC1, url)
            put(Calendars.CAL_SYNC7, reminder.encode())
        }
        val calendarUri = resolver.insert(asSyncAdapter(Calendars.CONTENT_URI), values)
            ?: return@withContext Result.failure(IOException("calendar"))
        val id = ContentUris.parseId(calendarUri)
        runCatching { write(id, parsed.events, reminder) }.onFailure {
            resolver.delete(asSyncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, id)), null, null)
            return@withContext Result.failure(it)
        }
        saveState(id, body.etag, body.lastModified, hash(body.text), System.currentTimeMillis(), null)
        Result.success(id to parsed.events.size)
    }

    /** Changes which reminders the feed's events get, and rewrites them with it. */
    suspend fun setReminder(calendarId: Long, reminder: FeedReminder): SyncResult = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(Calendars.CAL_SYNC7, reminder.encode())
            // Forget what was loaded, so the next sync writes every event again.
            putNull(Calendars.CAL_SYNC2)
            putNull(Calendars.CAL_SYNC3)
            putNull(Calendars.CAL_SYNC6)
        }
        resolver.update(asSyncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId)), values, null, null)
        sync(calendarId)
    }

    /** Removes the feed's calendar and every event in it. */
    suspend fun unsubscribe(calendarId: Long) = withContext(Dispatchers.IO) {
        resolver.delete(asSyncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId)), null, null)
        Unit
    }

    suspend fun syncAll(): List<SyncResult> = list().map { sync(it.calendarId) }

    suspend fun sync(calendarId: Long): SyncResult = withContext(Dispatchers.IO) {
        val state = readState(calendarId) ?: return@withContext SyncResult.Failed("gone")
        val now = System.currentTimeMillis()
        val result = runCatching {
            when (val d = fetch(state.url, state.etag, state.lastModified)) {
                Download.NotModified -> SyncResult.Unchanged
                is Download.Body -> {
                    val digest = hash(d.text)
                    val result = if (digest == state.hash) SyncResult.Unchanged else {
                        if (!d.text.contains("BEGIN:VCALENDAR", ignoreCase = true)) throw NotACalendar()
                        val parsed = Ics.parse(d.text)
                        write(calendarId, parsed.events, state.reminder)
                        SyncResult.Updated(parsed.events.size)
                    }
                    saveState(calendarId, d.etag, d.lastModified, digest, now, null)
                    result
                }
            }
        }.getOrElse { SyncResult.Failed(it.message ?: it.javaClass.simpleName) }
        when (result) {
            SyncResult.Unchanged -> saveState(calendarId, null, null, null, now, null, onlyTimes = true)
            is SyncResult.Failed -> saveState(calendarId, null, null, null, state.lastSync, result.message, onlyTimes = true)
            is SyncResult.Updated -> {}
        }
        result
    }

    // ----- Writing -----

    /** An event to insert, and the reminders it gets, as minutes before its start. */
    private class Row(val values: ContentValues, val reminders: List<Int>)

    /**
     * Replaces the calendar's events with [events]. Series get their UID as sync id, so changed
     * and left-out occurrences can be stored as exceptions of them: the provider honours those for
     * synced series, unlike EXDATE.
     */
    private fun write(calendarId: Long, events: List<IcsEvent>, reminder: FeedReminder) {
        val rows = ArrayList<Row>()
        val masters = events.filter { it.recurrenceId == null && !it.cancelled }
        val seriesUids = masters.filter { it.rrule != null }.associateBy { it.uid }
        for (e in masters) rows += Row(insertValues(calendarId, e), reminder.minutesFor(e))
        for (e in events) {
            val series = seriesUids[e.uid] ?: continue
            if (e.recurrenceId == null) continue
            val changed = e.takeUnless { it.cancelled }
            rows += Row(exceptionValues(calendarId, series, e.recurrenceId, changed), changed?.let(reminder::minutesFor).orEmpty())
        }
        for (series in seriesUids.values) {
            val changed = events.filter { it.uid == series.uid && it.recurrenceId != null }.mapNotNull { it.recurrenceId }.toSet()
            for (t in series.exdates) if (t !in changed) rows += Row(exceptionValues(calendarId, series, t, null), emptyList())
        }

        resolver.applyBatch(CalendarContract.AUTHORITY, arrayListOf(
            ContentProviderOperation.newDelete(asSyncAdapter(Events.CONTENT_URI))
                .withSelection("${Events.CALENDAR_ID}=?", arrayOf(calendarId.toString())).build(),
        ))
        // The provider caps a batch, so large feeds go in several; an event and its reminders,
        // which point back at it, always share one.
        var batch = ArrayList<ContentProviderOperation>()
        for (row in rows) {
            // -1 means "the calendar's default" to the store, so it is never written as a minute count.
            val minutes = row.reminders.map { if (it == -1) 0 else it }.distinct()
            if (batch.size + 1 + minutes.size > BATCH) {
                resolver.applyBatch(CalendarContract.AUTHORITY, batch)
                batch = ArrayList()
            }
            val index = batch.size
            row.values.put(Events.HAS_ALARM, if (minutes.isEmpty()) 0 else 1)
            batch += ContentProviderOperation.newInsert(asSyncAdapter(Events.CONTENT_URI)).withValues(row.values).build()
            for (m in minutes) {
                batch += ContentProviderOperation.newInsert(asSyncAdapter(CalendarContract.Reminders.CONTENT_URI))
                    .withValue(CalendarContract.Reminders.MINUTES, m)
                    .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                    .withValueBackReference(CalendarContract.Reminders.EVENT_ID, index)
                    .build()
            }
        }
        if (batch.isNotEmpty()) resolver.applyBatch(CalendarContract.AUTHORITY, batch)
    }

    private fun base(calendarId: Long, e: IcsEvent) = ContentValues().apply {
        put(Events.CALENDAR_ID, calendarId)
        put(Events.TITLE, e.title)
        put(Events.EVENT_LOCATION, e.location)
        put(Events.DESCRIPTION, e.description)
        put(Events.DTSTART, e.start)
        put(Events.ALL_DAY, if (e.allDay) 1 else 0)
        put(Events.EVENT_TIMEZONE, e.timeZone)
        put(Events.AVAILABILITY, if (e.transparent) Events.AVAILABILITY_FREE else Events.AVAILABILITY_BUSY)
    }

    private fun insertValues(calendarId: Long, e: IcsEvent) = base(calendarId, e).apply {
        put(Events._SYNC_ID, e.uid)
        if (e.rrule != null) {
            put(Events.RRULE, e.rrule)
            put(Events.DURATION, durationString(e))
        } else {
            put(Events.DTEND, e.end)
        }
    }

    /** A changed occurrence of [series], or a cancelled one when [changed] is null. */
    private fun exceptionValues(calendarId: Long, series: IcsEvent, originalTime: Long, changed: IcsEvent?): ContentValues =
        (if (changed != null) base(calendarId, changed).apply { put(Events.DTEND, changed.end) } else {
            ContentValues().apply {
                put(Events.CALENDAR_ID, calendarId)
                put(Events.TITLE, series.title)
                put(Events.DTSTART, originalTime)
                put(Events.DTEND, originalTime + (series.end - series.start))
                put(Events.ALL_DAY, if (series.allDay) 1 else 0)
                put(Events.EVENT_TIMEZONE, series.timeZone)
                put(Events.STATUS, Events.STATUS_CANCELED)
            }
        }).apply {
            put(Events.ORIGINAL_SYNC_ID, series.uid)
            put(Events.ORIGINAL_INSTANCE_TIME, originalTime)
            put(Events.ORIGINAL_ALL_DAY, if (series.allDay) 1 else 0)
        }

    private fun durationString(e: IcsEvent): String {
        val ms = e.end - e.start
        return if (e.allDay) "P${maxOf(1, ms / 86_400_000L)}D" else "P${ms / 1000}S"
    }

    // ----- State -----

    private data class State(
        val url: String, val etag: String?, val lastModified: String?, val hash: String?,
        val lastSync: Long?, val error: String?, val reminder: FeedReminder,
    )

    private fun readState(calendarId: Long): State? = resolver.query(
        ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId),
        arrayOf(
            Calendars.CAL_SYNC1, Calendars.CAL_SYNC2, Calendars.CAL_SYNC3, Calendars.CAL_SYNC4, Calendars.CAL_SYNC5,
            Calendars.CAL_SYNC6, Calendars.CAL_SYNC7,
        ),
        null, null, null,
    )?.use { c ->
        if (!c.moveToFirst() || c.isNull(0)) null
        else State(
            c.getString(0), c.getString(1), c.getString(2), c.getString(5), c.getString(3)?.toLongOrNull(), c.getString(4),
            FeedReminder.decode(c.getString(6)),
        )
    }

    private fun saveState(
        calendarId: Long, etag: String?, lastModified: String?, hash: String?, lastSync: Long?, error: String?,
        onlyTimes: Boolean = false,
    ) {
        val values = ContentValues().apply {
            if (!onlyTimes) {
                put(Calendars.CAL_SYNC2, etag)
                put(Calendars.CAL_SYNC3, lastModified)
                put(Calendars.CAL_SYNC6, hash)
            }
            put(Calendars.CAL_SYNC4, lastSync?.toString())
            put(Calendars.CAL_SYNC5, error)
        }
        resolver.update(asSyncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId)), values, null, null)
    }

    // ----- Network -----

    private sealed interface Download {
        data object NotModified : Download
        class Body(val text: String, val etag: String?, val lastModified: String?) : Download
    }

    class NotACalendar : IOException("not a calendar")

    private fun fetch(url: String, etag: String?, lastModified: String?): Download {
        var current = url
        // Redirects by hand, since HttpURLConnection won't follow one from http to https.
        repeat(6) {
            val uri = Uri.parse(current)
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "OpenCal (Android)")
                setRequestProperty("Accept", "text/calendar, */*;q=0.5")
                etag?.let { setRequestProperty("If-None-Match", it) }
                lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                // user:password@host in the address becomes basic auth.
                uri.userInfo?.let { setRequestProperty("Authorization", "Basic " + Base64.encodeToString(Uri.decode(it).toByteArray(), Base64.NO_WRAP)) }
            }
            try {
                val code = connection.responseCode
                when {
                    code == HttpURLConnection.HTTP_NOT_MODIFIED -> return Download.NotModified
                    code in 300..399 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("HTTP $code")
                        current = URL(URL(current), location).toString()
                        return@repeat
                    }
                    code !in 200..299 -> throw IOException("HTTP $code")
                }
                // Bounded, so a wrong address can't fill the phone.
                val bytes = connection.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        if (out.size() > MAX_BYTES) throw IOException("too large")
                    }
                    out.toByteArray()
                }
                val declared = Regex("charset=([^;]+)").find(connection.contentType.orEmpty())?.groupValues?.get(1)?.trim()
                val text = runCatching { String(bytes, charset(declared ?: "UTF-8")) }.getOrElse { String(bytes) }
                return Download.Body(text, connection.getHeaderField("ETag"), connection.getHeaderField("Last-Modified"))
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun asSyncAdapter(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, CalendarRepository.LOCAL_ACCOUNT)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    companion object {
        private const val MAX_BYTES = 20 * 1024 * 1024
        private const val BATCH = 400
        private val OURS = "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?"
        private val OURS_ARGS = arrayOf(CalendarRepository.LOCAL_ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL)

        /** webcal://, feeds pasted without a scheme, and the odd space become a fetchable https address. */
        fun normalize(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty()) return null
            s = when {
                s.startsWith("webcals://", true) -> "https://" + s.substring(10)
                s.startsWith("webcal://", true) -> "https://" + s.substring(9)
                s.startsWith("http://", true) || s.startsWith("https://", true) -> s
                s.contains("://") -> return null
                else -> "https://$s"
            }
            s = s.replace(" ", "%20")
            val host = runCatching { java.net.URI(s).host }.getOrNull()
            return if (host.isNullOrEmpty()) null else s
        }

        /** The first web or webcal address in shared text. */
        fun findUrl(text: String): String? =
            Regex("(?i)\\b(?:webcals?|https?)://[^\\s<>\"']+").find(text)?.value
    }
}
