package com.hejitech.kiln.core

import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Decision
import com.hejitech.kiln.core.caps.Manifests
import com.hejitech.kiln.core.caps.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Terminal and Browser plugins' capabilities (#147): only Origami's own plugin of that id, never the agent. */
class OwnPluginPolicyTest {
    private fun manifest(id: String, cap: String) =
        Manifests.parse("""{"id":"$id","name":"X","entry":"index.html","capabilities":["$cap"]}""", setOf("index.html"))

    @Test fun onlyTheNamedPluginMayHoldThem() {
        assertEquals("terminal", Capabilities.of("terminal")!!.onlyFor)
        assertEquals("browser", Capabilities.of("browser.tabs")!!.onlyFor)
        assertEquals(Decision.ALLOW, Policy.decide(Caller.Plugin("terminal", "Terminal", 1, setOf("terminal")), "terminal"))
        assertEquals(Decision.ALLOW, Policy.decide(Caller.Plugin("browser", "Browser", 1, setOf("browser.tabs")), "browser.tabs"))
        assertEquals(Decision.DENY, Policy.decide(Caller.Plugin("tea-timer", "Tea", 1, setOf("terminal")), "terminal"))
        assertEquals(Decision.DENY, Policy.decide(Caller.Plugin("terminal", "Terminal", 1, setOf("browser.tabs")), "browser.tabs"))
    }

    @Test fun theAgentUsesItsOwnTools() {
        assertEquals(Decision.DENY, Policy.decide(Caller.Agent("s"), "terminal", setOf("terminal")))
        assertEquals(Decision.DENY, Policy.decide(Caller.Agent("s"), "browser.tabs"))
    }

    @Test fun anotherPluginCantAskForThem() {
        assertTrue(manifest("terminal", "terminal").problems.isEmpty())
        assertTrue(manifest("browser", "browser.tabs").problems.isEmpty())
        assertTrue(manifest("shell-box", "terminal").problems.any { "only for Origami's own terminal plugin" in it })
        assertTrue(manifest("tabs", "browser.tabs").problems.any { "only for Origami's own browser plugin" in it })
    }
}
