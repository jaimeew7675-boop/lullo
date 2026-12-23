package app.lullo.core

import kotlinx.serialization.json.*
import kotlin.math.max
import kotlin.math.min

enum class Link { IDLE, CONNECTING, AUTHENTICATING, WAITING, CONNECTED, RECONNECTING, STOPPED }

/** Where Lullo's servers are. The default is the public PeerJS server, as the web app uses; `lullo-config.json` can name Lullo's own. */
data class Infra(val api: String, val signal: String?, val ice: Boolean, val push: Boolean, val origin: String) {
    companion object {
        private val API = Regex("^https://[a-z0-9.-]+(:\\d{1,5})?$", RegexOption.IGNORE_CASE)
        private val LOCAL = Regex("^http://(127\\.0\\.0\\.1|localhost|10\\.0\\.2\\.2)(:\\d{1,5})?$")
        private val WSS = Regex("^wss://[a-z0-9.-]+(:\\d{1,5})?/[A-Za-z0-9_/-]*$", RegexOption.IGNORE_CASE)
        private val WS = Regex("^ws://(127\\.0\\.0\\.1|localhost|10\\.0\\.2\\.2)(:\\d{1,5})?/[A-Za-z0-9_/-]*$")
        /** [origin] is the Lullo site the settings came from; the signalling server only serves pages and apps of its own site. [dev] also allows plain http on this machine, for tests. */
        fun parse(text: String?, origin: String, dev: Boolean = false): Infra? {
            val j = try { Wire.json.parseToJsonElement(text ?: return null) } catch (_: Exception) { return null } as? JsonObject ?: return null
            if (j.n("v") != 1.0) return null
            val api = j.s("api"); if (api.length > 120 || !(API.matches(api) || dev && LOCAL.matches(api))) return null
            val sig = j.s("signal").takeIf { it.length < 160 && it.endsWith("/") && (WSS.matches(it) || dev && WS.matches(it)) }
            return Infra(api, sig, j.b("ice"), j.b("push"), origin)
        }
    }
}

/** A read-only picture of the session for the screens, widgets and watch. */
data class State(
    val link: Link, val lost: Boolean, val role: String, val nursery: String, val quiet: String, val since: Long, val lastSeen: Long,
    val word: String, val tone: String, val warnings: List<String>, val level: Double, val cry: Double, val fuss: Double, val levelAt: Long,
    val info: JsonObject?, val health: JsonObject?, val quality: JsonObject?, val live: Boolean, val frozen: Boolean, val talking: Boolean,
    val net: Net?, val message: String, val events: List<Pair<Long, String>>, val moves: List<Long>, val phones: JsonObject?, val invite: JsonObject?, val alertStatus: JsonObject?,
)
data class Net(val fps: Double?, val lossPct: Double?, val rttMs: Int, val kbps: Double, val relayed: Boolean, val hasPath: Boolean, val width: Int, val height: Int)

/** The caregiver side of Lullo's protocol (index.html, "PARENT"): signalling, pairing, watchdogs, alarms and settings. */
class Client(private val host: Host, private val key: DeviceKey, private val verifier: Verifier, private val listener: Listener, private val slot: Int = 1) {
    companion object {
        const val CLOUD = "wss://0.peerjs.com/"
        const val PEERJS = "1.5.5"
        /** Only used without Lullo's own relay service: the same public servers PeerJS uses by default. */
        val DEFAULT_ICE = listOf(IceServer(listOf("stun:stun.l.google.com:19302")),
            IceServer(listOf("turn:eu-0.turn.peerjs.com:3478", "turn:us-0.turn.peerjs.com:3478"), "peerjs", "peerjsp"))
        private val HOLD = setOf("hello", "info", "qi")
        /** Messages outside the nursery's control limit: viewing, and care changes (which wait for an answer each). */
        private val FREE = setOf("ping", "name", "q", "qm", "rv", "mfp", "cput", "cdel", "ctmr", "cmilk", "chack", "cfb", "csync", "cret")
        /** Settings where only the newest value matters. */
        private val LATEST = setOf("vol", "light", "sens", "timer", "auto", "duty", "devs", "wcap")
    }

    val me: String = Auth.deviceId(key.publicKey)
    val care = Care(this, host)
    var infra: Infra? = null
    /** Points at another PeerJS server (tests). */
    var signalOverride: String? = null
    var ownRelay: IceServer? = null
    var name: String = "Phone"
        set(v) { field = v.filter { it.code > 31 && it != '<' && it != '>' && it.code != 127 }.take(24).ifBlank { "Phone" }; if (auth) send(obj("t" to "name", "name" to field)) }
    var alertsOn = true
    var moveAlerts = true
    var qualityWanted = "auto"
        private set

