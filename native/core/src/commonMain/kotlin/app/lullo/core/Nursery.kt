package app.lullo.core

import kotlinx.serialization.json.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** A paired caregiver device. */
data class Device(val pk: String, val name: String, val role: String, val exp: Long, val added: Long, val last: Long)
data class NewInvite(val link: String, val room: String, val code: String, val role: String, val hours: Int, val expires: Long)
data class Asking(val rid: String, val name: String, val print: String, val role: String, val hours: Int)
data class Playing(val kind: String, val k: String, val auto: Boolean, val end: Long, val from: Long, val by: String)

/** What the nursery screen shows. */
data class NurseryState(
    val running: Boolean, val online: Boolean, val status: String, val room: String, val quiet: String, val since: Long, val level: Double, val cry: Double, val fuss: Double,
    val watching: List<String>, val devices: Map<String, Device>, val connected: Set<String>, val asking: List<Asking>, val invite: NewInvite?, val duty: String?,
    val playing: Playing?, val volume: Int, val timer: Int, val auto: Boolean, val sensitivity: Int, val lightColour: String, val light: Int,
    val media: Media, val covered: String, val warning: String, val sound: String, val babies: List<Baby>, val careEntries: Int,
)

/**
 * A device used as the nursery (index.html, "NURSERY"): the same protocol, permissions and limits, so web and native phones can
 * watch it. The platform calls [tick] ten times a second, hands over microphone samples and small brightness pictures, and
 * plays [synth]. No picture or sound is kept, and none leaves the device before the receiving phone's call is confirmed.
 */
class Nursery(private val host: NurseryHost, private val key: DeviceKey, private val verifier: Verifier, private val changed: () -> Unit, private val version: String, micRate: Int = 48000) : Endpoint {
    companion object {
        private const val MIN = 60_000L; private const val HOUR = 60 * MIN; private const val DAY = 24 * HOUR
        private const val MAXCONN = 12; private const val MAXUNAUTH = 4; private const val MAXPEND = 3; private const val INVITE = 10 * MIN; private const val TEMP = 12
        private val CHAL = longArrayOf(100, 800, 2300, 5300)
        /** The permission each message needs (`NEED`). */
        val NEED: Map<String, String> = mapOf("ctl" to "snd song stop vol timer light sens auto flip", "view" to "ping name q qm rv mfp", "talk" to "talk", "duty" to "duty", "push" to "push ptest wcap", "log" to "log unlog edlog cput cdel ctmr cmilk chack cfb",
            "hist" to "csync prof", "manage" to "cret sactl devs approve reject revoke mkinv clearlog pedit pacc").flatMap { (n, l) -> l.split(' ').map { it to n } }.toMap()
        private val CARE = setOf("csync", "cput", "cdel", "ctmr", "cmilk", "chack", "cret", "cfb"); private val DIARY = CARE + setOf("prof", "pedit", "pacc", "log", "edlog", "unlog")
        private val TEXT = mapOf("cry" to "Crying in the nursery", "rem" to "Care reminder from Lullo. Open Lullo to see it.", "rtn" to "Routine reminder from Lullo. Open Lullo to see it.", "test" to "Test alert from your nursery: locked-phone alerts are set up.")
    }
    private class Bucket(private val size: Double, private val rate: Double) { private var n = size; private var at = 0L
        fun take(t: Long): Boolean { if (at != 0L) n = min(size, n + max(0L, t - at) / 1000.0 * rate); at = t; if (n < 1) return false; n -= 1; return true } }
    private class Pc(val id: String, val peer: String, val kind: RtcKind, val at: Long) { var local = ""; var remote = ""; val early = ArrayList<JsonObject>(); var ok = false }
    private class Join(val role: String, val hours: Int, val at: Long, val rid: String)
    private class Inv(val token: String, val short: String, val role: String, val hours: Int, val exp: Long) { var used = false }
    private inner class Phone(val peer: String, val dc: String) : Reader {
        override var id = ""; override var name = ""; override var baby = ""; override var synced = false; override var open = true
        var dev: Device? = null; var pend: Join? = null; var pk = ""; var transcript = ""; var secret = ""; var tried = false; var seen = host.now(); val t0 = seen; val nonce = Codec.b64u(host.random(16)); var sent = 0
        val all = Bucket(20.0, 8.0); val ctl = Bucket(6.0, 2.0); val care = Bucket(20.0, 4.0); var drops = 0
        var call: Pc? = null; var callAt = 0L; var hear: Pc? = null; var talk = false; var talkAt = 0L; val rebuilt = ArrayList<Long>()
        var qm = ""; var old = ""; var qa = 2; var why = ""; var bad = 0; var good = 0; var need = 5; var upAt = 0L; var calmFrom = 0L; var avail: Double? = null; var noScale = false; var lastQ = ""; var caps = false
        override fun can(cap: String) = dev?.let { cap in Wire.CAN.getValue(it.role) } ?: false
        override fun tell(m: JsonObject) { if (open) { val b = m.toString().encodeToByteArray(); if (b.size < 16300) host.rtcSend(dc, b) else note("message too large: ${m.s("t")}") } }
    }

    val devices = LinkedHashMap<String, Device>()
    val care = CareStore(host, this)
    val synth = Synth()
    private val svc = Services(host, key)
    var infra: Infra? by svc::infra
    var signalOverride: String? by svc::signalOverride
    /** The Lullo site that invitation links open. */
    var site = "https://jaimeew7675-boop.github.io/lullo/"
    var ntfy = "https://ntfy.sh/"
    private val me = Auth.deviceId(key.publicKey)
    private var room = ""; private var running = false
    private var ws = 0; private var wsN = 0; private var wsUp = false; private var wsHb = 0L; private var retryAt = 0L; private var token = ""; private var status = ""
    private val phones = LinkedHashMap<String, Phone>(); private val pcs = HashMap<String, Pc>()
    private val invites = ArrayList<Inv>(); private val fails = ArrayList<Long>(); private var lockUntil = 0L
    private val later = ArrayList<Pair<Long, () -> Unit>>(); private var ticks = 0L
    // settings
    private var sens = 60; private var vol = 40; private var timer = 30; private var colour = "peach"; private var light = 0; private var auto = false; private var duty: String? = null
    private val topics = HashMap<String, String>(); private class Caps(var nt: String, var wp: String, var fuss: Boolean); private val caps = HashMap<String, Caps>()
    private val pushed = HashMap<String, JsonObject>(); private val testAt = HashMap<String, Long>(); private val tests = ArrayList<Long>(); private val fussAt = HashMap<String, Long>(); private var lastPush = 0L; private var toAll = false; private var lightAt = 0L; private var watchAt = 0L
    // monitoring
    private val detector = Detector(micRate); private val motion = Motion(); private var since = 0L; private var started = 0L; private var muteUntil = 0L; private var level = 0.0
    private val events = ArrayList<Pair<Long, String>>(); private val moves = ArrayList<Long>(); private var play: Playing? = null; private var hearing: String? = null; private var covered = ""
    internal val sound = Sounds(micRate)
    /** Security notes (no names, keys or codes), newest last. */
    val notes = ArrayList<String>()

