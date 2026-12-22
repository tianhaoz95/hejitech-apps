package com.hejitech.roarly.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class StoryMode(val title: String, val tagline: String) {
    @SerialName("bedtime")
    BEDTIME("Bedtime", "Soft sounds; asks before surprises"),

    @SerialName("play")
    PLAY("Playtime", "Full volume; plays more on its own"),
}

@Serializable
enum class Automation(val title: String, val playThreshold: Double, val suggestThreshold: Double) {
    @SerialName("auto")
    AUTO("Mostly automatic", 0.6, 0.3),

    @SerialName("balanced")
    BALANCED("Balanced", 0.75, 0.4),

    @SerialName("ask")
    ASK("Mostly ask me", 0.94, 0.3),
}

data class Suggestion(
    val id: String = UUID.randomUUID().toString(),
    val cueID: String,
    val createdAtMs: Long,
    val score: Double,
)

sealed class StoryAction {
    data class Prepare(val cueID: String) : StoryAction()
    data class Play(val cueID: String, val volume: Double) : StoryAction()
    data class StartAmbient(val cueID: String, val volume: Double) : StoryAction()
    data class StopAmbient(val cueID: String) : StoryAction()
    data object FadeAll : StoryAction()
    data class Suggest(val suggestion: Suggestion) : StoryAction()
    data class Withdraw(val suggestionID: String) : StoryAction()
}

class StoryEngine(initialSettings: Settings = Settings()) {
    data class Settings(
        val mode: StoryMode = StoryMode.BEDTIME,
        val automation: Automation = Automation.BALANCED,
        val allowedCueIDs: Set<String> = SoundCatalog.all.map { it.id }.toSet(),
        val customTriggers: Map<String, List<String>> = emptyMap(),
        val language: StoryLanguage = StoryLanguage.ENGLISH,
        val suggestionLifetimeMs: Long = 9_000L,
        val cooldownMs: Long = 6_000L,
    )

    data class Review(
        val id: String,
        val cueID: String,
        val utterance: String,
        val story: List<String>,
        val score: Double,
    )

    var settings: Settings = initialSettings
        private set

    private val _activeAmbients = mutableSetOf<String>()
    val activeAmbients: Set<String> get() = _activeAmbients.toSet()

    private val _suggestions = mutableListOf<Suggestion>()
    val suggestions: List<Suggestion> get() = _suggestions.toList()

    private val _reviews = mutableListOf<Review>()
    val reviews: List<Review> get() = _reviews.toList()

    private val _history = mutableListOf<String>()
    val history: List<String> get() = _history.toList()

    private val _recentCueIDs = mutableListOf<String>()
    val recentCueIDs: List<String> get() = _recentCueIDs.toList()

    private var matcher: CueMatcher
    private var cues: Map<String, Cue>
    private val settledInUtterance = mutableSetOf<String>()
    private val lastPlayedMs = mutableMapOf<String, Long>()

    init {
        val allowed = SoundCatalog.all.filter { it.id in initialSettings.allowedCueIDs }
        cues = allowed.associateBy { it.id }
        matcher = CueMatcher(cues = allowed, customTriggers = initialSettings.customTriggers, language = initialSettings.language)
    }

    fun update(newSettings: Settings) {
        if (newSettings == settings) return
        settings = newSettings
        val allowed = SoundCatalog.all.filter { it.id in newSettings.allowedCueIDs }
        cues = allowed.associateBy { it.id }
        matcher = CueMatcher(cues = allowed, customTriggers = newSettings.customTriggers, language = newSettings.language)
    }

    private val lexicon: Lexicon get() = settings.language.lexicon

    internal val thresholds: Pair<Double, Double>
        get() {
            val play = settings.automation.playThreshold
            val suggest = settings.automation.suggestThreshold
            return if (settings.mode == StoryMode.BEDTIME) minOf(play + 0.05, 0.94) to suggest else play to suggest
        }

