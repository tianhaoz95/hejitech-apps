package com.hejitech.kiln.wake

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.hejitech.kiln.core.wake.WakeModels
import java.io.File
import java.nio.FloatBuffer

/**
 * The detector's three ONNX models (decision #44), run with ONNX Runtime on one CPU thread: the
 * shared mel spectrogram and speech embedding (`assets/wake/`), and the "hey Ori" classifier
 * trained for Origami (`ml/wake`). Debug builds can swap the classifier for `files/wake/model.onnx`.
 */
class WakeModel private constructor(
    private val env: OrtEnvironment,
    private val melSession: OrtSession,
    private val embedSession: OrtSession,
    private val classifier: OrtSession,
) : WakeModels, AutoCloseable {

    override fun mel(samples: FloatArray): Array<FloatArray> {
        val out = run(melSession, samples, longArrayOf(1, samples.size.toLong()))
        val rows = out.size / WakeModels.MEL_BANDS
        return Array(rows) { r -> out.copyOfRange(r * WakeModels.MEL_BANDS, (r + 1) * WakeModels.MEL_BANDS) }
    }

    override fun embed(rows: Array<FloatArray>): FloatArray {
        val flat = FloatArray(rows.size * WakeModels.MEL_BANDS).also { f -> rows.forEachIndexed { i, r -> r.copyInto(f, i * WakeModels.MEL_BANDS) } }
        return run(embedSession, flat, longArrayOf(1, rows.size.toLong(), WakeModels.MEL_BANDS.toLong(), 1))
    }

    override fun classify(embeddings: Array<FloatArray>): Float {
        val flat = FloatArray(embeddings.size * WakeModels.EMBED_SIZE).also { f -> embeddings.forEachIndexed { i, e -> e.copyInto(f, i * WakeModels.EMBED_SIZE) } }
        return run(classifier, flat, longArrayOf(1, embeddings.size.toLong(), WakeModels.EMBED_SIZE.toLong())).firstOrNull() ?: 0f
    }

    private fun run(session: OrtSession, data: FloatArray, shape: LongArray): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { result ->
                val t = result.get(0) as OnnxTensor
                val b = t.floatBuffer
                FloatArray(b.remaining()).also { b.get(it) }
            }
        }

    override fun close() { melSession.close(); embedSession.close(); classifier.close() }

    companion object {
        const val MEL = "wake/melspectrogram.onnx"
        const val EMBED = "wake/embedding_model.onnx"
        const val CLASSIFIER = "wake/hey_ori.onnx"

        /** The debug stand-in classifier, if there is one. */
        fun debugClassifier(context: Context): File? =
            File(context.filesDir, "wake/model.onnx").takeIf { com.hejitech.kiln.BuildConfig.DEBUG && it.exists() }

        private fun hasAsset(context: Context, path: String) = runCatching { context.assets.open(path).close(); true }.getOrDefault(false)

        /** True when this build can listen: the shared models and a classifier are there. */
        fun available(context: Context) = hasAsset(context, MEL) && hasAsset(context, EMBED) &&
            (debugClassifier(context) != null || hasAsset(context, CLASSIFIER))

        fun load(context: Context): WakeModel {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            fun asset(p: String) = context.assets.open(p).use { it.readBytes() }
            val cls = debugClassifier(context)?.readBytes() ?: asset(CLASSIFIER)
            return WakeModel(env, env.createSession(asset(MEL), opts), env.createSession(asset(EMBED), opts), env.createSession(cls, opts))
        }
    }
}