    internal fun note(s: String) { notes.add(s); if (notes.size > 50) notes.removeAt(0) }
    internal fun touched() = changed()
    internal fun readers(): List<Reader> = authed()
    private fun authed() = phones.values.filter { it.dev != null }
    private fun now() = host.now()
    private fun after(ms: Long, f: () -> Unit) { later.add(now() + ms to f) }
    private fun json(k: String): JsonObject? = try { host.load(k)?.let { Wire.json.parseToJsonElement(it) as? JsonObject } } catch (_: Exception) { null }

    /** Starts the nursery with the pairings and settings kept on this device. */
    fun start() {
        if (running) return; running = true; val t = now(); started = t; since = t
        json("n-devs")?.forEach { (id, e) -> val d = e as? JsonObject ?: return@forEach; if (Rx.id.matches(id) && Rx.pk.matches(d.s("pk")) && d.s("role") in Wire.ROLES) devices[id] = Device(d.s("pk"), d.s("name").take(24), d.s("role"), d.l("exp"), d.l("added"), d.l("last")) }
        json("n-set")?.let { j -> sens = (j.n("sens") ?: 60.0).toInt().coerceIn(10, 100); vol = (j.n("vol") ?: 40.0).toInt().coerceIn(0, 100); timer = j.i("timer").takeIf { it in setOf(0, 15, 30, 60) } ?: 30; auto = j.b("auto"); colour = j.s("c").takeIf { it in Wire.LIGHTS } ?: "peach"; light = j.i("b").coerceIn(0, 100); duty = j.s("duty").takeIf { it in devices }
            j.o("push")?.forEach { (id, _) -> val x = j.o("push")!!.s(id); if (id in devices && Rx.topic.matches(x)) topics[id] = x }
            j.o("caps")?.forEach { (id, e) -> val c = e as? JsonObject ?: return@forEach; if (id in devices) caps[id] = Caps(c.s("nt"), c.s("wp"), c.b("f")) } }
        json("n-log")?.let { j -> j.a("ev").forEach { e -> val a = e as? JsonArray ?: return@forEach; events.add((a[0] as JsonPrimitive).double.toLong() to (a[1] as JsonPrimitive).content) }; j.a("mv").forEach { moves.add((it as JsonPrimitive).double.toLong()) } }
        events.removeAll { t - it.first > DAY }; moves.removeAll { t - it > DAY }; if (events.isNotEmpty() && events.last().second != "quiet") events.add(t to "quiet")
        room = host.load("n-code")?.takeIf(Rx.room::matches) ?: newRoom(); synth.volume(vol); care.open(); sound.open(); connect(); changed()
    }
    /** Turns the nursery off: phones are told nothing is watching any more, and the "nursery vanished" alert is cancelled. */
    fun stop() {
        if (!running) return; watch(false); stopPlay(true); running = false; for (p in phones.values.toList()) drop(p); for (c in pcs.values.toList()) close(c); if (ws != 0) host.wsClose(ws); ws = 0; wsUp = false; host.hear(null); later.clear(); saveLog(); changed()
    }
    private fun newRoom() = Codec.code(12, host::random).also { host.save("n-code", it) }
    private fun saveDevs() = host.save("n-devs", JsonObject(devices.mapValues { (_, d) -> obj("pk" to d.pk, "name" to d.name, "role" to d.role, "exp" to d.exp, "added" to d.added, "last" to d.last) }).toString())
    private fun saveSet() = host.save("n-set", obj("sens" to sens, "vol" to vol, "timer" to timer, "auto" to auto, "c" to colour, "b" to light, "duty" to duty, "push" to JsonObject(topics.mapValues { el(it.value) }), "caps" to JsonObject(caps.mapValues { (_, c) -> obj("nt" to c.nt, "wp" to c.wp, "f" to c.fuss) })).toString())
    private fun saveLog() = host.save("n-log", obj("ev" to events.map { listOf(it.first, it.second) }, "mv" to moves).toString())

    // ---- signalling ----
    private fun connect() {
        if (!running) return; retryAt = 0
        if (svc.renewIce { connect() }) return
        if (ws != 0) host.wsClose(ws); wsUp = false; ws = ++wsN; if (token.isEmpty()) token = Codec.code(12, host::random).lowercase()
        val (url, origin) = svc.signalUrl(Auth.peerId(room), token); host.wsOpen(ws, url, origin); changed()
    }
    override fun onWsText(id: Int, text: String) {
        if (id != ws || text.length > 200_000) return
        val m = try { Wire.json.parseToJsonElement(text) } catch (_: Exception) { return } as? JsonObject ?: return
        val src = m.s("src"); val p = m.o("payload"); val c = p?.s("connectionId")?.let(pcs::get)?.takeIf { it.peer == src }
        when (m.s("type")) {
            "OPEN" -> { wsUp = true; wsHb = now(); status = ""; for (x in authed()) if (x.call == null) call(x); changed() }
            "ID-TAKEN" -> again("Waiting for an earlier session to release this code…", 8000)
            "ERROR", "INVALID-KEY" -> if (p?.s("msg")?.contains("lullo-bound") == true) { room = newRoom(); invites.clear(); again("This room address belongs to another device key. Making a new one; phones need a new invite.", 500) } else again("Offline. Retrying…", 5000)
            "OFFER" -> if (p != null) offer(src, p)
            "ANSWER" -> if (c != null && c.kind == RtcKind.SEND && c.remote.isEmpty()) p.o("sdp")?.s("sdp")?.takeIf { it.isNotEmpty() }?.let { c.remote = it; host.rtcRemote(c.id, "answer", it); bind(c) }
            "CANDIDATE" -> if (c != null) p.o("candidate")?.let { host.rtcCandidate(c.id, it.s("candidate"), it.s("sdpMid").ifEmpty { null }, it.i("sdpMLineIndex")) }
        }
    }
    private fun again(why: String, ms: Long) { status = why; host.wsClose(ws); ws = 0; wsUp = false; retryAt = now() + ms; changed() }
    /** Losing the signalling server never ends a live session (F26); only signalling is reopened. */
    override fun onWsClosed(id: Int) { if (id == ws) again(if (authed().isEmpty()) "Offline. Retrying…" else "Can’t reach the pairing server. Phones already connected keep watching. Retrying…", 3000) }
    private fun ws(type: String, dst: String, payload: JsonObject) { if (wsUp) host.wsSend(ws, obj("type" to type, "payload" to payload, "dst" to dst).toString()) }

