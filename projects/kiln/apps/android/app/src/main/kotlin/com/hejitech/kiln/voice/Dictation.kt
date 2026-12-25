package com.hejitech.kiln.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.system.Os
import android.util.Log
import ai.moonshine.voice.JNI
import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriptEvent
import com.hejitech.kiln.broker.AndroidPermissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

/** What the input panel that owns the microphone shows. */
sealed interface DictationState {
    data object Idle : DictationState
    /** [owner]: the panel that started it ("home", "conversation"); [levels]: the wave, 0..1, newest last. */
    data class Recording(val owner: String, val text: String, val levels: List<Float>, val elapsedMs: Long) : DictationState
    data class Failed(val owner: String, val message: String) : DictationState
}

/**
 * After ✓ (decision #40): [fullPass] has the speech model read the whole recording again in one
 * go, which hears better than the live stream; [tidy] then has the main model fix what it misheard.
 * Each costs time (the first about a second per 10 s of speech on the phone, the second a model
 * round trip), so each is the person's switch.
 */
data class VoicePasses(val fullPass: Boolean = true, val tidy: Boolean = true)

/**
 * Speech to text on the phone, into whichever input panel asked (decision #27): Kiln's own
 * microphone loop (16 kHz mono float) feeds Moonshine v2 streaming small, bundled in the app
 * (runtime/voice-model.lock, [SpeechModel]), and the words appear as they are spoken. The
 * microphone starts at once; audio waits in a queue while the model loads on first use.
 * Nothing is recorded to disk and nothing leaves the phone.
 */
