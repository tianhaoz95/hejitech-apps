package com.hejitech.kiln.broker

import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.hejitech.kiln.R
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.sip.CallState
import com.hejitech.kiln.core.sip.G711
import com.hejitech.kiln.core.sip.SipAccount
import com.hejitech.kiln.core.sip.SipCall
import com.hejitech.kiln.runtime.SettingsStore
import com.hejitech.kiln.voice.Kokoro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
) {
    private val prefs = context.getSharedPreferences("kiln-calls", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speaking = Mutex()

    private val _account = MutableStateFlow(load())
    val account: StateFlow<CallingAccount> = _account

    private class Live(val call: SipCall, val number: String, val feed: CallAudio.Feed)
    @Volatile private var live: Live? = null

    /** Origami's voice for calls: loaded on the first call, kept for the next. */
    private var voice: Kokoro? = null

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
        "Call a number over the internet and hold the conversation yourself, for the person (e.g. to book or move an " +
            "appointment). The person approves each call. Origami first says it is an AI assistant calling for them; " +
            "then it speaks `say`, if given, and returns what they said. Continue with `call_say` (speak, then hear " +
            "their reply), `call_keys` for phone menus and `call_hang_up` when done. Needs a calling account in " +
            "Settings → Calls.",
        Schema.obj(listOf("number"), mapOf(
            "number" to Schema.str("The number to call, e.g. +15551234567"),
            "say" to Schema.str("Your first sentence after the AI disclosure, e.g. why you're calling"),
            "listen" to Schema.int("Seconds to wait for their reply, 0 to 60 (default 15)"),
        )),
        { "call.talk" },
        { a ->
            val who = _account.value.callerName.ifBlank { "you" }
            "Call ${a.str("number")} and talk with whoever answers, as an AI assistant calling for $who" +
                (a.str("say").takeIf { it.isNotBlank() }?.let { ", starting with: \"$it\"" } ?: "")
        },
    ) { a -> dial(a.need("number"), a.str("say"), a.listen(15)) }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()
    private fun JsonObject.need(k: String) = str(k).ifBlank { throw BrokerException("missing $k") }
    private fun JsonObject.listen(default: Int) = (this["listen"]?.jsonPrimitive?.intOrNull ?: default).coerceIn(0, 60)

    private fun disclosure(): String {
        val name = _account.value.callerName.trim()
        return if (name.isNotEmpty()) "Hi, this is Origami, an AI assistant calling for $name."
        else "Hi, this is Origami, an AI assistant calling on someone's behalf."
    }

    private suspend fun dial(number: String, say: String, listen: Int): JsonObject {
        val acct = _account.value
        if (!acct.ready) throw BrokerException("no calling account: the person adds one in Settings → Calls (server, user name, password)")
        if (live?.call?.state?.value.let { it == CallState.Answered || it == CallState.Ringing || it == CallState.Dialing })
            throw BrokerException("already on a call: hang up first (call_hang_up)")
        if (!Regex("^[+0-9 ()*#.-]{2,32}$").matches(number)) throw BrokerException("not a phone number")
        val call = SipCall(acct.sip()) { Log.d(TAG, it) }
        notice("Calling $number…")
        val state = runCatching { call.dial(number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }, ringFor = 45_000) }
            .getOrElse { e -> notice(null); throw BrokerException("couldn't reach the calling service: ${e.message ?: e.javaClass.simpleName}") }
        if (state != CallState.Answered) {
            notice(null)
            return buildJsonObject { put("answered", false); put("ended", (state as? CallState.Ended)?.reason ?: "no answer") }
        }
        val feed = audio.feed("them")
        call.onAudio = { feed.push(it) }
        val l = Live(call, number, feed)
        live = l
        notice("On a call with $number")
        scope.launch {
            val end = call.state.first { it is CallState.Ended } as CallState.Ended
            feed.end(end.reason)
            if (live === l) { live = null; notice(null) }
        }
        // Let them greet first ("Lakeside Clinic, this is Maria"), then say who is calling.
        val greeting = audio.nextTurn(waitSec = 4, quietSec = 1.0)
        speak(call, disclosure())
        if (say.isNotBlank()) speak(call, say)
        val reply = if (call.state.value == CallState.Answered) audio.nextTurn(listen) else audio.next(0)
        return buildJsonObject {
            put("answered", true)
            put("number", number)
            put("greeting", greeting["said"]!!)
            put("youSaid", (listOf(disclosure()) + listOfNotNull(say.takeIf { it.isNotBlank() })).joinToString(" "))
            reply.forEach { (k, v) -> put(k, v) }
        }
    }

    private fun current() = live?.takeIf { it.call.state.value == CallState.Answered }

    /** Speaks [text] on the call, then returns their reply (waiting up to [listen] s for them to start). */
    suspend fun say(text: String, listen: Int): JsonObject {
        val l = current() ?: return noCall()
        if (text.isBlank()) return buildJsonObject { put("error", "Nothing to say.") }
        speak(l.call, text)
        return withSaid(text, audio.nextTurn(listen))
    }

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
        val k = withContext(Dispatchers.Default) { voice ?: Kokoro.load(context).also { voice = it } }
        for (piece in k.pieces(text)) {
            if (call.state.value != CallState.Answered) return@withLock
            val audio = withContext(Dispatchers.Default) { k.synthesize(piece) }
            call.say(G711.resample(audio, Kokoro.RATE, 16_000))
        }
        while (call.speaking > 0.02 && call.state.value == CallState.Answered) delay(40)
        delay(150) // the last packets' way to them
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
        const val NOTICE = 4712
    }
}
