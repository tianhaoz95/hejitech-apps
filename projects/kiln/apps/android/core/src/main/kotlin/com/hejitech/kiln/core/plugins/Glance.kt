package com.hejitech.kiln.core.plugins

import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * What a plugin shows on Home when it isn't open: a short status it publishes with
 * `kiln.glance({ value, text, rows, progress, until })`. The shell draws it natively (no WebView on
 * Home), as plain text, always under the plugin's own icon and name, so a plugin can't make it look
 * like Kiln or another plugin.
 *
 * - [value]: the big line ("4 to buy", "6 min")
 * - [text]: one line under it ("Line 14 · Elm St")
 * - [rows]: up to three more lines ("Oat milk", …)
 * - [progress]: 0–100, drawn as a bar
 * - [until]: a time (epoch ms) the shell counts down to, so a timer stays live without the plugin
 *   running; once it passes, the card shows [doneText] (or "Done")
 * - [quiet]: nothing going on ("Free", "No alarms"): the lock screen puts it last, as a row (#122)
 */
@Serializable
data class Glance(
    val value: String,
    val text: String = "",
    val rows: List<String> = emptyList(),
    val progress: Int? = null,
    val until: Long? = null,
    val doneText: String = "",
    val quiet: Boolean = false,
    val updatedAt: Long = 0,
)

object Glances {
    const val VALUE_MAX = 16
    const val TEXT_MAX = 48
    const val ROWS_MAX = 3
    const val WEEK_MS = 7L * 24 * 3600 * 1000

    /** Plain text only: no control characters or line breaks, trimmed, capped. */
    fun clean(s: String, max: Int): String =
        s.replace(Regex("[\\p{Cc}\\p{Cf}\\u2028\\u2029]"), " ").replace(Regex("\\s+"), " ").trim().take(max)

    /**
     * Checks what a plugin sent. Returns the glance to store, or null when it cleared it (`null` or
     * an empty value). Throws [IllegalArgumentException] with a message the plugin's console shows.
     */
    fun parse(json: String, now: Long): Glance? {
        val el = runCatching { KilnJson.parseToJsonElement(json) }.getOrElse { throw IllegalArgumentException("kiln.glance takes an object") }
        if (el is JsonNull) return null
        val o = el as? JsonObject ?: throw IllegalArgumentException("kiln.glance takes an object: { value, text, rows, progress, until }")
        val unknown = o.keys - setOf("value", "text", "rows", "progress", "until", "doneText", "quiet")
        if (unknown.isNotEmpty()) throw IllegalArgumentException("kiln.glance: unknown field ${unknown.first()}")
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
        val value = clean(str("value").orEmpty(), VALUE_MAX)
        if (value.isEmpty()) return null
        val rows = when (val r = o["rows"]) {
            null, is JsonNull -> emptyList()
            is JsonArray -> r.mapNotNull { (it as? JsonPrimitive)?.content?.let { s -> clean(s, TEXT_MAX) } }.filter { it.isNotEmpty() }
            else -> throw IllegalArgumentException("kiln.glance: rows must be a list of strings")
        }
        if (rows.size > ROWS_MAX) throw IllegalArgumentException("kiln.glance: at most $ROWS_MAX rows")
        val progress = (o["progress"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let {
            it.doubleOrNull?.takeIf { d -> d in 0.0..100.0 }?.toInt() ?: throw IllegalArgumentException("kiln.glance: progress is a number from 0 to 100")
        }
        val until = (o["until"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let {
            val t = it.longOrNull ?: it.doubleOrNull?.toLong() ?: throw IllegalArgumentException("kiln.glance: until is a time in milliseconds (Date.now() + …)")
            if (t < now - 60_000 || t > now + WEEK_MS) throw IllegalArgumentException("kiln.glance: until must be within the next 7 days")
            t
        }
        val quiet = when (val q = o["quiet"]) {
            null, is JsonNull -> false
            is JsonPrimitive -> q.content.toBooleanStrictOrNull() ?: throw IllegalArgumentException("kiln.glance: quiet is true or false")
            else -> throw IllegalArgumentException("kiln.glance: quiet is true or false")
        }
        return Glance(value, clean(str("text").orEmpty(), TEXT_MAX), rows, progress, until, clean(str("doneText").orEmpty(), VALUE_MAX), quiet, now)
    }

    /** What the big line says at [now]: a countdown while [Glance.until] is ahead. */
    fun display(g: Glance, now: Long): String {
        val until = g.until ?: return g.value
        val left = until - now
        if (left <= 0) return g.doneText.ifEmpty { "Done" }
        val s = (left + 999) / 1000
        return when {
            s >= 3600 -> "${s / 3600} h ${(s % 3600) / 60} min"
            else -> "%d:%02d".format(s / 60, s % 60)
        }
    }
}