    fun volume(cue: Cue): Double = when (settings.mode) {
        StoryMode.BEDTIME -> when (cue.kind) {
            CueKind.AMBIENT -> 0.35
            CueKind.ONE_SHOT -> maxOf(0.3, 0.75 - 0.4 * cue.loudness)
        }
        StoryMode.PLAY -> when (cue.kind) {
            CueKind.AMBIENT -> 0.55
            CueKind.ONE_SHOT -> 0.9
        }
    }

    fun ingest(text: String, isFinal: Boolean, nowMs: Long = System.currentTimeMillis()): List<StoryAction> {
        val actions = expire(nowMs).toMutableList()
        val tokens = TextNormalizer.tokens(text)
        val mentions = matcher.mentions(tokens, recentCueIDs = _recentCueIDs)

        val best = mutableMapOf<String, Judgement>()
        val order = mutableListOf<String>()
        for (m in mentions) {
            val cue = cues[m.cueID] ?: continue
            if (!isFinal && lexicon.holdNamesAtEndOfPartial && !m.isSoundWord && m.endExclusive == tokens.size) continue
            val j = ContextJudge.judge(
                mention = m,
                tokens = tokens,
                isFinal = isFinal,
                soundWords = lexicon.words(cue).soundWords,
                language = settings.language,
            )
            if (m.cueID !in best) order.add(m.cueID)
            if ((best[m.cueID]?.score ?: -1.0) < j.score) best[m.cueID] = j
        }

        val (playAt, suggestAt) = thresholds
        for (id in order) {
            val cue = cues[id] ?: continue
            val j = best[id] ?: continue
            if (id in settledInUtterance) continue
            val existing = _suggestions.firstOrNull { it.cueID == id }
            if (j.score >= playAt && !j.isProvisional) {
                if (existing != null) actions += withdraw(existing.id)
                actions += fire(cue, nowMs, minGapMs = if (j.score >= 0.95) 2_500L else null)
                settledInUtterance.add(id)
            } else if (isFinal) {
                if (j.score < suggestAt) {
                    if (existing != null) actions += withdraw(existing.id)
                } else {
                    var sid = existing?.id
                    if (existing == null && !isPlayingOrCooling(cue, nowMs)) {
                        val s = Suggestion(cueID = id, createdAtMs = nowMs, score = j.score)
                        _suggestions.add(s)
                        actions += StoryAction.Prepare(id)
                        actions += StoryAction.Suggest(s)
                        sid = s.id
                    }
                    if (sid != null) {
                        _reviews.add(Review(id = sid, cueID = id, utterance = text, story = _history.takeLast(3), score = j.score))
                    }
                }
                settledInUtterance.add(id)
            } else if (existing != null && j.score < suggestAt && !j.isProvisional) {
                actions += withdraw(existing.id)
            } else if (j.score >= suggestAt && existing == null && !isPlayingOrCooling(cue, nowMs)) {
                val s = Suggestion(cueID = id, createdAtMs = nowMs, score = j.score)
                _suggestions.add(s)
                actions += StoryAction.Prepare(id)
                actions += StoryAction.Suggest(s)
            }
        }

        if (isFinal) {
            actions += endings(tokens)
            for (id in order) {
                if (id !in _recentCueIDs || _recentCueIDs.lastOrNull() != id) {
                    _recentCueIDs.removeAll { it == id }
                    _recentCueIDs.add(id)
                }
            }
            while (_recentCueIDs.size > 6) _recentCueIDs.removeAt(0)
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                _history.add(trimmed)
                while (_history.size > 8) _history.removeAt(0)
            }
            settledInUtterance.clear()
        }

