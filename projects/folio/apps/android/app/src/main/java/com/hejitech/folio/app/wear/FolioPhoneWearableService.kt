package com.hejitech.folio.app.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Responds to session sync requests from the paired Wear OS watch even when the phone app is closed.
 */
class FolioPhoneWearableService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == com.hejitech.folio.core.sync.WatchMessage.PATH_REQUEST_SESSION) {
            scope.launch {
                WatchSessionBridge.pushCurrentFromStore(applicationContext)
            }
        }
    }
}
