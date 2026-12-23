package app.lullo.core

import kotlinx.serialization.json.*
import kotlin.math.floor

/** Patterns for every id, key and code on the wire (`RE` in index.html). */
object Rx {
    val inv = Regex("^[A-Z0-9]{10}$"); val pk = Regex("^[A-Za-z0-9_-]{87}$"); val sig = Regex("^[A-Za-z0-9_-]{86}$")
    val mac = Regex("^[A-Za-z0-9_-]{43}$"); val nonce = Regex("^[A-Za-z0-9_-]{22}$"); val id = Regex("^[A-Za-z0-9_-]{16}$")
    val code = Regex("^[A-Z0-9]{8}$"); val topic = Regex("^lullo-[a-z0-9]{26}$"); val fp = Regex("^[a-z0-9-]{1,16} [0-9A-F:]{1,200}$")
    val room = Regex("^[A-Z0-9]{12}$"); val name = Regex("^[^<>\\u0000-\\u001f\\u007f]*$"); val conn = Regex("^[A-Za-z0-9_-]+$")
    val cap = Regex("^[A-Za-z0-9_-]{16}\\.[A-Za-z0-9_-]{32}$"); val rid = Regex("^[A-Z0-9]{8,16}$"); val rop = Regex("^[A-Za-z0-9]{8,16}$")
    val ep = Regex("^[A-Z0-9]{12}$"); val bp = Regex("^[a-z0-9]{1,8}$"); val why = Regex("^[a-z]+$"); val ver = Regex("^[0-9.-]+$")
    val text = Regex("^[^<>\\u0000-\\u0009\\u000b-\\u001f\\u007f]*$"); val log = Regex("^[A-Z0-9]{1,16}$")
}

typealias Check = (JsonElement) -> Boolean

/** One field's rule; [opt] fields may be missing. */
class F(val opt: Boolean, val check: Check)

/** Rules for a whole message: known keys only, every value typed and bounded. */
typealias Spec = Map<String, F>

object V {
    fun str(max: Int, re: Regex? = null): Check = { e -> e is JsonPrimitive && e.isString && e.content.length <= max && (re == null || re.matches(e.content)) }
    private fun d(e: JsonElement): Double? = if (e is JsonPrimitive && !e.isString && e !is JsonNull && e.booleanOrNull == null) e.doubleOrNull?.takeIf { it.isFinite() } else null
    fun num(a: Double, b: Double): Check = { e -> d(e)?.let { it in a..b } ?: false }
    fun int(a: Double, b: Double): Check = { e -> d(e)?.let { it in a..b && floor(it) == it } ?: false }
    val bool: Check = { e -> e is JsonPrimitive && !e.isString && e.booleanOrNull != null && (e.content == "true" || e.content == "false") }
    fun oneOf(vararg s: String): Check = { e -> e is JsonPrimitive && e.isString && e.content in s }
    fun oneOfN(vararg n: Int): Check = { e -> d(e)?.let { x -> n.any { it.toDouble() == x } } ?: false }
    fun arr(max: Int): Check = { e -> e is JsonArray && e.size <= max }
    fun pairs(max: Int, f: Check): Check = { e -> e is JsonArray && e.size <= max && e.all(f) }
    val obj: Check = { it is JsonObject }
    fun orNull(f: Check): Check = { it is JsonNull || f(it) }
    val time = num(0.0, 4e12); val ts = num(1e12, 4e12); val ml = num(0.0, 2000.0)
    val name = str(24, Rx.name); val state = oneOf("quiet", "fuss", "cry")
    fun text(n: Int) = str(n, Rx.text)

    fun req(c: Check) = F(false, c)
    fun opt(c: Check) = F(true, c)

    fun valid(m: JsonObject, spec: Spec): Boolean {
        if (m.size > 16) return false
        for (k in m.keys) if (k != "t" && k !in spec) return false
        for ((k, f) in spec) { val v = m[k]; if (v == null) { if (!f.opt) return false } else if (!f.check(v)) return false }
        return true
    }
}

