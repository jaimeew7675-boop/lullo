package app.lullo.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.lullo.Clock
import app.lullo.AndroidHost
import app.lullo.Permissions
import app.lullo.core.Invite
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.QRCodeReader
import org.webrtc.*

/** The live picture. It draws straight from the video decoder; nothing is kept. */
class PictureState { internal var renderer: EglRenderer? = null; var ratio by mutableFloatStateOf(16f / 9)
    /** The current frame, for a photo the caregiver asked for. */
    fun photo(done: (Bitmap?) -> Unit) { val r = renderer ?: return done(null); val main = Handler(Looper.getMainLooper()); r.addFrameListener({ b -> main.post { done(b) } }, 1f) }
}
@Composable fun Picture(relay: AndroidHost.Relay, egl: () -> EglBase.Context, m: Modifier = Modifier, state: PictureState = remember { PictureState() }, brightness: Int = 100, contrast: Int = 100, mirror: Boolean = false) {
    AndroidView({ ctx -> TextureView(ctx).apply {
        val main = Handler(Looper.getMainLooper()); val sink = object : VideoSink { var w = 0; var h = 0
            override fun onFrame(f: VideoFrame) { state.renderer?.onFrame(f); if (f.rotatedWidth != w || f.rotatedHeight != h) { w = f.rotatedWidth; h = f.rotatedHeight; val r = w.toFloat() / h; main.post { state.ratio = r } } } }
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { val r = EglRenderer("lullo-picture"); r.init(egl(), EglBase.CONFIG_PLAIN, GlRectDrawer()); r.setMirror(mirror); r.setLayoutAspectRatio(w.toFloat() / h); r.createEglSurface(s); state.renderer = r; relay.to = sink }
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { state.renderer?.setLayoutAspectRatio(w.toFloat() / h) }
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { if (relay.to === sink) relay.to = null; val r = state.renderer; state.renderer = null; r?.releaseEglSurface { s.release() }; r?.release(); return r == null }
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
        } } }, m.semantics { contentDescription = "Live picture of the nursery" }, update = { v ->
        val c = contrast / 100f; val b = brightness / 100f; val k = c * b; val o = 128 * (1 - c)
        v.setLayerPaint(if (brightness == 100 && contrast == 100) null else Paint().apply { colorFilter = ColorMatrixColorFilter(floatArrayOf(k, 0f, 0f, 0f, o, 0f, k, 0f, 0f, o, 0f, 0f, k, 0f, o, 0f, 0f, 0f, 1f, 0f)) })
    })
}

/** Saves a photo to this phone's gallery. */
fun savePhoto(ctx: Context, b: Bitmap, now: Long): Boolean = try {
    val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "lullo-$now.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Lullo") }
    val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!; ctx.contentResolver.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
} catch (_: Exception) { false }

/** Reads an invitation's QR code with the camera. Frames are looked at in memory and dropped. */
object Qr {
    fun image(text: String): Bitmap { val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3)); val px = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) Color.BLACK else Color.WHITE }; return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888) }
    fun read(luma: ByteArray, w: Int, h: Int): String? = try { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(luma, w, h, 0, 0, w, h, false))), mapOf(DecodeHintType.TRY_HARDER to true)).text } catch (_: ReaderException) { null }
}
@Composable fun QrImage(text: String, size: Dp = 220.dp) { val b = remember(text) { Qr.image(text).asImageBitmap() }; Image(b, "QR code with the invitation. Scan it with the other phone.", Modifier.size(size).background(androidx.compose.ui.graphics.Color.White), filterQuality = FilterQuality.None) }

@Composable fun Scanner(found: (Invite) -> Unit) {
    val ctx = LocalContext.current; var allowed by remember { mutableStateOf(Permissions.has(ctx, Manifest.permission.CAMERA)) }; val relay = remember { AndroidHost.Relay() }; val got by rememberUpdatedState(found); var wrong by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    if (!allowed) { Btn("Scan with the camera", Modifier.fillMaxWidth(), "qr", main = true) { ask.launch(Manifest.permission.CAMERA) }; return }
    val egl = remember { try { EglBase.create() } catch (_: Throwable) { null } }
    if (egl == null) { Txt("This device’s camera can’t be opened here. Type the codes instead.", mute = true); return }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper()); var at = 0L; var done = false; val names = Camera2Enumerator(ctx).let { e -> e.deviceNames.sortedBy { if (e.isBackFacing(it)) 0 else 1 } }
        val texture = SurfaceTextureHelper.create("lullo-scan", egl.eglBaseContext); val cam = names.firstOrNull()?.let { Camera2Enumerator(ctx).createCapturer(it, null) }
        cam?.initialize(texture, ctx, object : CapturerObserver { override fun onCapturerStarted(ok: Boolean) {}; override fun onCapturerStopped() {}
            override fun onFrameCaptured(f: VideoFrame) { relay.onFrame(f); val t = Clock.now(); if (done || t - at < 250) return; at = t
                val i = f.buffer.toI420() ?: return; val y = ByteArray(i.width * i.height); for (r in 0 until i.height) { i.dataY.position(r * i.strideY); i.dataY.get(y, r * i.width, i.width) }; val s = Qr.read(y, i.width, i.height); i.release()
                if (s != null) main.post { val v = Invite.parse(s); if (v == null) wrong = true else if (!done) { done = true; got(v) } } } })
        cam?.startCapture(1280, 720, 15)
        onDispose { try { cam?.stopCapture() } catch (_: InterruptedException) {}; cam?.dispose(); texture?.dispose(); egl.release() }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Fixed.black), Alignment.Center) { val s = remember { PictureState() }; Picture(relay, { egl.eglBaseContext }, Modifier.aspectRatio(s.ratio), s) }
    Txt(if (wrong) "That code isn’t a Lullo invitation. Point the camera at the code on the nursery screen." else "Point the camera at the code on the nursery screen.", mute = true, small = true)
}
/** Groups a code in fours so it is easy to read out. */
fun fours(s: String) = s.chunked(4).joinToString(" ")
fun shortId(id: String) = if (id.length >= 8) id.take(4) + "-" + id.substring(4, 8) else id
