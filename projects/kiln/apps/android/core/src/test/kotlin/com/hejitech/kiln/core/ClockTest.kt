package com.hejitech.kiln.core

import com.hejitech.kiln.core.clock.Alarm
import com.hejitech.kiln.core.clock.AlarmTimes
import com.hejitech.kiln.core.clock.ReminderTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ClockTest {
    // Thursday, Dec 24 2026, 22:00
    private val now = LocalDateTime.of(2026, 12, 24, 22, 0)

    @Test fun onceRingsTomorrowWhenTodayIsPast() {
        assertEquals(LocalDateTime.of(2026, 12, 25, 7, 30), AlarmTimes.next(Alarm(1, 7, 30), now))
        assertEquals(LocalDateTime.of(2026, 12, 24, 23, 0), AlarmTimes.next(Alarm(1, 23, 0), now))
    }

    @Test fun weekdaysSkipTheWeekend() {
        // Fri 25 is a weekday; from Fri 25 at 8:00 the next is Mon 28.
        val a = Alarm(1, 7, 0, days = setOf(1, 2, 3, 4, 5))
        assertEquals(LocalDateTime.of(2026, 12, 25, 7, 0), AlarmTimes.next(a, now))
        assertEquals(LocalDateTime.of(2026, 12, 28, 7, 0), AlarmTimes.next(a, LocalDateTime.of(2026, 12, 25, 8, 0)))
    }

    @Test fun datedAndOffAndSnoozed() {
        assertNull(AlarmTimes.next(Alarm(1, 7, 0, date = "2026-12-24"), now))
        assertEquals(LocalDateTime.of(2026, 12, 31, 7, 0), AlarmTimes.next(Alarm(1, 7, 0, date = "2026-12-31"), now))
        assertNull(AlarmTimes.next(Alarm(1, 7, 0, enabled = false), now))
        val snooze = now.plusMinutes(9)
        assertEquals(snooze, AlarmTimes.next(Alarm(1, 7, 0), now, snooze))
        assertEquals(now.plusSeconds(90), AlarmTimes.next(Alarm(1, 22, 1), now, exactAt = now.plusSeconds(90)))
        assertNull(AlarmTimes.next(Alarm(1, 21, 59), now, exactAt = now.minusSeconds(30)))
    }

    @Test fun parsesTimesAndDays() {
        assertEquals(7 to 30, AlarmTimes.parseTime("7:30 am"))
        assertEquals(19 to 5, AlarmTimes.parseTime("7:05pm"))
        assertEquals(0 to 15, AlarmTimes.parseTime("12:15 AM"))
        assertEquals(6 to 0, AlarmTimes.parseTime("06:00"))
        assertNull(AlarmTimes.parseTime("25:00"))
        assertEquals(setOf(1, 2, 3, 4, 5), AlarmTimes.days(listOf("weekdays")))
        assertEquals(setOf(1, 3), AlarmTimes.days(listOf("Mon", "wednesday")))
        assertEquals("Weekdays", AlarmTimes.describe(Alarm(1, 7, 0, days = setOf(1, 2, 3, 4, 5))))
        assertEquals("Mon, Wed", AlarmTimes.describe(Alarm(1, 7, 0, days = setOf(3, 1))))
    }

    @Test fun reminderRepeats() {
        assertEquals("2026-12-25T09:00", ReminderTimes.next("2026-12-24T09:00", "daily", now))
        // Ticked off days late: the next one is still ahead.
        assertEquals("2026-12-25T09:00", ReminderTimes.next("2026-12-20T09:00", "daily", now))
        // Weekdays from Friday: Monday.
        assertEquals("2026-12-28", ReminderTimes.next("2026-12-25", "weekdays", now))
        assertEquals("2027-01-24", ReminderTimes.next("2026-12-24", "monthly", now))
        assertEquals("2026-12-31", ReminderTimes.next("2026-12-24", "weekly", now))
    }

    @Test fun normalizesDue() {
        assertEquals("2026-12-25T09:00", ReminderTimes.normalize("2026-12-25 09:00:30"))
        assertEquals("2026-12-25", ReminderTimes.normalize("2026-12-25"))
        assertNull(ReminderTimes.normalize(" "))
        assertEquals(LocalDateTime.of(2026, 12, 25, 9, 0), ReminderTimes.alertAt("2026-12-25"))
    }
}
