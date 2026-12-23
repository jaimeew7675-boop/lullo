package app.lullo.core

import dev.onvoid.webrtc.*
import dev.onvoid.webrtc.media.MediaStreamTrack
import dev.onvoid.webrtc.media.MediaType
import dev.onvoid.webrtc.media.audio.*
import kotlinx.serialization.json.*
import java.io.File
import java.net.URI
import java.net.http.*
import java.nio.ByteBuffer
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.spec.*
import java.time.Duration
import java.util.*
import java.util.concurrent.*
import kotlin.math.PI
import kotlin.math.sin

/** A key kept in a file for tests only; the apps keep theirs in the Keystore or Secure Enclave. */
class FileKey(f: File) : DeviceKey {
    private val pair: KeyPair = if (f.exists()) f.readLines().let { (a, b) -> KeyFactory.getInstance("EC").run { KeyPair(generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(a))), generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(b)))) } }
        else KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().also { p -> f.writeText(Base64.getEncoder().encodeToString(p.public.encoded) + "\n" + Base64.getEncoder().encodeToString(p.private.encoded)) }
    override val publicKey: String = Codec.b64u(JvmCrypto.raw(pair.public as ECPublicKey))
    override fun sign(message: ByteArray): ByteArray? = JvmCrypto.sign(pair.private, message)
}