        return actions
    }

    fun tap(cueID: String, nowMs: Long = System.currentTimeMillis()): List<StoryAction> {
        val actions = mutableListOf<StoryAction>()
        for (s in _suggestions.filter { it.cueID == cueID }) {
            actions += withdraw(s.id)
        }
        val cue = SoundCatalog.cue(cueID) ?: return actions
        if (cue.kind == CueKind.AMBIENT && cueID in _activeAmbients) {
            _activeAmbients.remove(cueID)
            actions += StoryAction.StopAmbient(cueID)
            return actions
        }
        lastPlayedMs.remove(cueID)
        actions += fire(cue, nowMs)
        return actions
    }

    fun resolve(reviewID: String, play: Boolean, nowMs: Long = System.currentTimeMillis()): List<StoryAction> {
        val review = _reviews.firstOrNull { it.id == reviewID } ?: return emptyList()
        _reviews.removeAll { it.id == reviewID }
        val suggestion = _suggestions.firstOrNull { it.id == reviewID } ?: return emptyList()
        val actions = withdraw(suggestion.id).toMutableList()
        if (play) {
            val cue = cues[review.cueID]
            if (cue != null) actions += fire(cue, nowMs)
        }
        return actions
    }

    fun abandonReview(id: String) {
        _reviews.removeAll { it.id == id }
    }

    fun stopAmbient(cueID: String): List<StoryAction> {
        if (!_activeAmbients.remove(cueID)) return emptyList()
        return listOf(StoryAction.StopAmbient(cueID))
    }

    fun tick(nowMs: Long = System.currentTimeMillis()): List<StoryAction> = expire(nowMs)

    fun reset(): List<StoryAction> {
        val actions = _suggestions.map { StoryAction.Withdraw(it.id) }.toMutableList<StoryAction>()
        if (_activeAmbients.isNotEmpty()) actions.add(StoryAction.FadeAll)
        _suggestions.clear()
        _reviews.clear()
        _activeAmbients.clear()
        _history.clear()
        _recentCueIDs.clear()
        settledInUtterance.clear()
        lastPlayedMs.clear()
        return actions
    }

    private fun isExclusivePlace(cue: Cue): Boolean =
        cue.kind == CueKind.AMBIENT && cue.category == CueCategory.PLACES && cue.id !in OVERLAY_PLACE_IDS

    private fun fire(cue: Cue, nowMs: Long, minGapMs: Long? = null): List<StoryAction> = when (cue.kind) {
        CueKind.AMBIENT -> {
            if (cue.id in _activeAmbients) {
                emptyList()
            } else {
                val actions = mutableListOf<StoryAction>()
                if (isExclusivePlace(cue)) {
                    for (oldID in _activeAmbients.sorted()) {
                        val oldCue = cues[oldID]
                        if (oldCue != null && isExclusivePlace(oldCue)) {
                            _activeAmbients.remove(oldID)
                            actions.add(StoryAction.StopAmbient(oldID))
                        }
                    }
                }
                _activeAmbients.add(cue.id)
                actions.add(StoryAction.StartAmbient(cue.id, volume(cue)))
                actions
            }
        }
        CueKind.ONE_SHOT -> {
            val last = lastPlayedMs[cue.id]
            val gap = minGapMs ?: settings.cooldownMs
            if (last != null && (nowMs - last) < gap) {
                emptyList()
            } else {
                lastPlayedMs[cue.id] = nowMs
                listOf(StoryAction.Play(cue.id, volume(cue)))
            }
        }
    }

    private fun isPlayingOrCooling(cue: Cue, nowMs: Long): Boolean {
        if (cue.kind == CueKind.AMBIENT) return cue.id in _activeAmbients
        val last = lastPlayedMs[cue.id] ?: return false
        return (nowMs - last) < settings.cooldownMs
    }

    private fun withdraw(id: String): List<StoryAction> {
        if (_suggestions.none { it.id == id }) return emptyList()
        _suggestions.removeAll { it.id == id }
        return listOf(StoryAction.Withdraw(id))
    }

    private fun expire(nowMs: Long): List<StoryAction> {
        val old = _suggestions.filter { (nowMs - it.createdAtMs) > settings.suggestionLifetimeMs }
        return old.flatMap { s ->
            _reviews.removeAll { it.id == s.id }
            withdraw(s.id)
        }
    }

    private fun endings(tokens: List<Token>): List<StoryAction> {
        val words = tokens.map { it.text }
        val endingWords = words.toMutableList()
        for (phrase in lexicon.notGoodnight) {
            if (phrase.size > endingWords.size) continue
            var i = 0
            while (i + phrase.size <= endingWords.size) {
                if (endingWords.subList(i, i + phrase.size) == phrase) {
                    repeat(phrase.size) { endingWords.removeAt(i) }
                    endingWords.add(i, "·")
                }
                i += 1
            }
        }
        if (_activeAmbients.isNotEmpty() && lexicon.goodnight.any { ContextJudge.contains(endingWords, it, lexicon) }) {
            _activeAmbients.clear()
            return listOf(StoryAction.FadeAll)
        }
        val actions = mutableListOf<StoryAction>()
        val weather = setOf("rain", "wind", "thunder")
        if (lexicon.clearSkies.any { ContextJudge.contains(words, it, lexicon) }) {
            for (id in _activeAmbients.intersect(weather)) {
                _activeAmbients.remove(id)
                actions.add(StoryAction.StopAmbient(id))
            }
        }
        val sentences = mutableListOf(mutableListOf<String>())
        for (t in tokens) {
            sentences.last().add(t.text)
            if (t.endsSentence) sentences.add(mutableListOf())
        }
        for (id in _activeAmbients.toList()) {
            val cue = cues[id] ?: continue
            val triggers = (lexicon.words(cue).triggers + (settings.customTriggers[id] ?: emptyList()))
                .map { TextNormalizer.words(it) }
            val stopped = sentences.any { sentence ->
                triggers.any { ContextJudge.contains(sentence, it, lexicon) } &&
                    lexicon.stopWords.any { ContextJudge.contains(sentence, it, lexicon) }
            }
            if (stopped) {
                _activeAmbients.remove(id)
                actions.add(StoryAction.StopAmbient(id))
            }
        }
        return actions
    }

    companion object {
        private val OVERLAY_PLACE_IDS = setOf("night", "fire")

        fun prioritizedVocabulary(
            allowedCueIDs: Set<String>,
            customTriggers: Map<String, List<String>> = emptyMap(),
            recentCueIDs: List<String> = emptyList(),
            language: StoryLanguage = StoryLanguage.ENGLISH,
            limit: Int = 300,
        ): List<String> {
            if (limit <= 0) return emptyList()
            val lexicon = language.lexicon
            val allowedCues = SoundCatalog.all.filter { it.id in allowedCueIDs }
            val byID = allowedCues.associateBy { it.id }

            val result = mutableListOf<String>()
            val seen = mutableSetOf<String>()
            fun add(words: List<String>) {
                for (raw in words) {
                    if (result.size >= limit) return
                    val w = raw.trim()
                    if (w.isEmpty()) continue
                    if (seen.add(w.lowercase())) result.add(w)
                }
            }

            for (cue in allowedCues) customTriggers[cue.id]?.let(::add)
            for (id in recentCueIDs.asReversed()) {
                val cue = byID[id] ?: continue
                val w = lexicon.words(cue)
                add(w.soundWords)
                add(w.triggers)
            }
            for (cue in allowedCues.filter { it.isFree }) {
                val w = lexicon.words(cue)
                add(w.soundWords)
                add(w.triggers)
            }
            for (cue in allowedCues.filter { !it.isFree }) {
                add(lexicon.words(cue).soundWords)
            }
            for (cue in allowedCues.filter { !it.isFree }) {
                lexicon.words(cue).triggers.firstOrNull()?.let { add(listOf(it)) }
            }
            for (cue in allowedCues.filter { !it.isFree }) {
                add(lexicon.words(cue).triggers.drop(1))
            }
            return result
        }
    }
}
