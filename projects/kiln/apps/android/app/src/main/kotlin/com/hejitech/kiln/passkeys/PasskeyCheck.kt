package com.hejitech.kiln.passkeys

import android.app.Activity
import android.util.Log
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import com.hejitech.kiln.core.passkey.WebAuthn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.security.SecureRandom

/** Debug builds (extra `passkeyTest`): asks Credential Manager for a passkey the way a browser does, log tag KilnPasskeys. */
object PasskeyCheck {
    private const val ORIGIN = "https://webauthn.io"
    private fun challenge() = WebAuthn.b64url(ByteArray(32).also(SecureRandom()::nextBytes))

    fun run(activity: Activity, kind: String) {
        if (!com.hejitech.kiln.BuildConfig.DEBUG) return
        val cm = CredentialManager.create(activity)
        CoroutineScope(Dispatchers.Main).launch {
            runCatching {
                if (kind == "create") {
                    val json = """{"rp":{"id":"webauthn.io","name":"webauthn.io"},"user":{"id":"${WebAuthn.b64url("origami-check".toByteArray())}","name":"origami-check","displayName":"Origami check"},
                        "challenge":"${challenge()}","pubKeyCredParams":[{"type":"public-key","alg":-7},{"type":"public-key","alg":-257}],
                        "authenticatorSelection":{"residentKey":"required","userVerification":"preferred"},"attestation":"none"}"""
                    val r = cm.createCredential(activity, CreatePublicKeyCredentialRequest(json, origin = ORIGIN))
                    Log.i("KilnPasskeys", "check create: ${r.data.getString("androidx.credentials.BUNDLE_KEY_REGISTRATION_RESPONSE_JSON")?.take(400)}")
                } else {
                    val json = """{"rpId":"webauthn.io","challenge":"${challenge()}","userVerification":"preferred","allowCredentials":[]}"""
                    val r = cm.getCredential(activity, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(json)), origin = ORIGIN))
                    Log.i("KilnPasskeys", "check get: ${r.credential.data.getString("androidx.credentials.BUNDLE_KEY_AUTHENTICATION_RESPONSE_JSON")?.take(400)}")
                }
            }.onFailure { Log.w("KilnPasskeys", "check $kind failed: ${it::class.simpleName}: ${it.message}") }
        }
    }
}
