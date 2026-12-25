package com.hejitech.kiln.core.lock

import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Origami's lock screen (decision #38): a ranked stack. The agent decides only the ORDER of what's
 * on it (and may pin things for a while); the framework decides how it looks: the first item is the
 * hero, the next two are cards side by side, the rest are rows, and what doesn't fit is counted.
 * The clock, the ask bar and the unlock hint are always the framework's.
 */

/**
 * One thing the lock screen can show, already safe to show while locked: no message senders, no
 * event titles unless the person allows them, no glance rows. [ref] is how the agent names it:
 * `fact:event`, `fact:weather`, `fact:messages`, `fact:battery`, `fact:alarm`, `glance:<plugin id>`.
 */
data class LockSource(
    val ref: String,
    val icon: String,
    val label: String,
    val value: String,
    val sub: String = "",
    /** A countdown the framework ticks itself (a glance's `until`, epoch ms). */
    val until: Long? = null,
    val doneText: String = "",
    val progress: Int? = null,
    /** Something in motion right now (a countdown, an event starting soon): the fallback puts it first. */
    val urgent: Boolean = false,
    /** Nothing going on ("Free", "No alarms"): drawn last and only as a row (#122). */
    val quiet: Boolean = false,
)

/** What the agent sent: the order, and optionally what stays on top until a time. */
@Serializable
data class LockLayout(
    val order: List<String>,
    val pinned: List<String> = emptyList(),
    val pinUntil: Long? = null,
    /** "composer" (the on-phone model), "agent" (the main agent, through lock_compose) or "fallback". */
    val by: String = "composer",
    val at: Long = 0,
)

/** A size the framework gives an item from its rank. */
enum class LockSize { Hero, Card, Row }

data class LockItem(val source: LockSource, val size: LockSize)

data class LockStack(val items: List<LockItem>, val more: Int, val by: String)

object LockLayouts {
    const val MAX_ORDER = 8
    const val PIN_MAX_MS = 48L * 3600_000
    /** Items drawn on a phone; a wide screen (tablet, the unfolded Open) gets one more. */
    const val PHONE_ITEMS = 5
    const val WIDE_ITEMS = 6

    private val REF = Regex("^(fact:(event|weather|messages|battery|alarm)|glance:[a-z0-9][a-z0-9-]{0,40})$")

    /**
     * Checks a layout from the composer or the agent: refs well-formed and known, no repeats, at most
     * [MAX_ORDER], a pin only with a time within [PIN_MAX_MS]. Throws IllegalArgumentException with a
     * message the agent can act on.
     */
    fun parse(args: JsonObject, known: Set<String>, now: Long, by: String): LockLayout {
        val order = refs(args["order"], "order")
        if (order.isEmpty()) throw IllegalArgumentException("order is empty: list the refs to show, most important first")
        val pinned = refs(args["pin"], "pin")
        val pinUntil = (args["pin_until"] as? JsonPrimitive)?.longOrNull
        if (pinned.isNotEmpty()) {
            if (pinUntil == null) throw IllegalArgumentException("pin needs pin_until: when to stop pinning (epoch ms)")
            if (pinUntil <= now || pinUntil > now + PIN_MAX_MS) throw IllegalArgumentException("pin_until must be within the next 48 hours")
        }
        return LockLayout(order, pinned, pinUntil.takeIf { pinned.isNotEmpty() }, by, now).also { check(it, known) }
    }

