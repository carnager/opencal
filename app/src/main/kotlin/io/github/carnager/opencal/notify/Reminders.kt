package io.github.carnager.opencal.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.CalendarAlerts
import io.github.carnager.opencal.MainActivity
import io.github.carnager.opencal.R
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.SettingsStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.concurrent.thread

/** What a reminder shows, read from the provider's alert table or carried by a snoozed alarm. */
data class Alert(
    val alertId: Long,
    val eventId: Long,
    val calendarId: Long,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val title: String,
    val location: String,
)

/**
 * The calendar provider schedules every reminder itself and, when one is due, broadcasts
 * EVENT_REMINDER to calendar apps (one of the broadcasts apps may still receive from the manifest).
 * This turns those into notifications and handles their snooze and dismiss buttons.
 */
open class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        thread(name = "reminders") {
            try {
                when (intent.action) {
                    CalendarContract.ACTION_EVENT_REMINDER -> Reminders.fire(app, intent.data)
                    Reminders.ACTION_SNOOZE -> Reminders.snooze(app, intent)
                    Reminders.ACTION_DISMISS -> Reminders.dismiss(app, intent)
                    Reminders.ACTION_SNOOZED -> Reminders.alertFrom(intent)?.let { Reminders.post(app, it) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** The notifications' own buttons and the snooze alarm; not exported, so only this app can send them. */
class ReminderActions : ReminderReceiver()

object Reminders {
    const val CHANNEL = "reminders"
    const val ACTION_SNOOZE = "io.github.carnager.opencal.SNOOZE"
    const val ACTION_DISMISS = "io.github.carnager.opencal.DISMISS"
    const val ACTION_SNOOZED = "io.github.carnager.opencal.SNOOZED"
    const val EXTRA_EVENT = "event"
    const val EXTRA_BEGIN = "begin"
    private const val SNOOZE_MINUTES = 10

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.channel_reminders_desc)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Posts every alert that is due now, then marks them fired so they don't come again. */
    fun fire(context: Context, data: Uri?) {
        val settings = SettingsStore(context).settings.value
        if (!settings.reminderNotifications) return
        val now = System.currentTimeMillis()
        // The broadcast's data ends in the alarm time; without it, catch up on everything due.
        val alarmTime = data?.lastPathSegment?.toLongOrNull()
        val selection = if (alarmTime != null) {
            "${CalendarAlerts.STATE}=${CalendarAlerts.STATE_SCHEDULED} AND ${CalendarAlerts.ALARM_TIME}<=$alarmTime"
        } else {
            "${CalendarAlerts.STATE}=${CalendarAlerts.STATE_SCHEDULED} AND ${CalendarAlerts.ALARM_TIME}<=$now"
        }
        val projection = arrayOf(
            CalendarAlerts._ID, CalendarAlerts.EVENT_ID, CalendarAlerts.CALENDAR_ID, CalendarAlerts.BEGIN,
            CalendarAlerts.END, CalendarAlerts.ALL_DAY, CalendarAlerts.TITLE, CalendarAlerts.EVENT_LOCATION,
            CalendarAlerts.SELF_ATTENDEE_STATUS,
        )
        val alerts = runCatching {
            context.contentResolver.query(CalendarAlerts.CONTENT_URI, projection, selection, null, "${CalendarAlerts.BEGIN} ASC")
                ?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(
                                Alert(
                                    alertId = c.getLong(0), eventId = c.getLong(1), calendarId = c.getLong(2),
                                    begin = c.getLong(3), end = c.getLong(4), allDay = c.getInt(5) == 1,
                                    title = c.getString(6).orEmpty(), location = c.getString(7).orEmpty(),
                                ) to (c.getInt(8) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED)
                            )
                        }
                    }
                }.orEmpty()
        }.getOrDefault(emptyList())
        for ((alert, declined) in alerts) {
            setState(context, alert.alertId, CalendarAlerts.STATE_FIRED)
            // Nothing for events turned down, in hidden calendars, or long over (the phone was off).
            if (declined || alert.calendarId in settings.hiddenCalendars) continue
            if (alert.end in 1 until now - 24 * 3_600_000L) continue
            post(context, alert)
        }
    }

