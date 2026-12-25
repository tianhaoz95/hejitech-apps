package com.hejitech.kiln.term

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import com.hejitech.kiln.core.term.FileBundle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Origami's side of Origami Terminal (the `terminal` module, another app with its own Linux user,
 * decision #30): binds to its service and runs commands, copies files in and out of its
 * `/workspace`. The binder codes match `com.hejitech.kiln.terminal.TerminalService`.
 */
class Terminal(private val context: Context) {
    data class Reply(val ok: Boolean, val text: String, val value: Int, val extra: String)

    private val lock = Mutex()
    private var binder: IBinder? = null

    val installed: Boolean
        get() = runCatching { context.packageManager.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false) &&
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    private suspend fun bind(): IBinder = lock.withLock {
        binder?.takeIf { it.isBinderAlive }?.let { return it }
        if (!installed) throw IllegalStateException("Origami Terminal isn't installed")
        val got = CompletableDeferred<IBinder>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder) { got.complete(service) }
            override fun onServiceDisconnected(name: ComponentName?) { binder = null }
        }
        val intent = Intent().setComponent(ComponentName(PACKAGE, "$PACKAGE.TerminalService"))
        check(context.bindService(intent, conn, Context.BIND_AUTO_CREATE)) { "Origami Terminal didn't start" }
        withTimeout(15_000) { got.await() }.also { binder = it }
    }

    private suspend fun call(code: Int, write: (Parcel) -> Unit): Reply = withContext(Dispatchers.IO) {
        val b = bind()
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            write(data)
            b.transact(code, data, reply, 0)
            Reply(reply.readInt() == 1, reply.readString() ?: "", reply.readInt(), reply.readString() ?: "")
        } finally { data.recycle(); reply.recycle() }
    }

    suspend fun status() = call(STATUS) {}

    /** Runs `sh -c command` in the terminal's Alpine Linux, in `/workspace`. */
    suspend fun run(command: String, timeoutMs: Long) = call(RUN) { it.writeString(command); it.writeLong(timeoutMs) }

    suspend fun reset() = call(RESET) {}

    /** A shell on a pty in the terminal (decision #148): write keys to [keys], read output from [output]. */
    class Pipes(val id: Int, val keys: ParcelFileDescriptor, val output: ParcelFileDescriptor)

    /** Starts an interactive shell of [rows] x [cols]. Throws when this Origami Terminal is too old for it. */
    suspend fun open(rows: Int, cols: Int): Pipes = withContext(Dispatchers.IO) {
        val b = bind()
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.writeInt(rows); data.writeInt(cols)
            if (!b.transact(OPEN, data, reply, 0) || reply.dataSize() == 0) {
                throw IllegalStateException("this Origami Terminal is too old for an interactive shell: update it")
            }
            val ok = reply.readInt() == 1; val text = reply.readString() ?: ""; val id = reply.readInt(); reply.readString()
            if (!ok) throw IllegalStateException(text)
            Pipes(id, ParcelFileDescriptor.CREATOR.createFromParcel(reply), ParcelFileDescriptor.CREATOR.createFromParcel(reply))
        } finally { data.recycle(); reply.recycle() }
    }

    suspend fun resize(id: Int, rows: Int, cols: Int) = call(RESIZE) { it.writeInt(id); it.writeInt(rows); it.writeInt(cols) }

    suspend fun hangUp(id: Int) = call(HANG_UP) { it.writeInt(id) }

    /** Copies [paths] (relative to [base]) into the terminal's `/workspace`, keeping their paths. */
    suspend fun copyIn(base: File, paths: List<String>): Reply = withContext(Dispatchers.IO) {
        val (read, write) = ParcelFileDescriptor.createPipe()
        coroutineScope {
            val sender = async(Dispatchers.IO) {
                runCatching { ParcelFileDescriptor.AutoCloseOutputStream(write).use { FileBundle.write(base, paths, it) } }
            }
            val r = try { call(PUSH) { read.writeToParcel(it, 0) } } finally { read.close() }
            sender.await().getOrElse { return@coroutineScope Reply(false, it.message ?: "copy failed", -1, "") }
            r
        }
    }

    /** Copies [paths] (relative to `/workspace`) out of the terminal into [base]; returns the files written. */
    suspend fun copyOut(base: File, paths: List<String>): Pair<Reply, List<String>> = withContext(Dispatchers.IO) {
        val (read, write) = ParcelFileDescriptor.createPipe()
        coroutineScope {
            val receiver = async(Dispatchers.IO) {
                runCatching { ParcelFileDescriptor.AutoCloseInputStream(read).use { FileBundle.read(it, base) } }
            }
            val r = try { call(PULL) { it.writeStringList(paths); write.writeToParcel(it, 0) } } finally { write.close() }
            r to receiver.await().getOrElse { return@coroutineScope Reply(false, if (r.ok) it.message ?: "copy failed" else r.text, -1, "") to emptyList() }
        }
    }

    companion object {
        const val PACKAGE = "com.hejitech.kiln.terminal"
        const val PERMISSION = "com.hejitech.kiln.permission.TERMINAL"
        private const val STATUS = IBinder.FIRST_CALL_TRANSACTION
        private const val RUN = IBinder.FIRST_CALL_TRANSACTION + 1
        private const val PUSH = IBinder.FIRST_CALL_TRANSACTION + 2
        private const val PULL = IBinder.FIRST_CALL_TRANSACTION + 3
        private const val RESET = IBinder.FIRST_CALL_TRANSACTION + 4
        private const val OPEN = IBinder.FIRST_CALL_TRANSACTION + 5
        private const val RESIZE = IBinder.FIRST_CALL_TRANSACTION + 6
        private const val HANG_UP = IBinder.FIRST_CALL_TRANSACTION + 7
    }
}