    // pairing
    private var room = ""; private var inv = ""; private var fpin = ""
    private var halt = false; private var ever = false
    var auth = false; private set
    var role = ""; private set
    private var expires = 0L
    // signalling
    private var ws = 0; private var wsN = 0; private var wsUp = false; private var wsAt = 0L; private var wsHb = 0L; private var wsRetry = 0L
    private var peer = ""; private var token = ""; private var iceCreds: List<IceServer> = emptyList(); private var iceRef = 0L; private var iceBusy = false
    // connections
    private class Pc(val id: String, val kind: RtcKind) { var local = ""; var remote = ""; var closed = false; var ok = false; val early = ArrayList<JsonObject>() }
    private val pcs = HashMap<String, Pc>()
    private var dc: Pc? = null; private var dcOpen = false; private var watch: Pc? = null; private var talkPc: Pc? = null
    private var chal = false; private var transcript = ""; private var nk = ""; private var okBusy = false; private var held = ArrayList<JsonObject>()
    // watchdogs
    private var last = 0L; private var lastTry = 0L; private var retryAt = 0L; private var retries = 0; private var pendAt = 0L; private var pend = false
    private var lost = false; private var alarmAt = 0L; private var tick = 0L; private var link = Link.IDLE; private var msg = ""
    // nursery
    private var st = "quiet"; private var since = 0L; private var info: JsonObject? = null; private var hb: JsonObject? = null; private var hbAt = 0L
    private var qi: JsonObject? = null; private var ob = ""; private var nst: JsonObject? = null; private var events = ArrayList<Pair<Long, String>>(); private var moves = ArrayList<Long>()
    private var level = 0.0; private var cryT = .6; private var fussT = .3; private var lvAt = 0L; private var devs: JsonObject? = null; private var invite: JsonObject? = null
    private var badBefore = false; private var pendSeen = 0
    // picture
    private var frN = -1L; private var frAt = 0L; private var frozen = false; private var apN = -1L; private var apAt = 0L; private var mute = false; private var weak = 0; private var rvAt = 0L
    private var net: Net? = null; private var prev: Pair<Long, RtcStats>? = null
    var talking = false; private set
    private var talkIdle = 0L
    private var cap = ""; private var capFuss = false

    private fun k(s: String) = if (slot == 1) s else "s$slot-$s"
    private fun now() = host.now()

    /** The nursery this device is paired with, if any: room code only. */
    val pairedRoom: String? get() = pair()?.s("room")
    private fun pair(): JsonObject? = host.load(k("pair"))?.let { try { Wire.json.parseToJsonElement(it) as? JsonObject } catch (_: Exception) { null } }?.takeIf { Rx.room.matches(it.s("room")) && Rx.pk.matches(it.s("nk")) }

    /** Join with an invitation (scanned or typed). */
    fun join(i: Invite) { start(i.room, i.secret, i.nursery) }
    /** Reconnect to the paired nursery. */
    fun resume(): Boolean { val p = pair() ?: return false; if (p.l("exp") in 1..now()) { forget(); return false }; start(p.s("room"), "", ""); return true }

    private fun start(r: String, secret: String, nursery: String) {
        stop(); room = r; inv = secret; fpin = nursery; halt = false; ever = false; retries = 0; lost = false
        host.load(k("caps"))?.let { cap = it.takeIf(Rx.cap::matches) ?: "" }
        care.open(r); link = Link.CONNECTING; msg = "Connecting to the nursery…"; openPeer(); listener.changed()
    }

    /** Stop watching (the pairing is kept). */
    fun stop() {
        if (talking) talk(false)
        for (p in pcs.values.toList()) close(p); if (ws != 0) { host.wsClose(ws); ws = 0; wsUp = false }
        room = ""; auth = false; lost = false; pend = false; link = Link.IDLE; hb = null; info = null; qi = null; frozen = false; net = null; host.play(null); care.close()
    }
    /** Forget this nursery: the pairing, the care copy and the alert capability. */
    fun forget() { stop(); host.save(k("pair"), null); care.wipe(); listener.changed() }

    // ---- signalling (the PeerJS protocol) ----
    private fun openPeer() {
        if (room.isEmpty() || halt) return
        lastTry = now(); retryAt = 0
        val i = infra
        if (i != null && i.ice && now() >= iceRef && !iceBusy) { fetchIce { openPeer() }; return }
        for (p in pcs.values.toList()) close(p)
        dc = null; dcOpen = false; watch = null; talkPc = null; auth = false; pend = false; chal = false; okBusy = false; held.clear(); paced.clear(); tokens = 5.0; tokenAt = now()
        if (ws != 0) host.wsClose(ws)
        peer = "p-" + Codec.code(20, host::random).lowercase(); connectWs(); if (!ever) link = Link.CONNECTING
    }

