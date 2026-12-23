package app.lullo.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Summaries and estimates worked out on this device from the shared care records (index.html, Phase 7). Plain statistics of
 * what caregivers recorded and what the nursery detected; nothing is uploaded or kept. Never a diagnosis or a reason for crying.
 */
class Insights(private val days: Days) {
    companion object {
        private const val MIN = Days.MIN; private const val HOUR = Days.HOUR; private const val DAY = Days.DAY; const val NEED = 6
        val FEEDS = setOf("feed", "breast", "bottle"); private val NURSERY = setOf("epi", "sth", "rtn")
        fun quantile(a: List<Double>, p: Double): Double { if (a.isEmpty()) return 0.0; val s = a.sorted(); val i = (s.size - 1) * p; val lo = floor(i).toInt(); return s[lo] + ((if (lo + 1 < s.size) s[lo + 1] else s[lo]) - s[lo]) * (i - lo) }
        private fun mean(a: List<Double>) = if (a.isEmpty()) 0.0 else a.sum() / a.size
        private fun confidence(n: Int, spread: Double, hi: Int, mid: Int) = if (n >= hi && spread <= .35) "high" else if (n >= mid && spread <= .6) "medium" else "low"
    }
    private fun over(a: Long, b: Long, x: Long, y: Long) = max(0L, min(b, y) - max(a, x))
    private fun started(r: JsonObject, a: Long, b: Long) = r.l("t").let { it >= a && it < b }
    private fun timed(r: JsonObject) = "e" in r && r.l("e") >= 0
    private fun endOr(r: JsonObject, now: Long) = r.l("e").let { if (it > 0) it else now }

    data class Feeds(val n: Int, val left: Long, val right: Long, val bottleMl: Double, val offeredMl: Double, val bottles: Int)
    fun feeds(R: Collection<JsonObject>, a: Long, b: Long, now: Long): Feeds { val f = R.filter { it.s("k") in FEEDS && started(it, a, b) }; val bt = f.filter { it.s("k") == "bottle" }
        fun side(s: String) = R.filter { it.s("k") == "breast" }.sumOf { r -> CareRules.segs(r).filter { it.side == s }.sumOf { over(it.a, if (it.b == 0L) now else it.b, a, b) } }
        return Feeds(f.size, side("L"), side("R"), bt.sumOf { it.n("ml") ?: 0.0 }, bt.sumOf { it.n("of") ?: 0.0 }, bt.size) }

    data class Sleep(val total: Long, val nap: Long, val night: Long, val naps: Int, val averageNap: Double, val longest: Long)
    fun sleep(R: Collection<JsonObject>, a: Long, b: Long, now: Long): Sleep { var nap = 0L; var night = 0L; var naps = 0; var long = 0L; val s = R.filter { it.s("k") == "sleep" && timed(it) }
        for (r in s) { val p = over(r.l("t"), endOr(r, now), a, b); if (p == 0L) continue; if (r.s("ca") == "night") night += p else nap += p; if (r.s("ca") == "nap" && started(r, a, b)) naps++; long = max(long, endOr(r, now) - r.l("t")) }
        return Sleep(nap + night, nap, night, naps, mean(s.filter { it.s("ca") == "nap" && it.l("e") > 0 && started(it, a, b) }.map { (it.l("e") - it.l("t")).toDouble() }), long) }

    data class Diapers(val n: Int, val wet: Int, val dirty: Int, val mixed: Int, val dry: Int)
    fun diapers(R: Collection<JsonObject>, a: Long, b: Long): Diapers { val d = R.filter { it.s("k") == "diaper" && started(it, a, b) }.map { it.s("ty") }; return Diapers(d.size, d.count { it == "wet" }, d.count { it == "dirty" }, d.count { it == "mixed" }, d.count { it == "dry" }) }
    fun pumped(R: Collection<JsonObject>, a: Long, b: Long) = R.filter { it.s("k") == "pump" && started(it, a, b) }.sumOf { Words.pumped(it) }
    fun tummy(R: Collection<JsonObject>, a: Long, b: Long, now: Long) = R.filter { it.s("k") == "act" && it.s("a") == "tummy" && timed(it) }.sumOf { over(it.l("t"), endOr(it, now), a, b) }

