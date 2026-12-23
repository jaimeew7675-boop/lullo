package app.lullo

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import app.lullo.core.*
import kotlinx.serialization.json.*
import java.io.File
import java.util.TimeZone

/** The time; the tests move it by hand. */
object Clock { internal var source: () -> Long = System::currentTimeMillis; fun now() = source() }
/** A host that reports back to one session. */
interface Wired { var core: Endpoint }
/** What differs between a real phone and the tests: keys, storage and connections. */
interface Parts {
    fun key(slot: Int): DeviceKey
    fun host(slot: Int): Host
    fun nursery(): NurseryHost?
    val files: Files
}

/** Choices that belong to this device (`lullo-prefs`). Anything unknown reads as the default. */
class Prefs(private val files: Files) {
    private var j by mutableStateOf(try { files.load("prefs")?.let { Wire.json.parseToJsonElement(it) as? JsonObject } } catch (_: Exception) { null } ?: JsonObject(emptyMap()))
    private fun one(k: String, vararg v: String) = j.s(k).takeIf { it in v } ?: v[0]
    private fun on(k: String, d: Boolean = true) = if (k in j) j.b(k) else d
    fun set(k: String, v: Any?) { j = JsonObject(if (v == null) j - k else j + (k to el(v))); files.save("prefs", j.toString()) }
    fun reset() { val keep = setOf("name", "favs", "role", "watch", "ntfy", "cams"); j = JsonObject(j.filterKeys { it in keep }); files.save("prefs", j.toString()) }
    val theme get() = one("theme", "system", "light", "dark", "night"); val text get() = one("text", "m", "l", "xl"); val compact get() = on("compact", false); val still get() = on("still", false)
    val clock get() = one("clock", "auto", "12", "24"); val start get() = one("start", "home", "monitor", "soothe", "care")
    val oz get() = on("oz", false); val lb get() = on("lb", false); val inches get() = on("in", false)
    val name get() = j.s("name").ifBlank { "Phone" }
    val chime get() = on("chime"); val moves get() = on("moves"); val fuss get() = on("fuss", false); /** Keep this phone's screen on while watching; monitoring carries on either way. */
    val awake get() = on("awake", false)
    fun bright(slot: Int) = (j.n("vb$slot") ?: 100.0).toInt().coerceIn(50, 250); fun contrast(slot: Int) = (j.n("vc$slot") ?: 100.0).toInt().coerceIn(50, 200)
    val favourites get() = j.a("favs").mapNotNull { (it as? JsonPrimitive)?.content }.filter { k -> Words.item(k) != null }
    val hidden get() = j.a("hidden").mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
    val order get() = (j.a("order").mapNotNull { (it as? JsonPrimitive)?.content }.filter { it in CARDS } + CARDS.keys).distinct()
    val insights get() = on("ai"); val nap get() = insights && on("aiNap"); val sooth get() = insights && on("aiSth"); val context get() = insights && on("aiCtx"); val routines get() = insights && on("aiRtn")
    fun raw(k: String) = if (k in j) j.b(k) else true
    val shift get() = j.i("shift").takeIf { it in setOf(-30, -15, 0, 15, 30) } ?: 0
    val stand get() = one("stand", "status", "meter", "video", "full", "minimal"); val standDim get() = (j.n("dim") ?: 60.0).toInt().coerceIn(15, 100); val autoDim get() = on("autoDim")
    /** nursery, watch or nothing: what to open again after a restart. */
    val role get() = one("role", "", "nursery", "watch"); val topic get() = j.s("ntfy").takeIf(Rx.topic::matches); val topicOn get() = on("ntfyOn", false)
    val quality: (Int) -> String get() = { s -> j.s("q$s").takeIf { it in Wire.QUALITY } ?: "auto" }
    fun camera(slot: Int) = j.s("cam$slot").ifBlank { "Nursery" + if (slot > 1) " $slot" else "" }
    val layout get() = one("grid", "grid", "split", "focus"); val snooze get() = j.o("snooze") ?: JsonObject(emptyMap()); val asked get() = j.a("asked").mapNotNull { (it as? JsonPrimitive)?.content }
    companion object { val CARDS = linkedMapOf("quick" to "Quick actions", "care" to "Last care", "alerts" to "Recent alerts", "sound" to "Soothing", "health" to "Nursery and connection", "ins" to "Insights", "duty" to "On duty") }
}

