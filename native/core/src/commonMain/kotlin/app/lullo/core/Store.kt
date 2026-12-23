package app.lullo.core

import kotlinx.serialization.json.*
import kotlin.math.max
import kotlin.math.round

/** One connected phone as the care store sees it. */
internal interface Reader { val id: String; val name: String; var baby: String; var synced: Boolean; val open: Boolean; fun can(cap: String): Boolean; fun tell(m: JsonObject) }

/**
 * The authoritative care diary on a nursery device (index.html, `CS`), with baby profiles. A change is saved first and only then
 * kept, sent to phones and acknowledged, so a storage failure is reported instead of looking saved.
 */
class CareStore internal constructor(private val host: NurseryHost, private val n: Nursery) {
    private companion object { const val MIN = CareRules.MIN; const val HOUR = CareRules.HOUR; const val DAY = CareRules.DAY; val LONG = setOf("growth", "appt", "milk", "rem"); val FUT = setOf("appt", "rem"); val KEEP = listOf("ak", "aki", "lf", "hs", "x", "th", "mt", "inv", "sent", "ls") }
    private val recs = LinkedHashMap<String, JsonObject>(); private val ops = LinkedHashSet<String>()
    private var ep = ""; private var seq = 0L; private var purged = 0L; private val remLog = ArrayList<Long>()
    var retention = 365; private set
    var ok = false; private set
    var unreadable = 0; private set
    // profiles: "a" always exists; each device's allowed babies and last choice, tied to its pairing time
    private var list = ArrayList<Baby>(); private val gone = ArrayList<String>(); private class Access(val added: Long, var allowed: List<String>?, var last: String); private val access = HashMap<String, Access>()
    val babies: List<Baby> get() = list
    val count get() = recs.values.count { "del" !in it }
    val oldest get() = recs.values.filter { "del" !in it }.minOfOrNull { it.l("t") }

    internal fun open() {
        val m = parse(host.db.meta())
        ep = m?.s("ep")?.takeIf(Rx.ep::matches) ?: Codec.code(12, host::random); seq = m?.l("seq") ?: 0; purged = m?.l("purged") ?: 0; retention = m?.i("ret")?.takeIf { it in Wire.RETENTION && m.n("ret") != null } ?: 365
        m?.a("ops")?.forEach { x -> (x as? JsonPrimitive)?.content?.let(ops::add) }
        for (t in host.db.all()) { val r = parse(t); val clean = r?.let { JsonObject(it.filterKeys { k -> k != "aki" && k != "bp" }) }; if (clean == null || !CareRules.valid(clean, true)) { unreadable++; continue }
            val aki = r.a("aki").filter { V.str(16, Rx.id)(it) }.take(12); val x = CareRules.with(clean, "aki" to if ("aki" in r) JsonArray(aki) else null)
            recs[r.s("id")] = stamp(x, r.s("bp").takeIf { Rx.bp.matches(it) && r.s("k") !in CareRules.NURSERY_ONLY } ?: ""); seq = max(seq, r.l("rev")) }
        ok = host.db.commit(emptyMap(), emptyList(), meta(), false)
        val b = parse(host.load("n-bp")); list = arrayListOf(Baby("a", "Baby"))
        b?.a("list")?.forEach { q -> val o = q as? JsonObject ?: return@forEach; val id = o.s("id"); if (!Rx.bp.matches(id) || !named(o.s("n"))) return@forEach; if (id == "a") list[0] = Baby("a", o.s("n").trim()) else if (list.none { it.id == id } && list.size < 6) list.add(Baby(id, o.s("n").trim())) }
        b?.a("gone")?.forEach { g -> (g as? JsonPrimitive)?.content?.takeIf { Rx.bp.matches(it) && it != "a" }?.let(gone::add) }
        parse(host.load("n-bpa"))?.forEach { (id, e) -> val o = e as? JsonObject ?: return@forEach; if (Rx.id.matches(id)) access[id] = Access(o.l("ad"), (o["pr"] as? JsonArray)?.map { (it as JsonPrimitive).content }?.filter(Rx.bp::matches)?.ifEmpty { null }, o.s("bp")) }
        purge()
    }
    private fun parse(t: String?): JsonObject? = try { t?.let { Wire.json.parseToJsonElement(it) as? JsonObject } } catch (_: Exception) { null }
    private fun named(s: String) = s.length <= 24 && Rx.name.matches(s) && s.isNotBlank()
    private fun meta() = obj("ep" to ep, "seq" to seq, "purged" to purged, "ret" to retention, "ops" to ops.toList()).toString()

