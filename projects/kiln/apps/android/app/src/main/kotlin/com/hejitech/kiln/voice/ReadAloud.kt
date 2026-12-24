package com.hejitech.kiln.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.hejitech.kiln.core.voice.Spoken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Read aloud (decision #52): the speaker under a reply reads it with Origami's own voice (#59), or
 * the phone's speech engine in a build without it. Nothing leaves the phone that the engine itself
 * doesn't send. With no engine at all [available] stays false and the button isn't drawn.
 */
class ReadAloud(private val context: Context) {
    private val _available = MutableStateFlow(false)
    val available: StateFlow<Boolean> = _available.asStateFlow()
    /** The timeline key of the reply being read, if any. */
    private val _reading = MutableStateFlow<String?>(null)
    val reading: StateFlow<String?> = _reading.asStateFlow()
    private var tts: TextToSpeech? = null
    private var started = false
    private var lastPiece = ""

    /** Connects to the engine once; cheap to call again. */
    fun prepare() {
        if (started) return
        started = true
        var engine: TextToSpeech? = null
        // Origami's own voice when the app has it (decision #59), so replies sound the same on every phone.
        val own = Kokoro.available(context)
        val listener = TextToSpeech.OnInitListener { status ->
            val ok = status == TextToSpeech.SUCCESS && engine?.engines?.isNotEmpty() == true
            Log.i(TAG, "engine ${engine?.defaultEngine}: ${if (ok) "ready" else "none ($status)"}")
            if (!ok) { engine?.shutdown(); return@OnInitListener }
            engine!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) {}
                override fun onDone(id: String) { if (id == lastPiece) _reading.value = null }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String) { _reading.value = null }
                override fun onStop(id: String, interrupted: Boolean) {}
            })
            tts = engine
            _available.value = true
        }
        engine = if (own) TextToSpeech(context.applicationContext, listener, context.packageName) else TextToSpeech(context.applicationContext, listener)
    }

    /** Reads the reply, or stops if it is the one being read. */
    fun toggle(key: String, markdown: String) {
        val t = tts ?: return
        if (_reading.value == key) { stop(); return }
        t.stop()
        val pieces = Spoken.pieces(Spoken.text(markdown))
        if (pieces.isEmpty()) return
        _reading.value = key
        pieces.forEachIndexed { i, p ->
            val id = "$key#$i"
            if (i == pieces.lastIndex) lastPiece = id
            t.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    fun stop() {
        tts?.stop()
        _reading.value = null
    }

    private companion object { const val TAG = "KilnReadAloud" }
}
