package app.lullo

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Rational
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.lullo.core.Invite
import app.lullo.ui.Hands
import app.lullo.ui.Root
import java.io.File

class MainActivity : ComponentActivity() {
    private var small by mutableStateOf(false)
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); enableEdgeToEdge(); if (saved == null) open(intent)
        val hands = Hands({ pip() }, ::share, { t -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null)) }, ::print,
            { u -> try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))) } catch (_: android.content.ActivityNotFoundException) {} }, { b -> window.attributes = window.attributes.apply { screenBrightness = b ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } },
            { on -> WindowCompat.getInsetsController(window, window.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars()) } })
        setContent {
            val app = (application as LulloApp).lullo; val awake = app != null && (app.nursery != null || app.prefs.awake && app.watchers.any { it.watching })
            LaunchedEffect(awake) { if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            val live = app?.nursery == null && app?.watcher()?.state?.live == true
            LaunchedEffect(live) { if (Build.VERSION.SDK_INT >= 31) try { setPictureInPictureParams(params(live)) } catch (_: IllegalStateException) {} }
            Root(app, hands, small) { (application as LulloApp).open() }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); open(intent) }
    /** An invitation link, or a tap on a notification or the widget. */
    private fun open(i: Intent?) { val app = LulloApp.now ?: return; val u = i?.data?.toString(); if (u != null) { Invite.parse(u)?.let { app.invite = it }; i.data = null }; val s = i?.getIntExtra("slot", 0) ?: 0; if (s in 1..Lullo.SLOTS && app.watcher(s) != null) { app.grid = false; app.look(s) } }
    override fun onStart() { super.onStart(); LulloApp.now?.alerts?.onScreen = true }
    override fun onStop() { super.onStop(); LulloApp.now?.let { it.alerts.onScreen = false; it.snapshot(); (it.parts.files).flush() } }

    private fun params(auto: Boolean) = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(auto) }.build()
    private fun pip() { try { enterPictureInPictureMode(params(true)) } catch (_: IllegalStateException) {} }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) { super.onPictureInPictureModeChanged(on, c); small = on }

    /** Hands one file to an app the caregiver picks. Older shared files are deleted first. */
    private fun share(name: String, mime: String, text: String) { val d = File(cacheDir, "share"); d.deleteRecursively(); d.mkdirs(); val f = File(d, name); f.writeText(text); val u = FileProvider.getUriForFile(this, "$packageName.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(name, u) }, null)) }
    private var page: WebView? = null
    /** Prints a report made on this phone: no scripts, no network. */
    private fun print(title: String, html: String) { val v = WebView(this); v.settings.javaScriptEnabled = false; v.settings.blockNetworkLoads = true; page = v
        v.webViewClient = object : WebViewClient() { override fun onPageFinished(w: WebView, u: String?) { getSystemService(PrintManager::class.java).print(title, w.createPrintDocumentAdapter(title), PrintAttributes.Builder().build()); page = null } }; v.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }
}