    /** Saves [put] (each gets the next sequence number) and tells the phones; null when it couldn't be saved. */
    private fun commit(put: List<JsonObject>, op: String? = null): List<JsonObject>? {
        if (!ok) return null
        val s0 = seq; val t = host.now(); val out = put.map { CareRules.with(it, "rev" to ++seq, "u" to t) }; if (op != null) { ops.add(op); while (ops.size > 800) ops.remove(ops.first()) }
        if (!host.db.commit(out.associate { it.s("id") to it.toString() }, emptyList(), meta(), false)) { seq = s0; if (op != null) ops.remove(op); return null }
        for (r in out) recs[r.s("id")] = r
        for (p in n.readers()) if (p.can("hist") && p.open) { val mine = out.filter { sees(it, p.baby) }; if (out.isNotEmpty() && mine.isEmpty()) continue; if (p.synced) send(p, mine, false) else legacy(p) }
        n.touched(); return out
    }
    private fun drop(ids: List<String>, upTo: Long) { purged = max(purged, upTo); if (host.db.commit(emptyMap(), ids, meta(), false)) { ids.forEach(recs::remove); n.sound.prune() } }

    // ---- profiles ----
    private fun of(r: JsonObject) = if (r.s("k") in CareRules.NURSERY_ONLY) "" else r.s("bp").ifEmpty { "a" }
    private fun sees(r: JsonObject, baby: String) = r.s("k") in CareRules.NURSERY_ONLY || baby.isNotEmpty() && of(r) == baby
    private fun stamp(r: JsonObject, baby: String) = CareRules.with(r, "bp" to baby.takeIf { it.isNotEmpty() && it != "a" })
    private fun ids() = list.map { it.id }
    private fun acc(id: String) = access[id]?.takeIf { n.devices[id]?.added == it.added }
    /** The babies a paired device may see. Owners see all; viewers get no care data. */
    fun allowed(id: String): List<String> { val d = n.devices[id] ?: return emptyList(); if ("hist" !in Wire.CAN.getValue(d.role)) return emptyList(); if (d.role == "owner") return ids(); return acc(id)?.allowed?.let { a -> ids().filter { it in a } } ?: ids() }
    private fun saveBabies() = host.save("n-bp", obj("list" to list.map { obj("id" to it.id, "n" to it.name) }, "gone" to gone.takeLast(100)).toString())
    private fun saveAccess() { access.keys.toList().forEach { if (acc(it) == null) access.remove(it) }; host.save("n-bpa", JsonObject(access.mapValues { (_, e) -> obj("ad" to e.added, "pr" to e.allowed, "bp" to e.last.ifEmpty { null }) }).toString()) }
    internal fun first(id: String): String { val l = allowed(id); return acc(id)?.last?.takeIf { it in l } ?: l.firstOrNull() ?: "" }
    internal fun profiles(p: Reader, why: String? = null) {
        if (!p.can("hist") || !p.open) return; val l = allowed(p.id); if (l.isEmpty() || p.baby.isEmpty()) return
        p.tell(obj("t" to "profs", "list" to list.filter { it.id in l }.map { obj("id" to it.id, "n" to it.name) }, "cur" to p.baby, "why" to why))
        if (p.can("manage")) p.tell(obj("t" to "pacl", "list" to n.devices.filter { it.value.role != "owner" }.keys.take(50).map { id -> JsonObject(mapOf("id" to el(id), "pr" to el(acc(id)?.allowed?.let { a -> ids().filter { it in a } }))) }))
    }
    private fun move(p: Reader, baby: String) { val ch = p.baby != baby; p.baby = baby; profiles(p); if (ch && p.open) { if (p.synced) { if (ok) send(p, recs.values.filter { "del" !in it && sees(it, baby) }.sortedBy { it.l("rev") }, true) } else legacy(p) } }
    private fun everyone() { for (p in n.readers()) if (p.can("hist")) { val l = allowed(p.id); move(p, if (p.baby in l) p.baby else l.firstOrNull() ?: "") }; n.touched() }
    private fun choose(p: Reader, id: String) { if (id !in allowed(p.id)) { n.note("profile not allowed"); return profiles(p, "denied") }; val d = n.devices[p.id] ?: return; val e = acc(p.id) ?: Access(d.added, null, ""); e.last = id; access[p.id] = e; saveAccess(); move(p, id) }
    private fun edit(p: Reader, d: JsonObject) {
        fun no(w: String) { n.note("profile change refused: $w"); profiles(p, w) }
        val nm = d.s("n").trim(); val id = d.s("id")
        if (d.s("a") == "add") { if (!named(nm)) return no("name"); if (list.size >= 6) return no("full"); var k: String; do k = Codec.code(6, host::random).lowercase() while (k in ids() || k in gone); list.add(Baby(k, nm)); saveBabies(); return everyone() }
        val i = list.indexOfFirst { it.id == id }; if (i < 0) return no("gone")
        if (d.s("a") == "ren") { if (!named(nm)) return no("name"); list[i] = Baby(id, nm); saveBabies(); return everyone() }
        if (id == "a") return no("dflt"); if (!ok) return no("storage"); val rest = ids() - id
        if (n.devices.any { (k, v) -> v.role == "parent" && acc(k)?.allowed?.none { it in rest } == true }) return no("only")
        list.removeAt(i); gone.add(id); saveBabies(); access.values.forEach { e -> e.allowed = e.allowed?.minus(id); if (e.last == id) e.last = "" }; saveAccess(); everyone()
        val dead = recs.values.filter { "del" !in it && it.s("k") !in CareRules.NURSERY_ONLY && of(it) == id }.map(::marker); if (dead.isNotEmpty() && commit(dead) == null) n.note("profile delete: storage")
    }
    private fun grant(p: Reader, d: JsonObject) {
        val id = d.s("id"); val v = n.devices[id]; fun no(w: String) { n.note("profile access refused: $w"); profiles(p, w) }
        if (v == null) return no("gone"); if (v.role == "owner") return no("owner"); val pr = (d["pr"] as? JsonArray)?.map { (it as JsonPrimitive).content }?.distinct()
        if (pr != null && !ids().containsAll(pr)) return no("gone"); val e = acc(id) ?: Access(v.added, null, ""); e.allowed = pr; access[id] = e; saveAccess(); everyone()
    }

