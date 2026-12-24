package com.hejitech.kiln.core.sip

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.random.Random

/** A SIP account at a calling provider (or a test PBX): where to send calls and how to sign in. */
data class SipAccount(
    val server: String,
    val port: Int = 5060,
    val user: String,
    val password: String,
    /** The domain in SIP addresses, when it isn't the server's name. */
    val domain: String = server,
    /** The name to sign in with, when it isn't [user]. */
    val authUser: String = user,
    val displayName: String = "",
)

sealed interface CallState {
    data object Idle : CallState
    data object Dialing : CallState
    data object Ringing : CallState
    data object Answered : CallState
    data class Ended(val reason: String) : CallState
}

/**
 * One outgoing phone call over SIP on UDP, with its audio as RTP (decision #93). Origami's own:
 * a phone line where it hears and speaks itself, which a cellular call allows only on some phones.
 *
 * - [dial] sends the INVITE, answers the provider's sign-in challenge (401/407), follows ringing and
 *   early media (183) and returns once the call is answered or has failed.
 * - Audio: [onAudio] gets what the other side says as 16 kHz floats in 20 ms frames; [say] queues
 *   16 kHz speech to send (silence is sent otherwise, which keeps the provider's media path open);
 *   [keys] sends keypad tones (RFC 4733) for phone menus.
 * - [hangUp] sends BYE (or CANCEL while it rings); a BYE from the other side ends it too.
 *
 * NAT: Via carries `rport` and the provider's symmetric RTP finds the way back to the port we send
 * from; nothing here does STUN or ICE.
 */
