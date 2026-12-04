package com.hejitech.folio.app

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hejitech.folio.core.model.AuthSession
import com.hejitech.folio.core.net.BackendConfig
import com.hejitech.folio.core.net.FolioApiClient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The sign-in session, encrypted with an AES-GCM key that never leaves the Android Keystore and
 * kept in private SharedPreferences (`allowBackup="false"`).
 */
class SessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("folio.session", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): AuthSession? = runCatching {
        val parts = prefs.getString(KEY, null)?.split(":") ?: return null
        if (parts.size != 2) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        json.decodeFromString<AuthSession>(String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP))))
    }.getOrNull()

    fun save(session: AuthSession?) {
        if (session == null) {
            prefs.edit().remove(KEY).apply()
            return
        }
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.doFinal(json.encodeToString(session).toByteArray())
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val data = Base64.encodeToString(sealed, Base64.NO_WRAP)
            prefs.edit().putString(KEY, "$iv:$data").apply()
        }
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

    private companion object {
        const val KEY = "session"
        const val ALIAS = "folio.session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

enum class AppThemeMode(val key: String, val label: String) {
    DEVICE("device", "Device"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromKey(key: String?): AppThemeMode = entries.firstOrNull { it.key == key } ?: DEVICE
    }
}

enum class HomeSpacing(val key: String, val label: String) {
    COMPACT("compact", "Compact"),
    COMFORTABLE("comfortable", "Comfortable"),
    SPACIOUS("spacious", "Spacious");

    companion object {
        fun fromKey(key: String?): HomeSpacing = entries.firstOrNull { it.key == key } ?: COMFORTABLE
    }
}

/** Backend selection and local preferences for Folio Android. */
object AppPrefs {
    private const val PREFS = "folio.prefs"
    private const val KEY_LOCAL = "local_backend"
    private const val KEY_THEME = "app_theme"
    private const val KEY_SPACING = "home_spacing"
    private const val KEY_DEFAULT_ZOOM = "default_zoom"
    private const val KEY_FIT_DESKTOP = "fit_desktop"
    private const val KEY_WHATS_NEW_SEEN = "whats_new_seen"
    private const val KEY_PKCE_VERIFIER = "pkce_verifier"

    private val isEmulator = Build.FINGERPRINT.contains("generic") || Build.HARDWARE in setOf("ranchu", "goldfish")

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isLocal(context: Context): Boolean = BuildConfig.DEBUG && prefs(context).getBoolean(KEY_LOCAL, false)
    fun setLocal(context: Context, local: Boolean) = prefs(context).edit().putBoolean(KEY_LOCAL, local).apply()

    fun config(context: Context): BackendConfig = when {
        !isLocal(context) -> BackendConfig.PRODUCTION
        isEmulator -> BackendConfig.LOCAL_EMULATOR
        else -> BackendConfig.LOCAL_DEVICE
    }

    fun client(context: Context): FolioApiClient {
        val store = SessionStore(context)
        return FolioApiClient(config(context), clientName = "Android").apply {
            restoreSession(store.load())
            onSessionChange = { store.save(it) }
        }
    }

    fun theme(context: Context): AppThemeMode = AppThemeMode.fromKey(prefs(context).getString(KEY_THEME, null))
    fun setTheme(context: Context, mode: AppThemeMode) = prefs(context).edit().putString(KEY_THEME, mode.key).apply()

    fun spacing(context: Context): HomeSpacing = HomeSpacing.fromKey(prefs(context).getString(KEY_SPACING, null))
    fun setSpacing(context: Context, spacing: HomeSpacing) = prefs(context).edit().putString(KEY_SPACING, spacing.key).apply()

    fun defaultZoom(context: Context): Int = prefs(context).getInt(KEY_DEFAULT_ZOOM, 100)
    fun setDefaultZoom(context: Context, percent: Int) = prefs(context).edit().putInt(KEY_DEFAULT_ZOOM, percent).apply()

    fun fitDesktop(context: Context): Boolean = prefs(context).getBoolean(KEY_FIT_DESKTOP, true)
    fun setFitDesktop(context: Context, fit: Boolean) = prefs(context).edit().putBoolean(KEY_FIT_DESKTOP, fit).apply()

    fun whatsNewSeen(context: Context): String = prefs(context).getString(KEY_WHATS_NEW_SEEN, "").orEmpty()
    fun setWhatsNewSeen(context: Context, version: String) = prefs(context).edit().putString(KEY_WHATS_NEW_SEEN, version).apply()

    fun pkceVerifier(context: Context): String? = prefs(context).getString(KEY_PKCE_VERIFIER, null)
    fun setPkceVerifier(context: Context, verifier: String?) {
        prefs(context).edit().apply {
            if (verifier == null) remove(KEY_PKCE_VERIFIER) else putString(KEY_PKCE_VERIFIER, verifier)
        }.apply()
    }
}