    // ---- to phones ----
    private fun pub(r: JsonObject) = if ("aki" in r || "bp" in r) JsonObject(r.filterKeys { it != "aki" && it != "bp" }) else r
    private fun send(p: Reader, items: List<JsonObject>, full: Boolean) {
        var first = true; val batch = ArrayList<JsonObject>(); var size = 0
        fun flush(more: Boolean) { p.tell(obj("t" to "care", "ep" to ep, "seq" to seq, "ret" to retention, "now" to host.now(), "full" to (full && first), "more" to more, "items" to JsonArray(batch.toList()))); first = false; batch.clear(); size = 0 }
        for (r in items) { val x = pub(r); val s = x.toString().length; if (size + s > 12000 && batch.isNotEmpty()) flush(true); batch.add(x); size += s }; flush(false)
    }
    private fun wake(id: String) = id.take(14) + "WK"
    /** The feed, diaper and sleep log that phones from before the care diary understand. */
    internal fun log(baby: String): List<JsonObject> {
        val out = ArrayList<JsonObject>(); val from = host.now() - 7 * DAY
        for (r in recs.values) { if ("del" in r || !sees(r, baby)) continue; val e = r.l("e"); if ((if (e > 0) e else r.l("t")) < from) continue; val k = r.s("k")
            fun add(id: String, t: Long, x: String) { out.add(obj("id" to id, "t" to t, "k" to x, "by" to r.s("by"))) }
            when (k) { "feed", "breast", "bottle" -> add(r.s("id"), r.l("t"), "feed"); "diaper", "wake" -> add(r.s("id"), r.l("t"), k); "sleep" -> { add(r.s("id"), r.l("t"), k); if (e > 0) add(wake(r.s("id")), e, "wake") } } }
        return out.sortedBy { it.l("t") }.takeLast(120)
    }
    private fun legacy(p: Reader) = p.tell(obj("t" to "logs", "items" to log(p.baby)))
    private fun yes(p: Reader, op: String) = p.tell(obj("t" to "cok", "op" to op))
    private fun no(p: Reader, op: String, why: String, r: JsonObject? = null) = p.tell(obj("t" to "cno", "op" to op, "why" to why, "r" to r?.let(::pub)))
    private fun live(id: String) = recs[id]?.takeIf { "del" !in it }
    private fun mine(p: Reader, id: String): JsonObject? { val r = live(id) ?: return null; if (!sees(r, p.baby)) { n.note("care: another profile"); return null }; return r }
    private fun marker(r: JsonObject) = stamp(obj("id" to r.s("id"), "k" to r.s("k"), "t" to r.l("t"), "del" to 1), of(r))
    private fun save(p: Reader, op: String, l: List<JsonObject>): Boolean { if (commit(l, op) == null) { no(p, op, "storage"); return false }; yes(p, op); return true }

