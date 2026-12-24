package com.hejitech.kiln.core

import com.hejitech.kiln.core.calendar.EventTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class EventTimeTest {
    private val la = ZoneId.of("America/Los_Angeles")

    @Test fun timedEventDefaultsToAnHour() {
        val t = EventTime.parse("2026-12-29T14:30", zone = la)
        assertEquals(3_600_000L, t.end - t.start)
        assertEquals("Tuesday, December 29 at 2:30 PM", EventTime.spoken(t.start, false, la))
        assertEquals("2026-12-29T14:30", EventTime.iso(t.start, false, la))
    }

    @Test fun endOrMinutes() {
        assertEquals(30 * 60_000L, EventTime.parse("2026-12-29T14:30", minutes = 30, zone = la).let { it.end - it.start })
        assertEquals(90 * 60_000L, EventTime.parse("2026-12-29 14:30", "2026-12-29T16:00", zone = la).let { it.end - it.start })
    }

    @Test fun allDayIsUtcMidnights() {
        val t = EventTime.parse("2026-12-29", zone = la)
        assertTrue(t.allDay)
        assertEquals(0L, t.start % 86_400_000L)
        assertEquals(86_400_000L, t.end - t.start)
        assertEquals("Tuesday, December 29 (all day)", EventTime.spoken(t.start, true, la))
        assertEquals("2026-12-29", EventTime.iso(t.start, true, la))
        assertEquals(3 * 86_400_000L, EventTime.parse("2026-12-29", "2026-12-31").let { it.end - it.start })
    }

    @Test(expected = IllegalArgumentException::class) fun endBeforeStartFails() {
        EventTime.parse("2026-12-29T14:30", "2026-12-29T14:00", zone = la)
    }

    @Test(expected = IllegalArgumentException::class) fun wordsFail() {
        EventTime.parse("next tuesday", zone = la)
    }
}
