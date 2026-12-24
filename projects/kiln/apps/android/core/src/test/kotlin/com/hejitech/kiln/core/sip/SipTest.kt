package com.hejitech.kiln.core.sip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class SipTest {
    @Test fun parsesResponsesWithCompactHeadersAndBody() {
        val text = "SIP/2.0 200 OK\r\nv: SIP/2.0/UDP 10.0.0.2:5060;branch=z9hG4bKabc\r\nf: <sip:a@x>;tag=1\r\n" +
            "t: <sip:b@x>;tag=2\r\ni: id@o\r\nCSeq: 7 INVITE\r\nl: 4\r\n\r\nv=0\r\nextra"
        val m = SipMessage.parse(text)!!
        assertTrue(m.isResponse); assertEquals(200, m.status); assertEquals("INVITE", m.cseqMethod); assertEquals(7, m.cseq)
        assertEquals("id@o", m.header("call-id")); assertEquals("2", SipMessage.param(m.header("To")!!, "tag"))
        assertEquals("v=0\r", m.body.take(4))
    }

    @Test fun roundTripsARequest() {
        val m = SipMessage("BYE sip:b@x SIP/2.0").add("Via", "SIP/2.0/UDP h;branch=z9hG4bK1").add("CSeq", "2 BYE")
        m.body = "hi"
        val back = SipMessage.parse(m.toString())!!
        assertEquals("BYE", back.method); assertEquals("2", back.header("Content-Length")); assertEquals("hi", back.body)
    }

    @Test fun digestMatchesRfc2617Example() {
        // RFC 2617 §3.5's worked example.
        val challenge = "Digest realm=\"testrealm@host.com\", qop=\"auth,auth-int\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", opaque=\"5ccc069c403ebaf9f0171e9517f40e41\""
        val a = SipDigest.answer(challenge, "GET", "/dir/index.html", "Mufasa", "Circle Of Life", "0a4f113b")
        assertTrue(a, a.contains("response=\"6629fae49393a05397450978507c4ef1\""))
        assertTrue(a.contains("qop=auth, nc=00000001")); assertTrue(a.contains("opaque=\"5ccc069c403ebaf9f0171e9517f40e41\""))
    }

    @Test fun readsTheAnswersAudio() {
        val sdp = "v=0\r\no=- 1 1 IN IP4 1.2.3.4\r\ns=-\r\nc=IN IP4 1.2.3.4\r\nt=0 0\r\nm=audio 40000 RTP/AVP 8 101\r\nc=IN IP4 5.6.7.8\r\na=rtpmap:8 PCMA/8000\r\na=rtpmap:101 telephone-event/8000\r\n"
        val m = Sdp.answer(sdp)!!
        assertEquals(Sdp.Media("5.6.7.8", 40000, Sdp.PCMA, 101), m)
        assertNotNull(Sdp.answer(Sdp.offer("10.0.0.2", 20000, 1)))
    }

    @Test fun rtpRoundTrips() {
        val p = Rtp.Packet(0, true, 65535, 0xfffffff0L, 0x12345678L, ByteArray(160) { it.toByte() })
        val back = Rtp.parse(Rtp.build(p))!!
        assertEquals(p.copy(payload = back.payload), back); assertTrue(p.payload.contentEquals(back.payload))
        assertTrue(Rtp.dtmfPayload('#', true, 800).contentEquals(byteArrayOf(11, 0x8a.toByte(), 3, 0x20)))
    }

    @Test fun g711KeepsSpeechClose() {
        for (codec in listOf(Sdp.PCMU, Sdp.PCMA)) {
            val x = FloatArray(800) { (0.5 * sin(it * 0.07)).toFloat() }
            val y = G711.decode(codec, G711.encode(codec, x))
            val err = x.indices.maxOf { abs(x[it] - y[it]) }
            assertTrue("codec $codec error $err", err < 0.02f)
        }
        assertEquals(0f, G711.unulaw(G711.ulaw(0f)), 0.001f)
        // The known µ-law codes for silence and full scale.
        assertEquals(0xff.toByte(), G711.ulaw(0f)); assertEquals(0x80.toByte(), G711.ulaw(1f))
    }

    @Test fun resamplesBothWays() {
        val x = FloatArray(320) { (sin(it * 0.05)).toFloat() }
        val d = G711.resample(x, 16_000, 8_000); assertEquals(160, d.size)
        val u = G711.resample(d, 8_000, 16_000); assertEquals(320, u.size)
        assertTrue((10 until 300).maxOf { abs(u[it] - x[it]) } < 0.05f)
    }
}
