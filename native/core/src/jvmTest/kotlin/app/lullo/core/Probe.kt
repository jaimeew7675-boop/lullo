package app.lullo.core

import dev.onvoid.webrtc.*
import dev.onvoid.webrtc.media.MediaStreamTrack
import dev.onvoid.webrtc.media.MediaType
import dev.onvoid.webrtc.media.audio.*
import dev.onvoid.webrtc.media.video.CustomVideoSource
import dev.onvoid.webrtc.media.video.NativeI420Buffer
import dev.onvoid.webrtc.media.video.VideoFrame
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
class JvmHost(private val dir: File, private val main: ScheduledExecutorService) : NurseryHost {
    lateinit var client: Endpoint
    private val factory = PeerConnectionFactory(HeadlessAudioDeviceModule())
    private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(8)).build()
    private val rnd = SecureRandom()
    private val sockets = HashMap<Int, WebSocket>()
    private class Conn(val kind: RtcKind, val pc: RTCPeerConnection) { var video: RTCRtpSender? = null; var ch: RTCDataChannel? = null; var sender: RTCRtpSender? = null; var remote = false; val early = ArrayList<RTCIceCandidate>(); val tracks = ArrayList<MediaStreamTrack>() }
    private val conns = HashMap<String, Conn>()
    var playing: String? = null; var talkingOn = false
    private val voice = CustomAudioSource(); private val voiceTrack by lazy { factory.createAudioTrack("mic", voice) }

    private fun ui(f: () -> Unit) = main.execute { try { f() } catch (e: Throwable) { System.err.println("PROBE ERROR"); e.printStackTrace() } }
    override fun now() = System.currentTimeMillis()
    override fun random(n: Int) = ByteArray(n).also(rnd::nextBytes)
    override fun zone(t: Long) = java.util.TimeZone.getDefault().getOffset(t).toLong()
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
            override fun onDataChannel(d: RTCDataChannel) { conns[pc]?.let { it.ch = d; watch(pc, d) } }
            override fun onTrack(t: RTCRtpTransceiver) { val tr = t.receiver.track; tr.isEnabled = false; ui { conns[pc]?.tracks?.add(tr) } }
        })
        val c = Conn(kind, p); conns[pc] = c
        if (kind == RtcKind.DATA) {
            val ch = p.createDataChannel(label, RTCDataChannelInit().apply { ordered = true }); c.ch = ch
            watch(pc, ch)
        }
        if (kind == RtcKind.TALK) c.sender = p.addTransceiver(MediaType.AUDIO, RTCRtpTransceiverInit().apply { direction = RTCRtpTransceiverDirection.SEND_ONLY; streamIds.add("talk") }).sender
        if (kind == RtcKind.SEND) { fun line(t: MediaType): RTCRtpSender { return p.addTransceiver(t, RTCRtpTransceiverInit().apply { direction = RTCRtpTransceiverDirection.SEND_ONLY; streamIds.add("nursery") }).sender }; c.sender = line(MediaType.AUDIO); c.video = line(MediaType.VIDEO) }
        if (kind in setOf(RtcKind.DATA, RtcKind.TALK, RtcKind.SEND)) p.createOffer(RTCOfferOptions(), described(pc, p))
    }
    private fun watch(pc: String, ch: RTCDataChannel) {
        ch.registerObserver(object : RTCDataChannelObserver {
                override fun onBufferedAmountChange(p0: Long) {}
                override fun onStateChange() { val s = ch.state; ui { if (s == RTCDataChannelState.OPEN) client.onDataOpen(pc) else if (s == RTCDataChannelState.CLOSED) client.onRtcClosed(pc) } }
                override fun onMessage(b: RTCDataChannelBuffer) { val d = ByteArray(b.data.remaining()); b.data.get(d); ui { client.onData(pc, d) } }
            })
        if (ch.state == RTCDataChannelState.OPEN) ui { client.onDataOpen(pc) }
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

    // ---- the nursery side: a moving test picture and a tone instead of a camera and microphone ----
    private val camera = CustomVideoSource(); private val cameraTrack by lazy { factory.createVideoTrack("cam", camera) }
    var media = Media(1, 1, 2); var hearing: String? = null; val limits = HashMap<String, List<Int>>(); val sending = HashMap<String, Pair<Boolean, Boolean>>(); var micOn = false; var flips = 0
    var diskFull = false; private val rows = LinkedHashMap<String, String>(); private var metaText: String? = null; private val disk = File(dir, "care.db")
    override val db = object : CareDb {
        init { if (disk.exists()) disk.readLines().let { l -> metaText = l.firstOrNull(); l.drop(1).forEach { rows[it.substringBefore(' ')] = it.substringAfter(' ') } } }
        override fun meta() = metaText
        override fun all() = rows.values.toList()
        override fun commit(put: Map<String, String>, delete: Collection<String>, meta: String, clear: Boolean): Boolean { if (diskFull) return false; if (clear) rows.clear(); rows.putAll(put); delete.forEach(rows::remove); metaText = meta; disk.writeText(meta + rows.entries.joinToString("") { "\n${it.key} ${it.value}" }); return true }
    }
    override fun media() = media
    override fun send(pc: String, video: Boolean, audio: Boolean) { val c = conns[pc] ?: return; sending[pc] = video to audio; micOn = true; c.sender?.replaceTrack(if (audio) voiceTrack else null); c.video?.replaceTrack(if (video) cameraTrack else null) }
    override fun limit(pc: String, bitrate: Int, fps: Int, scale: Int) { limits[pc] = listOf(bitrate, fps, scale); val s = conns[pc]?.video ?: return; val p = s.parameters; val e = p.encodings?.firstOrNull() ?: return
        e.maxBitrate = if (bitrate > 0) bitrate else 4_000_000; e.maxFramerate = if (fps > 0) fps.toDouble() else 60.0; e.scaleResolutionDownBy = scale.toDouble(); try { s.parameters = p } catch (_: Throwable) {} }
    override fun sendStats(pc: String, done: (SendStats?) -> Unit) {
        val c = conns[pc] ?: return done(null)
        c.pc.getStats { r -> var o = SendStats(null, null, null, "")
            for (x in r.stats.values) { val a = x.attributes; fun d(k: String) = (a[k] as? Number)?.toDouble()
                if (x.type == RTCStatsType.REMOTE_INBOUND_RTP && a["kind"] == "video") o = o.copy(loss = d("fractionLost"), rttMs = d("roundTripTime")?.times(1000)?.toInt())
                if (x.type == RTCStatsType.OUTBOUND_RTP && a["kind"] == "video") o = o.copy(limited = a["qualityLimitationReason"]?.toString() ?: "", frames = d("framesSent")?.toLong() ?: -1)
                if (x.type == RTCStatsType.CANDIDATE_PAIR && a["nominated"] == true) o = o.copy(available = d("availableOutgoingBitrate")) }
            ui { done(o) } }
    }
    override fun hear(pc: String?) { hearing?.let { conns[it]?.tracks?.forEach { t -> t.isEnabled = false } }; hearing = pc; pc?.let { conns[it]?.tracks?.forEach { t -> t.isEnabled = true } } }
    override fun flip() { flips++ }
    private var shot = 0
    fun picture() { if (sending.values.none { it.first }) return; val b = NativeI420Buffer.allocate(640, 360); shot++
        for (y in 0 until 360) for (x in 0 until 640) b.dataY.put(y * b.strideY + x, ((x + y + shot * 8) and 255).toByte()); val f = VideoFrame(b, 0, System.nanoTime()); camera.pushFrame(f); f.release() }

    /** 10 ms of a 440 Hz tone, so talk-back carries something audible. */
    private var phase = 0
    fun tone() { if (!talkingOn && !micOn) return; val b = ByteBuffer.allocate(960).order(java.nio.ByteOrder.LITTLE_ENDIAN); repeat(480) { b.putShort((sin(2 * PI * 440 * phase++ / 48000) * 9000).toInt().toShort()) }; voice.pushAudio(b.array(), 16, 48000, 1, 480) }
}

