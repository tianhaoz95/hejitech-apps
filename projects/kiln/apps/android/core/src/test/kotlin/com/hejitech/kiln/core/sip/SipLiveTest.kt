package com.hejitech.kiln.core.sip

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Collections
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real calls against a test PBX (decision #93): `SIP_TEST_SERVER=<host> ./gradlew :core:test`.
 * The PBX is Asterisk with an `origami` account: 600 says hello then echoes, 601 plays "hello world" only
 * after reading the keys 1234, 602 rings then is busy (scripts/sip-test-pbx/run.sh). Skipped without the variable.
 */
class SipLiveTest {
    private val host = System.getenv("SIP_TEST_SERVER")
    private fun account() = SipAccount(server = host!!, user = "origami", password = System.getenv("SIP_TEST_PASSWORD") ?: "test-only-pass")

    private fun rms(x: List<Float>) = if (x.isEmpty()) 0.0 else sqrt(x.sumOf { (it * it).toDouble() } / x.size)

    /** How much of [x] (16 kHz) is at [hz] (Goertzel), relative to its whole energy. */
    private fun share(x: List<Float>, hz: Double): Double {
        val w = 2 * PI * hz / 16_000; val c = 2 * cos(w)
        var s1 = 0.0; var s2 = 0.0
        for (v in x) { val s = v + c * s1 - s2; s2 = s1; s1 = s }
        val power = s1 * s1 + s2 * s2 - c * s1 * s2
        val total = x.sumOf { (it * it).toDouble() } * x.size / 2
        return if (total == 0.0) 0.0 else power / total
    }

    @Test fun echoCallHearsAndSpeaks() = runBlocking {
        assumeTrue(host != null)
        val heard = Collections.synchronizedList(mutableListOf<Float>())
        val call = SipCall(account()) { println("sip $it") }
        call.onAudio = { f -> heard.addAll(f.toList()) }
        assertEquals(CallState.Answered, call.dial("600", 15_000))
        delay(3_000) // "hello world"
        val greeting = synchronized(heard) { heard.toList() }
        println("greeting rms ${rms(greeting)}")
        assertTrue("heard the greeting", rms(greeting) > 0.01)
        delay(1_500)
        heard.clear()
        call.say(FloatArray(16_000 * 2) { (0.4 * sin(2 * PI * 700 * it / 16_000)).toFloat() })
        delay(2_800)
        val echo = synchronized(heard) { heard.toList() }
        println("echo rms ${rms(echo)} share@700 ${share(echo, 700.0)} share@1100 ${share(echo, 1100.0)}")
        assertTrue("the echo is our tone", share(echo, 700.0) > 0.3 && share(echo, 1100.0) < 0.05)
        call.hangUp()
        assertTrue(call.state.value is CallState.Ended)
    }

    @Test fun keypadTonesReachThePbx() = runBlocking {
        assumeTrue(host != null)
        val call = SipCall(account()) { println("sip $it") }
        assertEquals(CallState.Answered, call.dial("601", 15_000))
        delay(1_500)
        val heard = Collections.synchronizedList(mutableListOf<Float>())
        call.onAudio = { f -> heard.addAll(f.toList()) }
        call.keys("1234")
        delay(1_500)
        heard.clear()
        val end = withTimeout(20_000) { call.state.first { it is CallState.Ended } }
        assertEquals(CallState.Ended("they hung up"), end)
        // The PBX plays "hello world" only when it read 1234.
        println("after the keys rms ${rms(heard.toList())}")
        assertTrue("the PBX read 1234", rms(synchronized(heard) { heard.toList() }) > 0.01)
    }

    @Test fun busyLineEnds() = runBlocking {
        assumeTrue(host != null)
        val call = SipCall(account()) { println("sip $it") }
        val r = call.dial("602", 15_000)
        assertEquals(CallState.Ended("busy"), r)
    }
}
