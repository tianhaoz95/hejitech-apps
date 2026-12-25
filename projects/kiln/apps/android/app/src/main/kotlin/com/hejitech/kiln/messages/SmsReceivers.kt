package com.hejitech.kiln.messages

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import android.telephony.TelephonyManager
import androidx.core.app.RemoteInput

/** A text arrived; as the default messages app Origami alone gets it, and keeps it (decision #98). */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // Long texts come in parts, one sender each time.
        parts.groupBy { it.displayOriginatingAddress.orEmpty() }.forEach { (from, ps) ->
            Sms.received(context, from, ps.joinToString("") { it.displayMessageBody.orEmpty() }, ps.first().timestampMillis,
                intent.getIntExtra("subscription", -1))
        }
    }
}

/** A picture message (MMS) is waiting: Origami fetches it (decision #103). */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pdu = intent.getByteArrayExtra("data") ?: return
        Mms.notified(context, pdu, intent.getIntExtra("subscription", -1))
    }
}

/** "Reply" on a text's notification. */
class SmsReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val to = intent.getStringExtra(Sms.EXTRA_ADDRESS) ?: return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Sms.KEY_REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        runCatching { Sms.send(context, to, text) }
        Sms.markRead(context, to)
    }
}

/** "Reply with a text" on an incoming call: Android asks the default messages app to send it. */
class RespondViaMessageService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            val to = intent.data?.schemeSpecificPart?.substringBefore('?')
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!to.isNullOrBlank() && !text.isNullOrBlank()) runCatching { Sms.send(this, to, text) }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