/** A phone without a screen: one JSON command per line in, one JSON answer per line out. */
/** For the endurance test: memory in use after a clean-up (MB), threads, and processor time so far (s). */
private fun memory(): JsonObject { repeat(2) { System.gc() }; val r = Runtime.getRuntime(); val rss = java.io.File("/proc/self/statm").readText().split(" ")[1].toLong() * 4096
    return obj("heap" to (r.totalMemory() - r.freeMemory()) / 1e6, "rss" to rss / 1e6, "threads" to Thread.activeCount(), "cpu" to java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean::class.java).processCpuTime / 1e9) }

fun main(args: Array<String>) {
    if (args.last() == "nursery") return nursery(args)
    if (args.last() == "sound") return args.dropLast(1).forEach(::listen)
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
                "mem" -> memory()
                "quit" -> { answer(true); System.exit(0); true }
                else -> "unknown"
            })
        } catch (e: Throwable) { answer(obj("error" to e.toString())) }
    }
}

/** The native nursery without a screen, for tests/native.py: the same line protocol as [main]. */
private fun nursery(args: Array<String>) {
    val dir = File(args[0]).apply { mkdirs() }; val main = Executors.newSingleThreadScheduledExecutor(); val host = JvmHost(dir, main); val key = FileKey(File(dir, "key"))
    var n = Nursery(host, key, JvmCrypto, {}, "10.0.0"); host.client = n; fun set() { n.signalOverride = args[1].ifEmpty { null }; if (args.size > 4) n.infra = Infra.parse(args[2], args[3], dev = true); n.site = System.getenv("LULLO_SITE") ?: n.site; n.ntfy = System.getenv("LULLO_NTFY") ?: "http://127.0.0.1:9/" }; set()
    var amp = 0.0; var ph = 0.0; val buf = FloatArray(4800); val room = Random(1)
    fun every(ms: Long, f: () -> Unit) = main.scheduleAtFixedRate({ try { f() } catch (e: Throwable) { System.err.println("PROBE ERROR"); e.printStackTrace() } }, ms, ms, TimeUnit.MILLISECONDS)
    // the microphone: a quiet room, or a 500 Hz cry-like tone at the given strength
    every(100) { for (i in buf.indices) { ph += 2 * PI * 500 / 48000; buf[i] = (sin(ph) * amp + room.nextGaussian() * .0008).toFloat() }; n.onAudio(buf); n.tick() }
    every(10) { host.tone() }; every(50) { host.picture() }
    fun answer(o: Any?) { println(el(o)); System.out.flush() }
    for (line in generateSequence(::readLine)) main.execute {
        try {
            val m = Wire.json.parseToJsonElement(line).jsonObject
            answer(when (m.s("c")) {
                "start" -> { n.start(); true }
                "stop" -> { n.stop(); true }
                "restart" -> { n.stop(); n = Nursery(host, key, JvmCrypto, {}, "10.0.0"); host.client = n; set(); n.start(); true }
                "invite" -> n.invite(m.s("role")).let { obj("link" to it.link, "room" to it.room, "code" to it.code) }
                "accept" -> { n.accept(m.s("rid")); true }
                "reject" -> { n.reject(m.s("rid")); true }
                "remove" -> { n.remove(m.s("id")); true }
                "removeAll" -> { n.removeAll(); true }
                "amp" -> { amp = m.n("v")!!; true }
                "picture" -> { val g = Base64.getDecoder().decode(m.s("g")); n.onPicture(g); true }
                "media" -> { host.media = host.media.copy(cam = m.i("cam"), mic = m.i("mic")); true }
                "disk" -> { host.diskFull = m.b("full"); true }
                "clear" -> { n.clearHistory(); true }
                "backup" -> n.care.backup("10.0.0", "2026-01-01T00:00:00.000Z")
                "restore" -> n.care.restore(m.s("text"))
                "rows" -> host.db.all().map { Wire.json.parseToJsonElement(it) }
                "state" -> n.state.let { s -> obj("online" to s.online, "status" to s.status, "room" to s.room, "st" to s.quiet, "watching" to s.watching, "devices" to s.devices.map { (id, d) -> obj("id" to id, "name" to d.name, "role" to d.role) }, "asking" to s.asking.map { obj("rid" to it.rid, "name" to it.name, "role" to it.role, "print" to it.print) },
                    "play" to s.playing?.k, "by" to s.playing?.by, "vol" to s.volume, "timer" to s.timer, "auto" to s.auto, "sens" to s.sensitivity, "light" to s.light, "colour" to s.lightColour, "duty" to s.duty, "covered" to s.covered, "warning" to s.warning, "sound" to s.sound,
                    "babies" to s.babies.map { it.name }, "care" to s.careEntries, "level" to s.level, "notes" to n.notes.toList(), "hearing" to (host.hearing != null), "sending" to host.sending.values.map { (v, a) -> listOf(v, a) }, "limits" to host.limits.values.toList(), "flips" to host.flips, "synth" to !n.synth.silent) }
                "mem" -> memory()
                "quit" -> { answer(true); System.exit(0); true }
                else -> "unknown"
            })
        } catch (e: Throwable) { answer(obj("error" to e.toString())) }
    }
}

/** Runs a 48 kHz mono WAV through the native detector and sound analysis exactly as tools/sound-eval.py does in the browser. */
private fun listen(path: String) {
    val b = ByteBuffer.wrap(File(path).readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN); b.position(44); val x = FloatArray(b.remaining() / 2) { b.short / 32768f }
    val d = Detector(48000); val sa = SoundAnalysis(48000); val fr = ArrayList<SoundAnalysis.Frame>(); val out = ArrayList<Any?>(); var at = 0
    for (i in 1 until x.size / 4800) { val to = (4800 * i + 127) / 128 * 128; d.push(x.copyOfRange(at, to)); at = to; val v = d.read(); fr.add(sa.frame(d, v, false)); if (fr.size > 30) fr.removeAt(0)
        if (i % 10 == 0) { d.decide(60, false).let { if (it.isNotEmpty()) d.state = it }; val r = SoundAnalysis.classify(fr, emptyList(), false); out.add(listOf(d.state, r.label, r.conf, r.cry)) } }
    println(el(listOf(path, out))); System.out.flush()
}
