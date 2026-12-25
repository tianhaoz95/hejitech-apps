package com.hejitech.kiln.core.mcp

import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** What a tool call returns to the agent. */
data class ToolResult(val text: String, val isError: Boolean = false) {
    companion object {
        fun ok(text: String) = ToolResult(text)
        fun error(text: String) = ToolResult(text, isError = true)
    }
}

class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val handler: suspend (args: JsonObject) -> ToolResult,
)

/**
 * The protocol half of Kiln's MCP server: JSON-RPC messages in, JSON-RPC messages out, no
 * transport. The app serves it over Streamable HTTP on 127.0.0.1 (one POST per message, JSON
 * responses); dsh mounts it per session. Supports initialize, ping, tools/list and tools/call.
 */
class McpServer(
    private val name: String,
    private val version: String,
    private val instructions: String,
    private val tools: () -> List<McpTool>,
) {
    /** Handles one message (or a batch). Returns the response body, or null when there is none (notifications). */
    suspend fun handle(body: String): String? {
        val parsed = runCatching { KilnJson.parseToJsonElement(body) }.getOrElse {
            return error(JsonNull, -32700, "parse error").toString()
        }
        return when (parsed) {
            is JsonArray -> {
                val replies = parsed.mapNotNull { (it as? JsonObject)?.let { m -> handleOne(m) } }
                if (replies.isEmpty()) null else JsonArray(replies).toString()
            }
            is JsonObject -> handleOne(parsed)?.toString()
            else -> error(JsonNull, -32600, "invalid request").toString()
        }
    }

    private suspend fun handleOne(msg: JsonObject): JsonObject? {
        val id = msg["id"]
        val method = msg["method"]?.jsonPrimitive?.contentOrNull ?: return null
        if (id == null || id is JsonNull) return null // notifications (initialized, cancelled, …)
        val params = msg["params"] as? JsonObject ?: JsonObject(emptyMap())
        return try {
            result(id, dispatch(method, params))
        } catch (e: McpError) {
            error(id, e.code, e.message)
        } catch (t: Throwable) {
            error(id, -32603, t.message ?: t.toString())
        }
    }

    private suspend fun dispatch(method: String, params: JsonObject): JsonElement = when (method) {
        "initialize" -> buildJsonObject {
            val asked = params["protocolVersion"]?.jsonPrimitive?.contentOrNull
            put("protocolVersion", if (asked != null && asked in SUPPORTED) asked else SUPPORTED.first())
            putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
            putJsonObject("serverInfo") { put("name", name); put("version", version) }
            put("instructions", instructions)
        }
        "ping" -> JsonObject(emptyMap())
        "tools/list" -> buildJsonObject {
            putJsonArray("tools") {
                tools().forEach { t ->
                    addJsonObject {
                        put("name", t.name)
                        put("description", t.description)
                        put("inputSchema", t.inputSchema)
                    }
                }
            }
        }
        "tools/call" -> {
            val toolName = params["name"]?.jsonPrimitive?.contentOrNull ?: throw McpError(-32602, "missing tool name")
            val tool = tools().firstOrNull { it.name == toolName } ?: throw McpError(-32602, "unknown tool: $toolName")
            val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
            val r = try { tool.handler(args) } catch (e: McpError) { throw e } catch (t: Throwable) {
                ToolResult.error(t.message ?: t.toString())
            }
            buildJsonObject {
                putJsonArray("content") { addJsonObject { put("type", "text"); put("text", r.text) } }
                put("isError", r.isError)
            }
        }
        else -> throw McpError(-32601, "method not found: $method")
    }

    private fun result(id: JsonElement, r: JsonElement) = buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", r) }
    private fun error(id: JsonElement, code: Int, message: String) = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", id)
        putJsonObject("error") { put("code", code); put("message", message) }
    }

    companion object {
        val SUPPORTED = listOf("2025-06-18", "2025-03-26", "2024-11-05", "2025-11-25")
    }
}

class McpError(val code: Int, override val message: String) : Exception(message)

/** Small helpers for declaring tool input schemas. */
object Schema {
    fun obj(required: List<String> = emptyList(), props: Map<String, JsonObject>): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { props.forEach { (k, v) -> put(k, v) } }
        putJsonArray("required") { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        put("additionalProperties", false)
    }
    fun str(desc: String) = buildJsonObject { put("type", "string"); put("description", desc) }
    fun num(desc: String) = buildJsonObject { put("type", "number"); put("description", desc) }
    fun int(desc: String) = buildJsonObject { put("type", "integer"); put("description", desc) }
    fun bool(desc: String) = buildJsonObject { put("type", "boolean"); put("description", desc) }
    fun enum(desc: String, values: List<String>) = buildJsonObject {
        put("type", "string"); put("description", desc)
        putJsonArray("enum") { values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
    }
    fun any(desc: String) = buildJsonObject { put("description", desc) }
    fun arr(items: JsonObject, desc: String) = buildJsonObject { put("type", "array"); put("description", desc); put("items", items) }
}

fun JsonObject.str(key: String): String? = this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.parseObject(text: String): JsonObject = KilnJson.parseToJsonElement(text).jsonObject
