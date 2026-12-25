package com.hejitech.kiln.core

import com.hejitech.kiln.core.passkey.Cbor
import com.hejitech.kiln.core.passkey.WebAuthn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

class WebAuthnTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key = pair.public as ECPublicKey

    @Test fun cborMatchesTheRfcExamples() {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        assertEquals("17", hex(Cbor.encode(23L)))
        assertEquals("1818", hex(Cbor.encode(24L)))
        assertEquals("1903e8", hex(Cbor.encode(1000L)))
        assertEquals("20", hex(Cbor.encode(-1L)))
        assertEquals("3863", hex(Cbor.encode(-100L)))
        assertEquals("6449455446", hex(Cbor.encode("IETF")))
        assertEquals("4401020304", hex(Cbor.encode(byteArrayOf(1, 2, 3, 4))))
        // Canonical order: 1, 3, -1, -2, -3 (0x01 < 0x03 < 0x20 < 0x21 < 0x22).
        assertEquals("a301020326200a", hex(Cbor.map(-1L to 10L, 3L to -7L, 1L to 2L)))
    }

    @Test fun parsesCreationAndRequestOptions() {
        val c = WebAuthn.creation("""{"rp":{"id":"webauthn.io","name":"webauthn.io"},"user":{"id":"dXNlcjE","name":"ori","displayName":"Ori"},
            "challenge":"Y2hhbA","pubKeyCredParams":[{"type":"public-key","alg":-8},{"type":"public-key","alg":-7}],
            "excludeCredentials":[{"id":"AAEC","type":"public-key"}],"authenticatorSelection":{"userVerification":"required","residentKey":"required"}}""")
        assertEquals("webauthn.io", c.rpId); assertEquals("ori", c.userName); assertArrayEquals("user1".toByteArray(), c.userId)
        assertTrue(c.supportsEs256); assertEquals(listOf("AAEC"), c.exclude); assertEquals("required", c.userVerification)
        val r = WebAuthn.request("""{"rpId":"webauthn.io","challenge":"Y2hhbA","allowCredentials":[],"userVerification":"preferred"}""")
        assertEquals("webauthn.io", r.rpId); assertTrue(r.allow.isEmpty())
    }

    @Test fun registrationHasTheAttestedKey() {
        val id = ByteArray(16) { it.toByte() }
        val auth = WebAuthn.authData("example.com", verified = true, signCount = 0, credential = id to key)
        assertArrayEquals(WebAuthn.sha256("example.com".toByteArray()), auth.copyOfRange(0, 32))
        assertEquals(0x45, auth[32].toInt() and 0xFF) // UP | UV | AT
        assertArrayEquals(ByteArray(4), auth.copyOfRange(33, 37))
        assertArrayEquals(ByteArray(16), auth.copyOfRange(37, 53)) // AAGUID
        assertEquals(16, ((auth[53].toInt() and 0xFF) shl 8) or (auth[54].toInt() and 0xFF))
        assertArrayEquals(id, auth.copyOfRange(55, 71))
        val cose = auth.copyOfRange(71, auth.size)
        assertEquals(0xA5, cose[0].toInt() and 0xFF) // a 5-entry map
        assertEquals(77, cose.size) // 1+2+2+2 (kty, alg, crv) + 2×(1+2+32)
        val json = Json.parseToJsonElement(WebAuthn.registrationJson(id, "{}".toByteArray(), auth, key)).jsonObject
        assertEquals(WebAuthn.b64url(id), json["id"]!!.jsonPrimitive.content)
        val ao = WebAuthn.unb64url(json["response"]!!.jsonObject["attestationObject"]!!.jsonPrimitive.content)
        assertEquals(0xA3, ao[0].toInt() and 0xFF)
        assertTrue(String(ao, Charsets.ISO_8859_1).contains("none"))
    }

    @Test fun anAssertionVerifiesWithThePublicKey() {
        val clientData = WebAuthn.clientData("webauthn.get", "Y2hhbA", "https://example.com")
        val auth = WebAuthn.authData("example.com", verified = true, signCount = 0)
        assertEquals(37, auth.size)
        val signed = WebAuthn.signedPart(auth, WebAuthn.sha256(clientData))
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(pair.private); update(signed) }.sign()
        // What a relying party does with the response:
        val json = Json.parseToJsonElement(WebAuthn.assertionJson(byteArrayOf(9), clientData, auth, sig, "user1".toByteArray())).jsonObject["response"]!!.jsonObject
        val a = WebAuthn.unb64url(json["authenticatorData"]!!.jsonPrimitive.content)
        val c = WebAuthn.unb64url(json["clientDataJSON"]!!.jsonPrimitive.content)
        val s = WebAuthn.unb64url(json["signature"]!!.jsonPrimitive.content)
        assertTrue(Signature.getInstance("SHA256withECDSA").apply { initVerify(key); update(a + WebAuthn.sha256(c)) }.verify(s))
        assertEquals("user1", String(WebAuthn.unb64url(json["userHandle"]!!.jsonPrimitive.content)))
    }

    @Test fun originsAndAllowlist() {
        assertTrue(WebAuthn.originMatches("https://login.example.com", "example.com"))
        assertTrue(WebAuthn.originMatches("https://example.com", "example.com"))
        assertFalse(WebAuthn.originMatches("https://badexample.com", "example.com"))
        assertFalse(WebAuthn.originMatches("http://example.com", "example.com"))
        val list = WebAuthn.allowlist("com.hejitech.kiln", listOf(byteArrayOf(0x0A, 0xFF.toByte())))
        assertTrue(list.contains("\"cert_fingerprint_sha256\":\"0A:FF\""))
        assertTrue(list.contains("\"package_name\":\"com.hejitech.kiln\""))
    }
}
