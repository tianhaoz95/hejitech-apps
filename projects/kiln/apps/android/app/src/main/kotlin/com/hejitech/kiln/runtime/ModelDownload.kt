package com.hejitech.kiln.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.hejitech.kiln.core.models.PhoneModelSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(val bytes: Long, val total: Long) : ModelDownloadState {
        val percent get() = if (total > 0) (100 * bytes / total).toInt() else 0
    }
    data object Checking : ModelDownloadState
    data object Done : ModelDownloadState
    data class Failed(val message: String) : ModelDownloadState
}

/**
 * The on-phone model, downloaded the first time it's needed (decision #150) when the build doesn't
 * carry it: Origami's image, and an os APK built with `-PkilnSystem`. The Play edition has its asset
 * packs, and a sideloaded os APK has the model inside, so neither ever downloads.
 *
 * The file goes to `files/models/` (the person's encrypted storage); a `.part` file resumes with an
 * HTTP Range after a drop or a restart, and nothing is used until its size and SHA-256 match
 * [PhoneModelSource]. Origami's own process stays up (AgentService), so a coroutine is enough.
 */
class ModelDownload(private val context: Context, private val onReady: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    val dir get() = File(context.filesDir, "models")
    val file get() = File(dir, PhoneModel.MODEL)
    private val part get() = File(dir, PhoneModel.MODEL + ".part")

    val running get() = job?.isActive == true

    /** Whether the phone is on Wi-Fi or another network that isn't counted (a first use starts by itself there). */
    fun unmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun start() {
        if (running || file.exists()) return
        job = scope.launch {
            try {
                dir.mkdirs()
                if (dir.usableSpace + part.length() < PhoneModelSource.NEEDS_FREE) {
                    fail("Not enough space: it needs ${PhoneModelSource.sizeLabel()} and some room to spare"); return@launch
                }
                var last: Exception? = null
                for (url in PhoneModelSource.URLS) {
                    try { fetch(url); last = null; break } catch (e: Exception) { last = e; Log.w(TAG, "download from $url failed", e) }
                }
                if (last != null) { fail(last.message ?: "the download failed"); return@launch }
                _state.value = ModelDownloadState.Checking
                if (part.length() != PhoneModelSource.SIZE || sha256(part) != PhoneModelSource.SHA256) {
                    part.delete(); fail("The downloaded file didn't match; try again"); return@launch
                }
                if (!part.renameTo(file)) { fail("Couldn't keep the downloaded file"); return@launch }
                Log.i(TAG, "on-phone model downloaded and checked")
                _state.value = ModelDownloadState.Done
                onReady()
            } catch (e: Exception) {
                fail(e.message ?: "the download failed")
            }
        }
    }

    fun cancel() { job?.cancel(); job = null; _state.value = ModelDownloadState.Idle }

    /** Frees the space; quick requests then go to the main model until it's downloaded again. */
    fun remove() { cancel(); file.delete(); part.delete() }

    private fun fetch(url: String) {
        var have = part.length().takeIf { it < PhoneModelSource.SIZE } ?: 0L.also { part.delete() }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = true
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            PhoneModelSource.range(have)?.let { c.setRequestProperty("Range", it) }
            val code = c.responseCode
            if (code == 200 && have > 0) { have = 0; part.delete() } // the server ignored Range: start over
            else if (code != 200 && code != 206) error("the server answered HTTP $code")
            _state.value = ModelDownloadState.Downloading(have, PhoneModelSource.SIZE)
            c.inputStream.use { input ->
                FileOutputStream(part, have > 0).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var shown = 0L
                    while (scope.isActive) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); have += n
                        if (have - shown > 4L * 1024 * 1024) { shown = have; _state.value = ModelDownloadState.Downloading(have, PhoneModelSource.SIZE) }
                    }
                }
            }
        } finally { c.disconnect() }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(1 shl 20); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fail(message: String) { Log.w(TAG, message); _state.value = ModelDownloadState.Failed(message) }

    companion object { private const val TAG = "KilnModelDownload" }
}