    private fun connectWs() {
        wsAt = now(); wsRetry = 0; wsUp = false; ws = ++wsN; val i = infra
        val base = signalOverride ?: i?.signal ?: CLOUD
        token = if (signalOverride == null && i?.signal != null) serviceToken("signal", peer) ?: "" else if (token.isEmpty()) Codec.code(12, host::random).lowercase() else token
        val own = signalOverride == null && i?.signal != null
        host.wsOpen(ws, base + "peerjs?key=${if (own) "lullo" else "peerjs"}&id=$peer&token=$token&version=$PEERJS", if (own) i!!.origin else null)
    }

    fun onWsText(id: Int, text: String) {
        if (id != ws || text.length > 200_000) return
        val m = try { Wire.json.parseToJsonElement(text) } catch (_: Exception) { return } as? JsonObject ?: return
        val src = m.s("src"); val p = m.o("payload")
        when (m.s("type")) {
            "OPEN" -> { wsUp = true; wsHb = now(); if (!(auth && dcOpen)) dial() }
            "ID-TAKEN", "INVALID-KEY", "ERROR" -> { host.wsClose(id); onWsClosed(id) }
            "EXPIRE", "LEAVE" -> if (src == Auth.peerId(room) && !auth) unreachable()
            "OFFER" -> if (src == Auth.peerId(room) && p != null && p.s("type") == "media") onCall(p)
            "ANSWER" -> if (src == Auth.peerId(room) && p != null) pcs[p.s("connectionId")]?.let { c -> p.o("sdp")?.s("sdp")?.takeIf { it.isNotEmpty() }?.let { s -> if (c.remote.isEmpty()) { c.remote = s; host.rtcRemote(c.id, "answer", s) } } }
            "CANDIDATE" -> if (src == Auth.peerId(room) && p != null) pcs[p.s("connectionId")]?.let { c -> p.o("candidate")?.let { x -> host.rtcCandidate(c.id, x.s("candidate"), x.s("sdpMid").ifEmpty { null }, x.i("sdpMLineIndex")) } }
        }
    }

    fun onWsClosed(id: Int) {
        if (id != ws) return
        ws = 0; wsUp = false
        if (room.isEmpty() || halt) return
        // the session with the nursery is peer to peer and carries on; only signalling is reopened (F26, F37)
        if (auth && dcOpen) wsRetry = max(now() + 2000, wsAt + 2500) else retry()
    }

    private fun wsMsg(type: String, payload: JsonObject) { if (wsUp) host.wsSend(ws, obj("type" to type, "payload" to payload, "dst" to Auth.peerId(room)).toString()) }

    private fun dial() {
        val id = "dc_" + Codec.code(11, host::random).lowercase()
        val c = Pc(id, RtcKind.DATA); pcs[id] = c; dc = c; host.rtcOpen(id, RtcKind.DATA, id, ice())
    }

    private fun ice(): List<IceServer> = (if (iceCreds.isNotEmpty()) iceCreds else if (signalOverride != null) emptyList() else DEFAULT_ICE) + listOfNotNull(ownRelay)

    private fun onCall(p: JsonObject) {
        val id = p.s("connectionId"); val sdp = p.o("sdp")?.s("sdp") ?: return
        if (!auth || !Rx.conn.matches(id) || id.length > 64 || id in pcs) return
        watch?.let(::close)
        val c = Pc(id, RtcKind.WATCH); c.remote = sdp; pcs[id] = c; watch = c; frN = -1; frAt = now(); apN = -1; apAt = now(); prev = null; net = null; frozen = false
        host.play(null); host.rtcOpen(id, RtcKind.WATCH, "", ice()); host.rtcRemote(id, "offer", sdp)
    }

    fun onLocalDescription(pc: String, type: String, sdp: String) {
        val c = pcs[pc] ?: return; c.local = sdp
        val o = if (type == "offer") "OFFER" else "ANSWER"
        val body = LinkedHashMap<String, JsonElement>()
        body["sdp"] = obj("type" to type, "sdp" to sdp); body["type"] = el(if (c.kind == RtcKind.DATA) "data" else "media"); body["connectionId"] = el(pc)
        if (c.kind == RtcKind.DATA) { body["label"] = el(pc); body["reliable"] = el(true); body["serialization"] = el("json") }
        wsMsg(o, JsonObject(body)); for (e in c.early) wsMsg("CANDIDATE", e); c.early.clear()
    }

    fun onLocalCandidate(pc: String, candidate: String, mid: String?, line: Int) {
        val c = pcs[pc] ?: return; if (candidate.isEmpty()) return
        val e = obj("candidate" to obj("candidate" to candidate, "sdpMid" to mid, "sdpMLineIndex" to line), "type" to if (c.kind == RtcKind.DATA) "data" else "media", "connectionId" to pc)
        if (c.local.isEmpty()) c.early.add(e) else wsMsg("CANDIDATE", e)
    }

    fun onDataOpen(pc: String) { if (dc?.id != pc) return; dcOpen = true; last = now(); if (!ever) { link = Link.AUTHENTICATING; listener.changed() } }

