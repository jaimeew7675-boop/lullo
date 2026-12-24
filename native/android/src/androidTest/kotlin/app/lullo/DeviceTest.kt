package app.lullo

import android.Manifest
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.security.keystore.KeyInfo
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.lullo.core.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.net.URI
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey

/** Android's own key store and database, as the app uses them. */
class StorageTest {
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun theDeviceKeyStaysSignsAndCannotBeCopied() {
        val a = "lullo-test-key"; val k = KeystoreKey(a); try {
            assertEquals(k.publicKey, KeystoreKey(a).publicKey); val m = "hello".toByteArray(); val s = k.sign(m)!!; assertEquals(64, s.size)
            assertTrue(JvmCrypto.verify(Codec.unb64u(k.publicKey)!!, s, m)); assertFalse(JvmCrypto.verify(Codec.unb64u(k.publicKey)!!, s, "hullo".toByteArray()))
            val p = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(a, null) as PrivateKey; assertNull("the key can't be read out", p.encoded)
            Log.i("LULLO", "key security level: ${KeyFactory.getInstance(p.algorithm, "AndroidKeyStore").getKeySpec(p, KeyInfo::class.java).let { if (android.os.Build.VERSION.SDK_INT >= 31) it.securityLevel else -9 }}")
        } finally { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(a) }
    }
    @Test fun theVaultOpensAgainAndRefusesChanges() { val d = File(ctx.cacheDir, "v${System.nanoTime()}").apply { mkdirs() }; val x = Vault(d).seal("café 🌙"); assertEquals("café 🌙", Vault(d).open(x)); x[x.size - 1] = (x[x.size - 1].toInt() xor 1).toByte(); assertNull(Vault(d).open(x)); d.deleteRecursively() }
}

/** Passes signalling messages between hosts in this process, in place of a pairing server. Everything else is real. */
private class Board { private val main = Handler(Looper.getMainLooper()); class Line(val peer: String, val text: (String) -> Unit); private val lines = HashMap<String, Line>(); private val ids = HashMap<Pair<Any, Int>, Line>()
    fun open(h: Any, id: Int, url: String, text: (String) -> Unit) { val l = Line(URI(url).query.split('&').first { it.startsWith("id=") }.substring(3), text); lines[l.peer] = l; ids[h to id] = l; main.post { text("""{"type":"OPEN"}""") } }
    fun send(h: Any, id: Int, t: String) { val from = ids[h to id] ?: return; val j = Wire.json.parseToJsonElement(t) as JsonObject; val to = lines[j.s("dst")] ?: return; val x = JsonObject(j + ("src" to JsonPrimitive(from.peer))).toString(); main.post { to.text(x) } }
    fun close(h: Any, id: Int) { ids.remove(h to id)?.let { if (lines[it.peer] === it) lines.remove(it.peer) } } }
private class LocalPhone(ctx: Context, files: Files, val b: Board, e: () -> Engine) : AndroidHost(ctx, files, e) {
    override fun wsOpen(id: Int, url: String, origin: String?) = b.open(this, id, url) { core.onWsText(id, it) }; override fun wsSend(id: Int, text: String) = b.send(this, id, text); override fun wsClose(id: Int) = b.close(this, id)
    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, done: (Int, String?) -> Unit) = ui { done(0, null) } }
/** The real camera, microphone, speaker and database; the room can be made to cry. */
private class LocalRoom(ctx: Context, files: Files, v: Vault, val b: Board, e: () -> Engine) : NurseryDevice(ctx, files, v, e) { @Volatile var crying = false; @Volatile var peak = 0f; private var n = 0L
    override fun heard(x: FloatArray, n: Int) { for (i in 0 until n) peak = maxOf(peak, kotlin.math.abs(x[i])); for (i in 0 until n) { val t = 2 * Math.PI * this.n++ / 48000; x[i] = if (crying) (.3 * kotlin.math.sin(450 * t) + .2 * kotlin.math.sin(900 * t)).toFloat() else (.002 * Math.random()).toFloat() }; super.heard(x, n) }
    override fun wsOpen(id: Int, url: String, origin: String?) = b.open(this, id, url) { core.onWsText(id, it) }; override fun wsSend(id: Int, text: String) = b.send(this, id, text); override fun wsClose(id: Int) = b.close(this, id)
    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, done: (Int, String?) -> Unit) = ui { done(0, null) } }

