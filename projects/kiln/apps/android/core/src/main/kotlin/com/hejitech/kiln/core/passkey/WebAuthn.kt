package com.hejitech.kiln.core.passkey

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.util.Base64

/**
 * Origami's passkeys (decision #104): the authenticator side of WebAuthn, as Credential Manager
 * hands it to a provider. The browser (or app) builds the client data; this builds what the
 * authenticator returns: authenticator data, the "none" attestation, assertions, and the JSON
 * Credential Manager expects. The keys themselves live in the Android Keystore (app side).
 */
object WebAuthn {
    const val ES256 = -7L
    private const val UP = 0x01; private const val UV = 0x04; private const val AT = 0x40

    fun b64url(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun unb64url(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trim().trimEnd('='))
    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    private val json = Json { ignoreUnknownKeys = true }

    /** What a site asks for when it creates a passkey (PublicKeyCredentialCreationOptions as JSON). */
    data class Creation(
        val rpId: String, val rpName: String?, val userId: ByteArray, val userName: String, val userDisplayName: String?,
        val challenge: String, val algorithms: List<Long>, val exclude: List<String>, val userVerification: String,
    ) {
        val supportsEs256 get() = algorithms.isEmpty() || ES256 in algorithms
    }

    /** What a site asks for when it signs in (PublicKeyCredentialRequestOptions as JSON). */
    data class Request(val rpId: String, val challenge: String, val allow: List<String>, val userVerification: String)

    fun creation(requestJson: String): Creation {
        val o = json.parseToJsonElement(requestJson).jsonObject
        val rp = o["rp"]!!.jsonObject; val user = o["user"]!!.jsonObject
        return Creation(
            rp["id"]?.jsonPrimitive?.content ?: error("no rp.id"), rp["name"]?.jsonPrimitive?.content,
            unb64url(user["id"]!!.jsonPrimitive.content), user["name"]?.jsonPrimitive?.content.orEmpty(), user["displayName"]?.jsonPrimitive?.content,
            o["challenge"]!!.jsonPrimitive.content,
            (o["pubKeyCredParams"] as? JsonArray).orEmpty().mapNotNull { it.jsonObject["alg"]?.jsonPrimitive?.content?.toLongOrNull() },
            (o["excludeCredentials"] as? JsonArray).orEmpty().mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content },
            (o["authenticatorSelection"] as? JsonObject)?.get("userVerification")?.jsonPrimitive?.content ?: "preferred",
        )
    }