    fun onRtcClosed(pc: String) {
        val c = pcs[pc] ?: return; close(c)
        if (c === dc) { dc = null; dcOpen = false; auth = false; if (ever) lose() else if (!halt) retry() }
    }

    private fun close(c: Pc) {
        if (c.closed) return; c.closed = true; pcs.remove(c.id); host.rtcClose(c.id)
        if (c === watch) { watch = null; host.play(null) }; if (c === talkPc) talkPc = null
    }

    private fun retry() { if (halt || room.isEmpty() || retryAt != 0L) return; retryAt = now() + min(15000L, 4000L + 2000L * retries++) }

    private fun unreachable() { if (!ever) say("Can’t reach the nursery yet. Check that Lullo is open there in nursery mode. Retrying…") else lose(); dc?.let(::close); dc = null; dcOpen = false; retry(); listener.changed() }

    // ---- messages ----
    /** Sends one message to the nursery; checked against the nursery's own rules first. */
    fun send(m: JsonObject): Boolean {
        if (!auth || !dcOpen) return false
        val t = m.s("t"); if (t in FREE) return raw(m)
        refill()
        // the nursery silently ignores controls that come faster than 6 and then 2 a second, so pace them here instead of losing one
        if (t != "talk" && (paced.isNotEmpty() || tokens < 1)) {
            if (!V.valid(m, Wire.TO_NURSERY[t] ?: return false) || paced.size >= 20) return false
            if (t in LATEST) paced.removeAll { it.s("t") == t }; paced.add(m); return true
        }
        tokens -= 1; return raw(m)
    }
    private val paced = ArrayList<JsonObject>(); private var tokens = 5.0; private var tokenAt = 0L
    private fun refill() { val t = now(); tokens = min(5.0, tokens + (t - tokenAt).coerceIn(0, 60000) / 1000.0 * 1.8); tokenAt = t }
    private fun flush() { refill(); while (paced.isNotEmpty() && tokens >= 1 && auth) { tokens -= 1; raw(paced.removeAt(0)) } }
    private fun raw(m: JsonObject): Boolean {
        val d = dc ?: return false; val t = m.s("t")
        check(V.valid(m, Wire.TO_NURSERY[t] ?: return false)) { "not a valid message: $t" }
        val s = m.toString(); if (s.length > 1200) return false
        host.rtcSend(d.id, s.encodeToByteArray()); return true
    }

    fun onData(pc: String, data: ByteArray) {
        if (dc?.id != pc) return
        val text = try { data.decodeToString(throwOnInvalidSequence = true) } catch (_: Exception) { return }
        if (text.contains("__peerData")) { val j = try { Wire.json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null }; if (j?.o("__peerData")?.s("type") == "close") onRtcClosed(pc); return }
        handle(Wire.parse(text, Wire.FROM_NURSERY) ?: return); listener.changed()
    }

    private fun handle(m: JsonObject) {
        val t = m.s("t")
        if (!auth) { before(m, t); return }
        if (t == "deny") { val w = m.s("why"); host.save(k("pair"), null); care.wipe(); if (ever) alarm(Alarm.LOST); ever = false; lost = false; stopWith(DENY[w] ?: "The nursery ended this phone’s access."); return }
        last = now()
        when (t) {
            "hello" -> { st = m.s("st"); since = m.l("since"); events = ArrayList(m.a("events").mapNotNull { (it as? JsonObject)?.takeIf { e -> V.time(e["t"] ?: JsonNull) && V.state(e["st"] ?: JsonNull) }?.let { e -> e.l("t") to e.s("st") } }.takeLast(300)); moves = ArrayList(m.a("moves").filter(V.time).map { (it as JsonPrimitive).double.toLong() }) }
            "st" -> { val was = st; st = m.s("st"); since = m.l("since"); events.add(since to st); if (events.size > 300) events.removeAt(0); if (st == "cry" && !offDuty()) alarm(Alarm.CRY); if (was == "cry" && st != "cry") listener.calm(Alarm.CRY) }
            "lv" -> { level = m.n("v")!!; cryT = m.n("c")!!.takeIf { it > 0 } ?: .6; fussT = m.n("s")!!.takeIf { it > 0 } ?: .3; lvAt = now() }
            "mv" -> { moves.add(m.l("at")); if (moves.size > 300) moves.removeAt(0); if (moveAlerts && !offDuty()) alarm(Alarm.MOVE) }
            "info" -> info = m
            "hb" -> { hb = m; hbAt = now(); health() }
            "qi" -> { val first = qi == null; qi = m; if (first && m.s("m") != qualityWanted) send(obj("t" to "qm", "m" to qualityWanted)) }
            "ob" -> ob = if (m.b("v")) m.s("k") else ""
            "nst" -> nst = m
            "mfp" -> onBind(m)
            "talkoff" -> if (talking) { talk(false); say("Talk stops after 60 seconds. Hold again to keep talking.") }
            "nope" -> { care.refused(m.s("what")); say("This phone’s access doesn’t allow that.") }
            "devs" -> { devs = m; val n = m.a("pend").size; if (n > pendSeen) alarm(Alarm.JOIN); pendSeen = n }
            "inv" -> invite = m
            "cleared" -> { events.clear(); moves.clear() }
            else -> care.onMessage(t, m)
        }
    }

