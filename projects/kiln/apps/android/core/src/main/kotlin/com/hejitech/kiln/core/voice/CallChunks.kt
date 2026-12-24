package com.hejitech.kiln.core.voice

import kotlin.math.sqrt

/**
 * Cuts a call's audio into pieces for the speech model (decision #91). It cuts at a pause after at
 * least [minSec], or at [maxSec] whatever is being said, so each piece is a few sentences and the
 * transcript arrives while the call goes on. [add] takes frames as they are recorded; [flush] gives
 * what is left. Pieces that are all silence are dropped.
 */
class CallChunks(
    private val rate: Int,
    private val minSec: Double = 4.0,
    private val maxSec: Double = 15.0,
    private val pauseSec: Double = 0.7,
    private val quiet: Float = 0.01f,
) {
    private val buf = ArrayList<Float>()
    private var quietRun = 0
    private var voiced = false

    /** Seconds of audio cut so far (the start of the piece being collected). */
    var cutSec = 0.0
        private set

    data class Piece(val startSec: Double, val audio: FloatArray)

    fun add(frame: FloatArray): List<Piece> {
        if (frame.isEmpty()) return emptyList()
        var sum = 0.0
        for (v in frame) sum += v * v
        val loud = sqrt(sum / frame.size) >= quiet
        if (loud) { voiced = true; quietRun = 0 } else quietRun += frame.size
        for (v in frame) buf.add(v)
        val len = buf.size.toDouble() / rate
        val pause = quietRun >= pauseSec * rate
        return if (len >= maxSec || (len >= minSec && pause)) listOfNotNull(cut()) else emptyList()
    }

    fun flush(): Piece? = if (buf.isEmpty()) null else cut()

    private fun cut(): Piece? {
        val piece = if (voiced) Piece(cutSec, buf.toFloatArray()) else null
        cutSec += buf.size.toDouble() / rate
        buf.clear(); quietRun = 0; voiced = false
        return piece
    }

    companion object {
        /** "1:05" for 65 seconds into the call. */
        fun stamp(sec: Double): String { val s = sec.toInt(); return "%d:%02d".format(s / 60, s % 60) }
    }
}
