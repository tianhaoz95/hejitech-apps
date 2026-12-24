package com.hejitech.kiln.terminal

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.util.Log
import com.hejitech.kiln.core.term.FileBundle
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Origami's terminal. Runs shell commands in an Alpine Linux root filesystem under proot, as this
 * app's own Linux user: none of Origami's permissions, none of its files. Origami binds with the
 * signature permission `com.hejitech.kiln.permission.TERMINAL` and talks plain binder:
 *
 * - [STATUS] → ok, state ("ready" | "setting up" | error), the Alpine version
 * - [RUN] command, timeout ms → ok, combined output, exit code (runs in `/workspace`)
 * - [PUSH] a pipe carrying a [FileBundle] → ok, message, files written under `/workspace`
 * - [PULL] paths (relative to `/workspace`), a pipe to write a [FileBundle] to → ok, message, files sent
 * - [RESET] wipes the Linux system and `/workspace` and sets it up again
 */
class TerminalService : Service() {
    private val lib by lazy { runnableLibs() }

    /**
     * Where proot and its libraries can be run from. An installed app's own folder, normally; but on
     * the Origami image the terminal is a system app (decision #53), whose libraries are copied next
     * to the APK without the exec bit. Then they are copied once into the app's data, where an app
     * targeting API 28 may still exec.
     */
    private fun runnableLibs(): String {
        val dir = java.io.File(applicationInfo.nativeLibraryDir)
        if (java.io.File(dir, "libproot.so").canExecute()) return dir.path
        val out = java.io.File(codeCacheDir, "bin").apply { mkdirs() }
        dir.listFiles { f -> f.name.endsWith(".so") }?.forEach { f ->
            val dst = java.io.File(out, f.name)
            if (dst.length() != f.length() || dst.lastModified() < f.lastModified()) {
                f.copyTo(dst, overwrite = true)
            }
            dst.setExecutable(true, false); dst.setReadable(true, false)
        }
        return out.path
    }
    private val rootfs by lazy { File(filesDir, "alpine") }
    private val workspace by lazy { File(filesDir, "workspace").apply { mkdirs() } }
    private val tmp by lazy { File(filesDir, "tmp").apply { mkdirs() } }
    @Volatile private var state = "setting up"
    private val setupLock = Object()

    override fun onCreate() {
        super.onCreate()
        Thread { ensureSetup() }.start()
    }

    /** Unpacks Alpine on first use (or after an update of the bundled version). */
    private fun ensureSetup(): Boolean = synchronized(setupLock) {
        val want = assets.open("alpine.version").bufferedReader().readText().trim()
        val stamp = File(rootfs, ".origami-version")
        if (stamp.exists() && stamp.readText().trim() == want) { state = "ready"; return true }
        state = "setting up"
        return try {
            rootfs.deleteRecursively(); rootfs.mkdirs()
            // The build ships alpine.tar.gz; Android's packager stores .gz assets decompressed, as alpine.tar.
            val tgz = File(tmp, "alpine.tar")
            assets.open("alpine.tar").use { i -> tgz.outputStream().use { i.copyTo(it) } }
            val p = ProcessBuilder("/system/bin/tar", "-xf", tgz.path, "-C", rootfs.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (p.waitFor() != 0) error("unpacking Alpine failed: $out")
            tgz.delete()
            // Android has no resolv.conf for Alpine to inherit.
            File(rootfs, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
            File(rootfs, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
            File(rootfs, "etc/motd").writeText("")
            stamp.writeText(want)
            state = "ready"; true
        } catch (e: Exception) {
            Log.e(TAG, "setup failed", e); state = "setup failed: ${e.message}"; false
        }
    }

    override fun onBind(intent: Intent?): IBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            val r = reply ?: return super.onTransact(code, data, reply, flags)
            try {
                when (code) {
                    STATUS -> answer(r, true, state, 0, version())
                    RUN -> {
                        val command = data.readString() ?: ""
                        val timeout = data.readLong().coerceIn(1_000, 30 * 60_000)
                        if (!ensureSetup()) return answer(r, false, state, -1)
                        val (exit, out) = run(command, timeout)
                        answer(r, true, out, exit)
                    }
                    PUSH -> {
                        val pipe = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                        val files = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { FileBundle.read(it, workspace) }
                        answer(r, true, "${files.size} files", files.size)
                    }
                    PULL -> {
                        val paths = data.createStringArrayList() ?: emptyList<String>()
                        val pipe = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                        val n = ParcelFileDescriptor.AutoCloseOutputStream(pipe).use { FileBundle.write(workspace, paths, it) }
                        answer(r, true, "$n files", n)
                    }
                    RESET -> {
                        synchronized(setupLock) { rootfs.deleteRecursively(); workspace.deleteRecursively(); workspace.mkdirs() }
                        answer(r, ensureSetup(), state, 0)
                    }
                    else -> return super.onTransact(code, data, reply, flags)
                }
            } catch (e: Exception) {
                answer(r, false, e.message ?: e.toString(), -1)
            }
            return true
        }
    }

    private fun answer(r: Parcel, ok: Boolean, text: String, value: Int, extra: String = ""): Boolean {
        r.writeInt(if (ok) 1 else 0); r.writeString(text); r.writeInt(value); r.writeString(extra); return true
    }

    private fun version() = runCatching { File(rootfs, ".origami-version").readText().trim() }.getOrDefault("")

    /** `sh -c command` inside Alpine, in /workspace, as a fake root (so apk works); output capped. */
    private fun run(command: String, timeoutMs: Long): Pair<Int, String> {
        val pb = ProcessBuilder(
            "$lib/libproot.so", "--kill-on-exit", "--link2symlink", "-0",
            "-r", rootfs.path,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "${workspace.path}:/workspace",
            "-w", "/workspace",
            "/bin/sh", "-c", command,
        ).redirectErrorStream(true)
        pb.environment().apply {
            clear()
            put("PROOT_LOADER", "$lib/libproot-loader.so")
            put("PROOT_TMP_DIR", tmp.path)
            put("LD_LIBRARY_PATH", lib)
            put("HOME", "/root")
            put("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
            put("TERM", "dumb")
            put("LANG", "C.UTF-8")
            put("TMPDIR", "/tmp")
        }
        val p = pb.start()
        p.outputStream.close()
        val buf = StringBuilder()
        // Killing a timed-out command closes the stream under this thread: that ends the read, quietly.
        val reader = Thread {
            runCatching { p.inputStream.bufferedReader().use { r ->
                val cb = CharArray(8192)
                while (true) {
                    val n = r.read(cb); if (n < 0) break
                    synchronized(buf) { if (buf.length < MAX_OUT) buf.append(cb, 0, minOf(n, MAX_OUT - buf.length)) }
                }
            } }
        }.apply { start() }
        val done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!done) p.destroyForcibly()
        reader.join(3_000)
        var text = synchronized(buf) { buf.toString() }
        if (text.length >= MAX_OUT) text += "\n[output cut at ${MAX_OUT / 1000}K characters]"
        if (!done) text += "\n[stopped after ${timeoutMs / 1000}s]"
        return (if (done) p.exitValue() else 124) to text
    }

    companion object {
        const val TAG = "OrigamiTerminal"
        const val STATUS = IBinder.FIRST_CALL_TRANSACTION
        const val RUN = IBinder.FIRST_CALL_TRANSACTION + 1
        const val PUSH = IBinder.FIRST_CALL_TRANSACTION + 2
        const val PULL = IBinder.FIRST_CALL_TRANSACTION + 3
        const val RESET = IBinder.FIRST_CALL_TRANSACTION + 4
        const val MAX_OUT = 60_000
    }
}
