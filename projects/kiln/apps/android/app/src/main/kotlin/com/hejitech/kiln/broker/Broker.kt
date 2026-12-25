package com.hejitech.kiln.broker

import com.hejitech.kiln.core.caps.Caller
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.caps.Decision
import com.hejitech.kiln.core.caps.PermissionMode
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
    /** The agent's permission mode per conversation (decision #94); null: always Ask. */
    private val modes: PermissionModes? = null,
    private val reviewer: AutoReviewer? = null,
    /** Why an action can't run on this phone (a role Origami doesn't hold, a grant only its image gives), or null (decision #98). */
    private val unavailable: (String) -> String? = { null },
) {
    /** Per agent session: medium-risk grants the person allowed for the whole conversation. */
    private val sessionAllowed = ConcurrentHashMap<String, MutableSet<String>>()

    fun actions(): Collection<Action> = actions.values

    /** The actions this phone allows now: the agent's phone_* tools (decision #98). */
    fun available(): Collection<Action> = actions.values.filter { unavailable(it.name) == null }

    /**
     * A phone tool call in words, as the audit log says it ("Read device status"), for the
     * conversation's tool rows (#123). Null for anything that isn't one of the broker's tools.
     */
    fun describeTool(tool: String, input: String?): String? {
        val name = tool.substringAfterLast("__").removePrefix("phone_").takeIf { it != tool.substringAfterLast("__") } ?: return null
        val a = actions.values.firstOrNull { it.name.replace('.', '_') == name } ?: return null
        val args = input?.let { runCatching { com.hejitech.kiln.core.acp.KilnJson.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: JsonObject(emptyMap())
        return runCatching { a.describe(args) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    suspend fun invoke(caller: Caller, name: String, args: JsonObject): JsonElement {
        val action = actions[name] ?: throw BrokerException("no such action: $name")
        unavailable(name)?.let { throw BrokerException(it) }
        val grant = runCatching { action.grant(args) }.getOrElse { throw BrokerException(it.message ?: "bad arguments") }
        val cap = Capabilities.of(grant) ?: throw BrokerException("bad arguments: $grant")
        val summary = runCatching { action.describe(args) }.getOrDefault(action.doc)
        val who = when (caller) { is Caller.Agent -> "Origami agent"; is Caller.Plugin -> caller.name }
        val callerTag = when (caller) { is Caller.Agent -> "agent"; is Caller.Plugin -> "plugin:${caller.id}@v${caller.version}" }
        val allowedHere = (caller as? Caller.Agent)?.let { sessionAllowed[it.sessionId] }.orEmpty()

        var outcome = "allowed"
        val mode = (caller as? Caller.Agent)?.let { modes?.forSession(it.sessionId) } ?: PermissionMode.ASK
        var decision = Policy.decide(caller, grant, allowedHere, mode)
        var review: String? = null
        if (decision == Decision.ALLOW && mode == PermissionMode.FULL && cap.risk != Risk.LOW &&
            Policy.decide(caller, grant, allowedHere) != Decision.ALLOW) outcome = "full-access"
        if (decision == Decision.REVIEW) {
            val v = reviewer?.review((caller as Caller.Agent).sessionId, cap.risk, grant, summary)
            if (v?.allow == true) { decision = Decision.ALLOW; outcome = "auto-allowed"; review = v.reason }
            else { decision = Decision.ASK; review = v?.reason ?: "no reviewer" }
        }
        when (decision) {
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
                val details = listOf(Capabilities.describe(grant)) + listOfNotNull(review?.let { "Auto review didn't allow it: $it" })
                val answer = approvals.ask(who, summary, details, choices)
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
            Decision.ALLOW, Decision.REVIEW -> {}
        }
        val logged = if (outcome == "auto-allowed" && review != null) "$summary (auto review: $review)" else summary
        return try {
            action.run(args).also { record(callerTag, name, grant, outcome, logged) }
        } catch (e: Exception) {
            record(callerTag, name, grant, "failed", "$summary — ${e.message}")
            throw if (e is BrokerException) e else BrokerException(e.message ?: e.toString())
        }
    }

    private fun record(caller: String, action: String, grant: String, outcome: String, summary: String) =
        audit.record(AuditEntry(System.currentTimeMillis(), caller, action, grant, outcome, summary))
}
