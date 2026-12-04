package com.hejitech.folio.wear.sync

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.hejitech.folio.core.sync.WatchMessage
import com.hejitech.folio.core.sync.WatchSyncPayload

/**
 * Receives session updates from the paired Android phone over Wearable Data Layer (both
 * DataClient items and MessageClient direct messages).
 */
class FolioWatchWearableService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WatchMessage.PATH_SYNC_SESSION) {
            WatchSyncPayload.decode(messageEvent.data)?.let { payload ->
                WearSessionStore.save(applicationContext, payload)
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WatchMessage.PATH_SYNC_SESSION) {
                val bytes = DataMapItem.fromDataItem(event.dataItem).dataMap.getByteArray(WatchMessage.DATA_KEY_PAYLOAD)
                if (bytes != null) {
                    WatchSyncPayload.decode(bytes)?.let { payload ->
                        WearSessionStore.save(applicationContext, payload)
                    }
                }
            }
        }
    }
}