class Dictation(
    private val context: Context,
    private val permissions: AndroidPermissions,
    /** The main model's settings, for [VoicePasses.tidy]. */
    private val settings: () -> com.hejitech.kiln.runtime.ModelSettings,
) {
    private val prefs = context.getSharedPreferences("voice", Context.MODE_PRIVATE)
    private val _passes = MutableStateFlow(VoicePasses(prefs.getBoolean("fullPass", true), prefs.getBoolean("tidy", true)))
    val passes: StateFlow<VoicePasses> = _passes.asStateFlow()
    fun setPasses(p: VoicePasses) { prefs.edit().putBoolean("fullPass", p.fullPass).putBoolean("tidy", p.tidy).apply(); _passes.value = p }

    /** What happens after ✓, for the panel to say: "Listening again…", "Tidying…", or null. */
    private val _stage = MutableStateFlow<String?>(null)
    val stage: StateFlow<String?> = _stage.asStateFlow()

    /** The main model is set up, so [VoicePasses.tidy] can run. */
    val canTidy get() = Tidy.target(settings()) != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val modelThread = Dispatchers.IO.limitedParallelism(1)
    private val model = SpeechModel(context)

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    val bundled get() = model.bundled

    private var session: Session? = null

    private class Session(
        val owner: String,
        val started: Long,
        /** Audio heard before the session (the wake word's buffer), fed first. */
        val preroll: FloatArray? = null,
        /** Ends by itself when the speaker stops ([ended]); for "hey Ori" and the assist gesture. */
        val handsFree: Boolean = false,
        /** The wake phrase, left out of the words ("Hey Ori, set a timer" → "Set a timer"). */
        val phrase: com.hejitech.kiln.core.wake.WakePhrase? = null,
    ) {
        @Volatile var running = true
        var floor = 0.01f
        var lastLoud = 0L
        var ended = false
        val audio = Channel<FloatArray>(Channel.UNLIMITED)
        val lines = LinkedHashMap<Long, String>()
        /** Every chunk heard, for the full pass (16 kHz floats: 3.8 MB a minute; capped). */
        val all = ArrayList<FloatArray>()
        var samples = 0
        val levels = ArrayDeque<Float>()
        var reader: Job? = null
        var feeder: Job? = null
        var stream = -1
    }

    /** A hands-free session's speaker stopped talking: the panel that owns it ([owner]) should finish it. */
    private val _ended = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 2)
    val ended: kotlinx.coroutines.flow.SharedFlow<String> = _ended

    /** The live session is hands-free (started by "hey Ori" or the assist gesture). */
    val handsFree get() = session?.handsFree == true

    /**
     * Starts listening for [owner]; asks for the microphone first if Android hasn't granted it.
     * [preroll]: audio already heard, read first; [handsFree]: ends by itself after a pause
     * ([ended]); [phrase]: a wake phrase to leave out of the words.
     */
    fun start(owner: String, preroll: FloatArray? = null, handsFree: Boolean = false, phrase: com.hejitech.kiln.core.wake.WakePhrase? = null) {
        if (session != null) return
        val s = Session(owner, System.currentTimeMillis(), preroll, handsFree, phrase)
        session = s
        _state.value = DictationState.Recording(owner, "", emptyList(), 0)
        scope.launch {
            if (!model.bundled) return@launch fail(s, "The speech model isn't in this build")
            val debugWav = com.hejitech.kiln.BuildConfig.DEBUG && File(context.filesDir, "debug-voice.wav").exists()
            if (!debugWav && !permissions.ensure(Manifest.permission.RECORD_AUDIO)) return@launch fail(s, "Origami needs the microphone to hear you")
            if (!s.running) return@launch
            s.reader = launch(Dispatchers.IO) { record(s) }
            s.feeder = launch(modelThread) { feed(s) }
        }
    }

    private fun keep(s: Session, chunk: FloatArray) = synchronized(s) {
        if (s.samples < MAX_FULL) { s.all.add(chunk); s.samples += chunk.size }
    }

    /**
     * Stops listening and returns everything heard, or "" if cancelled or failed: the live words,
     * then the whole recording read again and tidied by the main model if those passes are on
     * ([VoicePasses]); a pass that fails or finds nothing leaves the words before it.
     */
    suspend fun finish(): String {
        val s = session ?: return ""
        val live = finishStream()
        val p = _passes.value
        var text = live
        try {
            if (p.fullPass && s.samples > RATE / 2) {
                _stage.value = "Listening again…"
                val t0 = System.currentTimeMillis()
                val full = withContext(modelThread) {
                    runCatching {
                        val audio = synchronized(s) { FloatArray(s.samples).also { a -> var at = 0; for (c in s.all) { c.copyInto(a, at); at += c.size } } }
                        model.transcriber().transcribeWithoutStreaming(audio, RATE).lines.mapNotNull { it.text?.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
                    }.onFailure { Log.w(TAG, "full pass failed", it) }.getOrNull()
                }
                Log.i(TAG, "full pass ${System.currentTimeMillis() - t0} ms for ${s.samples / RATE} s: \"$live\" -> \"$full\"")
                if (!full.isNullOrBlank()) text = s.phrase?.strip(full) ?: full
            }
            if (p.tidy && text.isNotBlank() && canTidy) {
                _stage.value = "Tidying…"
                val t0 = System.currentTimeMillis()
                val tidied = withContext(Dispatchers.IO) { Tidy.run(settings(), text) }
                Log.i(TAG, "tidy ${System.currentTimeMillis() - t0} ms: \"$text\" -> \"$tidied\"")
                if (!tidied.isNullOrBlank()) text = tidied
            }
        } finally {
            _stage.value = null
            synchronized(s) { s.all.clear() }
        }
        return text
    }

    /** Stops the microphone and the stream; the live words, the last of them flushed. */
    private suspend fun finishStream(): String {
        val s = session ?: return ""
        s.running = false
        s.reader?.join()
        s.audio.close()
        s.feeder?.join()
        val text = withContext(modelThread) {
            runCatching { if (s.stream >= 0) { model.transcriber().stopStream(s.stream); model.transcriber().freeStream(s.stream) } }
            joined(s)
        }
        session = null
        if (_state.value !is DictationState.Failed) _state.value = DictationState.Idle
        return text
    }

    fun cancel() {
        val s = session ?: run { _state.value = DictationState.Idle; return }
        s.running = false
        s.audio.close()
        session = null
        _state.value = DictationState.Idle
        scope.launch(modelThread) {
            s.reader?.join(); s.feeder?.join()
            runCatching { if (s.stream >= 0) { model.transcriber().stopStream(s.stream); model.transcriber().freeStream(s.stream) } }
        }
    }

    /** Clears a failure once its panel has shown it. */
    fun dismiss() { if (_state.value is DictationState.Failed) _state.value = DictationState.Idle }

    @SuppressLint("MissingPermission") // checked in start()
    private fun record(s: Session) {
        // Debug builds: files/debug-voice.wav (16 kHz mono float) stands in for the microphone, played
        // in real time, so scripts/test-device.mjs can check hearing without anyone speaking.
        val debugWav = File(context.filesDir, "debug-voice.wav").takeIf { com.hejitech.kiln.BuildConfig.DEBUG && it.exists() }
        if (debugWav != null) return playDebug(s, debugWav)
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, RATE * 4 * 2))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); fail(s, "The microphone is busy"); return }
        try {
            rec.startRecording()
            feedPreroll(s)
            while (s.running) {
                val buf = FloatArray(CHUNK)
                val n = rec.read(buf, 0, CHUNK, AudioRecord.READ_BLOCKING)
                if (n <= 0) continue
                val chunk = if (n == CHUNK) buf else buf.copyOf(n)
                var sum = 0.0
                for (v in chunk) sum += v * v
                // Speech sits around 0.02–0.2 RMS; a square root curve keeps quiet words visible.
                val level = sqrt(sqrt(sum / n).toFloat() * 6f).coerceIn(0.04f, 1f)
                synchronized(s) { s.levels.addLast(level); while (s.levels.size > WAVE) s.levels.removeFirst() }
                s.audio.trySend(chunk)
                keep(s, chunk)
                publish(s)
                watchEnd(s, chunk)
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    private fun feedPreroll(s: Session) {
        val p = s.preroll ?: return
        var at = 0
        while (at < p.size) {
            val chunk = p.copyOfRange(at, minOf(p.size, at + CHUNK)); at += CHUNK
            s.audio.trySend(chunk); keep(s, chunk)
        }
        s.lastLoud = System.currentTimeMillis()
    }

    /**
     * Hands-free: the end is a pause of [END_PAUSE_MS] after words (the floor follows the room's
     * noise), [NOTHING_MS] with no words, or [MAX_HANDS_FREE_MS] in all.
     */
    private fun watchEnd(s: Session, chunk: FloatArray) {
        if (!s.handsFree || s.ended) return
        var sum = 0.0
        for (v in chunk) sum += v * v
        val rms = sqrt(sum / chunk.size).toFloat()
        val now = System.currentTimeMillis()
        if (s.lastLoud == 0L) s.lastLoud = now
        s.floor = if (rms < s.floor) rms * 0.3f + s.floor * 0.7f else s.floor * 0.995f + rms * 0.005f
        if (rms > maxOf(0.008f, s.floor * 3f)) s.lastLoud = now
        val words = joined(s).isNotBlank()
        val age = now - s.started
        val end = (words && now - s.lastLoud > END_PAUSE_MS) || (!words && age > NOTHING_MS) || age > MAX_HANDS_FREE_MS
        if (end) { s.ended = true; Log.i(TAG, "hands-free end after ${age} ms"); _ended.tryEmit(s.owner) }
    }

    /** The speech model's reading of [audio] in one go (the wake word's double check). */
    suspend fun hear(audio: FloatArray): String = withContext(modelThread) {
        runCatching {
            model.transcriber().transcribeWithoutStreaming(audio, RATE).lines.mapNotNull { it.text?.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        }.onFailure { Log.w(TAG, "hear failed", it) }.getOrDefault("")
    }

    private fun playDebug(s: Session, wav: File) {
        val samples = runCatching { readWavFloat(wav) }.getOrElse { return fail(s, "Can't read debug-voice.wav: ${it.message}") }
        feedPreroll(s)
        var at = 0
        while (s.running) {
            val chunk = FloatArray(CHUNK) { i -> samples.getOrElse(at + i) { 0f } }
            at += CHUNK
            var sum = 0.0
            for (v in chunk) sum += v * v
            val level = sqrt(sqrt(sum / CHUNK).toFloat() * 6f).coerceIn(0.04f, 1f)
            synchronized(s) { s.levels.addLast(level); while (s.levels.size > WAVE) s.levels.removeFirst() }
            s.audio.trySend(chunk)
            keep(s, chunk)
            publish(s)
            watchEnd(s, chunk)
            Thread.sleep(50)
        }
    }

    private suspend fun feed(s: Session) {
        val t = try { model.transcriber() } catch (e: Throwable) {
            Log.e(TAG, "speech model failed to load", e); return fail(s, "The speech model didn't load")
        }
        val listener = java.util.function.Consumer<TranscriptEvent> { e ->
            val line = when (e) {
                is TranscriptEvent.LineStarted -> e.line
                is TranscriptEvent.LineUpdated -> e.line
                is TranscriptEvent.LineTextChanged -> e.line
                is TranscriptEvent.LineCompleted -> e.line
                is TranscriptEvent.Error -> { Log.w(TAG, "transcriber", e.cause); null }
                else -> null
            }
            if (line != null) { synchronized(s) { s.lines[line.id] = line.text.orEmpty().trim() }; publish(s) }
        }
        t.addListener(listener)
        try {
            s.stream = t.createStream()
            t.startStream(s.stream)
            for (chunk in s.audio) {
                if (!scope.isActive) break
                t.addAudioToStream(s.stream, chunk, RATE)
            }
        } finally {
            t.removeListener(listener)
        }
    }

    private fun joined(s: Session): String {
        val all = synchronized(s) { s.lines.values.filter { it.isNotBlank() }.joinToString(" ") }
        return s.phrase?.strip(all) ?: all
    }

    private fun publish(s: Session) {
        if (session !== s || !s.running) return
        val levels = synchronized(s) { s.levels.toList() }
        _state.value = DictationState.Recording(s.owner, joined(s), levels, System.currentTimeMillis() - s.started)
    }

    private fun fail(s: Session, message: String) {
        s.running = false
        s.audio.close()
        if (session === s) session = null
        _state.value = DictationState.Failed(s.owner, message)
    }

    companion object {
        private const val TAG = "KilnDictation"
        const val RATE = 16_000
        private const val CHUNK = RATE / 20 // 50 ms
        const val WAVE = 60
        private const val END_PAUSE_MS = 1300L
        private const val NOTHING_MS = 7000L
        private const val MAX_HANDS_FREE_MS = 45_000L

        /** The samples of a little-endian 32-bit float WAV (`say -o x.wav --data-format=LEF32@16000`). */
        fun readWavFloat(f: File): FloatArray {
            val b = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            var p = 12
            while (p + 8 <= b.limit()) {
                val id = String(ByteArray(4) { b.get(p + it) })
                val len = b.getInt(p + 4)
                if (id == "data") { b.position(p + 8); return FloatArray(minOf(len, b.remaining()) / 4) { b.float } }
                p += 8 + len + (len and 1)
            }
            return FloatArray(0)
        }
        /** At most 10 minutes are kept for the full pass. */
        private const val MAX_FULL = RATE * 600
    }
}

/**
 * The bundled Moonshine model: its files ship as jniLibs (`libkilnstt-<name>.so`, extracted next to
 * the app's code on a phone, next to the APK on the Kiln system image), linked back under their own
 * names in files/stt for the library, which loads a folder. Loaded once, on first use.
 */
class SpeechModel(private val context: Context) {
    private var loaded: Transcriber? = null

    private fun lib(name: String) = com.hejitech.kiln.runtime.ModelFiles.file(context, "libkilnstt-${name.replace('.', '_')}.so")

    val bundled get() = FILES.all { lib(it).exists() }

    @Synchronized
    fun transcriber(): Transcriber {
        loaded?.let { return it }
        val dir = File(context.filesDir, "stt").apply { mkdirs() }
        for (name in FILES) {
            val link = File(dir, name)
            val target = lib(name).absolutePath
            val current = runCatching { Os.readlink(link.absolutePath) }.getOrNull()
            if (current != target) { link.delete(); Os.symlink(target, link.absolutePath) }
        }
        val t = Transcriber()
        t.setUpdateInterval(0.25)
        t.loadFromFiles(dir.absolutePath, JNI.MOONSHINE_MODEL_ARCH_SMALL_STREAMING)
        loaded = t
        return t
    }

    companion object {
        const val LABEL = "Moonshine small"
        val FILES = listOf(
            "adapter.ort", "cross_kv.ort", "decoder_kv.ort", "encoder.ort",
            "frontend.model.ort", "frontend.weights.ort", "streaming_config.json", "tokenizer.bin",
        )
    }
}