    // ---- from phones; the caller has checked the schema and the permission ----
    internal fun handle(p: Reader, d: JsonObject) {
        when (d.s("t")) {
            "csync" -> { p.synced = true; if (!ok) return no(p, "sync0000", "storage"); val s = d.l("seq"); val full = d.s("ep") != ep || s < purged || s > seq; return send(p, recs.values.filter { (if (full) "del" !in it else it.l("rev") > s) && sees(it, p.baby) }.sortedBy { it.l("rev") }, full) }
            "cret" -> { retain(d.i("d")); return }
            "prof" -> return choose(p, d.s("id")); "pedit" -> return edit(p, d); "pacc" -> return grant(p, d)
            "log", "edlog", "unlog" -> return old(p, d)
        }
        val op = d.s("op"); if (op in ops) return yes(p, op); if (!ok) return no(p, op, "storage"); val now = host.now(); val id = d.s("id"); val at = if ("at" in d) minOf(d.l("at"), now) else now
        when (d.s("t")) {
            "cput" -> put(p, op, d.o("r")!!, d.n("b")?.toLong(), now)
            "cdel" -> { val r = live(id) ?: return yes(p, op); if (!sees(r, p.baby)) { n.note("care: another profile"); return no(p, op, "gone") }; if (save(p, op, listOf(marker(r))) && r.s("k") == "epi") n.sound.prune() }
            "ctmr" -> { val r = mine(p, id) ?: return no(p, op, "gone"); val x = CareRules.timer(r, d.s("a"), at, d.s("s").ifEmpty { null }) ?: return no(p, op, "state", r); save(p, op, listOf(CareRules.with(x, "ub" to p.name))) }
            "cmilk" -> { val r = mine(p, id) ?: return no(p, op, "gone"); val (x, why) = CareRules.milk(r, d.s("a"), d.n("ml"), d.s("st").ifEmpty { null }, at); if (x == null) return no(p, op, why, r); save(p, op, listOf(CareRules.with(x, "ub" to p.name))) }
            "chack" -> { val r = mine(p, id)?.takeIf { it.s("k") == "hand" } ?: return no(p, op, "gone"); val who = r.a("aki"); if (who.any { (it as JsonPrimitive).content == p.id }) return yes(p, op); if (r.a("ak").size >= 12) return no(p, op, "full")
                save(p, op, listOf(CareRules.with(r, "aki" to JsonArray(who + el(p.id)), "ak" to JsonArray(r.a("ak") + el(listOf(p.name, now)))))) }
            "cfb" -> { val r = live(id)?.takeIf { it.s("k") == "epi" } ?: return no(p, op, "gone"); var x = CareRules.with(r, "ub" to p.name)
                if ("o" in d) x = CareRules.with(x, "o" to d.a("o").distinct().ifEmpty { null }); if ("nc" in d) x = CareRules.with(x, "nc" to d.s("nc").ifEmpty { null }); if (save(p, op, listOf(x))) n.sound.feedback(x) }
        }
    }
    private fun timely(r: JsonObject, now: Long): Boolean {
        val k = r.s("k"); val soon = now + 5 * MIN; val t = r.l("t")
        return t >= now - (if (k in LONG) 3 * 365 else 400) * DAY && t <= now + (if (k in FUT) 400 * DAY else 5 * MIN) && r.l("e") <= soon && r.l("pa") <= soon && ("sg" !in r || CareRules.segs(r).all { it.a <= soon && it.b <= soon })
    }
    private fun put(p: Reader, op: String, r: JsonObject, base: Long?, now: Long) {
        val k = r.s("k"); val cur = recs[r.s("id")]
        if (k in CareRules.NURSERY_ONLY || cur != null && cur.s("k") in CareRules.NURSERY_ONLY) return no(p, op, "kind")
        if (p.baby.isEmpty() || cur != null && !sees(cur, p.baby)) { if (cur != null) n.note("care: another profile"); return no(p, op, "gone") }
        if (!timely(r, now)) return no(p, op, "time")
        if (cur != null) { if ("del" in cur) return no(p, op, "gone"); if (base == null) return yes(p, op); if (cur.s("k") != k) return no(p, op, "kind"); if (cur.l("rev") != base) return no(p, op, "conflict", cur) } else if (base != null) return no(p, op, "gone")
        if (CareRules.running(r) && (cur == null || !CareRules.running(cur))) recs.values.firstOrNull { "del" !in it && CareRules.running(it) && it.s("k") == k && it.s("id") != r.s("id") && (k != "act" || it.s("a") == r.s("a")) && sees(it, p.baby) }?.let { return no(p, op, "running", it) }
        val x = LinkedHashMap<String, Any?>(r); x["by"] = cur?.get("by") ?: p.name; if (cur != null) { x["ub"] = p.name; for (f in KEEP) cur[f]?.let { x[f] = it } }
        val more = ArrayList<JsonObject>()
        when (k) {
            "milk" -> if (cur != null) { x["st"] = cur["st"]; val left = max(0.0, round((r.n("ml")!! - (cur.n("ml")!! - (cur.n("lf") ?: cur.n("ml")!!))) * 10) / 10); x["lf"] = left; if (left == 0.0 && cur.s("x").isEmpty()) x["x"] = "used"; if (left > 0) x.remove("x") }
                else { if (r.s("st") == "thawed") x["th"] = r.l("t"); x["lf"] = r["ml"]; x["hs"] = listOf(listOf("store", r.l("t"), r["ml"])); x["mt"] = r.l("t") }
            "rem" -> { val done = cur?.b("dn") == true; if (cur != null && (cur.l("t") != r.l("t") || done && !r.b("dn"))) x.remove("sent"); if (r.b("dn") && r.s("rp") == "day" && !done) { var t = r.l("t"); while (t <= now) t = tomorrow(t); x["t"] = t; x["dn"] = false; x.remove("sent") } }
            "hand" -> if (cur == null) { x["ak"] = emptyList<Any>(); x["aki"] = emptyList<Any>() }
            "pump" -> if (r.s("iv").isNotEmpty() && cur?.s("inv").isNullOrEmpty()) { val ml = round((if ("l" in r || "r" in r) (r.n("l") ?: 0.0) + (r.n("r") ?: 0.0) else r.n("tot") ?: 0.0) * 10) / 10; val at = if (r.l("e") > 0) r.l("e") else r.l("t")
                if (ml > 0 && ml <= 2000) { val mid = Codec.code(16, host::random); x["inv"] = mid; more.add(stamp(obj("id" to mid, "k" to "milk", "t" to at, "ml" to ml, "st" to r.s("iv"), "pa" to at, "lf" to ml, "hs" to listOf(listOf("store", at, ml)), "mt" to at, "by" to p.name), p.baby)) } }
        }
        save(p, op, listOf(stamp(JsonObject(x.filterValues { it != null }.mapValues { el(it.value) }), p.baby)) + more)
    }
    private fun old(p: Reader, d: JsonObject) {
        if (!ok || p.baby.isEmpty()) return; val now = host.now(); val k = d.s("k")
        if (d.s("t") == "log") {
            if (d.l("at") > now + 60000) return; val at = if ("at" in d) minOf(d.l("at"), now) else now; if (at < now - 7 * DAY) return
            val run = recs.values.firstOrNull { "del" !in it && it.s("k") == "sleep" && CareRules.running(it) && sees(it, p.baby) }
            val r = when { k == "sleep" -> { if (run != null) return; obj("id" to Codec.code(16, host::random), "k" to k, "t" to at, "e" to 0, "ca" to nightOrNap(at), "by" to p.name) }
                k == "wake" && run != null -> CareRules.with(run, "e" to max(at, run.l("t")), "ub" to p.name)
                else -> obj("id" to Codec.code(16, host::random), "k" to k, "t" to at, "by" to p.name, "ty" to if (k == "diaper") "" else null) }
            commit(listOf(stamp(r, p.baby))); return
        }
        val id = d.s("id"); val wk = id.endsWith("WK") && id.length >= 10
        val cur = listOf(live(if (wk) id.dropLast(2) else id), recs.values.firstOrNull { "del" !in it && wake(it.s("id")) == id }).firstOrNull { it != null && sees(it, p.baby) } ?: return
        if (d.s("t") == "unlog") { commit(listOf(marker(cur))); return }
        val at = d.l("at"); if (at > now + 60000 || at < now - 7 * DAY) return; val ck = cur.s("k"); var x = CareRules.with(cur, "ub" to p.name)
        if (k != (if (wk) "wake" else if (ck == "breast" || ck == "bottle") "feed" else ck)) { if (wk || ck !in setOf("feed", "diaper") || k !in setOf("feed", "diaper")) return; x = CareRules.with(x, "k" to k, "ty" to if (k == "diaper") "" else null, "co" to null, "cs" to null) }
        if (wk && ck == "sleep") { if (at < x.l("t")) return; x = CareRules.with(x, "e" to minOf(at, now)) } else { if ("sg" in x) return; val t = minOf(at, now); x = CareRules.with(x, "t" to t); if (x.l("e") in 1 until t) x = CareRules.with(x, "e" to t) }
        if (CareRules.valid(JsonObject(x.filterKeys { it != "aki" && it != "bp" }), true)) commit(listOf(x))
    }

