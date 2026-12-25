package com.hejitech.kiln.broker

import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.hejitech.kiln.R
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.sip.CallWorker
import com.hejitech.kiln.core.sip.CallWorker.Event
import com.hejitech.kiln.core.sip.CallWorker.Turn
import com.hejitech.kiln.core.sip.CallWorker.Who
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.core.sip.CallState
import com.hejitech.kiln.core.sip.G711
import com.hejitech.kiln.core.sip.SipAccount
import com.hejitech.kiln.core.sip.SipCall
import com.hejitech.kiln.runtime.SettingsStore
import com.hejitech.kiln.voice.Kokoro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The person's internet calling (SIP) account, as Settings → Calls keeps it. */
data class CallingAccount(
    val server: String = "",
    val port: Int = 5060,
    val user: String = "",
    val password: String = "",
    /** The sign-in name, when the provider's differs from the user name. */
    val authUser: String = "",
    /** The SIP domain, when it isn't the server. */
    val domain: String = "",
    /** Who Origami says it is calling for ("calling for Sam"). */
    val callerName: String = "",
) {
    val ready get() = server.isNotBlank() && user.isNotBlank() && password.isNotBlank()
    fun sip() = SipAccount(server.trim(), port, user.trim(), password, domain.trim().ifBlank { server.trim() }, authUser.trim().ifBlank { user.trim() }, callerName.trim())
}

/**
 * Calls Origami holds itself (decision #93): it dials over the person's internet calling account,
 * hears the other side through [CallAudio]'s transcript and speaks with its own voice (Kokoro), so
 * the agent can hold a phone conversation for the person ("call my doctor and move tomorrow's
 * appointment"). A cellular call lets an app do this only on some phones' audio drivers; a SIP
 * line is Origami's own on any device with internet.
 *
 * - `call.dial` (broker action, capability `call.talk`: HIGH and agent-only, so the person approves
 *   each call on the sheet and no plugin can ever place one) dials, waits for the answer, hears
 *   the greeting, then always says that it is an AI assistant calling for the person before
 *   anything else; the agent's `say` follows.
 * - The rest of that call needs no new approval: `call_say` (speaks, then returns their reply),
 *   `call_keys` (keypad tones for phone menus), `call_transcript` and `call_hang_up` (MCP tools,
 *   agent-only, audited).
 * - An ongoing notification shows the call while it lasts.
 */