/** The core's [Host] on a desktop JVM with a real WebRTC stack. Everything runs on [main]. */
class JvmHost(private val dir: File, private val main: ScheduledExecutorService) : Host {
    lateinit var client: Client
    private val factory = PeerConnectionFactory(HeadlessAudioDeviceModule())
    private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(8)).build()
    private val rnd = SecureRandom()
    private val sockets = HashMap<Int, WebSocket>()
    private class Conn(val kind: RtcKind, val pc: RTCPeerConnection) { var ch: RTCDataChannel? = null; var sender: RTCRtpSender? = null; var remote = false; val early = ArrayList<RTCIceCandidate>(); val tracks = ArrayList<MediaStreamTrack>() }
    private val conns = HashMap<String, Conn>()
    var playing: String? = null; var talkingOn = false
    private val voice = CustomAudioSource(); private val voiceTrack by lazy { factory.createAudioTrack("mic", voice) }

    private fun ui(f: () -> Unit) = main.execute { try { f() } catch (e: Throwable) { System.err.println("PROBE ERROR"); e.printStackTrace() } }
    override fun now() = System.currentTimeMillis()
    override fun random(n: Int) = ByteArray(n).also(rnd::nextBytes)
    override fun load(key: String) = File(dir, "$key.json").takeIf { it.exists() }?.readText()
    override fun save(key: String, value: String?) { val f = File(dir, "$key.json"); if (value == null) f.delete() else f.writeText(value) }

    override fun wsOpen(id: Int, url: String, origin: String?) {
        val sb = StringBuilder()
        http.newWebSocketBuilder().apply { if (origin != null) header("Origin", origin) }.buildAsync(URI(url), object : WebSocket.Listener {
            override fun onText(w: WebSocket, d: CharSequence, last: Boolean): CompletionStage<*>? { sb.append(d); if (last) { val t = sb.toString(); sb.clear(); ui { client.onWsText(id, t) } }; w.request(1); return null }
            override fun onClose(w: WebSocket, c: Int, r: String): CompletionStage<*>? { ui { sockets.remove(id); client.onWsClosed(id) }; return null }
            override fun onError(w: WebSocket, e: Throwable) = ui { sockets.remove(id); client.onWsClosed(id) }
        }).whenComplete { w, e -> ui { if (e != null) client.onWsClosed(id) else sockets[id] = w } }
    }
    override fun wsSend(id: Int, text: String) { val w = sockets[id] ?: return; w.sendText(text, true).join() }
    override fun wsClose(id: Int) { sockets.remove(id)?.abort() }
    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, done: (Int, String?) -> Unit) {
        val r = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(8)); headers.forEach(r::header)
        http.sendAsync(r.method(method, HttpRequest.BodyPublishers.ofString(body ?: "")).build(), HttpResponse.BodyHandlers.ofString()).whenComplete { x, e -> ui { if (e != null) done(0, null) else done(x.statusCode(), x.body()) } }
    }

    override fun rtcOpen(pc: String, kind: RtcKind, label: String, ice: List<IceServer>) {
        val cfg = RTCConfiguration().apply { iceServers.addAll(ice.map { s -> RTCIceServer().apply { urls.addAll(s.urls); username = s.username ?: ""; password = s.credential ?: "" } }) }
        val p = factory.createPeerConnection(cfg, object : PeerConnectionObserver {
            override fun onIceCandidate(c: RTCIceCandidate) = ui { client.onLocalCandidate(pc, c.sdp, c.sdpMid, c.sdpMLineIndex) }
            override fun onConnectionChange(s: RTCPeerConnectionState) { if (s == RTCPeerConnectionState.FAILED || s == RTCPeerConnectionState.CLOSED) ui { client.onRtcClosed(pc) } }
            override fun onTrack(t: RTCRtpTransceiver) { val tr = t.receiver.track; tr.isEnabled = false; ui { conns[pc]?.tracks?.add(tr) } }
        })
        val c = Conn(kind, p); conns[pc] = c
        if (kind == RtcKind.DATA) {
            val ch = p.createDataChannel(label, RTCDataChannelInit().apply { ordered = true }); c.ch = ch
            ch.registerObserver(object : RTCDataChannelObserver {
                override fun onBufferedAmountChange(p0: Long) {}
                override fun onStateChange() { val s = ch.state; ui { if (s == RTCDataChannelState.OPEN) client.onDataOpen(pc) else if (s == RTCDataChannelState.CLOSED) client.onRtcClosed(pc) } }
                override fun onMessage(b: RTCDataChannelBuffer) { val d = ByteArray(b.data.remaining()); b.data.get(d); ui { client.onData(pc, d) } }
            })
        }
        if (kind == RtcKind.TALK) c.sender = p.addTransceiver(MediaType.AUDIO, RTCRtpTransceiverInit().apply { direction = RTCRtpTransceiverDirection.SEND_ONLY; streamIds.add("talk") }).sender
        if (kind != RtcKind.WATCH) p.createOffer(RTCOfferOptions(), described(pc, p))
    }
    private fun described(id: String, p: RTCPeerConnection) = object : CreateSessionDescriptionObserver {
        override fun onSuccess(d: RTCSessionDescription) = p.setLocalDescription(d, object : SetSessionDescriptionObserver {
            override fun onSuccess() = ui { client.onLocalDescription(id, d.sdpType.name.lowercase(), d.sdp) }
            override fun onFailure(e: String) = System.err.println("local $e") })
        override fun onFailure(e: String) = System.err.println("create $e")
    }
    override fun rtcRemote(pc: String, type: String, sdp: String) {
        val c = conns[pc] ?: return
        c.pc.setRemoteDescription(RTCSessionDescription(if (type == "offer") RTCSdpType.OFFER else RTCSdpType.ANSWER, sdp), object : SetSessionDescriptionObserver {
            override fun onSuccess() = ui { c.remote = true; c.early.forEach(c.pc::addIceCandidate); c.early.clear(); if (type == "offer") c.pc.createAnswer(RTCAnswerOptions(), described(pc, c.pc)) }
            override fun onFailure(e: String) = System.err.println("remote $e") })
    }
    override fun rtcCandidate(pc: String, candidate: String, mid: String?, line: Int) { val c = conns[pc] ?: return; val x = RTCIceCandidate(mid ?: "", line, candidate); if (c.remote) c.pc.addIceCandidate(x) else c.early.add(x) }
    override fun rtcSend(pc: String, data: ByteArray) { conns[pc]?.ch?.takeIf { it.state == RTCDataChannelState.OPEN }?.send(RTCDataChannelBuffer(ByteBuffer.wrap(data), true)) }
    override fun rtcClose(pc: String) { val c = conns.remove(pc) ?: return; if (playing == pc) playing = null; main.execute { c.ch?.unregisterObserver(); c.pc.close() } }
    override fun rtcStats(pc: String, done: (RtcStats?) -> Unit) {
        val c = conns[pc] ?: return done(null)
        c.pc.getStats { r ->
            var o = RtcStats(); fun Any?.n() = (this as? Number)?.toLong() ?: 0L
            for (x in r.stats.values) { val a = x.attributes
                if (x.type == RTCStatsType.INBOUND_RTP) { o = o.copy(lost = o.lost + a["packetsLost"].n(), received = o.received + a["packetsReceived"].n(), bytes = o.bytes + a["bytesReceived"].n())
                    o = if (a["kind"] == "video") o.copy(framesDecoded = a["framesDecoded"].n(), width = a["frameWidth"].n().toInt(), height = a["frameHeight"].n().toInt()) else o.copy(audioPackets = a["packetsReceived"].n()) }
                if (x.type == RTCStatsType.CANDIDATE_PAIR && a["nominated"] == true && a["state"] == "succeeded") o = o.copy(hasPath = true, rttMs = ((a["currentRoundTripTime"] as? Number)?.toDouble()?.times(1000))?.toInt() ?: -1) }
            ui { done(o) }
        }
    }
    override fun play(pc: String?) { playing?.let { conns[it]?.tracks?.forEach { t -> t.isEnabled = false } }; playing = pc; pc?.let { conns[it]?.tracks?.forEach { t -> t.isEnabled = true } } }
    override fun talk(pc: String, on: Boolean) { talkingOn = on; conns[pc]?.sender?.replaceTrack(if (on) voiceTrack else null) }

    /** 10 ms of a 440 Hz tone, so talk-back carries something audible. */
    private var phase = 0
    fun tone() { if (!talkingOn) return; val b = ByteBuffer.allocate(960).order(java.nio.ByteOrder.LITTLE_ENDIAN); repeat(480) { b.putShort((sin(2 * PI * 440 * phase++ / 48000) * 9000).toInt().toShort()) }; voice.pushAudio(b.array(), 16, 48000, 1, 480) }
}

