package com.hejitech.kiln.core

import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.lock.LockLayout
import com.hejitech.kiln.core.lock.LockLayouts
import com.hejitech.kiln.core.lock.LockSize
import com.hejitech.kiln.core.lock.LockSource
import com.hejitech.kiln.core.lock.LockStore
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.file.Files

/** The lock screen's ranked stack (decision #38): the agent orders, the framework sizes. */
class LockLayoutTest {
    private val now = 1_800_000_000_000L
    private val sources = listOf(
        LockSource("fact:weather", "cloud", "Weather", "4°", "Rain from 4 PM"),
        LockSource("fact:event", "cal", "Today", "3:30 PM", "in 7 h"),
        LockSource("fact:messages", "msg", "Messages", "2 new"),
        LockSource("fact:battery", "bolt", "Battery", "80%"),
        LockSource("glance:bus", "🚌", "Bus 14", "6 min", "Elm St"),
        LockSource("glance:tea", "🍵", "Tea timer", "4:00", until = now + 240_000, urgent = true),
    )
    private val known = sources.map { it.ref }.toSet()
    private fun args(json: String) = KilnJson.parseToJsonElement(json).jsonObject

    private fun rejects(json: String, msg: String) {
        try { LockLayouts.parse(args(json), known, now, "agent"); fail("accepted $json") }
        catch (e: IllegalArgumentException) { assertTrue("${e.message} should mention $msg", e.message!!.contains(msg)) }
    }

    @Test fun ranksBecomeSizes() {
        val l = LockLayouts.parse(args("""{"order":["glance:bus","fact:weather","fact:event","fact:messages","fact:battery"]}"""), known, now, "composer")
        val s = LockLayouts.stack(l, sources, now, wide = false)
        // The running tea timer wasn't in the order: it still goes on top, so nothing in motion hides.
        assertEquals(listOf("glance:tea", "glance:bus", "fact:weather", "fact:event", "fact:messages"), s.items.map { it.source.ref })
        assertEquals(listOf(LockSize.Hero, LockSize.Card, LockSize.Card, LockSize.Row, LockSize.Row), s.items.map { it.size })
        assertEquals(1, s.more)
        assertEquals(0, LockLayouts.stack(l, sources, now, wide = true).more)
    }

    @Test fun rejectsWhatTheFrameworkCantDraw() {
        rejects("""{"order":[]}""", "empty")
        rejects("""{"order":["fact:horoscope"]}""", "not a ref")
        rejects("""{"order":["glance:nope"]}""", "nothing to show")
        rejects("""{"order":["fact:event","fact:event"]}""", "repeats")
        rejects("""{"order":"fact:event"}""", "list of refs")
        rejects("""{"order":["fact:event"],"pin":["fact:event"]}""", "pin_until")
        rejects("""{"order":["fact:event"],"pin":["fact:event"],"pin_until":${now + 72 * 3600_000L}}""", "48 hours")
    }

    @Test fun pinsStayOnTopUntilTheyExpire() {
        val l = LockLayouts.parse(args("""{"order":["fact:weather","glance:bus"],"pin":["fact:event"],"pin_until":${now + 3600_000}}"""), known, now, "agent")
        assertEquals("fact:event", LockLayouts.stack(l, sources, now, false).items.first().source.ref)
        assertEquals("glance:tea", LockLayouts.stack(l, sources, now + 2 * 3600_000, false).items.first().source.ref)
    }

    @Test fun staleRefsDropAndFallbackPutsMotionFirst() {
        val l = LockLayout(listOf("glance:gone", "fact:weather"), at = now)
        assertEquals("fact:weather", LockLayouts.stack(l, sources.filter { !it.urgent }, now, false).items.first().source.ref)
        val f = LockLayouts.fallback(sources, now)
        assertEquals(listOf("glance:tea", "fact:event", "fact:weather"), f.order.take(3))
        assertEquals("fallback", LockLayouts.stack(null, sources, now, false).by)
    }

    @Test fun aSmallModelsSloppyRefsAreRead() {
        val sloppy = args("""{"order":["glance:tea: Tea timer — 4:00 [in motion]","fact:event","fact:horoscope","fact:event"]}""")
        val l = LockLayouts.parse(LockLayouts.normalize(sloppy, known), known, now, "composer")
        assertEquals(listOf("glance:tea", "fact:event"), l.order)
    }

    @Test fun readsTheComposersReplyAndKeepsTheLayout() {
        val reply = "Here you go:\n{\"order\": [\"fact:event\", \"fact:weather\"]}\nDone."
        assertNotNull(LockLayouts.fromReply(reply))
        assertNull(LockLayouts.fromReply("no json here"))
        val dir = Files.createTempDirectory("lock").toFile()
        val store = LockStore(java.io.File(dir, "lock.json"))
        store.set(LockLayout(listOf("fact:event"), by = "agent", at = now))
        assertEquals(listOf("fact:event"), LockStore(java.io.File(dir, "lock.json")).get()!!.order)
        assertTrue(LockLayouts.describe(sources).contains("glance:tea: Tea timer — 4:00 [in motion]"))
    }
}
