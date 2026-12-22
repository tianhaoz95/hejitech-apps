package com.hejitech.roarly.app.wear

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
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
 * Phone side of the Wear OS bridge: pushes story state and audio commands to connected Wear OS
 * watches, and receives tap / toggleListening / hello messages back.
 */
object PhoneWatchBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isWatchConnected = MutableStateFlow(false)
    val isWatchConnected: StateFlow<Boolean> = _isWatchConnected.asStateFlow()

    @Volatile var onTap: ((String) -> Unit)? = null
    @Volatile var onToggleListening: (() -> Unit)? = null
    @Volatile var currentState: (() -> WatchLink.State)? = null

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        refreshNodes()
    }

    fun refreshNodes() {
        val ctx = appContext ?: return
        scope.launch {
            val connected = runCatching {
                Wearable.getNodeClient(ctx).connectedNodes.await().isNotEmpty()
            }.getOrDefault(false)
            _isWatchConnected.value = connected
        }
    }

    fun pushState(state: WatchLink.State) {
        val ctx = appContext ?: return
        val bytes = WatchLink.encodeState(state)
        scope.launch {
            // 1. Persist latest state in DataClient so the watch reads it immediately on launch.
            runCatching {
                val req = PutDataMapRequest.create(WatchLink.PATH_STATE).apply {
                    dataMap.putByteArray(WatchLink.DATA_KEY_STATE, bytes)
                    dataMap.putLong("ts", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(ctx).putDataItem(req).await()
            }
            // 2. Also send as a live message to all connected nodes for instant updates.
            sendToConnectedNodes(ctx, WatchLink.PATH_STATE, bytes)
        }
    }

    fun sendPlay(cueID: String, volume: Double): Boolean {
        val ctx = appContext ?: return false
        if (!_isWatchConnected.value) return false
        val bytes = WatchLink.encodePlay(cueID, volume)
        scope.launch { sendToConnectedNodes(ctx, WatchLink.PATH_PLAY, bytes) }
        return true
    }

    fun sendAmbient(cueID: String, on: Boolean, volume: Double = 0.5): Boolean {
        val ctx = appContext ?: return false
        if (!_isWatchConnected.value) return false
        val bytes = WatchLink.encodeAmbient(cueID, on, volume)
        scope.launch { sendToConnectedNodes(ctx, WatchLink.PATH_AMBIENT, bytes) }
        return true
    }

    fun sendStopAll() {
        val ctx = appContext ?: return
        if (!_isWatchConnected.value) return
        scope.launch { sendToConnectedNodes(ctx, WatchLink.PATH_STOP_ALL, ByteArray(0)) }
    }

    internal fun handleMessage(path: String, data: ByteArray) {
        when (path) {
            WatchLink.PATH_TAP -> {
                val cmd = WatchLink.decodeTap(data) ?: return
                onTap?.invoke(cmd.cue)
            }
            WatchLink.PATH_TOGGLE_LISTENING -> {
                onToggleListening?.invoke()
            }
            WatchLink.PATH_HELLO -> {
                refreshNodes()
                currentState?.invoke()?.let { pushState(it) }
            }
        }
    }

    private suspend fun sendToConnectedNodes(ctx: Context, path: String, payload: ByteArray) {
        runCatching {
            val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
            _isWatchConnected.value = nodes.isNotEmpty()
            val client = Wearable.getMessageClient(ctx)
            for (node in nodes) {
                runCatching { client.sendMessage(node.id, path, payload).await() }
            }
        }.onFailure {
            Log.d("RoarlyWatch", "Wearable send ($path) skipped: ${it.message}")
        }
    }
}

class PhoneWearableListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        PhoneWatchBridge.init(applicationContext)
        PhoneWatchBridge.handleMessage(event.path, event.data)
    }
}
