package com.hejitech.kiln.core.caps

/** Who is asking the broker for something. */
sealed interface Caller {
    /** The agent itself, acting in the conversation the person is having with it. */
    data class Agent(val sessionId: String) : Caller

    /** A plugin, running in its web surface, limited to the grants approved for its current version. */
    data class Plugin(val id: String, val name: String, val version: Int, val grants: Set<String>) : Caller
}

/** ASK, after a model has checked the request first ([PermissionMode.AUTO]): REVIEW. */
enum class Decision { ALLOW, ASK, REVIEW, DENY }

/**
 * How the agent's requests are approved (decision #94): the person's default in Settings, which a
 * conversation can override from the input panel. Plugins are never affected: they always get only
 * their approved manifest.
 */
enum class PermissionMode(val id: String, val label: String, val note: String) {
    ASK("ask", "Ask", "Asks you before anything that reaches your data or acts for you"),
    AUTO("auto", "Auto review", "A model checks each request against what you asked for and allows it if it fits; anything else asks you"),
    FULL("full", "Full access", "Everything the agent asks for is allowed, without asking. It's still all in Activity"),
    ;
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: ASK }
}

/**
 * The broker's rule, in one place:
 *
 * | caller | low | medium | high |
 * |---|---|---|---|
 * | agent  | allow | ask once per session | ask every time |
 * | plugin, granted | allow | allow | ask every time |
 * | plugin, not granted | deny | deny | deny |
 *
 * That is the agent in [PermissionMode.ASK]; in AUTO a request it would ask about is first checked
 * by a model (REVIEW: allowed if it fits what the person asked for, else asked), and in FULL it is
 * allowed. Plugins never get more than their approved manifest. The agent acts for the person who is
 * talking to it, so it may use anything, but medium-risk access is confirmed once per
 * conversation and high-risk actions (sending, calling, reading texts) every time.
 */
object Policy {
    fun decide(caller: Caller, grant: String, sessionAllowed: Set<String> = emptySet(), mode: PermissionMode = PermissionMode.ASK): Decision {
        val cap = Capabilities.of(grant) ?: return Decision.DENY
        return when (caller) {
            is Caller.Agent -> when {
                cap.onlyFor != null -> Decision.DENY
                cap.risk == Risk.LOW -> Decision.ALLOW
                mode == PermissionMode.FULL -> Decision.ALLOW
                cap.risk == Risk.MEDIUM && (grant in sessionAllowed || cap.id in sessionAllowed) -> Decision.ALLOW
                mode == PermissionMode.AUTO -> Decision.REVIEW
                else -> Decision.ASK
            }
            is Caller.Plugin -> when {
                cap.agentOnly || (cap.onlyFor != null && cap.onlyFor != caller.id) || grant !in caller.grants -> Decision.DENY
                cap.risk == Risk.HIGH -> Decision.ASK
                else -> Decision.ALLOW
            }
        }
    }

    /** Medium-risk grants an "Allow for this conversation" answer covers (high risk never is). */
    fun rememberable(grant: String): Boolean = Capabilities.of(grant)?.risk == Risk.MEDIUM
}
