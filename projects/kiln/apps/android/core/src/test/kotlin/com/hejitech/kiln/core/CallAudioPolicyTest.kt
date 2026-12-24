package com.hejitech.kiln.core

import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Decision
import com.hejitech.kiln.core.caps.Policy
import com.hejitech.kiln.core.caps.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Call audio (decision #91) and calls Origami holds (#93): high risk, asked every time, and never a plugin's. */
class CallAudioPolicyTest {
    @Test fun theAgentIsAskedEveryTime() {
        assertEquals(Risk.HIGH, Capabilities.of("call.audio")!!.risk)
        assertEquals(Decision.ASK, Policy.decide(Caller.Agent("s"), "call.audio", setOf("call.audio")))
        assertFalse(Policy.rememberable("call.audio"))
    }

    @Test fun noPluginGetsIt() {
        assertTrue(Capabilities.of("call.audio")!!.agentOnly)
        val plugin = Caller.Plugin("p", "P", 1, setOf("call.audio"))
        assertEquals(Decision.DENY, Policy.decide(plugin, "call.audio"))
    }

    @Test fun callsByOrigamiAreAskedEachTimeAndNeverAPlugins() {
        assertEquals(Risk.HIGH, Capabilities.of("call.talk")!!.risk)
        assertEquals(Decision.ASK, Policy.decide(Caller.Agent("s"), "call.talk", setOf("call.talk")))
        assertFalse(Policy.rememberable("call.talk"))
        assertEquals(Decision.DENY, Policy.decide(Caller.Plugin("p", "P", 1, setOf("call.talk")), "call.talk"))
    }
}
