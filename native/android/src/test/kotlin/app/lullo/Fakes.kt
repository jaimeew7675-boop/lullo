package app.lullo

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.lullo.core.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.TimeZone

/** A key in memory; the real app keeps it in secure hardware, which isn't available here. */
class MemoryKey : DeviceKey { private val k = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair(); override val publicKey = Codec.b64u(JvmCrypto.raw(k.public as ECPublicKey)); override fun sign(message: ByteArray) = JvmCrypto.sign(k.private, message) }

/** A pairing server and WebRTC, in memory: both cores talk through it exactly as they would over the internet. */
class Air { private val main = Handler(Looper.getMainLooper()); val peers = HashMap<String, FakeHost>(); val links = HashMap<String, Pc>(); var down = false; private var n = 0
    class Pc(val host: FakeHost, val id: String, val kind: RtcKind, val fp: String) { var other: Pc? = null }
    fun post(f: () -> Unit) { main.post(f) }
    fun open(h: FakeHost, id: String, k: RtcKind): Pc { val p = Pc(h, id, k, "%064X".format(++n).chunked(2).joinToString(":")); links["${h.hashCode()}/$id"] = p; return p }
    fun at(sdp: String) = links.values.firstOrNull { sdp.contains(it.fp) } }
open class FakeHost(private val air: Air, val name: String) : Host, Wired { override lateinit var core: Endpoint; val store = HashMap<String, String?>(); private val pcs = HashMap<String, Air.Pc>(); private var ws = 0; private var peer = ""; val posts = ArrayList<Pair<String, String?>>(); val talking = HashSet<String>(); var playing: String? = null
    private val r = java.security.SecureRandom()
    override fun now() = Clock.now(); override fun random(n: Int) = ByteArray(n).also(r::nextBytes); override fun zone(t: Long) = TimeZone.getDefault().getOffset(t).toLong(); override fun load(key: String) = store[key]; override fun save(key: String, value: String?) { store[key] = value }
    override fun wsOpen(id: Int, url: String, origin: String?) { ws = id; peer = URI(url).query.split('&').first { it.startsWith("id=") }.substring(3); air.post { if (air.down) core.onWsClosed(id) else { air.peers[peer] = this; core.onWsText(id, """{"type":"OPEN"}""") } } }
    override fun wsSend(id: Int, text: String) { val j = Wire.json.parseToJsonElement(text) as JsonObject; val to = j.s("dst"); if (to.isEmpty()) return; val from = peer; air.post { if (!air.down) air.peers[to]?.let { it.core.onWsText(it.ws, JsonObject(j + ("src" to JsonPrimitive(from))).toString()) } } }
    override fun wsClose(id: Int) { if (air.peers[peer] === this) air.peers.remove(peer) }
    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, done: (Int, String?) -> Unit) { posts.add(url to body); air.post { done(if (url.contains("ntfy")) 200 else 404, null) } }
    private fun sdp(p: Air.Pc) = "v=0\r\na=fingerprint:sha-256 ${p.fp}\r\n"
    override fun rtcOpen(pc: String, kind: RtcKind, label: String, ice: List<IceServer>) { val p = air.open(this, pc, kind); pcs[pc] = p; if (kind == RtcKind.DATA || kind == RtcKind.TALK || kind == RtcKind.SEND) air.post { if (pc in pcs) core.onLocalDescription(pc, "offer", sdp(p)) } }
    override fun rtcRemote(pc: String, type: String, sdp: String) { val p = pcs[pc] ?: return; p.other = air.at(sdp); if (type == "offer") air.post { if (pc in pcs) core.onLocalDescription(pc, "answer", sdp(p)) } else if (p.kind == RtcKind.DATA) { val o = p.other!!; air.post { core.onDataOpen(pc); o.host.core.onDataOpen(o.id) } } }
    override fun rtcCandidate(pc: String, candidate: String, mid: String?, line: Int) {}
    override fun rtcSend(pc: String, data: ByteArray) { val o = pcs[pc]?.other ?: return; air.post { if (!air.down && o.id in o.host.pcs) o.host.core.onData(o.id, data) } }
    override fun rtcClose(pc: String) { val p = pcs.remove(pc) ?: return; val o = p.other ?: return; air.post { if (!air.down && o.id in o.host.pcs) o.host.core.onRtcClosed(o.id) } }
    private var f = 0L; private var v = 0L; var still = false; override fun rtcStats(pc: String, done: (RtcStats?) -> Unit) { f += 50; if (!still) v += 50; done(RtcStats(v, f, 0, f * 4, f * 5000, 23, false, 1280, 720, true)) }
    override fun play(pc: String?) { playing = pc }; override fun talk(pc: String, on: Boolean) { if (on) talking.add(pc) else talking.remove(pc) } }
class FakeNursery(air: Air) : FakeHost(air, "nursery"), NurseryHost { var m = Media(1, 1, 2, true, 82, true); var video = false; var bitrate = -1; var hearing: String? = null
    override val db = object : CareDb { val r = LinkedHashMap<String, String>(); var m: String? = null; override fun meta() = m; override fun all() = r.values.toList(); override fun commit(put: Map<String, String>, delete: Collection<String>, meta: String, clear: Boolean): Boolean { if (clear) r.clear(); delete.forEach(r::remove); r.putAll(put); m = meta; return true } }
    override fun media() = m; override fun send(pc: String, video: Boolean, audio: Boolean) { this.video = video }; override fun limit(pc: String, bitrate: Int, fps: Int, scale: Int) { this.bitrate = bitrate }; override fun sendStats(pc: String, done: (SendStats?) -> Unit) = done(null); override fun hear(pc: String?) { hearing = pc }; override fun flip() {} }

/** The app's parts without a phone: real files, but memory keys and the in-memory network. */
class FakeParts(ctx: Context, val air: Air) : Parts { private val keys = HashMap<Int, DeviceKey>(); val hosts = HashMap<Int, FakeHost>(); val room = FakeNursery(air); override fun key(slot: Int) = keys.getOrPut(slot) { MemoryKey() }
    override fun host(slot: Int): Host = object : FakeHost(air, "phone$slot") { override fun load(key: String) = files.load(key); override fun save(key: String, value: String?) = files.save(key, value) }.also { hosts[slot] = it }; override fun nursery() = room
    override val files = Files(ctx, Vault(javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES"))) }

/** A nursery elsewhere, run by the same shared core as the app. */
class Room(air: Air, name: String = "elsewhere") { val host = FakeNursery(air); val n: Nursery = Nursery(host, MemoryKey(), JvmCrypto, {}, "10.0.0").also { host.core = it; it.start() }
    private val main = Handler(Looper.getMainLooper()); var loud = 0.0; private val beat = object : Runnable { var i = 0; override fun run() { if (loud > 0) { val x = FloatArray(4800) { k -> (loud * kotlin.math.sin(2 * Math.PI * 900 * (i * 4800 + k) / 48000)).toFloat() }; n.onAudio(x) } else n.onAudio(FloatArray(4800) { .0008f * ((it * 7919 + i) % 17 - 8) / 8 }); i++; n.tick(); if (on) main.postDelayed(this, 100) } }; var on = true
    init { main.post(beat) }
    fun invite(role: String) = Invite.parse(n.invite(role).link)!! }
