package com.hejitech.kiln.mcp

import android.util.Log
import com.hejitech.kiln.core.mcp.McpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * Kiln's MCP server over Streamable HTTP, bound to 127.0.0.1 on a random port: POST /mcp with one
 * JSON-RPC message, answered with `application/json` (202 for notifications); a tool call, which can
 * wait on the person, as an event stream (see [stream]). Only the agent
 * runtime knows the port and the bearer token (passed in session/new); every other local app is
 * refused. Plain HTTP/1.1 with keep-alive; no TLS (the traffic never leaves the loopback device).
 */
class McpHttpServer(private val server: McpServer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort
    val token: String = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    val url get() = "http://127.0.0.1:$port/mcp"

    fun start() {
        scope.launch {
            while (isActive) {
                val s = runCatching { socket.accept() }.getOrNull() ?: break
                launch { runCatching { serve(s) }.onFailure { Log.w("KilnMcp", "connection: ${it.message}") } }
            }
        }
    }

    fun stop() {
        runCatching { socket.close() }
        scope.cancel()
    }

    private fun serve(s: Socket) = s.use { sock ->
        sock.soTimeout = 5 * 60 * 1000
        val input = BufferedInputStream(sock.getInputStream())
        val out = sock.getOutputStream()
        while (true) {
            val requestLine = readLine(input) ?: return
            if (requestLine.isEmpty()) continue
            val (method, path) = requestLine.split(" ").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
            val headers = mutableMapOf<String, String>()
            while (true) {
                val h = readLine(input) ?: return
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase(Locale.ROOT)] = h.substring(i + 1).trim()
            }
            val body = readBody(input, headers)
            val keepAlive = headers["connection"]?.lowercase(Locale.ROOT) != "close"
            when {
                path.substringBefore('?') != "/mcp" -> respond(out, 404, null, keepAlive)
                !authorized(headers["authorization"]) -> respond(out, 401, """{"error":"unauthorized"}""", keepAlive)
                method == "POST" -> {
                    val text = body.decodeToString()
                    Log.i("KilnMcp", Regex("\"method\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1) +
                        (Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)?.let { " $it" } ?: ""))
                    if (text.contains("\"tools/call\"") && headers["accept"]?.contains("text/event-stream") == true) {
                        stream(out, text)
                        return
                    }
                    val reply = runBlocking { server.handle(text) }
                    if (reply == null) respond(out, 202, null, keepAlive) else respond(out, 200, reply, keepAlive)
                }
                method == "DELETE" -> respond(out, 200, null, keepAlive)
                // No server-initiated stream: clients fall back to plain request/response.
                else -> respond(out, 405, null, keepAlive, extra = "Allow: POST, DELETE\r\n")
            }
            if (!keepAlive) return
        }
    }

    /**
     * A tool call answered as an event stream (decision #58): the headers go out at once and a
     * comment every [KEEP_ALIVE_MS], so the agent's HTTP client (Node's: no headers for 5 minutes
     * is an error) waits as long as the tool does, an approval sheet included. A keep-alive that
     * can't be written means the agent stopped waiting: the call is cancelled, and with it any
     * approval sheet it had open. The connection closes after the reply.
     */
    private fun stream(out: OutputStream, text: String) {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-cache\r\n" +
            "Connection: close\r\n\r\n").toByteArray())
        out.flush()
        val call = scope.async { server.handle(text) }
        runBlocking {
            while (!call.isCompleted) {
                kotlinx.coroutines.withTimeoutOrNull(KEEP_ALIVE_MS) { call.join() }
                if (call.isCompleted) break
                val alive = runCatching { out.write(": keep-alive\n\n".toByteArray()); out.flush() }.isSuccess
                if (!alive) { Log.i("KilnMcp", "agent stopped waiting: tool call cancelled"); call.cancel(); return@runBlocking }
            }
            val reply = runCatching { call.await() }.getOrNull() ?: return@runBlocking
            runCatching { out.write("event: message\ndata: $reply\n\n".toByteArray()); out.flush() }
        }
    }

    private fun authorized(header: String?): Boolean {
        val given = header?.removePrefix("Bearer ")?.trim() ?: return false
        return MessageDigest.isEqual(given.toByteArray(), token.toByteArray())
    }

    private fun respond(out: OutputStream, code: Int, body: String?, keepAlive: Boolean, extra: String = "") {
        val bytes = body?.toByteArray() ?: ByteArray(0)
        val reason = when (code) { 200 -> "OK"; 202 -> "Accepted"; 401 -> "Unauthorized"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; else -> "Error" }
        val head = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            if (body != null) append("Content-Type: application/json\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: ${if (keepAlive) "keep-alive" else "close"}\r\n")
            append(extra)
            append("\r\n")
        }
        out.write(head.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString(Charsets.ISO_8859_1.name())
            if (b == '\n'.code) return buf.toString(Charsets.ISO_8859_1.name()).trimEnd('\r')
            buf.write(b)
            if (buf.size() > 16_384) return null
        }
    }

    private fun readBody(input: InputStream, headers: Map<String, String>): ByteArray {
        if (headers["transfer-encoding"]?.lowercase(Locale.ROOT)?.contains("chunked") == true) {
            val out = ByteArrayOutputStream()
            while (true) {
                val size = readLine(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: return out.toByteArray()
                if (size == 0) { readLine(input); return out.toByteArray() }
                out.write(input.readNBytes(size))
                readLine(input)
                if (out.size() > MAX_BODY) return out.toByteArray()
            }
        }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        return input.readNBytes(len.coerceAtMost(MAX_BODY))
    }

    private companion object { const val MAX_BODY = 4 * 1024 * 1024; const val KEEP_ALIVE_MS = 15_000L }
}
