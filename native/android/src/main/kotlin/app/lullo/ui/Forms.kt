package app.lullo.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lullo.Watcher
import app.lullo.core.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun unit(w: Words) = if (w.units.oz) "oz" else "ml"
fun parse(s: String) = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
fun toMl(w: Words, s: String) = parse(s)?.let { if (w.units.oz) it * Words.OZ else it }
fun amount(w: Words, ml: Double?) = if (ml == null) "" else Words.number(if (w.units.oz) ml / Words.OZ else ml, if (w.units.oz) 1 else 0).replace(",", "")

/** A date and a time, with the phone's own pickers. */
@Composable fun When(label: String, t: Long, set: (Long) -> Unit) { val app = LocalApp.current; val ctx = LocalContext.current; val d = app.days; val (y, m, day) = d.date(t)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Txt(label, bold = true); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn(d.short(t)) { DatePickerDialog(ctx, { _, a, b, c -> set(d.at(a, b + 1, c, d.hour(t), d.minute(t))) }, y, m - 1, day).show() }
        Btn(app.words.time(t), icon = "clock") { TimePickerDialog(ctx, { _, h, n -> set(d.at(y, m, day, h, n)) }, d.hour(t), d.minute(t), app.words.units.h24).show() } } } }

/** One form for every kind of entry; the core checks it again before it is sent, and so does the nursery. */
@Composable fun Entry(w: Watcher, o: Open, close: () -> Unit) {
    val app = LocalApp.current; val W = app.words; val c = w.client.care; val k = o.kind; val r = o.rec; val can = w.client.can("log"); val now = remember { c.now() }; var err by remember { mutableStateOf("") }; var ask by remember { mutableStateOf<Ask?>(null) }
    val v = remember { mutableStateMapOf<String, Any?>().apply { r?.keys?.forEach { x -> (r[x] as? JsonPrimitive)?.let { p -> put(x, if (p.isString) p.content else r.n(x) ?: r.b(x)) } }; putAll(o.preset) } }
    fun s(x: String) = v[x] as? String ?: ""
    fun yes(x: String, d: Boolean = false) = v[x] as? Boolean ?: d
    fun num(x: String) = (v[x] as? Number)?.toDouble()
    val text = remember { mutableStateMapOf<String, String>() }
    var t by remember { mutableLongStateOf(r?.l("t") ?: now) }; var e by remember { mutableStateOf(r?.takeIf { "e" in it }?.l("e")) }
    @Composable fun vol(x: String, label: String) { val shown = text.getOrPut(x) { amount(W, num(x)) }; Field("$label (${unit(W)})", shown, number = true) { text[x] = it; v[x] = toMl(W, it) } }
    @Composable fun note(label: String = "Note", x: String = "n", max: Int = 300, lines: Int = 2) = Field(label, s(x), lines = lines) { v[x] = it.filter { ch -> ch != '<' && ch != '>' }.take(max) }
    @Composable fun pick(x: String, label: String?, m: Map<String, String>, d: String) { if (v[x] == null) v[x] = d; Choice(label, m.map { it.key to it.value }, s(x)) { v[x] = it } }
    @Composable fun ends(label: String) { val on = e != null && e != 0L; if (e == 0L) { Txt("The timer is running.", mute = true); return }; Switched("Add $label", null, on) { e = if (it) maxOf(t, now) else null }; if (on) When(label.replaceFirstChar { it.uppercase() }, e!!) { e = it } }
    fun save() {
        fun str(x: String) = s(x).trim().ifEmpty { null }
        fun int(x: String) = num(x)?.let { Math.round(it) }
        val f = ArrayList<Pair<String, Any?>>(); f.add("id" to (r?.s("id") ?: "")); f.add("k" to k); f.add("t" to t); f.add("n" to str("n"))
        when (k) {
            "breast" -> if (r == null || !CareRules.running(r)) { val l = parse(text["L"] ?: "") ?: 0.0; val rr = parse(text["R"] ?: "") ?: 0.0; if (l + rr <= 0) { err = "Enter the minutes for at least one side."; return }; val a = t + (l * 60000).toLong(); val b = a + (rr * 60000).toLong(); f.add("sg" to listOfNotNull(if (l > 0) listOf("L", t, a) else null, if (rr > 0) listOf("R", a, b) else null)); f.add("e" to b) } else { f.add("sg" to r["sg"]); f.add("e" to 0) }
            "bottle" -> { f += listOf("mk" to s("mk"), "ml" to num("ml"), "of" to num("of"), "e" to e) }
            "pump" -> { f += listOf("sd" to s("sd"), "l" to num("l"), "r" to num("r"), "tot" to if (num("l") == null && num("r") == null) num("tot") else null, "iv" to str("iv"), "e" to e) }
            "diaper" -> f += listOf("ty" to s("ty"), "co" to str("co"), "cs" to str("cs")); "sleep" -> f += listOf("ca" to s("ca"), "e" to e)
            "growth" -> { if (listOf("wg", "ln", "hc").all { num(it) == null }) { err = "Enter at least one measurement."; return }; f += listOf("wg" to int("wg"), "ln" to int("ln"), "hc" to int("hc")) }
            "act" -> f += listOf("a" to s("a"), "nm" to str("nm"), "e" to e); "appt" -> { if (str("nm") == null) { err = "Give it a name."; return }; f += listOf("a" to s("a"), "nm" to str("nm")) }
            "note" -> if (str("n") == null) { err = "Write a note first."; return }
            "rem" -> { if (str("nm") == null) { err = "What should Lullo remind you about?"; return }; f += listOf("nm" to str("nm"), "rp" to str("rp"), "pu" to yes("pu"), "dn" to yes("dn")); f.removeAll { it.first == "n" } }
            "milk" -> { if (num("ml") == null) { err = "Enter the amount."; return }; f += listOf("ml" to num("ml"), "st" to s("st"), "pa" to (num("pa")?.toLong()), "lb" to str("lb"), "lc" to str("lc")) }
            "rtn" -> { if (str("nm") == null) { err = "Give it a name."; return }; f += listOf("nm" to str("nm"), "ca" to s("ca"), "tm" to (int("tm") ?: 0), "dw" to (int("dw") ?: 127), "on" to yes("on", true), "pu" to yes("pu")) }
        }
        val ok = w.act { care.put(obj(*f.toTypedArray())) }; if (ok) close() else err = "Lullo can’t save that. Check the times and amounts: an end must be after its start, and sleep can’t be longer than 2 days."
    }
    Sheet((if (r == null) "Add: " else "") + (CareRules.KINDS[k] ?: ""), close) {
        if (r != null) { val (a, b) = W.describe(r, now); Txt(a, bold = true); Txt(listOf(W.dateTime(r.l("t")), b, r.s("by").let { if (it.isEmpty()) "" else "logged by $it" }).filter { it.isNotEmpty() }.joinToString(" · "), mute = true, small = true) }
        if (k == "epi") Feedback(w, r!!, close)
        else if (k != "sth" && can) {
            if (k == "rtn") { if (v["tm"] == null) v["tm"] = 540.0 } else if (k == "rem") When("When", t) { t = it } else When(if (k in CareRules.TIMERS || k == "bottle") "Start" else "When", t) { t = it }
            when (k) {
                "breast" -> if (r != null && CareRules.running(r)) Txt("The timer is running. Finish it to change the minutes.", mute = true) else { for ((x, l) in listOf("L" to "Left side", "R" to "Right side")) Field("$l (minutes)", text.getOrPut(x) { r?.let { q -> Words.sideMs(q, now, x).let { ms -> if (ms > 0) "${Math.round(ms / 60000.0)}" else "" } } ?: "" }, number = true) { text[x] = it }; note() }
                "bottle" -> { pick("mk", "Milk", Words.MILK, "formula"); vol("ml", "Taken"); vol("of", "Offered"); note() }
                "pump" -> { pick("sd", "Side", Words.SIDE, "B"); vol("l", "Left"); vol("r", "Right"); if (num("l") == null && num("r") == null) vol("tot", "Or total"); if (r == null || "inv" !in r) pick("iv", "Add to stored milk", mapOf("" to "No", "room" to "Room", "fridge" to "Fridge", "freezer" to "Freezer"), ""); ends("end time"); note() }
                "diaper" -> { pick("ty", "Type", Words.DIAPER, "wet"); if (s("ty") == "dirty" || s("ty") == "mixed") { pick("co", "Colour (optional)", mapOf("" to "Not set") + Words.COLOUR, ""); pick("cs", "Texture (optional)", mapOf("" to "Not set") + Words.TEXTURE, "") }; note() }
                "sleep" -> { pick("ca", "Kind", mapOf("nap" to "Nap", "night" to "Night"), if (app.days.hour(t).let { it >= 19 || it < 6 }) "night" else "nap"); ends("wake time"); note() }
                "growth" -> { @Composable fun m(x: String, l: String, per: Double, d: Int) { val shown = text.getOrPut(x) { num(x)?.let { Words.number(it / per, d).replace(",", "") } ?: "" }; Field(l, shown, number = true) { text[x] = it; v[x] = parse(it)?.times(per) } }; val lb = W.units.lb; val inch = W.units.inches; m("wg", if (lb) "Weight (lb)" else "Weight (kg)", if (lb) Words.LB else 1000.0, 2); m("ln", if (inch) "Length (in)" else "Length (cm)", if (inch) Words.INCH else 10.0, 1); m("hc", if (inch) "Head (in)" else "Head (cm)", if (inch) Words.INCH else 10.0, 1); note() }
                "act" -> { pick("a", "Activity", Words.ACTIVITY, "tummy"); if (s("a") == "other") note("Name", "nm", 40, 1); ends("end time"); note() }
                "appt" -> { pick("a", "Kind", Words.VISIT, "doctor"); note("Name", "nm", 60, 1); note() }
                "note" -> note(max = 600, lines = 4); "hand" -> note("What should the next caregiver know?", max = 600, lines = 4)
                "rem" -> { note("Remind me about", "nm", 80, 1); Switched("Every day", null, s("rp") == "day") { v["rp"] = if (it) "day" else "" }; Switched("Also send an alert to phones", "The alert says only “Care reminder”.", yes("pu")) { v["pu"] = it } }
                "milk" -> { vol("ml", "Amount"); pick("st", "Where", Words.STORE.filterKeys { r != null || it != "thawed" }, "fridge"); val pa = num("pa")?.toLong(); Switched("Set when it was pumped", null, pa != null) { v["pa"] = if (it) t.toDouble() else null }; if (pa != null) When("Pumped", pa) { v["pa"] = it.toDouble() }; note("Label", "lb", 24, 1); note("Place", "lc", 30, 1); note() }
                "rtn" -> { note("Name", "nm", 60, 1); pick("ca", "Kind", Words.ROUTINE, "custom"); val ctx = LocalContext.current; val m = num("tm")!!.toInt(); Acted("Time", W.clock(m.toDouble()), "Change") { TimePickerDialog(ctx, { _, h, n -> v["tm"] = (h * 60 + n).toDouble() }, m / 60, m % 60, W.units.h24).show() }
                    val dw = num("dw")?.toInt() ?: 127; Txt("Days", bold = true); Days7(dw) { v["dw"] = it.toDouble() }; Switched("On", null, yes("on", true)) { v["on"] = it }; Switched("Also send an alert to phones", "The alert says only “Routine reminder”.", yes("pu")) { v["pu"] = it }; note() }
                else -> note()
            }
            if (err.isNotEmpty()) Banner(err, false); Btn("Save", Modifier.fillMaxWidth(), main = true) { err = ""; save() }
        }
        if (r != null && can) Btn("Delete", Modifier.fillMaxWidth(), "trash", danger = true) { ask = Ask("Delete this entry?", "It is removed from the nursery and every phone.", "Delete") { w.act { care.delete(r.s("id")) }; close() } }
    }
    Asking(ask) { ask = null }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Days7(m: Int, set: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (i in listOf(1, 2, 3, 4, 5, 6, 0)) Toggle(Days.WD[i], (m shr i) and 1 == 1) { on -> val x = if (on) m or (1 shl i) else m and (1 shl i).inv(); if (x != 0) set(x) } }
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Feedback(w: Watcher, r: JsonObject, close: () -> Unit) { val o = remember { mutableStateListOf<String>().apply { addAll(r.a("o").mapNotNull { (it as? JsonPrimitive)?.content }) } }; var nc by remember { mutableStateOf(r.s("nc")) }; if (!w.client.can("log")) return
    Txt("What helped? (optional)", bold = true); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, t) in CareRules.OUTCOMES) Toggle(t, k in o) { if (it) o.add(k) else o.remove(k) } }
    Choice("Wasn’t crying?", listOf("" to "It was crying") + Words.NOTCRY.map { it.key to it.value }, nc) { nc = it }; Txt("Your notes stay in your home. If the owner turned on sound analysis, they help it label sounds here; they never change alerts.", mute = true, small = true); Btn("Save", Modifier.fillMaxWidth(), main = true) { w.act { care.feedback(r.s("id"), o.toList(), nc) }; close() } }
