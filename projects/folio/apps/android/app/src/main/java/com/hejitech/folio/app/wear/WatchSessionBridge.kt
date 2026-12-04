package com.hejitech.folio.app.wear

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.hejitech.folio.app.AppPrefs
import com.hejitech.folio.app.SessionStore
import com.hejitech.folio.core.model.AuthSession
import com.hejitech.folio.core.net.BackendConfig
import com.hejitech.folio.core.sync.WatchMessage
import com.hejitech.folio.core.sync.WatchSyncPayload
import kotlinx.coroutines.tasks.await

/**
 * Pushes the phone's signed-in session and backend config to any paired Wear OS watch using both
 * the persistent DataClient (survives disconnects) and direct MessageClient (instant wake-up).
 */
object WatchSessionBridge {

    suspend fun pushSession(context: Context, session: AuthSession?, backend: BackendConfig) {
        val payload = WatchSyncPayload(session = session, backend = backend, timestampMs = System.currentTimeMillis())
        val bytes = payload.encode()

        runCatching {
            val req = PutDataMapRequest.create(WatchMessage.PATH_SYNC_SESSION).apply {
                dataMap.putByteArray(WatchMessage.DATA_KEY_PAYLOAD, bytes)
                dataMap.putLong("ts", payload.timestampMs)
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }

        runCatching {
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            val msgClient = Wearable.getMessageClient(context)
            for (node in nodes) {
                msgClient.sendMessage(node.id, WatchMessage.PATH_SYNC_SESSION, bytes).await()
            }
        }
    }

    suspend fun pushCurrentFromStore(context: Context) {
        val cfg = AppPrefs.config(context)
        val session = SessionStore(context).load()?.takeIf { it.site == cfg.site }
        pushSession(context, session, cfg)
    }
}
