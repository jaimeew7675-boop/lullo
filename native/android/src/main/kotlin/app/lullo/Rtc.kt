package app.lullo

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import app.lullo.core.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.webrtc.*
import org.webrtc.MediaStreamTrack.MediaType
import org.webrtc.PeerConnection.RTCConfiguration
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.IOException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** One WebRTC engine for the app. [voice]: this device is a phone that may talk (echo handling suits a hand-held phone). */
class Engine(ctx: Context, voice: Boolean) {
    val egl: EglBase = EglBase.create()
    private val adm = JavaAudioDeviceModule.builder(ctx).setAudioSource(if (voice) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC)
        .setUseHardwareAcousticEchoCanceler(voice).setUseHardwareNoiseSuppressor(voice)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).createAudioDeviceModule()
    val factory: PeerConnectionFactory
    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(ctx).createInitializationOptions())
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(adm).setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)).setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
    }
}

/** Carries out what the shared core decides, on a phone. Every callback comes back on the main thread. */
open class AndroidHost(private val ctx: Context, private val files: Files, private val engine: () -> Engine) : Host, Wired {
    companion object {
        private val http by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).followRedirects(false).build() }
        private val sockets by lazy { http.newBuilder().readTimeout(0, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build() } // a ping finds a socket whose other end is gone
        private val rnd = SecureRandom()
        private const val MAXBODY = 1_000_000L
    }
    override lateinit var core: Endpoint
    private val main = Handler(Looper.getMainLooper())
    protected fun ui(f: () -> Unit) { main.post(f) }
    protected class Conn(val kind: RtcKind, val pc: PeerConnection) { var ch: DataChannel? = null; var audio: RtpSender? = null; var video: RtpSender? = null; var remote = false; val early = ArrayList<IceCandidate>(); val tracks = ArrayList<MediaStreamTrack>() }
    protected val conns = HashMap<String, Conn>()
    private val ws = HashMap<Int, WebSocket>()

    override fun now() = Clock.now()
    override fun random(n: Int) = ByteArray(n).also(rnd::nextBytes)
    override fun zone(t: Long) = TimeZone.getDefault().getOffset(t).toLong()
    override fun load(key: String) = files.load(key)
    override fun save(key: String, value: String?) = files.save(key, value)

    override fun wsOpen(id: Int, url: String, origin: String?) {
        val req = try { Request.Builder().url(url).apply { if (origin != null) header("Origin", origin) }.build() } catch (_: IllegalArgumentException) { ui { core.onWsClosed(id) }; return }
        fun gone() = ui { if (ws.remove(id) != null) core.onWsClosed(id) }
        ws[id] = sockets.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = ui { if (id in ws) core.onWsText(id, text) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); gone() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = gone()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = gone()
        })
    }
    override fun wsSend(id: Int, text: String) { ws[id]?.send(text) }
    override fun wsClose(id: Int) { ws.remove(id)?.cancel() }
    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, done: (Int, String?) -> Unit) {
        val r = try { Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.method(method, if (method == "GET") null else (body ?: "").toRequestBody((headers["content-type"] ?: "application/json").toMediaType())).build() } catch (_: IllegalArgumentException) { ui { done(0, null) }; return }
        http.newCall(r).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = ui { done(0, null) }
            override fun onResponse(call: Call, response: Response) { val t = try { response.use { it.peekBody(MAXBODY).string() } } catch (_: IOException) { null }; ui { done(response.code, t) } }
        })
    }

    private open class Quiet(private val fail: (String) -> Unit) : SdpObserver { override fun onCreateSuccess(d: SessionDescription) {}; override fun onSetSuccess() {}; override fun onCreateFailure(e: String?) = fail(e ?: ""); override fun onSetFailure(e: String?) = fail(e ?: "") }
    private fun gone(id: String) = ui { if (id in conns) core.onRtcClosed(id) }
    override fun rtcOpen(pc: String, kind: RtcKind, label: String, ice: List<IceServer>) {
        val cfg = RTCConfiguration(ice.map { s -> PeerConnection.IceServer.builder(s.urls).setUsername(s.username ?: "").setPassword(s.credential ?: "").createIceServer() }).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY }
        val p = engine().factory.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) = ui { if (pc in conns) core.onLocalCandidate(pc, c.sdp, c.sdpMid, c.sdpMLineIndex) }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { if (s == PeerConnection.PeerConnectionState.FAILED || s == PeerConnection.PeerConnectionState.CLOSED) gone(pc) }
            override fun onDataChannel(d: DataChannel) = ui { conns[pc]?.let { it.ch = d; listen(pc, d) } }
            // off until the core has checked who sent it (F25)
            override fun onTrack(t: RtpTransceiver) { val x = t.receiver.track() ?: return; x.setEnabled(false); ui { conns[pc]?.tracks?.add(x) } }
            override fun onSignalingChange(s: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
            override fun onAddStream(s: MediaStream) {}
            override fun onRemoveStream(s: MediaStream) {}
            override fun onRenegotiationNeeded() {}
        }) ?: return ui { core.onRtcClosed(pc) }
        val c = Conn(kind, p); conns[pc] = c
        if (kind == RtcKind.DATA) { val d = p.createDataChannel(label, DataChannel.Init().apply { ordered = true }); c.ch = d; listen(pc, d) }
        fun line(t: MediaType, stream: String) = p.addTransceiver(t, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf(stream))).sender
        if (kind == RtcKind.TALK) c.audio = line(MediaType.MEDIA_TYPE_AUDIO, "talk")
        if (kind == RtcKind.SEND) { c.audio = line(MediaType.MEDIA_TYPE_AUDIO, "nursery"); c.video = line(MediaType.MEDIA_TYPE_VIDEO, "nursery") }
        if (kind == RtcKind.DATA || kind == RtcKind.TALK || kind == RtcKind.SEND) p.createOffer(described(pc, p), MediaConstraints())
    }
    private fun listen(pc: String, d: DataChannel) {
        d.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(p: Long) {}
            override fun onStateChange() { val s = d.state(); if (s == DataChannel.State.OPEN) ui { if (pc in conns) core.onDataOpen(pc) } else if (s == DataChannel.State.CLOSED) gone(pc) }
            override fun onMessage(b: DataChannel.Buffer) { val x = ByteArray(b.data.remaining()); b.data.get(x); ui { if (pc in conns) core.onData(pc, x) } }
        })
        if (d.state() == DataChannel.State.OPEN) ui { if (pc in conns) core.onDataOpen(pc) }
    }
    private fun described(id: String, p: PeerConnection) = object : Quiet({ gone(id) }) {
        override fun onCreateSuccess(d: SessionDescription) = p.setLocalDescription(object : Quiet({ gone(id) }) { override fun onSetSuccess() = ui { if (id in conns) core.onLocalDescription(id, d.type.canonicalForm(), d.description) } }, d)
    }
    override fun rtcRemote(pc: String, type: String, sdp: String) {
        val c = conns[pc] ?: return
        c.pc.setRemoteDescription(object : Quiet({ gone(pc) }) {
            override fun onSetSuccess() = ui { if (conns[pc] === c) { c.remote = true; c.early.forEach(c.pc::addIceCandidate); c.early.clear(); if (type == "offer") c.pc.createAnswer(described(pc, c.pc), MediaConstraints()) } }
        }, SessionDescription(if (type == "offer") SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER, sdp))
    }
    override fun rtcCandidate(pc: String, candidate: String, mid: String?, line: Int) { val c = conns[pc] ?: return; val x = IceCandidate(mid ?: "", line, candidate); if (c.remote) c.pc.addIceCandidate(x) else if (c.early.size < 100) c.early.add(x) }
    override fun rtcSend(pc: String, data: ByteArray) { conns[pc]?.ch?.takeIf { it.state() == DataChannel.State.OPEN }?.send(DataChannel.Buffer(ByteBuffer.wrap(data), true)) }
    override fun rtcClose(pc: String) { val c = conns.remove(pc) ?: return; if (playing == pc) play(null); closing(pc); main.post { c.ch?.unregisterObserver(); c.pc.dispose() } }
    protected open fun closing(pc: String) {}

    protected fun Any?.long() = (this as? Number)?.toLong() ?: 0L
    override fun rtcStats(pc: String, done: (RtcStats?) -> Unit) {
        val c = conns[pc] ?: return done(null)
        c.pc.getStats { r ->
            var o = RtcStats(); val all = r.statsMap
            for (x in all.values) { val a = x.members
                if (x.type == "inbound-rtp") { o = o.copy(lost = o.lost + a["packetsLost"].long(), received = o.received + a["packetsReceived"].long(), bytes = o.bytes + a["bytesReceived"].long())
                    o = if (a["kind"] == "video") o.copy(framesDecoded = a["framesDecoded"].long(), width = a["frameWidth"].long().toInt(), height = a["frameHeight"].long().toInt()) else o.copy(audioPackets = a["packetsReceived"].long()) }
                if (x.type == "candidate-pair" && a["nominated"] == true && a["state"] == "succeeded") o = o.copy(hasPath = true, rttMs = (a["currentRoundTripTime"] as? Number)?.toDouble()?.times(1000)?.toInt() ?: -1,
                    relayed = all[a["localCandidateId"]]?.members?.get("candidateType") == "relay" || all[a["remoteCandidateId"]]?.members?.get("candidateType") == "relay") }
            ui { done(o) }
        }
    }

    // ---- the caregiver side: showing the nursery, and talking to it ----
    val egl: EglBase.Context get() = engine().egl.eglBaseContext
    /** The screen's picture. Frames reach it only from the verified connection. */
    val screen = Relay()
    class Relay : VideoSink { @Volatile var to: VideoSink? = null; override fun onFrame(f: VideoFrame) { to?.onFrame(f) } }
    var listening = true; set(v) { field = v; playing?.let { conns[it] }?.tracks?.forEach { t -> (t as? AudioTrack)?.setEnabled(v) } }
    protected var playing: String? = null
    override fun play(pc: String?) {
        if (pc == playing) return
        playing?.let { conns[it] }?.tracks?.forEach { t -> if (t is VideoTrack) t.removeSink(screen); t.setEnabled(false) }
        playing = pc; pc?.let { conns[it] }?.tracks?.forEach { t -> if (t is VideoTrack) { t.setEnabled(true); t.addSink(screen) } else t.setEnabled(listening) }
    }
    private var mic: Pair<AudioSource, AudioTrack>? = null
    /** The microphone is opened only while Talk is held, and only on the verified talk line. */
    override fun talk(pc: String, on: Boolean) {
        val s = conns[pc]?.audio ?: return
        if (on) { val m = mic ?: engine().factory.run { val a = createAudioSource(MediaConstraints()); a to createAudioTrack("talk", a) }.also { mic = it }; m.second.setEnabled(true); s.setTrack(m.second, false) }
        else { s.setTrack(null, false); mic?.let { it.second.dispose(); it.first.dispose() }; mic = null }
    }
}
