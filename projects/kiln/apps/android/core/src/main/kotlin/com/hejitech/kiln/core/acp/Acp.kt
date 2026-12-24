package com.hejitech.kiln.core.acp

import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.InputStream
import java.io.OutputStream

/** An MCP server the agent should mount for a session (ACP `McpServer`, the HTTP variant). */
/** An image sent with a prompt: canonical base64 of PNG, JPEG, WebP or GIF bytes. */
data class AcpImage(val mimeType: String, val base64: String)

data class HttpMcpServer(val name: String, val url: String, val headers: Map<String, String> = emptyMap())

/** A `session/update` from the agent, reduced to what the agent shell draws. */
sealed interface AcpUpdate {
    data class MessageChunk(val messageId: String?, val text: String) : AcpUpdate
    data class ThoughtChunk(val messageId: String?, val text: String) : AcpUpdate
    data class ToolCall(
        val id: String, val title: String, val kind: String, val status: String, val input: JsonElement?,
    ) : AcpUpdate
    data class ToolCallUpdate(
        val id: String, val status: String?, val output: String?, val title: String?,
    ) : AcpUpdate
    data class Plan(val entries: List<PlanEntry>) : AcpUpdate
    data class Usage(val used: Int, val size: Int) : AcpUpdate
    /** A slash command's result (Kiln's dsh-acp patch, decision #36): shown as a notice, not as the agent's words. */
    data class CommandResult(val command: String, val text: String, val error: Boolean) : AcpUpdate
    /** `available_commands_update`: the slash commands this session runs (dsh's `/compact`, `/plan`, skills…). */
    data class Commands(val commands: List<AcpCommand>) : AcpUpdate
    /** `config_option_update`: the session's model/reasoning options changed (all of them, current values). */
    data class ConfigOptions(val options: List<ConfigOption>) : AcpUpdate
    data class Other(val kind: String, val raw: JsonObject) : AcpUpdate
    /** `_kiln/stream` (Kiln's dsh-acp patch, decision #60): the model's reply as it is written; null once it lands. */
    data class Live(val live: LiveReply?) : AcpUpdate
}

/** What the model is writing right now: [text] so far, how much it has thought, the tool it is writing. */
data class LiveReply(val text: String, val reasoningChars: Int, val reasoningTail: String, val tool: String, val toolChars: Int, val toolTarget: String = "") {
    companion object {
        fun parse(p: JsonObject): LiveReply? {
            fun s(k: String) = p[k]?.jsonPrimitive?.contentOrNull ?: ""
            fun i(k: String) = p[k]?.jsonPrimitive?.intOrNull ?: 0
            if (p["end"]?.jsonPrimitive?.booleanOrNull == true) return null
            return LiveReply(s("text"), i("reasoningChars"), s("reasoningTail"), s("tool"), i("toolChars"), s("toolTarget"))
        }
    }
}

data class PlanEntry(val content: String, val status: String)

/** One choice in a `session/request_permission` prompt. */
data class PermissionOption(val id: String, val name: String, val kind: String)

data class PermissionRequest(
    val sessionId: String,
    val toolCallId: String?,
    val title: String,
    val input: JsonElement?,
    val options: List<PermissionOption>,
)

/** A slash command the agent runs: `/name` + an optional input [hint] (ACP `AvailableCommand`). */
data class AcpCommand(val name: String, val description: String, val hint: String? = null)

/** One choice of a session config option; [group] is the provider for model choices. */
data class ConfigChoice(val value: String, val name: String, val group: String? = null)

/** A session config option dsh offers over ACP (`model`, `reasoning_effort`), with its current value. */
data class ConfigOption(val id: String, val name: String, val current: String, val choices: List<ConfigChoice>) {
    val currentName: String? get() = choices.firstOrNull { it.value == current }?.name
}

data class NewSession(val sessionId: String, val options: List<ConfigOption>) {
    val modelLabel: String? get() = AcpClient.modelLabel(options)
}