    /** Night wakings: gaps between that night's sleeps (6 pm to 10 am) and any "woke up" entries then. */
    fun wakings(R: Collection<JsonObject>, night: Long): Int { val a = night + 18 * HOUR; val b = night + 34 * HOUR; val w = ArrayList<Long>()
        val s = R.filter { it.s("k") == "sleep" && it.s("ca") == "night" && it.l("e") > a && it.l("t") < b }.sortedBy { it.l("t") }
        for (i in 1 until s.size) if (s[i].l("t") - s[i - 1].l("e") >= MIN) w.add(s[i - 1].l("e"))
        for (r in R) if (r.s("k") == "wake" && r.l("t").let { t -> t >= a && t < b && w.none { kotlin.math.abs(it - t) < 10 * MIN } }) w.add(r.l("t"))
        return w.size }

    private class Awake(val a: Long, val b: Long, val nap: Boolean) { val ms get() = (b - a).toDouble() }
    /** From the end of one recorded sleep to the start of the next; gaps over 8 hours usually mean a sleep wasn't recorded. */
    private fun awake(R: Collection<JsonObject>, a: Long, b: Long): List<Awake> { val o = ArrayList<Awake>(); var p: JsonObject? = null
        for (n in R.filter { it.s("k") == "sleep" && it.l("e") > it.l("t") }.sortedBy { it.l("t") }) { p?.let { if (n.l("t") in a until b && n.l("t") - it.l("e") in 10 * MIN..8 * HOUR) o.add(Awake(it.l("e"), n.l("t"), n.s("ca") != "night")) }; if (n.l("e") > (p?.l("e") ?: -1)) p = n }
        return o }

    data class Nap(val learning: Boolean, val n: Int, val days: Int, val lo: Double = 0.0, val hi: Double = 0.0, val confidence: String = "", val nextFrom: Long = 0, val nextTo: Long = 0, val nightWaking: Boolean = false)
    /** When the next nap usually comes: the middle half of recent awake windows. [adjust] is this device's own shift in minutes. */
    fun nap(R: Collection<JsonObject>, now: Long, adjust: Int = 0): Nap { val w = awake(R, now - 14 * DAY, now).filter { it.nap }; val recent = w.filter { it.b > now - 7 * DAY }; val use = if (recent.size >= NEED) recent else w; val nd = use.map { days.iso(it.b) }.toSet().size
        if (use.size < NEED || nd < 3) return Nap(true, use.size, nd)
        val ms = use.map { it.ms }; val q1 = quantile(ms, .25); val q3 = quantile(ms, .75); val lo = max(5.0 * MIN, q1 + adjust * MIN); val hi = max(lo + 5 * MIN, q3 + adjust * MIN); val run = R.any { it.s("k") == "sleep" && CareRules.running(it) }
        var lw: JsonObject? = null; for (r in R) if (r.s("k") == "sleep" && r.l("e") > 0 && r.l("e") <= now + MIN && (lw == null || r.l("e") > lw.l("e"))) lw = r
        val e = lw?.l("e") ?: 0; val hr = if (lw != null) days.hour(e) else 12; val nw = lw != null && lw.s("ca") == "night" && (hr >= 20 || hr < 5) && now - e < 8 * HOUR; val next = !run && !nw && lw != null && now - e < 8 * HOUR
        return Nap(false, use.size, nd, lo, hi, confidence(use.size, (q3 - q1) / quantile(ms, .5), 15, 8), if (next) (e + lo).toLong() else 0, if (next) (e + hi).toLong() else 0, !run && nw) }

    private fun nights(R: Collection<JsonObject>, a: Long, b: Long): Pair<List<Double>, List<Double>> { val bed = LinkedHashMap<String, Long>(); val wake = LinkedHashMap<String, Long>()
        for (r in R) if (r.s("k") == "sleep" && r.s("ca") == "night" && started(r, a, b)) { val t = r.l("t"); val k = days.iso(t - 12 * HOUR); if (t < (bed[k] ?: Long.MAX_VALUE)) bed[k] = t; val e = r.l("e"); if (e > 0 && e > (wake[k] ?: 0)) wake[k] = e }
        return bed.values.map { days.tod(it, 720).toDouble() } to wake.values.map { days.tod(it, 720).toDouble() } }
    /** A usual time of day in minutes after midnight (may pass 1440). */
    data class Usual(val learning: Boolean, val n: Int, val lo: Double = 0.0, val hi: Double = 0.0, val mid: Double = 0.0, val confidence: String = "")
    private fun usual(v: List<Double>): Usual { if (v.size < 4) return Usual(true, v.size); val lo = quantile(v, .25); val hi = quantile(v, .75); return Usual(false, v.size, lo + 720, hi + 720, quantile(v, .5) + 720, confidence(v.size, (hi - lo) / 120, 10, 6)) }
    fun bedtime(R: Collection<JsonObject>, now: Long): Pair<Usual, Usual> { val (b, w) = nights(R, now - 14 * DAY, now); return usual(b) to usual(w) }