    private fun offer(src: String, p: JsonObject) {
        val id = p.s("connectionId"); val sdp = p.o("sdp")?.s("sdp") ?: return; if (!Rx.conn.matches(id) || id.length > 64 || id in pcs || src.length > 64) return
        if (p.s("type") == "data") {
            if (p.s("serialization") != "json") return
            // half-open connections are bounded: the oldest makes room, so junk from someone who knows the room code can't keep a phone out
            pcs.values.filter { it.kind == RtcKind.SERVE && phones[it.peer]?.dc != it.id }.sortedBy { it.at }.let { l -> if (l.size >= 8) close(l[0]) }
            accept(id, src, RtcKind.SERVE, sdp)
        } else { val x = phones[src]; if (x == null || !x.can("talk")) return; x.hear?.let(::close); x.hear = accept(id, src, RtcKind.HEAR, sdp) }
    }
    private fun accept(id: String, src: String, k: RtcKind, sdp: String): Pc { val c = Pc(id, src, k, now()); c.remote = sdp; pcs[id] = c; host.rtcOpen(id, k, "", svc.ice()); host.rtcRemote(id, "offer", sdp); return c }

    override fun onLocalDescription(pc: String, type: String, sdp: String) {
        val c = pcs[pc] ?: return; c.local = sdp; val media = c.kind != RtcKind.SERVE
        ws(if (type == "offer") "OFFER" else "ANSWER", c.peer, obj("sdp" to obj("type" to type, "sdp" to sdp), "type" to if (media) "media" else "data", "connectionId" to pc)); for (e in c.early) ws("CANDIDATE", c.peer, e); c.early.clear()
    }
    override fun onLocalCandidate(pc: String, candidate: String, mid: String?, line: Int) {
        val c = pcs[pc] ?: return; if (candidate.isEmpty()) return
        val e = obj("candidate" to obj("candidate" to candidate, "sdpMid" to mid, "sdpMLineIndex" to line), "type" to if (c.kind == RtcKind.SERVE) "data" else "media", "connectionId" to pc)
        if (c.local.isEmpty()) c.early.add(e) else ws("CANDIDATE", c.peer, e)
    }
    override fun onDataOpen(pc: String) {
        val c = pcs[pc]?.takeIf { it.kind == RtcKind.SERVE } ?: return; val old = phones[c.peer]
        if (old != null) { if (old.dc == pc) return; if (old.open) { close(c); return }; drop(old) }
        val un = phones.values.filter { it.dev == null && it.pend == null }.minByOrNull { it.t0 }
        if (phones.values.count { it.dev == null && it.pend == null } >= MAXUNAUTH || phones.size >= MAXCONN) { if (un == null) { close(c); return }; note("evicted"); drop(un) }
        val p = Phone(c.peer, pc); phones[c.peer] = p; for (ms in CHAL) after(ms) { if (phones[p.peer] === p && !p.tried) p.tell(obj("t" to "chal", "v" to 2, "n" to p.nonce, "pk" to key.publicKey)) }
    }
    override fun onRtcClosed(pc: String) { val c = pcs[pc] ?: return; val p = phones[c.peer]; close(c); if (p == null) return
        if (p.dc == pc) drop(p) else if (p.call === c) { p.call = null; after(3000) { if (phones[p.peer] === p && p.call == null) call(p) } } else if (p.hear === c) { p.hear = null; muteUntil = now() + 2000; route() } }
    private fun close(c: Pc) { if (pcs.remove(c.id) != null) host.rtcClose(c.id) }
    private fun drop(p: Phone) {
        if (phones[p.peer] !== p) return; if (p.talk) muteUntil = now() + 3000; phones.remove(p.peer); p.open = false; pcs.values.filter { it.peer == p.peer }.forEach(::close); route()
        if (p.dev != null) info(); roster(); changed()
    }

