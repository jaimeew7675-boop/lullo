package app.lullo.core

import kotlinx.serialization.json.*

/** A change the nursery refused or never answered, kept until the caregiver decides. */
data class Conflict(val at: Long, val why: String, val change: JsonObject, val theirs: JsonObject?)
data class Baby(val id: String, val name: String)

/**
 * This phone's copy of the care diary (index.html, `PC`): one baby's records from the nursery, a queue of changes not sent yet,
 * and changes that conflicted. The nursery stays the authority; nothing here is ever dropped silently.
 */
class Care internal constructor(private val client: Client, private val host: Host) {
    private val recs = LinkedHashMap<String, JsonObject>(); private var ep = ""; private var seq = 0L; private var ret = 365; private var off = 0L; private var room = ""
    private val queue = ArrayList<JsonObject>(); private val conf = ArrayList<Conflict>(); private var flight = ""; private var flightAt = 0L; private val tries = HashMap<String, Int>()
    private var stage: LinkedHashMap<String, JsonObject>? = null; private var synced = false; private var storageErr = 0L; private var dirty = false
    private var view: Map<String, JsonObject>? = null; set(v) { field = v; if (v == null) version++ }
    /** Goes up whenever the entries may have changed, so screens know when to read them again. */
    var version = 0; private set
    private var profSeen = false; private var askAt = 0L; private var asked = false; private var wanted = ""; private var triedWanted = false
    var baby = "a"; private set
    var babies: List<Baby> = emptyList(); private set
    val conflicts: List<Conflict> get() = conf
    val waiting: Int get() = queue.size
    val ready: Boolean get() = synced
    /** Days that history is kept on the nursery; 0 = forever. */
    val retention: Int get() = ret
    /** The nursery's clock, which every record uses. */
    fun now() = host.now() + off

    internal fun open(r: String) {
        if (room == r) return; room = r; recs.clear(); queue.clear(); conf.clear(); ep = ""; seq = 0; baby = "a"; babies = emptyList(); view = null
        val j = try { host.load("care-$r")?.let { Wire.json.parseToJsonElement(it) as? JsonObject } } catch (_: Exception) { null } ?: return
        baby = j.s("bp").takeIf(Rx.bp::matches) ?: "a"; wanted = j.s("want").takeIf(Rx.bp::matches) ?: ""; ep = j.s("ep").takeIf(Rx.ep::matches) ?: ""; seq = j.l("seq"); ret = j.i("ret"); off = j.l("off")
        babies = names(j.a("babies"))
        for (x in j.a("recs")) if (x is JsonObject && CareRules.valid(x, true)) recs[x.s("id")] = x
        for (x in j.a("q")) if (x is JsonObject && V.valid(x, Wire.TO_NURSERY[x.s("t")] ?: continue)) queue.add(x)
        for (x in j.a("conf")) if (x is JsonObject) conf.add(Conflict(x.l("at"), x.s("why"), x.o("m") ?: continue, x.o("r")))
    }
    internal fun close() { if (dirty) store(); synced = false; flight = "" }
    /** Removes the copy from this phone (removed, expired, or no history permission). */
    fun wipe() { recs.clear(); queue.clear(); conf.clear(); ep = ""; seq = 0; view = null; dirty = false; synced = false; if (room.isNotEmpty()) host.save("care-$room", null) }

    internal fun connected() { synced = false; flight = ""; profSeen = false; asked = false; triedWanted = false; askAt = host.now() + 1500 }
    private fun sync() { asked = true; client.send(obj("t" to "csync", "ep" to ep.ifEmpty { null }, "seq" to if (ep.isEmpty()) 0L else seq)) }

    internal fun second() {
        val t = host.now()
        if (askAt != 0L && t >= askAt) { askAt = 0; if (!asked && client.auth && client.can("hist")) sync() }
        if (flight.isNotEmpty() && t - flightAt > 8000) { flight = ""; pump() } else if (storageErr != 0L && t - storageErr > 30000) pump()
        if (dirty) store()
    }

    private fun names(l: List<JsonElement>) = l.mapNotNull { (it as? JsonObject)?.takeIf { x -> Rx.bp.matches(x.s("id")) && x.s("n").isNotEmpty() && V.name(x["n"]!!) }?.let { x -> Baby(x.s("id"), x.s("n")) } }.take(6)