/**
 * Client side of the Agent Client Protocol (https://agentclientprotocol.com) as dsh's `acp`
 * profile serves it: initialize, session/new | session/resume, session/prompt (streaming
 * `session/update` notifications while it runs), session/cancel, session/close, and the agent's
 * `session/request_permission` requests, answered by [onPermission].
 */
class AcpClient(
    input: InputStream,
    output: OutputStream,
    scope: CoroutineScope,
    private val onUpdate: suspend (sessionId: String, update: AcpUpdate) -> Unit,
    private val onPermission: suspend (PermissionRequest) -> String?,
    onClosed: (Throwable?) -> Unit = {},
) {
    private val rpc = JsonRpcConnection(
        input, output, scope,
        onRequest = ::handleRequest,
        onNotification = ::handleNotification,
        onClosed = onClosed,
    )

    fun start() = rpc.start()
    fun close() = rpc.close()

    /** The last `available_commands_update` per session; it can arrive before the session id is known. */
    val commands = java.util.concurrent.ConcurrentHashMap<String, List<AcpCommand>>()

    /** The agent takes images in prompts (its model sees them): `promptCapabilities.image`. */
    @Volatile var imagePrompts: Boolean = false
        private set

    suspend fun initialize(): JsonObject = rpc.request(
        "initialize",
        buildJsonObject {
            put("protocolVersion", 1)
            putJsonObject("clientCapabilities") {
                putJsonObject("fs") { put("readTextFile", false); put("writeTextFile", false) }
                put("terminal", false)
            }
            putJsonObject("clientInfo") { put("name", "kiln"); put("version", "0.1.0") }
        },
    ).jsonObject.also { imagePrompts = promptTakesImages(it) }

    suspend fun newSession(cwd: String, mcp: List<HttpMcpServer>): NewSession {
        val r = rpc.request("session/new", sessionParams(cwd, mcp)).jsonObject
        return NewSession(r["sessionId"]!!.jsonPrimitive.content, parseConfigOptions(r["configOptions"]))
    }

    suspend fun resumeSession(sessionId: String, cwd: String, mcp: List<HttpMcpServer>): NewSession {
        val params = JsonObject(sessionParams(cwd, mcp) + ("sessionId" to JsonPrimitive(sessionId)))
        val r = rpc.request("session/resume", params).jsonObject
        return NewSession(sessionId, parseConfigOptions(r["configOptions"]))
    }

    /** Sets one config option (applies from the agent's next model step); returns every option's new state. */
    suspend fun setConfigOption(sessionId: String, configId: String, value: String): List<ConfigOption> {
        val r = rpc.request("session/set_config_option", buildJsonObject {
            put("sessionId", sessionId); put("configId", configId); put("value", value)
        }).jsonObject
        return parseConfigOptions(r["configOptions"])
    }

    /** Sends one prompt; returns the stop reason once the turn (and everything it started) is done. */
    suspend fun prompt(sessionId: String, text: String, images: List<AcpImage> = emptyList()): String {
        val r = rpc.request("session/prompt", promptParams(sessionId, text, images)).jsonObject
        return r["stopReason"]?.jsonPrimitive?.contentOrNull ?: "end_turn"
    }

    suspend fun cancel(sessionId: String) = rpc.notify("session/cancel", buildJsonObject { put("sessionId", sessionId) })

    suspend fun closeSession(sessionId: String) {
        runCatching { rpc.request("session/close", buildJsonObject { put("sessionId", sessionId) }) }
    }

    private fun sessionParams(cwd: String, mcp: List<HttpMcpServer>) = buildJsonObject {
        put("cwd", cwd)
        put("mcpServers", buildJsonArray {
            mcp.forEach { s ->
                addJsonObject {
                    put("type", "http")
                    put("name", s.name)
                    put("url", s.url)
                    putJsonArray("headers") {
                        s.headers.forEach { (k, v) -> addJsonObject { put("name", k); put("value", v) } }
                    }
                }
            }
        })
    }

    private suspend fun handleNotification(method: String, params: JsonObject) {
        if (method == "_kiln/stream") {
            val sid = params["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
            onUpdate(sid, AcpUpdate.Live(LiveReply.parse(params)))
            return
        }
        if (method != "session/update") return
        val sessionId = params["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
        val update = params["update"] as? JsonObject ?: return
        val parsed = parseUpdate(update)
        if (parsed is AcpUpdate.Commands) commands[sessionId] = parsed.commands
        onUpdate(sessionId, parsed)
    }

    private suspend fun handleRequest(method: String, params: JsonObject): JsonElement = when (method) {
        "session/request_permission" -> {
            val req = parsePermission(params)
            val chosen = onPermission(req)
            buildJsonObject {
                putJsonObject("outcome") {
                    if (chosen == null) put("outcome", "cancelled")
                    else { put("outcome", "selected"); put("optionId", chosen) }
                }
            }
        }
        else -> throw RpcError(-32601, "method not supported by Kiln: $method")
    }

    companion object {
        /** The model's own id for the status line: values are JSON arrays like ["provider","model"]. */
        fun modelLabel(options: List<ConfigOption>): String? {
            val current = options.firstOrNull { it.id == "model" }?.current ?: return null
            return runCatching { KilnJson.parseToJsonElement(current).jsonArray.last().jsonPrimitive.content }.getOrDefault(current)
        }

        /** ACP `configOptions` of type select; choices may be flat or grouped (`{group, name, options}`). */
        fun parseConfigOptions(e: JsonElement?): List<ConfigOption> = (e as? JsonArray).orEmpty().mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            if (o["type"]?.jsonPrimitive?.contentOrNull.let { it != null && it != "select" }) return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val choices = (o["options"] as? JsonArray).orEmpty().flatMap { c ->
                val co = c as? JsonObject ?: return@flatMap emptyList()
                val nested = co["options"] as? JsonArray
                if (nested != null) {
                    val group = co["name"]?.jsonPrimitive?.contentOrNull ?: co["group"]?.jsonPrimitive?.contentOrNull
                    nested.mapNotNull { (it as? JsonObject)?.let { n -> choice(n, group) } }
                } else listOfNotNull(choice(co, null))
            }
            ConfigOption(
                id = id,
                name = o["name"]?.jsonPrimitive?.contentOrNull ?: id,
                current = o["currentValue"]?.jsonPrimitive?.contentOrNull ?: "",
                choices = choices,
            )
        }

        private fun choice(o: JsonObject, group: String?): ConfigChoice? {
            val value = o["value"]?.jsonPrimitive?.contentOrNull ?: return null
            return ConfigChoice(value, o["name"]?.jsonPrimitive?.contentOrNull ?: value, group)
        }

        /** `session/prompt` params: the text, then each image as an ACP image block (base64). */
        fun promptParams(sessionId: String, text: String, images: List<AcpImage>) = buildJsonObject {
            put("sessionId", sessionId)
            putJsonArray("prompt") {
                if (text.isNotEmpty() || images.isEmpty()) addJsonObject { put("type", "text"); put("text", text) }
                images.forEach { i -> addJsonObject { put("type", "image"); put("mimeType", i.mimeType); put("data", i.base64) } }
            }
        }

        fun promptTakesImages(init: JsonObject): Boolean =
            ((init["agentCapabilities"] as? JsonObject)?.get("promptCapabilities") as? JsonObject)
                ?.get("image")?.jsonPrimitive?.booleanOrNull == true

        fun parseUpdate(u: JsonObject): AcpUpdate {
            val kind = u["sessionUpdate"]?.jsonPrimitive?.contentOrNull ?: "unknown"
            fun text(): String = (u["content"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull ?: ""
            val messageId = u["messageId"]?.jsonPrimitive?.contentOrNull
            return when (kind) {
                "agent_message_chunk" -> {
                    val cmd = ((u["_meta"] as? JsonObject)?.get("kiln") as? JsonObject)
                    val name = cmd?.get("command")?.jsonPrimitive?.contentOrNull
                    if (name != null) AcpUpdate.CommandResult(name, text(), cmd["kind"]?.jsonPrimitive?.contentOrNull == "error")
                    else AcpUpdate.MessageChunk(messageId, text())
                }
                "available_commands_update" -> AcpUpdate.Commands(
                    (u["availableCommands"] as? JsonArray).orEmpty().mapNotNull { e ->
                        val o = e as? JsonObject ?: return@mapNotNull null
                        AcpCommand(
                            o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                            o["description"]?.jsonPrimitive?.contentOrNull ?: "",
                            ((o["input"] as? JsonObject)?.get("hint"))?.jsonPrimitive?.contentOrNull,
                        )
                    },
                )
                "agent_thought_chunk" -> AcpUpdate.ThoughtChunk(messageId, text())
                "tool_call" -> AcpUpdate.ToolCall(
                    id = u["toolCallId"]?.jsonPrimitive?.contentOrNull ?: "",
                    title = u["title"]?.jsonPrimitive?.contentOrNull ?: "tool",
                    kind = u["kind"]?.jsonPrimitive?.contentOrNull ?: "other",
                    status = u["status"]?.jsonPrimitive?.contentOrNull ?: "pending",
                    input = u["rawInput"],
                )
                "tool_call_update" -> AcpUpdate.ToolCallUpdate(
                    id = u["toolCallId"]?.jsonPrimitive?.contentOrNull ?: "",
                    status = u["status"]?.jsonPrimitive?.contentOrNull,
                    output = toolContentText(u["content"]),
                    title = u["title"]?.jsonPrimitive?.contentOrNull,
                )
                "plan" -> AcpUpdate.Plan(
                    (u["entries"] as? JsonArray).orEmpty().mapNotNull { e ->
                        val o = e as? JsonObject ?: return@mapNotNull null
                        PlanEntry(
                            o["content"]?.jsonPrimitive?.contentOrNull ?: "",
                            o["status"]?.jsonPrimitive?.contentOrNull ?: "pending",
                        )
                    },
                )
                "usage_update" -> AcpUpdate.Usage(
                    u["used"]?.jsonPrimitive?.intOrNull ?: 0,
                    u["size"]?.jsonPrimitive?.intOrNull ?: 0,
                )
                "config_option_update" -> AcpUpdate.ConfigOptions(parseConfigOptions(u["configOptions"]))
                else -> AcpUpdate.Other(kind, u)
            }
        }

        /** Tool call content: a list of `{type:"content", content:{type:"text", text}}` (or diffs). */
        fun toolContentText(content: JsonElement?): String? {
            val arr = content as? JsonArray ?: return null
            val parts = arr.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                when (o["type"]?.jsonPrimitive?.contentOrNull) {
                    "content" -> (o["content"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                    "diff" -> "edited ${o["path"]?.jsonPrimitive?.contentOrNull ?: "a file"}"
                    else -> null
                }
            }
            return if (parts.isEmpty()) null else parts.joinToString("\n")
        }

        fun parsePermission(p: JsonObject): PermissionRequest {
            val tc = p["toolCall"] as? JsonObject
            return PermissionRequest(
                sessionId = p["sessionId"]?.jsonPrimitive?.contentOrNull ?: "",
                toolCallId = tc?.get("toolCallId")?.jsonPrimitive?.contentOrNull,
                title = tc?.get("title")?.jsonPrimitive?.contentOrNull ?: "The agent wants to use a tool",
                input = tc?.get("rawInput"),
                options = (p["options"] as? JsonArray).orEmpty().mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    PermissionOption(
                        id = o["optionId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                        name = o["name"]?.jsonPrimitive?.contentOrNull ?: "",
                        kind = o["kind"]?.jsonPrimitive?.contentOrNull ?: "allow_once",
                    )
                },
            )
        }
    }
}
