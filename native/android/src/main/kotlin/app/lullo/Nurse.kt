package app.lullo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.media.AudioTrack as Player
import android.os.BatteryManager
import app.lullo.core.*
import org.webrtc.*
import org.webrtc.AudioTrack
import java.util.concurrent.Executors

/** This device as the nursery: its camera, microphone, speaker and battery, for the shared core. */
open class NurseryDevice(private val ctx: Context, files: Files, vault: Vault, private val engine: () -> Engine) : AndroidHost(ctx, files, engine), NurseryHost {
    override val db: CareDb = CareDatabase(ctx, vault)
    lateinit var nursery: Nursery
    private var source: VideoSource? = null; private var camera: VideoTrack? = null; private var capture: CameraVideoCapturer? = null; private var texture: SurfaceTextureHelper? = null
    private var voice: Pair<AudioSource, AudioTrack>? = null
    @Volatile private var frameAt = 0L; @Volatile private var lookAt = 0L; @Volatile private var soundAt = 0L; @Volatile private var silenced = false; @Volatile private var running = false
    private var names: List<String> = emptyList(); private var cam = 0; private var wantCam = false; private var wantMic = false; private var retryAt = 0L
    /** The nursery's own preview. */
    val preview = Relay()
    /** Plays the soothing sounds. */
    private val speaker = Speaker()
    private val battery = ctx.getSystemService(BatteryManager::class.java)
    var visible = true
    private fun allowed(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun begin() { running = true; startCamera(); startMic(); speaker.start(nursery.synth) }
    fun end() { running = false; stopCamera(); speaker.stop(); voice?.let { it.second.dispose(); it.first.dispose() }; voice = null }

    // ---- camera ----
    private fun startCamera() {
        wantCam = allowed(Manifest.permission.CAMERA) && ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY); if (!wantCam || camera != null) return
        val e = Camera2Enumerator(ctx); names = try { e.deviceNames.toList().sortedBy { if (e.isBackFacing(it)) 0 else 1 } } catch (_: Exception) { emptyList() }; if (names.isEmpty()) return // the camera service may be restarting: check() tries again, and phones are told the camera stopped
        cam = (load("n-cam")?.toIntOrNull() ?: 0).coerceIn(names.indices)
        val x = engine(); val s = x.factory.createVideoSource(false); val t = SurfaceTextureHelper.create("lullo-camera", x.egl.eglBaseContext)
        val c = e.createCapturer(names[cam], object : CameraVideoCapturer.CameraEventsHandler {
            override fun onCameraError(m: String?) { frameAt = 0 }; override fun onCameraDisconnected() { frameAt = 0 }; override fun onCameraFreezed(m: String?) { frameAt = 0 }
            override fun onCameraOpening(n: String?) {}; override fun onFirstFrameAvailable() {}; override fun onCameraClosed() {}
        }) ?: return
        c.initialize(t, ctx, s.capturerObserver); c.startCapture(1280, 720, 30)
        source = s; texture = t; capture = c; camera = x.factory.createVideoTrack("camera", s).also { it.addSink(preview); it.addSink(::look) }; frameAt = now()
    }
    private fun stopCamera() { capture?.let { try { it.stopCapture() } catch (_: InterruptedException) {}; it.dispose() }; camera?.dispose(); source?.dispose(); texture?.dispose(); capture = null; camera = null; source = null; texture = null; frameAt = 0 }
    /** Twice a second, a 48×27 brightness picture for movement; it stays in memory and is never kept. */
    private fun look(f: VideoFrame) {
        val t = now(); frameAt = t; if (t - lookAt < 500) return; lookAt = t
        val small = f.buffer.cropAndScale(0, 0, f.buffer.width, f.buffer.height, 48, 27); val i = small.toI420(); small.release(); if (i == null) return
        val g = ByteArray(48 * 27); val y = i.dataY; for (r in 0 until 27) { y.position(r * i.strideY); y.get(g, r * 48, 48) }; i.release(); ui { if (running) nursery.onPicture(g) }
    }
    override fun flip() { if (names.size < 2) return; val to = (cam + 1) % names.size; capture?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler { override fun onCameraSwitchDone(front: Boolean) = ui { cam = to; save("n-cam", "$to"); nursery.mediaChanged() }; override fun onCameraSwitchError(m: String?) {} }, names[to]) }
    /** The camera can be taken by another app or a call; try to get it back every 10 seconds. */
    fun check() { val t = now(); if (running && wantCam && t - frameAt > 8000 && t >= retryAt) { retryAt = t + 10000; stopCamera(); startCamera(); nursery.mediaChanged() } }

    // ---- microphone: read all the time on its own, so the level the cry detector sees never depends on who is watching ----
    private val ears = Executors.newSingleThreadExecutor()
    @android.annotation.SuppressLint("MissingPermission")
    private fun startMic() {
        wantMic = allowed(Manifest.permission.RECORD_AUDIO); if (!wantMic) return
        ears.execute {
            while (running) {
                val size = maxOf(AudioRecord.getMinBufferSize(48000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), 48000)
                val r = try { AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION).setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()).setBufferSizeInBytes(size).build() } catch (_: Exception) { null }
                if (r != null && r.state == AudioRecord.STATE_INITIALIZED) {
                    try {
                        r.startRecording(); val b = FloatArray(2400); var n = 0
                        while (running) { val got = r.read(b, 0, b.size, AudioRecord.READ_BLOCKING); if (got <= 0) break; if (n++ % 20 == 0) silenced = r.activeRecordingConfiguration?.isClientSilenced == true; soundAt = now(); val x = b.copyOf(got); ui { if (running) heard(x, got) } }
                    } catch (_: IllegalStateException) {}
                }
                r?.release(); if (running) Thread.sleep(2000)
            }
        }
    }
    /** What the microphone picked up, for the cry detector. */
    protected open fun heard(x: FloatArray, n: Int) = nursery.onAudio(x, n)
    override fun media(): Media { val t = now(); return Media(if (!wantCam) 0 else if (t - frameAt < 5000) 1 else 2, if (!wantMic) 0 else if (t - soundAt < 2000 && !silenced) 1 else 2, names.size, visible, battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: -1, battery?.isCharging ?: true) }

    // ---- calls ----
    override fun send(pc: String, video: Boolean, audio: Boolean) {
        val c = conns[pc] ?: return; val v = voice ?: if (wantMic) engine().factory.run { val a = createAudioSource(MediaConstraints()); a to createAudioTrack("room", a) }.also { voice = it } else null
        c.audio?.setTrack(if (audio) v?.second else null, false); c.video?.setTrack(if (video) camera else null, false)
    }
    override fun limit(pc: String, bitrate: Int, fps: Int, scale: Int) { val s = conns[pc]?.video ?: return; val p = s.parameters ?: return; val e = p.encodings.firstOrNull() ?: return; e.maxBitrateBps = bitrate.takeIf { it > 0 }; e.maxFramerate = fps.takeIf { it > 0 }; e.scaleResolutionDownBy = scale.toDouble(); s.parameters = p }
    override fun sendStats(pc: String, done: (SendStats?) -> Unit) {
        val c = conns[pc] ?: return done(null)
        c.pc.getStats { r -> var o = SendStats(null, null, null, ""); fun Any?.d() = (this as? Number)?.toDouble()
            for (x in r.statsMap.values) { val a = x.members
                if (x.type == "remote-inbound-rtp" && a["kind"] == "video") o = o.copy(loss = a["fractionLost"].d(), rttMs = a["roundTripTime"].d()?.times(1000)?.toInt())
                if (x.type == "outbound-rtp" && a["kind"] == "video") o = o.copy(limited = a["qualityLimitationReason"]?.toString() ?: "", frames = a["framesSent"].d()?.toLong() ?: -1)
                if (x.type == "candidate-pair" && a["nominated"] == true) o = o.copy(available = a["availableOutgoingBitrate"].d()) }
            ui { done(o) } }
    }
    private var hearing: String? = null
    private fun voices(on: Boolean) { hearing?.let { conns[it] }?.tracks?.forEach { it.setEnabled(on) } }
    override fun hear(pc: String?) { voices(false); hearing = pc; voices(true) }
    override fun closing(pc: String) { if (hearing == pc) hearing = null }
}

