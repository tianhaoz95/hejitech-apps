package com.hejitech.roarly.wear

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
 * Plays Roarly's bundled .m4a sounds on the Wear OS watch speaker when the user selects
 * "Play sounds on: Wear OS watch".
 */
class WatchAudioHub(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val oneShots = CopyOnWriteArrayList<MediaPlayer>()
    private val loops = ConcurrentHashMap<String, MediaPlayer>()
    private val fadeJobs = ConcurrentHashMap<String, Job>()

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun play(cue: Cue, volume: Double) {
        val file = cue.files.randomOrNull() ?: return
        val player = createPlayer("Sounds/$file.m4a", looping = false) ?: return
        val v = volume.toFloat().coerceIn(0f, 1f)
        player.setVolume(v, v)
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

    fun startAmbient(cue: Cue, volume: Double) {
        if (loops.containsKey(cue.id)) return
        val file = cue.files.randomOrNull() ?: return
        val player = createPlayer("Sounds/$file.m4a", looping = true) ?: return
        player.setVolume(0f, 0f)
        loops[cue.id] = player
        runCatching { player.start() }.onFailure {
            loops.remove(cue.id)
            runCatching { player.release() }
            return
        }
        fadeVolume(cue.id, player, from = 0f, to = volume.toFloat().coerceIn(0f, 1f), durationMs = 2_000L, stopAtEnd = false)
    }

    fun stopAmbient(cueID: String) {
        val player = loops.remove(cueID) ?: return
        fadeVolume(cueID, player, from = 0.45f, to = 0f, durationMs = 2_000L, stopAtEnd = true)
    }

    fun stopAll() {
        for (mp in oneShots) {
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        oneShots.clear()
        val snapshot = loops.entries.toList()
        loops.clear()
        for ((id, player) in snapshot) {
            fadeVolume(id, player, from = 0.45f, to = 0f, durationMs = 3_000L, stopAtEnd = true)
        }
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
        fadeJobs[id] = scope.launch {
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
            Log.w("RoarlyWearAudio", "Failed to load $assetPath: ${t.message}")
            null
        }
    }
}
