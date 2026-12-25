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
 * - [OPEN] rows, cols → ok, message, session id, then two pipes: Origami writes the person's keys to
 *   the first and reads the terminal's output from the second. The shell runs on a real pty
 *   (decision #148), so vim, top, ssh and Ctrl-C work. The output pipe ends when the shell exits.
 * - [RESIZE] session id, rows, cols; [HANG_UP] session id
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

    /** A shell on a pty, and the threads that copy between it and Origami's pipes. */
    private class Session(val fd: Int, val pid: Int, val master: ParcelFileDescriptor)
    private val sessions = java.util.concurrent.ConcurrentHashMap<Int, Session>()
    private val nextId = java.util.concurrent.atomic.AtomicInteger(1)

    private fun open(rows: Int, cols: Int): Triple<Int, ParcelFileDescriptor, ParcelFileDescriptor> {
        // A login shell: bash once it's installed (apk add bash), else Alpine's own sh.
        val shell = if (File(rootfs, "bin/bash").exists()) "/bin/bash" else "/bin/sh"
        File(rootfs, "etc/profile.d").mkdirs()
        File(rootfs, "etc/profile.d/origami.sh").writeText(PROFILE)
        val (fd, pid) = Pty.start(
            (proot(workspaceCwd = true) + listOf(shell, "-l")).toTypedArray(),
            env(interactive = true).map { (k, v) -> "$k=$v" }.toTypedArray(),
            workspace.path, rows.coerceIn(2, 500), cols.coerceIn(2, 500),
        ).let { it[0] to it[1] }
        val master = ParcelFileDescriptor.adoptFd(fd)
        val id = nextId.getAndIncrement()
        val s = Session(fd, pid, master)
        sessions[id] = s
        val (keysRead, keysWrite) = ParcelFileDescriptor.createPipe()
        val (outRead, outWrite) = ParcelFileDescriptor.createPipe()
        // pty → Origami. Reading the master fails (EIO) once the shell and its children are gone.
        Thread({
            val buf = ByteArray(16384)
            runCatching {
                java.io.FileInputStream(master.fileDescriptor).let { input ->
                    ParcelFileDescriptor.AutoCloseOutputStream(outWrite).use { out ->
                        while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); out.flush() }
                    }
                }
            }
            runCatching { outWrite.close() }
            Pty.waitFor(pid)
            sessions.remove(id)
            runCatching { master.close() }
        }, "pty-$id-out").start()
        // Origami → pty. Origami closing its end (it quit, or the person closed the session) hangs up.
        Thread({
            val buf = ByteArray(4096)
            runCatching {
                ParcelFileDescriptor.AutoCloseInputStream(keysRead).use { keys ->
                    val out = java.io.FileOutputStream(master.fileDescriptor)
                    while (true) { val n = keys.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                }
            }
            if (sessions.containsKey(id)) Pty.hangUp(pid)
        }, "pty-$id-in").start()
        return Triple(id, keysWrite, outRead)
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
                    OPEN -> {
                        val rows = data.readInt(); val cols = data.readInt()
                        if (!ensureSetup()) return answer(r, false, state, -1)
                        val (id, keys, out) = open(rows, cols)
                        answer(r, true, "open", id)
                        keys.writeToParcel(r, android.os.Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
                        out.writeToParcel(r, android.os.Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
                    }
                    RESIZE -> {
                        val s = sessions[data.readInt()]
                        val rows = data.readInt(); val cols = data.readInt()
                        if (s != null) Pty.resize(s.fd, rows.coerceIn(2, 500), cols.coerceIn(2, 500))
                        answer(r, s != null, if (s != null) "resized" else "no such session", 0)
                    }
                    HANG_UP -> {
                        val s = sessions[data.readInt()]
                        s?.let { Pty.hangUp(it.pid) }
                        answer(r, s != null, "hung up", 0)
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
        val pb = ProcessBuilder(proot(workspaceCwd = true) + listOf("/bin/sh", "-c", command)).redirectErrorStream(true)
        pb.environment().apply { clear(); putAll(env(interactive = false)) }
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

    /** proot into Alpine as a fake root (so apk works), with /workspace and the device files. */
    private fun proot(workspaceCwd: Boolean) = listOf(
        "$lib/libproot.so", "--kill-on-exit", "--link2symlink", "-0",
        "-r", rootfs.path,
        "-b", "/dev", "-b", "/proc", "-b", "/sys",
        "-b", "${workspace.path}:/workspace",
    ) + standIns().flatMap { (name, file) -> listOf("-b", "${file.path}:/proc/$name") } +
        (if (workspaceCwd) listOf("-w", "/workspace") else emptyList())

    /**
     * Android hides some of /proc from apps (stat, loadavg, uptime, version, vmstat), and top, ps -o
     * and uptime then fail. Like Termux's Linux distributions, these stand in for the hidden ones:
     * the real CPU count, uptime and kernel version, fixed CPU times and load (decision #148).
     */
    private fun standIns(): List<Pair<String, File>> {
        val dir = File(filesDir, "proc").apply { mkdirs() }
        val up = android.os.SystemClock.elapsedRealtime() / 1000.0
        val cpus = Runtime.getRuntime().availableProcessors()
        val boot = System.currentTimeMillis() / 1000 - up.toLong()
        val texts = mapOf(
            "stat" to buildString {
                append("cpu  ${cpus * 1957} 0 ${cpus * 2877} ${cpus * 93280} 262 342 254 87 0 0\n")
                repeat(cpus) { append("cpu$it 1957 0 2877 93280 262 342 254 87 0 0\n") }
                append("intr 0\nctxt 0\nbtime $boot\nprocesses 1\nprocs_running 1\nprocs_blocked 0\nsoftirq 0\n")
            },
            "loadavg" to "0.12 0.07 0.02 2/165 765\n",
            "uptime" to String.format(java.util.Locale.ROOT, "%.2f %.2f\n", up, up * cpus * 0.8),
            "version" to "Linux version ${System.getProperty("os.version")} (origami) #1 SMP PREEMPT\n",
            "vmstat" to "nr_free_pages 100000\npgpgin 0\npgpgout 0\npswpin 0\npswpout 0\n",
        )
        return texts.mapNotNull { (name, text) ->
            if (runCatching { File("/proc/$name").readBytes(); true }.getOrDefault(false)) return@mapNotNull null
            name to File(dir, name).apply { writeText(text) }
        }
    }

    private fun env(interactive: Boolean) = linkedMapOf(
        "PROOT_LOADER" to "$lib/libproot-loader.so",
        "PROOT_TMP_DIR" to tmp.path,
        "LD_LIBRARY_PATH" to lib,
        "HOME" to "/root",
        "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "TERM" to if (interactive) "xterm-256color" else "dumb",
        "LANG" to "C.UTF-8",
        "TMPDIR" to "/tmp",
    ).apply { if (interactive) { put("COLORTERM", "truecolor"); put("SHELL", "/bin/sh") } }

    companion object {
        /** The person's shell: a prompt like a desktop terminal's, colours in ls. */
        private const val PROFILE = """# Written by Origami Terminal at each new session (decision #148).
PS1='\[\e]0;\w\a\]\[\e[1;32m\]you@origami\[\e[0m\]:\[\e[1;34m\]\w\[\e[0m\]\$ '
alias ls='ls --color=auto'
alias ll='ls -la --color=auto'
"""
        const val OPEN = IBinder.FIRST_CALL_TRANSACTION + 5
        const val RESIZE = IBinder.FIRST_CALL_TRANSACTION + 6
        const val HANG_UP = IBinder.FIRST_CALL_TRANSACTION + 7
        const val TAG = "OrigamiTerminal"
        const val STATUS = IBinder.FIRST_CALL_TRANSACTION
        const val RUN = IBinder.FIRST_CALL_TRANSACTION + 1
        const val PUSH = IBinder.FIRST_CALL_TRANSACTION + 2
        const val PULL = IBinder.FIRST_CALL_TRANSACTION + 3
        const val RESET = IBinder.FIRST_CALL_TRANSACTION + 4
        const val MAX_OUT = 60_000
    }
}
