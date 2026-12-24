package com.hejitech.kiln.broker

import android.util.Log
import com.hejitech.kiln.core.sip.CallWorker
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.voice.Tidy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * The call worker's model (decision #95): the main model's endpoint with thinking off and a short
 * prompt, streamed, so the first sentence of a reply is out in about a second. Without a main model
 * it uses the on-phone model (slower).
 */
class CallModel(
    private val settings: () -> ModelSettings,
    private val phoneModelUrl: () -> String,
) {
    /**
     * Streams the worker's next move for [turns], handing each event to [onEvent] as soon as it is
     * read, and returns the whole reply (to keep in the conversation), or null if no model answered.
     */
    suspend fun next(brief: CallWorker.Brief, turns: List<CallWorker.Turn>, onEvent: suspend (CallWorker.Event) -> Unit): String? =
        withContext(Dispatchers.IO) {
            val s = settings()
            val (base, model, key) = Tidy.target(s) ?: phoneModelUrl().takeIf { it.isNotBlank() }?.let { Triple("$it/v1", "kiln-phone", "") }
                ?: return@withContext null
            val body = buildJsonObject {
                put("model", model)
                put("temperature", 0.3)
                put("max_tokens", 200)
                put("stream", true)
                if (s.provider == "kiln-local" || model == "kiln-phone") put("reasoning_effort", "none")
                put("messages", buildJsonArray {
                    CallWorker.messages(brief, turns).forEach { (role, content) -> add(buildJsonObject { put("role", role); put("content", content) }) }
                })
            }
            val reader = CallWorker.Reader()
            runCatching {
                val c = URL("$base/chat/completions").openConnection() as HttpURLConnection
                c.connectTimeout = 3000; c.readTimeout = 20_000; c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "text/event-stream")
                if (key.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $key")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                c.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        val delta = runCatching {
                            Json.parseToJsonElement(data).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                                ?.get("delta")?.jsonObject?.get("content")?.jsonPrimitive?.content
                        }.getOrNull() ?: continue
                        for (e in reader.feed(delta)) onEvent(e)
                    }
                }
                for (e in reader.finish()) onEvent(e)
                reader.text
            }.onFailure { Log.w(TAG, "call worker model failed: ${it.message}") }.getOrNull()
        }

    private companion object { const val TAG = "KilnSip" }
}
