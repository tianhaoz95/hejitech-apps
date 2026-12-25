package com.hejitech.kiln.core

import com.hejitech.kiln.core.platform.Edition
import com.hejitech.kiln.core.platform.Powers
import com.hejitech.kiln.core.platform.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowersTest {
    private val image = Powers(Edition.OS, systemApp = true, phoneLine = true, textLine = true, telecom = true,
        roles = Role.entries.toSet(), offered = Role.entries.toSet(), callAudio = true, hotwordSource = true, systemLook = true, backgroundStart = true)
    private val play = Powers(Edition.PLAY, phoneLine = true, textLine = true, telecom = true, offered = Role.entries.toSet())

    @Test fun imageCanDoEverything() {
        listOf("call.audio", "phone.call", "sms.send", "sms.read", "calls.recent", "call.dial", "torch").forEach { assertNull(it, image.unavailable(it)) }
    }

    @Test fun playNeedsTheRolesForTextsAndHistory() {
        assertNotNull(play.unavailable("sms.read"))
        assertNotNull(play.unavailable("sms.send"))
        assertNotNull(play.unavailable("calls.recent"))
        assertNull(play.unavailable("phone.call"))
        val chosen = play.copy(roles = setOf(Role.SMS, Role.DIALER))
        assertNull(chosen.unavailable("sms.read"))
        assertNull(chosen.unavailable("calls.recent"))
        assertNotNull(play.unavailable("calls.block"))
        assertNull(chosen.unavailable("calls.block"))
    }

    @Test fun cellularCallAudioIsImageOnly() {
        val r = play.copy(roles = Role.entries.toSet()).unavailable("call.audio")
        assertTrue(r!!.contains("phone_call_dial"))
        assertNull(play.unavailable("call.dial")) // Origami's own internet line works anywhere
    }

    @Test fun wifiTabletHasNoLine() {
        val tab = image.copy(phoneLine = false, textLine = false, roles = setOf(Role.HOME, Role.ASSISTANT), offered = setOf(Role.HOME, Role.ASSISTANT))
        assertNotNull(tab.unavailable("phone.call"))
        assertNotNull(tab.unavailable("sms.send"))
        assertTrue(tab.summary().any { it.startsWith("No phone line") })
    }

    @Test fun summaryNamesRoles() {
        val s = play.copy(roles = setOf(Role.HOME)).summary()
        assertEquals("Default for: Home screen.", s[1])
        assertTrue(s[2].contains("Messages"))
    }
}
