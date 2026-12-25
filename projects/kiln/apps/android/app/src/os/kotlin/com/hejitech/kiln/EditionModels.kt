package com.hejitech.kiln

import android.content.Context
import java.io.File

/**
 * The os edition's models (decision #98): always jniLibs, extracted next to the app's code on a
 * phone and installed next to the APK on Origami's image, so there's nothing to fetch.
 */
object EditionModels {
    fun file(context: Context, name: String): File? = null
    fun fetch(context: Context, onReady: () -> Unit) {}
    /** "Downloading 40%" while a pack is still on its way, or null. */
    fun progress(): String? = null
}
