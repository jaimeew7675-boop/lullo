package app.lullo.core

import kotlinx.serialization.json.*

/** Lullo's own services, called with requests signed by this device's key (services/src/auth.js). Used by both roles. */
class Services(private val host: Host, private val key: DeviceKey) {
    companion object {
        const val CLOUD = "wss://0.peerjs.com/"
        const val PEERJS = "1.5.5"
        /** Only used without Lullo's own relay service: the same public servers PeerJS uses by default. */
        val DEFAULT_ICE = listOf(IceServer(listOf("stun:stun.l.google.com:19302")),
            IceServer(listOf("turn:eu-0.turn.peerjs.com:3478", "turn:us-0.turn.peerjs.com:3478"), "peerjs", "peerjsp"))
        private val ICEURL = Regex("^(stun|turns?):[^\\s]+$")
    }
    var infra: Infra? = null
    /** Points at another PeerJS server (tests). */
    var signalOverride: String? = null
    var ownRelay: IceServer? = null
    private var creds: List<IceServer> = emptyList(); private var renewAt = 0L; private var busy = false

    fun token(purpose: String, subject: String): String? {
        val i = infra ?: return null; val ts = host.now().toString()
        return "1.$ts.${key.publicKey}." + (Auth.sign(key, "lullo-svc-1|$purpose|${i.api}|$subject|$ts") ?: return null)
    }
    /** [purpose] null: a request that carries a capability instead of a signature. */
    fun post(path: String, body: JsonObject?, purpose: String?, done: (Int, JsonObject?) -> Unit) {
        val i = infra ?: return done(0, null); val s = body?.toString() ?: ""; val h = mutableMapOf("content-type" to "application/json")
        if (purpose != null) h["authorization"] = "Lullo " + (token(purpose, when (purpose) { "push-del" -> body!!.s("sid"); "ice" -> ""; else -> Codec.b64u(Codec.sha256(s.encodeToByteArray())) }) ?: return done(0, null))
        host.http("POST", i.api + path, h, s) { c, b -> done(c, try { b?.let { Wire.json.parseToJsonElement(it) as? JsonObject } } catch (_: Exception) { null }) }
    }

    /** The signalling address for [peer], with a fresh signed token on Lullo's own server ([plain] on PeerJS's). */
    fun signalUrl(peer: String, plain: String): Pair<String, String?> {
        val i = infra; val own = signalOverride == null && i?.signal != null
        val base = signalOverride ?: i?.signal ?: CLOUD; val tok = if (own) token("signal", peer) ?: "" else plain
        return base + "peerjs?key=${if (own) "lullo" else "peerjs"}&id=$peer&token=$tok&version=$PEERJS" to if (own) i.origin else null
    }

    fun ice(): List<IceServer> = (if (creds.isNotEmpty()) creds else if (signalOverride != null) emptyList() else DEFAULT_ICE) + listOfNotNull(ownRelay)
    /** Relay credentials are due; [then] always runs, with or without new ones. False: nothing to fetch. */
    fun renewIce(then: () -> Unit): Boolean {
        if (infra?.ice != true || busy || host.now() < renewAt) return false
        busy = true
        post("/v1/ice", null, "ice") { c, j ->
            busy = false; val l = j?.a("iceServers")?.mapNotNull { it as? JsonObject }?.map { x -> val u = x["urls"]; IceServer(if (u is JsonArray) u.map { (it as? JsonPrimitive)?.content ?: "" } else listOf(x.s("urls")), x.s("username").ifEmpty { null }, x.s("credential").ifEmpty { null }) }
            if (c == 200 && l != null && l.size <= 8 && l.all { s -> s.urls.isNotEmpty() && s.urls.all { ICEURL.matches(it) && it.length < 200 } }) { creds = l; renewAt = host.now() + (j.n("ttl") ?: 600.0).coerceIn(60.0, 172800.0).toLong() * 500 }
            else renewAt = host.now() + 60000
            then()
        }
        return true
    }
}
