package com.hejitech.kiln.messages

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.hejitech.kiln.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One text, as the messages screen and the agent see it. */
data class Text(
    val id: Long, val address: String, val body: String, val at: Long, val mine: Boolean, val read: Boolean,
    /** A picture message's pictures (content://mms/part/…), #103. */
    val images: List<Uri> = emptyList(), val mms: Boolean = false, val failed: Boolean = false, val sending: Boolean = false,
) {
    /** Unique across texts and picture messages (their ids overlap). */
    val key get() = (if (mms) "m" else "s") + id
}

/** A conversation: everything with one number, newest last. */
data class Thread(val id: Long, val address: String, val name: String?, val last: Text, val unread: Int)

/**
 * Texts as the default messages app keeps them (decision #98): Android's own SMS store, which Origami
 * writes as the default (received texts, and the ones it sends), so they're where any other app or a
 * backup expects them. Same code on a Play install (once the person picks Origami) and on the image.
 */
object Sms {
    private val _changes = MutableStateFlow(0)
    /** Bumps on every text in or out, for the screen. */
    val changes: StateFlow<Int> = _changes

    fun changed() { _changes.value++ }

    fun threads(context: Context, limit: Int = 200): List<Thread> {
        val latest = LinkedHashMap<Long, Text>()
        val unread = HashMap<Long, Int>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ),
            null, null, "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val t = c.getLong(1)
                val text = Text(c.getLong(0), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), c.getInt(5) != Telephony.Sms.MESSAGE_TYPE_INBOX, c.getInt(6) != 0)
                if (t !in latest) { if (latest.size >= limit) continue; latest[t] = text }
                if (!text.mine && !text.read) unread[t] = (unread[t] ?: 0) + 1
            }
        }
        // Picture messages share the same threads (#103).
        runCatching {
            Mms.latestByThread(context).forEach { (t, m) -> if (latest[t]?.let { it.at < m.at } != false) latest[t] = m }
            Mms.unreadByThread(context).forEach { (t, n) -> unread.merge(t, n, Int::plus) }
        }.onFailure { android.util.Log.w(TAG, "couldn't read picture messages", it) }
        return latest.entries.sortedByDescending { it.value.at }.take(limit)
            .map { (id, last) -> Thread(id, last.address, name(context, last.address), last, unread[id] ?: 0) }
    }

    fun thread(context: Context, address: String, limit: Int = 500): List<Text> {
        val id = Telephony.Threads.getOrCreateThreadId(context, address)
        val out = ArrayList<Text>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ),
            "${Telephony.Sms.THREAD_ID} = ?", arrayOf(id.toString()), "${Telephony.Sms.DATE} DESC LIMIT $limit",
        )?.use { c ->
            while (c.moveToNext()) out += Text(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3), c.getInt(4) != Telephony.Sms.MESSAGE_TYPE_INBOX, c.getInt(5) != 0)
        }
        runCatching { out += Mms.inThread(context, id) }.onFailure { android.util.Log.w(TAG, "couldn't read picture messages", it) }
        return out.sortedBy { it.at }
    }

    fun markRead(context: Context, address: String) {
        val id = Telephony.Threads.getOrCreateThreadId(context, address)
        runCatching {
            context.contentResolver.update(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) },
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0", arrayOf(id.toString()))
        }
        Mms.markRead(context, id)
        context.getSystemService(NotificationManager::class.java).cancel(address.hashCode())
        changed()
    }

    /** Sends a text and, as the default messages app, keeps it in the Sent box. Returns the parts sent. */
    fun send(context: Context, to: String, body: String): Int {
        val sms = context.getSystemService(SmsManager::class.java)
        val parts = sms.divideMessage(body)
        sms.sendMultipartTextMessage(to, null, parts, null, null)
        val default = isDefault(context)
        if (default) runCatching {
            context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, ContentValues().apply {
                put(Telephony.Sms.ADDRESS, to); put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis()); put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1)
            })
        }.onFailure { android.util.Log.w(TAG, "couldn't keep the sent text", it) }.onSuccess { android.util.Log.i(TAG, "kept as $it") }
        else android.util.Log.i(TAG, "not the default messages app (${Telephony.Sms.getDefaultSmsPackage(context)}): Android keeps the sent text")
        changed()
        return parts.size
    }

    /** Keeps a received text (only the default messages app may) and tells the person. */
    fun received(context: Context, from: String, body: String, sentAt: Long, sub: Int) {
        runCatching {
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                put(Telephony.Sms.ADDRESS, from); put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis()); put(Telephony.Sms.DATE_SENT, sentAt)
                put(Telephony.Sms.READ, 0); put(Telephony.Sms.SEEN, 0); put(Telephony.Sms.SUBSCRIPTION_ID, sub)
            })
        }
        changed()
        notify(context, from, body)
    }

    // The role, not Telephony.Sms.getDefaultSmsPackage: that one answers null while Android still checks the
    // holder's app ops (seen on Android 16 right after the role changed).
    fun isDefault(context: Context) = context.getSystemService(android.app.role.RoleManager::class.java)?.isRoleHeld(android.app.role.RoleManager.ROLE_SMS) == true

    fun name(context: Context, number: String): String? = runCatching {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        context.contentResolver.query(
            Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /**
     * A number as people write it where they are ("(555) 123-4567", "+44 20 7946 0958"), for showing only:
     * keep the raw one for sending and matching. Short codes and names (an alphanumeric sender) stay as they are.
     */
    fun pretty(context: Context, number: String): String {
        if (number.isBlank() || number.any { it.isLetter() }) return number
        val country = runCatching {
            context.getSystemService(android.telephony.TelephonyManager::class.java)?.let { it.networkCountryIso.ifBlank { it.simCountryIso } }
        }.getOrNull()?.ifBlank { null }?.uppercase() ?: java.util.Locale.getDefault().country.ifBlank { "US" }
        return android.telephony.PhoneNumberUtils.formatNumber(number, country) ?: number
    }

    /** The contact's name, else the number written out. */
    fun who(context: Context, number: String): String = name(context, number) ?: pretty(context, number)

    private const val TAG = "KilnSms"
    const val CHANNEL = "texts"
    const val EXTRA_ADDRESS = "address"
    const val KEY_REPLY = "reply"

    fun notify(context: Context, from: String, body: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Texts", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, from.hashCode(),
            Intent(context, MessagesActivity::class.java).putExtra(EXTRA_ADDRESS, from).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val reply = PendingIntent.getBroadcast(context, from.hashCode(),
            Intent(context, SmsReplyReceiver::class.java).putExtra(EXTRA_ADDRESS, from),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(from.hashCode(), NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(who(context, from))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(NotificationCompat.Action.Builder(0, "Reply", reply)
                .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Reply").build()).setAllowGeneratedReplies(true).build())
            .build())
    }
}
