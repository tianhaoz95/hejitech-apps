package com.hejitech.kiln.phone

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.hejitech.kiln.R
import com.hejitech.kiln.messages.Sms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The calls Android's calling system has now, for Origami's in-call screens (decision #98). Filled by
 * [OrigamiInCallService], which Android binds while Origami is the default phone app: on a Play
 * install once the person picks it, on Origami's image from the first boot.
 */
object PhoneCalls {
    @Volatile internal var service: OrigamiInCallService? = null
    private val _calls = MutableStateFlow<List<Call>>(emptyList())
    val calls: StateFlow<List<Call>> = _calls
    private val _changes = MutableStateFlow(0)
    /** Bumps on any call's state change (Call objects themselves don't change identity). */
    val changes: StateFlow<Int> = _changes
    private val _audio = MutableStateFlow<CallAudioState?>(null)
    val audio: StateFlow<CallAudioState?> = _audio

    internal fun set(list: List<Call>) { _calls.value = list; _changes.value++ }
    internal fun changed() { _changes.value++ }
    internal fun audio(a: CallAudioState?) { _audio.value = a }

    fun number(c: Call): String = c.details.handle?.schemeSpecificPart.orEmpty()
    @Suppress("DEPRECATION") fun state(c: Call): Int = c.state

    fun mute(on: Boolean) = service?.setMuted(on)
    fun speaker(on: Boolean) = service?.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)

    fun answer(c: Call) = c.answer(VideoProfile.STATE_AUDIO_ONLY)
    fun decline(c: Call) = c.reject(false, null)
    fun end(c: Call) = if (state(c) == Call.STATE_RINGING) decline(c) else c.disconnect()

    /** The call the screens are about: ringing first, then the live one. */
    fun current(): Call? = calls.value.let { l ->
        l.firstOrNull { state(it) == Call.STATE_RINGING } ?: l.firstOrNull { state(it) != Call.STATE_DISCONNECTED }
    }
}

class OrigamiInCallService : InCallService() {
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) { PhoneCalls.changed(); notice() }
        override fun onDetailsChanged(call: Call, details: Call.Details) { PhoneCalls.changed() }
    }

    override fun onCreate() { super.onCreate(); PhoneCalls.service = this }

    override fun onDestroy() { if (PhoneCalls.service === this) PhoneCalls.service = null; super.onDestroy() }

    override fun onCallAdded(call: Call) {
        call.registerCallback(callback)
        PhoneCalls.set(calls.toList())
        notice()
        // A call the person placed shows its screen at once; a ringing one comes up full screen
        // through its notification (Android decides whether it may take over the screen).
        if (PhoneCalls.state(call) != Call.STATE_RINGING) startActivity(InCallActivity.intent(this))
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        PhoneCalls.set(calls.toList())
        notice()
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) { PhoneCalls.audio(audioState) }

    /** The call's notification: incoming (answer / decline) or ongoing (hang up); none when no call is left. */
    private fun notice() {
        val nm = getSystemService(NotificationManager::class.java)
        val c = PhoneCalls.current()
        if (c == null) { nm.cancel(NOTICE); return }
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
        val number = PhoneCalls.number(c)
        val who = Person.Builder().setName(if (number.isBlank()) "Unknown caller" else Sms.who(this, number)).setImportant(true).build()
        val screen = PendingIntent.getActivity(this, 0, InCallActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(what: String) = PendingIntent.getBroadcast(this, what.hashCode(), Intent(this, CallActionReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)
        val style = if (PhoneCalls.state(c) == Call.STATE_RINGING) NotificationCompat.CallStyle.forIncomingCall(who, act(DECLINE), act(ANSWER))
            else NotificationCompat.CallStyle.forOngoingCall(who, act(HANG_UP))
        nm.notify(NOTICE, NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .build())
    }

    companion object {
        const val CHANNEL = "calls"
        const val NOTICE = 0x43414c4c
        const val ANSWER = "com.hejitech.kiln.ANSWER"
        const val DECLINE = "com.hejitech.kiln.DECLINE"
        const val HANG_UP = "com.hejitech.kiln.HANG_UP"
    }
}

/** Answer, Decline and Hang up on the call's notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = PhoneCalls.current() ?: return
        when (intent.action) {
            OrigamiInCallService.ANSWER -> { PhoneCalls.answer(c); context.startActivity(InCallActivity.intent(context)) }
            OrigamiInCallService.DECLINE -> PhoneCalls.decline(c)
            OrigamiInCallService.HANG_UP -> PhoneCalls.end(c)
        }
    }
}
