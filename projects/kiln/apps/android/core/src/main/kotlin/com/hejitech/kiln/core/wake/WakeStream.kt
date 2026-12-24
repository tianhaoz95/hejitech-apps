package com.hejitech.kiln.core.wake

/**
 * The three models of a wake word detector in openWakeWord's layout (decision #44): audio → a mel
 * spectrogram (32 bands, a row per 10 ms) → Google's speech embedding (96 numbers per 80 ms, from
 * 76 rows) → the wake word's classifier (a score 0..1 from the last 16 embeddings, ~1.3 s).
 * Only the last is trained for "hey Ori"; the first two are shared. Pure functions over arrays,
 * so the streaming below is testable without a model runtime.
 */
interface WakeModels {
    /** int16-scaled samples (16 kHz) → mel rows of [MEL_BANDS], as the model returns them. */
    fun mel(samples: FloatArray): Array<FloatArray>
    /** [EMBED_WINDOW] rows of [MEL_BANDS] (already transformed) → [EMBED_SIZE] numbers. */
    fun embed(rows: Array<FloatArray>): FloatArray
    /** [CLASSIFY_WINDOW] embeddings → the wake word's score, 0..1. */
    fun classify(embeddings: Array<FloatArray>): Float

    companion object {
        const val RATE = 16_000
        const val STEP = 1280 // 80 ms: one embedding, one score
        const val MEL_BANDS = 32
        const val EMBED_WINDOW = 76
        const val EMBED_SIZE = 96
        const val CLASSIFY_WINDOW = 16
    }
}

/**
 * Streams audio through [WakeModels] exactly as openWakeWord's `AudioFeatures._streaming_features`
 * does, so a classifier trained with openWakeWord scores the same on the phone: every 1280 samples
 * the mel model reads them plus the 480 before, its rows go through `x / 10 + 2`, the last 76 rows
 * make one embedding, and the last 16 embeddings make one score. Scores are 0 until 16 real
 * embeddings exist (openWakeWord pads with noise embeddings and ignores its first 5 scores).
 */
class WakeStream(private val models: WakeModels) {
    private val raw = FloatArray(WakeModels.STEP + CONTEXT)
    private var pending = FloatArray(WakeModels.STEP)
    private var pendingCount = 0
    private var filled = 0
    private val melRows = ArrayDeque<FloatArray>()
    private val embeddings = ArrayDeque<FloatArray>()

    init { reset() }

    fun reset() {
        raw.fill(0f); pendingCount = 0; filled = 0
        melRows.clear(); embeddings.clear()
        repeat(WakeModels.EMBED_WINDOW) { melRows.addLast(FloatArray(WakeModels.MEL_BANDS) { 1f }) }
    }

    /**
     * Adds [samples] in -1..1 (any count) and returns one score per 80 ms step they completed,
     * oldest first; usually none or one.
     */
    fun push(samples: FloatArray): FloatArray {
        val out = ArrayList<Float>(1)
        for (v in samples) {
            pending[pendingCount++] = v * 32767f
            if (pendingCount == WakeModels.STEP) { out += step(); pendingCount = 0 }
        }
        return out.toFloatArray()
    }

    private fun step(): Float {
        // raw keeps the last STEP + CONTEXT samples: shift, append this step.
        System.arraycopy(raw, WakeModels.STEP, raw, 0, CONTEXT)
        System.arraycopy(pending, 0, raw, CONTEXT, WakeModels.STEP)
        filled = minOf(filled + WakeModels.STEP, raw.size)
        val input = if (filled < raw.size) raw.copyOfRange(raw.size - filled, raw.size) else raw.copyOf()
        for (row in models.mel(input)) {
            melRows.addLast(FloatArray(row.size) { row[it] / 10f + 2f })
        }
        while (melRows.size > MEL_KEEP) melRows.removeFirst()
        val window = melRows.toList().takeLast(WakeModels.EMBED_WINDOW).toTypedArray()
        embeddings.addLast(models.embed(window))
        while (embeddings.size > WakeModels.CLASSIFY_WINDOW) embeddings.removeFirst()
        if (embeddings.size < WakeModels.CLASSIFY_WINDOW) return 0f
        return models.classify(embeddings.toTypedArray()).coerceIn(0f, 1f)
    }

    companion object {
        /** The mel model's look-back: 3 hops of 160 samples. */
        const val CONTEXT = 480
        private const val MEL_KEEP = 200
    }
}

/** How eager the detector is: the score a step needs. */
enum class WakeSensitivity(val label: String, val threshold: Float) {
    Low("Low", 0.7f), Normal("Normal", 0.5f), High("High", 0.3f)
}

/**
 * Turns scores into wakes: [patience] steps in a row at or above the threshold fire once, then
 * nothing for [refractorySteps] (a wake word is heard over several steps; one wake, not three).
 */
class WakeGate(var sensitivity: WakeSensitivity = WakeSensitivity.Normal, private val patience: Int = 1, private val refractorySteps: Int = 25) {
    private var run = 0
    private var quiet = 0

    /** True when this score completes a wake. */
    fun offer(score: Float): Boolean {
        if (quiet > 0) { quiet--; run = 0; return false }
        run = if (score >= sensitivity.threshold) run + 1 else 0
        if (run < patience) return false
        run = 0; quiet = refractorySteps
        return true
    }

    fun reset() { run = 0; quiet = 0 }
}
