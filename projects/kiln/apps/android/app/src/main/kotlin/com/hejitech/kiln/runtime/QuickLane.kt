package com.hejitech.kiln.runtime

import com.hejitech.kiln.core.acp.AcpUpdate
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.mcp.McpTool
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The quick lane: the model bundled on the phone ([PhoneModel]) doing phone actions directly,
 * without dsh. Reading dsh's full prompt (~7K tokens) takes the phone's CPU over a minute; this
 * lane's prompt is the phone tools and a few lines (~2K tokens), read once at warm-up and kept in
 * the server's cache, so a request takes a second or two.
 *
 * Tools are Kiln's own MCP tools (same handlers, so the same broker, policy, approval sheet and
 * audit log as the main agent), limited to `phone_*` and opening plugins, plus `hand_off`: the
 * model calls it when a request needs the main agent (building a plugin, several steps, the web).
 */
class QuickLane(private val phone: PhoneModel, private val tools: () -> List<McpTool>) {
    sealed interface Outcome {
        /** Answered here; [summary] tells the main agent what happened, on its next turn. */
        data class Done(val summary: String, val byModel: Boolean = true) : Outcome
        data class HandOff(val reason: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** Recent quick-lane turns (user and reply), so "turn it off" knows what "it" is. */
    private val history = ArrayDeque<Pair<String, String>>()

    fun reset() = history.clear()

    // The web is the main agent's: a 2B model guesses URLs (seen on the phone: weather.com 404s).
    // phone_speak only when the request asks for speech (#86): offered always, the 2B model read every
    // answer aloud ("3 plus 3 is 6"). It goes last, so leaving it out keeps the cached prompt prefix.
    private fun laneTools(speech: Boolean = false): List<McpTool> =
        tools().filter { (it.name.startsWith("phone_") && it.name !in MAIN_ONLY) || it.name in OPEN_TOOLS }
            .filter { speech || it.name != SPEAK }.sortedBy { it.name == SPEAK }

    private fun toolSpecs(list: List<McpTool>) = buildJsonArray {
        list.forEach { t ->
            addJsonObject {
                put("type", "function")
                putJsonObject("function") {
                    put("name", t.name)
                    put("description", t.description.take(300))
                    put("parameters", t.inputSchema)
                }
            }
        }
        addJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", HAND_OFF)
                put("description", "Pass the request to Origami's main agent. Use it for building, changing or fixing a plugin (an app), anything needing several steps, the web, files or code, or anything these tools can't do; and when unsure.")
                put("parameters", buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("reason") { put("type", "string") } }
                })
            }
        }
    }

    private fun body(messages: JsonArray, specs: JsonArray, maxTokens: Int = 400) = buildJsonObject {
        put("model", "kiln-phone")
        put("temperature", 0)
        put("max_tokens", maxTokens)
        put("cache_prompt", true)
        put("messages", messages)
        put("tools", specs)
    }

    private fun system() = buildJsonObject { put("role", "system"); put("content", SYSTEM) }
    private fun msg(role: String, text: String) = buildJsonObject { put("role", role); put("content", text) }

    /** Reads the system prompt and tools into the server's cache, so the first request is quick too. */
    suspend fun warm() {
        phone.chat(body(buildJsonArray { add(system()); add(msg("user", "[warm-up] hello")) }, toolSpecs(laneTools()), maxTokens = 1))
    }

    /** [plugins]: the installed plugins, id to name: "open X" opens one without the model (#79). */
    suspend fun run(text: String, emit: (AcpUpdate) -> Unit, plugins: Map<String, String> = emptyMap()): Outcome {
        val list = laneTools(speech = SPEECH.containsMatchIn(text))
        val replyId0 = "quick-${System.nanoTime()}"
        com.hejitech.kiln.core.route.Router.opens(text, plugins)?.let { id ->
            val tool = list.firstOrNull { it.name == "plugin_open" } ?: return@let
            val args = buildJsonObject { put("id", id) }
            emit(AcpUpdate.ToolCall("$replyId0-open", tool.name, "other", "in_progress", args))
            val (ok, output) = runCatching { tool.handler(args) }.fold({ !it.isError to it.text }, { false to (it.message ?: it.toString()) })
            emit(AcpUpdate.ToolCallUpdate("$replyId0-open", if (ok) "completed" else "failed", output.take(2000), null))
            if (ok) {
                val reply = "Opened ${plugins[id]}."
                emit(AcpUpdate.MessageChunk(replyId0, reply))
                remember(text, reply)
                return Outcome.Done("plugin_open $id → ok", byModel = false)
            }
        }
        val specs = toolSpecs(list)
        val now = SimpleDateFormat("EEE d MMM yyyy, HH:mm", Locale.US).format(Date())
        val messages = mutableListOf<JsonElement>(system())
        history.forEach { (u, a) -> messages += msg("user", u); messages += msg("assistant", a) }
        // Not the installed plugins: with their names in the message the 2B model opened them for
        // anything ("battery" → "the Habit Tracker, Shopping list and Tea Timer are open", #83).
        messages += msg("user", "[$now] $text")
        val done = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var failures = 0
        val replyId = "quick-${System.nanoTime()}"
        repeat(MAX_ROUNDS) { round ->
            val r = runCatching { phone.chat(body(JsonArray(messages), specs)) }.getOrElse { return Outcome.Failed(it.message ?: "the on-phone model failed") }
            val m = r["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                ?: return Outcome.Failed("the on-phone model returned no message")
            val calls = (m["tool_calls"] as? JsonArray).orEmpty()
            // The 2B model sometimes repeats the message's "[Thu 24 Dec 2026, 14:13]" before its answer.
            val content = (m["content"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().replace(STAMP, "").trim()
            if (calls.isEmpty()) {
                if (content.isEmpty()) return Outcome.HandOff("the on-phone model had no answer")
                emit(AcpUpdate.MessageChunk(replyId, content))
                remember(text, content)
                return Outcome.Done((done + "replied: ${content.take(200)}").joinToString("; "))
            }
            messages += m
            for (c in calls) {
                val call = c.jsonObject
                val id = call["id"]?.jsonPrimitive?.contentOrNull ?: "q${round}-${calls.indexOf(c)}"
                val fn = call["function"]?.jsonObject ?: continue
                val name = fn["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val args = parseArgs(fn["arguments"])
                if (name == HAND_OFF) return Outcome.HandOff(args["reason"]?.jsonPrimitive?.contentOrNull ?: "")
                val key = "$name $args"
                val tool = list.firstOrNull { it.name == name }
                val toolId = "$replyId-$id"
                emit(AcpUpdate.ToolCall(toolId, name, "other", "in_progress", args))
                val (ok, output) = when {
                    tool == null -> false to "no tool named $name"
                    !seen.add(key) -> false to "already done; answer the person now"
                    else -> runCatching { tool.handler(args) }.fold({ !it.isError to it.text }, { false to (it.message ?: it.toString()) })
                }
                emit(AcpUpdate.ToolCallUpdate(toolId, if (ok) "completed" else "failed", output.take(2000), null))
                done += "$name ${args.toString().take(120)} → ${if (ok) "ok" else "failed: ${output.take(120)}"}"
                if (!ok) failures++
                // The person said no: that's the answer. Don't let the model try another way.
                if (!ok && output.startsWith(DECLINED)) {
                    val reply = "OK, I didn't do that."
                    emit(AcpUpdate.MessageChunk(replyId, reply))
                    remember(text, reply)
                    return Outcome.Done(done.joinToString("; ") + "; the person declined")
                }
                messages += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", id)
                    put("content", output.take(2000))
                }
            }
        }
        // Out of rounds: the work so far stands; say so briefly.
        val reply = if (failures == 0) "Done." else "I couldn't finish that."
        emit(AcpUpdate.MessageChunk(replyId, reply))
        remember(text, reply)
        return Outcome.Done(done.joinToString("; "))
    }

    private fun remember(user: String, reply: String) {
        history.addLast(user to reply)
        while (history.size > 4) history.removeFirst()
    }

    private fun parseArgs(e: JsonElement?): JsonObject = when (e) {
        is JsonObject -> e
        is JsonPrimitive -> runCatching { KilnJson.parseToJsonElement(e.content) as JsonObject }.getOrDefault(JsonObject(emptyMap()))
        else -> JsonObject(emptyMap())
    }

    companion object {
        const val HAND_OFF = "hand_off"
        private const val MAX_ROUNDS = 4
        /** How the broker words a refusal on the approval sheet (Broker). */
        private const val DECLINED = "the person did not allow"
        private val OPEN_TOOLS = setOf("plugin_open", "plugin_list")
        private val MAIN_ONLY = setOf("phone_net_fetch", "phone_call_audio", "phone_call_dial")
        private const val SPEAK = "phone_speak"
        private val SPEECH = Regex("""\b(out loud|aloud|speak|pronounce)\b|^\s*(please\s+)?say\b|\bsay (it|that|this)\b""", RegexOption.IGNORE_CASE)
        private val STAMP = Regex("""^\[[A-Z][a-z]{2} \d{1,2} [A-Z][a-z]{2} \d{4}, \d{2}:\d{2}]\s*""")
        private val SYSTEM = """
            You are Origami, the agent that is this phone's operating system, running on the phone itself.
            Do what the person asks right away with your tools, then answer in one short sentence.
            Each message starts with the current date and time in brackets.
            Call hand_off when the request needs building, changing or fixing a plugin (the phone's apps),
            several steps of work, the web, or anything your tools can't do, and when you're unsure.
            Speech can mishear: if the message isn't a request (a stray word or two, like "said it"),
            use no tool and ask in a few words what the person would like.
        """.trimIndent()
    }
}