    // ---- live picture and sound ----
    private fun call(p: Phone) {
        if (p.dev == null || !wsUp || host.media().let { it.cam == 0 && it.mic == 0 }) return
        p.call?.let(::close); val c = Pc("mc_" + Codec.code(11, host::random).lowercase(), p.peer, RtcKind.SEND, now()); pcs[c.id] = c; p.call = c; p.callAt = now(); p.calmFrom = p.callAt; host.rtcOpen(c.id, RtcKind.SEND, "", svc.ice())
    }
    private fun bind(c: Pc) { val l = Auth.fingerprint(c.local); val r = Auth.fingerprint(c.remote); val p = phones[c.peer]; if (p?.call === c && l.isNotEmpty() && r.isNotEmpty()) p.tell(obj("t" to "mfp", "id" to c.id, "l" to l, "r" to r)) }
    private fun matched(p: Phone, d: JsonObject) {
        val c = p.call?.takeIf { it.id == d.s("id") } ?: p.hear?.takeIf { it.id == d.s("id") } ?: return; val l = Auth.fingerprint(c.local); val r = Auth.fingerprint(c.remote)
        if (l.isEmpty() || r.isEmpty() || !Codec.same(d.s("l"), r) || !Codec.same(d.s("r"), l)) { note("call fingerprint mismatch"); close(c); if (c === p.call) p.call = null else p.hear = null; return }
        if (c.ok) return; c.ok = true
        if (c === p.hear) { p.tell(obj("t" to "mfp", "id" to c.id, "l" to l, "r" to r)); route() } else quality(p)
    }
    /** The camera or its list changed: attach the new one to every confirmed call. */
    fun mediaChanged() { motion.muteUntil = now() + 4000; for (p in authed()) if (p.call == null) call(p) else quality(p); info(); changed() }
    /** Applies this phone's streaming quality; nothing is attached to a call that isn't confirmed. */
    private fun quality(p: Phone) {
        val c = p.call ?: return; val m = p.qm.ifEmpty { if (p.old == "low") "low" else "" }
        if (c.ok) host.send(c.id, m != "audio", true)
        if (m != "audio") when (if (m == "auto") Wire.QUALITY[1 + p.qa] else m) { "low" -> host.limit(c.id, 250_000, 15, if (p.noScale) 1 else 2); "std" -> host.limit(c.id, 900_000, 24, 1); else -> host.limit(c.id, 0, 0, 1) }
        qualityInfo(p, false)
    }
    private fun qualityInfo(p: Phone, force: Boolean) { val m = obj("t" to "qi", "m" to p.qm.ifEmpty { if (p.old == "low") "low" else "high" }, "lv" to p.qa, "why" to p.why); val s = m.toString(); if (force || s != p.lastQ) { p.lastQ = s; p.tell(m) } }
    /** Automatic quality, every 4 s from this sender's own measurements (`qAuto`): down after two poor readings, up after calm ones. */
    private fun adapt() {
        val t = now(); for (p in authed()) { val c = p.call ?: continue; if (p.qm != "auto" || !c.ok) continue; if (t - p.calmFrom < 20000) { p.bad = 0; p.good = 0; p.avail = null; continue }
            host.sendStats(c.id) { s -> if (s == null || p.call !== c) return@sendStats
                val top = p.qa == 2; val cap = if (p.qa == 0) 250e3 else 900e3; val av = s.available; val before = p.avail; val rising = av != null && before != null && av > before * 1.05; p.avail = av
                val why = when { (s.loss ?: 0.0) > .08 -> "loss"; (s.rttMs ?: 0) > 700 -> "delay"; av != null && !top && av < cap * .9 && p.qa > 0 -> "bandwidth"; s.limited == "bandwidth" && top && !rising && (av == null || av < 2_250_000) -> "bandwidth"; s.limited == "cpu" -> "cpu"; else -> "" }
                if (why.isNotEmpty()) { p.good = 0; if (++p.bad >= 2 && p.qa > 0) { p.bad = 0; p.qa--; p.why = why; p.need = if (now() - p.upAt < 60000) min(40, p.need * 2) else 5; quality(p) } else if (p.qa == 0 && p.why != why) { p.why = why; qualityInfo(p, false) } }
                else { p.bad = 0; if (p.qa < 2 && ++p.good >= p.need) { p.good = 0; p.qa++; p.upAt = now(); p.why = ""; quality(p) } else if (p.qa == 2 && p.why.isNotEmpty()) { p.why = ""; qualityInfo(p, false) } }
            } }
    }
    /** Talk-back: only from a phone with permission, on its confirmed call, while it holds Talk, for at most a minute. */
    private fun route() { val t = now(); val x = authed().firstOrNull { it.talk && it.hear?.ok == true && it.can("talk") && t - it.talkAt < 60000 }?.hear?.id; if (x != hearing) { hearing = x; host.hear(x) } }

    // ---- messages ----
    override fun onData(pc: String, data: ByteArray) {
        val p = phones.values.firstOrNull { it.dc == pc } ?: return; val t = now()
        val text = try { data.decodeToString(throwOnInvalidSequence = true) } catch (_: Exception) { "" }
        if (text.contains("\"__peerData\"") && text.length < 200) { drop(p); return }
        if (!p.all.take(t)) { if (++p.drops > 100) { note("flood"); drop(p) }; return }
        val d = Wire.parse(text, Wire.TO_NURSERY, 1200); if (d == null) { note("bad message"); if (++p.drops > 20 || p.dev == null) drop(p); return }
        val k = d.s("t"); val dev = p.dev
        if (dev == null) { if (k == "auth" && !p.tried) { p.tried = true; auth(p, d) } else if (k == "ping" && p.pend != null) p.seen = t else { note("message before auth"); drop(p) }; return }
        p.seen = t; if (dev.exp in 1..t) { note("access expired"); remove(p.id); return }
        val need = NEED[k] ?: return; if (!p.can(need)) { note("not permitted: $k"); p.tell(obj("t" to "nope", "what" to k)); return }
        if (need != "view" && !(if (k in CARE) p.care else p.ctl).take(t)) return
        if (k in DIARY) care.handle(p, d) else command(p, d, k)
    }

