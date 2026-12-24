package com.hejitech.kiln.voice

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.util.Log

/**
 * Origami's voice as the system's speech engine (decision #59): any TextToSpeech user (read aloud,
 * the agent's `speak`, Android's own) gets Kokoro, on the phone. English only. Google's GSI ships no
 * engine, so on the image this is the only one.
 */
class OrigamiVoice : TextToSpeechService() {
    @Volatile private var stopped = false
    private val model by lazy { runCatching { Kokoro.load(this) }.onFailure { Log.e(TAG, "load failed", it) }.getOrNull() }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int = when {
        lang == null || !lang.startsWith("en") -> TextToSpeech.LANG_NOT_SUPPORTED
        country == null || country.isEmpty() -> TextToSpeech.LANG_AVAILABLE
        country == "USA" || country == "US" -> TextToSpeech.LANG_COUNTRY_AVAILABLE
        else -> TextToSpeech.LANG_AVAILABLE
    }

    override fun onGetLanguage(): Array<String> = arrayOf("eng", "USA", "")

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int = onIsLanguageAvailable(lang, country, variant)

    override fun onStop() { stopped = true }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val k = model ?: run { callback.error(TextToSpeech.ERROR_SYNTHESIS); return }
        val text = request.charSequenceText?.toString().orEmpty()
        if (callback.start(Kokoro.RATE, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return
        val speed = (request.speechRate / 100f).coerceIn(0.5f, 2f)
        // Synthesis time alone: audioAvailable blocks while the audio plays.
        var busy = 0L
        var samples = 0L
        var first = -1L
        val t0 = System.currentTimeMillis()
        for (piece in k.pieces(text)) {
            if (stopped) break
            val ts = System.currentTimeMillis()
            val audio = runCatching { k.synthesize(piece, speed) }.getOrElse { Log.e(TAG, "synthesis failed", it); callback.error(); return }
            busy += System.currentTimeMillis() - ts
            if (first < 0) first = System.currentTimeMillis() - t0
            samples += audio.size
            val bytes = ByteArray(audio.size * 2)
            for (i in audio.indices) {
                val v = (audio[i].coerceIn(-1f, 1f) * 32767).toInt()
                bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte()
            }
            val max = callback.maxBufferSize
            var off = 0
            while (off < bytes.size && !stopped) {
                val n = minOf(max, bytes.size - off)
                if (callback.audioAvailable(bytes, off, n) != TextToSpeech.SUCCESS) return
                off += n
            }
        }
        Log.i(TAG, "%.1f s of speech: synthesis %.1f s, first audio after %.1f s".format(samples / Kokoro.RATE.toFloat(), busy / 1000f, first / 1000f))
        if (!stopped) callback.done()
    }

    private companion object { const val TAG = "OrigamiVoice" }
}