/** A phone without a screen: one JSON command per line in, one JSON answer per line out. */
fun main(args: Array<String>) {
    val dir = File(args[0]).apply { mkdirs() }; val main = Executors.newSingleThreadScheduledExecutor()
    val host = JvmHost(dir, main); val alarms = ArrayList<String>(); val texts = ArrayList<String>()
    val c = Client(host, FileKey(File(dir, "key")), JvmCrypto, object : Listener {
        override fun changed() {}
        override fun alarm(kind: Alarm) { alarms.add(kind.name) }
        override fun calm(kind: Alarm) { alarms.add("-" + kind.name) }
        override fun message(text: String) { texts.add(text) }
    }); host.client = c
    c.signalOverride = args.getOrNull(1)?.ifEmpty { null }; c.name = "Native phone"
    args.getOrNull(2)?.let { c.infra = Infra.parse(it, args[3], dev = true) }
    main.scheduleAtFixedRate({ try { c.second() } catch (e: Throwable) { System.err.println("PROBE ERROR"); e.printStackTrace() } }, 1, 1, TimeUnit.SECONDS)
    main.scheduleAtFixedRate({ try { host.tone() } catch (_: Throwable) {} }, 10, 10, TimeUnit.MILLISECONDS)
    fun answer(o: Any?) { println(el(o)); System.out.flush() }
    for (line in generateSequence(::readLine)) main.execute {
        try {
            val m = Wire.json.parseToJsonElement(line).jsonObject
            answer(when (m.s("c")) {
                "join" -> Invite.parse(m.s("link"))?.let { c.join(it); true } ?: false
                "typed" -> Invite.typed(m.s("room"), m.s("code"))?.let { c.join(it); true } ?: false
                "resume" -> c.resume()
                "stop" -> { c.stop(); true }
                "forget" -> { c.forget(); true }
                "send" -> c.send(m.o("m")!!)
                "raw" -> { host.rtcSend(m.s("pc"), m.s("d").encodeToByteArray()); true }
                "quality" -> { c.quality(m.s("m")); true }
                "talk" -> { c.talk(m.b("on")); true }
                "put" -> c.care.put(m.o("r")!!)
                "timer" -> c.care.timer(m.s("id"), m.s("a"), m.s("s").ifEmpty { null })
                "milk" -> c.care.milk(m.s("id"), m.s("a"), m.n("ml"))
                "delete" -> c.care.delete(m.s("id"))
                "choose" -> c.care.choose(m.s("id"))
                "care" -> obj("baby" to c.care.baby, "ready" to c.care.ready, "waiting" to c.care.waiting, "conf" to c.care.conflicts.map { it.why }, "babies" to c.care.babies.map { it.name }, "recs" to c.care.all().toList())
                "push" -> { c.registerPush(m.s("type"), m.s("token"), false) { ok -> answer(ok) }; return@execute }
                "alarms" -> alarms.toList().also { alarms.clear() }
                "state" -> c.state.let { s -> obj("link" to s.link.name, "word" to s.word, "tone" to s.tone, "lost" to s.lost, "role" to s.role, "live" to s.live, "frozen" to s.frozen, "playing" to (host.playing != null), "me" to c.me, "warnings" to s.warnings, "level" to s.level, "msg" to s.message, "texts" to texts.toList(),
                    "fps" to s.net?.fps, "w" to s.net?.width, "kbps" to s.net?.kbps, "info" to s.info, "qi" to s.quality, "nst" to s.alertStatus, "talking" to s.talking, "events" to s.events.size) }
                "quit" -> { answer(true); System.exit(0); true }
                else -> "unknown"
            })
        } catch (e: Throwable) { answer(obj("error" to e.toString())) }
    }
}