/** One nursery this phone watches (camera slot 1 to 4), with its own key, pairing and alarms. */
class Watcher(private val app: Lullo, val slot: Int) : Listener {
    val host = app.parts.host(slot)
    val client = Client(host, app.parts.key(slot), JvmCrypto, this, slot).also { (host as? Wired)?.core = it }
    var state by mutableStateOf(client.state); private set
    /** Changes when anything about the care diary may have, so the screens read it again. */
    var diary by mutableStateOf(""); private set
    var note by mutableStateOf<Pair<Long, String>?>(null)
    val levels = ArrayDeque<Double>()
    val media get() = host as? AndroidHost
    var listening by mutableStateOf(true); private set
    /** Lets the picture rest while nobody can see it: sound, state and alarms carry on, battery and data are saved. */
    private var unseen = 0L
    fun show(on: Boolean) { val t = Clock.now(); if (on) unseen = 0 else if (unseen == 0L) unseen = t; val m = app.prefs.quality(slot).let { if (!on && t - unseen > 10000) "audio" else it }; if (watching && client.auth && client.qualityWanted != m && (on || t - unseen > 10000)) client.quality(m) }
    fun listen(on: Boolean) { listening = on; media?.listening = on }
    val watching get() = state.link != Link.IDLE
    fun apply() { val p = app.prefs; client.name = p.name; client.alertsOn = p.chime; client.moveAlerts = p.moves; client.infra = app.infra; client.ownRelay = app.relay }
    fun tick() { if (watching) client.second() }
    override fun changed() { val was = state; state = client.state; refresh(); if (state.levelAt != was.levelAt) { levels.addLast(state.level); if (levels.size > 60) levels.removeFirst() }
        if (was.link != Link.CONNECTED && state.link == Link.CONNECTED) app.connected(this); if (was.word != state.word || was.since != state.since) app.snapshot() }
    fun refresh() { val c = client.care; diary = "${c.version} ${c.waiting} ${c.conflicts.size} ${c.baby} ${c.babies.size} ${c.ready} ${client.role}" }
    /** A change made on this phone, shown at once. */
    fun <T> act(f: Client.() -> T): T { val r = client.f(); changed(); return r }
    override fun alarm(kind: Alarm) = app.alerts.raise(this, kind)
    override fun calm(kind: Alarm) = app.alerts.clear(this, kind)
    override fun message(text: String) { note = Clock.now() to text }
}

/** The whole app: which role this device has, its sessions, preferences and alerts. Everything here runs on the main thread. */
class Lullo(val ctx: Context, val parts: Parts) {
    companion object { const val SLOTS = 4 }
    val files = parts.files
    val prefs = Prefs(files)
    val alerts = Alerts(this)
    var infra by mutableStateOf<Infra?>(null); private set
    val watchers = mutableStateListOf<Watcher>()
    var current by mutableIntStateOf(1)
    /** All cameras on one screen. */
    var grid by mutableStateOf(false)
    /** The family's own relay (TURN) server, kept on this device only. */
    val relay: IceServer? get() = try { files.load("relay")?.let { Wire.json.parseToJsonElement(it) as? JsonObject }?.let { IceServer(listOf(it.s("u")), it.s("n"), it.s("p")) } } catch (_: Exception) { null }
    var nursery by mutableStateOf<Nursery?>(null); private set
    var room by mutableStateOf<NurseryState?>(null); private set
    var device: NurseryHost? = null; private set
    /** An invitation opened from a link, waiting for the person to confirm it. */
    var invite by mutableStateOf<Invite?>(null)
    var push by mutableStateOf("")
    /** The time the screens show, moved on once a second while Lullo runs. */
    var now by mutableLongStateOf(Clock.now())
    val zone: (Long) -> Long = { TimeZone.getDefault().getOffset(it).toLong() }
    val days = Days(zone)
    val words: Words get() = Words(days, Units(prefs.oz, prefs.lb, prefs.inches, when (prefs.clock) { "24" -> true; "12" -> false; else -> android.text.format.DateFormat.is24HourFormat(ctx) }))
    private val main = Handler(Looper.getMainLooper()); private var beat = 0; private var going = false
    private val site = BuildConfig.SITE

