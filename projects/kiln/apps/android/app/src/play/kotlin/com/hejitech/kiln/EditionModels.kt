package com.hejitech.kiln

import android.content.Context
import android.util.Log
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.AssetPackStateUpdateListener
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import java.io.File

/**
 * The Play edition's models (decision #98): two fast-follow asset packs Play downloads right after
 * install (`phonemodel`: the quick-actions model; `voicemodels`: listening and Origami's voice).
 * They land as plain files, which llama.cpp and ONNX Runtime open in place.
 */
object EditionModels {
    private val PACKS = listOf("phonemodel", "voicemodels")
    @Volatile private var percent: Int? = null

    fun file(context: Context, name: String): File? {
        val m = AssetPackManagerFactory.getInstance(context)
        return PACKS.firstNotNullOfOrNull { p ->
            m.getPackLocation(p)?.assetsPath()?.let { File(it, name) }?.takeIf { it.exists() }
        }
    }

    /** Asks Play for any pack not here yet; [onReady] runs when one arrives. */
    fun fetch(context: Context, onReady: () -> Unit) {
        val m = AssetPackManagerFactory.getInstance(context)
        val missing = PACKS.filter { m.getPackLocation(it) == null }
        if (missing.isEmpty()) return
        m.registerListener(object : AssetPackStateUpdateListener {
            override fun onStateUpdate(s: com.google.android.play.core.assetpacks.AssetPackState) {
                when (s.status()) {
                    AssetPackStatus.DOWNLOADING, AssetPackStatus.TRANSFERRING ->
                        percent = if (s.totalBytesToDownload() > 0) (100 * s.bytesDownloaded() / s.totalBytesToDownload()).toInt() else 0
                    AssetPackStatus.COMPLETED -> {
                        if (PACKS.all { m.getPackLocation(it) != null }) { percent = null; m.unregisterListener(this) }
                        onReady()
                    }
                    AssetPackStatus.FAILED -> { percent = null; Log.w("KilnModels", "pack ${s.name()} failed: ${s.errorCode()}") }
                    else -> {}
                }
            }
        })
        m.fetch(missing).addOnFailureListener { Log.w("KilnModels", "fetch $missing failed", it) }
    }

    fun progress(): String? = percent?.let { "Downloading $it%" }
    /** Play brings the model in its asset pack: never downloaded by Origami itself. */
    const val DOWNLOADS = false
}