object Wire {
    val json = Json { isLenient = false; explicitNulls = true }
    val ROLES = listOf("owner", "parent", "viewer")
    val CAN = mapOf(
        "owner" to setOf("view", "talk", "ctl", "hist", "log", "push", "duty", "manage"),
        "parent" to setOf("view", "talk", "ctl", "hist", "log", "push", "duty"),
        "viewer" to setOf("view"),
    )
    val SOUNDS = listOf("shush", "white", "rain", "brown", "ocean", "heart")
    val SONGS = listOf("twinkle", "jacques", "lune", "drift")
    val LIGHTS = linkedMapOf("peach" to 0xffb385, "candle" to 0xffd59a, "rose" to 0xff9fb0, "lilac" to 0xc9a8ff, "sea" to 0x8fd0ff)
    val QUALITY = listOf("auto", "low", "std", "high", "audio")
    val RETENTION = intArrayOf(0, 7, 30, 90, 365, 730)
    private val role = V.oneOf("owner", "parent", "viewer")
    private val q = V.oneOf("auto", "low", "std", "high", "audio")
    private val op = V.str(16, Rx.rop); private val rid = V.str(16, Rx.rid); private val mfp = V.str(220, Rx.fp)
    private val mfpSpec: Spec = mapOf("id" to V.req(V.str(64, Rx.conn)), "l" to V.req(mfp), "r" to V.req(mfp))
    private val labels = V.oneOf("off", "quiet", "learn", "paused", "cry", "talk", "music", "noise", "other")

    /** nursery → phone (`FROM_N`). */
    val FROM_NURSERY: Map<String, Spec> = mapOf(
        "chal" to mapOf("v" to V.req(V.oneOfN(1, 2)), "n" to V.req(V.str(22, Rx.nonce)), "pk" to V.req(V.str(87, Rx.pk))),
        "wait" to emptyMap(), "deny" to mapOf("why" to V.req(V.str(20, Rx.why))),
        "ok" to mapOf("sig" to V.req(V.str(86, Rx.sig)), "role" to V.req(role), "exp" to V.req(V.time), "id" to V.req(V.str(16, Rx.id)), "pv" to V.opt(V.str(43, Rx.mac))),
        "hello" to mapOf("st" to V.req(V.state), "since" to V.req(V.time), "on" to V.opt(V.time), "events" to V.req(V.arr(300)), "moves" to V.req(V.arr(300)), "logs" to V.req(V.arr(500)), "role" to V.req(role)),
        "info" to mapOf("duty" to V.req(V.orNull(V.str(16, Rx.id))), "dutyName" to V.req(V.str(24)), "push" to V.req(V.orNull(V.obj)), "play" to V.req(V.orNull(V.obj)), "light" to V.req(V.obj),
            "sens" to V.req(V.num(0.0, 100.0)), "auto" to V.req(V.bool), "timer" to V.req(V.num(0.0, 60.0)), "vol" to V.req(V.num(0.0, 100.0)), "parents" to V.req(V.num(0.0, 99.0)), "cams" to V.req(V.num(0.0, 99.0)), "video" to V.req(V.bool), "ver" to V.opt(V.str(20, Rx.ver))),
        "st" to mapOf("st" to V.req(V.state), "since" to V.req(V.time)),
        "lv" to mapOf("v" to V.req(V.num(0.0, 1.0)), "c" to V.req(V.num(0.0, 2.0)), "s" to V.req(V.num(0.0, 2.0))),
        "mv" to mapOf("at" to V.req(V.time)), "logs" to mapOf("items" to V.req(V.arr(500))), "cleared" to emptyMap(), "talkoff" to emptyMap(), "nope" to mapOf("what" to V.req(V.str(12))),
        "care" to mapOf("ep" to V.req(V.str(12, Rx.ep)), "seq" to V.req(V.int(0.0, 9e15)), "ret" to V.req(V.oneOfN(*RETENTION)), "now" to V.req(V.time), "full" to V.req(V.bool), "more" to V.req(V.bool), "items" to V.req(V.arr(400))),
        "cok" to mapOf("op" to V.req(op)), "cno" to mapOf("op" to V.req(op), "why" to V.req(V.str(12, Rx.why)), "r" to V.opt(V.obj)),
        "mfp" to mfpSpec,
        "hb" to mapOf("cam" to V.req(V.oneOfN(0, 1, 2)), "mic" to V.req(V.oneOfN(0, 1, 2)), "vis" to V.req(V.bool), "bat" to V.req(V.num(-1.0, 100.0)), "chg" to V.req(V.bool)),
        "qi" to mapOf("m" to V.req(q), "lv" to V.req(V.int(0.0, 2.0)), "why" to V.req(V.oneOf("", "loss", "delay", "bandwidth", "cpu"))),
        "nst" to mapOf("at" to V.req(V.time), "nt" to V.req(V.str(10, Regex("^[a-z]*$"))), "wp" to V.req(V.str(10, Regex("^[a-z]*$"))), "rcv" to V.req(V.bool), "test" to V.req(V.bool)),
        "ob" to mapOf("v" to V.req(V.bool), "k" to V.req(V.oneOf("", "dark", "flat"))),
        "sai" to mapOf("on" to V.req(V.bool), "l" to V.req(labels), "c" to V.req(V.int(0.0, 100.0)), "lr" to V.req(V.bool), "md" to V.req(V.oneOf("full", "lite", "paused")), "sm" to V.req(V.bool)),
        "devs" to mapOf("list" to V.req(V.arr(50)), "pend" to V.req(V.arr(10))),
        "inv" to mapOf("link" to V.req(V.str(400)), "room" to V.req(V.str(12, Rx.room)), "short" to V.req(V.str(10, Rx.inv)), "exp" to V.req(V.time), "role" to V.req(V.str(8))),
        "profs" to mapOf("list" to V.req(V.arr(6)), "cur" to V.req(V.str(8, Rx.bp)), "why" to V.opt(V.str(8, Rx.why))),
        "pacl" to mapOf("list" to V.req(V.arr(50))),
    )

