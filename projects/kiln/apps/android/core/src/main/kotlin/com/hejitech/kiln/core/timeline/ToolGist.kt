package com.hejitech.kiln.core.timeline

import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The one line a tool call's row shows after its name: the argument that says what it acts on. */
object ToolGist {
    private val PREFERRED = listOf("file_path", "path", "id", "title", "label", "to", "number", "query", "url", "pattern", "text", "collection")

    fun of(input: String?): String {
        if (input == null) return ""
        val o = runCatching { KilnJson.parseToJsonElement(input) as? JsonObject }.getOrNull() ?: return input.take(80)
        val key = PREFERRED.firstOrNull { o.containsKey(it) } ?: o.keys.firstOrNull() ?: return ""
        return when (val v = o[key]) {
            is JsonPrimitive -> v.content
            is JsonArray -> steps(v) ?: "${v.size} ${if (v.size == 1) "item" else "items"}"
            else -> v.toString()
        }.replace('\n', ' ').take(100)
    }

    /** A todo list (`[{content, status}]`, dsh's todo_write): "3 steps · 1 done · now: Write kiln.json". */
    private fun steps(a: JsonArray): String? {
        val items = a.map { it as? JsonObject ?: return null }
        if (items.isEmpty() || items.any { "content" !in it }) return null
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val done = items.count { it.s("status") == "completed" }
        val now = items.firstOrNull { it.s("status") == "in_progress" } ?: items.firstOrNull { it.s("status") != "completed" }
        return buildString {
            append("${items.size} ${if (items.size == 1) "step" else "steps"} · $done done")
            if (now != null) append(" · ${if (now.s("status") == "in_progress") "now" else "next"}: ${now.s("content")}")
        }
    }
}
