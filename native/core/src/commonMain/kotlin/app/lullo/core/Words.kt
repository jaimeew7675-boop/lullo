package app.lullo.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/** How this device shows numbers and times (`lullo-prefs`). */
data class Units(val oz: Boolean = false, val lb: Boolean = false, val inches: Boolean = false, val h24: Boolean = false)

/** A soothing sound or song as shown to people (`ITEMS`). */
data class Item(val kind: String, val k: String, val name: String, val about: String, val group: String)

/** Calendar maths in the family's own time zone; [zone] is local time minus UTC, so days follow daylight saving. */
class Days(private val zone: (Long) -> Long) {
    companion object {
        const val MIN = 60_000L; const val HOUR = 3_600_000L; const val DAY = 86_400_000L
        val WD = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"); val MO = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        private fun civil(z0: Long): Triple<Int, Int, Int> { val z = z0 + 719468; val era = z.floorDiv(146097L); val doe = z - era * 146097; val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365; val doy = doe - (365 * yoe + yoe / 4 - yoe / 100); val mp = (5 * doy + 2) / 153; val d = (doy - (153 * mp + 2) / 5 + 1).toInt(); val m = (if (mp < 10) mp + 3 else mp - 9).toInt(); return Triple((yoe + era * 400 + if (m <= 2) 1 else 0).toInt(), m, d) }
        private fun number(y0: Int, m: Int, d: Int): Long { val y = (if (m <= 2) y0 - 1 else y0).toLong(); val era = y.floorDiv(400L); val yoe = y - era * 400; val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1; val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy; return era * 146097 + doe - 719468 }
    }
    private fun local(t: Long) = t + zone(t)
    /** Wall-clock time to an instant; in a spring gap or autumn overlap it uses the offset from before the change, as browsers do. */
    private fun utc(l: Long): Long { val before = zone(l - zone(l) - DAY); val u = l - before; if (zone(u) == before) return u; val v = l - zone(l - before + DAY); return if (local(v) == l) v else u }
    fun startOf(t: Long) = utc(local(t).floorDiv(DAY) * DAY)
    fun add(t: Long, n: Int) = utc(local(t) + n * DAY)
    fun date(t: Long) = civil(local(t).floorDiv(DAY))
    fun hour(t: Long) = (local(t).mod(DAY) / HOUR).toInt()
    fun minute(t: Long) = (local(t).mod(HOUR) / MIN).toInt()
    fun weekday(t: Long) = (local(t).floorDiv(DAY) + 4).mod(7L).toInt()
    fun addMonths(t: Long, n: Int): Long { val (y, m, d) = date(t); val x = y * 12 + m - 1 + n; return utc(number(x.floorDiv(12), x.mod(12) + 1, 1) * DAY + (d - 1) * DAY + local(t).mod(DAY)) }
    /** Minutes of the day counted from [wrap], so bedtimes at 11 pm and 1 am stay together. */
    fun tod(t: Long, wrap: Int) = (hour(t) * 60 + minute(t) - wrap + 1440).mod(1440)
    fun iso(t: Long): String { val (y, m, d) = date(t); return "$y-${two(m)}-${two(d)}" }
    fun list(from: Long, n: Int) = List(n) { add(from, it) }
    /** The instant of a local date and time (`y`, `m` 1–12, `d`, hour, minute). */
    fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = utc(number(y, m, d) * DAY + h * HOUR + min * MIN)
    fun short(t: Long): String { val (_, m, d) = date(t); return "${WD[weekday(t)]}, ${MO[m - 1]} $d" }
}
internal fun two(n: Int) = if (n < 10) "0$n" else "$n"
internal fun jround(x: Double) = floor(x + .5)

