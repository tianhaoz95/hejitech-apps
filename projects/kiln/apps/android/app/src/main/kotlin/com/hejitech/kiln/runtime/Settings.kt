package com.hejitech.kiln.runtime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow

/** Which model the agent runs on. */
data class ModelSettings(
    /** `deepseek-official` (DeepSeek's API) or `kiln-local` (any OpenAI-compatible endpoint). */
    val provider: String = "deepseek-official",
    val model: String = "deepseek-v4-flash",
    val deepseekKey: String = "",
    val localUrl: String = "http://127.0.0.1:11434/v1",
    val localModel: String = "qwen3:4b",
    val localKey: String = "",
    /** Quick actions on the model bundled with Kiln (PhoneModel), with or without a main model. */
    val phoneModel: Boolean = true,
    /** The person's Subagents switch. They run only with a cloud main model ([subagentsOn]). */
    val subagents: Boolean = true,
    /** The agent may use Origami Terminal (if it's installed): a sandboxed Alpine Linux, decision #30. */
    val terminal: Boolean = true,
) {
    /** The main model (dsh's) is configured. */
    val mainReady get() = if (provider == "kiln-local") localUrl.isNotBlank() && localModel.isNotBlank() else deepseekKey.isNotBlank()
    val ready get() = mainReady || phoneModel
    val label get() = if (provider == "kiln-local") localModel else model

    /**
     * The main model runs in the cloud: DeepSeek's API, or an OpenAI-compatible endpoint that isn't
     * on this phone, a computer over adb, the LAN or the tailnet. Small local models loop on
     * subagent tools, so those stay off for them.
     */
    val cloud: Boolean get() = provider != "kiln-local" || !isLocalHost(localUrl)

    /** Subagent tools are on in dsh: the switch is on and the main model is a cloud one. */
    val subagentsOn get() = subagents && cloud

    /** The environment the dsh profile reads (runtime/profile/cordis.patch.yml). */
    fun env(): Map<String, String> = buildMap {
        put("KILN_PROVIDER", provider)
        put("KILN_MODEL", if (provider == "kiln-local") localModel else model)
        if (deepseekKey.isNotBlank()) put("DEEPSEEK_API_KEY", deepseekKey)
        put("KILN_LOCAL_URL", localUrl)
        // dsh refuses a route whose key reference resolves to nothing; local servers ignore it.
        put("KILN_LOCAL_KEY", localKey.ifBlank { "local" })
        put("KILN_SUBAGENTS", if (subagentsOn) "1" else "0")
    }
}

/** A host on this phone, a computer next to it or a private network (not a cloud service). */
fun isLocalHost(url: String): Boolean {
    val host = runCatching { java.net.URI(url.trim()).host }.getOrNull()?.lowercase()?.trim('[', ']') ?: return true
    if (host == "localhost" || host.endsWith(".local") || host.endsWith(".localhost") || host.endsWith(".lan") ||
        host.endsWith(".internal") || host.endsWith(".ts.net") || host == "::1") return true
    val p = host.split('.').mapNotNull { it.toIntOrNull() }
    if (p.size != 4) return !host.contains('.')
    return p[0] == 127 || p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) ||
        (p[0] == 100 && p[1] in 64..127) || (p[0] == 169 && p[1] == 254)
}

/**
 * Model settings, with keys encrypted by an Android Keystore AES-GCM key (never leaves the phone;
 * backups are off). Shared preferences hold only ciphertext.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("kiln-settings", Context.MODE_PRIVATE)

    fun load(): ModelSettings = ModelSettings(
        provider = prefs.getString("provider", null) ?: "deepseek-official",
        model = prefs.getString("model", null) ?: "deepseek-v4-flash",
        deepseekKey = decrypt(prefs.getString("deepseekKey", null)),
        localUrl = prefs.getString("localUrl", null) ?: "http://127.0.0.1:11434/v1",
        localModel = prefs.getString("localModel", null) ?: "qwen3:4b",
        localKey = decrypt(prefs.getString("localKey", null)),
        phoneModel = prefs.getBoolean("phoneModel", true),
        subagents = prefs.getBoolean("subagents", true),
        terminal = prefs.getBoolean("terminal", true),
    )

    fun save(s: ModelSettings) {
        prefs.edit()
            .putString("provider", s.provider)
            .putString("model", s.model)
            .putString("deepseekKey", encrypt(s.deepseekKey))
            .putString("localUrl", s.localUrl)
            .putString("localModel", s.localModel)
            .putString("localKey", encrypt(s.localKey))
            .putBoolean("phoneModel", s.phoneModel)
            .putBoolean("subagents", s.subagents)
            .putBoolean("terminal", s.terminal)
            .apply()
    }

    /** Appearance: "System", "Light" or "Dark" (ui.ThemeMode), observed by the shell. */
    val theme = MutableStateFlow(prefs.getString("theme", null) ?: "System")

    fun setTheme(mode: String) {
        prefs.edit().putString("theme", mode).apply()
        theme.value = mode
    }

    /** Color mood: "mono", "cobalt" or "jade" (ui.OrigamiMood), observed by the shell & plugins. */
    val mood = MutableStateFlow(prefs.getString("mood", null) ?: "mono")

    fun setMood(id: String) {
        prefs.edit().putString("mood", id).apply()
        mood.value = id
    }

    var lastSessionId: String?
        get() = prefs.getString("lastSessionId", null)
        set(v) { prefs.edit().putString("lastSessionId", v).apply() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    /** Encrypts [plain] with the phone's Keystore key (for other stores' secrets, e.g. connectors). */
    fun seal(plain: String): String? = encrypt(plain)
    fun unseal(stored: String?): String = decrypt(stored)

    private fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String?): String {
        if (stored.isNullOrEmpty()) return ""
        return runCatching {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            String(c.doFinal(bytes, 12, bytes.size - 12))
        }.getOrDefault("")
    }

    private companion object { const val ALIAS = "kiln-settings" }
}
