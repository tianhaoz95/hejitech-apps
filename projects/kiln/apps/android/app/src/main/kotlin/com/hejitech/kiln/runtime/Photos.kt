package com.hejitech.kiln.runtime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import android.util.Log
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.hejitech.kiln.core.acp.KilnJson
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Photos the person sends to the agent. Each is decoded, scaled so its long side is at most
 * [MAX_SIDE] pixels and re-encoded as a JPEG in Kiln's own storage: models charge by pixels, and the
 * timeline keeps the file to show it again.
 */
object Photos {
    const val MAX_SIDE = 1568

    fun dir(context: Context) = File(context.filesDir, "photos").apply { mkdirs() }

    /** A picked photo, ready to send; null when it can't be read. Call off the main thread. */
    fun prepare(context: Context, uri: Uri): File? = runCatching {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { d, info, _ ->
            val (w, h) = info.size.width to info.size.height
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(w, h))
            if (scale < 1f) d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val out = File(dir(context), "${UUID.randomUUID()}.jpg")
        val jpeg = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        bmp.recycle()
        // No ICC/EXIF: dsh passes plain sRGB JPEGs through without sharp, which Android lacks.
        out.writeBytes(com.hejitech.kiln.core.media.Jpeg.stripMetadata(jpeg))
        out
    }.onFailure { Log.w("KilnPhotos", "could not read $uri", it) }.getOrNull()

    /** Canonical base64 (padded, no line breaks), as ACP image blocks require. */
    fun base64(file: File): String = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
}

/** Whether a model can see images. */
object Vision {
    /**
     * A local model (kiln-local) behind Ollama: asks `/api/show` for its capabilities. Other
     * OpenAI-compatible servers don't say, so they count as text-only (an image sent to a text model
     * fails the whole turn). Blocking; at most a few seconds.
     */
    fun local(baseUrl: String, model: String): Boolean = runCatching {
        val root = baseUrl.trim().trimEnd('/').removeSuffix("/v1")
        val c = URL("$root/api/show").openConnection() as HttpURLConnection
        c.connectTimeout = 2000; c.readTimeout = 4000
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("content-type", "application/json")
        c.outputStream.use { it.write(KilnJson.encodeToString(JsonObject.serializer(), JsonObject(mapOf("model" to kotlinx.serialization.json.JsonPrimitive(model)))).toByteArray()) }
        if (c.responseCode != 200) return@runCatching false
        val body = c.inputStream.bufferedReader().readText()
        val caps = KilnJson.parseToJsonElement(body) as? JsonObject
        (caps?.get("capabilities") as? JsonArray)?.any { it.jsonPrimitive.content == "vision" } == true
    }.getOrDefault(false)

    /**
     * Every model the local server lists (`/v1/models`, any OpenAI-compatible server), with whether
     * it sees images ([local]), for the conversation's model chip (decision #35). Blocking; at most
     * a few seconds, then the list so far. Embedding-only models are left out.
     */
    fun localModels(baseUrl: String, max: Int = 16): List<Pair<String, Boolean>> = runCatching {
        val root = baseUrl.trim().trimEnd('/').removeSuffix("/v1")
        val c = URL("$root/v1/models").openConnection() as HttpURLConnection
        c.connectTimeout = 2000; c.readTimeout = 4000
        if (c.responseCode != 200) return@runCatching emptyList()
        val body = KilnJson.parseToJsonElement(c.inputStream.bufferedReader().readText()) as? JsonObject
        val ids = (body?.get("data") as? JsonArray).orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get("id"))?.jsonPrimitive?.content }
            .filterNot { it.contains("embed", ignoreCase = true) }
            // Ollama names the default tag "x:latest"; "x" is the same model (and what Settings holds).
            .map { it.removeSuffix(":latest") }
            .distinct()
            .take(max)
        val t0 = System.currentTimeMillis()
        ids.map { id -> id to (System.currentTimeMillis() - t0 < 6000 && local(baseUrl, id)) }
    }.getOrDefault(emptyList())
}
