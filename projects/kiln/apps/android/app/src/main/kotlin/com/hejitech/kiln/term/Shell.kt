package com.hejitech.kiln.term

import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.FileOutputStream

/**
 * The person's interactive shell (decision #148): one session in Origami Terminal that outlives the
 * Terminal plugin's page, like a terminal window left open. Pages attach to it: they get what the
 * shell printed recently (so a reopened page shows the screen it left), then everything it prints.
 * It ends when the shell exits (`exit`, Ctrl-D); the next attach starts a new one.
 */
class Shell(private val terminal: () -> Terminal) {
    interface Viewer { fun output(bytes: ByteArray); fun ended() }

    private class Session(val pipes: Terminal.Pipes) {
        val keys = FileOutputStream(pipes.keys.fileDescriptor)
        val recent = Recent(RECENT_BYTES)
        @Volatile var ended = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var session: Session? = null
    private val viewers = java.util.concurrent.CopyOnWriteArraySet<Viewer>()

    /** Attaches [viewer], starting the shell if none is running. Returns what the shell printed recently. */
    suspend fun attach(viewer: Viewer, rows: Int, cols: Int): ByteArray = lock.withLock {
        val s = session?.takeIf { !it.ended } ?: start(rows, cols)
        viewers += viewer
        runCatching { terminal().resize(s.pipes.id, rows, cols) }
        synchronized(s.recent) { s.recent.bytes() }
    }

    fun detach(viewer: Viewer) { viewers -= viewer }

    /** The person's keys (UTF-8). */
    fun write(bytes: ByteArray) {
        val s = session?.takeIf { !it.ended } ?: return
        scope.launch { runCatching { synchronized(s.keys) { s.keys.write(bytes) } } }
    }

    fun resize(rows: Int, cols: Int) {
        val s = session?.takeIf { !it.ended } ?: return
        scope.launch { runCatching { terminal().resize(s.pipes.id, rows, cols) } }
    }

    private suspend fun start(rows: Int, cols: Int): Session {
        val s = Session(terminal().open(rows, cols))
        session = s
        scope.launch {
            val buf = ByteArray(16384)
            runCatching {
                ParcelFileDescriptor.AutoCloseInputStream(s.pipes.output).use { input ->
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        val chunk = buf.copyOf(n)
                        synchronized(s.recent) { s.recent.add(chunk) }
                        viewers.forEach { runCatching { it.output(chunk) } }
                    }
                }
            }
            s.ended = true
            runCatching { s.pipes.keys.close() }
            viewers.forEach { runCatching { it.ended() } }
        }
        return s
    }

    val running: Boolean get() = session?.ended == false

    /** The last [max] bytes the shell printed: enough to redraw a screen and some scrollback. */
    private class Recent(private val max: Int) {
        private val chunks = ArrayDeque<ByteArray>()
        private var size = 0
        fun add(b: ByteArray) {
            chunks.addLast(b); size += b.size
            while (size > max && chunks.size > 1) size -= chunks.removeFirst().size
        }
        fun bytes(): ByteArray {
            val out = java.io.ByteArrayOutputStream(size)
            chunks.forEach { out.write(it) }
            return out.toByteArray()
        }
    }

    companion object { const val RECENT_BYTES = 256 * 1024 }
}
