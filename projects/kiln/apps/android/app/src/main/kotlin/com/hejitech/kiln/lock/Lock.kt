package com.hejitech.kiln.lock

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import com.hejitech.kiln.core.lock.LockLayout
import com.hejitech.kiln.core.lock.LockLayouts
import com.hejitech.kiln.core.lock.LockSource
import com.hejitech.kiln.core.lock.LockStore
import com.hejitech.kiln.core.plugins.PluginStore
import com.hejitech.kiln.home.Fact
import com.hejitech.kiln.home.PhoneFacts
import com.hejitech.kiln.runtime.PhoneModel
import com.hejitech.kiln.runtime.PhoneModelStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Origami's lock screen (decision #38): the ranked stack's sources, the layout the agent chose, and
 * the LockComposer that asks the on-phone model for a new order when the shape of the day changes.
 *
 * What it may show is the locked-safe view of Home's facts and glances ([sources]): never message
 * senders or glance rows, and event titles only when the person allows them. The composer only ever
 * sees that view, so even its choices can't reveal anything private.
 */
class Lock(
    private val context: Context,
    private val facts: PhoneFacts,
    private val store: PluginStore,
    private val phone: PhoneModel,
    /** The quick lane's warm-up: composing evicts its cached prompt from the model's one slot. */
    private val rewarm: suspend () -> Unit,
    files: File,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private val layouts = LockStore(File(files, "lock.json"))
    private val composing = Mutex()

    private val _layout = MutableStateFlow(layouts.get())
    /** The agent's current order (null: none yet, the framework's fallback order shows). */
    val layout: StateFlow<LockLayout?> = _layout.asStateFlow()

    private val _enabled = MutableStateFlow(prefs.getBoolean("enabled", true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _eventTitles = MutableStateFlow(prefs.getBoolean("eventTitles", false))
    /** Settings → Lock screen → Show event titles. Off by default: "An event" while locked. */
    val eventTitles: StateFlow<Boolean> = _eventTitles.asStateFlow()

    fun setEnabled(on: Boolean) { prefs.edit().putBoolean("enabled", on).apply(); _enabled.value = on; DirectBoot.mirror(context, lock = on) }
    fun setEventTitles(on: Boolean) { prefs.edit().putBoolean("eventTitles", on).apply(); _eventTitles.value = on; requestCompose("settings") }

    @Volatile private var lastRefs: Set<String> = emptySet()
    @Volatile private var lastCompose = 0L
    @Volatile var lastReason: String = ""
        private set

    /** What the lock screen may show right now, locked-safe. */
    fun sources(now: Long = System.currentTimeMillis()): List<LockSource> {
        val f = facts.facts.value
        val out = mutableListOf<LockSource>()
        (f.event as? Fact.Shown)?.let { e ->
            // Home's event fact: value is the title, sub "3:30 PM · in 2 h" (or "now · until …").
            val soon = Regex("in (\\d+) min").find(e.sub)?.groupValues?.get(1)?.toIntOrNull()?.let { it <= 60 } == true || e.sub.startsWith("now")
            val title = if (_eventTitles.value) e.value else "An event"
            val time = e.sub.substringBefore(" · ")
            out += LockSource("fact:event", "cal", e.label, if (time.isNotBlank()) time else title, if (time.isNotBlank()) "$title · ${e.sub.substringAfter(" · ", "")}".trimEnd(' ', '·') else e.sub, urgent = soon)
        }
        (f.weather as? Fact.Shown)?.let { w -> out += LockSource("fact:weather", "cloud", w.label, w.value, listOf(w.sub, w.more).filter { it.isNotBlank() }.joinToString(" · ")) }
        (f.messages as? Fact.Shown)?.takeIf { !it.value.startsWith("None") }?.let { m -> out += LockSource("fact:messages", "msg", "Texts", m.value, "Unlock to read") }
        f.alarm?.let { out += LockSource("fact:alarm", "alarm", "Alarm", it, "Next alarm") }
        (f.battery as? Fact.Shown)?.let { b ->
            val pct = b.value.removeSuffix("%").toIntOrNull() ?: 100
            out += LockSource("fact:battery", "bolt", "Battery", b.value, b.sub, urgent = pct <= 15 && !b.sub.startsWith("Charging"))
        }
        // Origami's own Alarms and Calendar views publish what the facts above already say (#119).
        val said = buildSet { if (f.alarm != null) add("alarms"); if (f.event is Fact.Shown) add("calendar") }
        for (p in store.list()) {
            if (p.id in said) continue
            val v = p.currentVersion ?: continue
            val g = store.glance(p.id) ?: continue
            val running = g.until != null && g.until!! > now
            if (g.until != null && !running && now - g.until!! > 30 * 60_000) continue // a finished timer leaves after half an hour
            out += LockSource("glance:${p.id}", v.manifest.icon, v.manifest.name, g.value, g.text, g.until, g.doneText, g.progress, urgent = running, quiet = g.quiet && !running)
        }
        return out
    }

    /** Sets the layout (the composer's or the agent's through lock_compose). */
    fun set(l: LockLayout) { layouts.set(l); _layout.value = l; lastRefs = l.order.toSet() }

    /**
     * Something that matters changed: compose again soon. Skipped when the set of things to show is
     * the same and the last order is under 10 minutes old (no churn), and while a pin from the agent
     * is in force.
     */
    fun requestCompose(reason: String) {
        if (!_enabled.value) return
        scope.launch {
            val now = System.currentTimeMillis()
            val refs = sources(now).map { it.ref }.toSet()
            val l = _layout.value
            if (l?.pinUntil != null && l.pinUntil!! > now) return@launch
            if (refs == lastRefs && now - lastCompose < 10 * 60_000 && reason != "screen off") return@launch
            compose(reason)
        }
    }

    /** Asks the on-phone model for the order; falls back to the framework's own order. */
    suspend fun compose(reason: String) = composing.withLock {
        val now = System.currentTimeMillis()
        val src = sources(now)
        lastCompose = now; lastReason = reason
        if (src.isEmpty()) return@withLock
        val known = src.map { it.ref }.toSet()
        val layout = if (phone.status.value == PhoneModelStatus.Ready) runCatching {
            val reply = withTimeoutOrNull(45_000) { ask(src, now) } ?: error("timed out")
            val obj = LockLayouts.fromReply(reply) ?: error("no layout in: ${reply.take(120)}")
            LockLayouts.parse(LockLayouts.normalize(obj, known), known, now, "composer")
        }.onFailure { Log.w(TAG, "composer: ${it.message}") }.getOrNull() else null
        set(layout ?: LockLayouts.fallback(src, now))
        Log.i(TAG, "composed ($reason) by ${_layout.value?.by}: ${_layout.value?.order}")
        if (layout != null) runCatching { rewarm() }
    }

    private suspend fun ask(src: List<LockSource>, now: Long): String {
        val time = SimpleDateFormat("EEE d MMM, HH:mm", Locale.US).format(Date(now))
        val body = buildJsonObject {
            put("model", "kiln-phone")
            put("temperature", 0)
            put("max_tokens", 120)
            put("messages", buildJsonArray {
                addJsonObject { put("role", "system"); put("content", COMPOSER) }
                addJsonObject { put("role", "user"); put("content", "It is $time.\n${LockLayouts.describe(src)}") }
            })
        }
        val r = phone.chat(body)
        val m = r["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
        return (m?.get("content") as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    // ── Showing it: over the system keyguard (which keeps the PIN), when the screen goes off.
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    facts.refresh()
                    if (_enabled.value) show("screen off")
                    scope.launch { delay(1500); requestCompose("screen off") }
                }
                Intent.ACTION_SCREEN_ON -> if (_enabled.value && c.getSystemService(KeyguardManager::class.java).isKeyguardLocked) show("screen on")
            }
        }
    }

    /** Puts Origami's lock screen up; with [unlock] it asks Android to unlock as soon as it's in front. */
    fun show(why: String, unlock: Boolean = false) {
        runCatching {
            context.startActivity(Intent(context, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra(LockActivity.EXTRA_UNLOCK, unlock))
        }.onFailure { Log.w(TAG, "show ($why): ${it.message}") }
    }

    @OptIn(FlowPreview::class)
    fun start() {
        context.registerReceiver(receiver, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) })
        // At boot the system keyguard is already up when Origami starts, and no screen-off comes
        // until the screen times out: take over now, or the stock lock screen shows until then.
        if (_enabled.value && context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            show("started locked")
            scope.launch { delay(1500); requestCompose("started") }
        }
        // Facts and glances: a change in what there is to show asks for a new order.
        scope.launch {
            combine(facts.facts, store.changes) { _, _ -> Unit }.debounce(3000).collect { requestCompose("changed") }
        }
    }

    companion object {
        private const val TAG = "KilnLock"
        private val COMPOSER = """
            You arrange this phone's lock screen. The person glances at it to see what matters most right now.
            You get the time and the things that can be shown, one per line as "ref: label — value (detail)".
            Reply with only JSON: {"order": [refs, most important first]}. Use only refs from the list, each once.
            Put first what the person needs in the next hour: something [in motion], an event starting soon,
            leaving for something, low battery. Then what helps today (weather, the next event). Then the rest.
        """.trimIndent()
    }
}

/** The lock screen as text, for the agent (lock_sources). */
object LockText {
    fun status(src: List<LockSource>, cur: LockLayout?): String = buildString {
        if (src.isEmpty()) { append("Nothing to show: the lock screen has only the clock."); return@buildString }
        append(LockLayouts.describe(src))
        append("\n\ncurrent order")
        append(if (cur == null) " (none yet, the framework's own): " else " (by ${cur.by}): ")
        append((cur?.order ?: LockLayouts.fallback(src, System.currentTimeMillis()).order).joinToString())
        cur?.pinUntil?.takeIf { it > System.currentTimeMillis() }?.let { append("\npinned until ${Date(it)}: ${cur.pinned.joinToString()}") }
    }
}
