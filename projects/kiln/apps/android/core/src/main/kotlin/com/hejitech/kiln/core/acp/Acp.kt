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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.InputStream
import java.io.OutputStream

/** An MCP server the agent should mount for a session (ACP `McpServer`, the HTTP variant). */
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
    data class Other(val kind: String, val raw: JsonObject) : AcpUpdate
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

data class NewSession(val sessionId: String, val modelLabel: String?)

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
    ).jsonObject

    suspend fun newSession(cwd: String, mcp: List<HttpMcpServer>): NewSession {
        val r = rpc.request("session/new", sessionParams(cwd, mcp)).jsonObject
        return NewSession(r["sessionId"]!!.jsonPrimitive.content, modelLabel(r))
    }

    suspend fun resumeSession(sessionId: String, cwd: String, mcp: List<HttpMcpServer>): NewSession {
        val params = JsonObject(sessionParams(cwd, mcp) + ("sessionId" to JsonPrimitive(sessionId)))
        val r = rpc.request("session/resume", params).jsonObject
        return NewSession(sessionId, modelLabel(r))
    }

    /** Sends one prompt; returns the stop reason once the turn (and everything it started) is done. */
    suspend fun prompt(sessionId: String, text: String): String {
        val r = rpc.request(
            "session/prompt",
            buildJsonObject {
                put("sessionId", sessionId)
                putJsonArray("prompt") { addJsonObject { put("type", "text"); put("text", text) } }
            },
        ).jsonObject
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

    private fun modelLabel(r: JsonObject): String? {
        val opt = (r["configOptions"] as? JsonArray)?.firstOrNull {
            (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull == "model"
        }?.jsonObject ?: return null
        val current = opt["currentValue"]?.jsonPrimitive?.contentOrNull ?: return null
        // Values are JSON arrays like ["provider","model"]; show the model.
        return runCatching { KilnJson.parseToJsonElement(current).jsonArray.last().jsonPrimitive.content }.getOrDefault(current)
    }

    private suspend fun handleNotification(method: String, params: JsonObject) {
        if (method != "session/update") return
        val sessionId = params["sessionId"]?.jsonPrimitive?.contentOrNull ?: return
        val update = params["update"] as? JsonObject ?: return
        onUpdate(sessionId, parseUpdate(update))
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
        fun parseUpdate(u: JsonObject): AcpUpdate {
            val kind = u["sessionUpdate"]?.jsonPrimitive?.contentOrNull ?: "unknown"
            fun text(): String = (u["content"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull ?: ""
            val messageId = u["messageId"]?.jsonPrimitive?.contentOrNull
            return when (kind) {
                "agent_message_chunk" -> AcpUpdate.MessageChunk(messageId, text())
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
