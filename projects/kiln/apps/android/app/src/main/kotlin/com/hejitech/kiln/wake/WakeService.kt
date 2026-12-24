package com.hejitech.kiln.wake

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.R
import com.hejitech.kiln.broker.PhoneActions
import com.hejitech.kiln.core.wake.WakeGate
import com.hejitech.kiln.core.wake.WakeModels
import com.hejitech.kiln.core.wake.WakeStream
import com.hejitech.kiln.voice.DictationState
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * The "hey Ori" listener (decision #44): a foreground service of type microphone that reads 80 ms
 * at a time into [WakeStream] and keeps the last [RING_SECONDS] in memory. On a wake [WakeGate]
 * lets through, it records a little longer, has the speech model confirm the phrase (if double
 * check is on), lets go of the microphone and calls [Wake.wake]. It lets go of the microphone
 * whenever dictation runs, the screen is locked and "while locked" is off, or it is unplugged
 * and "only while charging" is on.
 */
class WakeService : Service() {
    @Volatile private var running = false
    private var thread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Listening for \"hey Ori\"", NotificationManager.IMPORTANCE_MIN))
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Listening for \"hey Ori\"")
            .setContentText("Heard only on this device. Turn it off in Settings → Voice.")
            .setContentIntent(PhoneActions.openKiln(this))
            .setOngoing(true).setSilent(true)
            .build()
        runCatching { ServiceCompat.startForeground(this, NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }.onFailure {
            Log.w(Wake.TAG, "can't listen in the background now", it)
            Kiln.get(this).wake._status.value = WakeStatus.Paused("Open Origami once to start listening")
            stopSelf(); return START_NOT_STICKY
        }
        if (!running) {
            running = true
            thread = Thread(::loop, "kiln-wake").apply { priority = Thread.NORM_PRIORITY - 1; start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        thread?.join(1000)
        super.onDestroy()
    }

    /** Why not to listen now, or null to listen. */
    private fun pause(wake: Wake, kiln: Kiln): String? {
        val s = wake.settings.value
        if (kiln.dictation.state.value is DictationState.Recording) return "Dictation has the microphone"
        if (!s.whileLocked && getSystemService(KeyguardManager::class.java).isKeyguardLocked) return "The screen is locked"
        if (s.onlyCharging) {
            val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if ((b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) == 0) return "Not charging"
        }
        return null
    }

    private fun loop() {
        val kiln = Kiln.get(this)
        val wake = kiln.wake
        val model = runCatching { WakeModel.load(this) }.getOrElse {
            Log.e(Wake.TAG, "the wake model didn't load", it)
            wake._status.value = WakeStatus.Unavailable("The \"hey Ori\" model didn't load")
            stopSelf(); return
        }
        val stream = WakeStream(model)
        val gate = WakeGate(wake.settings.value.sensitivity)
        val ring = Ring(RING_SECONDS * WakeModels.RATE)
        var mic: Mic? = null
        var checked = 0L
        var why: String? = null
        try {
            while (running) {
                val now = System.currentTimeMillis()
                if (now - checked > 500) { why = pause(wake, kiln); checked = now }
                if (why != null) {
                    if (mic != null) { mic.close(); mic = null; stream.reset(); gate.reset(); ring.clear() }
                    wake._status.value = WakeStatus.Paused(why)
                    Thread.sleep(300); continue
                }
                if (mic == null) {
                    val opened = Mic.open(this, wake.hotwordSource)
                    if (opened == null) {
                        wake._status.value = WakeStatus.Paused("The microphone is busy")
                        Thread.sleep(2000); continue
                    }
                    mic = opened
                    wake._status.value = WakeStatus.Listening
                    Log.i(Wake.TAG, "listening (${opened.source})")
                }
                val m: Mic = mic
                val chunk = m.read() ?: continue
                ring.add(chunk)
                gate.sensitivity = wake.settings.value.sensitivity
                for (score in stream.push(chunk)) {
                    if (score > 0.2f) Log.d(Wake.TAG, "score %.2f".format(score))
                    if (!gate.offer(score)) continue
                    // The phrase may not be over: hear a little more before checking it.
                    repeat(TAIL_STEPS) { m.read()?.let(ring::add) }
                    val audio = ring.snapshot()
                    if (wake.settings.value.doubleCheck) {
                        val heard = runBlocking { kiln.dictation.hear(audio.copyOfRange(maxOf(0, audio.size - CHECK_SECONDS * WakeModels.RATE), audio.size)) }
                        if (!wake.phrase.confirms(heard)) { Log.i(Wake.TAG, "not a wake: \"$heard\""); continue }
                        Log.i(Wake.TAG, "confirmed: \"$heard\"")
                    }
                    m.close(); mic = null
                    stream.reset(); gate.reset(); ring.clear()
                    wake.wake(audio.copyOfRange(maxOf(0, audio.size - PREROLL_SECONDS * WakeModels.RATE), audio.size))
                    checked = 0
                    break
                }
            }
        } finally {
            mic?.close()
            model.close()
            if (wake._status.value !is WakeStatus.Unavailable) wake._status.value = WakeStatus.Off
        }
    }

    /** The microphone: Android's hotword source when Origami may use it, else voice recognition. */
    private class Mic(private val rec: AudioRecord?, private val debug: FloatArray?, val source: String) {
        private var at = 0
        private val buf = FloatArray(WakeModels.STEP)

        fun read(): FloatArray? {
            if (debug != null) {
                // Debug: files/debug-wake.wav plays once in real time, then silence.
                Thread.sleep(80)
                return FloatArray(WakeModels.STEP) { i -> debug.getOrElse(at + i) { 0f } }.also { at += WakeModels.STEP }
            }
            val n = rec!!.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
            return if (n > 0) buf.copyOf(n) else null
        }

        fun close() { rec?.let { runCatching { it.stop() }; it.release() } }

        companion object {
            /** MediaRecorder.AudioSource.HOTWORD (a system API): needs CAPTURE_AUDIO_HOTWORD. */
            private const val HOTWORD = 1999

            @SuppressLint("MissingPermission")
            fun open(service: Service, hotword: Boolean): Mic? {
                val wav = File(service.filesDir, "debug-wake.wav")
                if (com.hejitech.kiln.BuildConfig.DEBUG && wav.exists()) {
                    val samples = com.hejitech.kiln.voice.Dictation.readWavFloat(wav)
                    wav.delete()
                    return Mic(null, samples, "debug-wake.wav")
                }
                val rate = WakeModels.RATE
                val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                for ((src, name) in listOfNotNull(if (hotword) HOTWORD to "hotword" else null, MediaRecorder.AudioSource.VOICE_RECOGNITION to "voice recognition")) {
                    val rec = runCatching { AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, rate * 4)) }.getOrNull()
                    if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); continue }
                    if (runCatching { rec.startRecording() }.isFailure || rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { rec.release(); continue }
                    return Mic(rec, null, name)
                }
                return null
            }
        }
    }

    /** The last [size] samples. */
    private class Ring(private val size: Int) {
        private val a = FloatArray(size)
        private var end = 0
        private var count = 0
        fun add(x: FloatArray) { for (v in x) { a[end] = v; end = (end + 1) % size }; count = minOf(size, count + x.size) }
        fun clear() { end = 0; count = 0 }
        fun snapshot(): FloatArray = FloatArray(count) { i -> a[(end - count + i + size) % size] }
    }

    companion object {
        private const val CHANNEL = "wake"
        private const val NOTE = 44
        private const val RING_SECONDS = 4
        private const val CHECK_SECONDS = 3
        private const val PREROLL_SECONDS = 3
        /** ~0.5 s after the detector fires, so the phrase is whole for the check. */
        private const val TAIL_STEPS = 6
    }
}