class SipCall(private val account: SipAccount, private val log: (String) -> Unit = {}) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<CallState>(CallState.Idle)
    val state: StateFlow<CallState> = _state

    @Volatile var onAudio: (FloatArray) -> Unit = {}
    private val outgoing = ConcurrentLinkedQueue<FloatArray>()
    private val keyQueue = ConcurrentLinkedQueue<Char>()

    private lateinit var sip: DatagramSocket
    private lateinit var rtp: DatagramSocket
    private lateinit var server: InetSocketAddress
    private lateinit var localIp: String

    private val callId = "${hex(16)}@origami"
    private val fromTag = hex(8)
    private var toTag: String? = null
    private var cseq = Random.nextInt(1, 10_000)
    private var inviteCseq = 0
    private var inviteBranch = ""
    private var requestUri = ""
    private var remoteTarget = ""
    private var routes = listOf<String>()
    private var lastInvite: SipMessage? = null
    private var authTries = 0
    @Volatile private var media: Sdp.Media? = null
    @Volatile private var mediaTo: InetSocketAddress? = null
    private var mediaJob: Job? = null
    private val ssrc = Random.nextLong(0, 0xffffffffL)

    /** Seconds of speech still waiting to be sent. */
    val speaking: Double get() = outgoing.sumOf { it.size } / 16_000.0

    suspend fun dial(number: String, ringFor: Long = 60_000): CallState {
        check(_state.value == CallState.Idle) { "a call can be dialled once" }
        _state.value = CallState.Dialing
        val addr = InetAddress.getByName(account.server)
        server = InetSocketAddress(addr, account.port)
        sip = DatagramSocket().apply { soTimeout = 200 }
        localIp = DatagramSocket().use { it.connect(server); it.localAddress.hostAddress }
        rtp = openRtp()
        requestUri = "sip:${number.filter { it.isLetterOrDigit() || it == '+' }}@${account.domain}"
        remoteTarget = requestUri
        scope.launch { readSip() }
        sendInvite(null)
        scope.launch { retransmitInvite() }
        val done = withTimeoutOrNull(ringFor) { _state.first { it == CallState.Answered || it is CallState.Ended } }
        if (done == null) { hangUp("nobody answered"); }
        return _state.value
    }

    fun say(pcm16k: FloatArray) { outgoing.add(pcm16k) }
    fun stopSaying() { outgoing.clear() }
    fun keys(digits: String) { digits.uppercase().filter { it.isDigit() || it in "*#ABCD" }.forEach { keyQueue.add(it) } }

    suspend fun hangUp(reason: String = "hung up") {
        when (_state.value) {
            CallState.Answered -> { send(inDialog("BYE")); end(reason) }
            CallState.Dialing, CallState.Ringing -> {
                val inv = lastInvite
                if (inv != null) send(SipMessage("CANCEL $requestUri SIP/2.0").apply {
                    add("Via", inv.header("Via")!!); add("Max-Forwards", "70"); add("From", inv.header("From")!!)
                    add("To", inv.header("To")!!); add("Call-ID", callId); add("CSeq", "$inviteCseq CANCEL")
                    routes.forEach { add("Route", it) }
                })
                withTimeoutOrNull(2_000) { _state.first { it is CallState.Ended } }
                end(reason)
            }
            else -> end(reason)
        }
    }

    // --- signalling ---

    private fun openRtp(): DatagramSocket {
        repeat(20) {
            val port = 16384 + 2 * Random.nextInt(0, 8000)
            runCatching { return DatagramSocket(port).apply { soTimeout = 200 } }
        }
        return DatagramSocket().apply { soTimeout = 200 }
    }

    private fun via(branch: String) = "SIP/2.0/UDP $localIp:${sip.localPort};branch=$branch;rport"

    private fun sendInvite(auth: Pair<String, String>?) {
        inviteCseq = ++this.cseq
        inviteBranch = "z9hG4bK" + hex(10)
        val m = SipMessage("INVITE $requestUri SIP/2.0").apply {
            add("Via", via(inviteBranch)); add("Max-Forwards", "70")
            add("From", "${if (account.displayName.isNotBlank()) "\"${account.displayName}\" " else ""}<sip:${account.user}@${account.domain}>;tag=$fromTag")
            add("To", "<$requestUri>"); add("Call-ID", callId); add("CSeq", "$inviteCseq INVITE")
            add("Contact", "<sip:${account.user}@$localIp:${sip.localPort}>")
            add("Allow", "INVITE, ACK, CANCEL, BYE, OPTIONS"); add("User-Agent", "Origami")
            auth?.let { add(it.first, it.second) }
            add("Content-Type", "application/sdp")
            body = Sdp.offer(localIp, rtp.localPort, System.currentTimeMillis() / 1000)
        }
        lastInvite = m
        send(m)
    }

    private suspend fun retransmitInvite() {
        var wait = 500L
        var sent = lastInvite
        while (scope.isActive && _state.value == CallState.Dialing && wait <= 16_000) {
            delay(wait)
            if (_state.value != CallState.Dialing) break
            if (lastInvite !== sent) { sent = lastInvite; wait = 500; continue }
            lastInvite?.let { send(it) }
            wait *= 2
        }
    }

    private fun readSip() {
        val buf = ByteArray(65_535)
        while (scope.isActive) {
            val p = DatagramPacket(buf, buf.size)
            try { sip.receive(p) } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
            val m = SipMessage.parse(String(p.data, 0, p.length)) ?: continue
            if (m.header("Call-ID") != callId) continue
            runCatching { if (m.isResponse) onResponse(m) else onRequest(m, InetSocketAddress(p.address, p.port)) }
                .onFailure { log("sip: ${it.message}") }
        }
    }

    private fun onResponse(r: SipMessage) {
        log("<- ${r.startLine} (${r.cseqMethod})")
        if (r.cseqMethod != "INVITE") return
        val code = r.status
        when {
            code == 100 -> if (_state.value == CallState.Dialing) Unit
            code in 180..189 -> {
                if (_state.value == CallState.Dialing) _state.value = CallState.Ringing
                if (r.body.isNotBlank()) startMedia(r.body) // early media: ringback, a phone menu
            }
            code in 200..299 -> {
                toTag = r.header("To")?.let { SipMessage.param(it, "tag") }
                routes = r.all("Record-Route").flatMap { it.split(',') }.map { it.trim() }.reversed()
                r.header("Contact")?.let { remoteTarget = SipMessage.uri(it) }
                send(ack(r))
                if (_state.value != CallState.Answered) {
                    if (r.body.isNotBlank()) startMedia(r.body)
                    _state.value = CallState.Answered
                }
            }
            code == 401 || code == 407 -> {
                send(ackFailure(r))
                if (r.cseq != inviteCseq) return
                if (++authTries > 2) return end("the provider refused the sign-in ($code)")
                val challenge = r.header(if (code == 401) "WWW-Authenticate" else "Proxy-Authenticate") ?: return end("no challenge")
                sendInvite((if (code == 401) "Authorization" else "Proxy-Authorization") to
                    SipDigest.answer(challenge, "INVITE", requestUri, account.authUser, account.password, hex(8)))
            }
            code >= 300 -> {
                send(ackFailure(r))
                if (r.cseq == inviteCseq) end(when (code) {
                    486, 600 -> "busy"; 487 -> "cancelled"; 404, 484, 604 -> "number not found ($code)"
                    480 -> "not reachable"; 403 -> "the provider refused the call (403)"
                    else -> "the call failed: ${r.startLine.substringAfter(' ')}"
                })
            }
        }
    }

    private fun onRequest(m: SipMessage, from: InetSocketAddress) {
        log("<- ${m.startLine}")
        when (m.method) {
            "BYE" -> { send(reply(m, 200, "OK"), from); end("they hung up") }
            "OPTIONS" -> send(reply(m, 200, "OK"), from)
            "INVITE" -> send(reply(m, 200, "OK").apply { add("Contact", "<sip:${account.user}@$localIp:${sip.localPort}>"); add("Content-Type", "application/sdp"); body = Sdp.offer(localIp, rtp.localPort, System.currentTimeMillis() / 1000) }, from)
            "ACK" -> Unit
            "CANCEL" -> send(reply(m, 200, "OK"), from)
            else -> send(reply(m, 501, "Not Implemented"), from)
        }
    }

    private fun reply(req: SipMessage, code: Int, text: String) = SipMessage("SIP/2.0 $code $text").apply {
        req.all("Via").forEach { add("Via", it) }
        add("From", req.header("From")!!); add("To", req.header("To")!!.let { if (SipMessage.param(it, "tag") == null) "$it;tag=$fromTag" else it })
        add("Call-ID", callId); add("CSeq", req.header("CSeq")!!); add("User-Agent", "Origami")
    }

    /** The ACK for a 2xx: a new transaction to the other side's Contact, along the route. */
    private fun ack(r: SipMessage) = SipMessage("ACK $remoteTarget SIP/2.0").apply {
        add("Via", via("z9hG4bK" + hex(10))); add("Max-Forwards", "70")
        add("From", lastInvite!!.header("From")!!); add("To", r.header("To")!!)
        add("Call-ID", callId); add("CSeq", "${r.cseq} ACK"); routes.forEach { add("Route", it) }
    }

    /** The ACK for a final failure: part of the INVITE's own transaction (same branch). */
    private fun ackFailure(r: SipMessage) = SipMessage("ACK $requestUri SIP/2.0").apply {
        add("Via", r.header("Via")!!); add("Max-Forwards", "70")
        add("From", r.header("From")!!); add("To", r.header("To")!!)
        add("Call-ID", callId); add("CSeq", "${r.cseq} ACK")
    }

    private fun inDialog(method: String) = SipMessage("$method $remoteTarget SIP/2.0").apply {
        add("Via", via("z9hG4bK" + hex(10))); add("Max-Forwards", "70")
        add("From", lastInvite!!.header("From")!!); add("To", "<$requestUri>" + (toTag?.let { ";tag=$it" } ?: ""))
        add("Call-ID", callId); add("CSeq", "${++this@SipCall.cseq} $method"); routes.forEach { add("Route", it) }; add("User-Agent", "Origami")
    }

    private fun send(m: SipMessage, to: InetSocketAddress = server) {
        log("-> ${m.startLine}")
        val b = m.toString().toByteArray()
        runCatching { sip.send(DatagramPacket(b, b.size, to)) }.onFailure { log("send: ${it.message}") }
    }

    private fun end(reason: String) {
        if (_state.value is CallState.Ended) return
        _state.value = CallState.Ended(reason)
        log("call ended: $reason")
        scope.launch { delay(300); runCatching { sip.close() }; runCatching { rtp.close() }; scope.cancel() }
    }

    // --- media ---

    private fun startMedia(sdp: String) {
        val m = Sdp.answer(sdp) ?: return log("no usable audio in the answer")
        media = m
        mediaTo = InetSocketAddress(m.ip, m.port)
        if (mediaJob != null) return
        mediaJob = scope.launch { sendMedia() }
        scope.launch { readMedia() }
    }

    private suspend fun sendMedia() {
        var seq = Random.nextInt(0, 65_535)
        var ts = Random.nextLong(0, 0xffffffffL)
        var pending = FloatArray(0)
        var first = true
        val start = System.nanoTime()
        var frames = 0L
        while (scope.isActive && _state.value !is CallState.Ended) {
            val m = media ?: break
            val to = mediaTo ?: break
            val key = keyQueue.poll()
            if (key != null) {
                // A key: 100 ms of event packets, then the end packet three times (RFC 4733 §2.5.1.4).
                val pt = m.dtmf ?: 101
                for (i in 1..5) { sendRtp(Rtp.Packet(pt, i == 1, seq++ and 0xffff, ts, ssrc, Rtp.dtmfPayload(key, false, i * Rtp.FRAME)), to); frames++; pace(start, frames) }
                repeat(3) { sendRtp(Rtp.Packet(pt, false, seq++ and 0xffff, ts, ssrc, Rtp.dtmfPayload(key, true, 5 * Rtp.FRAME)), to) }
                ts += 5 * Rtp.FRAME
                frames += 3; pace(start, frames) // a short gap between keys
                ts += 3 * Rtp.FRAME
                continue
            }
            while (pending.size < Rtp.FRAME * 2) { val next = outgoing.poll() ?: break; pending += next }
            val frame16 = if (pending.size >= Rtp.FRAME * 2) pending.copyOfRange(0, Rtp.FRAME * 2).also { pending = pending.copyOfRange(Rtp.FRAME * 2, pending.size) }
                else if (pending.isNotEmpty()) (pending + FloatArray(Rtp.FRAME * 2 - pending.size)).also { pending = FloatArray(0) }
                else FloatArray(Rtp.FRAME * 2)
            val frame8 = G711.resample(frame16, 16_000, 8_000)
            sendRtp(Rtp.Packet(m.codec, first, seq++ and 0xffff, ts, ssrc, G711.encode(m.codec, frame8)), to)
            first = false
            ts += Rtp.FRAME
            frames++
            pace(start, frames)
        }
    }

    private suspend fun pace(start: Long, frames: Long) {
        val due = start + frames * 20_000_000L
        val wait = (due - System.nanoTime()) / 1_000_000
        if (wait > 0) delay(wait)
    }

    private fun sendRtp(p: Rtp.Packet, to: InetSocketAddress) {
        val b = Rtp.build(p)
        runCatching { rtp.send(DatagramPacket(b, b.size, to)) }
    }

    private fun readMedia() {
        val buf = ByteArray(2048)
        var latched = false
        while (scope.isActive && _state.value !is CallState.Ended) {
            val p = DatagramPacket(buf, buf.size)
            try { rtp.receive(p) } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
            val pkt = Rtp.parse(p.data, p.length) ?: continue
            val m = media ?: continue
            if (!latched) { mediaTo = InetSocketAddress(p.address, p.port); latched = true } // symmetric RTP
            if (pkt.payloadType != m.codec) continue
            onAudio(G711.resample(G711.decode(m.codec, pkt.payload), 8_000, 16_000))
        }
    }

    private companion object {
        fun hex(n: Int) = (1..n).joinToString("") { "0123456789abcdef"[Random.nextInt(16)].toString() }
    }
}
