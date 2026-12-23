package com.hejitech.kiln.connectors

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.hejitech.kiln.core.acp.HttpMcpServer
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.runtime.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/** Tokens from signing in to a connector (MCP authorization: OAuth 2.1, PKCE, dynamic client registration). */
@Serializable
data class OAuthTokens(
    val clientId: String,
    val clientSecret: String? = null,
    val tokenEndpoint: String,
    val accessToken: String,
    val refreshToken: String? = null,
    /** Epoch ms; 0 = no expiry given. */
    val expiresAt: Long = 0,
)

/** A remote MCP server the person added (decision #31). Kept encrypted on the phone. */
@Serializable
data class Connector(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    /** A token the person pasted (sent as `Authorization: Bearer …`), or empty. */
    val token: String = "",
    val oauth: OAuthTokens? = null,
)

/** What the last check of a connector found. */
data class ConnectorStatus(val state: State, val detail: String = "", val tools: Int = 0) {
    enum class State { Unknown, Checking, Ready, NeedsSignIn, Unreachable }
}

/**
 * The person's connectors: remote MCP servers (Streamable HTTP) handed to dsh with Origami's own
 * `kiln` server when a conversation starts, the way the desktop dsh's MCP manager does. dsh's MCP
 * client does the talking; Origami keeps the list (encrypted with the Keystore key), checks each
 * server answers before a session (one dead server mustn't stop the agent), refreshes sign-ins,
 * and runs sign-in itself: the browser, then a loopback redirect on 127.0.0.1 (RFC 8252).
 */
class Connectors(private val context: Context, private val settings: SettingsStore) {
    private val prefs = context.getSharedPreferences("kiln-connectors", Context.MODE_PRIVATE)
    private val _list = MutableStateFlow(load())
    val list: StateFlow<List<Connector>> = _list.asStateFlow()
    private val _status = MutableStateFlow<Map<String, ConnectorStatus>>(emptyMap())
    val status: StateFlow<Map<String, ConnectorStatus>> = _status.asStateFlow()

    private fun load(): List<Connector> = runCatching {
        KilnJson.decodeFromString(ListSerializer(Connector.serializer()), settings.unseal(prefs.getString("list", null)).ifEmpty { "[]" })
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(next: List<Connector>) {
        _list.value = next
        prefs.edit().putString("list", settings.seal(KilnJson.encodeToString(ListSerializer(Connector.serializer()), next))).apply()
    }

    private fun update(id: String, f: (Connector) -> Connector) = save(_list.value.map { if (it.id == id) f(it) else it })
    private fun setStatus(id: String, s: ConnectorStatus) { _status.value = _status.value + (id to s) }

    /** Adds a connector; its name becomes the tool prefix the agent sees, so it's made unique and plain. */
    fun add(name: String, url: String, token: String): Connector {
        val base = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "connector" }.take(24)
        val taken = _list.value.map { it.id }.toSet() + RESERVED
        val id = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { it !in taken }
        return Connector(id, name.trim().ifEmpty { id }, url.trim(), token = token.trim()).also { save(_list.value + it) }
    }

    fun remove(id: String) { save(_list.value.filter { it.id != id }); _status.value = _status.value - id }
    fun setEnabled(id: String, on: Boolean) = update(id) { it.copy(enabled = on) }
    fun signOut(id: String) = update(id) { it.copy(oauth = null) }

    private fun headers(c: Connector): Map<String, String> = when {
        c.oauth != null -> mapOf("Authorization" to "Bearer ${c.oauth.accessToken}")
        c.token.isNotEmpty() -> mapOf("Authorization" to "Bearer ${c.token}")
        else -> emptyMap()
    }

    /**
     * The servers for a new or resumed session: the enabled connectors that answered, with fresh
     * sign-ins. Checked in parallel, a few seconds at most.
     */
    suspend fun forSession(): List<HttpMcpServer> = coroutineScope {
        _list.value.filter { it.enabled }.map { c ->
            async { if (check(c.id).state == ConnectorStatus.State.Ready) _list.value.first { it.id == c.id } else null }
        }.awaitAll().filterNotNull().map { HttpMcpServer(it.id, it.url, headers(it)) }
    }

    /** Refreshes the sign-in if it's about to expire, then asks the server for its tools. */
    suspend fun check(id: String): ConnectorStatus = withContext(Dispatchers.IO) {
        var c = _list.value.firstOrNull { it.id == id } ?: return@withContext ConnectorStatus(ConnectorStatus.State.Unknown)
        setStatus(id, ConnectorStatus(ConnectorStatus.State.Checking))
        c.oauth?.let { o ->
            if (o.expiresAt in 1..(System.currentTimeMillis() + 60_000) && o.refreshToken != null) {
                runCatching { refresh(o) }.onSuccess { t -> update(id) { it.copy(oauth = t) }; c = c.copy(oauth = t) }
                    .onFailure { Log.w(TAG, "refresh failed for $id", it) }
            }
        }
        val s = withTimeoutOrNull(8_000) { probe(c.url, headers(c)) } ?: ConnectorStatus(ConnectorStatus.State.Unreachable, "no answer in 8 s")
        setStatus(id, s); s
    }