    internal fun onMessage(t: String, m: JsonObject) {
        when (t) {
            "care" -> onCare(m)
            "cok" -> answer(m.s("op"), true, m)
            "cno" -> answer(m.s("op"), false, m)
            "profs" -> {
                val l = names(m.a("list")); val cur = m.s("cur"); if (l.none { it.id == cur }) return
                babies = l; askAt = 0; val first = !profSeen; profSeen = true
                if (first && !triedWanted && wanted.isNotEmpty() && wanted != cur && l.any { it.id == wanted }) { triedWanted = true; client.send(obj("t" to "prof", "id" to wanted)); return }
                // another baby's history: changes not sent yet were made for the old one, so they are set aside, never applied to this one
                val moved = cur != baby
                if (moved) { for (q in queue) conf.add(Conflict(host.now(), "profile", q, null)); queue.clear(); flight = ""; recs.clear(); ep = ""; seq = 0; baby = cur; view = null; synced = false }
                wanted = cur; dirty = true; if (!asked || moved && first) sync()
            }
        }
    }

    private fun onCare(m: JsonObject) {
        off = m.l("now") - host.now(); ret = m.i("ret")
        if (!m.b("full") && stage == null && ep.isNotEmpty() && m.s("ep") != ep) { ep = ""; client.send(obj("t" to "csync", "seq" to 0)); return }
        if (m.b("full") && stage == null) stage = LinkedHashMap()
        val into = stage ?: recs
        for (x in m.a("items")) { if (x !is JsonObject || !CareRules.valid(x, true)) continue; val id = x.s("id"); val c = into[id]; if (c != null && c.l("rev") > x.l("rev")) continue; if ("del" in x) into.remove(id) else into[id] = x }
        if (m.b("more")) return
        stage?.let { recs.clear(); recs.putAll(it); stage = null }
        ep = m.s("ep"); seq = m.l("seq"); synced = true; view = null; dirty = true
        val t = now(); recs.values.filter { CareRules.expired(it, ret, t) }.map { it.s("id") }.forEach(recs::remove)
        pump()
    }

    private fun pump() {
        if (!client.auth || !synced || flight.isNotEmpty() || queue.isEmpty()) return
        if (storageErr != 0L && host.now() - storageErr < 30000) return
        val m = queue[0]; val op = m.s("op"); val n = (tries[op] ?: 0) + 1
        if (n > 4) { queue.removeAt(0); tries.remove(op); conf.add(Conflict(host.now(), "noreply", m, null)); view = null; dirty = true; pump(); return }
        if (client.send(m)) { tries[op] = n; flight = op; flightAt = host.now() }
    }

    private fun answer(op: String, ok: Boolean, m: JsonObject) {
        tries.remove(op); if (flight == op) flight = ""
        if (!ok && m.s("why") == "storage") { storageErr = host.now(); return }
        val i = queue.indexOfFirst { it.s("op") == op }
        if (i >= 0) { val q = queue.removeAt(i); if (!ok && m.s("why") in setOf("conflict", "gone", "running")) conf.add(Conflict(host.now(), m.s("why"), q, m.o("r")?.takeIf { CareRules.valid(it, true) })) }
        while (conf.size > 20) conf.removeAt(0)
        storageErr = 0; view = null; dirty = true; pump()
    }
    internal fun refused(what: String) { if (what in setOf("cput", "cdel", "ctmr", "cmilk", "chack", "cfb") && flight.isNotEmpty()) { val op = flight; flight = ""; queue.removeAll { it.s("op") == op }; view = null; dirty = true } }

    private fun enqueue(m: JsonObject): Boolean {
        if (!client.can("log") || queue.size >= 300) return false
        val x = JsonObject(m + ("op" to JsonPrimitive(Codec.code(12, host::random))))
        if (!V.valid(x, Wire.TO_NURSERY.getValue(x.s("t")))) return false
        queue.add(x); view = null; dirty = true; pump(); return true
    }

