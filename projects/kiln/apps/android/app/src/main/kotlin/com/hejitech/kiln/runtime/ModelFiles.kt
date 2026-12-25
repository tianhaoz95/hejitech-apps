package com.hejitech.kiln.runtime

import android.content.Context
import com.hejitech.kiln.EditionModels
import java.io.File

/**
 * Where an on-phone model file is (decision #98): the app's library folder (APKs: extracted there;
 * Origami's image: installed next to the APK), else the Play edition's asset packs. The names stay
 * the jniLib ones everywhere: libkilnmodel.so, libkilnstt-*.so, libkilntts-*.so.
 */
object ModelFiles {
    fun file(context: Context, name: String): File {
        val lib = File(context.applicationInfo.nativeLibraryDir, name)
        if (lib.exists()) return lib
        return EditionModels.file(context, name) ?: lib
    }
}
