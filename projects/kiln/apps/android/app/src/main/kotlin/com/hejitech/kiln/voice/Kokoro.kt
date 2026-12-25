package com.hejitech.kiln.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.hejitech.kiln.core.voice.G2p
import com.hejitech.kiln.core.voice.VoiceTokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Origami's voice (decision #59): Kokoro-82M (int8) on ONNX Runtime, the app's own copy (the one
 * the wake word uses). Text → sentences → [G2p] phonemes → token pieces → 24 kHz audio, a piece at
 * a time, so speech starts after the first sentence. The uint8 export: on the Yoga Tab it runs at
 * about 0.4× real time, twice as fast as the int8 one (dynamic int8 convolutions are slow on its cores). Model and voice ship as jniLibs
 * (`libkilntts-model.so`, `libkilntts-voice.so`); lexicon and vocab as `assets/tts/`.
 */
class Kokoro private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    private val styles: FloatArray,
    private val g2p: G2p,
    private val vocab: Map<Char, Int>,
) : AutoCloseable {

    /** The token pieces [text] is read as. */
    fun pieces(text: String): List<IntArray> = VoiceTokens.sentences(text).flatMap { VoiceTokens.pieces(g2p.phonemes(it), vocab) }

    /** One piece's audio, 24 kHz mono floats; [speed] 1.0 is the voice's own pace. */
    fun synthesize(ids: IntArray, speed: Float = 1f): FloatArray {
        val tokens = LongArray(ids.size + 2).also { t -> ids.forEachIndexed { i, v -> t[i + 1] = v.toLong() } }
        val row = ids.size.coerceAtMost(styles.size / STYLE - 1)
        val style = styles.copyOfRange(row * STYLE, (row + 1) * STYLE)
        OnnxTensor.createTensor(env, LongBuffer.wrap(tokens), longArrayOf(1, tokens.size.toLong())).use { t ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(style), longArrayOf(1, STYLE.toLong())).use { s ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(speed)), longArrayOf(1)).use { sp ->
                    session.run(mapOf("input_ids" to t, "style" to s, "speed" to sp)).use { r ->
                        val b = (r.get(0) as OnnxTensor).floatBuffer
                        return FloatArray(b.remaining()).also { b.get(it) }
                    }
                }
            }
        }
    }

    override fun close() = session.close()

    companion object {
        const val RATE = 24_000
        private const val STYLE = 256

        fun available(context: Context) = com.hejitech.kiln.runtime.ModelFiles.file(context, "libkilntts-model.so").exists()

        fun load(context: Context): Kokoro {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(4)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            // Debug builds: files/debug-tts-model.onnx (another export of the same model) replaces it, to compare speed.
            val debug = File(context.filesDir, "debug-tts-model.onnx").takeIf { com.hejitech.kiln.BuildConfig.DEBUG && it.exists() }
            val session = env.createSession(debug?.path ?: com.hejitech.kiln.runtime.ModelFiles.file(context, "libkilntts-model.so").path, opts)
            android.util.Log.i("OrigamiVoice", "model ${debug?.name ?: "bundled"}, ${Runtime.getRuntime().availableProcessors()} cores")
            val raw = com.hejitech.kiln.runtime.ModelFiles.file(context, "libkilntts-voice.so").readBytes()
            val styles = FloatArray(raw.size / 4).also { ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
            val lexicon = context.assets.open("tts/lexicon.tsv").bufferedReader().useLines { G2p.parse(it) }
            val vocab = Json.parseToJsonElement(context.assets.open("tts/vocab.json").bufferedReader().readText()).jsonObject
                .mapNotNull { (k, v) -> k.singleOrNull()?.let { it to v.jsonPrimitive.int } }.toMap()
            return Kokoro(env, session, styles, G2p(lexicon), vocab)
        }
    }
}
