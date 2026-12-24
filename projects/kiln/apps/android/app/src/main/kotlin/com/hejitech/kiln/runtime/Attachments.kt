package com.hejitech.kiln.runtime

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * What the person attaches to a message (decision #48): photos the model sees, files the agent
 * reads from its workspace, links. Photos go as images only when the main model sees images;
 * otherwise they travel as files like any other.
 */
sealed class Attachment {
    /** A JPEG from [Photos.prepare], sent as an image. */
    data class Photo(val file: File) : Attachment()
    /** A copy in the workspace's `attachments/` folder; [path] is relative to the workspace. */
    data class Doc(val file: File, val path: String, val name: String, val mime: String, val bytes: Long) : Attachment()
    data class Link(val url: String) : Attachment()

    /** As the timeline shows it under the message. */
    val label: String get() = when (this) {
        is Photo -> "🖼 photo"
        is Doc -> "📄 $name"
        is Link -> "🔗 " + url.removePrefix("https://").removePrefix("http://").removePrefix("www.").take(60)
    }
}

object Attachments {
    const val MAX_BYTES = 25L * 1024 * 1024

    fun dir(workspace: File) = File(workspace, "attachments").apply { mkdirs() }

    /** Copies a picked file into the workspace; null when it can't be read or is too big. Off the main thread. */
    fun import(context: Context, uri: Uri, workspace: File): Attachment.Doc? = runCatching {
        val r = context.contentResolver
        var name = "file"; var size = -1L
        r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size > MAX_BYTES) { Log.w(TAG, "$name is too big ($size bytes)"); return null }
        val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "file" }.take(80)
        val d = dir(workspace)
        var out = File(d, safe)
        var n = 2
        while (out.exists()) { out = File(d, safe.substringBeforeLast('.') + "-$n" + (safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" })); n++ }
        val copied = r.openInputStream(uri)!!.use { input -> out.outputStream().use { o -> copyLimited(input, o) } }
        if (copied < 0) { out.delete(); return null }
        Attachment.Doc(out, "attachments/${out.name}", name, r.getType(uri) ?: "application/octet-stream", copied)
    }.onFailure { Log.w(TAG, "could not read $uri", it) }.getOrNull()

    /** A photo already in Origami's storage, as a file the agent can read (for a model that doesn't see images). */
    fun fromPhoto(photo: File, workspace: File): Attachment.Doc {
        val out = File(dir(workspace), "photo-${System.currentTimeMillis()}.jpg")
        photo.copyTo(out, overwrite = true)
        return Attachment.Doc(out, "attachments/${out.name}", out.name, "image/jpeg", out.length())
    }

    private fun copyLimited(input: java.io.InputStream, out: java.io.OutputStream): Long {
        val buf = ByteArray(64 * 1024); var total = 0L
        while (true) {
            val n = input.read(buf); if (n < 0) break
            total += n; if (total > MAX_BYTES) return -1
            out.write(buf, 0, n)
        }
        return total
    }

    /** What the agent reads after the person's words. Empty when there are only photos. */
    fun note(list: List<Attachment>): String {
        val docs = list.filterIsInstance<Attachment.Doc>()
        val links = list.filterIsInstance<Attachment.Link>()
        if (docs.isEmpty() && links.isEmpty()) return ""
        return buildString {
            append("[Attached by the person]")
            docs.forEach { append("\n- file `${it.path}` in your workspace (${it.name}, ${it.mime}, ${size(it.bytes)}): read it with your file tools") }
            links.forEach { append("\n- link: ${it.url}") }
        }
    }

    fun size(b: Long): String = when {
        b >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", b / 1048576.0)
        b >= 1024 -> "${b / 1024} KB"
        else -> "$b bytes"
    }

    /** A URL the person typed or pasted, made whole; null if it isn't one. */
    fun url(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.contains(' ')) return null
        val u = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(t)) t else "https://$t"
        val host = runCatching { Uri.parse(u).host }.getOrNull() ?: return null
        return if (host.contains('.') && (u.startsWith("https://") || u.startsWith("http://"))) u else null
    }

    private const val TAG = "KilnAttach"
}
