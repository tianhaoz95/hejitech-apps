package com.hejitech.folio.wear.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hejitech.folio.core.model.AuthSession
import com.hejitech.folio.core.net.BackendConfig
import com.hejitech.folio.core.sync.WatchSyncPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class WatchDisplayMode(val key: String, val title: String, val subtitle: String) {
    READER("reader", "Reader Mode", "Clean native text blocks"),
    FULL_PAGE("full_page", "Full Page", "Rendered snapshot of the page");

    companion object {
        fun fromKey(key: String?): WatchDisplayMode = entries.firstOrNull { it.key == key } ?: READER
    }
}

/**
 * Persists the watch's synced Folio session (Keystore AES-GCM encrypted), backend config, and
 * Reader Mode vs Full Page preference, and broadcasts updates to the WearViewModel.
 */
object WearSessionStore {
    private const val PREFS = "folio.wear.session"
    private const val KEY_PAYLOAD = "payload"
    private const val KEY_DISPLAY_MODE = "display_mode"
    private const val ALIAS = "folio.wear.session"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val json = Json { ignoreUnknownKeys = true }

    private val _payload = MutableStateFlow<WatchSyncPayload?>(null)
    val payload: StateFlow<WatchSyncPayload?> = _payload.asStateFlow()

    fun load(context: Context): WatchSyncPayload? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val loaded = runCatching {
            val parts = prefs.getString(KEY_PAYLOAD, null)?.split(":") ?: return null
            if (parts.size != 2) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            json.decodeFromString<WatchSyncPayload>(String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP))))
        }.getOrNull()
        _payload.value = loaded
        return loaded
    }

    fun save(context: Context, payload: WatchSyncPayload) {
        _payload.value = payload
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.doFinal(json.encodeToString(payload).toByteArray())
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val data = Base64.encodeToString(sealed, Base64.NO_WRAP)
            prefs.edit().putString(KEY_PAYLOAD, "$iv:$data").apply()
        }
    }

    fun updateSession(context: Context, session: AuthSession?, backend: BackendConfig) {
        save(context, WatchSyncPayload(session = session, backend = backend, timestampMs = System.currentTimeMillis()))
    }

    fun displayMode(context: Context): WatchDisplayMode {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return WatchDisplayMode.fromKey(prefs.getString(KEY_DISPLAY_MODE, null))
    }

    fun setDisplayMode(context: Context, mode: WatchDisplayMode) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_DISPLAY_MODE, mode.key).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }
}