    private fun deny(p: Phone, why: String, ms: Long = 400) { p.tell(obj("t" to "deny", "why" to why)); after(ms) { drop(p) } }
    private fun auth(p: Phone, d: JsonObject) {
        val t = now(); fun fail(why: String) { if (why != "unknown" && why != "update") fails.add(t); note("auth failed: $why"); deny(p, why) }
        if (d.i("v") != 2) return fail("update"); val c = pcs[p.dc]; val fN = Auth.fingerprint(c?.local); val fP = Auth.fingerprint(c?.remote); if (fN.isEmpty() || fP.isEmpty()) return fail("session")
        val pk = d.s("pk"); val x = Auth.transcript(room, p.nonce, d.s("n"), key.publicKey, pk, fN, fP); if (!Auth.verify(verifier, pk, d.s("sig"), "P|$x")) return fail("signature")
        val id = Auth.deviceId(pk); p.id = id; p.pk = pk; p.transcript = x; p.name = d.s("name").ifEmpty { "Phone" }; authed().filter { it.id == id }.forEach(::drop)
        if (devices[id]?.exp in 1..t) remove(id); val known = devices[id]; if ("inv" !in d) return if (known != null) admit(p, known) else fail("unknown")
        fails.removeAll { t - it >= 10 * MIN }; if (t < lockUntil) return fail("busy"); if (fails.size >= 8) { lockUntil = t + MIN; return fail("busy") }
        val inv = invites.firstOrNull { i -> !i.used && i.exp >= t && listOf(i.token, i.short).any { s -> Codec.same(d.s("inv"), Auth.mac(s, "INV|$x")).also { if (it) p.secret = s } } }
        if (known != null) return admit(p, known); if (inv == null) return fail("invite")
        inv.used = true; val waiting = phones.values.count { it.pend != null }; if (authed().size + waiting >= MAXCONN || waiting >= MAXPEND) return fail("busy")
        p.pend = Join(inv.role, inv.hours, t, Codec.code(8, host::random)); p.seen = t; p.tell(obj("t" to "wait")); roster(); changed()
    }
    private fun admit(p: Phone, d: Device) {
        val dev = d.copy(last = now(), name = p.name); devices[p.id] = dev; p.dev = dev; p.pend = null; saveDevs()
        p.tell(obj("t" to "ok", "sig" to (Auth.sign(key, "N|" + p.transcript) ?: return drop(p)), "role" to dev.role, "exp" to dev.exp, "id" to p.id, "pv" to if (p.secret.isEmpty()) null else Auth.mac(p.secret, "NINV|" + p.transcript)))
        val h = p.can("hist"); if (h) p.baby = care.first(p.id)
        p.tell(obj("t" to "hello", "st" to detector.state, "since" to since, "on" to started, "events" to if (h) events.takeLast(100).map { obj("t" to it.first, "st" to it.second) } else emptyList<Any>(), "moves" to if (h) moves.takeLast(100) else emptyList<Any>(), "logs" to if (h) care.log(p.baby) else emptyList<Any>(), "role" to dev.role))
        p.tell(sound.message()); qualityInfo(p, true); p.tell(cover()); if (h) after(250) { if (phones[p.peer] === p) care.profiles(p) }
        call(p); info(); roster(); changed()
    }
    fun accept(rid: String) { val p = phones.values.firstOrNull { it.pend?.rid == rid } ?: return; val j = p.pend!!; val t = now(); admit(p, Device(p.pk, p.name, j.role, if (j.hours > 0) t + j.hours * HOUR else 0, t, t)) }
    fun reject(rid: String) { val p = phones.values.firstOrNull { it.pend?.rid == rid } ?: return; note("request rejected"); deny(p, "rejected", 300) }
    /** Cuts a device off at once and forgets its alerts. */
    fun remove(id: String) { if (devices.remove(id) == null) return; forgetAlerts(id); saveDevs(); saveSet(); phones.values.filter { it.id == id }.forEach { it.dev = null; it.tried = true; deny(it, "removed", 300) }; route(); info(); roster(); changed() }
    private fun forgetAlerts(id: String) { topics.remove(id); pushed.remove(id); if (duty == id) duty = null; caps.remove(id)?.let { c -> listOf(c.nt, c.wp).filter { it.isNotEmpty() }.forEach { svc.post("/v1/push/unsub", obj("cap" to it), null) { _, _ -> } } } }
    /** Forgets every phone and takes a new room code. */
    fun removeAll() { devices.keys.toList().forEach { forgetAlerts(it) }; devices.clear(); invites.clear(); testAt.clear(); saveDevs(); saveSet(); for (p in phones.values.toList()) { p.tell(obj("t" to "deny", "why" to "removed")); drop(p) }; room = newRoom(); connect(); changed() }
    /** [role]: owner, parent, viewer, or temp (a parent for 12 hours). Anything else gets the least access. */
    fun invite(role: String): NewInvite {
        val temp = role == "temp"; val i = Inv(Codec.code(26, host::random), Codec.code(10, host::random), if (temp) "parent" else if (role in Wire.ROLES) role else "viewer", if (temp) TEMP else 0, now() + INVITE)
        invites.removeAll { it.used || it.exp <= now() }; while (invites.size > 4) invites.removeAt(0); invites.add(i); changed(); return shown(i)
    }
    private fun shown(i: Inv) = NewInvite("$site#r=$room&i=${i.token}&f=$me", room, i.short, i.role, i.hours, i.exp)
    private fun rosterMessage() = obj("t" to "devs", "list" to devices.entries.take(50).map { (id, d) -> obj("id" to id, "name" to d.name, "role" to d.role, "exp" to d.exp, "last" to d.last, "on" to authed().any { it.id == id }) },
        "pend" to phones.values.mapNotNull { p -> p.pend?.let { obj("rid" to it.rid, "name" to p.name, "fp" to p.id.take(8), "role" to it.role, "hrs" to it.hours) } })
    private fun roster() { val m = rosterMessage(); tell(m, "manage") }
    private fun tell(m: JsonObject, cap: String) { for (p in authed()) if (p.can(cap)) p.tell(m) }

    private fun command(p: Phone, d: JsonObject, k: String) {
        val t = now()
        when (k) {
            "ping" -> return
            "name" -> { p.name = d.s("name").ifEmpty { "Phone" }; devices[p.id] = p.dev!!.copy(name = p.name); p.dev = devices[p.id]; saveDevs(); roster() }
            "mfp" -> return matched(p, d)
            "q" -> { p.old = d.s("v"); return quality(p) }
            "qm" -> { val audio = p.qm == "audio"; p.qm = d.s("m"); p.good = 0; p.bad = 0; p.need = 5; p.why = ""; if (audio) p.calmFrom = t; return quality(p) }
            "rv" -> { p.rebuilt.removeAll { t - it >= HOUR }; if (p.call?.ok != true || p.qm == "audio" || t - p.callAt < 15000 || p.rebuilt.lastOrNull().let { it != null && t - it < 20000 } || p.rebuilt.size >= 6) return; p.rebuilt.add(t); return call(p) }
            "duty" -> if (d.b("on")) duty = p.id else if (duty == p.id) duty = null
            "push" -> { val x = d.s("topic"); if (topics[p.id] != x) pushed.remove(p.id); if (x.isEmpty()) topics.remove(p.id) else topics[p.id] = x }
            "ptest" -> { tests.removeAll { t - it >= HOUR }; if (p.id !in topics && !(infra != null && p.id in caps) || t - (testAt[p.id] ?: 0) < 30000 || tests.size >= 6) return; testAt[p.id] = t; tests.add(t); return alert(p.id, "test") }
            "wcap" -> { if (infra == null) return; p.caps = true; val c = caps[p.id] ?: Caps("", "", false); val x = d.s("c"); val nt = d.s("ch") == "nt"; val old = if (nt) c.nt else c.wp; if (old.isNotEmpty() && old != x) svc.post("/v1/push/unsub", obj("cap" to old), null) { _, _ -> }
                if (nt) c.nt = x else c.wp = x; c.fuss = d.b("f"); if (c.nt.isEmpty() && c.wp.isEmpty()) caps.remove(p.id) else caps[p.id] = c; saveSet(); if (x.isNotEmpty()) watch(true); return }
            "sactl" -> return sound.control(d.s("a"))
            "clearlog" -> return clearHistory()
            "devs" -> return p.tell(rosterMessage())
            "approve" -> return accept(d.s("rid")); "reject" -> return reject(d.s("rid")); "revoke" -> { if (d.s("id") != p.id) remove(d.s("id")); return }
            "mkinv" -> { val i = invite(d.s("role")); return p.tell(obj("t" to "inv", "link" to i.link, "room" to room, "short" to i.code, "exp" to i.expires, "role" to d.s("role"))) }
            "snd" -> play("sound", d.s("k"), by = p.name); "song" -> play("song", d.s("k"), by = p.name); "stop" -> stopPlay()
            "vol" -> volume(d.i("v")); "timer" -> timer(d.i("v"))
            "light" -> { if (t - lightAt < 1500) return; lightAt = t; light(d.s("c"), d.i("b")) }
            "sens" -> sens = d.i("v"); "auto" -> auto = d.b("v")
            "flip" -> { motion.muteUntil = t + 4000; return host.flip() }
            "talk" -> { p.talk = d.b("on"); p.talkAt = t; if (!p.talk) muteUntil = t + 3000; return route() }
            else -> return
        }
        saveSet(); info(); changed()
    }