class SipPhone(
    private val context: Context,
    private val settings: SettingsStore,
    private val audio: CallAudio,
    phoneModelUrl: () -> String = { "" },
) {
    private val model = CallModel({ settings.load() }, phoneModelUrl)
    /** Each call is told to Android's calling system too (decision #98). */
    private val telecom = com.hejitech.kiln.calls.SipTelecom(context)

    /** Each sentence the call worker says, for the audit log (set by Kiln). */
    var onSaid: (String) -> Unit = {}

    private val prefs = context.getSharedPreferences("kiln-calls", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speaking = Mutex()

    private val _account = MutableStateFlow(load())
    val account: StateFlow<CallingAccount> = _account

    private inner class Live(val call: SipCall, val number: String, val feed: CallAudio.Feed) {
        val speaker = Speaker(call)
        /** The conversation so far, for the call worker and the agent. */
        val turns = mutableListOf<Turn>()
        var brief: CallWorker.Brief? = null
        /** "Thanks for waiting" while the person decides an ASK. */
        var waiting: Job? = null
        val startedNs = System.nanoTime()
    }

    /**
     * Origami's voice on the line: sentences are made (Kokoro) and queued in order while the ones
     * before them play, so a reply starts as soon as its first sentence exists.
     */
    private inner class Speaker(private val call: SipCall) {
        private val queue = Channel<Any>(Channel.UNLIMITED)
        private val inFlight = java.util.concurrent.atomic.AtomicInteger()
        /** When audio was last queued onto the line (nanoTime). */
        @Volatile var queuedNs = 0L
        /** When the first audio after [mark] was queued, or 0. */
        @Volatile var firstNs = 0L
        fun mark() { firstNs = 0L }
        private fun queued() { queuedNs = System.nanoTime(); if (firstNs == 0L) firstNs = queuedNs }

        init {
            scope.launch {
                for (item in queue) {
                    runCatching {
                        if (call.state.value != CallState.Answered) return@runCatching
                        when (item) {
                            is FloatArray -> { call.say(item); queued() }
                            is String -> {
                                val k = voice()
                                for (piece in k.pieces(item)) {
                                    if (call.state.value != CallState.Answered) break
                                    val pcm = G711.resample(k.synthesize(piece), Kokoro.RATE, 16_000)
                                    call.say(pcm); queued()
                                }
                            }
                        }
                    }.onFailure { Log.w(TAG, "speaking failed", it) }
                    inFlight.decrementAndGet()
                }
            }
        }

        fun say(text: String) {
            if (text.isBlank()) return
            // "Thank you." / "Sure, ..." : the opener's sound is made ahead, so it plays at once.
            OPENER.find(text)?.let { m ->
                val pcm = openers[m.groupValues[1].lowercase()]
                if (pcm != null) {
                    play(pcm)
                    val rest = text.substring(m.range.last + 1).trim()
                    if (rest.isNotEmpty()) { inFlight.incrementAndGet(); queue.trySend(rest) }
                    return
                }
            }
            // The first words of a reply play sooner when the first clause is made on its own:
            // "Hi Maria," then "I'm calling to move an appointment."
            val cut = if (firstNs == 0L && inFlight.get() == 0) firstClause(text) else -1
            val parts = if (cut > 0) listOf(text.substring(0, cut + 1), text.substring(cut + 1)) else listOf(text)
            parts.forEach { inFlight.incrementAndGet(); queue.trySend(it.trim()) }
        }

        private fun firstClause(text: String): Int {
            val i = text.indexOf(',')
            if (i < 0) return -1
            val before = text.substring(0, i).trim().split(' ').size
            val after = text.substring(i + 1).trim().split(' ').size
            return if (before in 1..8 && after >= 3) i else -1
        }
        fun play(pcm: FloatArray?) { if (pcm != null) { inFlight.incrementAndGet(); queue.trySend(pcm) } }

        /** Waits until everything queued has been heard on the line. */
        suspend fun drain() {
            while ((inFlight.get() > 0 || call.speaking > 0.02) && call.state.value == CallState.Answered) delay(30)
            delay(150) // the last packets' way to them
        }

        fun close() = queue.close()
    }

    /** Phrases made while the phone rings, so they play at once. */
    private class Ready(val disclosure: FloatArray?, val filler: FloatArray?, val checking: FloatArray?, val stillChecking: FloatArray?)
    @Volatile private var live: Live? = null

    /** Origami's voice for calls: loaded on the first call (while it rings), kept for the next. */
    @Volatile private var voiceModel: Kokoro? = null
    private val voiceLock = Any()
    private fun voice(): Kokoro = voiceModel ?: synchronized(voiceLock) { voiceModel ?: Kokoro.load(context).also { voiceModel = it } }

    /** Loads Origami's voice in the background, once. */
    private val warming = java.util.concurrent.atomic.AtomicBoolean()

    /** Short openers ("Okay,", "Thank you.") made once, so a reply's first word plays at once. */
    private val openers = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

    /**
     * Set phrases (the disclosure, fillers, openers) are made one at a time, in the order asked for,
     * and kept: the disclosure first, so a call that starts at once isn't kept waiting by the rest.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val voiceLane = Dispatchers.Default.limitedParallelism(1)
    private val phrases = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<FloatArray?>>()
    private fun phrase(text: String) = phrases.computeIfAbsent(text) { scope.async(voiceLane) { pcm(text) } }

    private fun makeOpeners() {
        for (w in OPENERS) scope.launch { phrase("$w.").await()?.let { openers[w.lowercase()] = it } }
    }

    private fun setPhrases() {
        phrase(disclosure()); phrase(FILLER); phrase(CHECKING); phrase(STILL)
        makeOpeners()
    }
    private fun warmUp() {
        if (voiceModel != null) { setPhrases(); return }
        if (warming.compareAndSet(false, true)) scope.launch(Dispatchers.Default) {
            val t0 = System.nanoTime()
            runCatching { voice() }.onSuccess { Log.i(TIME, "voice loaded in ${(System.nanoTime() - t0) / 1_000_000} ms") }
            setPhrases()
        }
    }

    private fun pcm(text: String): FloatArray? = runCatching {
        val k = voice()
        val parts = k.pieces(text).map { G711.resample(k.synthesize(it), Kokoro.RATE, 16_000) }
        FloatArray(parts.sumOf { it.size }).also { out -> var i = 0; parts.forEach { it.copyInto(out, i); i += it.size } }
    }.getOrNull()

    fun load() = CallingAccount(
        server = prefs.getString("server", null).orEmpty(),
        port = prefs.getInt("port", 5060),
        user = prefs.getString("user", null).orEmpty(),
        password = settings.unseal(prefs.getString("password", null)),
        authUser = prefs.getString("authUser", null).orEmpty(),
        domain = prefs.getString("domain", null).orEmpty(),
        callerName = prefs.getString("callerName", null).orEmpty(),
    )

    fun save(a: CallingAccount) {
        prefs.edit().putString("server", a.server.trim()).putInt("port", a.port).putString("user", a.user.trim())
            .putString("password", settings.seal(a.password)).putString("authUser", a.authUser.trim())
            .putString("domain", a.domain.trim()).putString("callerName", a.callerName.trim()).apply()
        _account.value = a
    }

    fun action() = Action(
        "call.dial",
        "Call a number over the internet and hold the conversation for the person (e.g. to book or move an " +
            "appointment). The person approves each call. Origami first says it is an AI assistant calling for them. " +
            "Give `goal` (and `facts`, `mayAgree`) and Origami's fast call worker holds the whole conversation, turn by " +
            "turn in about a second, and returns only when it's done (`status` done, with the `outcome`) or needs a " +
            "decision from the person (`status` needs_you, with the `question`: answer with call_continue). Look up " +
            "what it needs first (the calendar's free times, the details to give). Without `goal`, it speaks `say` and " +
            "you carry the call with `call_say`, `call_keys` and `call_hang_up`. Needs a calling account in Settings → Calls.",
        Schema.obj(listOf("number"), mapOf(
            "number" to Schema.str("The number to call, e.g. +15551234567"),
            "goal" to Schema.str("What the call must get done, e.g. 'Move Sam's appointment on Dec 25 at 10am to next week, Tuesday afternoon preferred'"),
            "facts" to Schema.str("What the worker may tell them, e.g. 'Name Sam Lee, date of birth March 3 1990, phone +1555…'"),
            "mayAgree" to Schema.str("What it may accept without asking, e.g. 'any time Tue Dec 29 or Wed Dec 30 between 1 and 5pm'"),
            "say" to Schema.str("Without goal: your first sentence after the AI disclosure"),
            "listen" to Schema.int("Without goal: seconds to wait for their reply, 0 to 60 (default 15)"),
        )),
        { "call.talk" },
        { a ->
            warmUp() // the person reads the sheet meanwhile
            val who = _account.value.callerName.ifBlank { "you" }
            "Call ${a.str("number")} and talk with whoever answers, as an AI assistant calling for $who" +
                (a.str("say").takeIf { it.isNotBlank() }?.let { ", starting with: \"$it\"" } ?: "")
        },
    ) { a ->
        val goal = a.str("goal").trim()
        val brief = goal.takeIf { it.isNotEmpty() }?.let {
            CallWorker.Brief(it, a.str("facts"), a.str("mayAgree"), _account.value.callerName,
                java.text.SimpleDateFormat("EEEE, MMMM d, yyyy, h:mm a", java.util.Locale.US).format(java.util.Date()))
        }
        brief?.let { Log.i(TIME, "brief: goal=${it.goal} | facts=${it.facts} | mayAgree=${it.mayAgree}") }
        dial(a.need("number"), a.str("say"), a.listen(15), brief)
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()
    private fun JsonObject.need(k: String) = str(k).ifBlank { throw BrokerException("missing $k") }
    private fun JsonObject.listen(default: Int) = (this["listen"]?.jsonPrimitive?.intOrNull ?: default).coerceIn(0, 60)

    private fun disclosure(): String {
        val name = _account.value.callerName.trim()
        return if (name.isNotEmpty()) "Hi, this is Origami, an AI assistant calling for $name."
        else "Hi, this is Origami, an AI assistant calling on someone's behalf."
    }

    private suspend fun dial(number: String, say: String, listen: Int, brief: CallWorker.Brief? = null): JsonObject {
        val acct = _account.value
        if (!acct.ready) throw BrokerException("no calling account: the person adds one in Settings → Calls (server, user name, password)")
        if (live?.call?.state?.value.let { it == CallState.Answered || it == CallState.Ringing || it == CallState.Dialing })
            throw BrokerException("already on a call: hang up first (call_hang_up)")
        if (!Regex("^[+0-9 ()*#.-]{2,32}$").matches(number)) throw BrokerException("not a phone number")
        val call = SipCall(acct.sip()) { Log.d(TAG, it) }
        notice("Calling $number…")
        // Android's calling system learns of the call; ending it from the system's controls hangs up.
        val system = telecom.start(number)
        system?.onSystemHangUp = { scope.launch { runCatching { call.hangUp() } } }
        scope.launch {
            val end = call.state.first { it == CallState.Answered || it is CallState.Ended }
            if (end == CallState.Answered) system?.answered()
            val over = call.state.first { it is CallState.Ended } as CallState.Ended
            system?.ended(remote = over.reason == "they hung up", reason = over.reason)
        }
        // Make the voice and the set phrases while it rings (the first load takes a few seconds).
        warmUp()
        val ready = scope.async {
            val t0 = System.nanoTime()
            val d = phrase(disclosure()).await()
            Log.i(TIME, "disclosure ready in ${(System.nanoTime() - t0) / 1_000_000} ms")
            Ready(d, phrase(FILLER).await(), phrase(CHECKING).await(), phrase(STILL).await())
        }
        val state = runCatching { call.dial(number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }, ringFor = 45_000) }
            .getOrElse { e -> notice(null); system?.ended(remote = false, "couldn't reach the calling service"); throw BrokerException("couldn't reach the calling service: ${e.message ?: e.javaClass.simpleName}") }
        if (state != CallState.Answered) {
            notice(null)
            return buildJsonObject { put("answered", false); put("ended", (state as? CallState.Ended)?.reason ?: "no answer") }
        }
        val feed = audio.feed("them")
        call.onAudio = { feed.push(it) }
        val l = Live(call, number, feed)
        l.brief = brief
        live = l
        notice("On a call with $number")
        scope.launch {
            val end = call.state.first { it is CallState.Ended } as CallState.Ended
            feed.end(end.reason)
            l.waiting?.cancel(); l.speaker.close()
            if (live === l) { live = null; notice(null) }
        }
        if (brief != null) {
            // Let them greet first ("Lakeside Clinic, this is Maria"), then say who is calling, and let
            // the worker think of its first line while the disclosure plays.
            val heard = audio.awaitTurn(waitSec = 6, quietMs = 700)
            heard?.let { l.turns += Turn(Who.THEM, it) }
            val r = ready.await()
            if (r.disclosure != null) l.speaker.play(r.disclosure) else l.speaker.say(disclosure())
            l.turns += Turn(Who.ORIGAMI, "SAY: ${disclosure()}")
            onSaid(disclosure())
            return hold(l, r)
        }
        // Let them greet first ("Lakeside Clinic, this is Maria"), then say who is calling.
        val greeting = audio.nextTurn(waitSec = 4, quietSec = 1.0)
        runCatching { ready.await() }
        speak(call, disclosure())
        if (say.isNotBlank()) speak(call, say)
        val reply = if (call.state.value == CallState.Answered) audio.nextTurn(listen) else audio.next(0)
        lastReturnNs = System.nanoTime()
        return buildJsonObject {
            put("answered", true)
            put("number", number)
            put("greeting", greeting["said"]!!)
            put("youSaid", (listOf(disclosure()) + listOfNotNull(say.takeIf { it.isNotBlank() })).joinToString(" "))
            reply.forEach { (k, v) -> put(k, v) }
        }
    }

    /**
     * The call worker's loop (decision #95): their turn → the fast model's next move, spoken sentence
     * by sentence as it streams → their next turn, until it is done, needs the person, or the call ends.
     */
    private suspend fun hold(l: Live, r: Ready): JsonObject {
        val brief = l.brief ?: return noCall()
        var silences = 0
        repeat(40) {
            if (l.call.state.value != CallState.Answered) return result(l, "ended", "The call ended: ${(l.call.state.value as? CallState.Ended)?.reason ?: "hung up"}.")
            val t0 = System.nanoTime()
            l.speaker.mark()
            var firstSay = 0L
            var end: Event? = null
            val filler = scope.launch { delay(1800); if (firstSay == 0L && end == null) { l.speaker.play(r.filler); Log.i(TIME, "worker: filler") } }
            val reply = model.next(brief, l.turns.toList()) { e ->
                when (e) {
                    is Event.Say -> { if (firstSay == 0L) firstSay = System.nanoTime(); l.speaker.say(e.text); onSaid(e.text) }
                    is Event.Keys -> { l.speaker.drain(); l.call.keys(e.digits); delay(e.digits.length * 200L + 100); onSaid("(pressed ${e.digits})") }
                    is Event.Ask, is Event.Done -> if (end == null) end = e
                }
            }
            filler.cancel()
            if (reply == null) {
                l.speaker.play(r.checking)
                startWaiting(l, r)
                return result(l, "needs_you", "The call worker's model didn't answer. Carry on with call_say, or call_continue to retry.")
            }
            l.turns += Turn(Who.ORIGAMI, reply)
            l.speaker.drain()
            val first = l.speaker.firstNs
            Log.i(TIME, "worker turn: first sentence ${if (firstSay > 0) (firstSay - t0) / 1_000_000 else -1} ms, " +
                "first audio ${if (first > t0) (first - t0) / 1_000_000 else -1} ms after their turn ended")
            when (val e = end) {
                is Event.Done -> { l.call.hangUp(); notice(null); return result(l, "done", e.outcome) }
                is Event.Ask -> { l.speaker.play(r.checking); startWaiting(l, r); return result(l, "needs_you", e.question) }
                else -> {}
            }
            val heard = audio.awaitTurn(waitSec = 15)
            if (l.call.state.value != CallState.Answered) return result(l, "ended", "They hung up.")
            if (heard == null) {
                if (++silences >= 2) { l.call.hangUp(); notice(null); return result(l, "ended", "No one answered after two tries; hung up.") }
            } else {
                silences = 0
                l.turns += Turn(Who.THEM, heard)
                Log.i(TIME, "worker: their turn ended ${audio.sinceVoiceMs()} ms after their last sound: ${heard.take(60)}")
            }
        }
        startWaiting(l, r)
        return result(l, "needs_you", "The call has gone on for 40 turns; decide whether to go on (call_continue) or hang up.")
    }

    /** While the person decides, says now and then that Origami is still checking, so they don't hang up. */
    private fun startWaiting(l: Live, r: Ready) {
        l.waiting?.cancel()
        l.waiting = scope.launch { repeat(4) { delay(14_000); if (l.call.state.value == CallState.Answered) l.speaker.play(r.stillChecking) } }
    }

    /** Hands the person's answer to the call worker and lets it carry on with the call. */
    suspend fun carryOn(answer: String): JsonObject {
        val l = current() ?: return noCall()
        if (l.brief == null) return buildJsonObject { put("error", "This call has no call worker (it was dialed without a goal); use call_say.") }
        l.waiting?.cancel()
        audio.awaitTurn(waitSec = 0)?.let { l.turns += Turn(Who.THEM, it) } // what they said while we checked
        if (answer.isNotBlank()) l.turns += Turn(Who.PERSON, answer.trim())
        val r = Ready(null, phrase(FILLER).await(), phrase(CHECKING).await(), phrase(STILL).await())
        return hold(l, r)
    }

    private fun result(l: Live, status: String, text: String) = buildJsonObject {
        put("status", status)
        put(if (status == "needs_you") "question" else "outcome", text)
        put("number", l.number)
        put("seconds", (System.nanoTime() - l.startedNs) / 1_000_000_000)
        put("transcript", buildJsonArray {
            l.turns.forEach { t ->
                when (t.who) {
                    Who.THEM -> add("Them: ${t.text}")
                    Who.PERSON -> add("(${_account.value.callerName.ifBlank { "the person" }}: ${t.text})")
                    Who.ORIGAMI -> t.text.lines().forEach { line ->
                        val m = Regex("""^\W*(SAY|KEYS|ASK|DONE)\W*:\W*(.*)""", RegexOption.IGNORE_CASE).find(line)
                        when (m?.groupValues?.get(1)?.uppercase()) {
                            null, "SAY" -> (m?.groupValues?.get(2) ?: line).trim().takeIf { it.isNotEmpty() }?.let { add("Origami: $it") }
                            "KEYS" -> add("Origami pressed ${m.groupValues[2].trim()}")
                            else -> {}
                        }
                    }
                }
            }
        })
        if (status != "done" && current() != null) put("next", "call_continue with the person's answer, or call_say / call_hang_up")
        if (status == "ended") put("note", "The call ended before Origami confirmed an outcome. Tell the person what the transcript shows, and that it wasn't confirmed on the call.")
    }

    private fun current() = live?.takeIf { it.call.state.value == CallState.Answered }

    /** Speaks [text] on the call, then returns their reply (waiting up to [listen] s for them to start). */
    suspend fun say(text: String, listen: Int): JsonObject {
        val l = current() ?: return noCall()
        if (text.isBlank()) return buildJsonObject { put("error", "Nothing to say.") }
        val t0 = System.nanoTime()
        val gap = if (lastReturnNs > 0) (t0 - lastReturnNs) / 1_000_000 else -1
        l.waiting?.cancel()
        speak(l.call, text)
        l.turns += Turn(Who.ORIGAMI, "SAY: $text")
        val spoke = System.nanoTime()
        val reply = audio.nextTurn(listen)
        lastReturnNs = System.nanoTime()
        Log.i(TIME, "turn: agent ${gap} ms, speaking ${(spoke - t0) / 1_000_000} ms (first audio ${firstAudioMs} ms), " +
            "listening ${(lastReturnNs - spoke) / 1_000_000} ms, returned ${audio.sinceVoiceMs()} ms after their last sound")
        return withSaid(text, reply)
    }

    @Volatile private var lastReturnNs = 0L
    @Volatile private var firstAudioMs = -1L

    /** Presses keypad keys (phone menus: "press 2 for appointments"), then returns what they say next. */
    suspend fun keys(digits: String, listen: Int): JsonObject {
        val l = current() ?: return noCall()
        val keys = digits.uppercase().filter { it.isDigit() || it in "*#ABCD" }
        if (keys.isEmpty()) return buildJsonObject { put("error", "Keys are 0-9, * and #.") }
        l.call.keys(keys)
        delay(keys.length * 200L + 100)
        return buildJsonObject { put("pressed", keys); audio.nextTurn(listen).forEach { (k, v) -> put(k, v) } }
    }

    suspend fun hangUp(): JsonObject {
        val l = live ?: return noCall()
        l.call.hangUp()
        notice(null)
        live = null
        return buildJsonObject { put("hungUp", true); put("number", l.number); audio.next(0).forEach { (k, v) -> put(k, v) } }
    }

    val onCall get() = current() != null

    private fun noCall() = buildJsonObject { put("error", "Not on a call: start one with phone_call_dial (the person approves it).") }

    private fun withSaid(text: String, reply: JsonObject) = buildJsonObject { put("youSaid", text); reply.forEach { (k, v) -> put(k, v) } }

    /**
     * Kokoro's speech, sentence piece by piece, into the call (24 kHz → the line's 16 kHz input),
     * returning once it has been heard on the line. One speaker at a time.
     */
    private suspend fun speak(call: SipCall, text: String) = speaking.withLock {
        val l = live?.takeIf { it.call === call } ?: return@withLock
        val t0 = System.nanoTime()
        l.speaker.say(text)
        val cap = t0 + 15_000_000_000L
        while (l.speaker.queuedNs < t0 && call.state.value == CallState.Answered && System.nanoTime() < cap) delay(20)
        firstAudioMs = (System.nanoTime() - t0) / 1_000_000
        l.speaker.drain()
    }

    private fun notice(text: String?) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (text == null) return nm.cancel(NOTICE)
        nm.notify(
            NOTICE,
            NotificationCompat.Builder(context, PhoneActions.CHANNEL_KILN)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(text)
                .setContentText("Origami is talking for you, as an AI assistant. Open Origami to follow the call.")
                .setOngoing(true)
                .setContentIntent(PhoneActions.openKiln(context))
                .build(),
        )
    }

    private companion object {
        const val TAG = "KilnSip"
        const val TIME = "KilnCallTime"
        const val NOTICE = 4712
        const val FILLER = "Okay, one moment."
        const val CHECKING = "Let me check that, one moment please."
        const val STILL = "Thanks for waiting, I'm still checking."
        val OPENERS = listOf("Okay", "Sure", "Great", "Thank you", "Thanks", "Perfect", "Yes", "Got it", "Alright")
        val OPENER = Regex("""^\s*(okay|sure|great|thank you|thanks|perfect|yes|got it|alright)[,.!]\s*""", RegexOption.IGNORE_CASE)
    }
}