    /** Add or change an entry. New entries get their own id here, so a retry can't create a second one. */
    fun put(r: JsonObject): Boolean {
        val cur = recs[r.s("id")]; val clean = CareRules.editable(if (r.s("id").isEmpty()) JsonObject(r + ("id" to JsonPrimitive(newId()))) else r)
        if (!CareRules.valid(clean, false)) return false
        return enqueue(obj("t" to "cput", "r" to clean, "b" to cur?.l("rev")))
    }
    fun newId() = Codec.code(16, host::random)
    fun delete(id: String) = enqueue(obj("t" to "cdel", "id" to id))
    fun timer(id: String, action: String, side: String? = null) = enqueue(obj("t" to "ctmr", "id" to id, "a" to action, "s" to side, "at" to now()))
    fun milk(id: String, action: String, ml: Double? = null, to: String? = null) = enqueue(obj("t" to "cmilk", "id" to id, "a" to action, "ml" to ml, "st" to to, "at" to now()))
    fun acknowledge(id: String) = enqueue(obj("t" to "chack", "id" to id))
    fun feedback(id: String, outcomes: List<String>, notCrying: String) = enqueue(obj("t" to "cfb", "id" to id, "o" to outcomes, "nc" to notCrying))
    /** Another baby; refused while changes for this one are waiting, so nothing lands in the wrong history. */
    fun choose(id: String): Boolean = queue.isEmpty() && conf.isEmpty() && profSeen && babies.any { it.id == id } && id != baby && run { wanted = id; client.send(obj("t" to "prof", "id" to id)) }
    fun discard(c: Conflict) { conf.remove(c); dirty = true }
    /** Send a conflicted change again on top of the nursery's current entry. */
    fun applyMine(c: Conflict): Boolean {
        if (c.why == "profile") return false
        conf.remove(c); dirty = true; val x = c.change
        return if (x.s("t") == "cput") { val r = x.o("r")!!; enqueue(obj("t" to "cput", "r" to (if (recs[r.s("id")] == null) JsonObject(r + ("id" to JsonPrimitive(newId()))) else r), "b" to recs[r.s("id")]?.l("rev"))) } else enqueue(JsonObject(x - "op"))
    }

    /** The nursery's records with this phone's waiting changes applied on top; those carry `pend: 1`. */
    fun all(): Collection<JsonObject> = (view ?: build().also { view = it }).values
    fun of(vararg kinds: String) = all().filter { it.s("k") in kinds }.sortedByDescending { it.l("t") }
    fun running() = all().filter { CareRules.running(it) }.sortedBy { it.l("t") }
    fun last(vararg kinds: String): JsonObject? { val t = now() + CareRules.MIN; return all().filter { it.s("k") in kinds && it.l("t") <= t }.maxByOrNull { it.l("t") } }

    private fun build(): Map<String, JsonObject> {
        val m = LinkedHashMap(recs); val pend = JsonPrimitive(1)
        for (q in queue) {
            val r = q.o("r"); val id = r?.s("id") ?: q.s("id"); val c = m[id]
            when (q.s("t")) {
                "cput" -> { val keep = listOf("ak", "lf", "hs", "x", "th", "mt", "inv", "sent", "rev", "by").mapNotNull { k -> c?.get(k)?.let { k to it } }; var x = JsonObject(r!! + keep + ("pend" to pend)); if (c == null) { x = CareRules.with(x, "by" to client.name); if (x.s("k") == "milk") x = CareRules.with(x, "lf" to x.n("ml")) }; m[id] = x }
                "cdel" -> m.remove(id)
                "ctmr" -> c?.let { CareRules.timer(it, q.s("a"), q.l("at"), q.s("s").ifEmpty { null }) }?.let { m[id] = JsonObject(it + ("pend" to pend)) }
                "cmilk" -> c?.let { CareRules.milk(it, q.s("a"), q.n("ml"), q.s("st").ifEmpty { null }, q.l("at")).first }?.let { m[id] = JsonObject(it + ("pend" to pend)) }
                "chack" -> c?.let { m[id] = CareRules.with(it, "ak" to JsonArray(it.a("ak") + el(listOf(client.name, now()))), "pend" to 1) }
                "cfb" -> c?.let { m[id] = CareRules.with(it, "o" to q.a("o").ifEmpty { null }?.let(::JsonArray), "nc" to q.s("nc").ifEmpty { null }, "pend" to 1) }
            }
        }
        return m
    }

    private fun store() {
        dirty = false; if (room.isEmpty()) return
        host.save("care-$room", obj("bp" to baby, "want" to wanted, "ep" to ep, "seq" to seq, "ret" to ret, "off" to off, "babies" to babies.map { obj("id" to it.id, "n" to it.name) },
            "recs" to recs.values.toList(), "q" to queue.toList(), "conf" to conf.map { obj("at" to it.at, "why" to it.why, "m" to it.change, "r" to it.theirs) }).toString())
    }
}