    init {
        if (files.load("sv") == null) files.save("sv", "1")
        infra = Infra.parse(files.load("infra"), origin()); for (s in 1..SLOTS) if (files.load(if (s == 1) "pair" else "s$s-pair") != null) watchers.add(Watcher(this, s)); config()
    }
    private fun origin() = site.substringBefore('/', "").let { android.net.Uri.parse(site).let { u -> "${u.scheme}://${u.authority}" } }
    /** Where Lullo's servers are, from the same file the web app reads; the last answer is kept for a start without internet. */
    private fun config() { val h = watchers.firstOrNull()?.host ?: parts.host(1); h.http("GET", site + "lullo-config.json", emptyMap(), null) { c, t -> if (c != 200 || t == null || t.length > 4000) return@http; files.save("infra", t); infra = Infra.parse(t, origin()); watchers.forEach { it.apply() }; nursery?.infra = infra; Push.start(this) } }

    /** Runs the watchdogs ten times a second while this device watches or is the nursery. */
    private val loop = object : Runnable { override fun run() { if (!going) return; beat++; nursery?.let { it.tick(); (device as? NurseryDevice)?.let { d -> if (beat % 10 == 0) d.check() } }; if (beat % 10 == 0) { now = Clock.now(); watchers.toList().forEach { it.tick(); it.show(alerts.onScreen && (grid || it.slot == current)) } }; main.postDelayed(this, 100) } }
    private fun pace() { val need = nursery != null || watchers.any { it.watching }; if (need && !going) { going = true; main.removeCallbacks(loop); main.postDelayed(loop, 100) } else if (!need) going = false; MonitorService.sync(this, need) }

    // ---- caregiver ----
    fun watcher(slot: Int = current) = watchers.firstOrNull { it.slot == slot }
    /** Free camera slot for another nursery, or null when all four are used. */
    fun free() = (1..SLOTS).firstOrNull { s -> watchers.none { it.slot == s && it.client.pairedRoom != null } }
    fun join(i: Invite, slot: Int = watchers.firstOrNull { it.client.pairedRoom == i.room }?.slot ?: free() ?: current) {
        val w = watcher(slot) ?: Watcher(this, slot).also { watchers.add(it) }; w.apply(); w.client.join(i); look(slot); prefs.set("role", "watch"); invite = null; pace()
    }
    fun watch() { for (w in watchers) { w.apply(); if (!w.watching) w.client.resume() }; look(current); if (watcher()?.watching != true) watchers.firstOrNull { it.watching }?.let { look(it.slot) }; prefs.set("role", "watch"); pace() }
    /** Look at another camera. Its sound comes with it; alarms from every camera carry on. */
    fun look(slot: Int) { val on = watcher()?.listening ?: true; current = slot; watchers.forEach { it.listen(it.slot == slot && on) } }
    fun unwatch() { for (w in watchers) { alerts.clear(w); w.client.stop() }; prefs.set("role", null); pace(); snapshot() }
    /** Forget one nursery: its pairing, key use, care copy and alerts. */
    fun forget(w: Watcher) { if (w.client.pushRegistered) w.client.unregisterPush(); alerts.clear(w); w.client.forget(); watchers.remove(w); files.wipe(if (w.slot == 1) "care-" else "s${w.slot}-"); current = watchers.firstOrNull()?.slot ?: 1; if (watchers.isEmpty()) prefs.set("role", null); pace(); snapshot() }
    fun connected(w: Watcher) { if (w.client.can("push")) { w.client.topic(if (prefs.topicOn) prefs.topic else null); Push.register(this, w) } }

    // ---- nursery ----
    fun startNursery(): Boolean {
        if (nursery != null) return true; unwatch(); val d = parts.nursery() ?: return false; device = d
        val n = Nursery(d, parts.key(0), JvmCrypto, { room = nursery?.state }, BuildConfig.VERSION_NAME); nursery = n; n.infra = infra; n.site = site
        (d as? Wired)?.core = n; (d as? NurseryDevice)?.let { it.nursery = n; MonitorService.sync(this, true); it.begin() }
        n.start(); room = n.state; prefs.set("role", "nursery"); pace(); return true
    }
    fun stopNursery() { val n = nursery ?: return; n.stop(); (device as? NurseryDevice)?.end(); nursery = null; room = null; device = null; prefs.set("role", null); pace() }

    /** What the home-screen widget shows; it says when it was true and never claims to be live. */
    fun snapshot() { val w = watchers.firstOrNull { it.watching } ?: watchers.firstOrNull(); val s = w?.state; val now = Clock.now(); val c = w?.client?.care; val lf = if (w != null && w.client.role != "viewer") c?.last("feed", "breast", "bottle") else null
        files.save("widget", if (w == null) null else obj("on" to w.watching, "word" to s!!.word, "tone" to s.tone, "at" to now, "since" to s.since, "feed" to lf?.l("t"), "name" to prefs.camera(w.slot)).toString()); LulloWidget.refresh(ctx) }

