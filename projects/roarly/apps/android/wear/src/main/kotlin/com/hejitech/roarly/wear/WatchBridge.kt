package com.hejitech.roarly.wear

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.hejitech.roarly.core.SoundCatalog
import com.hejitech.roarly.core.StoryMode
import com.hejitech.roarly.core.WatchLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Shared singleton for the Wear OS wrist end: holds live story state synced from the phone,
 * plays sounds on the watch speaker when requested, and sends taps / toggleListening back.
 */
object WatchBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(WatchLink.State())
    val state: StateFlow<WatchLink.State> = _state.asStateFlow()

    private val _reachable = MutableStateFlow(false)
    val reachable: StateFlow<Boolean> = _reachable.asStateFlow()

    private var appContext: Context? = null
    private var audio: WatchAudioHub? = null

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            audio = WatchAudioHub(context.applicationContext)
        }
    }

    fun applyDemoState() {
        _state.value = WatchLink.State(
            listening = true,
            mode = StoryMode.PLAY,
            soundsOnWatch = false,
            ambients = listOf("rain"),
            suggestions = listOf("lion", "owl"),
            recent = listOf("tiger", "knock", "dog", "cat", "bear", "frog"),
            isPro = true,
        )
        _reachable.value = true
    }

    fun hello() {
        val ctx = appContext ?: return
        scope.launch {
            // Read last cached state from DataClient first.
            runCatching {
                val items = Wearable.getDataClient(ctx).dataItems.await()
                try {
                    for (item in items) {
                        if (item.uri.path == WatchLink.PATH_STATE) {
                            val bytes = DataMapItem.fromDataItem(item).dataMap.getByteArray(WatchLink.DATA_KEY_STATE)
                            if (bytes != null) {
                                WatchLink.decodeState(bytes)?.let { _state.value = it }
                            }
                        }
                    }
                } finally {
                    items.release()
                }
            }
            // Check connected phone nodes and ask phone to send fresh state.
            val nodes = runCatching { Wearable.getNodeClient(ctx).connectedNodes.await() }.getOrDefault(emptyList())
            _reachable.value = nodes.isNotEmpty()
            val msgClient = Wearable.getMessageClient(ctx)
            for (node in nodes) {
                runCatching { msgClient.sendMessage(node.id, WatchLink.PATH_HELLO, ByteArray(0)).await() }
            }
        }
    }

    fun tap(cueID: String) {
        hapticClick()
        sendToPhone(WatchLink.PATH_TAP, WatchLink.encodeTap(cueID))
    }

    fun toggleListening() {
        hapticClick()
        sendToPhone(WatchLink.PATH_TOGGLE_LISTENING, ByteArray(0))
    }

    private fun sendToPhone(path: String, payload: ByteArray) {
        val ctx = appContext ?: return
        scope.launch {
            runCatching {
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                _reachable.value = nodes.isNotEmpty()
                val client = Wearable.getMessageClient(ctx)
                for (node in nodes) {
                    runCatching { client.sendMessage(node.id, path, payload).await() }
                }
            }.onFailure {
                Log.d("RoarlyWear", "sendToPhone($path) failed: ${it.message}")
            }
        }
    }

    internal fun handleMessage(path: String, data: ByteArray) {
        _reachable.value = true
        when (path) {
            WatchLink.PATH_STATE -> {
                WatchLink.decodeState(data)?.let { _state.value = it }
            }
            WatchLink.PATH_PLAY -> {
                val cmd = WatchLink.decodePlay(data) ?: return
                val cue = SoundCatalog.cue(cmd.cue) ?: return
                audio?.play(cue, cmd.volume)
                hapticNotification()
            }
            WatchLink.PATH_AMBIENT -> {
                val cmd = WatchLink.decodeAmbient(data) ?: return
                val cue = SoundCatalog.cue(cmd.cue) ?: return
                if (cmd.on) {
                    audio?.startAmbient(cue, cmd.volume)
                } else {
                    audio?.stopAmbient(cmd.cue)
                }
            }
            WatchLink.PATH_STOP_ALL -> {
                audio?.stopAll()
            }
        }
    }

    internal fun handleStateBytes(bytes: ByteArray) {
        WatchLink.decodeState(bytes)?.let { _state.value = it }
    }

    private fun hapticClick() {
        vibrate(25L)
    }

    private fun hapticNotification() {
        vibrate(45L)
    }

    private fun vibrate(ms: Long) {
        val ctx = appContext ?: return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}

class WatchWearableListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        WatchBridge.init(applicationContext)
        WatchBridge.handleMessage(event.path, event.data)
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        WatchBridge.init(applicationContext)
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WatchLink.PATH_STATE) {
                val bytes = DataMapItem.fromDataItem(event.dataItem).dataMap.getByteArray(WatchLink.DATA_KEY_STATE)
                if (bytes != null) WatchBridge.handleStateBytes(bytes)
            }
        }
    }
}
