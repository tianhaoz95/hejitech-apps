package com.hejitech.kiln.passkeys

import android.app.Activity
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.domerrors.InvalidStateError
import androidx.credentials.exceptions.domerrors.NotAllowedError
import androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException
import androidx.credentials.exceptions.publickeycredential.GetPublicKeyCredentialDomException
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import com.hejitech.kiln.core.passkey.WebAuthn
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.ThemeMode

/**
 * Saving or using an Origami passkey (decision #104): the person confirms which site and account,
 * then unlocks with the screen lock (that is WebAuthn's "user verification"); the key signs.
 */
class PasskeyActivity : ComponentActivity() {
    companion object {
        const val CREATE = "com.hejitech.kiln.passkeys.CREATE"
        const val GET = "com.hejitech.kiln.passkeys.GET"
        private const val TAG = "KilnPasskeys"
    }

    private class Ask(val title: String, val site: String, val account: String, val action: String, val run: (verified: Boolean) -> Unit)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ask = runCatching { if (intent.action == CREATE) create() else get() }
            .getOrElse { Log.w(TAG, "can't handle the request", it); null } ?: return
        setContent {
            KilnTheme(ThemeMode.System) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable { cancel() }, contentAlignment = Alignment.BottomCenter) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(K.bg)
                        .clickable(enabled = false) {}.navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(ask.title, color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text(ask.site, color = K.ember, fontSize = 15.sp)
                        Text(ask.account, color = K.dim, fontSize = 15.sp)
                        Text(if (Passkeys.secure(this@PasskeyActivity)) "Your screen lock confirms it's you." else "This phone has no screen lock, so anyone holding it could use this passkey.",
                            color = K.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                            Button("Cancel", false) { cancel() }
                            Button(ask.action, true) { verify(ask) }
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Button(label: String, primary: Boolean, onClick: () -> Unit) =
        Box(Modifier.clip(RoundedCornerShape(22.dp)).background(if (primary) K.ember else K.panel).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp)) {
            Text(label, color = if (primary) K.bg else K.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }

    /** The page's origin, given only to a caller on the allowlist: Origami's own browser. */
    private fun origin(app: CallingAppInfo): String? = runCatching { app.getOrigin(Passkeys.allowlist(this)) }.getOrNull()

    private fun create(): Ask? {
        val req = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) ?: return fail(CreateCredentialUnknownException("no request"))
        val call = req.callingRequest as? CreatePublicKeyCredentialRequest ?: return fail(CreateCredentialUnknownException("not a passkey"))
        val o = WebAuthn.creation(call.requestJson)
        val origin = origin(req.callingAppInfo) ?: return fail(CreateCredentialUnknownException("Origami's passkeys answer only Origami's browser"))
        if (!WebAuthn.originMatches(origin, o.rpId)) return fail(CreatePublicKeyCredentialDomException(NotAllowedError(), "$origin can't make passkeys for ${o.rpId}"))
        if (!o.supportsEs256) return fail(CreatePublicKeyCredentialDomException(NotAllowedError(), "the site takes no ES256 keys"))
        if (Passkeys.forSite(this, o.rpId).any { it.id in o.exclude }) return fail(CreatePublicKeyCredentialDomException(InvalidStateError(), "a passkey for this account is already here"))
        if (o.userVerification == "required" && !Passkeys.secure(this)) return fail(CreatePublicKeyCredentialDomException(NotAllowedError(), "set a screen lock to save passkeys"))
        return Ask("Save a passkey?", o.rpId, o.userDisplayName?.takeIf { it.isNotBlank() && it != o.userName }?.let { "$it · ${o.userName}" } ?: o.userName, "Save") { verified ->
            val (p, key) = Passkeys.create(this, o.rpId, o.userId, o.userName, o.userDisplayName)
            val clientData = WebAuthn.clientData("webauthn.create", o.challenge, origin)
            val auth = WebAuthn.authData(o.rpId, verified && p.verified, 0, WebAuthn.unb64url(p.id) to key)
            val json = WebAuthn.registrationJson(WebAuthn.unb64url(p.id), clientData, auth, key)
            Log.i(TAG, "saved a passkey for ${o.rpId}")
            finishWith { PendingIntentHandler.setCreateCredentialResponse(it, CreatePublicKeyCredentialResponse(json)) }
        }
    }

    private fun get(): Ask? {
        val req = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) ?: return failGet(GetCredentialUnknownException("no request"))
        val option = req.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>().firstOrNull() ?: return failGet(GetCredentialUnknownException("not a passkey"))
        val r = WebAuthn.request(option.requestJson)
        val origin = origin(req.callingAppInfo) ?: return failGet(GetCredentialUnknownException("Origami's passkeys answer only Origami's browser"))
        if (!WebAuthn.originMatches(origin, r.rpId)) return failGet(GetPublicKeyCredentialDomException(NotAllowedError(), "$origin can't use passkeys for ${r.rpId}"))
        val p = Passkeys.all(this).firstOrNull { it.id == intent.getStringExtra("id") && it.rpId == r.rpId } ?: return failGet(GetCredentialUnknownException("that passkey is gone"))
        return Ask("Sign in with your passkey?", r.rpId, p.userName, "Sign in") { verified ->
            // A browser sends its own client data's hash; sign over that, and give back what we'd have made otherwise.
            val clientData = WebAuthn.clientData("webauthn.get", r.challenge, origin)
            val hash = option.clientDataHash ?: WebAuthn.sha256(clientData)
            val auth = WebAuthn.authData(r.rpId, verified && p.verified, 0)
            val sig = Passkeys.sign(p.id, WebAuthn.signedPart(auth, hash))
            Passkeys.used(this, p.id)
            val json = WebAuthn.assertionJson(WebAuthn.unb64url(p.id), clientData, auth, sig, WebAuthn.unb64url(p.userId))
            Log.i(TAG, "signed in to ${r.rpId}")
            finishWith { PendingIntentHandler.setGetCredentialResponse(it, GetCredentialResponse(PublicKeyCredential(json))) }
        }
    }

    /** The screen lock, when there is one; then the key signs within its 30 s window. */
    private fun verify(ask: Ask) {
        val done: (Boolean) -> Unit = { v ->
            runCatching { ask.run(v) }.onFailure { e ->
                Log.w(TAG, "passkey failed", e)
                if (intent.action == CREATE) fail(CreateCredentialUnknownException(e.message)) else failGet(GetCredentialUnknownException(e.message))
            }
        }
        if (!Passkeys.secure(this)) return done(false)
        val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        BiometricPrompt.Builder(this).setTitle(ask.title).setSubtitle(ask.site).setAllowedAuthenticators(allowed).build()
            .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
                override fun onAuthenticationError(code: Int, msg: CharSequence) { Log.i(TAG, "unlock: $code $msg") }
            })
    }

    private fun finishWith(fill: (Intent) -> Unit) {
        val out = Intent().also(fill); setResult(Activity.RESULT_OK, out); finish()
    }

    private fun cancel() {
        if (intent.action == CREATE) fail(CreateCredentialCancellationException("cancelled")) else failGet(GetCredentialCancellationException("cancelled"))
    }

    private fun fail(e: CreateCredentialException): Ask? {
        Log.i(TAG, "create refused: ${e.message}")
        finishWith { PendingIntentHandler.setCreateCredentialException(it, e) }; return null
    }

    private fun failGet(e: GetCredentialException): Ask? {
        Log.i(TAG, "get refused: ${e.message}")
        finishWith { PendingIntentHandler.setGetCredentialException(it, e) }; return null
    }
}
