package com.hejitech.kiln.core.timeline

import com.hejitech.kiln.core.acp.AcpUpdate
import com.hejitech.kiln.core.acp.PlanEntry
import kotlinx.serialization.Serializable

/** What the agent shell draws, top to bottom: the conversation with the agent and what it did. */
@Serializable
sealed interface Item {
    val key: String

    /** What the person said; [images] are the photos sent with it (files in Kiln's storage). */
    @Serializable
    data class User(
        override val key: String, val text: String, val images: List<String> = emptyList(),
        /** Files and links sent with it, as shown: "📄 report.pdf", "🔗 example.com/page". */
        val attachments: List<String> = emptyList(),
    ) : Item

    @Serializable
    data class Agent(override val key: String, val text: String) : Item

    @Serializable
    data class Thought(override val key: String, val text: String) : Item

    @Serializable
    data class Tool(
        override val key: String,
        val title: String,
        val kind: String,
        val status: String,
        val input: String?,
        val output: String?,
    ) : Item

    /** AI-generated UI the agent presented (`present`) or a plugin it opened, shown in a web surface. */
    @Serializable
    data class Surface(override val key: String, val title: String, val url: String, val pluginId: String?) : Item

    @Serializable
    data class Plan(override val key: String, val entries: List<Entry>) : Item {
        @Serializable
        data class Entry(val content: String, val status: String)
    }

    @Serializable
    data class Notice(override val key: String, val text: String, val error: Boolean = false) : Item
}

@Serializable
data class Timeline(
    val items: List<Item> = emptyList(),
    val usedTokens: Int = 0,
    val contextSize: Int = 0,
    private val seq: Int = 0,
) {
    private fun nextKey(prefix: String) = "$prefix-${seq + 1}"

    /** What the conversation list calls it: the person's first request, on one line. */
    fun title(): String = items.firstNotNullOfOrNull { (it as? Item.User)?.text?.takeIf(String::isNotBlank) }
        ?.replace(Regex("\\s+"), " ")?.trim()?.let { if (it.length > 80) it.take(79) + "…" else it }
        ?: if (items.any { it is Item.User }) "Photo" else "New conversation"

    /**
     * The last thing the agent said, on one line, for History (#130): conversations that began with
     * the same request ("How's my battery?") are told apart by how they ended (a notice when there was
     * no answer). Markdown marks dropped.
     */
    fun preview(): String? = ((items.lastOrNull { it is Item.Agent && it.text.isNotBlank() } as Item.Agent?)?.text
        ?: (items.lastOrNull { it is Item.Notice } as Item.Notice?)?.text)
        ?.replace(Regex("[*_`#>]+"), "")?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { if (it.length > 120) it.take(119) + "…" else it }

    /**
     * Whether the agent's turn since item [from] ended in thinking: nothing at all, or a thought
     * after its last reply, tool call, plan or surface. Local models plan the next step in their
     * thinking and stop there, at the start (decision #58) or after a tool call (gemma4, #64).
     */
    /** Whether the turn since the last request wrote, edited or installed a plugin (decision #69). */
    fun lastTurnBuilt(): Boolean {
        val from = items.indexOfLast { it is Item.User } + 1
        return items.drop(from).any { it is Item.Tool && it.title.substringAfterLast("__") in BUILD_TOOLS }
    }

    fun endedInThought(from: Int): Boolean =
        items.drop(from).filterNot { it is Item.Notice || it is Item.Agent && it.text.isBlank() }.lastOrNull().let { it == null || it is Item.Thought }

    fun withUser(text: String, images: List<String> = emptyList(), attachments: List<String> = emptyList()): Timeline =
        copy(items = items + Item.User(nextKey("u"), text, images, attachments), seq = seq + 1)

    fun withNotice(text: String, error: Boolean = false): Timeline =
        copy(items = items + Item.Notice(nextKey("n"), text, error), seq = seq + 1)

    fun withSurface(title: String, url: String, pluginId: String?): Timeline =
        copy(items = items + Item.Surface(nextKey("s"), title, url, pluginId), seq = seq + 1)

    /** Folds one ACP update in: chunks append to the open message, tool updates patch their card. */
    fun apply(update: AcpUpdate): Timeline = when (update) {
        is AcpUpdate.MessageChunk -> appendText(update.messageId, update.text, thought = false)
        is AcpUpdate.ThoughtChunk -> appendText(update.messageId, update.text, thought = true)
        is AcpUpdate.ToolCall -> {
            val key = "t-${update.id}"
            val card = Item.Tool(key, update.title, update.kind, update.status, update.input?.toString(), null)
            val idx = items.indexOfFirst { it.key == key }
            if (idx >= 0) copy(items = items.toMutableList().also { it[idx] = card })
            else copy(items = items + card, seq = seq + 1)
        }
        is AcpUpdate.ToolCallUpdate -> {
            val key = "t-${update.id}"
            val idx = items.indexOfFirst { it.key == key }
            if (idx < 0) this else {
                val old = items[idx] as Item.Tool
                val new = old.copy(
                    status = update.status ?: old.status,
                    output = update.output ?: old.output,
                    title = update.title ?: old.title,
                )
                copy(items = items.toMutableList().also { it[idx] = new })
            }
        }
        is AcpUpdate.Plan -> {
            val entries = update.entries.map { Item.Plan.Entry(it.content, it.status) }
            val idx = items.indexOfLast { it is Item.Plan }
            if (idx >= 0 && idx == items.lastIndex) copy(items = items.toMutableList().also { it[idx] = Item.Plan(items[idx].key, entries) })
            else copy(items = items + Item.Plan(nextKey("p"), entries), seq = seq + 1)
        }
        is AcpUpdate.Usage -> copy(usedTokens = update.used, contextSize = update.size)
        is AcpUpdate.CommandResult -> withNotice("/${update.command} · ${update.text}", error = update.error)
        is AcpUpdate.Commands, is AcpUpdate.ConfigOptions, is AcpUpdate.Other, is AcpUpdate.Live -> this
    }

    private fun appendText(messageId: String?, text: String, thought: Boolean): Timeline {
        if (text.isEmpty()) return this
        val prefix = if (thought) "th" else "a"
        val key = if (messageId != null) "$prefix-$messageId" else nextKey(prefix)
        val last = items.lastOrNull()
        // Same message id → append; a chunk without an id continues the last message of its kind.
        val idx = when {
            messageId != null -> items.indexOfFirst { it.key == key }
            thought && last is Item.Thought -> items.lastIndex
            !thought && last is Item.Agent -> items.lastIndex
            else -> -1
        }
        if (idx >= 0) {
            val updated = when (val it = items[idx]) {
                is Item.Agent -> it.copy(text = it.text + text)
                is Item.Thought -> it.copy(text = it.text + text)
                else -> it
            }
            return copy(items = items.toMutableList().also { list -> list[idx] = updated })
        }
        val item = if (thought) Item.Thought(key, text) else Item.Agent(key, text)
        return copy(items = items + item, seq = seq + 1)
    }
}

fun List<PlanEntry>.toItems() = map { Item.Plan.Entry(it.content, it.status) }

/** dsh's file tools and Origami's install: a turn that used one changed a plugin. */
private val BUILD_TOOLS = setOf("write", "edit", "apply_patch", "plugin_install")