    fun request(requestJson: String): Request {
        val o = json.parseToJsonElement(requestJson).jsonObject
        return Request(
            o["rpId"]?.jsonPrimitive?.content ?: error("no rpId"), o["challenge"]!!.jsonPrimitive.content,
            (o["allowCredentials"] as? JsonArray).orEmpty().mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content },
            o["userVerification"]?.jsonPrimitive?.content ?: "preferred",
        )
    }

    /** The client data a browser would have made, for callers that send none (and as the JSON's field). */
    fun clientData(type: String, challenge: String, origin: String): ByteArray =
        buildJsonObject { put("type", type); put("challenge", challenge); put("origin", origin); put("crossOrigin", false) }.toString().toByteArray()

    /** Authenticator data: rpIdHash, flags, sign count, and for a new key the attested credential. */
    fun authData(rpId: String, verified: Boolean, signCount: Long, credential: Pair<ByteArray, ECPublicKey>? = null): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(sha256(rpId.toByteArray()))
        o.write(UP or (if (verified) UV else 0) or (if (credential != null) AT else 0))
        o.write(byteArrayOf((signCount shr 24).toByte(), (signCount shr 16).toByte(), (signCount shr 8).toByte(), signCount.toByte()))
        if (credential != null) {
            val (id, key) = credential
            o.write(ByteArray(16)) // AAGUID: none (attestation "none")
            o.write(byteArrayOf((id.size shr 8).toByte(), id.size.toByte()))
            o.write(id)
            o.write(coseKey(key))
        }
        return o.toByteArray()
    }

    /** The public key as COSE (EC2, P-256, ES256). */
    fun coseKey(key: ECPublicKey): ByteArray = Cbor.map(
        1L to 2L, 3L to ES256, -1L to 1L,
        -2L to fixed(key.w.affineX), -3L to fixed(key.w.affineY),
    )

    private fun fixed(n: BigInteger): ByteArray {
        val b = n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
        return ByteArray(32 - b.size) + b
    }

    fun attestationObject(authData: ByteArray): ByteArray =
        Cbor.map("fmt" to "none", "attStmt" to Cbor.Map(emptyList()), "authData" to authData)

    /** CreatePublicKeyCredentialResponse's registrationResponseJson. */
    fun registrationJson(credentialId: ByteArray, clientDataJson: ByteArray, authData: ByteArray, key: ECPublicKey): String = buildJsonObject {
        val id = b64url(credentialId)
        put("id", id); put("rawId", id); put("type", "public-key"); put("authenticatorAttachment", "platform")
        put("response", buildJsonObject {
            put("clientDataJSON", b64url(clientDataJson))
            put("attestationObject", b64url(attestationObject(authData)))
            put("authenticatorData", b64url(authData))
            put("transports", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("internal")) })
            put("publicKeyAlgorithm", ES256)
            put("publicKey", b64url(key.encoded))
        })
        put("clientExtensionResults", buildJsonObject { put("credProps", buildJsonObject { put("rk", true) }) })
    }.toString()

    /** PublicKeyCredential's authenticationResponseJson. */
    fun assertionJson(credentialId: ByteArray, clientDataJson: ByteArray, authData: ByteArray, signature: ByteArray, userHandle: ByteArray): String = buildJsonObject {
        val id = b64url(credentialId)
        put("id", id); put("rawId", id); put("type", "public-key"); put("authenticatorAttachment", "platform")
        put("response", buildJsonObject {
            put("clientDataJSON", b64url(clientDataJson))
            put("authenticatorData", b64url(authData))
            put("signature", b64url(signature))
            put("userHandle", b64url(userHandle))
        })
        put("clientExtensionResults", buildJsonObject { })
    }.toString()

    /** What gets signed when signing in: authenticator data followed by the client data's hash. */
    fun signedPart(authData: ByteArray, clientDataHash: ByteArray) = authData + clientDataHash

    /**
     * Credential Manager's privileged-caller allowlist for one app (the browser), from its signing
     * certificates' SHA-256: callers on it may name a web origin.
     */
    fun allowlist(packageName: String, certSha256: List<ByteArray>): String = buildJsonObject {
        put("apps", buildJsonArray {
            add(buildJsonObject {
                put("type", "android")
                put("info", buildJsonObject {
                    put("package_name", packageName)
                    put("signatures", buildJsonArray {
                        certSha256.forEach { c ->
                            add(buildJsonObject { put("build", "release"); put("cert_fingerprint_sha256", c.joinToString(":") { "%02X".format(it) }) })
                        }
                    })
                })
            })
        })
    }.toString()

    /** "https://login.example.com" may use rp "example.com" (a registrable suffix of its host). */
    fun originMatches(origin: String, rpId: String): Boolean {
        val host = runCatching { java.net.URI(origin) }.getOrNull()?.takeIf { it.scheme == "https" || it.host == "localhost" }?.host ?: return false
        return host == rpId || host.endsWith(".$rpId")
    }
}

/** The bit of CBOR (RFC 8949) WebAuthn needs: unsigned/negative ints, bytes, text, maps. */
object Cbor {
    class Map(val entries: List<Pair<Any, Any>>)

    fun map(vararg entries: Pair<Any, Any>): ByteArray = encode(Map(entries.toList()))

    fun encode(v: Any): ByteArray = ByteArrayOutputStream().also { write(it, v) }.toByteArray()

    private fun head(o: ByteArrayOutputStream, major: Int, n: Long) {
        val m = major shl 5
        when {
            n < 24 -> o.write(m or n.toInt())
            n < 0x100 -> { o.write(m or 24); o.write(n.toInt()) }
            n < 0x10000 -> { o.write(m or 25); o.write((n shr 8).toInt()); o.write(n.toInt() and 0xFF) }
            else -> { o.write(m or 26); for (s in intArrayOf(24, 16, 8, 0)) o.write(((n shr s) and 0xFF).toInt()) }
        }
    }

    private fun write(o: ByteArrayOutputStream, v: Any) {
        when (v) {
            is Int -> write(o, v.toLong())
            is Long -> if (v >= 0) head(o, 0, v) else head(o, 1, -1 - v)
            is ByteArray -> { head(o, 2, v.size.toLong()); o.write(v) }
            is String -> { val b = v.toByteArray(); head(o, 3, b.size.toLong()); o.write(b) }
            is Map -> {
                // Canonical order (RFC 8949 §4.2.1): by the encoded key's bytes, shorter first.
                val sorted = v.entries.map { encode(it.first) to it.second }.sortedWith { a, b ->
                    if (a.first.size != b.first.size) a.first.size - b.first.size
                    else a.first.indices.firstOrNull { a.first[it] != b.first[it] }?.let { (a.first[it].toInt() and 0xFF) - (b.first[it].toInt() and 0xFF) } ?: 0
                }
                head(o, 5, sorted.size.toLong())
                sorted.forEach { (k, value) -> o.write(k); write(o, value) }
            }
            else -> error("can't encode ${v::class}")
        }
    }
}