    /** phone → nursery (`TO_N`): what this app sends is checked against the same rules before it goes out. */
    val TO_NURSERY: Map<String, Spec> = mapOf(
        "auth" to mapOf("v" to V.req(V.oneOfN(1, 2)), "n" to V.req(V.str(22, Rx.nonce)), "pk" to V.req(V.str(87, Rx.pk)), "sig" to V.req(V.str(86, Rx.sig)), "name" to V.req(V.name), "inv" to V.opt(V.str(43, Rx.mac))),
        "ping" to emptyMap(), "name" to mapOf("name" to V.req(V.name)), "q" to mapOf("v" to V.req(V.oneOf("low", "high"))), "qm" to mapOf("m" to V.req(q)), "rv" to emptyMap(), "mfp" to mfpSpec,
        "snd" to mapOf("k" to V.req(V.oneOf(*SOUNDS.toTypedArray()))), "song" to mapOf("k" to V.req(V.oneOf(*SONGS.toTypedArray()))), "stop" to emptyMap(),
        "vol" to mapOf("v" to V.req(V.int(0.0, 100.0))), "timer" to mapOf("v" to V.req(V.oneOfN(0, 15, 30, 60))), "light" to mapOf("c" to V.req(V.oneOf(*LIGHTS.keys.toTypedArray())), "b" to V.req(V.int(0.0, 100.0))),
        "sens" to mapOf("v" to V.req(V.int(10.0, 100.0))), "auto" to mapOf("v" to V.req(V.bool)), "flip" to emptyMap(), "talk" to mapOf("on" to V.req(V.bool)), "duty" to mapOf("on" to V.req(V.bool)),
        "push" to mapOf("topic" to V.req(V.orNull(V.str(32, Rx.topic)))), "ptest" to emptyMap(),
        "wcap" to mapOf("ch" to V.req(V.oneOf("nt", "wp")), "c" to V.req { e -> e is JsonPrimitive && e.isString && (e.content.isEmpty() || Rx.cap.matches(e.content)) }, "f" to V.req(V.bool)),
        "csync" to mapOf("ep" to V.opt(V.str(12, Rx.ep)), "seq" to V.req(V.int(0.0, 9e15))),
        "cput" to mapOf("op" to V.req(op), "r" to V.req { it is JsonObject && CareRules.valid(it, false) }, "b" to V.opt(V.int(1.0, 9e15))),
        "cdel" to mapOf("op" to V.req(op), "id" to V.req(rid)),
        "ctmr" to mapOf("op" to V.req(op), "id" to V.req(rid), "a" to V.req(V.oneOf("pause", "resume", "switch", "stop")), "at" to V.opt(V.ts), "s" to V.opt(V.oneOf("L", "R"))),
        "cmilk" to mapOf("op" to V.req(op), "id" to V.req(rid), "a" to V.req(V.oneOf("use", "discard", "thaw", "move")), "ml" to V.opt(V.num(.1, 2000.0)), "st" to V.opt(V.oneOf("room", "fridge", "freezer")), "at" to V.opt(V.ts)),
        "chack" to mapOf("op" to V.req(op), "id" to V.req(rid)), "cret" to mapOf("d" to V.req(V.oneOfN(*RETENTION))),
        "cfb" to mapOf("op" to V.req(op), "id" to V.req(rid), "o" to V.opt(V.pairs(6, V.oneOf(*CareRules.OUTCOMES.keys.toTypedArray()))), "nc" to V.opt(V.oneOf("", "talk", "noise", "other"))),
        "sactl" to mapOf("a" to V.req(V.oneOf("on", "off", "learn", "reset", "clear"))),
        // the log from before the care diary: only an old phone sends these, but a nursery must still judge them the same way
        "log" to mapOf("k" to V.req(V.oneOf("feed", "diaper", "sleep", "wake")), "at" to V.opt(V.num(0.0, 4e12))), "unlog" to mapOf("id" to V.req(V.str(16, Regex("^[A-Z0-9]{1,16}$")))),
        "edlog" to mapOf("id" to V.req(V.str(16, Regex("^[A-Z0-9]{1,16}$"))), "k" to V.req(V.oneOf("feed", "diaper", "sleep", "wake")), "at" to V.req(V.num(0.0, 4e12))),
        "devs" to emptyMap(), "approve" to mapOf("rid" to V.req(V.str(8, Rx.code))), "reject" to mapOf("rid" to V.req(V.str(8, Rx.code))), "revoke" to mapOf("id" to V.req(V.str(16, Rx.id))),
        "mkinv" to mapOf("role" to V.req(V.oneOf("owner", "parent", "viewer", "temp"))), "clearlog" to emptyMap(),
        "prof" to mapOf("id" to V.req(V.str(8, Rx.bp))), "pedit" to mapOf("a" to V.req(V.oneOf("add", "ren", "del")), "id" to V.opt(V.str(8, Rx.bp)), "n" to V.opt(V.name)),
        "pacc" to mapOf("id" to V.req(V.str(16, Rx.id)), "pr" to V.req(V.orNull { e -> e is JsonArray && e.size in 1..6 && e.all(V.str(8, Rx.bp)) })),
    )

    /** Parses and checks one message; null for anything the schema doesn't allow. */
    fun parse(text: String, specs: Map<String, Spec>, max: Int = 16_384): JsonObject? {
        if (text.length > max) return null
        val m = try { json.parseToJsonElement(text) } catch (_: Exception) { return null } as? JsonObject ?: return null
        val t = (m["t"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        return m.takeIf { V.valid(it, specs[t] ?: return null) }
    }
}

fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
fun JsonObject.n(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
fun JsonObject.l(k: String): Long = n(k)?.toLong() ?: 0L
fun JsonObject.i(k: String): Int = n(k)?.toInt() ?: 0
fun JsonObject.b(k: String): Boolean = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false
fun JsonObject.a(k: String): List<JsonElement> = (this[k] as? JsonArray) ?: emptyList()
fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
fun obj(vararg p: Pair<String, Any?>): JsonObject = JsonObject(p.filter { it.second != null }.associate { (k, v) -> k to el(v) })
internal fun el(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Double -> if (v == floor(v) && v in -9e15..9e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is List<*> -> JsonArray(v.map(::el))
    else -> JsonPrimitive(v.toString())
}
