package com.hejitech.kiln

import android.content.Context
import java.io.File

/**
 * The os edition's models (decision #98): jniLibs, extracted next to the app's code on a phone and
 * installed next to the APK on Origami's image. The on-phone LLM is the exception on the image (#150).
 */
object EditionModels {
    fun file(context: Context, name: String): File? = null
    fun fetch(context: Context, onReady: () -> Unit) {}
    /** "Downloading 40%" while a pack is still on its way, or null. */
    fun progress(): String? = null
    /** The image carries no on-phone model: it downloads on first use (decision #150, ModelDownload). */
    const val DOWNLOADS = true
}