    private fun refs(e: JsonElement?, field: String): List<String> {
        if (e == null) return emptyList()
        val a = e as? JsonArray ?: throw IllegalArgumentException("$field is a list of refs, like [\"glance:tea-timer\", \"fact:event\"]")
        return a.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() ?: throw IllegalArgumentException("$field holds refs (strings)") }
    }

    private fun check(l: LockLayout, known: Set<String>) {
        if (l.order.size > MAX_ORDER) throw IllegalArgumentException("at most $MAX_ORDER items in order")
        for (r in l.order + l.pinned) {
            if (!REF.matches(r)) throw IllegalArgumentException("$r is not a ref (fact:event, fact:weather, fact:messages, fact:battery, fact:alarm or glance:<plugin id>)")
            if (r !in known) throw IllegalArgumentException("$r has nothing to show right now; the refs that do: ${known.sorted().joinToString()}")
        }
        if (l.order.toSet().size != l.order.size) throw IllegalArgumentException("order repeats a ref")
    }

    /**
     * The order when there's no layout, or the model failed: what's in motion first (countdowns, an
     * event starting soon), then the next event, weather, messages, alarm, battery, then glances.
     */
    fun fallback(sources: List<LockSource>, now: Long): LockLayout {
        val rank = listOf("fact:event", "fact:weather", "fact:messages", "fact:alarm", "fact:battery")
        val sorted = sources.sortedWith(compareBy<LockSource>({ !it.urgent }, { rank.indexOf(it.ref).let { i -> if (i < 0) rank.size else i } }))
        return LockLayout(sorted.map { it.ref }.take(MAX_ORDER), by = "fallback", at = now)
    }

    /**
     * What the framework draws: pins still in force first, then the layout's order, dropping refs
     * that have nothing to show any more; then anything new that the layout didn't know about (a
     * timer started since), so nothing in motion is ever hidden by a stale order. Sizes come from
     * rank only.
     */
    fun stack(layout: LockLayout?, sources: List<LockSource>, now: Long, wide: Boolean): LockStack {
        val byRef = sources.associateBy { it.ref }
        val l = layout ?: fallback(sources, now)
        val pins = if (l.pinUntil != null && l.pinUntil > now) l.pinned else emptyList()
        val urgentNew = sources.filter { it.urgent && it.ref !in l.order && it.ref !in pins }.map { it.ref }
        // Something with nothing going on ("No alarms") never leads (#122): quiet ones go last, as rows.
        val order = (pins + urgentNew + l.order).distinct().mapNotNull { byRef[it] }.sortedBy { it.quiet && it.ref !in pins }
        val max = if (wide) WIDE_ITEMS else PHONE_ITEMS
        val shown = order.take(max)
        val items = shown.mapIndexed { i, s -> LockItem(s, if (s.quiet && s.ref !in pins) LockSize.Row else when (i) { 0 -> LockSize.Hero; 1, 2 -> LockSize.Card; else -> LockSize.Row }) }
        return LockStack(items, order.size - shown.size, l.by)
    }

    /** The snapshot as the composer's prompt sees it: one line per ref. */
    fun describe(sources: List<LockSource>): String = sources.joinToString("\n") { s ->
        buildString {
            append(s.ref).append(": ").append(s.label).append(" — ").append(s.value)
            if (s.sub.isNotBlank()) append(" (").append(s.sub).append(")")
            if (s.urgent) append(" [in motion]")
            if (s.quiet) append(" [nothing on]")
        }
    }

    /**
     * A small model's order, made exact: an item that starts with a known ref ("glance:tea: Tea
     * timer — 4:00") becomes that ref, unknown items and repeats are dropped. Only for the
     * composer: the main agent's lock_compose gets the strict errors instead.
     */
    fun normalize(args: JsonObject, known: Set<String>): JsonObject {
        val byLength = known.sortedByDescending { it.length }
        fun fix(e: JsonElement?): JsonArray? = (e as? JsonArray)?.let { a ->
            JsonArray(a.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.let { s -> byLength.firstOrNull { k -> s == k || s.startsWith("$k:") || s.startsWith("$k ") } } }
                .distinct().map { JsonPrimitive(it) })
        }
        return JsonObject(buildMap { fix(args["order"])?.let { put("order", it) } })
    }

    /** Reads the composer's reply: the first JSON object in it, e.g. {"order": [...]}. */
    fun fromReply(reply: String): JsonObject? {
        val start = reply.indexOf('{'); val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { KilnJson.parseToJsonElement(reply.substring(start, end + 1)) as? JsonObject }.getOrNull()
    }
}

/** The current layout, kept across restarts (files/lock.json). */
class LockStore(private val file: File) {
    @Volatile private var cached: LockLayout? = null

    fun get(): LockLayout? = cached ?: runCatching { KilnJson.decodeFromString<LockLayout>(file.readText()) }.getOrNull()?.also { cached = it }

    fun set(l: LockLayout?) {
        cached = l
        if (l == null) { file.delete(); return }
        file.parentFile?.mkdirs()
        File(file.path + ".tmp").apply { writeText(KilnJson.encodeToString(l)) }.renameTo(file)
    }
}
