package app.lullo.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A care record or message for Swift. Kotlin's JSON objects would arrive there as plain dictionaries and couldn't come back safely. */
class Rec(internal val j: JsonObject) {
    val id get() = j.s("id"); val kind get() = j.s("k"); val start get() = j.l("t")
    fun s(k: String) = j.s(k)
    fun l(k: String) = j.l(k)
    fun i(k: String) = j.i(k)
    fun b(k: String) = j.b(k)
    fun has(k: String) = k in j
    fun n(k: String): Double? = j.n(k)
    fun o(k: String): Rec? = j.o(k)?.let(::Rec)
    fun list(k: String): List<Rec> = j.a(k).filterIsInstance<JsonObject>().map(::Rec)
    fun strings(k: String): List<String> = j.a(k).mapNotNull { (it as? JsonPrimitive)?.takeIf { x -> x.isString }?.content }
    fun isList(k: String) = j[k] is JsonArray
    val running get() = CareRules.running(j)
    /** The breast side timing now, or "". */
    val openSide get() = CareRules.openSeg(j)?.side ?: ""
    val lastSide get() = Words.lastSide(j)
    fun duration(now: Long) = CareRules.duration(j, now)
    fun sideMs(side: String, now: Long) = Words.sideMs(j, now, side)
    /** Who has read a handoff note. */
    val readers: List<String> get() = j.a("ak").mapNotNull { ((it as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content }
    fun change(fields: Map<String, Any?>) = Rec(CareRules.with(j, *fields.map { it.key to it.value }.toTypedArray()))
    val text get() = j.toString()
    companion object {
        fun make(fields: Map<String, Any?>) = Rec(obj(*fields.map { it.key to it.value }.toTypedArray()))
        fun parse(t: String): Rec? = try { (Wire.json.parseToJsonElement(t) as? JsonObject)?.let(::Rec) } catch (_: Exception) { null }
    }
}

data class Option(val id: String, val label: String)
data class Told(val title: String, val detail: String)
/** A change that needs the caregiver; [entry] is theirs, [theirs] the nursery's. */
class Clash(internal val c: Conflict, val why: String, val entry: Rec?, val theirs: Rec?)
class Paired(val id: String, val name: String, val role: String, val until: Long, val last: Long)
class Moment(val at: Long, val what: String)

/** The state's message parts, as [Rec]s. */
class Look(s: State) {
    val info = s.info?.let(::Rec); val health = s.health?.let(::Rec); val quality = s.quality?.let(::Rec); val phones = s.phones?.let(::Rec); val invite = s.invite?.let(::Rec)
    val alertStatus = s.alertStatus?.let(::Rec); val analysis = s.analysis?.let(::Rec); val access = s.access?.let(::Rec)
    val events = s.events.map { Moment(it.first, it.second) }; val moves: List<Moment> = s.moves.map { Moment(it, "move") }
}

/** The care diary for the screens. */
class Diary(private val c: Care) {
    fun all() = c.all().map(::Rec)
    fun last(kinds: List<String>) = c.last(*kinds.toTypedArray())?.let(::Rec)
    fun put(r: Rec) = c.put(r.j)
    fun clashes() = c.conflicts.map { x -> Clash(x, x.why, (x.change.o("r") ?: c.all().firstOrNull { it.s("id") == x.change.s("id") })?.let(::Rec), x.theirs?.let(::Rec)) }
    fun applyMine(x: Clash) = c.applyMine(x.c)
    fun discard(x: Clash) = c.discard(x.c)
    /** Marks a reminder done, or moves a daily one to its next time. */
    fun done(r: Rec, days: Days): Boolean { val now = c.now(); return c.put(if (r.s("rp") == "day") CareRules.with(r.j, "t" to generateSequence(r.start) { days.add(it, 1) }.first { it > now }) else CareRules.with(r.j, "dn" to true)) }
}

class Tell(private val w: Words) {
    fun describe(r: Rec, now: Long) = w.describe(r.j, now).let { Told(it.first, it.second) }
    fun guide(r: Rec) = w.milkGuide(r.j)
    fun csv(l: List<Rec>, now: Long) = w.csv(l.map { it.j }, now)
}

class Suggested(val category: String, val label: String, val minute: Int, val n: Int)
class Row(val label: String, val now: String, val before: String, val average: String)
class Report(val from: Long, val to: Long, val rows: List<Row>)
/** Summaries of one baby's records at one moment. */
class Summary(private val days: Days, l: List<Rec>, private val now: Long) {
    private val i = Insights(days); private val r = l.map { it.j }
    fun feeds(a: Long, b: Long) = i.feeds(r, a, b, now)
    fun sleep(a: Long, b: Long) = i.sleep(r, a, b, now)
    fun diapers(a: Long, b: Long) = i.diapers(r, a, b)
    fun pumped(a: Long, b: Long) = i.pumped(r, a, b)
    fun tummy(a: Long, b: Long) = i.tummy(r, a, b, now)
    fun nap(shift: Int) = i.nap(r, now, shift)
    val bedtime get() = i.bedtime(r, now).first
    val waking get() = i.bedtime(r, now).second
    fun period(a: Long, b: Long) = i.period(r, a, b, now)
    fun soothing() = i.soothing(r, now)
    fun suggestions() = i.suggest(r, now).map { Suggested(it.category, Words.ROUTINE[it.category] ?: "", it.minute, it.n) }
    fun report(back: Int, w: Words): Report { val x = i.weekly(r, now, back); return Report(x.from, x.to, i.rows.map { (k, t, u) -> Row(t, i.show(u, x.now.getValue(k), w), i.show(u, x.before.getValue(k), w), i.show(u, x.average.getValue(k), w, 1)) }) }
}

object Lists {
    private fun Map<String, String>.o() = map { Option(it.key, it.value) }
    val kinds = CareRules.KINDS.o(); val outcomes = CareRules.OUTCOMES.o(); val notCrying = Words.NOTCRY.o(); val milk = Words.MILK.o(); val store = Words.STORE.o(); val diaper = Words.DIAPER.o(); val colour = Words.COLOUR.o(); val texture = Words.TEXTURE.o()
    val activity = Words.ACTIVITY.o(); val visit = Words.VISIT.o(); val routine = Words.ROUTINE.o(); val items = Words.ITEMS; val lights = Wire.LIGHTS.map { Option(it.key, it.value.toString()) }
    fun kind(k: String) = CareRules.KINDS[k] ?: ""
    fun item(k: String) = Words.item(k)
    fun role(k: String) = Words.ROLE[k] ?: ""
    fun state(k: String) = Words.STATE[k] ?: ""
    fun heard(k: String) = Words.HEARD[k] ?: ""
    fun timed(k: String) = k in CareRules.TIMERS
    fun paired(s: NurseryState) = s.devices.map { (id, d) -> Paired(id, d.name, d.role, d.exp, d.last) }
    fun topic(s: String) = Rx.topic.matches(s)
    fun span(ms: Double) = Words.span(ms.toLong())
    fun number(v: Double, d: Int) = Words.number(v, d)
    /** Settings kept as one JSON object: read, then written back whole. */
    fun set(r: Rec?, k: String, v: Any?): Rec = Rec(JsonObject((r?.j ?: JsonObject(emptyMap())).let { if (v == null) it - k else it + (k to if (v is Rec) v.j else el(v)) }))
}
