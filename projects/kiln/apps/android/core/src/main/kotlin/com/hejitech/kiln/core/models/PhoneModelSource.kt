package com.hejitech.kiln.core.models

/**
 * Where the on-phone model comes from when it isn't in the build (decision #150): the image no
 * longer carries it, and Origami downloads it the first time it's needed. The same blob
 * `runtime/phone-model.lock` pins (Liquid AI's LFM3 Omni 2B, Q4_K_M, from Ollama's registry), checked
 * by size and SHA-256 before it's used; [PhoneModelSourceTest] keeps the two in step.
 */
object PhoneModelSource {
    const val SHA256 = "9f8d30e9d4fd7a9349d586e077988229b3ca0a0e4ad730897563d1eccc9893e2"
    const val SIZE = 1_099_630_080L
    /** Tried in order. Ollama's registry serves blobs by digest without an account. */
    val URLS = listOf("https://registry.ollama.ai/v2/library/lfm3-omni/blobs/sha256:$SHA256")

    /** Room needed to download it: the file plus a margin, so the phone isn't left full. */
    const val NEEDS_FREE = SIZE + 500L * 1024 * 1024

    /** "1.1 GB" for the person. */
    fun sizeLabel(): String = "%.1f GB".format(SIZE / 1e9)

    /** Where a download stopped decides what to ask for: the bytes still missing (an HTTP Range). */
    fun range(have: Long): String? = if (have in 1 until SIZE) "bytes=$have-" else null
}
