package com.hejitech.kiln.core.caps

import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * A plugin's `kiln.json`: what it is and the capabilities it needs. Written by the agent next to
 * the plugin's files; the person approves [capabilities] (in plain language) before a version
 * becomes the one that runs.
 *
 * ```json
 * { "id": "grocery-list", "name": "Grocery list", "description": "Shared list with check-off",
 *   "icon": "🛒", "entry": "index.html", "capabilities": ["data:groceries", "vibrate"] }
 * ```
 */
@Serializable
data class PluginManifest(
    val id: String,
    val name: String,
    val description: String = "",
    val icon: String = "◻️",
    val entry: String = "index.html",
    val capabilities: List<String> = emptyList(),
)

data class ManifestCheck(val manifest: PluginManifest?, val problems: List<String>) {
    val ok get() = manifest != null && problems.isEmpty()
}

object Manifests {
    val ID = Regex("^[a-z][a-z0-9-]{1,39}$")
    private val ENTRY = Regex("^[A-Za-z0-9._/-]{1,120}\\.html?$")

    fun parse(text: String, files: Set<String>): ManifestCheck {
        val obj = runCatching { KilnJson.parseToJsonElement(text) as JsonObject }.getOrNull()
            ?: return ManifestCheck(null, listOf("kiln.json is not a JSON object"))
        val m = runCatching { KilnJson.decodeFromJsonElement<PluginManifest>(obj) }.getOrElse {
            return ManifestCheck(null, listOf("kiln.json: ${it.message?.lineSequence()?.first()}"))
        }
        val problems = buildList {
            if (!ID.matches(m.id)) add("id must be 2-40 characters: lowercase letters, digits and dashes, starting with a letter")
            if (m.name.isBlank() || m.name.length > 40) add("name must be 1-40 characters")
            if (m.description.length > 300) add("description must be at most 300 characters")
            if (m.icon.length > 8) add("icon must be one emoji")
            if (!ENTRY.matches(m.entry) || m.entry.contains("..")) add("entry must be a relative .html path")
            else if (m.entry !in files) add("entry ${m.entry} is not among the plugin's files")
            m.capabilities.forEach {
                val cap = Capabilities.of(it)
                if (cap == null) add("unknown capability: $it") else if (cap.agentOnly) add("$it is only for the agent, not plugins")
                else if (cap.onlyFor != null && cap.onlyFor != m.id) add("$it is only for Origami's own ${cap.onlyFor} plugin")
            }
            if (m.capabilities.size != m.capabilities.toSet().size) add("capabilities are listed twice")
        }
        return ManifestCheck(m, problems)
    }
}
