package io.github.carnager.opencal.ui.event

import io.github.carnager.opencal.data.Fmt
import io.github.carnager.opencal.data.Recurrence
import java.time.LocalDate

fun reminderLabel(minutes: Int): String = when {
    minutes == 0 -> "Zum Termin"
    minutes % (7 * 24 * 60) == 0 -> (minutes / (7 * 24 * 60)).let { if (it == 1) "1 Woche vorher" else "$it Wochen vorher" }
    minutes % (24 * 60) == 0 -> (minutes / (24 * 60)).let { if (it == 1) "1 Tag vorher" else "$it Tage vorher" }
    minutes % 60 == 0 -> (minutes / 60).let { if (it == 1) "1 Stunde vorher" else "$it Stunden vorher" }
    else -> "$minutes Min. vorher"
}

val reminderChoices = listOf(0, 5, 10, 15, 30, 60, 120, 24 * 60, 2 * 24 * 60, 7 * 24 * 60)

fun recurrenceLabel(simple: Recurrence.Simple): String = when (simple) {
    Recurrence.Simple.None -> "Keine Wiederholung"
    Recurrence.Simple.Daily -> "Täglich"
    Recurrence.Simple.Weekdays -> "Werktags (Mo–Fr)"
    Recurrence.Simple.Weekly -> "Wöchentlich"
    Recurrence.Simple.Biweekly -> "Alle zwei Wochen"
    Recurrence.Simple.Monthly -> "Monatlich"
    Recurrence.Simple.Yearly -> "Jährlich"
}

/** A readable summary of any RRULE, falling back to a plain "repeats" for exotic ones. */
fun describeRule(rrule: String): String {
    val simple = Recurrence.simple(rrule)
    val parts = Recurrence.parse(rrule)
    val base = if (simple != null && simple != Recurrence.Simple.None) recurrenceLabel(simple) else {
        val interval = parts["INTERVAL"]?.toIntOrNull() ?: 1
        when (parts["FREQ"]) {
            "DAILY" -> if (interval == 1) "Täglich" else "Alle $interval Tage"
            "WEEKLY" -> (if (interval == 1) "Wöchentlich" else "Alle $interval Wochen") +
                (parts["BYDAY"]?.let { " (${it.replace(",", ", ")})" } ?: "")
            "MONTHLY" -> if (interval == 1) "Monatlich" else "Alle $interval Monate"
            "YEARLY" -> if (interval == 1) "Jährlich" else "Alle $interval Jahre"
            else -> "Wiederholt sich"
        }
    }
    val until = parts["UNTIL"]?.take(8)?.let { runCatching { LocalDate.parse(it, java.time.format.DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
    val count = parts["COUNT"]?.toIntOrNull()
    return when {
        until != null -> "$base bis ${Fmt.dayMonth.format(until)} ${until.year}"
        count != null -> "$base, ${count}×"
        else -> base
    }
}