/** Lullo's wording for care records, amounts and times, the same as the web app's (`cDesc`, `fVol`, …). */
class Words(val days: Days, var units: Units = Units()) {
    companion object {
        const val OZ = 29.5735; const val LB = 453.59237; const val INCH = 25.4
        val ITEMS = listOf(Item("sound", "shush", "Shush", "Rhythmic shh", "shush"), Item("sound", "white", "White noise", "Masks the house", "white"), Item("sound", "rain", "Soft rain", "Gentle pink noise", "nature"), Item("sound", "brown", "Deep hum", "Like a car ride", "white"),
            Item("sound", "ocean", "Ocean", "Slow swells", "nature"), Item("sound", "heart", "Heartbeat", "70 bpm", "rhythm"), Item("song", "twinkle", "Twinkle, Twinkle", "Traditional", "lull"), Item("song", "jacques", "Frère Jacques", "Traditional", "lull"),
            Item("song", "lune", "Au clair de la lune", "Traditional", "lull"), Item("song", "drift", "Moon drift", "Lullo original", "lull"))
        fun item(k: String) = ITEMS.firstOrNull { it.k == k }
        val SIDE = mapOf("L" to "Left", "R" to "Right", "B" to "Both"); val MILK = linkedMapOf("breast" to "Breast milk", "formula" to "Formula", "mixed" to "Mixed")
        val DIAPER = linkedMapOf("wet" to "Wet", "dirty" to "Dirty", "mixed" to "Wet and dirty", "dry" to "Dry"); val COLOUR = linkedMapOf("yellow" to "Yellow", "green" to "Green", "brown" to "Brown", "black" to "Black", "red" to "Red", "pale" to "White or pale", "other" to "Other")
        val TEXTURE = linkedMapOf("watery" to "Watery", "loose" to "Loose", "soft" to "Soft", "formed" to "Formed", "hard" to "Hard")
        val ACTIVITY = linkedMapOf("tummy" to "Tummy time", "bath" to "Bath", "walk" to "Walk", "play" to "Playtime", "other" to "Activity"); val VISIT = linkedMapOf("doctor" to "Doctor", "vaccine" to "Vaccination", "other" to "Appointment")
        val STORE = linkedMapOf("room" to "Room temperature", "fridge" to "Fridge", "freezer" to "Freezer", "thawed" to "Thawed (fridge)")
        val NOTCRY = linkedMapOf("talk" to "Talking or TV", "noise" to "Another noise", "other" to "Not crying")
        val ROUTINE = linkedMapOf("morning" to "Morning care", "bed" to "Bedtime", "feed" to "Feeding log", "pump" to "Pumping", "tummy" to "Tummy time", "bath" to "Bath time", "hand" to "Caregiver handoff", "custom" to "Custom")
        val HEARD = mapOf("cry" to "Cry-like", "talk" to "Talking or TV", "music" to "Music or tones", "noise" to "Steady noise", "other" to "Unclear")
        val ROLE = linkedMapOf("owner" to "Owner", "parent" to "Parent", "viewer" to "Viewer")
        val STATE = mapOf("quiet" to "Quiet", "fuss" to "Fussing", "cry" to "Crying")
        fun number(v: Double, d: Int): String {
            val p = 10.0.pow(d); val r = jround(v * p) / p; val a = abs(r); val whole = floor(a).toLong(); val frac = jround((a - whole) * p).toLong()
            val s = whole.toString().reversed().chunked(3).joinToString(",").reversed(); val f = if (d > 0 && frac > 0) "." + frac.toString().padStart(d, '0').trimEnd('0') else ""
            return (if (r < 0) "-" else "") + s + f
        }
        fun span(ms: Long): String { val s = maxOf(0L, jround(ms / 1000.0).toLong()); if (s < 60) return "$s s"; val m = jround(s / 60.0).toLong(); return if (m < 60) "$m min" else "${m / 60} h" + if (m % 60 != 0L) " ${m % 60} min" else "" }
        fun sideMs(r: JsonObject, now: Long, side: String? = null) = CareRules.segs(r).filter { side == null || it.side == side }.sumOf { maxOf(0L, (if (it.b == 0L) now else it.b) - it.a) }
        fun lastSide(r: JsonObject) = CareRules.segs(r).lastOrNull()?.side ?: ""
        fun pumped(r: JsonObject) = if ("l" in r || "r" in r) (r.n("l") ?: 0.0) + (r.n("r") ?: 0.0) else r.n("tot") ?: 0.0
        private fun cut(s: String, n: Int) = if (s.length > n) s.take(n) + "…" else s
    }
    fun time(t: Long): String { val h = days.hour(t); val m = two(days.minute(t)); return if (units.h24) "${two(h)}:$m" else "${if (h % 12 == 0) 12 else h % 12}:$m ${if (h < 12) "AM" else "PM"}" }
    fun dateTime(t: Long) = days.short(t) + " " + time(t)
    fun clock(minutes: Double): String { val m = jround(minutes).toInt().mod(1440); val h = m / 60; return if (units.h24) "${two(h)}:${two(m % 60)}" else "${if (h % 12 == 0) 12 else h % 12}:${two(m % 60)} ${if (h < 12) "AM" else "PM"}" }
    fun ago(t: Long, now: Long): String { val m = maxOf(0L, jround((now - t) / 60000.0).toLong()); return if (m < 1) "just now" else if (m < 60) "$m min ago" else "${m / 60} h" + (if (m % 60 != 0L) " ${m % 60} min" else "") + " ago" }
    fun volume(ml: Double?) = if (ml == null) "—" else if (units.oz) number(ml / OZ, 1) + " oz" else number(ml, 0) + " ml"
    fun weight(g: Double): String { if (!units.lb) return number(g / 1000, 2) + " kg"; val oz = g / LB * 16; var lb = floor(oz / 16); var r = jround((oz - lb * 16) * 10) / 10; if (r >= 16) { lb++; r = 0.0 }; return "${lb.toLong()} lb ${number(r, 1)} oz" }
    fun length(mm: Double) = if (units.inches) number(mm / INCH, 1) + " in" else number(mm / 10, 1) + " cm"
    fun weekdays(m: Int) = if (m == 0 || m == 127) "every day" else listOf(1, 2, 3, 4, 5, 6, 0).filter { (m shr it) and 1 == 1 }.joinToString(" ") { Days.WD[it] }

