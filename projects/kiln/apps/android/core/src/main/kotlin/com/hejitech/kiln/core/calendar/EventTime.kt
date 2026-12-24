package com.hejitech.kiln.core.calendar

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * When an event happens, as the agent writes it and as Android's calendar stores it (decision
 * #96): "2026-12-29T14:30" (local time) or "2026-12-29" (all day), with an end or a length.
 * All-day events are stored at UTC midnights, as CalendarContract wants.
 */
data class EventTime(val start: Long, val end: Long, val allDay: Boolean, val zone: String) {

    companion object {
        /**
         * [start] "2026-12-29T14:30" or "2026-12-29"; [end] the same form, or null for [minutes]
         * (default 60; an all-day event lasts [days] days, default 1).
         */
        fun parse(start: String, end: String? = null, minutes: Int? = null, zone: ZoneId = ZoneId.systemDefault()): EventTime {
            val s = start.trim()
            val dateOnly = Regex("""^\d{4}-\d{2}-\d{2}$""")
            if (dateOnly.matches(s)) {
                val d = LocalDate.parse(s)
                val last = end?.trim()?.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it.take(10)) } ?: d
                require(!last.isBefore(d)) { "the end is before the start" }
                val from = d.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                val to = last.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                return EventTime(from, to, true, "UTC")
            }
            val from = local(s).atZone(zone)
            val to = when {
                !end.isNullOrBlank() -> local(end.trim()).atZone(zone)
                else -> from.plus(Duration.ofMinutes((minutes ?: 60).toLong().coerceIn(1, 60 * 24 * 14)))
            }
            require(to.isAfter(from)) { "the end must be after the start" }
            return EventTime(from.toInstant().toEpochMilli(), to.toInstant().toEpochMilli(), false, zone.id)
        }

        private fun local(s: String): LocalDateTime = runCatching { LocalDateTime.parse(s.replace(' ', 'T').let { if (it.length == 16) it else it.take(19) }) }
            .getOrElse { throw IllegalArgumentException("times look like 2026-12-29T14:30 (or 2026-12-29 for all day), not \"$s\"") }

        private val DAY = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)
        private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

        /** "Tuesday, December 29 at 2:30 PM" or "Tuesday, December 29 (all day)", for sheets and replies. */
        fun spoken(start: Long, allDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
            if (allDay) return java.time.Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC).format(DAY) + " (all day)"
            val t = java.time.Instant.ofEpochMilli(start).atZone(zone)
            return t.format(DAY) + " at " + t.format(TIME)
        }

        /** "2026-12-29T14:30" or "2026-12-29": the form [parse] reads, for the agent. */
        fun iso(ms: Long, allDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
            if (allDay) java.time.Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
            else java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().withSecond(0).withNano(0).toString()

        fun timeOf(s: String): LocalTime = LocalTime.parse(s)
    }
}
