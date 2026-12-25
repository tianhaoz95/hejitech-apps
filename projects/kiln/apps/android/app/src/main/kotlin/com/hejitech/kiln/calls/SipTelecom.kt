package com.hejitech.kiln.calls

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Calls Origami holds itself over SIP (decision #93), told to Android's calling system (decision #98)
 * as a self-managed phone account. Android then knows a call is on: a cellular call that comes in
 * meanwhile is handled like a second call, other apps' audio gives way, and the person can end
 * Origami's call from the system's own controls. The same code runs on a Play install and on
 * Origami's image; a device without Android's calling system (some Wi-Fi tablets) just skips it.
 */
class SipTelecom(private val context: Context) {
    private val telecom get() = context.getSystemService(TelecomManager::class.java)
    private val handle = PhoneAccountHandle(ComponentName(context, OrigamiConnectionService::class.java), "origami-sip")

    private val usable: Boolean get() =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM) &&
            context.checkSelfPermission(android.Manifest.permission.MANAGE_OWN_CALLS) == PackageManager.PERMISSION_GRANTED

    private fun register() {
        telecom.registerPhoneAccount(
            PhoneAccount.builder(handle, "Calls by Origami")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .setShortDescription("Origami's internet line")
                .addSupportedUriScheme(PhoneAccount.SCHEME_TEL)
                .build(),
        )
    }

    /**
     * Tells Android a call to [number] is starting and returns its connection, or null when this
     * device has no calling system or Android won't allow one now (the SIP call goes ahead anyway).
     */
    suspend fun start(number: String): SipConnection? {
        if (!usable) return null
        return runCatching {
            register()
            if (!telecom.isOutgoingCallPermitted(handle)) { Log.i(TAG, "Android doesn't allow a call now"); return null }
            val id = java.util.UUID.randomUUID().toString()
            val made = CompletableDeferred<SipConnection?>()
            pending[id] = made
            telecom.placeCall(
                Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
                Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, Bundle().apply { putString(EXTRA_ID, id) })
                },
            )
            withTimeoutOrNull(5_000) { made.await() }.also { pending.remove(id) }
        }.onFailure { Log.w(TAG, "couldn't tell Android about the call", it) }.getOrNull()
    }

    companion object {
        private const val TAG = "KilnTelecom"
        internal const val EXTRA_ID = "com.hejitech.kiln.CALL_ID"
        internal val pending = ConcurrentHashMap<String, CompletableDeferred<SipConnection?>>()
    }
}

/** One SIP call as Android sees it. Origami moves it along; the system can end it. */
class SipConnection : Connection() {
    /** The person ended it from the system's controls, or Android needed the line (an emergency call). */
    @Volatile var onSystemHangUp: () -> Unit = {}

    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        audioModeIsVoip = true
        setDialing()
    }

    fun answered() = setActive()

    fun ended(remote: Boolean, reason: String = "") {
        if (state == STATE_DISCONNECTED) return
        setDisconnected(DisconnectCause(if (remote) DisconnectCause.REMOTE else DisconnectCause.LOCAL, reason))
        destroy()
    }

    override fun onDisconnect() { onSystemHangUp(); ended(remote = false) }
    override fun onAbort() { onSystemHangUp(); ended(remote = false) }
    override fun onReject() { onSystemHangUp(); ended(remote = false) }
}

/** Android's side of Origami's phone account: makes the connection for each call Origami starts. */
class OrigamiConnectionService : ConnectionService() {
    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val c = SipConnection().apply { setAddress(request.address, TelecomManager.PRESENTATION_ALLOWED) }
        idOf(request)?.let { SipTelecom.pending[it]?.complete(c) }
        return c
    }

    override fun onCreateOutgoingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest) {
        Log.i("KilnTelecom", "Android refused the call (another call may be on)")
        idOf(request)?.let { SipTelecom.pending[it]?.complete(null) }
    }

    private fun idOf(r: ConnectionRequest) = r.extras?.getString(SipTelecom.EXTRA_ID)
}
