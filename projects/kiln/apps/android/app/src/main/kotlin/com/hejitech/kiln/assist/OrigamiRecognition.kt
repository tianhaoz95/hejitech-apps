package com.hejitech.kiln.assist

import android.annotation.SuppressLint
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.util.Log
import com.hejitech.kiln.KilnApp
import com.hejitech.kiln.voice.Dictation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Origami as the phone's speech recognizer (decision #98; an assistant must offer one): other apps'
 * mic buttons hear through Origami's own speech model, on the phone, nothing sent anywhere. Listens
 * until the speaker stops (about a second of quiet after speech) or 20 seconds, then transcribes.
 */
class OrigamiRecognition : RecognitionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    @SuppressLint("MissingPermission")
    override fun onStartListening(intent: Intent?, cb: Callback) {
        job?.cancel()
        val app = applicationContext as KilnApp
        if (!app.ready) return cb.error(SpeechRecognizer.ERROR_SERVER)
        job = scope.launch {
            val rate = Dictation.RATE
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val rec = runCatching {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, rate))
            }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                ?: return@launch cb.error(SpeechRecognizer.ERROR_AUDIO)
            val heard = FloatArray(rate * 20)
            var len = 0
            val frame = FloatArray(rate / 20) // 50 ms
            var spoke = false
            var quietMs = 0
            try {
                rec.startRecording()
                cb.readyForSpeech(Bundle())
                while (isActive && len < heard.size - frame.size) {
                    val n = rec.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING)
                    if (n <= 0) break
                    var e = 0f
                    for (i in 0 until n) { heard[len++] = frame[i]; e += frame[i] * frame[i] }
                    val rms = sqrt(e / n)
                    cb.rmsChanged(20f * kotlin.math.log10(rms.coerceAtLeast(1e-5f)) + 60f)
                    if (rms > 0.02f) { if (!spoke) cb.beginningOfSpeech(); spoke = true; quietMs = 0 }
                    else if (spoke) { quietMs += 50; if (quietMs >= 1100) break }
                    else if (len > rate * 6) break // nothing said in 6 s
                }
            } finally { runCatching { rec.stop() }; rec.release() }
            if (!isActive) return@launch
            cb.endOfSpeech()
            if (!spoke) return@launch cb.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            val words = runCatching { app.kiln.dictation.hear(heard.copyOf(len)) }
                .onFailure { Log.w("KilnRecognition", "couldn't transcribe", it) }.getOrNull()?.trim()
            if (words.isNullOrEmpty()) return@launch cb.error(SpeechRecognizer.ERROR_NO_MATCH)
            cb.results(Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(words))
                putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(1f))
            })
        }
    }

    override fun onStopListening(cb: Callback) { /* the loop ends on its own at the next quiet */ }

    override fun onCancel(cb: Callback) { job?.cancel() }

    override fun onDestroy() { job?.cancel(); super.onDestroy() }
}
