package io.github.carnager.opencal.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import io.github.carnager.opencal.R
import io.github.carnager.opencal.data.Prefill
import io.github.carnager.opencal.subscribe.Ics
import io.github.carnager.opencal.subscribe.IcsEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.carnager.opencal.data.CalendarInfo
import io.github.carnager.opencal.data.CalendarRepository
import io.github.carnager.opencal.data.DeleteScope
import io.github.carnager.opencal.data.EventDetails
import io.github.carnager.opencal.data.EventDraft
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.RecurringScope
import io.github.carnager.opencal.data.Settings
import io.github.carnager.opencal.data.SettingsStore
import io.github.carnager.opencal.data.ViewMode
import io.github.carnager.opencal.data.weekStart
import io.github.carnager.opencal.widget.Widgets
import io.github.carnager.opencal.subscribe.FeedReminder
import io.github.carnager.opencal.subscribe.Subscription
import io.github.carnager.opencal.subscribe.SubscriptionSyncJob
import io.github.carnager.opencal.subscribe.Subscriptions
import io.github.carnager.opencal.subscribe.SyncResult
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate

/** A week's events, one list per day, in display order. */
typealias WeekEvents = List<List<EventInstance>>

class CalendarViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = CalendarRepository(app)
    private val store = SettingsStore(app)

    val settings: StateFlow<Settings> = store.settings

    private val _calendars = MutableStateFlow<List<CalendarInfo>>(emptyList())
    val calendars: StateFlow<List<CalendarInfo>> = _calendars.asStateFlow()

    var hasPermission by mutableStateOf(checkPermission())
        private set

    /** The day every view centres on; moving in one view moves the others with it. */
    var selectedDate by mutableStateOf(LocalDate.now())

    var viewMode by mutableStateOf(store.settings.value.lastView)
        private set

    /** Today, kept current across midnight by [refreshToday]. */
    var today by mutableStateOf(LocalDate.now())
        private set

    /**
     * Loaded weeks by their first day. Pages read only their own weeks, and entries are replaced
     * whole, so an update redraws just the pages whose data changed.
     */
    val weeks = mutableStateMapOf<LocalDate, WeekEvents>()
    private val inFlight = HashSet<LocalDate>()
    /** Most recently asked-for weeks, newest last; these are reloaded when the store changes. */
    private val recent = LinkedHashSet<LocalDate>()
    private var generation = 0
    private var reloadJob: Job? = null


    private var started = false

    private fun start() {
        if (started) return
        started = true
        loadCalendars()
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            repo.changes().debounce(250).collect {
                loadCalendars()
                reloadAll()
                Widgets.updateAllAsync(getApplication())
            }
        }
        viewModelScope.launch {
            // Hidden calendars and the first day of the week change what every page shows.
            settings.map { it.hiddenCalendars to it.firstDayOfWeek }.distinctUntilChanged().drop(1).collect { (_, _) ->
                weeks.clear()
                inFlight.clear()
                recent.clear()
                generation++
            }
        }
        viewModelScope.launch {
            // Widgets draw from the same settings.
            settings.map { listOf(it.hiddenCalendars, it.firstDayOfWeek, it.weekLayout, it.weekNumbers) }
                .distinctUntilChanged().drop(1).collect { Widgets.updateAllAsync(getApplication()) }
        }
        Widgets.updateAllAsync(getApplication())
        refreshStale()
    }

    fun onPermissionResult() {
        hasPermission = checkPermission()
        if (hasPermission) start()
    }

    fun refreshToday() {
        val now = LocalDate.now()
        if (now != today) today = now
    }

    fun onResume() {
        refreshToday()
        val had = hasPermission
        hasPermission = checkPermission()
        if (hasPermission && !had) start()
    }

    fun setView(mode: ViewMode) {
        viewMode = mode
        if (mode != ViewMode.Day) store.update { it.copy(lastView = mode) }
    }

    /** Runs [block] beyond the screen that started it, e.g. a delete after its sheet has closed. */
    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    fun updateSettings(change: (Settings) -> Settings) = store.update(change)

    fun weekStartOf(date: LocalDate): LocalDate = date.weekStart(settings.value.firstDayOfWeek)

    /**
     * Makes sure [count] weeks from [firstWeek] are loaded, together with a couple either side so
     * the next swipe finds its page already filled.
     */
    fun ensureWeeks(firstWeek: LocalDate, count: Int = 1) {
        if (!hasPermission) return
        for (i in 0 until count) touch(firstWeek.plusWeeks(i.toLong()))
        val wanted = (-2 until count + 2).map { firstWeek.plusWeeks(it.toLong()) }
        val missing = wanted.filter { it !in weeks && it !in inFlight }
        if (missing.isEmpty()) return
        load(missing.first(), missing.last().plusWeeks(1))
    }

    private fun touch(week: LocalDate) {
        recent.remove(week)
        recent.add(week)
        while (recent.size > MAX_RECENT) {
            val oldest = recent.first()
            recent.remove(oldest)
        }
    }

    private fun load(from: LocalDate, until: LocalDate, gen: Int = generation) {
        var w = from
        val keys = ArrayList<LocalDate>()
        while (w < until) { keys += w; w = w.plusWeeks(1) }
        inFlight += keys
        val hidden = settings.value.hiddenCalendars
        viewModelScope.launch {
            val list = runCatching { repo.instances(from, until, hidden) }.getOrDefault(emptyList())
            if (gen != generation) return@launch
            val byWeek = distribute(list, from, keys.size)
            inFlight -= keys.toSet()
            for ((i, key) in keys.withIndex()) {
                val next = byWeek[i]
                if (weeks[key] != next) weeks[key] = next
            }
            // Keep memory bounded: drop weeks nobody has looked at lately.
            if (weeks.size > MAX_RECENT * 2) {
                weeks.keys.filter { it !in recent && it !in keys }.forEach { weeks.remove(it) }
            }
        }
    }

    private fun distribute(list: List<EventInstance>, from: LocalDate, weekCount: Int): List<WeekEvents> {
        val days = Array(weekCount * 7) { ArrayList<EventInstance>() }
        val first = from.toEpochDay()
        val last = first + days.size - 1
        for (e in list) {
            val a = maxOf(e.firstDay.toEpochDay(), first)
            val b = minOf(e.lastDay.toEpochDay(), last)
            for (d in a..b) days[(d - first).toInt()] += e
        }
        return List(weekCount) { w -> List(7) { d -> days[w * 7 + d] } }
    }

    /** Reloads every recently seen week after the store changed, keeping the old data on screen meanwhile. */
    private fun reloadAll() {
        reloadJob?.cancel()
        generation++
        inFlight.clear()
        val keep = recent.toSortedSet()
        weeks.keys.filter { it !in keep }.forEach { weeks.remove(it) }
        if (keep.isEmpty()) return
        // Load contiguous runs together, one query each.
        var runStart = keep.first()
        var prev = runStart
        for (w in keep.drop(1)) {
            if (w != prev.plusWeeks(1)) {
                load(runStart, prev.plusWeeks(1))
                runStart = w
            }
            prev = w
        }
        load(runStart, prev.plusWeeks(1))
    }

    fun loadCalendars() {
        viewModelScope.launch { _calendars.value = runCatching { repo.calendars() }.getOrDefault(emptyList()) }
        loadSubscriptions()
    }

    // ----- Subscriptions -----

    private val subs = Subscriptions(app)
    private val _subscriptions = MutableStateFlow<List<Subscription>>(emptyList())
    val subscriptions: StateFlow<List<Subscription>> = _subscriptions.asStateFlow()

    /** An address to offer for subscribing, from a link, a share or a scan; "" opens an empty form. */
    var pendingSubscribe by mutableStateOf<String?>(null)

    private fun loadSubscriptions() {
        viewModelScope.launch {
            val list = runCatching { subs.list() }.getOrDefault(emptyList())
            _subscriptions.value = list
            SubscriptionSyncJob.schedule(getApplication(), list.isNotEmpty())
        }
    }

    suspend fun subscribe(url: String, name: String?): Result<Pair<Long, Int>> {
        // The first colour no other subscription has yet.
        val used = _subscriptions.value.map { it.color }.toSet()
        val color = SUBSCRIPTION_COLORS.firstOrNull { it !in used }
            ?: SUBSCRIPTION_COLORS[_subscriptions.value.size % SUBSCRIPTION_COLORS.size]
        return subs.subscribe(url, name, color).also { loadCalendars() }
    }

    suspend fun setFeedReminder(calendarId: Long, reminder: FeedReminder): SyncResult =
        subs.setReminder(calendarId, reminder).also { loadSubscriptions() }

    suspend fun refreshSubscription(calendarId: Long): SyncResult = subs.sync(calendarId).also { loadSubscriptions() }

    suspend fun unsubscribe(calendarId: Long) {
        runCatching { subs.unsubscribe(calendarId) }
        updateSettings { it.copy(hiddenCalendars = it.hiddenCalendars - calendarId) }
        loadCalendars()
    }

    suspend fun deleteLocalCalendar(calendarId: Long) {
        runCatching { repo.deleteLocalCalendar(calendarId) }
        updateSettings { it.copy(hiddenCalendars = it.hiddenCalendars - calendarId) }
        loadCalendars()
    }

    /** Feeds not refreshed for a while are refreshed when the app opens, not only by the periodic job. */
    private fun refreshStale() {
        viewModelScope.launch {
            val stale = runCatching { subs.list() }.getOrDefault(emptyList())
                .filter { (it.lastSync ?: 0) < System.currentTimeMillis() - STALE_MS }
            for (s in stale) runCatching { subs.sync(s.calendarId) }
            if (stale.isNotEmpty()) loadSubscriptions()
        }
    }

    /** An occurrence to open in its sheet, e.g. from a reminder; MainScreen shows it and clears it. */
    var pendingOpen by mutableStateOf<EventInstance?>(null)

    /** A day to start a new event on, e.g. from a widget's +. */
    var pendingNew by mutableStateOf<LocalDate?>(null)

    /** A new event with its details filled in, from another app or an .ics file; MainScreen opens the editor. */
    var pendingPrefill by mutableStateOf<Prefill?>(null)

    /** Several events from an .ics file, waiting for the user to pick a calendar. */
    var pendingImport by mutableStateOf<List<IcsEvent>?>(null)

    /**
     * An .ics file someone opened or shared: one event goes to the editor to be checked and
     * saved, several are offered for import. Changed occurrences of a series and cancelled
     * events are left out, since they only make sense next to the calendar they came from.
     */
    fun openIcs(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val events = runCatching {
                withContext(Dispatchers.IO) {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                    Ics.parse(text).events.filter { !it.cancelled && it.recurrenceId == null }
                }
            }.getOrNull()
            when {
                events == null -> toast(ctx.getString(R.string.import_unreadable))
                events.isEmpty() -> toast(ctx.getString(R.string.import_empty))
                events.size == 1 -> pendingPrefill = Prefill.fromIcs(events.single())
                else -> pendingImport = events
            }
        }
    }

    /** Adds [events] to [calendarId] as they are; returns how many were added. */
    suspend fun importEvents(events: List<IcsEvent>, calendarId: Long): Int {
        var added = 0
        for (e in events) {
            val p = Prefill.fromIcs(e)
            val draft = EventDraft(
                calendarId = calendarId,
                title = p.title,
                location = p.location,
                description = p.description,
                allDay = p.allDay,
                start = p.start,
                end = p.end ?: p.start,
                rrule = p.rrule,
                reminders = p.reminders.orEmpty(),
            )
            if (runCatching { repo.insert(draft) }.getOrNull() != null) added++
        }
        events.minOfOrNull { it.start }?.let { first ->
            selectedDate = Prefill.fromIcs(events.first { it.start == first }).start.toLocalDate()
        }
        return added
    }

    fun toast(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_SHORT).show()

    /**
     * An event another app asked to show. Without the occurrence's start, its first one, unless
     * it repeats: then the next one from today, so a birthday doesn't open in its first year.
     */
    fun openEvent(eventId: Long, begin: Long?) {
        if (!hasPermission) return
        if (begin != null && begin > 0) return open(eventId, begin)
        viewModelScope.launch {
            val d = details(eventId) ?: return@launch
            if (d.rrule == null) return@launch open(eventId, d.dtStart)
            val next = runCatching { repo.instances(today, today.plusYears(2), emptySet()) }.getOrDefault(emptyList())
                .filter { it.eventId == eventId }.minByOrNull { it.begin }
            open(eventId, next?.begin ?: d.dtStart)
        }
    }

    fun open(eventId: Long, begin: Long) {
        if (!hasPermission) return
        viewModelScope.launch {
            val day = java.time.Instant.ofEpochMilli(begin).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            val found = runCatching { repo.instances(day.minusDays(1), day.plusDays(2), emptySet()) }.getOrDefault(emptyList())
                .firstOrNull { it.eventId == eventId && it.begin == begin }
                ?: return@launch
            selectedDate = found.firstDay
            pendingOpen = found
        }
    }

    suspend fun details(eventId: Long): EventDetails? = runCatching { repo.details(eventId) }.getOrNull()

    suspend fun search(query: String): List<EventInstance> {
        val from = today.minusYears(2)
        val until = today.plusYears(3)
        val hidden = settings.value.hiddenCalendars
        return runCatching { repo.search(query, from, until, hidden) }.getOrDefault(emptyList())
    }

    suspend fun save(original: EventDetails?, instanceBegin: Long, draft: EventDraft, scope: RecurringScope): Boolean =
        runCatching {
            if (original == null) repo.insert(draft) != null
            else { repo.update(original, instanceBegin, draft, scope); true }
        }.getOrDefault(false).also {
            store.update { s -> s.copy(defaultCalendar = draft.calendarId) }
        }

    suspend fun delete(original: EventDetails, instanceBegin: Long, scope: DeleteScope): Boolean =
        runCatching { repo.delete(original, instanceBegin, scope); true }.getOrDefault(false)

    suspend fun createLocalCalendar(name: String, color: Int): Long? =
        runCatching { repo.createLocalCalendar(name, color) }.getOrNull().also { loadCalendars() }

    private fun checkPermission(): Boolean {
        val ctx = getApplication<Application>()
        return listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR).all {
            ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    // Last, so every property above is set before loading starts.
    init {
        if (hasPermission) start()
    }

    private companion object {
        const val STALE_MS = 3 * 60 * 60 * 1000L
        val SUBSCRIPTION_COLORS = intArrayOf(
            0xFF2E7D32.toInt(), 0xFF8E24AA.toInt(), 0xFFD81B60.toInt(), 0xFF00838F.toInt(),
            0xFFEF6C00.toInt(), 0xFF5D4037.toInt(), 0xFF3949AB.toInt(),
        )

        // Enough for a long agenda scroll; a week is a few small lists.
        const val MAX_RECENT = 160
    }
}
