package com.hejitech.kiln.broker

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Android's own runtime permissions behind Kiln's capabilities. On a stock phone Android asks the
 * person the first time (through the activity, which registers [launcher]); on the Kiln system
 * image they are granted in advance (aosp/…/default-permissions-kiln.xml) and this never asks.
 */
class AndroidPermissions(private val context: Context) {
    private val mutex = Mutex()

    /** Set by MainActivity while it is alive: asks Android for permissions, reports all-granted. */
    @Volatile var launcher: ((Array<String>, (Boolean) -> Unit) -> Unit)? = null

    fun granted(perms: Array<String>) = perms.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    suspend fun ensure(vararg perms: String): Boolean {
        if (granted(arrayOf(*perms))) return true
        return mutex.withLock {
            if (granted(arrayOf(*perms))) return@withLock true
            val ask = launcher ?: return@withLock false
            val done = CompletableDeferred<Boolean>()
            ask(arrayOf(*perms)) { done.complete(it) }
            done.await() && granted(arrayOf(*perms))
        }
    }
}