    private fun before(m: JsonObject, t: String) {
        when (t) {
            "chal" -> challenge(m)
            "wait" -> { if (!pend) pendAt = now(); pend = true; last = now(); link = Link.WAITING; msg = "On the nursery screen, check the device number ${me.take(4)}-${me.substring(4, 8)} and tap Accept." }
            "deny" -> { val w = m.s("why"); if (w == "busy" || w == "session") { say(DENY[w]!!); dc?.let(::close); dc = null; dcOpen = false; retryAt = now() + if (w == "busy") 60000 else 4000 } else refuse(DENY[w] ?: "The nursery refused this phone.") }
            "ok" -> if (!okBusy) { okBusy = true; if (accept(m)) { okBusy = false; val h = held; held = ArrayList(); for (x in h) handle(x) } }
            // messages that overtook the check of `ok` (F35); only kinds the nursery sends right behind it, at most 60
            else -> if (okBusy || t in HOLD) if (held.size < 60) held.add(m)
        }
    }

    private fun challenge(m: JsonObject) {
        if (chal) return; chal = true; val c = dc ?: return
        if (m.i("v") != 2) { refuse("The nursery is running an older version of Lullo. Reload Lullo on the nursery, then try again."); return }
        val pk = m.s("pk"); val pr = pair()
        if (pr != null && pr.s("room") == room && inv.isEmpty()) { if (!Codec.same(pk, pr.s("nk"))) { refuse("This isn’t the nursery this phone paired with, so nothing was sent to it."); return } }
        else if (fpin.isNotEmpty()) { if (!Codec.same(Auth.deviceId(pk), fpin)) { stopWith("This invite doesn’t match the nursery that answered. Scan the QR code again."); return } }
        else if (inv.isEmpty()) { stopWith("This phone isn’t paired with that nursery. Scan a new invite on the nursery screen."); return }
        val fP = Auth.fingerprint(c.local); val fN = Auth.fingerprint(c.remote); if (fP.isEmpty() || fN.isEmpty()) { refuse(DENY.getValue("session")); return }
        val nP = Codec.b64u(host.random(16)); transcript = Auth.transcript(room, m.s("n"), nP, pk, key.publicKey, fN, fP); nk = pk
        val sig = Auth.sign(key, "P|$transcript") ?: run { stopWith("This phone’s key store refused to sign. Unlock the phone and try again."); return }
        raw(obj("t" to "auth", "v" to 2, "n" to nP, "pk" to key.publicKey, "sig" to sig, "name" to name, "inv" to if (inv.isEmpty()) null else Auth.mac(inv, "INV|$transcript")))
    }

    /** The nursery proves itself: its signature over the same transcript, and for a typed code, that it knew the invitation. */
    private fun accept(m: JsonObject): Boolean {
        if (transcript.isEmpty() || !Auth.verify(verifier, nk, m.s("sig"), "N|$transcript")) { refuse("The nursery couldn’t prove who it is, so this phone stopped talking to it."); return false }
        if (inv.isNotEmpty() && fpin.isEmpty() && !Codec.same(m.s("pv").ifEmpty { null }, Auth.mac(inv, "NINV|$transcript"))) { stopWith("The nursery couldn’t prove it made this invite. Ask for a new invite."); return false }
        if (m.s("id") != me) return false
        auth = true; pend = false; role = m.s("role"); expires = m.l("exp"); inv = ""; fpin = ""; retries = 0; last = now(); qi = null; ob = ""; pendSeen = 0
        host.save(k("pair"), obj("room" to room, "nk" to nk, "role" to role, "exp" to expires).toString())
        ever = true; if (lost) { lost = false; listener.calm(Alarm.LOST); say("Reconnected to the nursery") } else msg = ""
        link = Link.CONNECTED
        if (can("push") && infra != null) send(obj("t" to "wcap", "ch" to "wp", "c" to cap, "f" to capFuss))
        if (can("manage")) send(obj("t" to "devs"))
        if (can("hist")) care.connected() else care.wipe()
        return true
    }

    fun can(c: String) = Wire.CAN[role]?.contains(c) == true

