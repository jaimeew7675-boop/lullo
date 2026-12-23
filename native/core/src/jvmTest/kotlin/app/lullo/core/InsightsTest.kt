package app.lullo.core

import kotlinx.serialization.json.*
import java.io.File
import java.util.TimeZone
import kotlin.math.abs
import kotlin.test.*

/** Care wording, CSV and insights must equal the web app's (native/vectors/insights.json), in every time zone and across daylight saving. */
class InsightsTest {
    private val bad = ArrayList<String>(); private var n = 0
    private fun same(what: String, web: Any?, mine: Any?) { n++; val ok = if (web is Number && mine is Number) abs(web.toDouble() - mine.toDouble()) <= 1e-6 * maxOf(1.0, abs(web.toDouble())) else web == mine; if (!ok) bad.add("$what: web=$web native=$mine") }
    private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull

    @Test fun webAnswers() {
        for ((hi, h0) in Json.parseToJsonElement(File("../vectors/insights.json").readText()).jsonObject.getValue("histories").jsonArray.withIndex()) {
            val h = h0.jsonObject; val tz = TimeZone.getTimeZone(h.s("tz")); val now = h.l("now"); val R = h.a("recs").map { Json.parseToJsonElement(it.jsonPrimitive.content).jsonObject }
            val days = Days { tz.getOffset(it).toLong() }; val oz = h.b("oz"); val w = Words(days, Units(oz, oz, oz, h.b("h24"))); val ins = Insights(days); val at = "#$hi ${h.s("tz")}"
            h.a("desc").forEachIndexed { i, d -> same("$at title ${R[i]}", d.jsonArray[0].jsonPrimitive.content, w.describe(R[i], now).first); same("$at text ${R[i]}", d.jsonArray[1].jsonPrimitive.content, w.describe(R[i], now).second) }
            val web = h.s("csv").split("\r\n"); val mine = w.csv(R, now).split("\r\n"); same("$at csv lines", web.size, mine.size); web.zip(mine).forEach { (a, b) -> same("$at csv", a, b) }
            R.filter { it.s("k") == "milk" }.zip(h.a("guide")) { r, g -> val x = w.milkGuide(r)!!; same("$at guide", g.jsonArray[0].jsonPrimitive.double, x.by); same("$at late", g.jsonArray[1].jsonPrimitive.double, x.late); same("$at guide text", g.jsonArray[2].jsonPrimitive.content, x.text) }
            h.a("days").forEachIndexed { i, x0 -> val x = x0.jsonArray; val a = days.add(days.startOf(now), -i); val b = days.add(a, 1); same("$at day $i", x[0].jsonPrimitive.double, a)
                val f = x[1].jsonObject; val g = ins.feeds(R, a, b, now); same("$at feeds", f.d("n"), g.n); same("$at L", f.d("L"), g.left); same("$at R", f.d("R"), g.right); same("$at bml", f.d("bml"), g.bottleMl); same("$at bof", f.d("bof"), g.offeredMl); same("$at bn", f.d("bn"), g.bottles)
                val s = x[2].jsonObject; val z = ins.sleep(R, a, b, now); same("$at tot", s.d("tot"), z.total); same("$at nap", s.d("nap"), z.nap); same("$at night", s.d("night"), z.night); same("$at naps", s.d("naps"), z.naps); same("$at avg", s.d("avgNap"), z.averageNap); same("$at long", s.d("long"), z.longest)
                val d = x[3].jsonObject; val q = ins.diapers(R, a, b); same("$at diapers", listOf("n", "wet", "dirty", "mixed", "dry").map { d.d(it)!!.toInt() }, listOf(q.n, q.wet, q.dirty, q.mixed, q.dry))
                same("$at pumped", x[4].jsonPrimitive.double, ins.pumped(R, a, b)); same("$at tummy", x[5].jsonPrimitive.double, ins.tummy(R, a, b, now)); same("$at wakings", x[6].jsonPrimitive.double, ins.wakings(R, a)); same("$at date", x[7].jsonPrimitive.content, w.dateTime(a + 61 * Days.MIN)) }
            val nw = h.getValue("nap").jsonObject; val nn = ins.nap(R, now, h.i("adj")); same("$at learn", nw.b("learn"), nn.learning); same("$at nap n", nw.d("n"), nn.n); same("$at nap days", nw.d("days"), nn.days)
            if (!nn.learning) { same("$at lo", nw.d("lo"), nn.lo); same("$at hi", nw.d("hi"), nn.hi); same("$at conf", nw.s("conf"), nn.confidence); same("$at next", nw.o("next")?.d("a") ?: 0, nn.nextFrom); same("$at next b", nw.o("next")?.d("b") ?: 0, nn.nextTo); same("$at night waking", nw.d("nw") != 0.0, nn.nightWaking) }
            val (bd, wk) = ins.bedtime(R, now); for ((k, u) in listOf("bed" to bd, "wake" to wk)) { val x = h.getValue("night").jsonObject.o(k)!!; same("$at $k learn", x.b("learn"), u.learning); same("$at $k n", x.d("n"), u.n); if (!u.learning) { same("$at $k lo", x.d("lo"), u.lo); same("$at $k hi", x.d("hi"), u.hi); same("$at $k m", x.d("m"), u.mid); same("$at $k conf", x.s("conf"), u.confidence) } }
            val p = h.getValue("period").jsonObject; val m = ins.period(R, days.add(days.startOf(now), -7), days.startOf(now), now)
            for ((k, v) in listOf("nd" to m.days, "n" to m.recorded, "tot" to m.total, "nap" to m.nap, "night" to m.night, "avgNap" to m.averageNap, "awake" to m.awake, "long" to m.longest, "wakes" to m.wakings, "bed" to m.bed, "wake" to m.wake)) same("$at period $k", p.d(k), v)
            val so = h.a("sooth").map { it.jsonObject }; val sm = ins.soothing(R, now); same("$at sounds", so.map { it.s("n2") }, sm.map { it.item.name }); so.zip(sm) { a, b -> for ((k, v) in listOf("n" to b.n, "avg" to b.average, "last" to b.last, "auto" to b.auto, "st" to b.settled, "fb" to b.helped)) same("$at sound $k", a.d(k), v) }
            val wr = h.getValue("week").jsonObject; val wm = ins.weekly(R, now); same("$at week", wr.d("a"), wm.from); for ((k, x) in listOf("cur" to wm.now, "prev" to wm.before, "avg" to wm.average)) for ((r, v) in x) same("$at week $k $r", wr.o(k)!!.d(r), v)
            same("$at suggestions", h.a("sug").map { it.jsonObject }.map { Triple(it.s("ca"), it.i("tm"), it.i("n")) }, ins.suggest(R, now).map { Triple(it.category, it.minute, it.n) }); same("$at clock", h.s("tod"), w.clock(1507.6))
        }
        println("wording and insights: ${n - bad.size}/$n match the web app"); assertTrue(bad.isEmpty(), "${bad.size} differ, e.g.\n" + bad.take(12).joinToString("\n") { it.take(400) })
    }
}