/** Plays a [Synth]: the nursery's soothing sounds, or a phone's chimes. */
class Speaker(private val usage: Int = AudioAttributes.USAGE_MEDIA) {
    private class Run { @Volatile var on = true }
    private var run: Run? = null
    fun start(s: Synth, seconds: Double = Double.POSITIVE_INFINITY) {
        stop(); val me = Run(); run = me
        Thread({
            val b = FloatArray(2400); var n = 0L; val end = seconds * 48000; var tries = 0
            // Android's audio service can restart in the night: build the player again and carry on (a chime gives up after 3)
            while (me.on && n < end && (end.isInfinite() || tries++ < 3)) {
                val size = maxOf(Player.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT), 4800 * 4)
                val t = try { Player.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(size).build() } catch (_: Exception) { null }
                try { if (t != null) { t.play(); while (me.on && n < end) { s.render(b); if (t.write(b, 0, b.size, Player.WRITE_BLOCKING) < 0) break; n += b.size }; if (me.on) t.stop() } } catch (_: IllegalStateException) {} finally { t?.release() }
                if (me.on && n < end) Thread.sleep(1000)
            }
        }, "lullo-speaker").apply { priority = Thread.MAX_PRIORITY; isDaemon = true; start() }
    }
    fun stop() { run?.on = false; run = null }
}