    // ---- calls: nothing is shown or sent before both sides agree on the DTLS fingerprints ----
    private fun matches(c: Pc, m: JsonObject): Boolean { val mine = Auth.fingerprint(c.local); val theirs = Auth.fingerprint(c.remote); return mine.isNotEmpty() && theirs.isNotEmpty() && Codec.same(m.s("l"), theirs) && Codec.same(m.s("r"), mine) }
    private fun onBind(m: JsonObject) {
        val id = m.s("id"); val w = watch; val tk = talkPc
        if (w?.id == id) {
            if (matches(w, m)) { if (!w.ok) { w.ok = true; frAt = now(); apAt = now(); send(obj("t" to "mfp", "id" to id, "l" to Auth.fingerprint(w.local), "r" to Auth.fingerprint(w.remote))); host.play(id) } }
            else { close(w); say("The video didn’t come from your nursery, so it was blocked. Reconnecting…"); lose() }
        } else if (tk?.id == id) {
            if (matches(tk, m)) { tk.ok = true; if (talking) host.talk(id, true) } else { close(tk); if (talking) talk(false); say("Talk-back was blocked because the call didn’t match this session.") }
        }
    }

    /** Prepare talk-back (after the microphone is allowed); the line opens now, the microphone only while [talk] is on. */
    fun prepareTalk() { if (auth && can("talk") && talkPc == null) { val id = "mc_" + Codec.code(11, host::random).lowercase(); val c = Pc(id, RtcKind.TALK); pcs[id] = c; talkPc = c; host.rtcOpen(id, RtcKind.TALK, "", ice()) } }
    fun talk(on: Boolean) {
        if (on == talking) return
        if (on) { if (!auth) { say("Not connected to the nursery right now"); return }; prepareTalk() }
        talking = on; talkPc?.takeIf { it.ok }?.let { host.talk(it.id, on) }; if (auth) send(obj("t" to "talk", "on" to on)); if (!on) talkIdle = now(); listener.changed()
    }

    /** Tells the nursery what this phone's talk call looks like, once its answer is known (`bindCall`). */
    private fun talkBind() { val c = talkPc ?: return; val l = Auth.fingerprint(c.local); val r = Auth.fingerprint(c.remote); if (!c.ok && l.isNotEmpty() && r.isNotEmpty() && c.early.isEmpty() && !told.contains(c.id)) { told.add(c.id); send(obj("t" to "mfp", "id" to c.id, "l" to l, "r" to r)) } }
    private val told = HashSet<String>()

    // ---- watchdogs: call every second ----
    fun second() {
        val t = now(); tick++
        if (wsUp && t - wsHb >= 5000) { wsHb = t; host.wsSend(ws, "{\"type\":\"HEARTBEAT\"}") }
        if (wsRetry != 0L && t >= wsRetry && ws == 0 && !halt) connectWs()
        if (iceRef != 0L && t > iceRef && infra?.ice == true) fetchIce {}
        if (room.isEmpty() || halt) return
        if (tick % 3 == 0L || talking) { if (auth) send(obj("t" to "ping")) else if (pend && dcOpen) raw(obj("t" to "ping")) }
        if (auth) { talkBind(); flush() }
        if (!talking && talkPc != null && t - talkIdle > 30000) talkPc?.let(::close)
        if (auth && hbAt > 0 && t - hbAt > 9000 && !lost) { hb = null; hbAt = 0 }
        // never wait for approval forever: a fake nursery could hold a waiting phone open to try guessing a typed invite
        if (!auth && pend && t - pendAt > 150000) { pend = false; dc?.let(::close); refuse("No one accepted this phone in time. Make a new invite on the nursery and try again.") }
        if (ever && !lost && t - last > 8000) lose()
        if (lost && t - alarmAt > 15000) alarm(Alarm.LOST)
        if (retryAt != 0L && t >= retryAt) openPeer()
        else if (lost && t - lastTry > 12000) openPeer()
        else if (!ever && !auth && !pend && !lost && t - lastTry > 15000) { say("Still trying to reach the nursery. Check that the nursery screen is open."); openPeer() }
        if (!lost && micOk() && st == "cry" && t - alarmAt > 12000 && auth && (!offDuty() || t - since > 180000)) alarm(Alarm.CRY)
        if (tick % 2 == 0L) stats()
        care.second(); listener.changed()
    }

    private fun lose() { if (lost) return; lost = true; auth = false; if (talking) talk(false); link = Link.RECONNECTING; alarm(Alarm.LOST); retry() }
    private fun refuse(text: String) { if (ever) { msg = text; if (!lost) lose(); dc?.let(::close); dc = null; dcOpen = false } else stopWith(text) }
    private fun stopWith(text: String) { halt = true; auth = false; pend = false; for (p in pcs.values.toList()) close(p); dc = null; dcOpen = false; if (ws != 0) { host.wsClose(ws); ws = 0; wsUp = false }; link = Link.STOPPED; msg = text; hb = null }
    private fun say(t: String) { msg = t; listener.message(t) }
    private fun alarm(a: Alarm) { if (a == Alarm.CRY || a == Alarm.LOST) alarmAt = now(); if (alertsOn || a == Alarm.LOST) listener.alarm(a) }
    private fun offDuty(): Boolean { val d = info?.s("duty") ?: ""; return d.isNotEmpty() && d != me }
    private fun micOk() = hb == null || hb!!.i("mic") == 1