    // ---- time ----
    private fun local(t: Long) = t + host.zone(t)
    private fun nightOrNap(t: Long): String { val h = local(t).mod(DAY) / HOUR; return if (h >= 19 || h < 7) "night" else "nap" }
    /** The same clock time a day later, also across a clock change. */
    private fun tomorrow(t: Long): Long { val x = t + DAY; return x + host.zone(t) - host.zone(x) }
    /** When a routine is due today (0: not today). */
    internal fun due(r: JsonObject, now: Long): Long { val day = local(now).floorDiv(DAY); val dow = (day + 4).mod(7L).toInt(); if (r.i("dw") != 0 && r.i("dw") shr dow and 1 == 0) return 0; val w = day * DAY + r.i("tm") * MIN; val x = w - host.zone(now); return w - host.zone(x) }

    /** Every 30 seconds: reminders and routines that fall due. The alert says only that there is one, never its text. */
    internal fun reminders() {
        if (!ok) return; val now = host.now(); remLog.removeAll { now - it >= HOUR }
        for (r in recs.values.toList()) {
            if ("del" in r) continue; val k = r.s("k")
            val x = if (k == "rem") { if (r.b("dn") || "sent" in r || r.l("t") > now || now - r.l("t") > DAY) continue; CareRules.with(r, "sent" to now) }
                else if (k == "rtn") { if ("on" in r && !r.b("on")) continue; val d = due(r, now); if (d == 0L || now < d || now - d > 30 * MIN || r.l("ls") >= d) continue; CareRules.with(r, "ls" to now) } else continue
            if (commit(listOf(x)) != null && r.b("pu") && remLog.size < 12) { remLog.add(now); n.alertBaby(k, of(r)) }
        }
    }
    internal fun purge() {
        if (!ok) return; val now = host.now(); val b = ids(); var pr = 0L
        val dead = recs.values.filter { r -> if ("del" in r) (now - r.l("u") > 30 * DAY).also { if (it) pr = max(pr, r.l("rev")) } else CareRules.expired(r, retention, now) || r.s("bp").let { it.isNotEmpty() && it !in b } }.map { it.s("id") }
        if (dead.isNotEmpty()) drop(dead, pr)
    }
    fun retain(days: Int) { if (days !in Wire.RETENTION || !ok) return; retention = days; if (!host.db.commit(emptyMap(), emptyList(), meta(), false)) return; purge(); for (p in n.readers()) if (p.synced && p.can("hist")) send(p, emptyList(), false); n.touched() }
    /** Clears the whole diary: a new epoch, so every phone replaces its copy with the empty one. */
    fun clear() { if (!ok) return; val e0 = ep; ep = Codec.code(12, host::random); purged = 0; val o = ops.toList(); ops.clear(); if (!host.db.commit(emptyMap(), emptyList(), meta(), true)) { ep = e0; ops.addAll(o); return }; recs.clear(); n.sound.forget(); for (p in n.readers()) if (p.can("hist")) { if (p.synced) send(p, emptyList(), true) else legacy(p) }; n.touched() }