    // --- MCP over HTTP: just enough to check a server ---

    private class Reply(val code: Int, val body: String, val headers: Map<String, String>)

    private fun post(url: String, body: String, headers: Map<String, String>, form: Boolean = false): Reply {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 6_000; conn.readTimeout = 8_000
        conn.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
        conn.setRequestProperty("Accept", if (form) "application/json" else "application/json, text/event-stream")
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val text = runCatching { (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { r ->
            // A Streamable HTTP reply may be an event stream: read until the first message.
            if (conn.contentType?.startsWith("text/event-stream") == true) generateSequence { r.readLine() }.firstOrNull { it.startsWith("data:") }?.removePrefix("data:")?.trim() ?: ""
            else r.readText()
        } ?: "" }.getOrDefault("")
        val h = conn.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(", ") }
        conn.disconnect()
        return Reply(code, text, h)
    }

    private fun get(url: String): Reply {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6_000; conn.readTimeout = 8_000
        conn.setRequestProperty("Accept", "application/json")
        val code = conn.responseCode
        val text = runCatching { (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: "" }.getOrDefault("")
        conn.disconnect()
        return Reply(code, text, emptyMap())
    }

    private fun probe(url: String, auth: Map<String, String>): ConnectorStatus = try {
        val init = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"Origami","version":"1"}}}"""
        val r = post(url, init, auth)
        when {
            r.code == 401 || r.code == 403 -> ConnectorStatus(ConnectorStatus.State.NeedsSignIn, "the server wants you to sign in")
            r.code >= 400 -> ConnectorStatus(ConnectorStatus.State.Unreachable, "HTTP ${r.code}")
            else -> {
                val session = r.headers["mcp-session-id"]
                val h = auth + listOfNotNull(session?.let { "Mcp-Session-Id" to it }) + ("MCP-Protocol-Version" to "2025-06-18")
                runCatching { post(url, """{"jsonrpc":"2.0","method":"notifications/initialized"}""", h) }
                val tools = runCatching {
                    KilnJson.parseToJsonElement(post(url, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""", h).body)
                        .jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray.size
                }.getOrDefault(0)
                ConnectorStatus(ConnectorStatus.State.Ready, "", tools)
            }
        }
    } catch (e: Exception) {
        ConnectorStatus(ConnectorStatus.State.Unreachable, e.message ?: e.javaClass.simpleName)
    }

    // --- Sign-in: MCP authorization (OAuth 2.1 + PKCE + dynamic client registration) ---

    /**
     * Signs in to [id]: finds its authorization server, registers Origami as a client, opens the
     * browser, waits for the redirect to a one-off listener on 127.0.0.1, exchanges the code.
     * Returns null on success, or what went wrong.
     */
    suspend fun signIn(id: String): String? = withContext(Dispatchers.IO) {
        val c = _list.value.firstOrNull { it.id == id } ?: return@withContext "no such connector"
        try {
            val u = URL(c.url)
            val origin = "${u.protocol}://${u.authority}"
            // 1. The resource's metadata names its authorization server (RFC 9728); fall back to the origin.
            val unauth = post(c.url, """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"Origami","version":"1"}}}""", emptyMap())
            val metaUrl = Regex("resource_metadata=\"([^\"]+)\"").find(unauth.headers["www-authenticate"] ?: "")?.groupValues?.get(1)
            val resourceMeta = listOfNotNull(metaUrl, "$origin/.well-known/oauth-protected-resource${u.path.trimEnd('/')}", "$origin/.well-known/oauth-protected-resource")
                .firstNotNullOfOrNull { m -> runCatching { get(m).takeIf { it.code == 200 }?.let { KilnJson.parseToJsonElement(it.body).jsonObject } }.getOrNull() }
            val issuer = (resourceMeta?.get("authorization_servers") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull?.trimEnd('/') ?: origin
            // 2. The authorization server's metadata (RFC 8414, or OpenID's).
            val iu = URL(issuer); val io = "${iu.protocol}://${iu.authority}"; val ip = iu.path.trimEnd('/')
            val asMeta = listOf("$io/.well-known/oauth-authorization-server$ip", "$io/.well-known/openid-configuration$ip", "$issuer/.well-known/openid-configuration")
                .firstNotNullOfOrNull { m -> runCatching { get(m).takeIf { it.code == 200 }?.let { KilnJson.parseToJsonElement(it.body).jsonObject } }.getOrNull() }
                ?: return@withContext "couldn't find how to sign in to ${u.host}"
            fun field(k: String) = asMeta[k]?.jsonPrimitive?.contentOrNull
            val authorize = field("authorization_endpoint") ?: return@withContext "${u.host} has no sign-in page"
            val tokenEndpoint = field("token_endpoint") ?: return@withContext "${u.host} has no token endpoint"
            val register = field("registration_endpoint") ?: return@withContext "${u.host} doesn't let apps register themselves; paste a token instead"

            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                val redirect = "http://127.0.0.1:${server.localPort}/callback"
                // 3. Register Origami as a public client for this one redirect.
                val reg = post(register, KilnJson.encodeToString(JsonObject.serializer(), kotlinx.serialization.json.buildJsonObject {
                    put("client_name", kotlinx.serialization.json.JsonPrimitive("Origami"))
                    put("redirect_uris", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(redirect))))
                    put("grant_types", kotlinx.serialization.json.JsonArray(listOf("authorization_code", "refresh_token").map { kotlinx.serialization.json.JsonPrimitive(it) }))
                    put("response_types", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("code"))))
                    put("token_endpoint_auth_method", kotlinx.serialization.json.JsonPrimitive("none"))
                }), emptyMap())
                if (reg.code !in 200..299) return@withContext "registering with ${u.host} failed (HTTP ${reg.code})"
                val client = KilnJson.parseToJsonElement(reg.body).jsonObject
                val clientId = client["client_id"]?.jsonPrimitive?.contentOrNull ?: return@withContext "${u.host} gave no client id"
                val clientSecret = client["client_secret"]?.jsonPrimitive?.contentOrNull
                // 4. PKCE, then the browser.
                val verifier = random(48)
                val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                val state = random(16)
                val scopes = (resourceMeta?.get("scopes_supported") as? JsonArray)?.joinToString(" ") { it.jsonPrimitive.content }
                val url = Uri.parse(authorize).buildUpon()
                    .appendQueryParameter("response_type", "code").appendQueryParameter("client_id", clientId)
                    .appendQueryParameter("redirect_uri", redirect).appendQueryParameter("code_challenge", challenge)
                    .appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("state", state)
                    .appendQueryParameter("resource", c.url)
                    .apply { if (!scopes.isNullOrBlank()) appendQueryParameter("scope", scopes) }.build()
                context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                // 5. Wait for the redirect (5 minutes), answer it, come back to Origami.
                server.soTimeout = 300_000
                val query = server.accept().use { s ->
                    val line = s.getInputStream().bufferedReader().readLine() ?: ""
                    val q = line.substringAfter("?", "").substringBefore(" ")
                    val page = "<html><body style='font:18px sans-serif;padding:40px'>Signed in. You can go back to Origami.</body></html>"
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${page.toByteArray().size}\r\nConnection: close\r\n\r\n$page".toByteArray())
                    q.split('&').filter { '=' in it }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                }
                context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                    context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra("screen", "settings"))
                }
                query["error"]?.let { return@withContext "${u.host} said: ${query["error_description"] ?: it}" }
                if (query["state"] != state) return@withContext "the sign-in reply didn't match (state)"
                val code = query["code"] ?: return@withContext "no code in the sign-in reply"
                // 6. The code for tokens.
                val tokens = token(tokenEndpoint, clientId, clientSecret, mapOf(
                    "grant_type" to "authorization_code", "code" to code, "redirect_uri" to redirect,
                    "code_verifier" to verifier, "resource" to c.url,
                ))
                update(id) { it.copy(oauth = tokens) }
                check(id)
                null
            }
        } catch (e: java.net.SocketTimeoutException) {
            "sign-in timed out"
        } catch (e: Exception) {
            Log.w(TAG, "sign-in failed", e); e.message ?: e.toString()
        }
    }

    private fun refresh(o: OAuthTokens): OAuthTokens =
        token(o.tokenEndpoint, o.clientId, o.clientSecret, mapOf("grant_type" to "refresh_token", "refresh_token" to o.refreshToken!!))
            .let { if (it.refreshToken == null) it.copy(refreshToken = o.refreshToken) else it }

    private fun token(endpoint: String, clientId: String, secret: String?, params: Map<String, String>): OAuthTokens {
        val form = (params + ("client_id" to clientId) + listOfNotNull(secret?.let { "client_secret" to it }))
            .entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val r = post(endpoint, form, emptyMap(), form = true)
        val j = runCatching { KilnJson.parseToJsonElement(r.body).jsonObject }.getOrNull()
        val access = j?.get("access_token")?.jsonPrimitive?.contentOrNull
            ?: throw IllegalStateException("token request failed (HTTP ${r.code}): ${j?.get("error_description")?.jsonPrimitive?.contentOrNull ?: r.body.take(200)}")
        val expires = j["expires_in"]?.jsonPrimitive?.longOrNull
        return OAuthTokens(clientId, secret, endpoint, access, j["refresh_token"]?.jsonPrimitive?.contentOrNull,
            if (expires != null) System.currentTimeMillis() + expires * 1000 else 0)
    }

    private fun random(n: Int) = b64(ByteArray(n).also { SecureRandom().nextBytes(it) })
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    companion object {
        const val TAG = "KilnConnectors"
        /** Names dsh already uses for Origami's own server. */
        val RESERVED = setOf("kiln", "origami")
    }
}