/** A nursery and the real app in one process, over real WebRTC, with Android's camera, service and notifications. */
class SessionTest {
    @get:Rule(order = 0) val allow: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, *(if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()))
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx: Context get() = ins.targetContext; private val main = Handler(Looper.getMainLooper()); private lateinit var app: Lullo; private lateinit var room: LocalRoom; private lateinit var nursery: Nursery; private var on = true
    private fun <T> onMain(f: () -> T): T { var r: Result<T>? = null; ins.runOnMainSync { r = runCatching(f) }; return r!!.getOrThrow() }
    private fun until(what: String, s: Int = 30, f: () -> Boolean) { val end = System.currentTimeMillis() + s * 1000; while (!onMain(f)) { if (System.currentTimeMillis() > end) fail("$what (state: ${onMain { app.watcher()?.state?.let { "${it.link} ${it.word} ${it.message}" } }}, nursery: ${onMain { nursery.notes.takeLast(4) }})"); Thread.sleep(100) } }
    private fun sh(c: String) = ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(c)).bufferedReader().use { it.readText() }
    private fun shot(n: String) { val d = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return; val b = ins.uiAutomation.takeScreenshot() ?: return; File(d, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun notes() = ctx.getSystemService(NotificationManager::class.java).activeNotifications.map { it.notification.extras.getString("android.title") ?: "" }

    @Before fun start() {
        val b = Board(); val v = Vault(javax.crypto.spec.SecretKeySpec(ByteArray(32) { 5 }, "AES")); ctx.noBackupFilesDir.listFiles()?.filter { it.name == "lullo" || it.name.startsWith("care.db") }?.forEach { it.deleteRecursively() }
        val e1 by lazy { Engine(ctx, true) }; val e2 by lazy { Engine(ctx, false) }
        LulloApp.make = { c -> object : Parts { override val files = Files(c, v); override fun key(slot: Int) = KeystoreKey("lullo-t$slot"); override fun host(slot: Int) = LocalPhone(c, files, b) { e1 }; override fun nursery() = null } }
        onMain { LulloApp.instance.open(); app = LulloApp.now!!
            val d = object : android.content.ContextWrapper(ctx) { override fun getNoBackupFilesDir() = File(ctx.cacheDir, "room").apply { mkdirs() } }; File(ctx.cacheDir, "room").deleteRecursively(); room = LocalRoom(d, Files(d, v), v, b) { e2 }; nursery = Nursery(room, KeystoreKey("lullo-troom"), JvmCrypto, {}, "10.0.0"); nursery.site = "https://lullo.invalid/"; room.core = nursery; room.nursery = nursery; room.begin(); nursery.start()
            main.post(object : Runnable { override fun run() { if (!on) return; nursery.tick(); nursery.state.asking.forEach { nursery.accept(it.rid) }; main.postDelayed(this, 100) } }) }
    }
    @After fun end() { onMain { on = false; app.unwatch(); nursery.stop(); room.end() } }
    private fun pair(role: String = "owner") { onMain { app.join(Invite.parse(nursery.invite(role).link)!!) }; until("connected", 40) { app.watcher()!!.client.auth } }

    @Test fun pictureSoundAndHealthFromTheRealCamera() {
        pair(); until("live picture", 40) { app.watcher()!!.state.live }; until("camera and microphone reported working") { app.watcher()!!.client.state.health?.let { it.i("cam") == 1 && it.i("mic") == 1 } == true }; until("quiet") { app.watcher()!!.state.word == "Quiet" }
        val f = java.util.concurrent.atomic.AtomicInteger(); val was = app.watcher()!!.media!!.screen.to; var size = ""; app.watcher()!!.media!!.screen.to = org.webrtc.VideoSink { size = "${it.rotatedWidth}×${it.rotatedHeight}"; f.incrementAndGet(); was?.onFrame(it) }; Thread.sleep(5000); Log.i("LULLO", "decoded frames in 5 s: ${f.get()}, $size, loudest microphone sample ${room.peak}"); assertTrue("${f.get()} frames in 5 s", f.get() >= 10); app.watcher()!!.media!!.screen.to = was
        ui.onAllNodesWithText("Quiet", substring = true).onFirst().assertExists(); shot("home"); assertTrue(sh("dumpsys activity services app.lullo.monitor.test").contains("isForeground=true"))
    }
    @Test fun alarmsWithTheScreenOffAndThePhoneDozing() {
        pair(); until("live") { app.watcher()!!.state.live }; ins.uiAutomation.performGlobalAction(GLOBAL_ACTION_HOME); Thread.sleep(1500); sh("input keyevent KEYCODE_SLEEP"); sh("dumpsys battery unplug"); sh("cmd deviceidle force-idle")
        try { Thread.sleep(15000); assertTrue("still connected while dozing", onMain { app.watcher()!!.client.auth }); room.crying = true; until("alarm", 25) { app.alerts.last == (1 to Alarm.CRY) }; Thread.sleep(500); assertTrue("${notes()}", notes().any { it.contains("Crying") })
            room.crying = false; onMain { on = false; nursery.stop(); room.end() }; until("lost alarm", 30) { app.alerts.last == (1 to Alarm.LOST) }; Thread.sleep(500); assertTrue("${notes()}", notes().any { it.contains("onnection") }) }
        finally { sh("cmd deviceidle unforce"); sh("dumpsys battery reset"); sh("input keyevent KEYCODE_WAKEUP"); sh("wm dismiss-keyguard"); Thread.sleep(1000); shot("lock") }
    }
    @Test fun careReachesTheNurserysDatabase() { pair(); until("care ready") { app.watcher()!!.client.care.ready }; assertTrue(onMain { app.watcher()!!.act { care.put(obj("id" to "", "k" to "bottle", "t" to care.now(), "mk" to "formula", "ml" to 90)) } }); until("saved") { app.watcher()!!.client.care.waiting == 0 && room.db.all().any { it.contains("formula") } }
        ui.onAllNodesWithText("Care").onLast().performClick(); ui.waitForIdle(); shot("care") }
    @Test fun audioOnlyStopsTheVideo() { pair(); until("live") { app.watcher()!!.state.live }; onMain { app.prefs.set("q1", "audio"); app.watcher()!!.act { quality("audio") } }; Thread.sleep(3000); val n = java.util.concurrent.atomic.AtomicInteger(); app.watcher()!!.media!!.screen.to = org.webrtc.VideoSink { n.incrementAndGet() }; Thread.sleep(3000); assertTrue("${n.get()} frames", n.get() <= 1); assertTrue(onMain { app.watcher()!!.client.auth }) }
    @Test fun aRemovedPhoneIsCutOff() { pair("parent"); val me = app.watcher()!!.client.me; onMain { nursery.remove(me) }; until("cut off") { !app.watcher()!!.client.auth } }
    /** Memory and processor time of a nursery and a phone together in one app, on an emulator without a graphics chip: for comparing versions, not a phone's battery use. */
    @Test fun steadyUseOfMemoryAndProcessor() {
        fun use(what: String, sec: Int): Int { Runtime.getRuntime().gc(); val c = android.os.Process.getElapsedCpuTime(); Thread.sleep(sec * 1000L); val m = android.os.Debug.MemoryInfo(); android.os.Debug.getMemoryInfo(m); val th = Thread.getAllStackTraces().size
            Log.i("LULLO", "use, $what: ${(android.os.Process.getElapsedCpuTime() - c) / (sec * 10)}% of one processor, ${m.totalPss / 1024} MB, $th threads"); return m.totalPss / 1024 }
        pair(); until("live") { app.watcher()!!.state.live }; Thread.sleep(5000); val first = use("picture and sound", 30)
        ins.uiAutomation.performGlobalAction(GLOBAL_ACTION_HOME); Thread.sleep(13000); use("in the background, sound only", 30); assertTrue("still connected", onMain { app.watcher()!!.client.auth })
        // the line drops and comes back 6 times: nothing may pile up
        repeat(6) { onMain { app.watcher()!!.client.stop(); app.watcher()!!.client.resume() }; until("back ${it + 1}", 40) { app.watcher()!!.client.auth }; Thread.sleep(2000) }
        val last = use("after 6 reconnections", 15); assertTrue("memory grew from $first to $last MB", last < first + 80)
    }
}