    private fun stats() {
        val w = watch?.takeIf { it.ok && auth } ?: return
        host.rtcStats(w.id) { s ->
            if (s == null || watch !== w) return@rtcStats
            val t = now(); val off = info?.get("video") == JsonPrimitive(false) || qualityWanted == "audio"
            val was = frozen to mute
            if (!off && s.framesDecoded >= 0) { if (s.framesDecoded != frN) { frN = s.framesDecoded; frAt = t; frozen = false } else if (t - frAt > 6000) frozen = true } else frozen = false
            val moving = s.audioPackets >= 0 && s.audioPackets != apN
            if (s.audioPackets >= 0) { if (moving) { apN = s.audioPackets; apAt = t; mute = false } else if (t - apAt > 6000) mute = true }
            if (frozen && qi != null && !off && hb?.i("cam") == 1 && moving && t - rvAt > 20000) { rvAt = t; send(obj("t" to "rv")) }
            prev?.let { (pt, p) ->
                val dt = (t - pt) / 1000.0; if (dt <= 0) return@let
                val dl = max(0L, s.lost - p.lost); val dr = max(0L, s.received - p.received)
                net = Net(if (s.framesDecoded >= 0 && p.framesDecoded >= 0) max(0L, s.framesDecoded - p.framesDecoded) / dt else null, if (dl + dr > 0) dl * 100.0 / (dl + dr) else null, s.rttMs, max(0L, s.bytes - p.bytes) * 8 / dt / 1000, s.relayed, s.hasPath, s.width, s.height)
                weak = if ((net!!.lossPct ?: 0.0) > 15 || s.rttMs > 1500) weak + 1 else 0
            }
            prev = t to s; if (was != (frozen to mute)) health()
        }
    }

    private fun warnings(): List<String> {
        val h = hb; val w = ArrayList<String>()
        if (h != null) {
            if (!h.b("vis")) w.add("Monitoring interrupted: Lullo isn’t on screen on the nursery device, so the camera and cry detection may have paused.")
            if (h.i("mic") == 2) w.add("Sound unavailable: the nursery microphone stopped, so crying can’t be detected.")
            if (h.i("cam") == 2) w.add("Camera unavailable: the nursery camera stopped, so there is no picture and movement can’t be detected.")
            if (h.i("bat") in 0..15 && !h.b("chg")) w.add("Nursery battery low (${h.i("bat")}%). Plug it in.")
        }
        if (ob.isNotEmpty() && auth && !lost && h?.i("cam") != 2) w.add(if (ob == "dark") "Picture very dark: the camera may be covered or the room too dark to see." else "Camera may be covered or facing a wall: the picture shows almost no detail.")
        if (frozen) w.add("Video frozen: the picture isn’t updating, so it isn’t live.")
        if (mute && micOk()) w.add("Can’t hear the nursery: sound has stopped reaching this phone. Cry alerts from the nursery still come through.")
        if (weak >= 2) w.add("Weak connection: video and sound may lag or drop out.")
        return w
    }
    private fun health() { val h = hb; val bad = (h != null && (h.i("mic") == 2 || h.i("cam") == 2 || !h.b("vis"))) || frozen || (mute && micOk()); if (bad && !badBefore && !lost) alarm(Alarm.LOST); badBefore = bad }

    /** The state word, never Quiet unless the connection, the nursery's microphone and its screen are all known to be working (`pState`). */
    private fun word(): Pair<String, String> {
        val h = hb
        return when {
            room.isEmpty() -> "Not watching" to "unk"
            lost -> "Not connected" to "off"
            !auth -> (if (pend) "Waiting for approval" else if (link == Link.STOPPED) "Not connected" else "Connecting") to if (link == Link.STOPPED) "off" else "unk"
            h == null -> "Checking" to "unk"
            !h.b("vis") -> "Monitoring interrupted" to "warn"
            h.i("mic") != 1 -> "Sound unavailable" to "warn"
            else -> when (st) { "cry" -> "Crying" to "cry"; "fuss" -> "Fussing" to "fuss"; else -> "Quiet" to "quiet" }
        }
    }

    val state: State get() { val (w, tone) = word(); return State(link, lost, role, room, st, since, last, w, tone, warnings(), if (auth && !lost && micOk() && now() - lvAt < 2500) level else 0.0, cryT, fussT, lvAt, info, hb, qi,
        watch?.ok == true && !lost && !frozen && hb?.i("cam") != 2, frozen, talking, net, msg, events.toList(), moves.toList(), devs, invite, nst) }