    fun post(context: Context, alert: Alert) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        // The app may never have been opened since it was installed; creating a channel twice is free.
        createChannel(context)
        val id = notificationId(alert)
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_EVENT, alert.eventId)
                .putExtra(EXTRA_BEGIN, alert.begin),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title.ifEmpty { context.getString(R.string.untitled) })
            .setContentText(whenText(context, alert))
            .setCategory(android.app.Notification.CATEGORY_EVENT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setShowWhen(false)
            .setDeleteIntent(action(context, ACTION_DISMISS, alert, id))
            .addAction(android.app.Notification.Action.Builder(null, context.getString(R.string.snooze), action(context, ACTION_SNOOZE, alert, id)).build())
            .addAction(android.app.Notification.Action.Builder(null, context.getString(R.string.dismiss), action(context, ACTION_DISMISS, alert, id)).build())
        if (alert.location.isNotEmpty()) {
            val map = PendingIntent.getActivity(
                context, id,
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(alert.location))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(android.app.Notification.Action.Builder(null, context.getString(R.string.map), map).build())
        }
        manager.notify(TAG, id, builder.build())
    }

    fun snooze(context: Context, intent: Intent) {
        val alert = alertFrom(intent) ?: return
        cancel(context, intent)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        val pi = action(context, ACTION_SNOOZED, alert, notificationId(alert))
        // Inexact alarms can come up to several minutes late, which a snooze shouldn't.
        // Before Android 12 exact alarms need no permission, and there's no call to ask.
        if (android.os.Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun dismiss(context: Context, intent: Intent) {
        cancel(context, intent)
        val alertId = intent.getLongExtra(EXTRA_ALERT, -1)
        if (alertId >= 0) setState(context, alertId, CalendarAlerts.STATE_DISMISSED)
    }

    private fun cancel(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_NOTIFICATION, -1)
        if (id != -1) context.getSystemService(NotificationManager::class.java).cancel(TAG, id)
    }

    private fun setState(context: Context, alertId: Long, state: Int) {
        runCatching {
            context.contentResolver.update(
                ContentUris.withAppendedId(CalendarAlerts.CONTENT_URI, alertId),
                ContentValues().apply { put(CalendarAlerts.STATE, state) }, null, null,
            )
        }
    }

    private const val TAG = "reminder"
    private const val EXTRA_ALERT = "alert"
    private const val EXTRA_NOTIFICATION = "notification"

    /** One notification per occurrence, whichever of its reminders fired. */
    private fun notificationId(alert: Alert): Int = (alert.eventId * 31 + alert.begin / 60_000).toInt()

    private fun action(context: Context, action: String, alert: Alert, id: Int): PendingIntent {
        val intent = Intent(context, ReminderActions::class.java)
            .setAction(action)
            .putExtra(EXTRA_ALERT, alert.alertId)
            .putExtra(EXTRA_NOTIFICATION, id)
            .putExtra(EXTRA_EVENT, alert.eventId)
            .putExtra(EXTRA_BEGIN, alert.begin)
            .putExtra("calendar", alert.calendarId)
            .putExtra("end", alert.end)
            .putExtra("allDay", alert.allDay)
            .putExtra("title", alert.title)
            .putExtra("location", alert.location)
        // Distinct request codes per action keep the PendingIntents apart.
        val code = id * 4 + when (action) { ACTION_SNOOZE -> 1; ACTION_DISMISS -> 2; else -> 3 }
        return PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun alertFrom(intent: Intent): Alert? {
        val event = intent.getLongExtra(EXTRA_EVENT, -1)
        if (event < 0) return null
        return Alert(
            alertId = intent.getLongExtra(EXTRA_ALERT, -1),
            eventId = event,
            calendarId = intent.getLongExtra("calendar", -1),
            begin = intent.getLongExtra(EXTRA_BEGIN, 0),
            end = intent.getLongExtra("end", 0),
            allDay = intent.getBooleanExtra("allDay", false),
            title = intent.getStringExtra("title").orEmpty(),
            location = intent.getStringExtra("location").orEmpty(),
        )
    }

    /** "Today, 09:30 – 10:00 · Room 3", or "Tomorrow, All day". */
    private fun whenText(context: Context, a: Alert): String {
        val zone = if (a.allDay) ZoneOffset.UTC else ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(a.begin).atZone(zone)
        val end = Instant.ofEpochMilli(a.end).atZone(zone)
        val today = LocalDate.now()
        val day = when (start.toLocalDate()) {
            today -> context.getString(R.string.today)
            today.plusDays(1) -> context.getString(R.string.tomorrow)
            else -> Fmt.weekdayDayMonth.format(start)
        }
        val time = if (a.allDay) context.getString(R.string.all_day) else "${Fmt.time.format(start)} – ${Fmt.time.format(end)}"
        return listOf(context.getString(R.string.day_time, day, time), a.location).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
