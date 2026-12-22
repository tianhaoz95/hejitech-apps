package com.hejitech.roarly.app.listening

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.hejitech.roarly.core.StoryLanguage

/**
 * Continuous speech-to-text listener backed by Android's SpeechRecognizer.
 * Emits partial and final utterances and normalized voice RMS levels (0..1) for the lantern glow.
 */
class SpeechListener(private val context: Context) {
    var onText: ((text: String, isFinal: Boolean) -> Unit)? = null
    var onLevel: ((level: Float) -> Unit)? = null
    var onError: ((message: String) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var currentLanguage: StoryLanguage = StoryLanguage.ENGLISH
    private var consecutiveFatalErrors = 0

    private val restartRunnable = Runnable {
        if (active) startSession()
    }

    fun start(language: StoryLanguage): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError?.invoke("Speech recognition isn't available on this device.")
            return false
        }
        currentLanguage = language
        active = true
        consecutiveFatalErrors = 0
        mainHandler.post {
            destroyRecognizer()
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(listener)
            }
            startSession()
        }
        return true
    }

    fun updateLanguage(language: StoryLanguage) {
        if (currentLanguage == language) return
        currentLanguage = language
        if (active) {
            mainHandler.post {
                mainHandler.removeCallbacks(restartRunnable)
                runCatching { recognizer?.cancel() }
                startSession()
            }
        }
    }

    fun stop() {
        active = false
        mainHandler.post {
            mainHandler.removeCallbacks(restartRunnable)
            destroyRecognizer()
            onLevel?.invoke(0f)
        }
    }

    private fun destroyRecognizer() {
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun startSession() {
        if (!active) return
        val locale = currentLanguage.speechLocales.firstOrNull() ?: "en-US"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        try {
            recognizer?.startListening(intent)
        } catch (t: Throwable) {
            Log.w("RoarlySpeech", "startListening failed: ${t.message}")
            scheduleRestart(500L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (active) mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveFatalErrors = 0
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            // Typical rmsdB ranges from -2 to 10; normalize cleanly to 0..1.
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            onLevel?.invoke(normalized)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            onLevel?.invoke(0f)
        }

        override fun onError(error: Int) {
            onLevel?.invoke(0f)
            if (!active) return
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                -> scheduleRestart(150L)

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(350L)

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    active = false
                    onError?.invoke("Roarly needs the microphone to hear your story.")
                }

                else -> {
                    consecutiveFatalErrors += 1
                    Log.w("RoarlySpeech", "SpeechRecognizer error=$error (count=$consecutiveFatalErrors)")
                    if (consecutiveFatalErrors >= 4) {
                        active = false
                        onError?.invoke("Listening was interrupted (code $error). Tap the lantern to start again.")
                    } else {
                        scheduleRestart(600L)
                    }
                }
            }
        }

        override fun onResults(results: Bundle?) {
            consecutiveFatalErrors = 0
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                onText?.invoke(text, true)
            }
            scheduleRestart(120L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                onText?.invoke(text, false)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