    // ---- controls ----
    fun quality(m: String) { if (m !in Wire.QUALITY) return; qualityWanted = m; send(if (qi != null) obj("t" to "qm", "m" to m) else obj("t" to "q", "v" to if (m == "low") "low" else "high")); frozen = false; frAt = now(); listener.changed() }
    fun sound(kind: String, k: String) = send(obj("t" to if (kind == "song") "song" else "snd", "k" to k))
    fun stopSound() = send(obj("t" to "stop"))
    fun volume(v: Int) = send(obj("t" to "vol", "v" to v.coerceIn(0, 100)))
    fun timer(minutes: Int) = send(obj("t" to "timer", "v" to minutes))
    fun light(c: String, b: Int) = send(obj("t" to "light", "c" to c, "b" to b.coerceIn(0, 100)))
    fun sensitivity(v: Int) = send(obj("t" to "sens", "v" to v.coerceIn(10, 100)))
    fun autoSoothe(on: Boolean) = send(obj("t" to "auto", "v" to on))
    fun switchCamera() = send(obj("t" to "flip"))
    fun duty(on: Boolean) = send(obj("t" to "duty", "on" to on))
    fun makeInvite(role: String) = send(obj("t" to "mkinv", "role" to role))
    fun approve(rid: String) = send(obj("t" to "approve", "rid" to rid))
    fun reject(rid: String) = send(obj("t" to "reject", "rid" to rid))
    fun revoke(id: String) = send(obj("t" to "revoke", "id" to id))
    fun testAlert() = send(obj("t" to "ptest"))

    // ---- Lullo's own services: signed requests with this device's key (services/src/auth.js) ----
    private fun serviceToken(purpose: String, subject: String): String? {
        val i = infra ?: return null; val ts = now().toString()
        return "1.$ts.${key.publicKey}." + (Auth.sign(key, "lullo-svc-1|$purpose|${i.api}|$subject|$ts") ?: return null)
    }
    private fun post(path: String, body: JsonObject?, purpose: String, done: (Int, JsonObject?) -> Unit) {
        val i = infra ?: return done(0, null); val s = body?.toString() ?: ""
        val tok = serviceToken(purpose, when (purpose) { "push-del" -> body!!.s("sid"); "ice" -> ""; else -> Codec.b64u(Codec.sha256(s.encodeToByteArray())) }) ?: return done(0, null)
        host.http("POST", i.api + path, mapOf("content-type" to "application/json", "authorization" to "Lullo $tok"), s) { c, b -> done(c, try { b?.let { Wire.json.parseToJsonElement(it) as? JsonObject } } catch (_: Exception) { null }) }
    }
    private val ICEURL = Regex("^(stun|turns?):[^\\s]+$")
    private fun fetchIce(then: () -> Unit) {
        iceBusy = true
        post("/v1/ice", null, "ice") { c, j ->
            iceBusy = false; val l = j?.a("iceServers")?.mapNotNull { it as? JsonObject }?.map { x -> val u = x["urls"]; IceServer(if (u is JsonArray) u.map { (it as? JsonPrimitive)?.content ?: "" } else listOf(x.s("urls")), x.s("username").ifEmpty { null }, x.s("credential").ifEmpty { null }) }
            if (c == 200 && l != null && l.size <= 8 && l.all { s -> s.urls.isNotEmpty() && s.urls.all { ICEURL.matches(it) && it.length < 200 } }) { iceCreds = l; iceRef = now() + (j.n("ttl") ?: 600.0).coerceIn(60.0, 172800.0).toLong() * 500 }
            else iceRef = now() + 60000
            then()
        }
    }
    /** Register this phone's APNs or FCM token with Lullo's alert service and hand the nursery the capability. */
    fun registerPush(type: String, pushToken: String, fussing: Boolean, done: (Boolean) -> Unit) {
        if (infra?.push != true) return done(false)
        post("/v1/push/sub", obj(type to pushToken), "push-sub") { c, j ->
            val x = j?.s("cap") ?: ""; if (c != 200 || !Rx.cap.matches(x)) return@post done(false)
            cap = x; capFuss = fussing; host.save(k("caps"), x); if (auth && can("push")) send(obj("t" to "wcap", "ch" to "wp", "c" to x, "f" to fussing)); done(true)
        }
    }
    fun unregisterPush() { val sid = cap.substringBefore('.'); if (sid.length == 16) post("/v1/push/unsub", obj("sid" to sid), "push-del") { _, _ -> }; cap = ""; host.save(k("caps"), null); if (auth && can("push")) send(obj("t" to "wcap", "ch" to "wp", "c" to "", "f" to false)) }
    val pushRegistered get() = cap.isNotEmpty()

    private val DENY = mapOf("rejected" to "The nursery didn’t accept this phone.", "removed" to "This phone was removed from the nursery. Ask for a new invite.", "invite" to "That invite didn’t work. It may have expired or been used already. Make a new one on the nursery.",
        "unknown" to "This phone isn’t paired with that nursery. Scan a new invite on the nursery screen.", "busy" to "The nursery is busy. Trying again in a minute…", "signature" to "Pairing failed. Make a new invite on the nursery.",
        "update" to "This phone needs the latest Lullo. Update the app, then try again.", "session" to "Pairing failed. Trying again…")
}