    // ---- the nursery's own controls ----
    fun volume(v: Int) { vol = v.coerceIn(0, 100); synth.volume(vol) }
    fun timer(v: Int) { timer = v; play = play?.let { it.copy(end = if (v > 0) now() + v * MIN else 0) } }
    fun light(c: String, b: Int) { colour = c.takeIf { it in Wire.LIGHTS } ?: "peach"; light = b.coerceIn(0, 100); motion.muteUntil = now() + 3000 }
    fun sensitivity(v: Int) { sens = v.coerceIn(10, 100) }
    /** Keeps a change made on this device and tells the phones. */
    fun apply() { saveSet(); info(); changed() }
    fun play(kind: String, k: String, auto: Boolean = false, by: String = "") { if (k !in (if (kind == "song") Wire.SONGS else Wire.SOUNDS)) return; play?.let(sound::played); play = Playing(kind, k, auto, if (timer > 0) now() + timer * MIN else 0, now(), by); sound.playing(k); synth.volume(vol); synth.play(k, auto); info(); changed() }
    fun stopPlay(fast: Boolean = false) { val x = play ?: return; play = null; sound.played(x); synth.stop(fast); info(); changed() }
    fun clearHistory() { events.clear(); moves.clear(); saveLog(); tell(obj("t" to "cleared"), "hist"); care.clear() }

    private fun dutyNow() = duty?.takeIf { id -> id in devices && (authed().any { it.id == id } || id in topics || id in caps) }
    private fun infoFor(p: Phone): JsonObject { val h = p.can("hist"); val m = host.media()
        return JsonObject(mapOf("t" to el("info"), "duty" to el(if (h) dutyNow() else null), "dutyName" to el(if (h) duty?.let { devices[it]?.name } ?: "" else ""), "push" to el(if (p.can("push")) JsonObject(mapOf("on" to el(p.id in topics)) + (pushed[p.id] ?: emptyMap())) else null),
            "play" to el(play?.let { obj("kind" to it.kind, "k" to it.k, "auto" to it.auto, "end" to it.end) }), "light" to obj("c" to colour, "b" to light), "sens" to el(sens), "auto" to el(auto), "timer" to el(timer), "vol" to el(vol), "parents" to el(authed().size), "cams" to el(m.cams), "video" to el(m.cam != 0), "ver" to el(version))) }
    private fun info() { for (p in authed()) p.tell(infoFor(p)) }
    private fun cover() = obj("t" to "ob", "v" to covered.isNotEmpty(), "k" to covered)

    // ---- alerts for locked phones: only the kind of alert leaves the house ----
    private fun alertAll(kind: String, all: Boolean) { val t = now(); if (!all && t - lastPush < 60000) return; lastPush = t; val d = dutyNow(); for (id in if (!all && d != null) setOf(d) else topics.keys + caps.keys) alert(id, kind) }
    internal fun alertBaby(kind: String, baby: String) { for (id in topics.keys + caps.keys) if (baby in care.allowed(id)) alert(id, kind) }
    private fun alert(id: String, kind: String) { val c = caps[id]; if (infra != null && c != null) service(id, kind, "a" + now().toString(36) + Codec.code(4, host::random).lowercase(), 0) else if (kind != "fuss") direct(id, kind, 0) }
    private fun direct(id: String, kind: String, tries: Int) {
        val topic = topics[id] ?: return
        host.http("POST", ntfy, mapOf("content-type" to "application/json"), obj("topic" to topic, "title" to "Lullo", "message" to TEXT[kind], "priority" to if (kind == "cry") 5 else if (kind == "test") 4 else 3, "tags" to listOf("baby")).toString()) { c, _ ->
            if (topics[id] != topic) return@http; val ok = c in 200..299; result(id, ok, kind); if (!ok && kind != "test" && tries < 1) after(15000) { if (topics[id] == topic) direct(id, kind, 1) } }
    }
    private fun result(id: String, ok: Boolean, kind: String) { pushed[id] = obj("at" to now(), "ok" to ok, "test" to (kind == "test")); authed().filter { it.id == id }.forEach { it.tell(infoFor(it)) } }
    private fun service(id: String, kind: String, e: String, tries: Int) {
        val c = caps[id] ?: return; val res = LinkedHashMap<String, String>(); val l = listOf("nt" to c.nt, "wp" to c.wp).filter { it.second.isNotEmpty() }
        fun status(rcv: Boolean, wp: String) = authed().filter { it.id == id && it.caps }.forEach { it.tell(obj("t" to "nst", "at" to now(), "nt" to (res["nt"] ?: ""), "wp" to wp, "rcv" to rcv, "test" to (kind == "test"))) }
        for ((ch, cap) in l) svc.post("/v1/push/send", obj("cap" to cap, "k" to kind, "e" to e), null) { s, j ->
            val r = when { s == 200 && Regex("^[a-z]{1,10}$").matches(j?.s("r") ?: "") -> j!!.s("r"); s == 404 -> "unknown"; s == 429 -> "limited"; else -> "failed" }; res[ch] = r
            if (r in setOf("gone", "unknown", "expired")) { if (ch == "nt" && c.nt == cap) c.nt = "" else if (ch == "wp" && c.wp == cap) c.wp = ""; if (c.nt.isEmpty() && c.wp.isEmpty()) caps.remove(id); saveSet() }
            if (res.size < l.size) return@post; val ok = res.values.any { it == "accepted" || it == "duplicate" }; result(id, ok, kind); status(false, res["wp"] ?: "")
            if (!ok && kind != "test" && tries < 1) after(15000) { service(id, kind, e, 1) }
            // accepted by Apple, Google or the browser's service is not the same as shown on the phone: that takes the phone's own receipt
            if (res["wp"] == "accepted") { var got = false; for (ms in listOf(6000L, 20000L)) after(ms) { if (!got && c.wp.isNotEmpty()) svc.post("/v1/push/state", obj("cap" to c.wp, "e" to e), null) { x, b -> if (x == 200 && b?.b("received") == true && !got) { got = true; status(true, "received") } } } }
        }
    }
    /** While monitoring, a 3-minute watch is renewed every minute; if it stops, the service tells the phones the nursery vanished. */
    private fun watch(on: Boolean) { watchAt = now(); if (infra == null) return; caps.values.map { it.wp.ifEmpty { it.nt } }.filter { it.isNotEmpty() }.chunked(12).forEach { svc.post("/v1/push/watch", obj("caps" to it, "s" to if (on) 180 else 0), null) { _, _ -> } } }