    data class Period(val days: Int, val recorded: Int, val total: Double, val nap: Double, val night: Double, val averageNap: Double, val awake: Double, val longest: Long, val wakings: Double?, val bed: Double?, val wake: Double?)
    /** Averages over the days that have sleep recorded, so a missing day doesn't count as no sleep. */
    fun period(R: Collection<JsonObject>, a: Long, b: Long, now: Long): Period { val nd = max(1, jround((b - a).toDouble() / DAY).toInt()); val ds = days.list(a, nd); val S = R.filter { it.s("k") == "sleep" && it.l("e") > it.l("t") && it.l("t") < b && it.l("e") > a }
        val st = ds.filter { d -> S.any { it.l("t") < days.add(d, 1) && it.l("e") > d } }.map { sleep(R, it, days.add(it, 1), now) }; val wk = ds.filter { d -> S.any { it.s("ca") == "night" && it.l("t") < d + 10 * HOUR && it.l("e") > d - 6 * HOUR } }.map { wakings(R, days.add(it, -1)).toDouble() }
        val (bed, wake) = nights(R, days.add(a, -1) + 12 * HOUR, b)
        return Period(nd, st.size, mean(st.map { it.total.toDouble() }), mean(st.map { it.nap.toDouble() }), mean(st.map { it.night.toDouble() }), mean(S.filter { it.s("ca") != "night" && it.l("t") >= a }.map { (it.l("e") - it.l("t")).toDouble() }), mean(awake(R, a, b).filter { it.nap }.map { it.ms }),
            S.maxOfOrNull { it.l("e") - it.l("t") } ?: 0, if (wk.isEmpty()) null else mean(wk), if (bed.isEmpty()) null else quantile(bed, .5) + 720, if (wake.isEmpty()) null else quantile(wake, .5) + 720) }

    data class Soothing(val item: Item, val n: Int, val average: Double, val last: Long, val auto: Int, val settled: Double?, val helped: Int)
    /** Sounds the nursery played in 30 days and how soon a detected episode ended after one started. Not causation. */
    fun soothing(R: Collection<JsonObject>, now: Long): List<Soothing> { val E = R.filter { it.s("k") == "epi" && it.l("e") >= it.l("t") && it.l("t") > now - 31 * DAY }
        return R.filter { it.s("k") == "sth" && it.l("e") > it.l("t") && it.l("t") > now - 30 * DAY }.groupBy { it.s("s") }.mapNotNull { (k, l) -> val it0 = Words.item(k) ?: return@mapNotNull null; val set = ArrayList<Double>(); var fb = 0
            for (s in l) E.firstOrNull { s.l("t") >= it.l("t") - MIN && s.l("t") <= it.l("e") }?.let { e -> set.add(max(0L, e.l("e") - s.l("t")).toDouble()); if (e.a("o").any { (it as JsonPrimitive).content == "sound" }) fb++ }
            Soothing(it0, l.size, l.sumOf { it.l("e") - it.l("t") }.toDouble() / l.size, l.maxOf { it.l("t") }, l.count { it.b("a") }, if (set.size >= 3) quantile(set, .5) else null, fb) }.sortedWith(compareByDescending<Soothing> { it.n }.thenByDescending { it.last }) }

