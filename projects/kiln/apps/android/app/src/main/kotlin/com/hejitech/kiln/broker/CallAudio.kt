package com.hejitech.kiln.broker

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.hejitech.kiln.BuildConfig
import com.hejitech.kiln.R
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.voice.CallChunks
import com.hejitech.kiln.voice.Dictation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * Call audio (decision #91): the call in progress as a live transcript the agent reads turn by
 * turn, the first half of an agent that holds a phone conversation for the person.
 *
 * - `call.audio` (a HIGH broker action, so the person approves it on the sheet) starts listening to
 *   this call, until it ends or for at most `minutes`, and returns the first thing said.
 * - The approval covers the whole call: the agent then reads what follows with the agent-only MCP
 *   tool `call_transcript` (each call returns what was said since the last one, waiting for the
 *   next turn) and ends it early with `call_stop`. Plugins can't use call audio at all
 *   (Capability.agentOnly), so nothing but the agent the person approved reads the call.
 *
 * The audio goes to the speech model (dictation's Moonshine) in pieces cut at pauses; only words
 * are kept, nothing is recorded. An ongoing notification says Origami is listening. It needs
 * CAPTURE_AUDIO_OUTPUT (privileged: Origami's own image) and an audio driver that captures calls.
 * Debug builds: `files/debug-call.wav` (as debug-voice.wav) plays in real time as the call.
 */
class CallAudio(
    private val context: Context,
    private val perms: AndroidPermissions,
    private val hear: suspend (FloatArray) -> String,
) {
    data class Line(val at: String, val text: String)

    internal class Session(val side: String, val started: Long) {
        val lines = ArrayList<Line>()
        var read = 0
        val changed = MutableStateFlow(0)
        @Volatile var ended: String? = null
        @Volatile var heardSec = 0.0
        /** When their side last made a sound (a call Origami holds; nanoTime), for turn timing. */
        @Volatile var lastVoiceNs = 0L
        /** The last piece has been written down too (after [ended]). */
        @Volatile var done = false
        /** Pieces cut but not yet written down. */
        val pending = java.util.concurrent.atomic.AtomicInteger()
        var job: Job? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var session: Session? = null

    fun action() = Action(
        "call.audio",
        "Start listening to the phone call in progress: what is said becomes text you read turn by turn. " +
            "Returns the first thing said; then call `call_transcript` for each next turn, and `call_stop` when " +
            "done. The person approves once per call. Ends when the call ends or after `minutes`.",
        Schema.obj(props = mapOf("minutes" to Schema.int("Listen for at most this long, 1 to 60 (default 30)"))),
        { "call.audio" },
        { a -> "Listen to this call and write down what's said, until it ends (at most ${minutes(a)} min)" },
    ) { a -> start(minutes(a)); next(20) }

    private fun minutes(a: JsonObject) = (a["minutes"]?.jsonPrimitive?.intOrNull ?: 30).coerceIn(1, 60)

    private fun debugWav() = File(context.filesDir, "debug-call.wav").takeIf { BuildConfig.DEBUG && it.exists() }

    private fun inCall(am: AudioManager) = am.mode == AudioManager.MODE_IN_CALL ||
        am.mode == AudioManager.MODE_IN_COMMUNICATION || am.mode == AudioManager.MODE_CALL_SCREENING

    /** A recorder on the first call source this phone opens, and which side(s) it hears. */
    @SuppressLint("MissingPermission")
    private fun open(): Pair<AudioRecord, String>? {
        val min = AudioRecord.getMinBufferSize(Dictation.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        for ((src, side) in listOf(
            MediaRecorder.AudioSource.VOICE_CALL to "both",
            MediaRecorder.AudioSource.VOICE_DOWNLINK to "them",
            MediaRecorder.AudioSource.VOICE_UPLINK to "you",
        )) {
            val r = runCatching {
                AudioRecord(src, Dictation.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, Dictation.RATE * 4 * 2))
            }.getOrNull() ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED) return r to side
            r.release()
        }
        return null
    }

    private suspend fun start(minutes: Int) {
        session?.takeIf { it.ended == null }?.let { return } // already listening to this call
        val wav = debugWav()
        val am = context.getSystemService(AudioManager::class.java)
        if (wav == null && !inCall(am)) throw BrokerException("no call in progress")
        if (!perms.ensure(Manifest.permission.RECORD_AUDIO)) throw BrokerException("microphone permission is off for Origami")
        // Read before listening starts, so a bad stand-in file is an answer, not a dead listener.
        val debugAudio = wav?.let { runCatching { Dictation.readWavFloat(it) }.getOrElse { e -> throw BrokerException("can't read debug-call.wav: ${e.message}") } }
        val (rec, side) = if (wav != null) null to "both" else (open()
            ?: throw BrokerException("this phone doesn't let Origami hear calls (it needs Origami's own system image and an audio driver that captures calls)"))
        val s = Session(side, System.currentTimeMillis())
        session = s
        notice(true)
        val chunks = chunker()
        val pieces = transcribe(s)
        s.job = scope.launch {
            val total = minutes * 60 * Dictation.RATE
            val frame = Dictation.RATE / 10
            var done = 0
            var why = "time"
            try {
                if (debugAudio != null) {
                    val all = debugAudio
                    while (isActive && done < total) {
                        if (done >= all.size) { why = "call ended"; break }
                        val n = minOf(frame, all.size - done)
                        chunks.add(all.copyOfRange(done, done + n)).forEach { pieces.trySend(it) }
                        done += n
                        s.heardSec = done.toDouble() / Dictation.RATE
                        Thread.sleep(100)
                    }
                } else {
                    rec!!.startRecording()
                    val buf = FloatArray(frame)
                    while (isActive && done < total) {
                        val n = rec.read(buf, 0, frame, AudioRecord.READ_BLOCKING)
                        if (n <= 0) { why = "recording stopped"; break }
                        chunks.add(buf.copyOf(n)).forEach { pieces.trySend(it) }
                        done += n
                        s.heardSec = done.toDouble() / Dictation.RATE
                        if (done % Dictation.RATE < frame && !inCall(am)) { why = "call ended"; break }
                    }
                }
                if (!isActive) why = "stopped"
            } catch (e: Exception) {
                // Never let a failed recording take Origami down with it: the agent reads why instead.
                if (e is kotlinx.coroutines.CancellationException) why = "stopped"
                else { Log.w(TAG, "call audio failed", e); why = "failed: ${e.message ?: e.javaClass.simpleName}" }
            } finally {
                chunks.flush()?.let { pieces.trySend(it) }
                runCatching { rec?.stop() }; rec?.release()
                pieces.close()
                s.ended = why
                notice(false)
                Log.i(TAG, "call audio ended (${s.ended}) after ${"%.1f".format(s.heardSec)} s, ${s.lines.size} lines ($side)")
            }
        }
    }

    // Short pieces: a turn in a conversation ("Hello, Dr. Lee's office") is often a second or two.
    private fun chunker() = CallChunks(Dictation.RATE, minSec = 1.0, maxSec = 12.0, pauseSec = 0.8)

    /** Writes down each piece sent to the channel, in order; closing it marks the session [Session.done]. */
    private fun transcribe(s: Session): Channel<CallChunks.Piece> {
        val pieces = Channel<CallChunks.Piece>(Channel.UNLIMITED)
        scope.launch {
            for (p in pieces) {
                val t0 = System.nanoTime()
                val words = runCatching { hear(p.audio).trim() }.getOrElse { Log.w(TAG, "speech model", it); "" }
                Log.i(TIME, "transcribed %.1f s in %d ms: %s".format(p.audio.size / Dictation.RATE.toFloat(), (System.nanoTime() - t0) / 1_000_000, words.take(60)))
                if (words.isNotEmpty()) synchronized(s) { s.lines.add(Line(CallChunks.stamp(p.startSec), words)) }
                s.pending.decrementAndGet()
                s.changed.value++
            }
            s.done = true
            s.changed.value++
        }
        return pieces
    }

    /**
     * A call Origami holds itself (SIP, decision #93): the other side's audio is pushed in as it
     * arrives (16 kHz, any frame size) instead of recorded, so no capture permission or call driver
     * is needed. The agent reads it with the same `call_transcript`.
     */
    inner class Feed internal constructor(private val s: Session) {
        // Small pieces cut at short pauses (decision #95), so little is left to write down when their turn ends.
        private val chunks = CallChunks(Dictation.RATE, minSec = 0.3, maxSec = 4.0, pauseSec = 0.4)
        private val pieces = transcribe(s)
        private var samples = 0L
        @Volatile private var lastFrameNs = System.nanoTime()

        init {
            // Some lines send no audio at all while they're quiet, so a pause can't be heard in the
            // frames: cut what's buffered once nothing has arrived for a moment.
            scope.launch {
                while (s.ended == null) {
                    delay(100)
                    if (System.nanoTime() - lastFrameNs > 350_000_000L) synchronized(this@Feed) {
                        if (s.ended == null) chunks.flush()?.let { s.pending.incrementAndGet(); pieces.trySend(it) }
                    }
                }
            }
        }

        @Synchronized fun push(frame: FloatArray) {
            lastFrameNs = System.nanoTime()
            if (s.ended != null) return
            var sum = 0f; for (v in frame) sum += v * v
            if (frame.isNotEmpty() && kotlin.math.sqrt(sum / frame.size) >= 0.01f) s.lastVoiceNs = System.nanoTime()
            chunks.add(frame).forEach { s.pending.incrementAndGet(); pieces.trySend(it) }
            samples += frame.size
            s.heardSec = samples.toDouble() / Dictation.RATE
        }

        @Synchronized fun end(why: String) {
            if (s.ended != null) return
            chunks.flush()?.let { s.pending.incrementAndGet(); pieces.trySend(it) }
            pieces.close()
            s.ended = why
            Log.i(TAG, "call ended ($why) after ${"%.1f".format(s.heardSec)} s, ${s.lines.size} lines")
        }
    }

    /**
     * Their next turn on a call Origami holds (decision #95), as text, or null when they said nothing
     * within [waitSec] or the call ended first. The turn ends once they have been quiet for
     * [quietMs] and every piece is written down; [longQuietMs] when the words so far sound
     * unfinished ("my date of birth is").
     */
    suspend fun awaitTurn(waitSec: Int, quietMs: Long = 600, longQuietMs: Long = 1500): String? {
        val s = session ?: return null
        val start = System.nanoTime()
        val deadline = start + waitSec * 1_000_000_000L
        fun unread() = synchronized(s) { s.lines.subList(s.read, s.lines.size).joinToString(" ") { it.text } }
        while (true) {
            val now = System.nanoTime()
            val spoke = s.lastVoiceNs > start || unread().isNotEmpty()
            if (s.done) break
            if (!spoke) { if (now > deadline) return null; delay(40); continue }
            val quiet = (now - s.lastVoiceNs) / 1_000_000
            val text = unread()
            val need = if (com.hejitech.kiln.core.sip.CallWorker.soundsUnfinished(text)) longQuietMs else quietMs
            if (s.pending.get() == 0 && ((text.isNotEmpty() && quiet >= need) || quiet >= 4000)) break
            if (now - start > 60_000_000_000L) break
            delay(25)
        }
        val text = synchronized(s) { s.lines.subList(s.read, s.lines.size).joinToString(" ") { it.text }.also { s.read = s.lines.size } }
        return text.ifBlank { null }
    }

    /** Milliseconds since their side last made a sound, or -1. */
    fun sinceVoiceMs(): Long = session?.lastVoiceNs?.takeIf { it > 0 }?.let { (System.nanoTime() - it) / 1_000_000 } ?: -1

    /** Starts writing down a call Origami holds itself; replaces whatever was being listened to. */
    fun feed(side: String = "them"): Feed {
        session?.job?.cancel()
        val s = Session(side, System.currentTimeMillis())
        session = s
        return Feed(s)
    }

    /**
     * The other side's next turn: waits up to [waitSec] for them to start, then until they've been
     * quiet for [quietSec] (a turn often comes as several pieces cut at short pauses), and returns
     * it as [next] does.
     */
    suspend fun nextTurn(waitSec: Int, quietSec: Double = 1.6): JsonObject {
        val s = session ?: return next(0)
        val started = withTimeoutOrNull(waitSec.coerceIn(0, 120) * 1000L) {
            s.changed.first { synchronized(s) { s.read < s.lines.size } || s.done }
        }
        if (started != null) {
            val cap = System.currentTimeMillis() + 30_000
            while (!s.done && System.currentTimeMillis() < cap) {
                val v = s.changed.value
                if (withTimeoutOrNull((quietSec * 1000).toLong()) { s.changed.first { it != v } } == null) break
            }
        }
        return next(0)
    }

    /**
     * What was said since the last read. Waits up to [waitSec] for the next turn when nothing new is
     * there yet; returns at once when there is, or when the call is over.
     */
    suspend fun next(waitSec: Int): JsonObject {
        val s = session ?: return buildJsonObject { put("error", "Not listening to a call: start with phone_call_audio (the person approves it).") }
        withTimeoutOrNull(waitSec.coerceIn(0, 120) * 1000L) {
            s.changed.first { synchronized(s) { s.read < s.lines.size } || s.done }
        }
        val fresh = synchronized(s) { s.lines.subList(s.read, s.lines.size).toList().also { s.read = s.lines.size } }
        return buildJsonObject {
            put("heard", s.side)
            put("listening", !s.done)
            s.ended?.let { put("ended", it) }
            put("secondsIntoCall", "%.1f".format(s.heardSec).toDouble())
            put("said", buildJsonArray { fresh.forEach { add(buildJsonObject { put("at", it.at); put("text", it.text) }) } })
            if (fresh.isEmpty()) put("note", if (s.done) "Nothing more was said." else "Nothing new was said yet; call again to keep listening.")
        }
    }

    fun stop(): JsonObject {
        val s = session ?: return buildJsonObject { put("error", "Not listening to a call.") }
        s.job?.cancel()
        return buildJsonObject { put("stopped", true); put("lines", s.lines.size) }
    }

    private fun notice(on: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!on) return nm.cancel(NOTICE)
        nm.notify(
            NOTICE,
            NotificationCompat.Builder(context, PhoneActions.CHANNEL_KILN)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Origami is listening to this call")
                .setContentText("Writing down what's said, on this phone. Nothing is recorded.")
                .setOngoing(true)
                .setContentIntent(PhoneActions.openKiln(context))
                .build(),
        )
    }

    internal companion object {
        const val TAG = "KilnCallAudio"
        const val TIME = "KilnCallTime"
        const val NOTICE = 4711
    }
}
