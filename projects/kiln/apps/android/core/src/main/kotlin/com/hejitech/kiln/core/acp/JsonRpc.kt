package com.hejitech.kiln.core.acp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

val KilnJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

class RpcError(val code: Int, override val message: String, val data: JsonElement? = null) :
    Exception("$message (code $code)${data?.let { ": $it" } ?: ""}")

/**
 * Newline-delimited JSON-RPC 2.0 over a pair of streams: what ACP uses over a child process's
 * stdio. One reader coroutine dispatches responses to waiting [request] calls, and requests and
 * notifications from the peer to [onRequest] / [onNotification].
 */
class JsonRpcConnection(
    input: InputStream,
    private val output: OutputStream,
    private val scope: CoroutineScope,
    private val onRequest: suspend (method: String, params: JsonObject) -> JsonElement,
    private val onNotification: suspend (method: String, params: JsonObject) -> Unit,
    private val onClosed: (Throwable?) -> Unit = {},
) {
    private val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    private val writeLock = Mutex()
    private var readJob: Job? = null

    /**
     * Notifications and responses, in the order they arrived (#123). A turn's last update must be
     * handled before its `session/prompt` response completes, or the caller sees the turn end
     * without its answer; and two updates must never run out of order. Requests from the peer
     * don't wait here: an approval can take minutes.
     */
    private val inbox = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    fun start() {
        scope.launch { for (job in inbox) job() }
        readJob = scope.launch(Dispatchers.IO) {
            var failure: Throwable? = null
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val msg = runCatching { KilnJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                    dispatch(msg)
                }
            } catch (t: Throwable) {
                failure = t
            }
            val closed = RpcError(-32000, "connection closed")
            pending.values.forEach { it.completeExceptionally(failure ?: closed) }
            pending.clear()
            inbox.close()
            onClosed(failure)
        }
    }

    private fun dispatch(msg: JsonObject) {
        val method = msg["method"]?.jsonPrimitive?.contentOrNull
        val id = msg["id"]
        if (method == null) {
            val key = (id as? JsonPrimitive)?.longOrNull ?: return
            val waiter = pending.remove(key) ?: return
            val error = msg["error"] as? JsonObject
            inbox.trySend {
                if (error != null) {
                    waiter.completeExceptionally(
                        RpcError(
                            error["code"]?.jsonPrimitive?.int ?: -32603,
                            error["message"]?.jsonPrimitive?.contentOrNull ?: "error",
                            error["data"],
                        ),
                    )
                } else {
                    waiter.complete(msg["result"] ?: JsonNull)
                }
            }
            return
        }
        val params = msg["params"] as? JsonObject ?: JsonObject(emptyMap())
        if (id == null || id is JsonNull) {
            inbox.trySend { runCatching { onNotification(method, params) } }
            return
        }
        scope.launch {
            val reply = try {
                val result = onRequest(method, params)
                buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", result) }
            } catch (e: RpcError) {
                errorReply(id, e.code, e.message)
            } catch (t: Throwable) {
                errorReply(id, -32603, t.message ?: t.toString())
            }
            write(reply)
        }
    }

    private fun errorReply(id: JsonElement, code: Int, message: String) = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", id)
        put("error", buildJsonObject { put("code", code); put("message", message) })
    }

    private suspend fun write(obj: JsonObject) = writeLock.withLock {
        withContext(Dispatchers.IO) {
            output.write((obj.toString() + "\n").toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

    suspend fun request(method: String, params: JsonObject): JsonElement {
        val id = nextId.getAndIncrement()
        val waiter = CompletableDeferred<JsonElement>()
        pending[id] = waiter
        try {
            write(buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params) })
        } catch (t: Throwable) {
            pending.remove(id)
            throw t
        }
        return waiter.await()
    }

    suspend fun notify(method: String, params: JsonObject) =
        write(buildJsonObject { put("jsonrpc", "2.0"); put("method", method); put("params", params) })

    fun close() {
        readJob?.cancel()
        runCatching { output.close() }
    }
}