    // ---- listening and looking ----
    /** Microphone samples (mono, -1..1) at the rate given to the constructor. */
    fun onAudio(x: FloatArray, n: Int = x.size) = detector.push(x, n)
    /** A 48×27 brightness picture, twice a second. */
    fun onPicture(g: ByteArray) { if (!running) return; val t = now(); if (motion.frame(g, t)) { moves.add(t); while (moves.size > 200) moves.removeAt(0); saveLog(); tell(obj("t" to "mv", "at" to t), "view") }; covering() }
    private fun covering() { if (motion.covered != covered) { covered = motion.covered; tell(cover(), "view"); changed() } }

    /** Ten times a second. */
    fun tick() {
        if (!running) return; val t = now(); ticks++
        if (later.isNotEmpty()) { val due = later.filter { it.first <= t }; later.removeAll(due); due.forEach { it.second() } }
        level = detector.read(); sound.tick(level); val (cry, fuss) = Detector.thresholds(detector.floor, sens, play != null); fun r(x: Double) = round(x * 1000) / 1000
        if (ticks % 3 == 0L) tell(obj("t" to "lv", "v" to r(level), "c" to r(cry), "s" to r(fuss)), "view")
        if (ticks % 10 == 0L) second(t); if (ticks % 40 == 0L) adapt()
    }
    private fun second(t: Long) {
        val m = host.media(); val talking = authed().any { it.talk }; val live = m.mic == 1 && t > muteUntil && !talking
        if (live) detector.decide(sens, play != null).let { if (it.isNotEmpty()) become(it, t) }; sound.second(t, live)
        val crying = detector.state == "cry"; if (crying && !toAll && t - since > 180000) { toAll = true; alertAll("cry", true) }
        if (auto && crying && t - since > 5000 && play == null) play("sound", "shush", auto = true)
        play?.let { if (it.auto && detector.state == "quiet" && t - since > 120000 || it.end in 1 until t) stopPlay() }
        for (p in authed()) if (p.talk && (t - p.talkAt > 60000 || t - p.seen > 3500)) { p.talk = false; muteUntil = t + 3000; route(); p.tell(obj("t" to "talkoff")) }
        for (p in phones.values.toList()) if (t - p.seen > 15000 || p.dev == null && p.pend == null && t - p.t0 > 10000 || p.pend.let { it != null && t - it.at > 2 * MIN }) drop(p)
        for (c in pcs.values.toList()) if (c.kind == RtcKind.SERVE && phones[c.peer]?.dc != c.id && t - c.at > 20000) close(c)
        devices.filter { it.value.exp in 1..t }.keys.toList().forEach(::remove)
        if (invites.removeAll { it.used || it.exp <= t }) changed()
        if (retryAt != 0L && t >= retryAt) connect(); if (wsUp && t - wsHb >= 5000) { wsHb = t; host.wsSend(ws, "{\"type\":\"HEARTBEAT\"}") }
        svc.renewIce {}; if (m.cam != 1) { motion.cameraGone(); covering() }
        if (ticks % 20 == 0L) tell(obj("t" to "hb", "cam" to m.cam, "mic" to m.mic, "vis" to m.visible, "bat" to m.battery, "chg" to m.charging), "view")
        if (ticks % 300 == 0L) care.reminders(); if (ticks % 36000 == 0L) care.purge(); if (caps.isNotEmpty() && t - watchAt >= 60000) watch(true); changed()
    }
    private fun become(s: String, t: Long) {
        val before = detector.state; detector.state = s; sound.episode(before, s, t); since = t; events.add(t to s); while (events.size > 300) events.removeAt(0); saveLog()
        if (s == "cry") { toAll = false; alertAll("cry", false) }
        if (s == "fuss") { val d = dutyNow(); for ((id, c) in caps.toMap()) if (c.fuss && (d == null || d == id) && t - (fussAt[id] ?: 0) > 600000) { fussAt[id] = t; alert(id, "fuss") } }
        tell(obj("t" to "st", "st" to s, "since" to t), "view")
    }

    val state: NurseryState get() { val m = host.media(); val (c, f) = Detector.thresholds(detector.floor, sens, play != null)
        return NurseryState(running, wsUp, status, room, detector.state, since, level, c, f, authed().map { it.name }, devices.toMap(), authed().map { it.id }.toSet(), phones.values.mapNotNull { p -> p.pend?.let { Asking(it.rid, p.name, p.id.take(4) + "-" + p.id.substring(4, 8), it.role, it.hours) } },
            invites.lastOrNull { !it.used && it.exp > now() }?.let(::shown), duty, play, vol, timer, auto, sens, colour, light, m, covered,
            when { m.mic == 2 -> "Microphone stopped: crying can’t be detected"; m.cam == 2 -> "Camera stopped"; !wsUp && authed().isEmpty() -> "Can’t reach the pairing service: phones can’t connect"; else -> "" }, sound.label, care.babies, care.count) }

