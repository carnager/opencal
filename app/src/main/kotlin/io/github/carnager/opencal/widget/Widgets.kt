package io.github.carnager.opencal.widget

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.CalendarContract
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.widget.RemoteViews
import io.github.carnager.opencal.MainActivity
import io.github.carnager.opencal.R
import io.github.carnager.opencal.data.CalendarRepository
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.SettingsStore
import io.github.carnager.opencal.data.WeekLayout
import io.github.carnager.opencal.data.weekNumber
import io.github.carnager.opencal.data.weekStart
import io.github.carnager.opencal.ui.event.relativeDay
import kotlinx.coroutines.runBlocking
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.math.max

/** The week as tiles on the home screen, with ‹ › to leaf through weeks and + for a new event. */
class WeekWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateAsync(context, this)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Widgets.updateAsync(context, this)

    override fun onEnabled(context: Context) = Widgets.scheduleRefresh(context)

    override fun onDeleted(context: Context, ids: IntArray) {
        val prefs = Widgets.prefs(context).edit()
        ids.forEach { prefs.remove("offset$it") }
        prefs.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Widgets.ACTION_SHIFT -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                val delta = intent.getIntExtra(Widgets.EXTRA_DELTA, 0)
                val prefs = Widgets.prefs(context)
                val offset = if (delta == 0) 0 else prefs.getInt("offset$id", 0) + delta
                prefs.edit().putInt("offset$id", offset).apply()
                Widgets.updateAsync(context, this)
            }
            Widgets.ACTION_REFRESH -> {
                Widgets.updateAsync(context, this)
                Widgets.scheduleRefresh(context)
            }
            else -> super.onReceive(context, intent)
        }
    }
}

/** What's coming up, day by day. */
class AgendaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateAsync(context, this)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Widgets.updateAsync(context, this)

    override fun onEnabled(context: Context) = Widgets.scheduleRefresh(context)
}

/** Runs whenever anything in the calendar store changes, so widgets follow syncs and edits. */
class WidgetRefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "widgets") {
            Widgets.updateAll(applicationContext)
            Widgets.scheduleRefresh(applicationContext)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

object Widgets {
    const val ACTION_SHIFT = "io.github.carnager.opencal.widget.SHIFT"
    const val ACTION_REFRESH = "io.github.carnager.opencal.widget.REFRESH"
    const val EXTRA_DELTA = "delta"
    const val EXTRA_OPEN_DAY = "open_day"
    const val EXTRA_OPEN_AGENDA = "open_agenda"
    const val EXTRA_NEW_EVENT = "new_event"
    private const val JOB_ID = 4711

    fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** Redraws every widget, off the main thread; for use from the app when something changed. */
    fun updateAllAsync(context: Context) {
        val app = context.applicationContext
        thread(name = "widgets") { updateAll(app) }
    }

    fun updateAsync(context: Context, receiver: android.content.BroadcastReceiver) {
        val app = context.applicationContext
        val pending = receiver.goAsync()
        thread(name = "widgets") {
            try { updateAll(app) } finally { pending.finish() }
        }
    }

    @Synchronized
    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val week = manager.getAppWidgetIds(ComponentName(context, WeekWidget::class.java))
        val agenda = manager.getAppWidgetIds(ComponentName(context, AgendaWidget::class.java))
        if (week.isEmpty() && agenda.isEmpty()) return
        val allowed = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        for (id in week) manager.updateAppWidget(id, if (allowed) weekViews(context, manager, id) else noPermission(context, R.layout.widget_week))
        for (id in agenda) manager.updateAppWidget(id, if (allowed) agendaViews(context, manager, id) else noPermission(context, R.layout.widget_agenda))
    }

