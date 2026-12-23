package com.hejitech.kiln.broker

import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Decision
import com.hejitech.kiln.core.caps.Policy
import com.hejitech.kiln.core.caps.Risk
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

class BrokerException(message: String) : Exception(message)

/**
 * One thing the phone can do. [grant] names the capability a call needs (it may depend on the
 * arguments: `data:<collection>`, `net:<host>`); [describe] says, in plain words, what this
 * particular call would do, for the approval sheet and the audit log.
 */
class Action(
    val name: String,
    val doc: String,
    val schema: JsonObject,
    val grant: (JsonObject) -> String,
    val describe: (JsonObject) -> String,
    val run: suspend (JsonObject) -> JsonElement,
)

/**
 * The capability broker: the only way anything on Kiln reaches the phone. Every call names an
 * [Action]; the broker works out the capability it needs, applies [Policy] for the caller (the
 * agent or a plugin's approved grants), asks the person on the system sheet when the policy says
 * so, runs it, and writes the audit log. Plugins and the agent never hold Android APIs themselves.
 */
class Broker(
    private val actions: Map<String, Action>,
    private val approvals: Approvals,
    private val audit: Audit,
) {
    /** Per agent session: medium-risk grants the person allowed for the whole conversation. */
    private val sessionAllowed = ConcurrentHashMap<String, MutableSet<String>>()

    fun actions(): Collection<Action> = actions.values

    suspend fun invoke(caller: Caller, name: String, args: JsonObject): JsonElement {
        val action = actions[name] ?: throw BrokerException("no such action: $name")
        val grant = runCatching { action.grant(args) }.getOrElse { throw BrokerException(it.message ?: "bad arguments") }
        val cap = Capabilities.of(grant) ?: throw BrokerException("bad arguments: $grant")
        val summary = runCatching { action.describe(args) }.getOrDefault(action.doc)
        val who = when (caller) { is Caller.Agent -> "Origami agent"; is Caller.Plugin -> caller.name }
        val callerTag = when (caller) { is Caller.Agent -> "agent"; is Caller.Plugin -> "plugin:${caller.id}@v${caller.version}" }
        val allowedHere = (caller as? Caller.Agent)?.let { sessionAllowed[it.sessionId] }.orEmpty()

        var outcome = "allowed"
        when (Policy.decide(caller, grant, allowedHere)) {
            Decision.DENY -> {
                record(callerTag, name, grant, "denied", summary)
                throw BrokerException(
                    if (caller is Caller.Plugin) "$grant is not in this plugin's approved capabilities (add it to kiln.json and reinstall)"
                    else "not allowed: $grant",
                )
            }
            Decision.ASK -> {
                val choices = buildList {
                    add(Choice("once", if (cap.risk == Risk.HIGH) "Allow" else "Allow once", primary = true))
                    if (caller is Caller.Agent && Policy.rememberable(grant)) add(Choice("session", "Allow for this conversation"))
                    add(Choice("deny", "Don't allow", destructive = true))
                }
                val answer = approvals.ask(who, summary, listOf(Capabilities.describe(grant)), choices)
                when (answer) {
                    "once" -> outcome = "asked-allowed"
                    "session" -> {
                        outcome = "asked-allowed"
                        sessionAllowed.getOrPut((caller as Caller.Agent).sessionId) { ConcurrentHashMap.newKeySet() }.add(grant)
                    }
                    else -> {
                        record(callerTag, name, grant, "asked-denied", summary)
                        throw BrokerException("the person did not allow this: $summary")
                    }
                }
            }
            Decision.ALLOW -> {}
        }
        return try {
            action.run(args).also { record(callerTag, name, grant, outcome, summary) }
        } catch (e: Exception) {
            record(callerTag, name, grant, "failed", "$summary — ${e.message}")
            throw if (e is BrokerException) e else BrokerException(e.message ?: e.toString())
        }
    }

    private fun record(caller: String, action: String, grant: String, outcome: String, summary: String) =
        audit.record(AuditEntry(System.currentTimeMillis(), caller, action, grant, outcome, summary))
}
