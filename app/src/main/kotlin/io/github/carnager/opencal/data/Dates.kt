package io.github.carnager.opencal.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

fun LocalDate.weekStart(first: DayOfWeek): LocalDate = with(TemporalAdjusters.previousOrSame(first))

/** The week number as people around the user count it: ISO in Europe, from Sunday in the US. */
fun LocalDate.weekNumber(first: DayOfWeek): Int {
    val locale = WeekFields.of(Locale.getDefault())
    val fields = if (locale.firstDayOfWeek == first) locale else WeekFields.of(first, if (first == DayOfWeek.MONDAY) 4 else 1)
    return get(fields.weekOfWeekBasedYear())
}

/** Formatters are built once; building them is what makes date formatting slow. */
object Fmt {
    private val locale: Locale get() = Locale.getDefault()

    val time: DateTimeFormatter by lazy { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val monthYear: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern("LLLL yyyy", locale) }
    val monthShortYear: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern("LLL yyyy", locale) }
    val month: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern("LLLL", locale) }
    val dayMonth: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern(bestPattern("dMMMM"), locale) }
    val dayMonthShort: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern(bestPattern("dMMM"), locale) }
    val weekdayDayMonth: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern(bestPattern("EEEEdMMMM"), locale) }
    val weekdayDayMonthYear: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern(bestPattern("EEEEdMMMMyyyy"), locale) }
    val weekdayShortDate: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern(bestPattern("EEEdMMMyyyy"), locale) }

    fun weekdayShort(d: DayOfWeek): String = d.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')
    fun weekdayLong(d: DayOfWeek): String = d.getDisplayName(TextStyle.FULL_STANDALONE, locale)
    fun weekdayNarrow(d: DayOfWeek): String = d.getDisplayName(TextStyle.NARROW_STANDALONE, locale)

    /** Uses 24-hour time where the locale does. */
    val is24h: Boolean by lazy { !time.format(java.time.LocalTime.of(15, 0)).contains(Regex("[^0-9:.\\s]")) }

    /** The hour as a short axis label: "15" or "3 PM". */
    fun hourLabel(h: Int): String =
        if (is24h) "%02d".format(h) else java.time.LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern("h a", locale))

    fun minutes(m: Int): String = time.format(java.time.LocalTime.of((m / 60) % 24, m % 60))

    private fun bestPattern(skeleton: String): String =
        android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
}
