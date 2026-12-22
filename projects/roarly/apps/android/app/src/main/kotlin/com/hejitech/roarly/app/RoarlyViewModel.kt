package com.hejitech.roarly.app

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hejitech.roarly.app.audio.AudioHub
import com.hejitech.roarly.app.listening.SpeechListener
import com.hejitech.roarly.app.listening.StoryListeningService
import com.hejitech.roarly.app.wear.PhoneWatchBridge
import com.hejitech.roarly.core.Automation
import com.hejitech.roarly.core.Cue
import com.hejitech.roarly.core.SoundCatalog
import com.hejitech.roarly.core.StoryAction
import com.hejitech.roarly.core.StoryEngine
import com.hejitech.roarly.core.StoryLanguage
import com.hejitech.roarly.core.StoryMode
import com.hejitech.roarly.core.Suggestion
import com.hejitech.roarly.core.WatchLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

enum class SoundOutput(val title: String) {
    PHONE("Phone"),
    WATCH("Wear OS watch"),
}

sealed class PaywallReason {
    data object Browse : PaywallReason()
    data class Sound(val cueID: String) : PaywallReason()
    data object CustomWords : PaywallReason()
    data object Watch : PaywallReason()
    data object Pocket : PaywallReason()
}

data class LastPlayed(val cueID: String, val atMs: Long)

data class RoarlyUiState(
    val onboarded: Boolean = false,
    val mode: StoryMode = StoryMode.BEDTIME,
    val automation: Automation = Automation.BALANCED,
    val language: StoryLanguage = StoryLanguage.ENGLISH,
    val output: SoundOutput = SoundOutput.PHONE,
    val showWords: Boolean = true,
    val bedtimeSleepMinutes: Int = 10,
    val isPro: Boolean = false,
    val customWords: Map<String, List<String>> = emptyMap(),
    val disabledCueIDs: Set<String> = emptySet(),
    val isListening: Boolean = false,
    val isStarting: Boolean = false,
    val status: String = "",
    val errorMessage: String? = null,
    val finishedLines: List<String> = emptyList(),
    val liveLine: String = "",
    val suggestions: List<Suggestion> = emptyList(),
    val ambients: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val lastPlayed: LastPlayed? = null,
    val level: Float = 0f,
    val pocketMode: Boolean = false,
    val showModesHelp: Boolean = false,
    val showLibrary: Boolean = false,
    val showSettings: Boolean = false,
    val showWhatsNew: Boolean = false,
    val paywallReason: PaywallReason? = null,
    val isWatchConnected: Boolean = false,
)

class RoarlyViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("roarly_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    val audio = AudioHub(app)
    private val listener = SpeechListener(app)
    private val engine = StoryEngine()

    private val _ui = MutableStateFlow(loadInitialState())
    val ui: StateFlow<RoarlyUiState> = _ui.asStateFlow()

    private var tickerJob: Job? = null
    private var demoJob: Job? = null
    private var lastActivityMs = System.currentTimeMillis()
    private var sleepFading = false

    init {
        PhoneWatchBridge.init(app)
        PhoneWatchBridge.onTap = { id -> viewModelScope.launch { tap(id, fromWatch = true) } }
        PhoneWatchBridge.onToggleListening = { viewModelScope.launch { toggleListening(hasMicPermission = true) } }
        PhoneWatchBridge.currentState = { currentWatchState() }

        StoryListeningService.onStopRequested = { viewModelScope.launch { stop() } }

        listener.onText = { text, isFinal -> viewModelScope.launch { heard(text, isFinal) } }
        listener.onLevel = { lvl -> _ui.update { it.copy(level = lvl) } }
        listener.onError = { msg ->
            viewModelScope.launch {
                _ui.update { it.copy(errorMessage = msg) }
                stop()
            }
        }

        viewModelScope.launch {
            PhoneWatchBridge.isWatchConnected.collect { connected ->
                _ui.update { it.copy(isWatchConnected = connected) }
            }
        }

        syncEngineSettings()
        pushWatchState()
    }

    private fun loadInitialState(): RoarlyUiState {
        val defaultLang = StoryLanguage.matching(Locale.getDefault().language)
        val lang = StoryLanguage.fromId(prefs.getString("storyLanguage", null)) ?: defaultLang
        val mode = runCatching { StoryMode.valueOf(prefs.getString("mode", StoryMode.BEDTIME.name)!!) }
            .getOrDefault(StoryMode.BEDTIME)
        val automation = runCatching { Automation.valueOf(prefs.getString("automation", Automation.BALANCED.name)!!) }
            .getOrDefault(Automation.BALANCED)
        val output = runCatching { SoundOutput.valueOf(prefs.getString("output", SoundOutput.PHONE.name)!!) }
            .getOrDefault(SoundOutput.PHONE)
        val customWords: Map<String, List<String>> = prefs.getString("customWords", null)?.let { raw ->
            runCatching { json.decodeFromString<Map<String, List<String>>>(raw) }.getOrNull()
        } ?: emptyMap()
        val disabled: Set<String> = prefs.getString("disabledCueIDs", null)?.let { raw ->
            runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrNull()
        } ?: emptySet()

        val seenWhatsNew = prefs.getString("whatsNewSeen", null)
        val showWhatsNew = if (seenWhatsNew == null) {
            prefs.edit().putString("whatsNewSeen", WHATS_NEW_VERSION).apply()
            false
        } else {
            seenWhatsNew != WHATS_NEW_VERSION
        }

        return RoarlyUiState(
            onboarded = prefs.getBoolean("onboarded", false),
            mode = mode,
            automation = automation,
            language = lang,
            output = output,
            showWords = prefs.getBoolean("showWords", true),
            bedtimeSleepMinutes = prefs.getInt("bedtimeSleepMinutes", 10),
            isPro = prefs.getBoolean("proUnlocked", false),
            customWords = customWords,
            disabledCueIDs = disabled,
            showWhatsNew = showWhatsNew,
        )
    }

    fun isUnlocked(cue: Cue): Boolean = cue.isFree || _ui.value.isPro
    fun isMuted(cue: Cue): Boolean = cue.id in _ui.value.disabledCueIDs

    private fun allowedCueIDs(state: RoarlyUiState = _ui.value): Set<String> =
        SoundCatalog.all
            .filter { (it.isFree || state.isPro) && it.id !in state.disabledCueIDs }
            .map { it.id }
            .toSet()

    private fun syncEngineSettings() {
        val s = _ui.value
        engine.update(
            StoryEngine.Settings(
                mode = s.mode,
                automation = s.automation,
                allowedCueIDs = allowedCueIDs(s),
                customTriggers = if (s.isPro) s.customWords else emptyMap(),
                language = s.language,
            ),
        )
    }

    fun completeOnboarding() {
        prefs.edit().putBoolean("onboarded", true).apply()
        _ui.update { it.copy(onboarded = true) }
    }

    fun setMode(mode: StoryMode) {
        prefs.edit().putString("mode", mode.name).apply()
        if (mode == StoryMode.BEDTIME) lastActivityMs = System.currentTimeMillis()
        _ui.update { it.copy(mode = mode) }
        syncEngineSettings()
        pushWatchState()
        updateForegroundNotification()
    }

    fun setAutomation(automation: Automation) {
        prefs.edit().putString("automation", automation.name).apply()
        _ui.update { it.copy(automation = automation) }
        syncEngineSettings()
    }

    fun setLanguage(language: StoryLanguage) {
        if (_ui.value.language == language) return
        prefs.edit().putString("storyLanguage", language.id).apply()
        _ui.update { it.copy(language = language) }
        syncEngineSettings()
        listener.updateLanguage(language)
    }

    fun setOutput(output: SoundOutput) {
        prefs.edit().putString("output", output.name).apply()
        _ui.update { it.copy(output = output) }
        pushWatchState()
    }

    fun setShowWords(show: Boolean) {
        prefs.edit().putBoolean("showWords", show).apply()
        _ui.update { it.copy(showWords = show) }
    }

    fun setBedtimeSleepMinutes(minutes: Int) {
        prefs.edit().putInt("bedtimeSleepMinutes", minutes).apply()
        _ui.update { it.copy(bedtimeSleepMinutes = minutes) }
    }

    fun setCustomWords(cueID: String, words: List<String>) {
        val updated = _ui.value.customWords.toMutableMap()
        if (words.isEmpty()) updated.remove(cueID) else updated[cueID] = words
        prefs.edit().putString("customWords", json.encodeToString(updated)).apply()
        _ui.update { it.copy(customWords = updated) }
        syncEngineSettings()
    }

    fun toggleMuted(cue: Cue) {
        val updated = _ui.value.disabledCueIDs.toMutableSet()
        val nowMuted = if (cue.id in updated) {
            updated.remove(cue.id)
            false
        } else {
            updated.add(cue.id)
            true
        }
        prefs.edit().putString("disabledCueIDs", json.encodeToString(updated.sorted())).apply()
        _ui.update { it.copy(disabledCueIDs = updated) }
        syncEngineSettings()
        if (nowMuted && cue.id in _ui.value.ambients) {
            stopAmbient(cue.id)
        }
    }

    fun unlockProLocally() {
        prefs.edit().putBoolean("proUnlocked", true).apply()
        _ui.update { it.copy(isPro = true, paywallReason = null) }
        syncEngineSettings()
        pushWatchState()
    }

    fun openPaywall(reason: PaywallReason) {
        _ui.update { it.copy(paywallReason = reason) }
    }

    fun closePaywall() {
        _ui.update { it.copy(paywallReason = null) }
    }

    fun setShowLibrary(show: Boolean) = _ui.update { it.copy(showLibrary = show) }
    fun setShowSettings(show: Boolean) = _ui.update { it.copy(showSettings = show) }
    fun setShowModesHelp(show: Boolean) = _ui.update { it.copy(showModesHelp = show) }
    fun setShowWhatsNew(show: Boolean) {
        if (!show) prefs.edit().putString("whatsNewSeen", WHATS_NEW_VERSION).apply()
        _ui.update { it.copy(showWhatsNew = show) }
    }

    fun enterPocket() {
        val s = _ui.value
        if (!s.isPro) {
            openPaywall(PaywallReason.Pocket)
            return
        }
        if (!s.isListening) return
        _ui.update { it.copy(pocketMode = true) }
    }

    fun exitPocket() {
        _ui.update { it.copy(pocketMode = false) }
    }

    fun toggleListening(hasMicPermission: Boolean) {
        if (_ui.value.isListening || _ui.value.isStarting) {
            stop()
        } else {
            start(hasMicPermission)
        }
    }

    fun start(hasMicPermission: Boolean) {
        if (_ui.value.isListening || _ui.value.isStarting) return
        if (!hasMicPermission) {
            _ui.update {
                it.copy(errorMessage = "Roarly needs the microphone to hear your story. Allow microphone access to begin.")
            }
            return
        }
        _ui.update { it.copy(errorMessage = null, isStarting = true, status = "Getting ready…") }
        val started = listener.start(_ui.value.language)
        if (!started) {
            _ui.update { it.copy(isStarting = false, status = "") }
            return
        }
        sleepFading = false
        lastActivityMs = System.currentTimeMillis()
        _ui.update { it.copy(isStarting = false, isListening = true, status = "Listening") }
        startTicker()
        updateForegroundNotification()
        pushWatchState()
        Log.i("Roarly", "listening (${_ui.value.language.englishName}, mode=${_ui.value.mode.name}, ${_ui.value.automation.name})")
    }

    fun stop(keepSounds: Boolean = false) {
        tickerJob?.cancel()
        tickerJob = null
        demoJob?.cancel()
        demoJob = null
        sleepFading = false
        listener.stop()
        if (!keepSounds) audio.stopAll()
        handle(engine.reset())
        StoryListeningService.stop(getApplication())
        if (_ui.value.output == SoundOutput.WATCH) PhoneWatchBridge.sendStopAll()
        _ui.update {
            it.copy(
                isListening = false,
                isStarting = false,
                status = "",
                liveLine = "",
                level = 0f,
                pocketMode = false,
            )
        }
        pushWatchState()
    }

    fun heard(text: String, isFinal: Boolean) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        lastActivityMs = System.currentTimeMillis()
        sleepFading = false
        val actions = engine.ingest(trimmed, isFinal = isFinal)
        if (isFinal) {
            _ui.update { it.copy(finishedLines = (it.finishedLines + trimmed).takeLast(12), liveLine = "") }
            Log.i("Roarly", "heard: $trimmed")
        } else {
            _ui.update { it.copy(liveLine = trimmed) }
        }
        handle(actions)
    }

    fun tap(cueID: String, fromWatch: Boolean = false) {
        val cue = SoundCatalog.cue(cueID) ?: return
        if (!isUnlocked(cue)) {
            if (!fromWatch) openPaywall(PaywallReason.Sound(cue.id))
            return
        }
        if (!_ui.value.isListening) {
            audio.preview(cue, volume = engine.volume(cue))
            bump(cueID)
            return
        }
        lastActivityMs = System.currentTimeMillis()
        sleepFading = false
        handle(engine.tap(cueID))
    }

    fun stopAmbient(id: String) {
        handle(engine.stopAmbient(id))
    }

    fun previewSound(cue: Cue, volume: Double = 0.8) {
        audio.preview(cue, volume)
    }

    private fun handle(actions: List<StoryAction>) {
        if (actions.isEmpty()) return
        val out = _ui.value.output
        for (action in actions) {
            when (action) {
                is StoryAction.Prepare -> SoundCatalog.cue(action.cueID)?.let { audio.preload(it) }
                is StoryAction.Play -> {
                    val cue = SoundCatalog.cue(action.cueID) ?: continue
                    if (!(out == SoundOutput.WATCH && PhoneWatchBridge.sendPlay(action.cueID, action.volume))) {
                        audio.play(cue, action.volume)
                    }
                    bump(action.cueID)
                    Log.i("Roarly", "play ${action.cueID} (vol=${"%.2f".format(action.volume)})")
                }
                is StoryAction.StartAmbient -> {
                    val cue = SoundCatalog.cue(action.cueID) ?: continue
                    if (!(out == SoundOutput.WATCH && PhoneWatchBridge.sendAmbient(action.cueID, on = true, volume = action.volume))) {
                        audio.startAmbient(cue, action.volume)
                    }
                    bump(action.cueID)
                    Log.i("Roarly", "start ambient ${action.cueID}")
                }
                is StoryAction.StopAmbient -> {
                    audio.stopAmbient(action.cueID)
                    if (out == SoundOutput.WATCH) PhoneWatchBridge.sendAmbient(action.cueID, on = false)
                    Log.i("Roarly", "stop ambient ${action.cueID}")
                }
                StoryAction.FadeAll -> {
                    audio.fadeAll()
                    if (out == SoundOutput.WATCH) PhoneWatchBridge.sendStopAll()
                    Log.i("Roarly", "fade all")
                }
                is StoryAction.Suggest -> {
                    Log.i("Roarly", "suggest ${action.suggestion.cueID} (${"%.2f".format(action.suggestion.score)})")
                }
                is StoryAction.Withdraw -> Unit
            }
        }
        _ui.update {
            it.copy(
                suggestions = engine.suggestions,
                ambients = engine.activeAmbients.sorted(),
            )
        }
        updateForegroundNotification()
        pushWatchState()
    }

    private fun bump(id: String) {
        val now = System.currentTimeMillis()
        _ui.update { state ->
            val updated = (listOf(id) + state.recent.filter { it != id }).take(8)
            state.copy(lastPlayed = LastPlayed(id, now), recent = updated)
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                handle(engine.tick())
                checkBedtimeSleepTimer()
            }
        }
    }

    private fun checkBedtimeSleepTimer() {
        val s = _ui.value
        if (!s.isListening || sleepFading || s.mode != StoryMode.BEDTIME || s.bedtimeSleepMinutes <= 0) return
        val idleMs = System.currentTimeMillis() - lastActivityMs
        if (idleMs < s.bedtimeSleepMinutes * 60_000L) return
        sleepFading = true
        audio.fadeAll(durationMs = 4_000L)
        if (s.output == SoundOutput.WATCH) PhoneWatchBridge.sendStopAll()
        viewModelScope.launch {
            delay(4_000L)
            if (_ui.value.isListening && sleepFading) stop(keepSounds = false)
        }
    }

    private fun updateForegroundNotification() {
        val s = _ui.value
        if (!s.isListening) return
        val ambientLabels = s.ambients.mapNotNull { id ->
            SoundCatalog.cue(id)?.let { "${it.emoji} ${it.name}" }
        }.joinToString(" · ")
        StoryListeningService.start(getApplication(), s.mode.title, ambientLabels)
    }

    private fun currentWatchState(): WatchLink.State {
        val s = _ui.value
        return WatchLink.State(
            listening = s.isListening,
            mode = s.mode,
            soundsOnWatch = s.output == SoundOutput.WATCH,
            ambients = s.ambients,
            suggestions = s.suggestions.map { it.cueID },
            recent = s.recent,
            isPro = s.isPro,
        )
    }

    private fun pushWatchState() {
        PhoneWatchBridge.pushState(currentWatchState())
    }

    /** Debug helper: feeds a scripted story through the real StoryEngine without needing a mic. */
    fun startDemoStory() {
        demoJob?.cancel()
        sleepFading = false
        lastActivityMs = System.currentTimeMillis()
        _ui.update {
            it.copy(
                onboarded = true,
                isListening = true,
                status = "Listening",
                errorMessage = null,
            )
        }
        startTicker()
        pushWatchState()
        demoJob = viewModelScope.launch {
            val lines = listOf(
                "Once upon a time, it started to rain in the forest.",
                "Suddenly, a lion roared!",
                "Then they heard a gentle owl in the tree.",
                "A tiger is chasing them through the tall grass!",
                "Knock knock! Who's there?",
            )
            for (line in lines) {
                heard(line, isFinal = true)
                delay(2_200L)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stop()
    }

    companion object {
        const val WHATS_NEW_VERSION = "0.6.0"
    }
}
