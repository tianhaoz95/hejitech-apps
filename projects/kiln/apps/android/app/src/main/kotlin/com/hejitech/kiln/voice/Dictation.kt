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
 * Speech to text on the phone, into whichever input panel asked (decision #27): Kiln's own
 * microphone loop (16 kHz mono float) feeds Moonshine v2 streaming small, bundled in the app
 * (runtime/voice-model.lock, [SpeechModel]), and the words appear as they are spoken. The
 * microphone starts at once; audio waits in a queue while the model loads on first use.
 * Nothing is recorded to disk and nothing leaves the phone.
 */
class Dictation(private val context: Context, private val permissions: AndroidPermissions) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val modelThread = Dispatchers.IO.limitedParallelism(1)
    private val model = SpeechModel(context)

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    val bundled get() = model.bundled

    private var session: Session? = null

    private class Session(val owner: String, val started: Long) {
        @Volatile var running = true
        val audio = Channel<FloatArray>(Channel.UNLIMITED)
        val lines = LinkedHashMap<Long, String>()
        val levels = ArrayDeque<Float>()
        var reader: Job? = null
        var feeder: Job? = null
        var stream = -1
    }

    /** Starts listening for [owner]; asks for the microphone first if Android hasn't granted it. */
    fun start(owner: String) {
        if (session != null) return
        val s = Session(owner, System.currentTimeMillis())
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

    /** Stops listening and returns everything heard (the last words flushed), or "" if cancelled or failed. */
    suspend fun finish(): String {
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
                publish(s)
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    private fun playDebug(s: Session, wav: File) {
        val samples = readWavFloat(wav)
        var at = 0
        while (s.running) {
            val chunk = FloatArray(CHUNK) { i -> samples.getOrElse(at + i) { 0f } }
            at += CHUNK
            var sum = 0.0
            for (v in chunk) sum += v * v
            val level = sqrt(sqrt(sum / CHUNK).toFloat() * 6f).coerceIn(0.04f, 1f)
            synchronized(s) { s.levels.addLast(level); while (s.levels.size > WAVE) s.levels.removeFirst() }
            s.audio.trySend(chunk)
            publish(s)
            Thread.sleep(50)
        }
    }

    /** The samples of a little-endian 32-bit float WAV (`say -o x.wav --data-format=LEF32@16000`). */
    private fun readWavFloat(f: File): FloatArray {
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

    private fun joined(s: Session) = synchronized(s) { s.lines.values.filter { it.isNotBlank() }.joinToString(" ") }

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
    }
}

/**
 * The bundled Moonshine model: its files ship as jniLibs (`libkilnstt-<name>.so`, extracted next to
 * the app's code on a phone, next to the APK on the Kiln system image), linked back under their own
 * names in files/stt for the library, which loads a folder. Loaded once, on first use.
 */
class SpeechModel(private val context: Context) {
    private var loaded: Transcriber? = null

    private fun lib(name: String) = File(context.applicationInfo.nativeLibraryDir, "libkilnstt-${name.replace('.', '_')}.so")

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