    /** A record in words: its title and its details. */
    fun describe(r: JsonObject, now: Long): Pair<String, String> {
        val k = r.s("k"); val run = CareRules.running(r); val t = r.l("t"); val e = r.l("e"); val d = ArrayList<String>(); var l = CareRules.KINDS[k] ?: ""; val n = r.s("n")
        when (k) {
            "breast" -> { val o = CareRules.openSeg(r); l = "Breastfeeding" + if (!run) "" else if (o != null) " · ${SIDE[o.side]} now" else " · paused"; val a = sideMs(r, now, "L"); val b = sideMs(r, now, "R"); if (a > 0) d.add("Left ${span(a)}"); if (b > 0) d.add("Right ${span(b)}"); if (!run) d.add("last side ${SIDE[lastSide(r)]}") }
            "bottle" -> { l = "Bottle · ${MILK[r.s("mk")]}"; if ("ml" in r) d.add("took ${volume(r.n("ml"))}" + if ("of" in r) " of ${volume(r.n("of"))}" else "") else if ("of" in r) d.add("${volume(r.n("of"))} offered"); if (e > 0) d.add(span(e - t)) }
            "pump" -> { l = "Pumping · ${SIDE[r.s("sd")]}" + if (run) " · now" else ""; if ("l" in r) d.add("left ${volume(r.n("l"))}"); if ("r" in r) d.add("right ${volume(r.n("r"))}"); val x = pumped(r); if (x != 0.0) d.add("total ${volume(x)}"); if (e > 0) d.add(span(e - t)); if ("inv" in r) d.add("stored") }
            "diaper" -> { val ty = r.s("ty"); l = "Diaper" + if (ty.isEmpty()) "" else " · ${DIAPER[ty]}"; COLOUR[r.s("co")]?.let { d.add(it.lowercase()) }; TEXTURE[r.s("cs")]?.let { d.add(it.lowercase()) } }
            "sleep" -> { l = (if (r.s("ca") == "night") "Night sleep" else "Nap") + if (run) " · asleep now" else ""; d.add(if (e > 0) "${span(e - t)}, woke ${time(e)}" else if (run) "for ${span(now - t)}" else "end not recorded") }
            "growth" -> { r.n("wg")?.let { d.add("weight ${weight(it)}") }; r.n("ln")?.let { d.add("length ${length(it)}") }; r.n("hc")?.let { d.add("head ${length(it)}") } }
            "act" -> { l = (if (r.s("a") == "other" && r.s("nm").isNotEmpty()) r.s("nm") else ACTIVITY[r.s("a")] ?: "") + if (run) " · now" else ""; if (e > 0) d.add(span(e - t)) }
            "appt" -> { l = "${VISIT[r.s("a")]}: ${r.s("nm")}"; if (t > now) d.add("upcoming") }
            "rem" -> { l = "Reminder: ${r.s("nm")}"; d.add(if (r.b("dn")) "done" else if (t <= now) "due" else "due ${dateTime(t)}"); if (r.s("rp") == "day") d.add("every day") }
            "hand" -> { l = "Handoff note"; val ak = r.a("ak"); if (ak.isNotEmpty()) d.add("acknowledged by " + ak.joinToString(", ") { ((it as JsonArray)[0] as JsonPrimitive).content }) }
            "milk" -> { l = "Stored milk · ${STORE[r.s("st")]}"; d.add((if ("lf" in r) "${volume(r.n("lf"))} left of " else "") + volume(r.n("ml"))); if (r.s("x").isNotEmpty()) d.add(r.s("x")) }
            "epi" -> { l = (if (r.s("pk") == "cry") "Crying" else "Fussing") + " (detected)"; if (e > t) d.add(span(e - t)); HEARD[r.s("sl")]?.let { d.add("sound analysis: ${it.lowercase()}") }; val sd = r.a("sd").map { (it as JsonPrimitive).content }; if (sd.isNotEmpty()) d.add("playing: " + sd.joinToString(", ") { item(it)?.name ?: it })
                val o = r.a("o").map { (it as JsonPrimitive).content }; if (o.isNotEmpty()) d.add("noted: " + o.joinToString(", ") { CareRules.OUTCOMES.getValue(it).lowercase() }); NOTCRY[r.s("nc")]?.let { d.add("marked: ${it.lowercase()}") } }
            "sth" -> { l = (item(r.s("s"))?.name ?: "Sound") + " played"; if (e > t) d.add(span(e - t)); if (r.b("a")) d.add("by auto-soothe"); if ("vl" in r) d.add("volume ${r.i("vl")}%") }
            "rtn" -> { l = r.s("nm"); d.add("${ROUTINE[r.s("ca")]} at ${clock(r.n("tm")!!)}, ${weekdays(r.i("dw"))}"); if ("on" in r && !r.b("on")) d.add("off") }
        }
        if (n.isNotEmpty()) if (k == "note" || k == "hand") d.add(0, cut(n, 90)) else d.add("“" + cut(n, 60) + "”")
        return l to d.joinToString(" · ")
    }