    // ---- the nursery's own records ----
    internal fun record(r: JsonObject) { commit(listOf(r)) }
    internal fun today(k: String) = host.now().let { t -> recs.values.count { it.s("k") == k && "del" !in it && t - it.l("t") < DAY } }
    internal fun get(id: String) = live(id)
    internal fun clearDetected() { val l = recs.values.filter { "del" !in it && it.s("k") in CareRules.NURSERY_ONLY }.map(::marker); if (l.isNotEmpty()) commit(l) }

    // ---- backup: the web nursery's own file format, made and read on this device only ----
    fun backup(app: String, iso: String): String { val l = recs.values.filter { "del" !in it }; return obj("lullo" to "care-backup", "v" to 1, "app" to app, "made" to iso, "from" to "nursery", "profiles" to list.map { obj("id" to it.id, "n" to it.name) }, "bps" to JsonObject(l.filter { "bp" in it }.associate { it.s("id") to it["bp"]!! }), "records" to JsonArray(l.map(::pub))).toString() }
    fun restore(text: String): String {
        val j = parse(text); if (j == null || j.s("lullo") != "care-backup" || j.n("v") != 1.0 || j["records"] !is JsonArray) return "That file isn’t a Lullo care backup."; if (!ok) return "Care history can’t be saved on this device."
        var nb = false; for (x in j.a("profiles").take(6)) { val o = x as? JsonObject ?: continue; val id = o.s("id"); if (!Rx.bp.matches(id) || !named(o.s("n")) || id in ids() || id in gone || list.size >= 6) continue; list.add(Baby(id, o.s("n").trim())); nb = true }
        if (nb) { saveBabies(); everyone() }
        var add = 0; var skip = 0; var bad = 0; val out = ArrayList<JsonObject>(); val b = ids(); val bps = j.o("bps")
        for (e in j.a("records").take(50000)) { val r = e as? JsonObject; if (r == null || "del" in r || !CareRules.valid(r, true)) { bad++; continue }; val cur = recs[r.s("id")]; if (cur != null && "del" !in cur && cur.l("u") >= r.l("u")) { skip++; continue }
            out.add(stamp(r, if (r.s("k") in CareRules.NURSERY_ONLY) "" else cur?.let(::of)?.takeIf { it in b } ?: (bps?.s(r.s("id"))?.ifEmpty { null } ?: j.s("bp")).takeIf { it in b } ?: "a")); add++ }
        for (c in out.chunked(400)) if (commit(c) == null) return "Saving failed: the device’s storage may be full."
        return "$add ${if (add == 1) "entry" else "entries"} restored" + (if (skip > 0) ", $skip already here" else "") + (if (bad > 0) ", $bad not valid and skipped" else "") + "."
    }
}
