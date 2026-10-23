package io.github.carnager.opencal.ui.event

import android.content.res.Resources
import io.github.carnager.opencal.R
import io.github.carnager.opencal.data.EventInstance
import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.Recurrence
import java.time.LocalDate
import java.time.format.DateTimeFormatter

fun reminderLabel(res: Resources, minutes: Int): String {
    val week = 7 * 24 * 60
    val day = 24 * 60
    return when {
        minutes == 0 -> res.getString(R.string.reminder_at_start)
        minutes % week == 0 -> (minutes / week).let { res.getQuantityString(R.plurals.weeks_before, it, it) }
        minutes % day == 0 -> (minutes / day).let { res.getQuantityString(R.plurals.days_before, it, it) }
        minutes % 60 == 0 -> (minutes / 60).let { res.getQuantityString(R.plurals.hours_before, it, it) }
        else -> res.getQuantityString(R.plurals.minutes_before, minutes, minutes)
    }
}

val reminderChoices = listOf(0, 5, 10, 15, 30, 60, 120, 24 * 60, 2 * 24 * 60, 7 * 24 * 60)

fun recurrenceLabel(res: Resources, simple: Recurrence.Simple): String = res.getString(
    when (simple) {
        Recurrence.Simple.None -> R.string.repeat_none
        Recurrence.Simple.Daily -> R.string.repeat_daily
        Recurrence.Simple.Weekdays -> R.string.repeat_weekdays
        Recurrence.Simple.Weekly -> R.string.repeat_weekly
        Recurrence.Simple.Biweekly -> R.string.repeat_biweekly
        Recurrence.Simple.Monthly -> R.string.repeat_monthly
        Recurrence.Simple.Yearly -> R.string.repeat_yearly
    }
)

/** A readable summary of any RRULE, falling back to a plain "repeats" for exotic ones. */
fun describeRule(res: Resources, rrule: String): String {
    val simple = Recurrence.simple(rrule)
    val parts = Recurrence.parse(rrule)
    val base = if (simple != null && simple != Recurrence.Simple.None) recurrenceLabel(res, simple) else {
        val n = parts["INTERVAL"]?.toIntOrNull() ?: 1
        when (parts["FREQ"]) {
            "DAILY" -> res.getQuantityString(R.plurals.every_days, n, n)
            "WEEKLY" -> res.getQuantityString(R.plurals.every_weeks, n, n) +
                (parts["BYDAY"]?.let { " (${it.replace(",", ", ")})" } ?: "")
            "MONTHLY" -> res.getQuantityString(R.plurals.every_months, n, n)
            "YEARLY" -> res.getQuantityString(R.plurals.every_years, n, n)
            else -> res.getString(R.string.repeat_other)
        }
    }
    val until = parts["UNTIL"]?.take(8)?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
    val count = parts["COUNT"]?.toIntOrNull()
    return when {
        until != null -> res.getString(R.string.repeat_until, base, Fmt.dayMonthYear.format(until))
        count != null -> res.getString(R.string.repeat_count, base, count)
        else -> base
    }
}

fun titleOf(res: Resources, e: EventInstance): String = e.title.ifEmpty { res.getString(R.string.untitled) }

/** How an occurrence's time reads on [day]: "All day", "09:00 – 10:30", "until 14:00", … */
fun timeText(res: Resources, e: EventInstance, day: LocalDate): String = when {
    e.allDay && e.multiDay -> res.getString(
        R.string.all_day_of,
        (day.toEpochDay() - e.firstDay.toEpochDay() + 1).toInt(),
        (e.lastDay.toEpochDay() - e.firstDay.toEpochDay() + 1).toInt(),
    )
    e.allDay -> res.getString(R.string.all_day)
    e.multiDay && day == e.firstDay -> res.getString(R.string.from_time, Fmt.minutes(e.startMinute))
    e.multiDay && day == e.lastDay -> res.getString(R.string.until_time, Fmt.minutes(e.endMinute))
    e.multiDay -> res.getString(R.string.all_day)
    else -> "${Fmt.minutes(e.startMinute)} – ${Fmt.minutes(e.endMinute)}"
}

/** "Friday, 23 October · 09:30 – 10:30", or the day range for longer events. */
fun whenText(res: Resources, e: EventInstance): String {
    val first = Fmt.weekdayDayMonth.format(e.firstDay)
    return when {
        e.allDay && !e.multiDay -> res.getString(R.string.date_all_day, first)
        e.allDay -> "$first – ${Fmt.weekdayDayMonth.format(e.lastDay)}"
        e.multiDay -> "$first, ${Fmt.minutes(e.startMinute)} –\n${Fmt.weekdayDayMonth.format(e.lastDay)}, ${Fmt.minutes(e.endMinute)}"
        else -> "$first\n${Fmt.minutes(e.startMinute)} – ${Fmt.minutes(e.endMinute)}"
    }
}

/** "Today", "Tomorrow", "in 3 days", … or null when the day is far off. */
fun relativeDay(res: Resources, day: LocalDate, today: LocalDate): String? {
    val diff = (day.toEpochDay() - today.toEpochDay()).toInt()
    return when (diff) {
        0 -> res.getString(R.string.today)
        1 -> res.getString(R.string.tomorrow)
        -1 -> res.getString(R.string.yesterday)
        in 2..60 -> res.getQuantityString(R.plurals.in_days, diff, diff)
        in -60..-2 -> res.getQuantityString(R.plurals.days_ago, -diff, -diff)
        else -> null
    }
}
