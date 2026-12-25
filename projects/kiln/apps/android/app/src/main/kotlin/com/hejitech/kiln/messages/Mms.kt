package com.hejitech.kiln.messages

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.hejitech.kiln.R
import com.hejitech.kiln.core.mms.MmsPdu
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Picture messages (decision #103). Android's MMS service fetches and sends the bytes over the
 * carrier's MMS network (its APN and MMS centre); Origami reads and writes the PDUs
 * (`core/…/mms/MmsPdu`) and keeps the messages in Android's MMS store, beside the texts, where any
 * other app or a backup expects them. Only the default messages app may write that store.
 */
object Mms {
    private const val TAG = "KilnMms"
    private const val AUTHORITY = "com.hejitech.kiln.mms"
    // The MMS service reads and writes our files; it runs in one of these, depending on the build.
    private val SERVICES = listOf("com.android.mms.service", "com.android.phone")
    const val ACTION_DOWNLOADED = "com.hejitech.kiln.MMS_DOWNLOADED"
    const val ACTION_SENT = "com.hejitech.kiln.MMS_SENT"
    const val ACTION_RETRY = "com.hejitech.kiln.MMS_RETRY"
    /** Pictures are scaled down to fit what carriers take (300 KB is the common floor). */
    const val MAX_BYTES = 300 * 1024

    private fun dir(context: Context) = File(context.cacheDir, "mms").apply { mkdirs() }

    private fun share(context: Context, f: File): Uri {
        val uri = FileProvider.getUriForFile(context, AUTHORITY, f)
        SERVICES.forEach { runCatching { context.grantUriPermission(it, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        return uri
    }

    /** Debug builds: `files/debug-mmsc.txt` names a test MMS centre for sends (the emulator's has none). */
    private fun mmsc(context: Context): String? = if (!com.hejitech.kiln.BuildConfig.DEBUG) null
        else File(context.filesDir, "debug-mmsc.txt").takeIf { it.isFile }?.readText()?.trim()?.ifEmpty { null }

    private fun manager(context: Context, sub: Int): SmsManager {
        val m = context.getSystemService(SmsManager::class.java)
        return if (sub >= 0) m.createForSubscriptionId(sub) else m
    }

    // ---- receiving ----

    /** The carrier says a picture message is waiting: fetch it now, as most messages apps do. */
    fun notified(context: Context, pdu: ByteArray, sub: Int) {
        val n = runCatching { MmsPdu.notification(pdu) }.getOrElse { Log.w(TAG, "not a notification we read", it); return }
        Log.i(TAG, "waiting: ${n.transactionId} from ${n.from} at ${n.contentLocation} (${n.size} bytes)")
        download(context, n.transactionId, n.contentLocation, n.from, sub)
    }

    fun download(context: Context, tx: String, location: String, from: String?, sub: Int) {
        val f = File(dir(context), "in-${tx.hashCode().toUInt()}-${System.currentTimeMillis()}.pdu")
        f.createNewFile()
        val done = PendingIntent.getBroadcast(context, f.name.hashCode(),
            Intent(context, MmsResultReceiver::class.java).setAction(ACTION_DOWNLOADED)
                .putExtra("file", f.path).putExtra("tx", tx).putExtra("location", location).putExtra("from", from).putExtra("sub", sub),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { manager(context, sub).downloadMultimediaMessage(context, location, share(context, f), null, done) }
            .onFailure { Log.w(TAG, "couldn't ask for the download", it); failedDownload(context, tx, location, from, sub) }
    }

    fun downloaded(context: Context, intent: Intent, ok: Boolean) {
        val f = File(intent.getStringExtra("file") ?: return)
        val tx = intent.getStringExtra("tx").orEmpty()
        val sub = intent.getIntExtra("sub", -1)
        val bytes = runCatching { f.readBytes() }.getOrNull()
        f.delete()
        if (!ok || bytes == null || bytes.isEmpty()) {
            Log.w(TAG, "download failed ($ok, ${bytes?.size} bytes)")
            failedDownload(context, tx, intent.getStringExtra("location").orEmpty(), intent.getStringExtra("from"), sub)
            return
        }
        val m = runCatching { MmsPdu.message(bytes) }.getOrElse { Log.w(TAG, "couldn't read the message", it); return }
        val from = m.from ?: intent.getStringExtra("from") ?: "Unknown"
        val stored = store(context, m, Telephony.Mms.MESSAGE_BOX_INBOX, from, sub, read = false)
        Log.i(TAG, "received from $from: ${m.parts.size} parts, ${m.images.size} pictures, stored as $stored")
        context.getSystemService(NotificationManager::class.java).cancel(tx.hashCode())
        Sms.changed()
        Sms.notify(context, from, m.text.ifBlank { if (m.images.size == 1) "📷 Picture" else "📷 ${m.images.size} pictures" })
        // Tell the MMS centre it arrived ("retrieved"), as the standard asks.
        if (tx.isNotEmpty()) runCatching {
            val r = File(dir(context), "ack-${System.currentTimeMillis()}.pdu").apply { writeBytes(MmsPdu.notifyResponse(tx)) }
            manager(context, sub).sendMultimediaMessage(context, share(context, r), mmsc(context), null, null)
        }
    }

    private fun failedDownload(context: Context, tx: String, location: String, from: String?, sub: Int) {
        val retry = PendingIntent.getBroadcast(context, tx.hashCode(),
            Intent(context, MmsResultReceiver::class.java).setAction(ACTION_RETRY)
                .putExtra("tx", tx).putExtra("location", location).putExtra("from", from).putExtra("sub", sub),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        channel(context).notify(tx.hashCode(), NotificationCompat.Builder(context, Sms.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Couldn't download a picture message" + (from?.let { " from ${Sms.name(context, it) ?: it}" } ?: ""))
            .setContentText("It needs mobile data. Tap to try again.")
            .setContentIntent(retry).setAutoCancel(true).build())
    }

    private fun channel(context: Context) = context.getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(NotificationChannel(Sms.CHANNEL, "Texts", NotificationManager.IMPORTANCE_HIGH))
    }

    // ---- sending ----

    /** Sends text and pictures to [to]; kept in the outbox until the carrier takes it. */
    fun send(context: Context, to: String, text: String, images: List<Uri>, sub: Int = -1): Long? {
        val parts = buildList {
            if (text.isNotBlank()) add(MmsPdu.Part("text/plain", text.toByteArray(), "text.txt", MmsPdu.UTF8))
            images.forEachIndexed { k, u -> add(MmsPdu.Part("image/jpeg", shrink(context, u), "image$k.jpg")) }
        }
        require(parts.isNotEmpty()) { "nothing to send" }
        val m = MmsPdu.Message(null, listOf(to), parts = parts)
        val id = store(context, m, Telephony.Mms.MESSAGE_BOX_OUTBOX, to, sub, read = true)
        val f = File(dir(context), "out-${System.currentTimeMillis()}.pdu").apply { writeBytes(MmsPdu.sendRequest(listOf(to), parts)) }
        val sent = PendingIntent.getBroadcast(context, f.name.hashCode(),
            Intent(context, MmsResultReceiver::class.java).setAction(ACTION_SENT).putExtra("file", f.path).putExtra("id", id ?: -1L),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager(context, sub).sendMultimediaMessage(context, share(context, f), mmsc(context), null, sent)
        Sms.changed()
        return id
    }

    fun sent(context: Context, intent: Intent, ok: Boolean) {
        intent.getStringExtra("file")?.let { File(it).delete() }
        val id = intent.getLongExtra("id", -1)
        if (id >= 0) runCatching {
            context.contentResolver.update(Uri.parse("content://mms/$id"),
                ContentValues().apply { put(Telephony.Mms.MESSAGE_BOX, if (ok) Telephony.Mms.MESSAGE_BOX_SENT else Telephony.Mms.MESSAGE_BOX_FAILED) }, null, null)
        }
        Log.i(TAG, "sent $id: $ok")
        if (!ok) channel(context).notify(("sent$id").hashCode(), NotificationCompat.Builder(context, Sms.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle("A picture message didn't send")
            .setContentText("It needs mobile data. Open the conversation to try again.").setAutoCancel(true).build())
        Sms.changed()
    }

    /** A picture as a JPEG small enough for carriers: scaled down, then compressed until it fits. */
    fun shrink(context: Context, uri: Uri): ByteArray {
        var bm = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val long = maxOf(info.size.width, info.size.height)
            if (long > 1600) d.setTargetSampleSize((long + 1599) / 1600)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        var quality = 85
        while (true) {
            val out = ByteArrayOutputStream()
            bm.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= MAX_BYTES) return out.toByteArray()
            if (quality > 45) quality -= 15
            else bm = Bitmap.createScaledBitmap(bm, bm.width * 3 / 4, bm.height * 3 / 4, true)
        }
    }

    // ---- the store ----

    /** Writes a message into Android's MMS store (message, parts, addresses). Returns its id. */
    fun store(context: Context, m: MmsPdu.Message, box: Int, other: String, sub: Int, read: Boolean): Long? = runCatching {
        val cr = context.contentResolver
        val incoming = box == Telephony.Mms.MESSAGE_BOX_INBOX
        val everyone = (listOf(other) + m.to + m.cc).map(MmsPdu::address).filter { it.isNotBlank() && it != "insert-address-token" }.distinct()
        val thread = Telephony.Threads.getOrCreateThreadId(context, if (incoming) setOf(other) else m.to.toSet())
        val now = System.currentTimeMillis() / 1000
        val uri = cr.insert(Telephony.Mms.CONTENT_URI, ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, thread); put(Telephony.Mms.MESSAGE_BOX, box)
            put(Telephony.Mms.DATE, now); put(Telephony.Mms.DATE_SENT, m.dateSeconds ?: now)
            put(Telephony.Mms.READ, if (read) 1 else 0); put(Telephony.Mms.SEEN, if (read) 1 else 0)
            put(Telephony.Mms.MESSAGE_TYPE, if (incoming) MmsPdu.RETRIEVE_CONF else MmsPdu.SEND_REQ)
            put(Telephony.Mms.MMS_VERSION, 0x12); put(Telephony.Mms.CONTENT_TYPE, m.contentType)
            put(Telephony.Mms.MESSAGE_CLASS, "personal"); put(Telephony.Mms.PRIORITY, 0x81)
            m.messageId?.let { put(Telephony.Mms.MESSAGE_ID, it) }
            m.transactionId?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            m.subject?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, MmsPdu.UTF8) }
            if (sub >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, sub)
        }) ?: return null
        val id = uri.lastPathSegment!!.toLong()
        m.parts.forEachIndexed { k, p ->
            val pu = cr.insert(Uri.parse("content://mms/$id/part"), ContentValues().apply {
                put(Telephony.Mms.Part.MSG_ID, id); put(Telephony.Mms.Part.SEQ, k)
                put(Telephony.Mms.Part.CONTENT_TYPE, p.contentType)
                p.name?.let { put(Telephony.Mms.Part.NAME, it); put(Telephony.Mms.Part.CONTENT_LOCATION, it) }
                put(Telephony.Mms.Part.CONTENT_ID, p.contentId ?: "<p$k>")
                if (p.isText || p.isSmil) { put(Telephony.Mms.Part.CHARSET, p.charset ?: MmsPdu.UTF8); put(Telephony.Mms.Part.TEXT, p.text()) }
            })
            if (pu != null && !p.isText && !p.isSmil) cr.openOutputStream(pu)?.use { it.write(p.data) }
        }
        // Addresses: who sent it (137) and who it went to (151).
        val from = if (incoming) MmsPdu.address(other) else "insert-address-token"
        fun addr(a: String, type: Int) = cr.insert(Uri.parse("content://mms/$id/addr"), ContentValues().apply {
            put(Telephony.Mms.Addr.MSG_ID, id); put(Telephony.Mms.Addr.ADDRESS, a); put(Telephony.Mms.Addr.TYPE, type); put(Telephony.Mms.Addr.CHARSET, MmsPdu.UTF8)
        })
        addr(from, 137)
        (if (incoming) m.to.ifEmpty { emptyList() } else everyone).forEach { addr(MmsPdu.address(it), 151) }
        id
    }.onFailure { Log.w(TAG, "couldn't keep the message", it) }.getOrNull()

    /** The picture messages in a conversation, as texts with pictures. */
    fun inThread(context: Context, thread: Long, limit: Int = 200): List<Text> {
        val out = ArrayList<Text>()
        context.contentResolver.query(Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.READ),
            "${Telephony.Mms.THREAD_ID} = ?", arrayOf(thread.toString()), "${Telephony.Mms.DATE} DESC LIMIT $limit",
        )?.use { c -> while (c.moveToNext()) out += text(context, c.getLong(0), c.getLong(1) * 1000, c.getInt(2), c.getInt(3) != 0) }
        return out
    }

    fun text(context: Context, id: Long, at: Long, box: Int, read: Boolean): Text {
        val words = StringBuilder(); val pictures = ArrayList<Uri>()
        context.contentResolver.query(Uri.parse("content://mms/$id/part"),
            arrayOf(Telephony.Mms.Part._ID, Telephony.Mms.Part.CONTENT_TYPE, Telephony.Mms.Part.TEXT), null, null, Telephony.Mms.Part.SEQ,
        )?.use { c ->
            while (c.moveToNext()) {
                val ct = c.getString(1).orEmpty()
                when {
                    ct.startsWith("text/plain") -> { if (words.isNotEmpty()) words.append('\n'); words.append(c.getString(2).orEmpty()) }
                    ct.startsWith("image/") -> pictures += Uri.parse("content://mms/part/${c.getLong(0)}")
                }
            }
        }
        val mine = box != Telephony.Mms.MESSAGE_BOX_INBOX
        val address = addressOf(context, id, if (mine) 151 else 137)
        return Text(id, address, words.toString(), at, mine, read, pictures, mms = true,
            failed = box == Telephony.Mms.MESSAGE_BOX_FAILED, sending = box == Telephony.Mms.MESSAGE_BOX_OUTBOX)
    }

    private fun addressOf(context: Context, id: Long, type: Int): String =
        context.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf(Telephony.Mms.Addr.ADDRESS),
            "${Telephony.Mms.Addr.TYPE} = ?", arrayOf(type.toString()), null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }.orEmpty()

    /** Each thread's newest picture message. */
    fun latestByThread(context: Context): Map<Long, Text> {
        val out = HashMap<Long, Text>()
        context.contentResolver.query(Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.READ),
            null, null, "${Telephony.Mms.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext()) { val t = c.getLong(1); if (t !in out) out[t] = text(context, c.getLong(0), c.getLong(2) * 1000, c.getInt(3), c.getInt(4) != 0) }
        }
        return out
    }

    fun unreadByThread(context: Context): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        context.contentResolver.query(Telephony.Mms.Inbox.CONTENT_URI, arrayOf(Telephony.Mms.THREAD_ID), "${Telephony.Mms.READ} = 0", null, null)
            ?.use { c -> while (c.moveToNext()) out.merge(c.getLong(0), 1, Int::plus) }
        return out
    }

    fun markRead(context: Context, thread: Long) {
        runCatching {
            context.contentResolver.update(Telephony.Mms.Inbox.CONTENT_URI, ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) },
                "${Telephony.Mms.THREAD_ID} = ? AND ${Telephony.Mms.READ} = 0", arrayOf(thread.toString()))
        }
    }
}

/** What Android's MMS service says about a download or a send. */
class MmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ok = resultCode == Activity.RESULT_OK
        if (!ok) android.util.Log.w("KilnMms", "${intent.action}: result $resultCode, http ${intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0)}")
        val pending = goAsync()
        java.lang.Thread {
            try {
                when (intent.action) {
                    Mms.ACTION_DOWNLOADED -> Mms.downloaded(context, intent, ok)
                    Mms.ACTION_SENT -> Mms.sent(context, intent, ok)
                    Mms.ACTION_RETRY -> Mms.download(context, intent.getStringExtra("tx").orEmpty(), intent.getStringExtra("location") ?: return@Thread,
                        intent.getStringExtra("from"), intent.getIntExtra("sub", -1))
                }
            } finally { pending.finish() }
        }.start()
    }
}
