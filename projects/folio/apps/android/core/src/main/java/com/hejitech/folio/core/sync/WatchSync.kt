package com.hejitech.folio.core.sync

import com.hejitech.folio.core.model.AuthSession
import com.hejitech.folio.core.net.BackendConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Session & backend configuration pushed from the Android phone to the paired Wear OS watch over
 * the Wearable Data Layer.
 */
@Serializable
data class WatchSyncPayload(
    val session: AuthSession? = null,
    val backend: BackendConfig? = null,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun encode(): ByteArray {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        return json.encodeToString(this).toByteArray(Charsets.UTF_8)
    }

    companion object {
        fun decode(bytes: ByteArray): WatchSyncPayload? = runCatching {
            val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            json.decodeFromString<WatchSyncPayload>(bytes.toString(Charsets.UTF_8))
        }.getOrNull()
    }
}

object WatchMessage {
    const val PATH_SYNC_SESSION = "/folio/sync_session"
    const val PATH_REQUEST_SESSION = "/folio/request_session"
    const val DATA_KEY_PAYLOAD = "payload"
}