    data class Guide(val by: Long, val late: Long, val text: String)
    /** Breast milk storage guidance from the CDC, shown with its source; Lullo never says milk is safe. */
    fun milkGuide(r: JsonObject): Guide? { val base = r.l("pa").takeIf { it > 0 } ?: r.l("t"); return when (r.s("st")) {
        "room" -> Guide(base + 4 * Days.HOUR, 0, "CDC guidance: up to 4 hours at room temperature (25 °C / 77 °F or colder)")
        "fridge" -> Guide(base + 4 * Days.DAY, 0, "CDC guidance: up to 4 days in the fridge (4 °C / 40 °F)")
        "freezer" -> Guide(days.addMonths(base, 6), days.addMonths(base, 12), "CDC guidance: best within 6 months in the freezer, up to 12 months is acceptable")
        "thawed" -> Guide((r.l("th").takeIf { it > 0 } ?: base) + Days.DAY, 0, "CDC guidance: use within 24 hours of thawing in the fridge, within 2 hours once warmed or at room temperature. Never refreeze thawed milk.")
        else -> null } }

    private fun cell(v: Any?): String { var s = when (v) { null -> ""; is Double -> plain(v); else -> v.toString() }; if (s.isNotEmpty() && s[0] in "=+-@\t\r") s = "'$s"; return if (s.any { it in "\",\r\n" }) "\"" + s.replace("\"", "\"\"") + "\"" else s }
    private fun plain(v: Double): String { if (v == floor(v)) return v.toLong().toString(); return v.toString() }
    private fun r1(v: Double?): Any = if (v == null) "" else jround(v * 10) / 10
    private fun stamp(t: Long) = if (t > 0) days.iso(t) + " " + two(days.hour(t)) + ":" + two(days.minute(t)) else ""
    /** Spreadsheet export; the same columns as the web app. Cells that a spreadsheet could read as a formula are quoted. */
    fun csv(records: Collection<JsonObject>, now: Long): String {
        val head = "category,type,start,end,duration_min,left_min,right_min,last_side,amount_ml,amount_oz,offered_ml,left_ml,right_ml,weight_kg,weight_lb,length_cm,length_in,head_cm,head_in,details,note,logged_by,id".split(',')
        val rows = records.sortedBy { it.l("t") }.map { r ->
            val o = HashMap<String, Any?>(); val k = r.s("k"); val t = r.l("t"); val e = r.l("e"); val run = CareRules.running(r)
            o["category"] = if (k in setOf("epi", "sth", "rtn")) mapOf("epi" to "Crying or fussing (detected)", "sth" to "Soothing sound", "rtn" to "Routine")[k] else CareRules.KINDS[k]
            o["start"] = stamp(t); o["end"] = if (e > 0) stamp(e) else if (run) "running" else ""; o["duration_min"] = if (e > 0 || run || k == "breast") jround(CareRules.duration(r, now) / 60000.0) else ""
            o["note"] = r.s("n"); o["logged_by"] = r.s("by"); o["id"] = r.s("id"); o["details"] = describe(r, now).second
            when (k) {
                "breast" -> { o["left_min"] = jround(sideMs(r, now, "L") / 60000.0); o["right_min"] = jround(sideMs(r, now, "R") / 60000.0); o["last_side"] = SIDE[lastSide(r)] }
                "bottle" -> { o["type"] = MILK[r.s("mk")]; o["amount_ml"] = r1(r.n("ml")); o["amount_oz"] = r1(r.n("ml")?.div(OZ)); o["offered_ml"] = r1(r.n("of")) }
                "pump" -> { o["type"] = SIDE[r.s("sd")]; o["amount_ml"] = r1(pumped(r)); o["amount_oz"] = r1(pumped(r) / OZ); o["left_ml"] = r1(r.n("l")); o["right_ml"] = r1(r.n("r")) }
                "milk" -> { o["type"] = STORE[r.s("st")]; o["amount_ml"] = r1(r.n("lf")); o["amount_oz"] = r1((r.n("lf") ?: 0.0) / OZ) }
                "epi" -> o["type"] = if (r.s("pk") == "cry") "Crying" else "Fussing"
                "sth" -> o["type"] = item(r.s("s"))?.name ?: r.s("s"); "diaper" -> o["type"] = DIAPER[r.s("ty")] ?: ""; "sleep" -> o["type"] = if (r.s("ca") == "night") "Night" else "Nap"
                "act" -> o["type"] = if (r.s("a") == "other" && r.s("nm").isNotEmpty()) r.s("nm") else ACTIVITY[r.s("a")]; "appt" -> o["type"] = "${VISIT[r.s("a")]}: ${r.s("nm")}"; "rem" -> o["type"] = r.s("nm")
                "growth" -> { r.n("wg")?.let { o["weight_kg"] = jround(it) / 1000; o["weight_lb"] = jround(it / LB * 100) / 100 }; r.n("ln")?.let { o["length_cm"] = r1(it / 10); o["length_in"] = r1(it / INCH) }; r.n("hc")?.let { o["head_cm"] = r1(it / 10); o["head_in"] = r1(it / INCH) } }
            }
            head.joinToString(",") { cell(o[it]) }
        }
        return "\uFEFF" + head.joinToString(",") + "\r\n" + rows.joinToString("\r\n") + "\r\n"
    }
}
