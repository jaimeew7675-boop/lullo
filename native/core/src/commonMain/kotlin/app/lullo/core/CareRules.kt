package app.lullo.core

import kotlinx.serialization.json.*
import kotlin.math.max
import kotlin.math.round

/** Care records: validation, timers and milk, the same rules the nursery applies (index.html, `vRec`, `tmrApply`, `milkApply`). */
object CareRules {
    const val MIN = 60_000L; const val HOUR = 60 * MIN; const val DAY = 24 * HOUR
    val KINDS = linkedMapOf("feed" to "Feed", "breast" to "Breastfeeding", "bottle" to "Bottle", "pump" to "Pumping", "diaper" to "Diaper", "sleep" to "Sleep",
        "wake" to "Woke up", "growth" to "Growth", "act" to "Activity", "appt" to "Appointment", "note" to "Note", "rem" to "Reminder", "hand" to "Handoff", "milk" to "Stored milk",
        "epi" to "Crying or fussing (detected)", "sth" to "Soothing sound", "rtn" to "Routine")
    val OUTCOMES = linkedMapOf("fed" to "Fed", "diaper" to "Changed diaper", "held" to "Held or comforted", "sound" to "Soothing sound", "self" to "Settled on their own", "other" to "Something else")
    val TIMERS = setOf("breast", "pump", "sleep", "act")
    private val DUR = setOf("breast", "bottle", "pump", "sleep", "act", "epi", "sth")
    /** Written by the nursery only: a phone may delete them or add feedback. */
    val NURSERY_ONLY = setOf("epi", "sth")
    private const val DETKEEP = 90
    private val sounds = V.oneOf(*(Wire.SOUNDS + Wire.SONGS).toTypedArray())
    private val nt = V.opt(V.text(300))

