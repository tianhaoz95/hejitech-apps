package com.hejitech.kiln.broker

import android.content.Context
import android.util.Log
import com.hejitech.kiln.core.caps.AutoReview
import com.hejitech.kiln.core.caps.PermissionMode
import com.hejitech.kiln.core.caps.Risk
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.voice.Tidy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * How the agent's requests are approved (decision #94): the person's default (Settings → Agent),
 * and a per-conversation override from the input panel, kept by conversation id so going back to an
 * old conversation brings its mode back.
 */
class PermissionModes(context: Context) {
    private val prefs = context.getSharedPreferences("kiln-permissions", Context.MODE_PRIVATE)

    private val _default = MutableStateFlow(PermissionMode.of(prefs.getString("default", null)))
    val default: StateFlow<PermissionMode> = _default

    private val _overrides = MutableStateFlow(
        prefs.getStringSet("overrides", emptySet()).orEmpty().mapNotNull { e ->
            e.split('=', limit = 2).takeIf { it.size == 2 }?.let { (k, v) -> k to PermissionMode.of(v) }
        }.toMap(),
    )
    val overrides: StateFlow<Map<String, PermissionMode>> = _overrides

    fun setDefault(m: PermissionMode) {
        prefs.edit().putString("default", m.id).apply()
        _default.value = m
    }

    /** Sets this conversation's mode; the default's own value clears the override. */
    fun setFor(sessionId: String, m: PermissionMode) {
        val next = _overrides.value.toMutableMap().apply { if (m == _default.value) remove(sessionId) else put(sessionId, m) }
        // Keep the newest 50: an override only matters while its conversation can be resumed.
        val kept = next.entries.toList().takeLast(50).associate { it.key to it.value }
        prefs.edit().putStringSet("overrides", kept.map { "${it.key}=${it.value.id}" }.toSet()).apply()
        _overrides.value = kept
    }

    fun forSession(sessionId: String): PermissionMode = _overrides.value[sessionId] ?: _default.value
    fun overridden(sessionId: String): Boolean = sessionId in _overrides.value
}

/**
 * The auto reviewer (decision #94): asks the main model (or, without one, the on-phone model)
 * whether a request fits what the person asked for in this conversation. Null when no model
 * answered; the broker then asks the person, as it does for a DENY.
 */
class AutoReviewer(
    private val settings: () -> ModelSettings,
    private val phoneModelUrl: () -> String,
    private val requests: (sessionId: String) -> List<String>,
) {
    suspend fun review(sessionId: String, risk: Risk, capability: String, action: String): AutoReview.Verdict =
        withContext(Dispatchers.IO) {
            val s = settings()
            val (base, model, key) = Tidy.target(s) ?: phoneModelUrl().takeIf { it.isNotBlank() }?.let { Triple("$it/v1", "kiln-phone", "") }
                ?: return@withContext AutoReview.Verdict(false, "no model to review with")
            val body = buildJsonObject {
                put("model", model)
                put("temperature", 0)
                put("max_tokens", 80)
                put("stream", false)
                if (s.provider == "kiln-local" || model == "kiln-phone") put("reasoning_effort", "none")
                put("messages", buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", AutoReview.SYSTEM) })
                    add(buildJsonObject { put("role", "user"); put("content", AutoReview.prompt(requests(sessionId), risk, capability, action)) })
                })
            }
            val reply = runCatching {
                val c = URL("$base/chat/completions").openConnection() as HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 25_000; c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                if (key.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $key")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                Json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject["choices"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            }.onFailure { Log.w(TAG, "review failed: ${it.message}") }.getOrNull()
            AutoReview.parse(reply).also { Log.i(TAG, "review ($model) $capability: ${if (it.allow) "ALLOW" else "DENY"} ${it.reason}") }
        }

    private companion object { const val TAG = "KilnAutoReview" }
}