    /** The weekly report's rows, in order: key, label, kind of number (count, time or volume). */
    val rows = listOf(Triple("feeds", "Feeds", 'n'), Triple("br", "Breastfeeding", 't'), Triple("bn", "Bottles", 'n'), Triple("bml", "Bottle taken", 'v'), Triple("pn", "Pumping sessions", 'n'), Triple("pump", "Pumped", 'v'), Triple("dia", "Diapers", 'n'), Triple("wet", "· wet", 'n'), Triple("dirty", "· dirty", 'n'),
        Triple("sleep", "Sleep (recorded)", 't'), Triple("night", "· night", 't'), Triple("nap", "· naps", 't'), Triple("tummy", "Tummy time", 't'), Triple("cry", "Crying episodes (detected)", 'n'), Triple("fuss", "Fussing episodes (detected)", 'n'), Triple("cryMs", "Crying and fussing time (detected)", 't'), Triple("sth", "Soothing sounds played", 'n'), Triple("sthMs", "Soothing time", 't'), Triple("days", "Days with entries", 'n'))
    fun week(R: Collection<JsonObject>, a: Long, b: Long, now: Long): Map<String, Double> { val ds = days.list(a, 7); val F = ds.map { feeds(R, it, days.add(it, 1), now) }; val S = ds.map { sleep(R, it, days.add(it, 1), now) }; val D = ds.map { diapers(R, it, days.add(it, 1)) }
        val E = R.filter { it.s("k") == "epi" && started(it, a, b) }; val T = R.filter { it.s("k") == "sth" && started(it, a, b) && it.l("e") > 0 }
        return linkedMapOf("feeds" to F.sumOf { it.n }, "br" to F.sumOf { it.left + it.right }, "bn" to F.sumOf { it.bottles }, "bml" to F.sumOf { it.bottleMl }, "pn" to R.count { it.s("k") == "pump" && started(it, a, b) }, "pump" to ds.sumOf { pumped(R, it, days.add(it, 1)) },
            "dia" to D.sumOf { it.n }, "wet" to D.sumOf { it.wet + it.mixed }, "dirty" to D.sumOf { it.dirty + it.mixed }, "sleep" to S.sumOf { it.total }, "night" to S.sumOf { it.night }, "nap" to S.sumOf { it.nap }, "tummy" to ds.sumOf { tummy(R, it, days.add(it, 1), now) },
            "cry" to E.count { it.s("pk") == "cry" }, "fuss" to E.count { it.s("pk") != "cry" }, "cryMs" to E.sumOf { max(0L, (if (it.l("e") > 0) it.l("e") else it.l("t")) - it.l("t")) }, "sth" to T.size, "sthMs" to T.sumOf { it.l("e") - it.l("t") },
            "days" to R.filter { it.s("k") !in NURSERY && started(it, a, b) }.map { days.iso(it.l("t")) }.toSet().size).mapValues { it.value.toDouble() } }
    data class Weekly(val from: Long, val to: Long, val now: Map<String, Double>, val before: Map<String, Double>, val average: Map<String, Double>)
    /** The 7 days ending today (or [back] weeks earlier), the week before, and the average of the four before. */
    fun weekly(R: Collection<JsonObject>, now: Long, back: Int = 0): Weekly { val b = days.add(days.startOf(now), 1 - back * 7); val a = days.add(b, -7); val w = List(5) { week(R, days.add(a, -7 * it), days.add(b, -7 * it), now) }; return Weekly(a, b, w[0], w[1], rows.associate { (k, _, _) -> k to (1..4).sumOf { w[it].getValue(k) } / 4 }) }
    fun show(k: Char, v: Double, w: Words, d: Int = 0) = when (k) { 't' -> if (v == 0.0) "None" else Words.span(v.toLong()); 'v' -> w.volume(v); else -> Words.number(v, d) }

    data class Suggestion(val category: String, val minute: Int, val n: Int)
    /** Routine times from the last 14 days; only a starting point, nothing is added without Save. */
    fun suggest(R: Collection<JsonObject>, now: Long): List<Suggestion> { fun rd(m: Double) = (jround(m / 5) * 5 + 1440).toInt().mod(1440)
        fun act(ca: String): Suggestion? { val t = R.filter { it.s("k") == "act" && it.s("a") == ca && it.l("t") >= now - 14 * DAY && it.l("t") <= now }.map { days.tod(it.l("t"), 240).toDouble() }; return if (t.size < 4) null else Suggestion(ca, (jround(quantile(t, .5) / 5) * 5 + 240).toInt().mod(1440), t.size) }
        val (bed, wake) = bedtime(R, now); val have = R.filter { it.s("k") == "rtn" }.map { it.s("ca") }.toSet()
        return listOfNotNull(if (bed.learning) null else Suggestion("bed", rd(bed.mid), bed.n), if (wake.learning) null else Suggestion("morning", rd(wake.mid), wake.n), act("bath"), act("tummy")).filter { it.category !in have } }
}
