package com.hejitech.folio.core.net

import com.hejitech.folio.core.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.concurrent.TimeUnit

class FolioApiException(
    val status: Int,
    val code: String?,
    override val message: String
) : IOException(message) {
    val isStale: Boolean get() = code == "stale" || status == 409
    val isSignedOut: Boolean get() = status == 401
    val isProRequired: Boolean get() = status == 402 || code == "pro_required"
}

data class OAuthStart(val url: String, val verifier: String)

/**
 * The Folio REST API and Supabase Auth (without an SDK). Sends `X-Folio-Client` (`Android` or
 * `Wear OS`) so every version, comment, and review shows where it came from.
 */
class FolioApiClient(
    val config: BackendConfig = BackendConfig.PRODUCTION,
    val clientName: String = "Android",
    private val http: OkHttpClient = defaultHttp()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = true
    }

    @Volatile
    private var session: AuthSession? = null
    private val refreshMutex = Mutex()
    var onSessionChange: ((AuthSession?) -> Unit)? = null

    val currentSession: AuthSession? get() = session

    fun restoreSession(saved: AuthSession?) {
        session = if (saved?.site == config.site) saved else null
    }

    fun adoptExternalSession(saved: AuthSession?) {
        val next = if (saved?.site == config.site) saved else null
        session = next
        onSessionChange?.invoke(next)
    }

    fun signOut() {
        session = null
        onSessionChange?.invoke(null)
    }

    // ---- Auth (Supabase PKCE + Worker Review Sign-In) ----

    fun oauthStart(provider: String = "google", redirectTo: String = "folio://login-callback"): OAuthStart {
        val verifier = randomUrlSafe(48)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
        val challenge = base64Url(digest)
        val url = "${config.supabaseUrl.trimEnd('/')}/auth/v1/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("provider", provider)
            .addQueryParameter("redirect_to", redirectTo)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "s256")
            .build()
            .toString()
        return OAuthStart(url = url, verifier = verifier)
    }

    suspend fun exchangeCode(code: String, verifier: String): AuthSession {
        val body = buildJsonObject {
            put("auth_code", code)
            put("code_verifier", verifier)
        }
        return tokenRequest("pkce", body)
    }

    suspend fun reviewSignIn(email: String, password: String): AuthSession = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        val req = Request.Builder()
            .url("${config.site.trimEnd('/')}/api/review-sign-in")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .header("X-Folio-Client", clientName)
            .build()
        executeAuth(req)
    }

    suspend fun passwordSignIn(email: String, password: String): AuthSession {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        return tokenRequest("password", body)
    }

    suspend fun refresh(): AuthSession = refreshMutex.withLock {
        val current = session ?: throw FolioApiException(401, "signed_out", "You're signed out. Sign in again.")
        if (current.expiresAtEpochMs - System.currentTimeMillis() > 60_000L) {
            return current
        }
        val body = buildJsonObject { put("refresh_token", current.refreshToken) }
        try {
            tokenRequest("refresh_token", body)
        } catch (e: FolioApiException) {
            if (e.status == 400 || e.status == 401) {
                signOut()
                throw FolioApiException(401, "signed_out", "You're signed out. Sign in again.")
            }
            throw e
        }
    }

    private suspend fun accessToken(): String? {
        val s = session ?: return null
        if (s.expiresAtEpochMs - System.currentTimeMillis() > 60_000L) return s.accessToken
        return refresh().accessToken
    }

    private suspend fun tokenRequest(grant: String, body: JsonObject): AuthSession = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${config.supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=$grant")
            .header("apikey", config.anonKey)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        executeAuth(req)
    }

    private fun executeAuth(req: Request): AuthSession {
        val resp = try {
            http.newCall(req).execute()
        } catch (e: IOException) {
            throw FolioApiException(0, "offline", "Can't reach Folio. Check your connection and try again.")
        }
        resp.use { r ->
            val raw = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = parseErrorMessage(raw) ?: if (r.code == 401) "Wrong email or password." else "Sign-in failed (${r.code})."
                throw FolioApiException(r.code, null, msg)
            }
            val parsed = parseSession(raw).copy(site = config.site)
            session = parsed
            onSessionChange?.invoke(parsed)
            return parsed
        }
    }

    private fun parseSession(raw: String): AuthSession {
        val obj = json.parseToJsonElement(raw).jsonObject
        val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
            ?: throw FolioApiException(0, "decode", "Sign-in returned something unexpected.")
        val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
            ?: throw FolioApiException(0, "decode", "Sign-in returned something unexpected.")
        val user = obj["user"]?.jsonObject
            ?: throw FolioApiException(0, "decode", "Sign-in returned something unexpected.")
        val userId = user["id"]?.jsonPrimitive?.contentOrNull
            ?: throw FolioApiException(0, "decode", "Sign-in returned something unexpected.")
        val email = user["email"]?.jsonPrimitive?.contentOrNull
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        return AuthSession(
            accessToken = access,
            refreshToken = refresh,
            userId = userId,
            email = email,
            expiresAtEpochMs = System.currentTimeMillis() + expiresIn * 1000L,
            site = config.site
        )
    }

    // ---- Artifacts ----

    suspend fun artifacts(query: String? = null, tag: String? = null): List<ArtifactSummary> {
        val q = buildMap {
            if (!query.isNullOrBlank()) put("q", query)
            if (!tag.isNullOrBlank()) put("tag", tag)
        }
        return get("api/artifacts", q)
    }

    suspend fun search(query: String, tag: String? = null): List<SearchHit> {
        val q = buildMap {
            put("q", query)
            if (!tag.isNullOrBlank()) put("tag", tag)
        }
        return get("api/search", q)
    }

    suspend fun pro(): ProStatus = get("api/pro")

    suspend fun artifact(slug: String): ArtifactDetail = get("api/artifacts/${enc(slug)}")

    suspend fun create(
        title: String,
        description: String = "",
        files: List<NewFile>,
        message: String? = null
    ): Created {
        val body = buildJsonObject {
            put("title", title)
            put("description", description)
            putJsonArray("files") {
                for (f in files) {
                    addJsonObject {
                        put("path", f.path)
                        if (f.content != null) {
                            put("content", f.content)
                        } else {
                            put("base64", Base64.getEncoder().encodeToString(f.bytes ?: ByteArray(0)))
                        }
                    }
                }
            }
            if (!message.isNullOrBlank()) put("message", message)
        }
        return send("POST", "api/artifacts", body)
    }

    suspend fun update(
        slug: String,
        title: String? = null,
        description: String? = null,
        visibility: Visibility? = null,
        tags: List<String>? = null
    ) {
        val body = buildJsonObject {
            if (title != null) put("title", title)
            if (description != null) put("description", description)
            if (visibility != null) put("visibility", visibility.apiValue)
            if (tags != null) putJsonArray("tags") { tags.forEach { add(it) } }
        }
        raw("PATCH", "api/artifacts/${enc(slug)}", emptyMap(), body)
    }

    suspend fun delete(slug: String) {
        raw("DELETE", "api/artifacts/${enc(slug)}", emptyMap(), null)
    }

    suspend fun setFavorite(slug: String, on: Boolean) {
        raw(if (on) "POST" else "DELETE", "api/artifacts/${enc(slug)}/favorite", emptyMap(), if (on) buildJsonObject {} else null)
    }

    suspend fun renderUrl(slug: String, version: Int? = null, suggestion: Int? = null): String {
        @Serializable data class Resp(val url: String)
        val q = buildMap {
            if (version != null) put("version", version.toString())
            if (suggestion != null) put("suggestion", suggestion.toString())
        }
        return get<Resp>("api/artifacts/${enc(slug)}/render", q).url
    }

    fun webUrl(slug: String): String = "${config.site.trimEnd('/')}/a/$slug"

    suspend fun versions(slug: String): List<Version> = get("api/artifacts/${enc(slug)}/versions")

    suspend fun diff(slug: String, from: Int, to: Int): VersionDiff =
        get("api/artifacts/${enc(slug)}/diff", mapOf("from" to from.toString(), "to" to to.toString()))

    suspend fun restore(slug: String, version: Int): Int {
        @Serializable data class Resp(val version: Int)
        return send<Resp>("POST", "api/artifacts/${enc(slug)}/restore", buildJsonObject { put("version", version) }).version
    }

    suspend fun fork(slug: String, version: Int? = null): Created {
        val body = buildJsonObject { if (version != null) put("version", version) }
        return send("POST", "api/artifacts/${enc(slug)}/fork", body)
    }

    suspend fun file(slug: String, path: String, version: Int? = null): String {
        @Serializable data class Resp(val content: String? = null)
        val q = buildMap {
            put("path", path)
            if (version != null) put("version", version.toString())
        }
        return get<Resp>("api/artifacts/${enc(slug)}/file", q).content.orEmpty()
    }

    suspend fun snapshot(slug: String, version: Int? = null): ByteArray {
        val q = if (version != null) mapOf("version" to version.toString()) else emptyMap()
        return rawBytes("GET", "api/artifacts/${enc(slug)}/snapshot", q, null)
    }

    suspend fun exportZipBytes(slug: String, version: Int): ByteArray =
        rawBytes("GET", "api/artifacts/${enc(slug)}/export.zip", mapOf("version" to version.toString()), null)

    // ---- Suggestions ----

    suspend fun suggestions(slug: String, status: String = "all"): List<Suggestion> =
        get("api/artifacts/${enc(slug)}/suggestions", mapOf("status" to status))

    suspend fun suggestion(slug: String, number: Int): SuggestionDetail =
        get("api/artifacts/${enc(slug)}/suggestions/$number")

    suspend fun review(slug: String, number: Int, accept: Boolean, note: String? = null): Int? {
        @Serializable data class Resp(val status: String = "", val version: Int? = null)
        val body = buildJsonObject {
            put("decision", if (accept) "accept" else "reject")
            if (!note.isNullOrBlank()) put("note", note)
        }
        return send<Resp>("POST", "api/artifacts/${enc(slug)}/suggestions/$number/review", body).version
    }

    // ---- Comments ----

    suspend fun comments(slug: String, resolved: Boolean = false, suggestion: Int? = null): List<Comment> {
        val q = buildMap {
            if (resolved) put("resolved", "1")
            if (suggestion != null) put("suggestion", suggestion.toString())
        }
        return get("api/artifacts/${enc(slug)}/comments", q)
    }

    suspend fun comment(
        slug: String,
        bodyText: String,
        path: String? = null,
        anchor: CommentAnchor? = null,
        version: Int? = null,
        suggestion: Int? = null,
        replyTo: String? = null
    ): Comment {
        val body = buildJsonObject {
            put("body", bodyText)
            if (path != null) put("path", path)
            if (anchor != null && !anchor.isEmpty) {
                putJsonObject("anchor") {
                    if (!anchor.selector.isNullOrBlank()) put("selector", anchor.selector)
                    if (!anchor.text.isNullOrBlank()) put("text", anchor.text)
                    if (anchor.line != null) put("line", anchor.line)
                    if (anchor.endLine != null) put("end_line", anchor.endLine)
                }
            }
            if (version != null) put("version", version)
            if (suggestion != null) put("suggestion", suggestion)
            if (replyTo != null) put("reply_to", replyTo)
        }
        return send("POST", "api/artifacts/${enc(slug)}/comments", body)
    }

    suspend fun resolve(slug: String, commentId: String, resolved: Boolean = true) {
        raw("POST", "api/artifacts/${enc(slug)}/comments/$commentId/resolve", emptyMap(), buildJsonObject { put("resolved", resolved) })
    }

    // ---- Activity ----

    suspend fun activity(since: Instant? = null): List<ActivityEvent> {
        val q = if (since != null) mapOf("since" to since.toString()) else emptyMap()
        return get("api/activity", q)
    }

    suspend fun events(slug: String, after: Int = 0): EventPage =
        get("api/artifacts/${enc(slug)}/events", mapOf("after" to after.toString()))

    // ---- Sharing ----

    suspend fun sharing(slug: String): Sharing = get("api/artifacts/${enc(slug)}/sharing")

    suspend fun invite(slug: String, role: Role, days: Int? = 14): NewInvite {
        val body = buildJsonObject {
            put("role", role.apiValue)
            if (days != null) put("expires_in_days", days)
        }
        return send("POST", "api/artifacts/${enc(slug)}/invites", body)
    }

    suspend fun revokeInvite(slug: String, id: String) {
        raw("DELETE", "api/artifacts/${enc(slug)}/invites/$id", emptyMap(), null)
    }

    suspend fun removeMember(slug: String, userId: String) {
        raw("DELETE", "api/artifacts/${enc(slug)}/members/$userId", emptyMap(), null)
    }

    suspend fun setRole(slug: String, userId: String, role: Role) {
        raw("PATCH", "api/artifacts/${enc(slug)}/members/$userId", emptyMap(), buildJsonObject { put("role", role.apiValue) })
    }

    suspend fun acceptInvite(token: String): String {
        @Serializable data class Resp(val slug: String)
        return send<Resp>("POST", "api/invites/accept", buildJsonObject { put("token", token) }).slug
    }

    // ---- Tokens, Settings, Account ----

    suspend fun tokens(): List<AgentToken> = get("api/tokens")

    suspend fun makeToken(name: String): NewToken =
        send("POST", "api/tokens", buildJsonObject { put("name", name) })

    suspend fun revokeToken(id: String) {
        raw("DELETE", "api/tokens/$id", emptyMap(), null)
    }

    suspend fun settings(): AccountSettings = get("api/settings")

    suspend fun updateSettings(maxArtifacts: Int?, maxVersions: Int?): AccountSettings {
        val body = buildJsonObject {
            put("max_artifacts", maxArtifacts?.let { JsonPrimitive(it) } ?: JsonNull)
            put("max_versions", maxVersions?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        return send("PATCH", "api/settings", body)
    }

    suspend fun deleteAccountData() {
        raw("DELETE", "api/account", emptyMap(), null)
    }

    // ---- Plumbing ----

    private suspend inline fun <reified T> get(path: String, query: Map<String, String> = emptyMap()): T {
        val text = raw("GET", path, query, null)
        return decode(text)
    }

    private suspend inline fun <reified T> send(method: String, path: String, body: JsonObject?): T {
        val text = raw(method, path, emptyMap(), body)
        return decode(text)
    }

    private inline fun <reified T> decode(text: String): T = try {
        json.decodeFromString(if (text.isBlank()) "{}" else text)
    } catch (e: Exception) {
        throw FolioApiException(0, "decode", "Folio sent something this version of the app can't read.")
    }

    private suspend fun raw(method: String, path: String, query: Map<String, String>, body: JsonObject?): String =
        rawBytes(method, path, query, body).toString(Charsets.UTF_8)

    private suspend fun rawBytes(
        method: String,
        path: String,
        query: Map<String, String>,
        body: JsonObject?,
        retried: Boolean = false
    ): ByteArray = withContext(Dispatchers.IO) {
        val urlBuilder = "${config.site.trimEnd('/')}/${path.trimStart('/')}".toHttpUrl().newBuilder()
        query.entries.sortedBy { it.key }.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("X-Folio-Client", clientName)
        accessToken()?.let { reqBuilder.header("Authorization", "Bearer $it") }
        val requestBody = body?.toString()?.toRequestBody(JSON_MEDIA)
        when (method) {
            "GET" -> reqBuilder.get()
            "DELETE" -> if (requestBody != null) reqBuilder.delete(requestBody) else reqBuilder.delete()
            else -> reqBuilder.method(method, requestBody ?: ByteArray(0).toRequestBody(null))
        }
        val resp = try {
            http.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            throw FolioApiException(0, "offline", "Can't reach Folio. Check your connection and try again.")
        }
        resp.use { r ->
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (r.code == 401 && !retried && session != null) {
                refresh()
                return@withContext rawBytes(method, path, query, body, retried = true)
            }
            if (!r.isSuccessful) {
                val rawStr = bytes.toString(Charsets.UTF_8)
                val obj = runCatching { json.parseToJsonElement(rawStr).jsonObject }.getOrNull()
                val errCode = obj?.get("code")?.jsonPrimitive?.contentOrNull
                val errMsg = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: "Folio couldn't do that (${r.code})."
                throw FolioApiException(r.code, errCode, errMsg)
            }
            bytes
        }
    }

    private fun parseErrorMessage(raw: String): String? = runCatching {
        val obj = json.parseToJsonElement(raw).jsonObject
        obj["error_description"]?.jsonPrimitive?.contentOrNull
            ?: obj["msg"]?.jsonPrimitive?.contentOrNull
            ?: obj["error"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        private fun randomUrlSafe(bytes: Int): String {
            val buf = ByteArray(bytes)
            SecureRandom().nextBytes(buf)
            return base64Url(buf)
        }

        private fun base64Url(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