    /** Sound analysis, detected episodes and soothing sessions. It describes; it never decides or delays an alert. */
    internal inner class Sounds(private val rate: Int) {
        private var on = false; private var sa = SoundAnalysis(rate); private var roomAt = 0L; private val fb = ArrayList<SoundAnalysis.Feedback>(); private val ef = LinkedHashMap<String, List<Double>>()
        private val frames = ArrayList<SoundAnalysis.Frame>(); private var learnUntil = 0L; private var conf = 0; private var similar = false; private var lastKey = ""; private var sentAt = 0L; var label = "off"; private set
        private inner class Episode(val id: String, val t: Long, var peak: String, val keep: JsonObject?) { val sounds = LinkedHashSet<String>(); val labels = LinkedHashMap<String, Int>(); val cry = ArrayList<Int>(); val vec = ArrayList<List<Double>>() }
        private var cur: Episode? = null; private var last = ""
        fun open() {
            val j = json("n-sa") ?: return; on = j.b("on"); label = if (on) "quiet" else "off"; j.o("room")?.let { r -> val b = r.a("b").mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }; if (b.size == 24) { sa.room = b; roomAt = r.l("at") } }
            fun vec(l: List<JsonElement>) = l.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }.takeIf { it.size == 5 }
            j.a("fb").forEach { e -> val o = e as? JsonObject ?: return@forEach; fb.add(SoundAnalysis.Feedback(o.s("id"), vec(o.a("f")) ?: return@forEach, o.i("y"))) }; j.o("ef")?.let { o -> o.keys.forEach { k -> vec(o.a(k))?.let { ef[k] = it } } }
        }
        private fun save() = host.save("n-sa", obj("on" to on, "room" to sa.room?.let { obj("at" to roomAt, "b" to it) }, "fb" to fb.map { obj("id" to it.id, "f" to it.f, "y" to it.y) }, "ef" to JsonObject(ef.mapValues { el(it.value) })).toString())
        fun message() = obj("t" to "sai", "on" to on, "l" to if (on) label else "off", "c" to if (on) conf else 0, "lr" to (sa.room != null), "md" to "full", "sm" to (on && similar))
        private fun tellAll() { lastKey = ""; tell(message(), "view") }
        fun tick(v: Double) { if (!on) return; frames.add(sa.frame(detector, v, false)); if (frames.size > 30) frames.removeAt(0) }
        fun second(t: Long, live: Boolean) {
            if (!on) return; var l: String; var c = 0; var sm = false; var r: SoundAnalysis.Result? = null
            if (learnUntil != 0L) { l = "learn"; if (t >= learnUntil) { learnUntil = 0; if (sa.finishLearning()) { roomAt = t; save() }; l = "quiet" } }
            else if (!live) { l = "paused"; frames.clear() } else { r = SoundAnalysis.classify(frames, fb, play != null); l = r.label; c = r.conf; sm = r.similar }
            label = l; conf = c; similar = sm; cur?.let { e -> val x = r?.vec; if (x != null && l != "quiet") { e.labels[l] = (e.labels[l] ?: 0) + 1; e.cry.add(r.cry); if (e.vec.size < 600) e.vec.add(x) } }
            val k = "$l|${if (c < 60) 0 else if (c < 80) 1 else 2}|$sm"; if (k != lastKey && t - sentAt >= 2000) { sentAt = t; tellAll(); lastKey = k }
        }
        fun control(a: String) {
            when (a) { "on", "off" -> { on = a == "on"; frames.clear(); label = if (on) "quiet" else "off"; conf = 0; learnUntil = 0; save() }; "learn" -> { if (!on) return; learnUntil = now() + 30000; sa.startLearning() }; "reset" -> reset(); "clear" -> { reset(); cur = null; last = ""; care.clearDetected() } }
            tellAll(); changed()
        }
        private fun reset() { sa = SoundAnalysis(rate); fb.clear(); ef.clear(); frames.clear(); learnUntil = 0; save() }
        fun forget() { fb.clear(); ef.clear(); cur = null; last = ""; save() }
        /** Learning goes with the episode it came from. */
        fun prune() { fun live(id: String): Boolean { return care.get(id)?.s("k") == "epi" }; val a = fb.removeAll { !live(it.id) }; val b = ef.keys.removeAll { !live(it) }; if (a || b) save() }
        fun feedback(r: JsonObject) { val id = r.s("id"); val f = ef[id] ?: return; fb.removeAll { it.id == id }; if (r.s("nc").isNotEmpty()) fb.add(SoundAnalysis.Feedback(id, f, 0)) else if (r.a("o").isNotEmpty()) fb.add(SoundAnalysis.Feedback(id, f, 1)); while (fb.size > 60) fb.removeAt(0); save() }
        fun playing(k: String) { cur?.sounds?.add(k) }
        fun episode(before: String, s: String, t: Long) {
            if (!care.ok) return
            if (before == "quiet" && s != "quiet") { val l = care.get(last)
                cur = if (l != null && t - l.l("e") < 2 * MIN) Episode(last, l.l("t"), l.s("pk"), l).also { e -> l.a("sd").forEach { e.sounds.add((it as JsonPrimitive).content) } } else if (care.today("epi") >= 150) return else Episode(Codec.code(16, host::random), t, s, null)
                play?.let { cur!!.sounds.add(it.k) } }
            val e = cur ?: return; if (s == "cry") e.peak = "cry"; if (s != "quiet") return; cur = null
            val r = LinkedHashMap<String, Any?>(); r["id"] = e.id; r["k"] = "epi"; r["t"] = e.t; r["e"] = max(e.t, t - if (detector.low >= 20) 20000 else 0); r["pk"] = e.peak; if (e.sounds.isNotEmpty()) r["sd"] = e.sounds.take(8); for (f in listOf("o", "nc", "n")) e.keep?.get(f)?.let { r[f] = it }
            if (e.labels.isNotEmpty()) { r["sl"] = e.labels.maxByOrNull { it.value }!!.key; r["sc"] = round(e.cry.average()).toInt(); ef[e.id] = List(5) { i -> val a = e.vec.map { it[i] }.sorted(); round(a[a.size / 2] * 1000) / 1000 }; if (ef.size > 60) ef.remove(ef.keys.first()); save() }
            else e.keep?.let { k -> k["sl"]?.let { r["sl"] = it; k["sc"]?.let { c -> r["sc"] = c } } }
            last = e.id; care.record(obj(*r.toList().toTypedArray()))
        }
        /** A soothing session: a sound that played for at least 10 seconds. */
        fun played(p: Playing) { val t = now(); if (care.ok && t - p.from >= 10000 && care.today("sth") < 300) care.record(obj("id" to Codec.code(16, host::random), "k" to "sth", "t" to p.from, "e" to t, "s" to p.k, "vl" to vol, "a" to if (p.auto) true else null, "by" to p.by.ifEmpty { null })) }
    }
}
