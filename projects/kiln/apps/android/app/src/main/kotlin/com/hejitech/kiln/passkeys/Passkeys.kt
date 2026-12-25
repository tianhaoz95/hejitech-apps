package com.hejitech.kiln.passkeys

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.hejitech.kiln.core.passkey.WebAuthn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * Origami's passkeys (decision #104): each one a P-256 key in the Android Keystore that never
 * leaves this phone, unlocked by the screen lock when there is one. What Origami keeps beside it
 * (site, account name, user handle) isn't secret; it's in `files/passkeys.json`.
 */
object Passkeys {
    @Serializable
    data class Passkey(
        val id: String, val rpId: String, val userId: String, val userName: String, val displayName: String? = null,
        val created: Long, val lastUsed: Long? = null, val verified: Boolean = true,
    )

    private const val KEYSTORE = "AndroidKeyStore"
    /** A screen-lock check lasts this long, for the signature that follows it. */
    const val AUTH_SECONDS = 30
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private fun file(context: Context) = File(context.filesDir, "passkeys.json")
    private fun alias(id: String) = "passkey-$id"

    @Synchronized fun all(context: Context): List<Passkey> =
        runCatching { json.decodeFromString<List<Passkey>>(file(context).readText()) }.getOrDefault(emptyList())

    @Synchronized private fun save(context: Context, list: List<Passkey>) {
        val f = file(context); val tmp = File(f.path + ".tmp")
        tmp.writeText(json.encodeToString(list)); tmp.renameTo(f)
    }

    fun forSite(context: Context, rpId: String, allow: List<String> = emptyList()) =
        all(context).filter { it.rpId == rpId && (allow.isEmpty() || it.id in allow) }.sortedByDescending { it.lastUsed ?: it.created }

    /** A screen lock (PIN, pattern, password) is what makes a passkey "user verified". */
    fun secure(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** Makes the key; returns its id and public key. Call right after the person confirmed (and unlocked). */
    fun create(context: Context, rpId: String, userId: ByteArray, userName: String, displayName: String?): Pair<Passkey, ECPublicKey> {
        val idBytes = ByteArray(16).also(SecureRandom()::nextBytes)
        val id = WebAuthn.b64url(idBytes)
        val verified = secure(context)
        val spec = KeyGenParameterSpec.Builder(alias(id), KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .apply { if (verified) { setUserAuthenticationRequired(true); setUserAuthenticationParameters(AUTH_SECONDS, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL) } }
            .build()
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).apply { initialize(spec) }.generateKeyPair()
        val p = Passkey(id, rpId, WebAuthn.b64url(userId), userName, displayName, System.currentTimeMillis(), verified = verified)
        save(context, all(context) + p)
        return p to (pair.public as ECPublicKey)
    }

    fun sign(id: String, data: ByteArray): ByteArray {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val key = ks.getKey(alias(id), null) as? PrivateKey ?: error("this passkey's key is gone")
        return Signature.getInstance("SHA256withECDSA").apply { initSign(key); update(data) }.sign()
    }

    fun used(context: Context, id: String) = save(context, all(context).map { if (it.id == id) it.copy(lastUsed = System.currentTimeMillis()) else it })

    fun remove(context: Context, id: String) {
        runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(alias(id)) }
        save(context, all(context).filterNot { it.id == id })
    }

    /** Origami's own signing certificates, so Credential Manager trusts Origami's browser with web origins. */
    fun allowlist(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!
        val certs = if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        return WebAuthn.allowlist(context.packageName, certs.map { WebAuthn.sha256(it.toByteArray()) })
    }
}
