package com.hejitech.kiln.core.caps

/** Who is asking the broker for something. */
sealed interface Caller {
    /** The agent itself, acting in the conversation the person is having with it. */
    data class Agent(val sessionId: String) : Caller

    /** A plugin, running in its web surface, limited to the grants approved for its current version. */
    data class Plugin(val id: String, val name: String, val version: Int, val grants: Set<String>) : Caller
}

enum class Decision { ALLOW, ASK, DENY }

/**
 * The broker's rule, in one place:
 *
 * | caller | low | medium | high |
 * |---|---|---|---|
 * | agent  | allow | ask once per session | ask every time |
 * | plugin, granted | allow | allow | ask every time |
 * | plugin, not granted | deny | deny | deny |
 *
 * Plugins never get more than their approved manifest. The agent acts for the person who is
 * talking to it, so it may use anything, but medium-risk access is confirmed once per
 * conversation and high-risk actions (sending, calling, reading texts) every time.
 */
object Policy {
    fun decide(caller: Caller, grant: String, sessionAllowed: Set<String> = emptySet()): Decision {
        val cap = Capabilities.of(grant) ?: return Decision.DENY
        return when (caller) {
            is Caller.Agent -> when (cap.risk) {
                Risk.LOW -> Decision.ALLOW
                Risk.MEDIUM -> if (grant in sessionAllowed || cap.id in sessionAllowed) Decision.ALLOW else Decision.ASK
                Risk.HIGH -> Decision.ASK
            }
            is Caller.Plugin -> when {
                cap.agentOnly || grant !in caller.grants -> Decision.DENY
                cap.risk == Risk.HIGH -> Decision.ASK
                else -> Decision.ALLOW
            }
        }
    }

    /** Medium-risk grants an "Allow for this conversation" answer covers (high risk never is). */
    fun rememberable(grant: String): Boolean = Capabilities.of(grant)?.risk == Risk.MEDIUM
}
