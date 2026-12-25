package com.hejitech.kiln.passkeys

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import android.util.Log
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.hejitech.kiln.core.passkey.WebAuthn
import java.time.Instant

/**
 * Origami as a passkey provider (decision #104). It answers Origami's own browser: Credential
 * Manager hands over the page's origin because Origami is on the allowlist this service builds
 * from its own certificate. Other apps get nothing from it yet (that needs their Digital Asset Links).
 */
class OrigamiPasskeys : CredentialProviderService() {
    private val tag = "KilnPasskeys"

    private fun ours(app: CallingAppInfo?) = app != null && app.packageName == packageName

    override fun onBeginCreateCredentialRequest(request: BeginCreateCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>) {
        runCatching {
            if (request !is BeginCreatePublicKeyCredentialRequest || !ours(request.callingAppInfo)) return callback.onResult(BeginCreateCredentialResponse(emptyList()))
            val pi = PendingIntent.getActivity(this, 1, Intent(this, PasskeyActivity::class.java).setAction(PasskeyActivity.CREATE),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = Passkeys.all(this).size
            callback.onResult(BeginCreateCredentialResponse(listOf(
                CreateEntry.Builder("Origami", pi).setDescription(if (Passkeys.secure(this)) "Saved on this phone, unlocked by your screen lock" else "Saved on this phone")
                    .setPublicKeyCredentialCount(n).build())))
        }.onFailure { Log.w(tag, "create", it); callback.onError(CreateCredentialUnknownException(it.message)) }
    }

    override fun onBeginGetCredentialRequest(request: BeginGetCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>) {
        runCatching {
            if (!ours(request.callingAppInfo)) return callback.onResult(BeginGetCredentialResponse())
            val entries = request.beginGetCredentialOptions.filterIsInstance<BeginGetPublicKeyCredentialOption>().flatMap { option ->
                val r = WebAuthn.request(option.requestJson)
                Passkeys.forSite(this, r.rpId, r.allow).mapIndexed { k, p ->
                    val pi = PendingIntent.getActivity(this, ("get" + p.id).hashCode(),
                        Intent(this, PasskeyActivity::class.java).setAction(PasskeyActivity.GET).putExtra("id", p.id),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    PublicKeyCredentialEntry.Builder(this, p.userName, pi, option)
                        .setDisplayName(p.displayName?.takeIf { it != p.userName })
                        .setLastUsedTime((p.lastUsed ?: p.created).let(Instant::ofEpochMilli))
                        .setAutoSelectAllowed(k == 0 && r.allow.size == 1)
                        .build()
                }
            }
            Log.i(tag, "sign-in: ${entries.size} passkeys")
            callback.onResult(BeginGetCredentialResponse(credentialEntries = entries))
        }.onFailure { Log.w(tag, "get", it); callback.onError(GetCredentialUnknownException(it.message)) }
    }

    override fun onClearCredentialStateRequest(request: ProviderClearCredentialStateRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>) = callback.onResult(null)
}
