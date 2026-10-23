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

/**
 * Formatters are built once per language; building them is what makes date formatting slow. They are
 * rebuilt when the language changes while the app runs.
 */
object Fmt {
    private val locale: Locale get() = Locale.getDefault()
    private var cachedFor: Locale? = null
    private val cache = HashMap<String, Any>()

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    private fun <T : Any> cached(key: String, build: (Locale) -> T): T {
        val l = locale
        if (l != cachedFor) { cache.clear(); cachedFor = l }
        return cache.getOrPut(key) { build(l) } as T
    }

    val time: DateTimeFormatter get() = cached("time") { locale -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val monthYear: DateTimeFormatter get() = cached("monthYear") { locale -> DateTimeFormatter.ofPattern("LLLL yyyy", locale) }
    val monthShortYear: DateTimeFormatter get() = cached("monthShortYear") { locale -> DateTimeFormatter.ofPattern("LLL yyyy", locale) }
    val month: DateTimeFormatter get() = cached("month") { locale -> DateTimeFormatter.ofPattern("LLLL", locale) }
    val dayMonth: DateTimeFormatter get() = cached("dayMonth") { locale -> DateTimeFormatter.ofPattern(bestPattern("dMMMM"), locale) }
    val dayMonthYear: DateTimeFormatter get() = cached("dayMonthYear") { locale -> DateTimeFormatter.ofPattern(bestPattern("dMMMMyyyy"), locale) }
    val dayMonthShort: DateTimeFormatter get() = cached("dayMonthShort") { locale -> DateTimeFormatter.ofPattern(bestPattern("dMMM"), locale) }
    val weekdayDayMonth: DateTimeFormatter get() = cached("weekdayDayMonth") { locale -> DateTimeFormatter.ofPattern(bestPattern("EEEEdMMMM"), locale) }
    val weekdayDayMonthYear: DateTimeFormatter get() = cached("weekdayDayMonthYear") { locale -> DateTimeFormatter.ofPattern(bestPattern("EEEEdMMMMyyyy"), locale) }
    val weekdayShortDate: DateTimeFormatter get() = cached("weekdayShortDate") { locale -> DateTimeFormatter.ofPattern(bestPattern("EEEdMMMyyyy"), locale) }

    fun weekdayShort(d: DayOfWeek): String = d.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')
    fun weekdayLong(d: DayOfWeek): String = d.getDisplayName(TextStyle.FULL_STANDALONE, locale)
    fun weekdayNarrow(d: DayOfWeek): String = d.getDisplayName(TextStyle.NARROW_STANDALONE, locale)

    /** Uses 24-hour time where the locale does. */
    val is24h: Boolean get() = cached("is24h") { locale -> !time.format(java.time.LocalTime.of(15, 0)).contains(Regex("[^0-9:.\\s]")) }

    /** The hour as a short axis label: "15" or "3 PM". */
    fun hourLabel(h: Int): String =
        if (is24h) "%02d".format(h) else java.time.LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern("h a", locale))

    fun minutes(m: Int): String = time.format(java.time.LocalTime.of((m / 60) % 24, m % 60))

    private fun bestPattern(skeleton: String): String =
        android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
}
