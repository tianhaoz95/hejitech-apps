package com.hejitech.kiln.wake

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import com.hejitech.kiln.broker.AndroidPermissions
import com.hejitech.kiln.core.wake.WakePhrase
import com.hejitech.kiln.core.wake.WakeSensitivity
import com.hejitech.kiln.voice.Dictation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** The person's switches for "hey Ori" (Settings → Voice). Off until they turn it on. */
data class WakeSettings(
    val enabled: Boolean = false,
    val sensitivity: WakeSensitivity = WakeSensitivity.Normal,
    /** Also listen while the screen is locked; the request then waits for an unlock. */
    val whileLocked: Boolean = true,
    /** Only listen while plugged in (the tablet on its stand). */
    val onlyCharging: Boolean = false,
    /** Have the speech model confirm the phrase before waking: fewer false wakes, ~0.3 s later. */
    val doubleCheck: Boolean = true,
)

/** What the listener is doing, for Settings. */
sealed interface WakeStatus {
    data object Off : WakeStatus
    data object Listening : WakeStatus
    data class Paused(val why: String) : WakeStatus
    data class Unavailable(val why: String) : WakeStatus
}

/**
 * "Hey Ori" (decision #44): [WakeService] listens with a small on-phone detector and, on a wake
 * the speech model confirms, hands the microphone to [Dictation] hands-free (it stops by itself
 * when you stop talking) and opens the conversation, which sends what was said. Nothing heard
 * before the wake word leaves the 3-second buffer in memory.
 */
class Wake(private val app: Context, private val dictation: Dictation, private val permissions: AndroidPermissions) {
    private val prefs = app.getSharedPreferences("wake", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<WakeSettings> = _settings.asStateFlow()

    internal val _status = MutableStateFlow<WakeStatus>(WakeStatus.Off)
    val status: StateFlow<WakeStatus> = _status.asStateFlow()

    /** Each wake, for the shell to open the conversation if it is running. */
    private val _woke = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val woke: SharedFlow<Unit> = _woke.asSharedFlow()

    /** This build carries the detector's models. */
    val available get() = WakeModel.available(app)

    /** The phrase the double-check looks for; debug builds can test another model's ("jarvis"). */
    val phrase: WakePhrase get() = prefs.getString("debugName", null)?.let { WakePhrase.of(it) } ?: WakePhrase.ORI

    /** Origami may record from Android's hotword source (a system app): no mic indicator, yields to others. */
    val hotwordSource get() = app.checkSelfPermission("android.permission.CAPTURE_AUDIO_HOTWORD") == PackageManager.PERMISSION_GRANTED

    private fun read() = WakeSettings(
        enabled = prefs.getBoolean("enabled", false),
        sensitivity = runCatching { WakeSensitivity.valueOf(prefs.getString("sensitivity", null) ?: "") }.getOrDefault(WakeSensitivity.Normal),
        whileLocked = prefs.getBoolean("whileLocked", true),
        onlyCharging = prefs.getBoolean("onlyCharging", false),
        doubleCheck = prefs.getBoolean("doubleCheck", true),
    )

    /** Saves [s] and starts or stops the listener to match; asks for the microphone when turning on. */
    suspend fun set(s: WakeSettings) {
        if (s.enabled && !_settings.value.enabled && !permissions.ensure(Manifest.permission.RECORD_AUDIO)) {
            _status.value = WakeStatus.Unavailable("Origami needs the microphone to hear \"hey Ori\"")
            return
        }
        prefs.edit().putBoolean("enabled", s.enabled).putString("sensitivity", s.sensitivity.name)
            .putBoolean("whileLocked", s.whileLocked).putBoolean("onlyCharging", s.onlyCharging)
            .putBoolean("doubleCheck", s.doubleCheck).apply()
        _settings.value = s
        sync()
    }

    /** Debug builds: test with another wake model's phrase ("jarvis"), or null for "Ori". */
    fun setDebugName(name: String?) { prefs.edit().apply { if (name == null) remove("debugName") else putString("debugName", name) }.apply() }

    /** Starts the listener if it should run (at start-up, after a change), stops it if not. */
    fun sync() {
        val s = _settings.value
        when {
            !s.enabled -> { app.stopService(Intent(app, WakeService::class.java)); _status.value = WakeStatus.Off }
            !available -> _status.value = WakeStatus.Unavailable("This build doesn't have the \"hey Ori\" model yet")
            app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                _status.value = WakeStatus.Unavailable("Origami needs the microphone")
            else -> runCatching { app.startForegroundService(Intent(app, WakeService::class.java)) }
                .onFailure { Log.w(TAG, "couldn't start the listener", it); _status.value = WakeStatus.Paused("Open Origami once to start listening") }
        }
    }

    /**
     * A confirmed wake: [preroll] is the audio from just before the phrase to now. Dictation goes on
     * from it hands-free (so words said right after the phrase aren't lost), and the conversation opens.
     */
    internal fun wake(preroll: FloatArray) {
        Log.i(TAG, "wake")
        runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70).startTone(ToneGenerator.TONE_PROP_ACK, 150) }
        dictation.start(OWNER, preroll = preroll, handsFree = true, phrase = phrase)
        open()
    }

    /** The assist gesture or button (Origami as the assistant): the same, without a wake word. */
    fun assist() {
        if (dictation.state.value is com.hejitech.kiln.voice.DictationState.Recording) return
        dictation.start(OWNER, handsFree = true)
        _woke.tryEmit(Unit)
    }

    private fun open() {
        _woke.tryEmit(Unit)
        val i = Intent(app, com.hejitech.kiln.ui.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("screen", "agent").putExtra(EXTRA_WAKE, true)
        // Origami is the Home app, which Android lets start activities from the background.
        runCatching { app.startActivity(i) }.onFailure { Log.w(TAG, "couldn't open the conversation", it) }
    }

    companion object {
        const val TAG = "KilnWake"
        const val OWNER = "conversation"
        const val EXTRA_WAKE = "wake"
    }
}
