package com.hejitech.kiln.core.term

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * How files move between Origami's workspace and Origami Terminal's `/workspace` (over a pipe):
 * a stream of `path (UTF), size (long), bytes`, ended by an empty path. Only regular files under a
 * base folder travel: no symlinks, no `..`, no absolute paths, size limits on both sides.
 */
object FileBundle {
    const val MAX_FILES = 5_000
    const val MAX_BYTES = 200L * 1024 * 1024

    class BundleException(message: String) : Exception(message)

    /** A relative path both sides accept: no empty, `.` or `..` parts, no leading slash, no backslash or NUL. */
    fun safe(path: String): Boolean = path.isNotEmpty() && !path.startsWith("/") && '\\' !in path && '\u0000' !in path &&
        path.split('/').none { it.isEmpty() || it == "." || it == ".." }

    /** Writes [paths] (files or folders, relative to [base]) as a bundle; returns how many files were sent. */
    fun write(base: File, paths: List<String>, out: OutputStream): Int {
        val d = DataOutputStream(out.buffered(1 shl 16))
        var files = 0; var bytes = 0L
        val root = base.canonicalFile
        for (p in paths) {
            val rel = p.trim().trim('/').ifEmpty { throw BundleException("empty path") }
            if (rel != "." && !safe(rel)) throw BundleException("bad path \"$p\"")
            val start = if (rel == ".") root else File(root, rel)
            if (!start.exists()) throw BundleException("$rel doesn't exist")
            start.walkTopDown().onEnter { !isLink(it) }.filter { it.isFile && !isLink(it) }.forEach { f ->
                val r = f.canonicalFile.toRelativeString(root)
                if (!safe(r)) return@forEach
                files++; bytes += f.length()
                if (files > MAX_FILES) throw BundleException("more than $MAX_FILES files")
                if (bytes > MAX_BYTES) throw BundleException("more than ${MAX_BYTES / 1024 / 1024} MB")
                d.writeUTF(r); d.writeLong(f.length())
                f.inputStream().use { it.copyTo(d) }
            }
        }
        d.writeUTF(""); d.flush()
        return files
    }

    /** Reads a bundle into [dest]; returns the paths written. */
    fun read(input: InputStream, dest: File): List<String> {
        val d = DataInputStream(input.buffered(1 shl 16))
        val root = dest.canonicalFile.apply { mkdirs() }
        val written = mutableListOf<String>(); var bytes = 0L
        while (true) {
            val path = try { d.readUTF() } catch (e: EOFException) { throw BundleException("the bundle ended early") }
            if (path.isEmpty()) return written
            if (!safe(path)) throw BundleException("bad path \"$path\"")
            val size = d.readLong()
            bytes += size
            if (size < 0 || bytes > MAX_BYTES) throw BundleException("too large")
            if (written.size >= MAX_FILES) throw BundleException("too many files")
            val f = File(root, path)
            if (!f.canonicalPath.startsWith(root.path + File.separator)) throw BundleException("bad path \"$path\"")
            f.parentFile?.mkdirs()
            if (isLink(f)) f.delete()
            f.outputStream().use { out ->
                var left = size; val buf = ByteArray(1 shl 16)
                while (left > 0) { val n = d.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) throw BundleException("the bundle ended early"); out.write(buf, 0, n); left -= n }
            }
            written += path
        }
    }

    private fun isLink(f: File) = java.nio.file.Files.isSymbolicLink(f.toPath())
}