    val segments: Check = seg@{ v ->
        if (v !is JsonArray || v.isEmpty() || v.size > 24) return@seg false
        var prev = 0.0
        v.forEachIndexed { i, s ->
            if (s !is JsonArray || s.size != 3 || !V.oneOf("L", "R")(s[0]) || !V.ts(s[1])) return@seg false
            val a = (s[1] as JsonPrimitive).double; if (a < prev) return@seg false
            val b = (s[2] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return@seg false
            if (b == 0.0) { if (i != v.size - 1) return@seg false; prev = a }
            else { if (!V.ts(s[2]) || b < a || b - a > 6 * HOUR) return@seg false; prev = b }
        }
        true
    }
    private val iv = V.oneOf("room", "fridge", "freezer")
    /** Fields a caregiver can set, per kind (ml, g, mm, ms). */
    val FIELDS: Map<String, Spec> = mapOf(
        "feed" to mapOf("n" to nt), "breast" to mapOf("sg" to V.req(segments), "n" to nt),
        "bottle" to mapOf("mk" to V.req(V.oneOf("breast", "formula", "mixed")), "of" to V.opt(V.ml), "ml" to V.opt(V.ml), "n" to nt),
        "pump" to mapOf("sd" to V.req(V.oneOf("L", "R", "B")), "l" to V.opt(V.ml), "r" to V.opt(V.ml), "tot" to V.opt(V.ml), "iv" to V.opt(iv), "n" to nt),
        "diaper" to mapOf("ty" to V.req(V.oneOf("wet", "dirty", "mixed", "dry", "")), "co" to V.opt(V.oneOf("yellow", "green", "brown", "black", "red", "pale", "other")), "cs" to V.opt(V.oneOf("watery", "loose", "soft", "formed", "hard")), "n" to nt),
        "sleep" to mapOf("ca" to V.req(V.oneOf("nap", "night")), "n" to nt), "wake" to mapOf("n" to nt),
        "growth" to mapOf("wg" to V.opt(V.num(300.0, 40000.0)), "ln" to V.opt(V.num(250.0, 1300.0)), "hc" to V.opt(V.num(200.0, 650.0)), "n" to nt),
        "act" to mapOf("a" to V.req(V.oneOf("tummy", "bath", "walk", "play", "other")), "nm" to V.opt(V.text(40)), "n" to nt),
        "appt" to mapOf("a" to V.req(V.oneOf("doctor", "vaccine", "other")), "nm" to V.req(V.text(60)), "n" to nt), "note" to mapOf("n" to V.req(V.text(600))),
        "rem" to mapOf("nm" to V.req(V.text(80)), "rp" to V.opt(V.oneOf("", "day")), "pu" to V.opt(V.bool), "dn" to V.opt(V.bool)), "hand" to mapOf("n" to V.opt(V.text(600))),
        "milk" to mapOf("ml" to V.req(V.num(1.0, 2000.0)), "st" to V.req(V.oneOf("room", "fridge", "freezer", "thawed")), "pa" to V.opt(V.ts), "lb" to V.opt(V.text(24)), "lc" to V.opt(V.text(30)), "n" to nt),
        "epi" to mapOf("pk" to V.req(V.oneOf("fuss", "cry")), "sl" to V.opt(V.oneOf("cry", "talk", "music", "noise", "other")), "sc" to V.opt(V.int(0.0, 100.0)), "sd" to V.opt(V.pairs(8, sounds)),
            "o" to V.opt(V.pairs(6, V.oneOf(*OUTCOMES.keys.toTypedArray()))), "nc" to V.opt(V.oneOf("", "talk", "noise", "other")), "n" to nt),
        "sth" to mapOf("s" to V.req(sounds), "a" to V.opt(V.bool), "vl" to V.opt(V.int(0.0, 100.0))),
        "rtn" to mapOf("nm" to V.req(V.text(60)), "ca" to V.req(V.oneOf("morning", "bed", "feed", "pump", "tummy", "bath", "hand", "custom")), "tm" to V.req(V.int(0.0, 1439.0)), "dw" to V.opt(V.int(1.0, 127.0)), "on" to V.opt(V.bool), "pu" to V.opt(V.bool), "n" to nt),
    )
    /** Fields only the nursery sets. */
    private val MANAGED: Spec = mapOf("rev" to V.req(V.int(1.0, 9e15)), "u" to V.req(V.ts), "by" to V.opt(V.name), "ub" to V.opt(V.name),
        "ak" to V.opt(V.pairs(12) { it is JsonArray && it.size == 2 && V.name(it[0]) && V.ts(it[1]) }), "lf" to V.opt(V.ml),
        "hs" to V.opt(V.pairs(40) { it is JsonArray && it.size == 3 && V.oneOf("store", "use", "discard", "thaw", "move")(it[0]) && V.ts(it[1]) && V.ml(it[2]) }), "x" to V.opt(V.oneOf("", "used", "discarded")),
        "th" to V.opt(V.ts), "mt" to V.opt(V.ts), "inv" to V.opt(V.str(16, Rx.rid)), "sent" to V.opt(V.ts), "ls" to V.opt(V.ts))

    /** [inbound]: from the nursery (its own fields and deletion markers are allowed). */
    fun valid(r: JsonObject, inbound: Boolean): Boolean {
        val k = r.s("k"); val spec = FIELDS[k] ?: return false
        if (!V.str(16, Rx.rid)(r["id"] ?: return false) || !V.ts(r["t"] ?: return false) || r.size > 24) return false
        r["del"]?.let { return inbound && r.n("del") == 1.0 && r.keys.all { x -> x in setOf("id", "k", "t", "del", "rev", "u") } && MANAGED.getValue("rev").check(r["rev"] ?: return false) && V.ts(r["u"] ?: return false) }
        for ((x, v) in r) {
            if (x == "id" || x == "k" || x == "t" || x == "e") continue
            val f = spec[x] ?: (if (inbound) MANAGED[x] else null) ?: return false
            if (!f.check(v)) return false
        }
        for ((x, f) in spec) if (!f.opt && x !in r) return false
        if (inbound && ("rev" !in r || "u" !in r)) return false
        val t = r.n("t")!!
        r["e"]?.let { e ->
            val v = r.n("e") ?: return false
            if (v == 0.0) { if (k !in TIMERS) return false } else if (!(k in DUR && V.ts(e) && v >= t && v - t <= 2 * DAY)) return false
        }
        if (k == "breast") {
            val e = r.n("e") ?: return false; val sg = segs(r); if (sg.first().a < t) return false
            val ls = sg.last(); if (e > 0 && (ls.b == 0L || ls.b > e)) return false
        }
        return true
    }

    data class Seg(val side: String, val a: Long, val b: Long)
    fun segs(r: JsonObject): List<Seg> = r.a("sg").mapNotNull { s -> (s as? JsonArray)?.let { Seg((it[0] as JsonPrimitive).content, (it[1] as JsonPrimitive).double.toLong(), (it[2] as JsonPrimitive).double.toLong()) } }
    private fun segJson(l: List<Seg>) = JsonArray(l.map { JsonArray(listOf(JsonPrimitive(it.side), JsonPrimitive(it.a), JsonPrimitive(it.b))) })
    fun with(r: JsonObject, vararg p: Pair<String, Any?>): JsonObject { val m = LinkedHashMap(r); for ((k, v) in p) if (v == null) m.remove(k) else m[k] = el(v); return JsonObject(m) }

    fun running(r: JsonObject) = r.n("e") == 0.0
    /** The open breastfeeding segment, if the session isn't paused. */
    fun openSeg(r: JsonObject): Seg? = if (running(r)) segs(r).lastOrNull()?.takeIf { it.b == 0L } else null
    fun duration(r: JsonObject, now: Long): Long = when {
        r.s("k") == "breast" -> segs(r).sumOf { max(0L, (if (it.b == 0L) now else it.b) - it.a) }
        running(r) -> max(0L, now - r.l("t"))
        r.l("e") > 0 -> r.l("e") - r.l("t")
        else -> 0
    }

    /** Pause, resume, switch side or stop; null if the timer isn't in a state that allows it. */
    fun timer(r: JsonObject, action: String, at0: Long, side: String? = null): JsonObject? {
        if ("del" in r || !running(r)) return null
        var at = max(at0, r.l("t"))
        if (r.s("k") != "breast") return if (action == "stop") with(r, "e" to at) else null
        val sg = segs(r).toMutableList(); val o = openSeg(r); val last = sg.last()
        at = max(at, if (o != null) o.a else last.b)
        fun close() { sg[sg.size - 1] = last.copy(b = at) }
        var e = 0L
        when (action) {
            "pause" -> { if (o == null) return null; close() }
            "resume" -> { if (o != null || sg.size >= 24) return null; sg.add(Seg(side ?: last.side, at, 0)) }
            "switch" -> { if (sg.size >= 24) return null; val s = side ?: if (last.side == "L") "R" else "L"; if (o != null) { if (o.side == s) return null; close() }; sg.add(Seg(s, at, 0)) }
            "stop" -> { if (o != null) close(); e = max(at, sg.last().b) }
            else -> return null
        }
        if (sg.any { it.b != 0L && it.b - it.a > 6 * HOUR }) return null
        return with(r, "sg" to segJson(sg), "e" to e)
    }

    /** Use, discard, thaw or move stored milk: (new record, "") or (null, reason). Never negative; thawed milk is never refrozen. */
    fun milk(r: JsonObject, action: String, ml: Double?, st: String?, at: Long): Pair<JsonObject?, String> {
        if ("del" in r || r.s("k") != "milk") return null to "gone"
        val left = r.n("lf") ?: r.n("ml")!!; val from = r.s("st"); val hs = r.a("hs").toMutableList()
        fun log(a: String, m: Double) { hs.add(JsonArray(listOf(JsonPrimitive(a), JsonPrimitive(at), el(m)))) }
        fun done(vararg p: Pair<String, Any?>) = with(r, "lf" to left, *p, "hs" to JsonArray(hs.takeLast(40))) to ""
        return when (action) {
            "use", "discard" -> {
                if (left <= 0) return null to "empty"
                val m = ml ?: left; if (m <= 0 || m > left + .05) return null to "amount"
                val rest = max(0.0, round((left - m) * 10) / 10); log(action, round(m * 10) / 10)
                if (rest == 0.0) done("lf" to 0.0, "x" to if (action == "use") "used" else "discarded") else done("lf" to rest)
            }
            "thaw" -> if (from != "freezer" || left <= 0) null to "state" else { log("thaw", left); done("st" to "thawed", "th" to at, "mt" to at) }
            "move" -> when {
                left <= 0 || st !in setOf("room", "fridge", "freezer") || st == from -> null to "state"
                from == "thawed" -> null to if (st == "freezer") "refreeze" else "state"
                from == "freezer" -> null to "state"
                else -> { log("move", left); done("st" to st, "mt" to at) }
            }
            else -> null to "state"
        }
    }

    fun expired(r: JsonObject, retDays: Int, now: Long): Boolean {
        val k = r.s("k"); if ("del" in r || k == "rtn") return false
        val ret = if (k in NURSERY_ONLY) (if (retDays > 0) minOf(retDays, DETKEEP) else DETKEEP) else retDays
        val end = if (r.l("e") > 0) r.l("e") else r.l("t")
        return ret > 0 && now - end > ret * DAY && r.n("e") != 0.0 && !(k == "milk" && r.s("x").isEmpty() && (r.n("lf") ?: 0.0) > 0) && !(k == "rem" && !r.b("dn"))
    }

    /** The part of a record a phone may send back. */
    fun editable(r: JsonObject): JsonObject = JsonObject(r.filterKeys { it == "id" || it == "k" || it == "t" || it == "e" || it in (FIELDS[r.s("k")] ?: emptyMap()) })
}
