package com.hejitech.roarly.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import com.hejitech.roarly.core.Cue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Plays Roarly's bundled .m4a sounds from assets/Sounds/ with a pool of one-shot MediaPlayers
 * and looping ambient MediaPlayers with smooth fade-in and fade-out.
 */
class AudioHub(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val oneShots = CopyOnWriteArrayList<MediaPlayer>()
    private val ambients = ConcurrentHashMap<String, MediaPlayer>()
    private val fadeJobs = ConcurrentHashMap<String, Job>()

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun preload(@Suppress("UNUSED_PARAMETER") cue: Cue) {
        // AssetFileDescriptor playback starts in a few milliseconds from uncompressed assets.
    }

    fun preview(cue: Cue, volume: Double = 0.8) {
        playOneShot(cue, volume.toFloat().coerceIn(0f, 1f))
    }

    fun play(cue: Cue, volume: Double) {
        playOneShot(cue, volume.toFloat().coerceIn(0f, 1f))
    }

    private fun playOneShot(cue: Cue, volume: Float) {
        val file = cue.files.randomOrNull() ?: return
        val player = createPlayer("Sounds/$file.m4a", looping = false) ?: return
        player.setVolume(volume, volume)
        oneShots.add(player)
        player.setOnCompletionListener { mp ->
            oneShots.remove(mp)
            runCatching { mp.release() }
        }
        player.setOnErrorListener { mp, _, _ ->
            oneShots.remove(mp)
            runCatching { mp.release() }
            true
        }
        runCatching { player.start() }.onFailure {
            oneShots.remove(player)
            runCatching { player.release() }
        }
    }

    fun startAmbient(cue: Cue, volume: Double, fadeMs: Long = 2_000L) {
        if (ambients.containsKey(cue.id)) return
        val file = cue.files.randomOrNull() ?: return
        val player = createPlayer("Sounds/$file.m4a", looping = true) ?: return
        player.setVolume(0f, 0f)
        ambients[cue.id] = player
        runCatching { player.start() }.onFailure {
            ambients.remove(cue.id)
            runCatching { player.release() }
            return
        }
        fadeVolume(cue.id, player, from = 0f, to = volume.toFloat().coerceIn(0f, 1f), durationMs = fadeMs, stopAtEnd = false)
    }

    fun stopAmbient(cueID: String, fadeMs: Long = 2_000L) {
        val player = ambients.remove(cueID) ?: return
        fadeVolume(cueID, player, from = 0.45f, to = 0f, durationMs = fadeMs, stopAtEnd = true)
    }

    fun fadeAll(durationMs: Long = 3_000L) {
        val snapshot = ambients.entries.toList()
        ambients.clear()
        for ((id, player) in snapshot) {
            fadeVolume(id, player, from = 0.45f, to = 0f, durationMs = durationMs, stopAtEnd = true)
        }
    }

    fun stopAll() {
        fadeJobs.values.forEach { it.cancel() }
        fadeJobs.clear()
        for (mp in oneShots) {
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        oneShots.clear()
        for (mp in ambients.values) {
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        ambients.clear()
    }

    private fun fadeVolume(
        id: String,
        player: MediaPlayer,
        from: Float,
        to: Float,
        durationMs: Long,
        stopAtEnd: Boolean,
    ) {
        fadeJobs.remove(id)?.cancel()
        val job = scope.launch {
            val steps = 20
            val stepDelay = (durationMs / steps).coerceAtLeast(16L)
            for (i in 1..steps) {
                val frac = i.toFloat() / steps
                val v = (from + (to - from) * frac).coerceIn(0f, 1f)
                runCatching { player.setVolume(v, v) }
                delay(stepDelay)
            }
            if (stopAtEnd) {
                runCatching {
                    if (player.isPlaying) player.stop()
                    player.release()
                }
            }
        }
        fadeJobs[id] = job
    }

    private fun createPlayer(assetPath: String, looping: Boolean): MediaPlayer? {
        return try {
            val afd = context.assets.openFd(assetPath)
            MediaPlayer().apply {
                setAudioAttributes(audioAttributes)
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                isLooping = looping
                prepare()
            }
        } catch (t: Throwable) {
            Log.w("RoarlyAudio", "Failed to load $assetPath: ${t.message}")
            null
        }
    }
}