    /** Follows the calendar store, and wakes at midnight so "today" moves on. */
    fun scheduleRefresh(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, WidgetRefreshJob::class.java))
            .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
            .setTriggerContentUpdateDelay(1_000)
            .setTriggerContentMaxDelay(10_000)
            .build()
        runCatching { scheduler.schedule(job) }

        val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5_000
        val refresh = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, WeekWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, midnight, refresh)
    }

    private fun noPermission(context: Context, layout: Int) = RemoteViews(context.packageName, layout).apply {
        val text = context.getString(R.string.widget_no_permission)
        if (layout == R.layout.widget_agenda) setTextViewText(R.id.body, text) else setTextViewText(R.id.body0, text)
        setOnClickPendingIntent(R.id.root, openApp(context, 0, Intent()))
    }

    // ----- Week -----

    private fun weekViews(context: Context, manager: AppWidgetManager, id: Int): RemoteViews {
        val settings = SettingsStore(context).settings.value
        val first = settings.firstDayOfWeek
        val today = LocalDate.now()
        val offset = prefs(context).getInt("offset$id", 0)
        val week = today.weekStart(first).plusWeeks(offset.toLong())
        val events = runBlocking {
            runCatching { CalendarRepository(context).instances(week, week.plusDays(7), settings.hiddenCalendars) }.getOrDefault(emptyList())
        }
        val days = List(7) { d -> week.plusDays(d.toLong()) }
        val perDay = days.map { day -> events.filter { day >= it.firstDay && day <= it.lastDay } }

        // How many lines fit in a tile, from the widget's height on screen.
        val options = manager.getAppWidgetOptions(id)
        val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 300
        val scale = context.resources.configuration.fontScale
        val tile = (heightDp - 12 - 15) / 4f
        val lines = max(1, ((tile - 11 - 18 * scale) / (15.2f * scale)).toInt())
        // Lines can't be told not to wrap, so titles are cut to what a tile's width holds.
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 300
        val chars = max(8, (((widthDp - 17) / 2f - 14) / (6.3f * scale)).toInt())

        val views = RemoteViews(context.packageName, R.layout.widget_week)
        for (cell in 0 until 7) {
            val row = cell / 2
            val col = cell % 2
            val index = if (settings.weekLayout == WeekLayout.Columns) col * 4 + row else cell
            val day = days[index]
            val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
            views.setInt(
                CELLS[cell], "setBackgroundResource",
                when {
                    day == today -> R.drawable.widget_tile_today
                    weekend -> R.drawable.widget_tile_weekend
                    else -> R.drawable.widget_tile
                },
            )
            views.setTextViewText(HEADS[cell], dayHead(day, today))
            views.setTextViewText(BODIES[cell], dayBody(context, perDay[index], day, lines, chars))
            views.setOnClickPendingIntent(CELLS[cell], openApp(context, 100 + cell, Intent().putExtra(EXTRA_OPEN_DAY, day.toEpochDay())))
        }
        val middle = week.plusDays(3)
        views.setTextViewText(R.id.month, Fmt.monthYear.format(middle).replaceFirstChar { it.uppercase() })
        views.setTextViewText(
            R.id.week_number,
            if (settings.weekNumbers) context.getString(R.string.calendar_week, week.weekNumber(first)) else "",
        )
        views.setOnClickPendingIntent(R.id.prev, shift(context, id, -1))
        views.setOnClickPendingIntent(R.id.next, shift(context, id, 1))
        views.setOnClickPendingIntent(R.id.week_number, shift(context, id, 0))
        views.setOnClickPendingIntent(R.id.month, shift(context, id, 0))
        val newDay = if (offset == 0) today else week
        views.setOnClickPendingIntent(R.id.add, openApp(context, 200, Intent().putExtra(EXTRA_NEW_EVENT, newDay.toEpochDay())))
        return views
    }

    private fun dayHead(day: LocalDate, today: LocalDate): CharSequence {
        val text = SpannableStringBuilder()
        val number = day.dayOfMonth.toString()
        text.append(number)
        text.setSpan(StyleSpan(Typeface.BOLD), 0, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(RelativeSizeSpan(1.2f), 0, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val name = "  " + Fmt.weekdayLong(day.dayOfWeek)
        val start = text.length
        text.append(name)
        if (day == today) text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    private fun dayBody(context: Context, events: List<EventInstance>, day: LocalDate, lines: Int, chars: Int): CharSequence {
        val text = SpannableStringBuilder()
        val shown = if (events.size > lines) lines - 1 else events.size
        for (e in events.take(shown)) {
            if (text.isNotEmpty()) text.append('\n')
            appendEvent(context, text, e, day, chars)
        }
        if (events.size > shown) {
            if (text.isNotEmpty()) text.append('\n')
            val start = text.length
            text.append(context.getString(R.string.more_count, events.size - shown))
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    /** One event as one line: a filled bar for all-day ones, a coloured mark and the time otherwise. */
    private fun appendEvent(context: Context, text: SpannableStringBuilder, e: EventInstance, day: LocalDate, chars: Int) {
        val full = e.title.ifEmpty { context.getString(R.string.untitled) }
        val timed = !(e.allDay || e.multiDay) && e.firstDay == day
        // Room left once the mark and the time are in.
        val room = chars - if (timed) 8 else 2
        val title = if (full.length > room) full.take(max(3, room - 1)).trimEnd() + "…" else full
        val start = text.length
        if (e.allDay || e.multiDay) {
            text.append(' ').append(title).append(' ')
            val fill = e.color or 0xFF000000.toInt()
            text.setSpan(BackgroundColorSpan(fill), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(onColor(fill)), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            text.append("▌")
            text.setSpan(ForegroundColorSpan(e.color or 0xFF000000.toInt()), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val time = if (e.firstDay == day) Fmt.minutes(e.startMinute) else ""
            text.append(' ')
            if (time.isNotEmpty()) {
                val t = text.length
                text.append(time)
                text.setSpan(StyleSpan(Typeface.BOLD), t, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.append(' ')
            }
            text.append(title)
        }
        if (e.declined) text.setSpan(StrikethroughSpan(), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    // ----- Agenda -----

    private fun agendaViews(context: Context, manager: AppWidgetManager, id: Int): RemoteViews {
        val settings = SettingsStore(context).settings.value
        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val nowMinute = now.hour * 60 + now.minute
        val events = runBlocking {
            runCatching { CalendarRepository(context).instances(today, today.plusDays(31), settings.hiddenCalendars) }.getOrDefault(emptyList())
        }
        val options = manager.getAppWidgetOptions(id)
        val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 180
        val scale = context.resources.configuration.fontScale
        val lines = max(2, ((heightDp - 24 - 32 - 6) / (17.5f * scale)).toInt())
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 250
        val chars = max(10, ((widthDp - 24) / (6.9f * scale)).toInt())

        val text = SpannableStringBuilder()
        var used = 0
        var day = today
        val res = context.resources
        while (day < today.plusDays(31) && used < lines) {
            val d = day
            val list = events.filter { d >= it.firstDay && d <= it.lastDay }
                // Today shows only what isn't over yet.
                .filter { d != today || it.allDay || it.lastDay > today || it.endMinute > nowMinute }
            if (list.isNotEmpty() && used + 1 < lines) {
                if (text.isNotEmpty()) text.append('\n')
                val start = text.length
                // The title already says what today is; later days get their date.
                text.append(relativeDay(res, d, today)?.takeIf { d <= today.plusDays(1) } ?: Fmt.weekdayDayMonth.format(d))
                text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(RelativeSizeSpan(0.88f), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                used++
                for (e in list) {
                    if (used >= lines) break
                    text.append('\n')
                    appendEvent(context, text, e, d, chars)
                    used++
                }
            }
            day = day.plusDays(1)
        }
        if (text.isEmpty()) text.append(context.getString(R.string.widget_nothing_upcoming))

        val views = RemoteViews(context.packageName, R.layout.widget_agenda)
        views.setTextViewText(R.id.title, Fmt.weekdayDayMonth.format(today))
        views.setTextViewText(R.id.body, text)
        views.setOnClickPendingIntent(R.id.root, openApp(context, 300, Intent().putExtra(EXTRA_OPEN_AGENDA, true)))
        views.setOnClickPendingIntent(R.id.add, openApp(context, 301, Intent().putExtra(EXTRA_NEW_EVENT, today.toEpochDay())))
        return views
    }

    // ----- Helpers -----

    private fun openApp(context: Context, code: Int, extras: Intent): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction("io.github.carnager.opencal.OPEN.$code")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtras(extras)
        return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun shift(context: Context, id: Int, delta: Int): PendingIntent {
        val intent = Intent(context, WeekWidget::class.java)
            .setAction(ACTION_SHIFT)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(EXTRA_DELTA, delta)
        return PendingIntent.getBroadcast(context, id * 3 + delta + 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun onColor(argb: Int): Int {
        val r = Color.red(argb) / 255.0
        val g = Color.green(argb) / 255.0
        val b = Color.blue(argb) / 255.0
        return if (0.299 * r + 0.587 * g + 0.114 * b > 0.6) 0xFF15161A.toInt() else Color.WHITE
    }

    private val CELLS = intArrayOf(R.id.cell0, R.id.cell1, R.id.cell2, R.id.cell3, R.id.cell4, R.id.cell5, R.id.cell6)
    private val HEADS = intArrayOf(R.id.head0, R.id.head1, R.id.head2, R.id.head3, R.id.head4, R.id.head5, R.id.head6)
    private val BODIES = intArrayOf(R.id.body0, R.id.body1, R.id.body2, R.id.body3, R.id.body4, R.id.body5, R.id.body6)
}
