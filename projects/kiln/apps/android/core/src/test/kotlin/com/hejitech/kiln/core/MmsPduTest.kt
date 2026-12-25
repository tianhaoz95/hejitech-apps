package com.hejitech.kiln.core

import com.hejitech.kiln.core.mms.MmsPdu
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MmsPduTest {
    private fun bytes(vararg parts: Any): ByteArray = ByteArrayOutputStream().apply {
        for (p in parts) when (p) {
            is Int -> write(p)
            is String -> { write(p.toByteArray()); write(0) }
            is ByteArray -> write(p)
        }
    }.toByteArray()

    /** A notification laid out byte by byte as carriers send it (OMA-TS-MMS_ENC §6.2). */
    @Test fun readsACarrierNotification() {
        val pdu = bytes(
            0x8C, 0x82,                                   // X-Mms-Message-Type: m-notification-ind
            0x98, "TX12ab",                               // X-Mms-Transaction-ID
            0x8D, 0x92,                                   // X-Mms-MMS-Version: 1.2
            0x89, 0x18, 0x80, "+15551234567/TYPE=PLMN",   // From: length 24, address-present
            0x96, 0x0C, 0xEA, "Photo 📷".toByteArray(), 0x00, // Subject: length 12, utf-8 (one 4-byte emoji)
            0x8A, 0x80,                                   // X-Mms-Message-Class: personal
            0x8E, 0x03, 0x01, 0x86, 0xA0,                 // X-Mms-Message-Size: 100000
            0x88, 0x05, 0x81, 0x03, 0x09, 0x3A, 0x80,     // X-Mms-Expiry: relative, 604800 s
            0x83, "http://mmsc.example.net/abc?id=1",     // X-Mms-Content-Location
        )
        val n = MmsPdu.notification(pdu)
        assertEquals("TX12ab", n.transactionId)
        assertEquals("http://mmsc.example.net/abc?id=1", n.contentLocation)
        assertEquals("+15551234567", n.from)
        assertEquals("Photo 📷", n.subject)
        assertEquals(100000L, n.size)
        assertEquals(-604800L, n.expirySeconds)
    }

    /** A downloaded message the way phones send them: multipart/related with a SMIL layout. */
    @Test fun readsARelatedMessageWithSmilTextAndPhoto() {
        val smil = "<smil><body><par><img src=\"p.jpg\"/><text src=\"t.txt\"/></par></body></smil>".toByteArray()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val text = "On my way 🙂".toByteArray()
        fun part(head: ByteArray, data: ByteArray) = bytes(head.size, data.size, head, data)
        val smilHead = bytes(0x1B, "application/smil", 0x85, "smil.xml", 0xC0, 0x22, "<smil>")
        val jpegHead = bytes(0x9E, 0x8E, "p.jpg")                          // short form: image/jpeg
        val textHead = bytes(0x0A, 0x83, 0x81, 0xEA, 0x85, "t.txt", 0x8E, "t.txt") // general form: text/plain; charset=utf-8; name
        val pdu = bytes(
            0x8C, 0x84,                                    // m-retrieve-conf
            0x8B, "msg-1",                                 // Message-ID
            0x8D, 0x92,
            0x85, 0x04, 0x67, 0x6D, 0x4E, 0x00,            // Date
            0x89, 0x0E, 0x80, "+15550001111",              // From
            0x97, "+15552223333/TYPE=PLMN",                // To
            "X-Carrier", "ignored",                        // an application header
            0x84, 0x1B, 0xB3, 0x89, "application/smil", 0x8A, "<smil>", // Content-Type: related; type; start
            3, part(smilHead, smil), part(jpegHead, jpeg), part(textHead, text),
        )
        val m = MmsPdu.message(pdu)
        assertEquals("+15550001111", m.from)
        assertEquals(listOf("+15552223333"), m.to)
        assertEquals("msg-1", m.messageId)
        assertEquals(MmsPdu.RELATED, m.contentType)
        assertEquals(listOf("application/smil", "image/jpeg", "text/plain"), m.parts.map { it.contentType })
        assertEquals("On my way 🙂", m.text)
        assertArrayEquals(jpeg, m.images.single().data)
        assertEquals("p.jpg", m.images.single().name)
        assertEquals("<smil>", m.parts[0].contentId)
    }

    @Test fun aSendRequestReadsBackTheSame() {
        val photo = ByteArray(5000) { (it % 251).toByte() }
        val parts = listOf(MmsPdu.Part("text/plain", "Here it is — the café".toByteArray(), charset = MmsPdu.UTF8), MmsPdu.Part("image/jpeg", photo, "photo.jpg"))
        val pdu = MmsPdu.sendRequest(listOf("+15557654321", "+15559876543"), parts, subject = "Trip")
        assertEquals(MmsPdu.SEND_REQ, MmsPdu.type(pdu))
        val m = MmsPdu.message(pdu)
        assertEquals(listOf("+15557654321", "+15559876543"), m.to)
        assertEquals(null, m.from) // insert-address-token: the network fills it in
        assertEquals("Trip", m.subject)
        assertEquals("Here it is — the café", m.text)
        assertArrayEquals(photo, m.images.single().data)
    }

    @Test fun aRetrieveConfirmationAndNotificationRoundTrip() {
        val n = MmsPdu.notification(MmsPdu.notificationIndication("T9", "http://10.0.2.2:8099/m/1", "+15550001111", 1234))
        assertEquals("http://10.0.2.2:8099/m/1", n.contentLocation)
        val m = MmsPdu.message(MmsPdu.retrieveConfirmation("+15550001111", listOf("+15552223333"), listOf(MmsPdu.Part("text/plain", "hi".toByteArray(), charset = MmsPdu.UTF8))))
        assertEquals("+15550001111", m.from)
        assertEquals("hi", m.text)
    }

    @Test fun notifyResponseIsTheSpecBytes() {
        assertArrayEquals(bytes(0x8C, 0x83, 0x98, "T9", 0x8D, 0x92, 0x95, 0x81), MmsPdu.notifyResponse("T9"))
    }

    @Test fun longPartsUseMultiByteLengths() {
        val big = ByteArray(300_000) { 7 }
        val m = MmsPdu.message(MmsPdu.sendRequest(listOf("+1"), listOf(MmsPdu.Part("image/png", big, "a.png"))))
        assertTrue(m.images.single().data.size == 300_000)
    }
}
