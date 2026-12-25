package com.hejitech.kiln.core.clock

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * An alarm clock (decision #99): a time of day that rings once (on [date], or the next time that
 * time comes) or every week on [days] (1 = Monday … 7 = Sunday). Kept by Origami; its view is the
 * bundled Alarms plugin.
 */
@Serializable
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val days: Set<Int> = emptySet(),
    /** A one-off alarm on this date (yyyy-MM-dd); null: the next time [hour]:[minute] comes. */
    val date: String? = null,
    val label: String = "",
    val enabled: Boolean = true,
    /** Snoozed: rings at this time (epoch ms) instead, once. */
    val snoozedUntil: Long? = null,
    /** A one-off to the second ("in 90 seconds", a timer the agent sets): epoch ms; [hour]/[minute] are its local time. */
    val exact: Long? = null,
    /** Who set it: "kiln" (the agent), a plugin id, "person", or the app that asked Android. */
    val by: String = "kiln",
) {
    val repeats get() = days.isNotEmpty()
    val time: String get() = "%02d:%02d".format(hour, minute)
}

object AlarmTimes {
    /** When [a] rings next after [now] (local time), or null when it won't (off, or a past one-off). */
    fun next(a: Alarm, now: LocalDateTime, snoozeAt: LocalDateTime? = null, exactAt: LocalDateTime? = null): LocalDateTime? {
        if (!a.enabled) return null
        if (snoozeAt != null && snoozeAt.isAfter(now)) return snoozeAt
        if (exactAt != null) return exactAt.takeIf { it.isAfter(now) }
        val t = LocalTime.of(a.hour, a.minute)
        a.date?.let { d ->
            val at = LocalDate.parse(d).atTime(t)
            return at.takeIf { it.isAfter(now) }
        }
        if (a.days.isEmpty()) {
            val today = now.toLocalDate().atTime(t)
            return if (today.isAfter(now)) today else today.plusDays(1)
        }
        return (0..7).map { now.toLocalDate().plusDays(it.toLong()).atTime(t) }
            .first { it.isAfter(now) && it.dayOfWeek.value in a.days }
    }

    /** "Weekdays", "Every day", "Mon, Wed", "Once", "Dec 25" — as the views and the agent say it. */
    fun describe(a: Alarm): String = when {
        a.date != null -> LocalDate.parse(a.date).format(DateTimeFormatter.ofPattern("EEE, MMM d", java.util.Locale.US))
        a.days.isEmpty() -> "Once"
        a.days.size == 7 -> "Every day"
        a.days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
        a.days == setOf(6, 7) -> "Weekends"
        else -> a.days.sorted().joinToString(", ") { DayOfWeek.of(it).name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
    }

    /** Day names or shorthands ("mon", "weekdays", "every day") → 1..7. */
    fun days(words: List<String>): Set<Int> = words.flatMap { w ->
        when (val k = w.trim().lowercase()) {
            "weekdays" -> (1..5).toList()
            "weekends" -> listOf(6, 7)
            "daily", "every day", "everyday" -> (1..7).toList()
            else -> listOfNotNull(DayOfWeek.entries.firstOrNull { it.name.lowercase().startsWith(k.take(3)) && k.length >= 2 }?.value
                ?: k.toIntOrNull()?.takeIf { it in 1..7 })
        }
    }.toSet()

    /** "07:30", "7:30", "7:30 am", "19:05" → (hour, minute). */
    fun parseTime(s: String): Pair<Int, Int>? {
        val m = Regex("""^\s*(\d{1,2})(?::(\d{2}))?\s*([ap]\.?m\.?)?\s*$""", RegexOption.IGNORE_CASE).find(s) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        val ap = m.groupValues[3].lowercase().replace(".", "")
        if (ap == "pm" && h < 12) h += 12
        if (ap == "am" && h == 12) h = 0
        return if (h in 0..23 && min in 0..59) h to min else null
    }

}

/**
 * A reminder (decision #99): something to do, with an optional time it's due and a repeat. Kept by
 * Origami; its view is the bundled Reminders plugin.
 */
@Serializable
data class Reminder(
    val id: Long,
    val title: String,
    val notes: String = "",
    /** Local "2026-12-25T09:00", or a date "2026-12-25" (due that day, told at 9:00); null: no date. */
    val due: String? = null,
    /** daily | weekdays | weekly | monthly | yearly; null: once. */
    val repeat: String? = null,
    val list: String = "Reminders",
    val flagged: Boolean = false,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val created: Long = 0,
    val by: String = "kiln",
)

object ReminderTimes {
    val REPEATS = listOf("daily", "weekdays", "weekly", "monthly", "yearly")
    private val TELL_DATE_AT: LocalTime = LocalTime.of(9, 0)

    fun hasTime(due: String) = due.contains('T')

    /** When the person is told: the due time, or 9:00 on a date-only reminder. */
    fun alertAt(due: String): LocalDateTime =
        if (hasTime(due)) LocalDateTime.parse(due) else LocalDate.parse(due).atTime(TELL_DATE_AT)

    /** The next due after completing one due at [due] with [repeat] (same form: date or date-time). */
    fun next(due: String, repeat: String, after: LocalDateTime): String {
        val timed = hasTime(due)
        var d = if (timed) LocalDateTime.parse(due) else LocalDate.parse(due).atStartOfDay()
        fun step(x: LocalDateTime): LocalDateTime = when (repeat) {
            "daily" -> x.plusDays(1)
            "weekdays" -> { var y = x.plusDays(1); while (y.dayOfWeek.value > 5) y = y.plusDays(1); y }
            "weekly" -> x.plusWeeks(1)
            "monthly" -> x.plusMonths(1)
            "yearly" -> x.plusYears(1)
            else -> throw IllegalArgumentException("repeat is one of ${REPEATS.joinToString()}")
        }
        // At least one step; then past anything already gone (a daily reminder ticked off days late).
        d = step(d)
        val bar = if (timed) after else after.toLocalDate().atStartOfDay()
        while (!d.isAfter(bar) && !(!timed && d == bar)) d = step(d)
        return if (timed) d.withSecond(0).withNano(0).toString().take(16) else d.toLocalDate().toString()
    }

    /** Accepts the agent's and plugins' forms: "2026-12-25", "2026-12-25T09:00[:00]", "2026-12-25 09:00". */
    fun normalize(due: String?): String? {
        val s = due?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { LocalDate.parse(s).toString() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(s.replace(' ', 'T')).withSecond(0).withNano(0).toString().take(16) }.getOrNull()
            ?: throw IllegalArgumentException("due is a local date (2026-12-25) or date and time (2026-12-25T09:00)")
    }
}