    /** Deletes everything Lullo keeps on this device, keys included. */
    fun wipe() { stopNursery(); watchers.toList().forEach { if (it.client.pushRegistered) it.client.unregisterPush(); it.client.forget() }; watchers.clear(); unwatch(); files.wipe(""); LulloApp.erase(ctx); LulloWidget.refresh(ctx) }

    /** Measurements for troubleshooting: no codes, keys, names, topics or care entries. */
    fun diagnostics(): String = buildString {
        fun yes(b: Boolean) = if (b) "yes" else "no"
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        appendLine("Lullo for Android ${BuildConfig.VERSION_NAME}"); appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        appendLine("Role: ${prefs.role.ifEmpty { "none" }}"); for ((n, ok) in Permissions.all(ctx)) appendLine("$n: ${if (ok) "allowed" else "not allowed"}")
        appendLine("Battery optimisation off for Lullo: ${yes(pm.isIgnoringBatteryOptimizations(ctx.packageName))}; battery saver on: ${yes(pm.isPowerSaveMode)}"); appendLine("Own services: ${yes(infra != null)}; Google alerts: ${push.ifEmpty { "off" }}")
        for (w in watchers) { val s = w.state; val n = s.net; appendLine("Camera ${w.slot}: ${s.link}, role ${s.role.ifEmpty { "none" }}, nursery Lullo ${s.info?.s("ver") ?: "?"}, quality ${s.quality?.s("m") ?: "?"}"); if (n != null) appendLine("  ${if (!n.hasPath) "no path" else if (n.relayed) "relayed" else "direct"}, ${n.rttMs} ms, ${n.fps?.toInt() ?: "?"} frames/s, ${n.width}×${n.height}, ${n.kbps.toInt()} kbit/s, loss ${n.lossPct?.let { "%.1f".format(it) } ?: "?"}%"); if (s.warnings.isNotEmpty()) appendLine("  ${s.warnings.size} warning(s) showing") }
        room?.let { r -> appendLine("Nursery: online ${yes(r.online)}, camera ${r.media.cam}, microphone ${r.media.mic}, phones ${r.watching.size}, battery ${r.media.battery}%"); nursery?.notes?.takeLast(8)?.forEach { appendLine("  $it") } }
    }
}

class LulloApp : Application() {
    /** Null when this phone's secure storage couldn't be opened; the start screen then says so instead of losing anything. */
    var lullo: Lullo? by mutableStateOf(null); private set
    override fun onCreate() { super.onCreate(); instance = this; open() }
    fun open() { lullo = try { Lullo(this, make(this)) } catch (_: Exception) { null } }
    companion object {
        /** Replaced by the tests, which have no secure hardware, camera or WebRTC. */
        internal var make: (Context) -> Parts = { Phone(it) }
        lateinit var instance: LulloApp
        val now: Lullo? get() = instance.lullo
        /** The last step of "Delete all Lullo data": the care database, the vault and every key. */
        fun erase(ctx: Context) { File(ctx.noBackupFilesDir.path).listFiles()?.forEach { it.deleteRecursively() }; File(ctx.cacheDir, "share").deleteRecursively(); val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; ks.aliases().toList().filter { it.startsWith("lullo") }.forEach(ks::deleteEntry); instance.open() }
    }
}

/** The real thing: hardware keys, encrypted files and WebRTC. */
private class Phone(private val ctx: Context) : Parts {
    private val vault = Vault(ctx.noBackupFilesDir); override val files = Files(ctx, vault)
    private val phone by lazy { Engine(ctx, true) }; private val room by lazy { Engine(ctx, false) }
    override fun key(slot: Int) = KeystoreKey(if (slot == 0) "lullo-nursery" else "lullo-$slot")
    override fun host(slot: Int) = AndroidHost(ctx, files) { phone }
    override fun nursery() = NurseryDevice(ctx, files, vault) { room }
}

object Permissions {
    fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun notifications(ctx: Context) = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    fun all(ctx: Context) = listOf("Camera" to has(ctx, android.Manifest.permission.CAMERA), "Microphone" to has(ctx, android.Manifest.permission.RECORD_AUDIO), "Notifications" to notifications(ctx))
    fun settings(ctx: Context) = ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
