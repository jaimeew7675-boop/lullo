package app.lullo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.lullo.Clock
import app.lullo.Watcher
import app.lullo.core.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val TABS = listOf("today" to "Today", "ins" to "Insights", "feed" to "Feeding", "sleep" to "Sleep", "diaper" to "Diapers", "pump" to "Pumping", "milk" to "Milk", "growth" to "Growth", "act" to "Activities", "rtn" to "Routines", "hand" to "Handoff", "hist" to "History", "rep" to "Reports")
private val ICON = mapOf("feed" to "bottle", "breast" to "drop", "bottle" to "bottle", "pump" to "pump", "diaper" to "diaper", "sleep" to "bed", "wake" to "sun", "growth" to "up", "act" to "star", "appt" to "clock", "note" to "edit", "rem" to "bell", "hand" to "users", "milk" to "drop", "epi" to "ear", "sth" to "music", "rtn" to "clock")
/** The form that is open: a kind, and the entry being changed (null: a new one). */
class Open(val kind: String, val rec: JsonObject? = null, val preset: Map<String, Any?> = emptyMap())

/** The entries this phone has for the chosen baby, read again only when they change. */
@Composable fun records(w: Watcher): List<JsonObject> = remember(w.diary) { w.client.care.all().toList() }
/** The nursery's clock, moving once a minute (once a second while [fast]). */
@Composable fun careNow(w: Watcher, fast: Boolean = false): Long { val app = LocalApp.current; val n = w.client.care.now().coerceAtLeast(0) + (app.now - app.now); return if (fast) n else remember(app.now / 60000, w.diary) { n } }

@Composable fun CareScreen(w: Watcher) { val place = LocalPlace.current; val app = LocalApp.current; var form by remember { mutableStateOf<Open?>(null) }; val c = w.client.care
    if (!w.client.can("hist")) return Scroll { Panel(title = "Care") { Txt("This phone can watch and listen. Care history is for owners and parents.", mute = true) } }
    val tabs = TABS.filter { (it.first != "rtn" || w.state.analysis != null) && (it.first != "ins" || app.prefs.insights) }; val list = rememberLazyListState(tabs.indexOfFirst { it.first == place.care }.coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        LazyRow(Modifier.fillMaxWidth().selectableGroup(), list, PaddingValues(12.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(tabs) { (k, t) -> val on = place.care == k; Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) roles.glow else roles.p2).selectable(on, role = Role.Tab) { place.care = k }.padding(16.dp, 10.dp), Alignment.Center) { Text(t, color = if (on) roles.onGlow else roles.ink, style = MaterialTheme.typography.labelLarge) } } }
        Scroll {
            w.diary.length // reads it, so sync changes redraw the notices below
            if (c.babies.size > 1) Panel { Choice("Baby", c.babies.map { it.id to it.name }, c.baby) { id -> if (!w.act { care.choose(id) }) w.note = Clock.now() to "Wait until this baby’s changes have reached the nursery." } }
            if (c.waiting > 0) Banner("${c.waiting} ${if (c.waiting == 1) "change is" else "changes are"} waiting for the nursery. Nothing is lost.", false) else if (!c.ready) Txt("Showing this phone’s copy from earlier.", mute = true, small = true)
            for (x in c.conflicts) Conflicted(w, x)
            when (place.care) { "ins" -> InsightsTab(w); "feed" -> Feeding(w) { form = it }; "sleep" -> SleepTab(w) { form = it }; "diaper" -> DiaperTab(w) { form = it }; "pump" -> Kind(w, "pump", "Pumping", { form = it }); "milk" -> MilkTab(w) { form = it }; "growth" -> GrowthTab(w) { form = it }
                "act" -> ActivityTab(w) { form = it }; "rtn" -> Routines(w) { form = it }; "hand" -> Handoff(w) { form = it }; "hist" -> History(w) { form = it }; "rep" -> Reports(w); else -> Today(w) { form = it } }
        }
    }
    form?.let { f -> key(f) { Entry(w, f) { form = null } } }
}
@Composable private fun Conflicted(w: Watcher, x: Conflict) { val app = LocalApp.current; val r = x.change.o("r") ?: w.client.care.all().firstOrNull { it.s("id") == x.change.s("id") }
    Panel(title = "A change needs you", tone = roles.warn) { Txt(when (x.why) { "conflict" -> "Someone else changed this entry first."; "gone" -> "This entry was deleted on another phone."; "running" -> "Another phone already started this timer."; "profile" -> "This change was made for another baby and was not sent."; else -> "The nursery didn’t answer." }); if (r != null) Txt("Yours: ${app.words.describe(r, w.client.care.now()).let { "${it.first} ${it.second}" }}", mute = true, small = true); x.theirs?.let { t -> Txt("Nursery’s: ${app.words.describe(t, w.client.care.now()).let { "${it.first} ${it.second}" }}", mute = true, small = true) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (x.why != "profile" && x.why != "running") Btn("Apply mine", main = true) { w.act { care.applyMine(x) } }; Btn("Discard") { w.act { care.discard(x) } } } } }

/** One entry: tap to see, change or delete it. */
@Composable fun Rec(w: Watcher, r: JsonObject, now: Long, open: (Open) -> Unit, day: Boolean = false) { val app = LocalApp.current; val (a, b) = app.words.describe(r, now); val t = if (day) app.words.dateTime(r.l("t")) else app.words.time(r.l("t"))
    Line(ICON[r.s("k")] ?: "edit", a, listOf(t, b, if ("pend" in r) "not sent yet" else "").filter { it.isNotEmpty() }.joinToString(" · "), onClick = { open(Open(r.s("k"), r)) }) }
@Composable private fun Kind(w: Watcher, k: String, title: String, open: (Open) -> Unit, body: @Composable () -> Unit = {}) { val R = records(w); val now = careNow(w); val l = R.filter { it.s("k") == k }.sortedByDescending { it.l("t") }
    Timers(w, setOf(k)); if (w.client.can("log")) Btn("Add ${title.lowercase()}", Modifier.fillMaxWidth(), "plus", main = true) { open(Open(k)) }; body()
    if (k == "pump") Chart("Pumped each day", w) { a, b -> Insights(LocalDays.now).pumped(R, a, b).let { it to LocalApp.current.words.volume(it) } }
    Panel(title = "Recent") { if (l.isEmpty()) Txt("Nothing logged yet.", mute = true); for (r in l.take(20)) Rec(w, r, now, open, true) } }
internal object LocalDays { val now: Days @Composable get() = LocalApp.current.days }

/** Seven days as bars, each with its value in words so it needs no colour or sight to read. */
@Composable fun Chart(title: String, w: Watcher, value: @Composable (Long, Long) -> Pair<Double, String>) { val d = LocalApp.current.days; val now = careNow(w); val days = d.list(d.add(d.startOf(now), -6), 7); val v = days.map { value(it, d.add(it, 1)) }; val top = v.maxOf { it.first }
    Panel(title = title) { if (top <= 0) Txt("Nothing in the last 7 days.", mute = true) else for ((i, x) in v.withIndex()) Row(Modifier.fillMaxWidth().semantics(true) {}, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Txt(if (i == 6) "Today" else Days.WD[d.weekday(days[i])], Modifier.width(56.dp), mute = true, small = true)
        Box(Modifier.weight(1f)) { if (x.first > 0) Box(Modifier.fillMaxWidth((x.first / top).toFloat().coerceAtLeast(.02f)).height(16.dp).clip(RoundedCornerShape(4.dp)).background(roles.glow)) }; Txt(x.second, Modifier.width(92.dp), small = true) } } }

/** Running timers, with everything a tired person needs in one place. */
@Composable fun Timers(w: Watcher, kinds: Set<String> = CareRules.TIMERS) { val app = LocalApp.current; val l = records(w).filter { CareRules.running(it) && it.s("k") in kinds }; if (l.isEmpty()) return; val now = careNow(w, true); val can = w.client.can("log")
    for (r in l) Panel(tone = roles.glow) { val id = r.s("id"); val (a, b) = app.words.describe(r, now); Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt(a, Modifier.weight(1f), bold = true); val s = CareRules.duration(r, now) / 1000; Text(if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60), color = roles.glowT, style = MaterialTheme.typography.titleLarge) }; Txt("Started ${app.words.time(r.l("t"))}" + if (b.isEmpty()) "" else " · $b", mute = true, small = true)
        if (can) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (r.s("k") == "breast") { val o = CareRules.openSeg(r); if (o != null) { Btn("Switch side") { w.act { care.timer(id, "switch") } }; Btn("Pause") { w.act { care.timer(id, "pause") } } } else Btn("Resume") { w.act { care.timer(id, "resume") } } }; Btn(if (r.s("k") == "sleep") "Woke up" else "Finish", main = true) { w.act { care.timer(id, "stop") } } } } }

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Dock(w: Watcher, open: (Open) -> Unit) { if (!w.client.can("log")) return; var more by remember { mutableStateOf(false) }; val run = records(w).filter { CareRules.running(it) }.map { it.s("k") }.toSet(); val c = w.client.care
    fun start(vararg p: Pair<String, Any?>) { val t = c.now(); w.act { care.put(obj("id" to "", "t" to t, "e" to 0, *p)) } }
    Panel(title = "Log") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if ("breast" !in run) { val last = c.last("breast")?.let { Words.lastSide(it) }; for (s in if (last == "L") listOf("R", "L") else listOf("L", "R")) Btn("Breast ${Words.SIDE[s]!!.lowercase()}", icon = "drop") { start("k" to "breast", "sg" to listOf(listOf(s, c.now(), 0))) } }
        Btn("Bottle", icon = "bottle") { open(Open("bottle")) }; for ((k, t) in Words.DIAPER) if (k != "dry") Btn(t, icon = "diaper") { w.act { care.put(obj("id" to "", "k" to "diaper", "t" to care.now(), "ty" to k)) } }
        if ("sleep" !in run) Btn("Asleep", icon = "bed") { val h = LocalAppHour(w); start("k" to "sleep", "ca" to if (h >= 19 || h < 6) "night" else "nap") }; if ("pump" !in run) Btn("Pump", icon = "pump") { start("k" to "pump", "sd" to "B") }
        Btn("More", icon = "plus") { more = true } } }
    if (more) Sheet("What would you like to log?", { more = false }) { for (k in listOf("breast", "bottle", "pump", "milk", "diaper", "sleep", "wake", "act", "growth", "appt", "note", "rem", "hand")) Line(ICON[k], CareRules.KINDS.getValue(k), onClick = { more = false; open(Open(k)) }) } }
private fun LocalAppHour(w: Watcher) = java.util.Calendar.getInstance().apply { timeInMillis = w.client.care.now() }.get(java.util.Calendar.HOUR_OF_DAY)

@Composable fun LastCare(w: Watcher) { val app = LocalApp.current; val place = LocalPlace.current; val now = careNow(w); val c = w.client.care; val R = records(w)
    Panel(title = "Last care") { @Composable fun one(t: String, ic: String, vararg k: String) { val r = remember(R) { c.last(*k) }; Line(ic, t, r?.let { x -> val (a, b) = app.words.describe(x, now); app.words.ago(x.l("t"), now) + " · " + a + if (b.isEmpty()) "" else " · $b" } ?: "None recorded") }
        one("Feed", "bottle", "feed", "breast", "bottle"); one("Diaper", "diaper", "diaper"); one("Sleep", "bed", "sleep"); if (place.sec != "care") Btn("Open Care", icon = "heart") { place.sec = "care"; place.care = "today" } } }
@Composable private fun Today(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); val d = app.days; val a = d.startOf(now); val b = d.add(a, 1); val ins = remember { Insights(d) }
    Timers(w); Dock(w, open); LastCare(w)
    Panel(title = "Today so far") { val f = ins.feeds(R, a, b, now); val s = ins.sleep(R, a, b, now); val x = ins.diapers(R, a, b); Line("bottle", "${f.n} ${if (f.n == 1) "feed" else "feeds"}", listOfNotNull(if (f.bottleMl > 0) "${app.words.volume(f.bottleMl)} from bottles" else null, if (f.left + f.right > 0) "${Words.span(f.left + f.right)} breastfeeding" else null).joinToString(", ")); Line("bed", if (s.total == 0L) "No sleep recorded" else "${Words.span(s.total)} asleep (recorded)", if (s.naps > 0) "${s.naps} nap${if (s.naps == 1) "" else "s"}" else null); Line("diaper", "${x.n} ${if (x.n == 1) "diaper" else "diapers"}", if (x.n > 0) "${x.wet + x.mixed} wet, ${x.dirty + x.mixed} dirty" else null) }
    val due = R.filter { it.s("k") == "rem" && !it.b("dn") }.sortedBy { it.l("t") } + R.filter { it.s("k") == "appt" && it.l("t") > now }.sortedBy { it.l("t") }.take(3)
    if (due.isNotEmpty()) Panel(title = "Coming up") { for (r in due) if (r.s("k") == "rem" && w.client.can("log")) Acted(r.s("nm"), app.words.describe(r, now).second, "Done") { w.act { care.put(if (r.s("rp") == "day") CareRules.with(r, "t" to generateSequence(r.l("t")) { d.add(it, 1) }.first { it > now }) else CareRules.with(r, "dn" to true)) } } else Rec(w, r, now, open, true) }
    Panel(title = "Today’s entries") { val l = R.filter { it.l("t") in a until b && it.s("k") !in setOf("rem", "appt", "rtn", "milk") }.sortedByDescending { it.l("t") }; if (l.isEmpty()) Txt("Nothing logged today.", mute = true); for (r in l.take(40)) Rec(w, r, now, open) } }
@Composable private fun Feeding(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); val ins = remember { Insights(app.days) }; Timers(w, setOf("breast"))
    if (w.client.can("log")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Breastfeeding", icon = "plus", main = true) { open(Open("breast")) }; Btn("Bottle", icon = "plus") { open(Open("bottle")) } }
    Chart("Feeds each day", w) { a, b -> ins.feeds(R, a, b, now).n.let { it.toDouble() to "$it" } }; Chart("From bottles each day", w) { a, b -> ins.feeds(R, a, b, now).bottleMl.let { it to app.words.volume(it) } }
    Panel(title = "Recent") { val l = R.filter { it.s("k") in Insights.FEEDS }.sortedByDescending { it.l("t") }; if (l.isEmpty()) Txt("Nothing logged yet.", mute = true); for (r in l.take(20)) Rec(w, r, now, open, true) } }
@Composable private fun SleepTab(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); val ins = remember { Insights(app.days) }; NapCard(w)
    Kind(w, "sleep", "Sleep", open) { Chart("Sleep each day (recorded)", w) { a, b -> ins.sleep(R, a, b, now).total.let { it.toDouble() to if (it == 0L) "None" else Words.span(it) } }; Txt("Lullo shows sleep you log. It doesn’t work out whether your baby is asleep.", mute = true, small = true) } }
@Composable private fun DiaperTab(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val ins = remember { Insights(app.days) }; val now = careNow(w)
    val pale = R.any { it.s("k") == "diaper" && it.s("co") in setOf("red", "black", "pale") && it.l("t") > now - Days.DAY * 2 }
    Kind(w, "diaper", "Diaper", open) { if (pale) Banner("Red, black or white stools can need medical advice. Contact your baby’s doctor if you haven’t already.", false); Chart("Diapers each day", w) { a, b -> ins.diapers(R, a, b).n.let { it.toDouble() to "$it" } } } }
@Composable private fun GrowthTab(w: Watcher, open: (Open) -> Unit) = Kind(w, "growth", "Measurement", open) { val app = LocalApp.current; val R = records(w).filter { it.s("k") == "growth" }.sortedBy { it.l("t") }
    if (R.size > 1) Panel(title = "Change since the first entry") { for ((k, t) in listOf("wg" to "Weight", "ln" to "Length", "hc" to "Head")) { val v = R.mapNotNull { r -> r.n(k)?.let { r.l("t") to it } }; if (v.size > 1) { val f = { x: Double -> if (k == "wg") app.words.weight(x) else app.words.length(x) }; Line(null, t, "${f(v.first().second)} on ${app.days.short(v.first().first)}, ${f(v.last().second)} on ${app.days.short(v.last().first)}") } } }
    Txt("Lullo records measurements. It doesn’t judge them or show percentiles; ask your baby’s doctor.", mute = true, small = true) }
@Composable private fun ActivityTab(w: Watcher, open: (Open) -> Unit) { val R = records(w); val now = careNow(w); val app = LocalApp.current; val ins = remember { Insights(app.days) }; val run = R.any { it.s("k") == "act" && CareRules.running(it) && it.s("a") == "tummy" }
    if (!run && w.client.can("log")) Btn("Start tummy time", Modifier.fillMaxWidth(), "play") { w.act { care.put(obj("id" to "", "k" to "act", "a" to "tummy", "t" to care.now(), "e" to 0)) } }
    Kind(w, "act", "Activity", open) { Chart("Tummy time each day", w) { a, b -> ins.tummy(R, a, b, now).let { it.toDouble() to if (it == 0L) "None" else Words.span(it) } }; Panel(title = "Appointments and vaccinations") { if (w.client.can("log")) Btn("Add appointment", icon = "plus") { open(Open("appt")) }; for (r in R.filter { it.s("k") == "appt" }.sortedByDescending { it.l("t") }.take(10)) Rec(w, r, now, open, true) } } }

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun MilkTab(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); val can = w.client.can("log"); var use by remember { mutableStateOf<Pair<JsonObject, String>?>(null) }
    val l = R.filter { it.s("k") == "milk" && it.s("x").isEmpty() && (it.n("lf") ?: 0.0) > 0 }.sortedBy { app.words.milkGuide(it)?.by ?: 0 }
    if (can) Btn("Add stored milk", Modifier.fillMaxWidth(), "plus", main = true) { open(Open("milk")) }
    Panel(title = "In stock") { Txt("${app.words.volume(l.sumOf { it.n("lf") ?: 0.0 })} in ${l.size} ${if (l.size == 1) "container" else "containers"}", mute = true) }
    for (r in l) { val g = app.words.milkGuide(r); val id = r.s("id"); val st = r.s("st"); Panel(title = "${app.words.volume(r.n("lf"))} · ${Words.STORE[st]}") { Txt(listOf("Stored ${app.words.dateTime(r.l("pa").takeIf { it > 0 } ?: r.l("t"))}", r.s("lb"), r.s("lc")).filter { it.isNotEmpty() }.joinToString(" · "), mute = true, small = true)
        if (g != null) { val past = now > (if (g.late > 0) g.late else g.by); if (past) Banner("Past the guidance time", false); Txt("${g.text}. That is ${app.words.dateTime(g.by)}.", mute = true, small = true) }
        if (can) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Use") { use = r to "use" }; if (st == "freezer") Btn("Thaw") { w.act { care.milk(id, "thaw") } }; if (st == "room") Btn("Move to fridge") { w.act { care.milk(id, "move", to = "fridge") } }; if (st == "room" || st == "fridge") Btn("Freeze") { w.act { care.milk(id, "move", to = "freezer") } }; Btn("Discard", danger = true) { use = r to "discard" }; Btn("Edit", icon = "edit") { open(Open("milk", r)) } } } }
    Txt("Guidance is from the CDC. Lullo can’t tell whether milk is safe; when in doubt, throw it out.", mute = true, small = true)
    use?.let { (r, a) -> var v by remember { mutableStateOf(amount(app.words, r.n("lf"))) }; Sheet(if (a == "use") "Use milk" else "Discard milk", { use = null }) { Field("Amount (${unit(app.words)})", v, number = true) { v = it }; val ml = toMl(app.words, v); val ok = ml != null && ml > 0 && ml <= (r.n("lf") ?: 0.0) + .5; if (!ok) Txt("Enter up to ${app.words.volume(r.n("lf"))}.", color = roles.warnT); Btn(if (a == "use") "Use" else "Discard", Modifier.fillMaxWidth(), main = true, enabled = ok) { w.act { care.milk(r.s("id"), a, minOf(ml!!, r.n("lf") ?: 0.0)) }; use = null } } } }
@Composable private fun Handoff(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); if (w.client.can("log")) Btn("Write a handoff note", Modifier.fillMaxWidth(), "plus", main = true) { open(Open("hand")) }; LastCare(w)
    Panel(title = "Notes") { val l = R.filter { it.s("k") == "hand" }.sortedByDescending { it.l("t") }; if (l.isEmpty()) Txt("No handoff notes yet.", mute = true); for (r in l.take(10)) { Rec(w, r, now, open, true); val mine = r.a("ak").any { x -> (x as? kotlinx.serialization.json.JsonArray)?.let { (it[0] as? JsonPrimitive)?.content } == w.client.name } || r.s("by") == w.client.name; if (!mine && w.client.can("log")) Btn("I’ve read this", icon = "check") { w.act { care.acknowledge(r.s("id")) } } } }; if (w.client.can("duty")) Txt("On duty: ${w.state.info?.s("dutyName")?.ifEmpty { "no one" } ?: "unknown"}. Change it on Home.", mute = true) }
@Composable private fun Routines(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); val l = R.filter { it.s("k") == "rtn" }.sortedBy { it.i("tm") }; val can = w.client.can("log"); val z = app.prefs.snooze
    if (can) Btn("Add a routine", Modifier.fillMaxWidth(), "plus", main = true) { open(Open("rtn")) }
    Panel(title = "Routines") { if (l.isEmpty()) Txt("No routines yet. A routine is a time of day Lullo can remind you about.", mute = true); for (r in l) Rec(w, r, now, open) }
    if (app.prefs.insights) for (s in remember(R) { Insights(app.days).suggest(R, now) }) if (z.l(s.category) < now) Panel(title = "Suggestion", badge = "Estimated") { Txt("${Words.ROUTINE[s.category]} around ${app.words.clock(s.minute.toDouble())}, from ${s.n} recent entries."); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (can) Btn("Review", main = true) { open(Open("rtn", preset = mapOf("nm" to Words.ROUTINE[s.category], "ca" to s.category, "tm" to s.minute))) }; Btn("Later") { app.prefs.set("snooze", JsonObject(z + (s.category to JsonPrimitive(now + 3 * Days.DAY)))) }; Btn("Dismiss") { app.prefs.set("snooze", JsonObject(z + (s.category to JsonPrimitive(now + 3650 * Days.DAY)))) } } } }
@Composable private fun History(w: Watcher, open: (Open) -> Unit) { val app = LocalApp.current; val R = records(w); val now = careNow(w); var k by remember { mutableStateOf("") }; var q by remember { mutableStateOf("") }; var n by remember { mutableIntStateOf(50) }
    val kinds = R.map { it.s("k") }.toSet(); Choice(null, listOf("" to "All") + CareRules.KINDS.filterKeys { it in kinds }.map { it.key to it.value }, k) { k = it; n = 50 }; Field("Search", q) { q = it; n = 50 }
    val l = remember(R, k, q) { R.filter { r -> (k.isEmpty() || r.s("k") == k) && (q.isBlank() || app.words.describe(r, now).let { "${it.first} ${it.second} ${r.s("by")}" }.contains(q.trim(), true)) }.sortedByDescending { it.l("t") } }
    Panel(title = "${l.size} ${if (l.size == 1) "entry" else "entries"}") { var day = ""; for (r in l.take(n)) { val d = app.days.short(r.l("t")); if (d != day) { day = d; Txt(d, Modifier.padding(top = 6.dp).semantics { heading() }, bold = true) }; Rec(w, r, now, open) }; if (l.size > n) Btn("Show more") { n += 100 } } }

// ---- estimates and summaries ----
@Composable fun NapCard(w: Watcher) { val app = LocalApp.current; if (!app.prefs.nap) return; val R = records(w); val now = careNow(w); val n = remember(R, now, app.prefs.shift) { Insights(app.days).nap(R, now, app.prefs.shift) }
    Panel(title = "Next nap", badge = "Estimated") { if (n.learning) Txt("Learning your routine: ${n.n} of ${Insights.NEED} awake times recorded, on ${n.days} of 3 days.", mute = true) else { if (n.nextFrom > 0) Txt("Usually between ${app.words.time(n.nextFrom)} and ${app.words.time(n.nextTo)}", bold = true) else Txt(if (n.nightWaking) "Awake in the night: no nap estimate until morning." else "No estimate right now.", mute = true); Txt("From ${n.n} recorded awake times of ${Words.span(n.lo.toLong())} to ${Words.span(n.hi.toLong())}. Confidence: ${n.confidence}. Watch your baby, not the clock.", mute = true, small = true) } } }
/** While crying is detected: what was logged last. Facts, never a reason. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ContextCard(w: Watcher) { val app = LocalApp.current; val s = w.state; if (!app.prefs.context || s.lost || s.tone != "cry" && s.tone != "fuss") return; val now = careNow(w); val c = w.client.care; val R = records(w)
    Panel(title = "While you check", badge = "Recorded", tone = roles.warn) { for ((t, k) in listOf("Last feed" to arrayOf("feed", "breast", "bottle"), "Last diaper" to arrayOf("diaper"))) { val r = remember(R) { c.last(*k) }; Txt("$t: " + (r?.let { app.words.ago(it.l("t"), now) } ?: "none recorded")) }
        val sl = remember(R) { c.last("sleep") }; if (sl != null) Txt("Last sleep: " + if (CareRules.running(sl)) "logged as asleep" else "ended ${app.words.ago(sl.l("e").coerceAtLeast(sl.l("t")), now)}"); Txt("This is what was logged, not the reason for crying.", mute = true, small = true) } }
@Composable private fun InsightsTab(w: Watcher) { val app = LocalApp.current; val p = app.prefs; val R = records(w); val now = careNow(w); val d = app.days; val ins = remember { Insights(d) }; NapCard(w)
    val (bed, wake) = remember(R, now / 600000) { ins.bedtime(R, now) }; Panel(title = "Nights", badge = "Estimated") { for ((t, u) in listOf("Bedtime" to bed, "Morning waking" to wake)) Line("clock", t, if (u.learning) "Learning: ${u.n} of 4 nights recorded" else "Usually ${app.words.clock(u.lo)} to ${app.words.clock(u.hi)}, from ${u.n} nights. Confidence: ${u.confidence}") }
    val t0 = d.add(d.startOf(now), 1); val a = remember(R, t0) { ins.period(R, d.add(t0, -7), t0, now) }; val b = remember(R, t0) { ins.period(R, d.add(t0, -14), d.add(t0, -7), now) }
    Panel(title = "Sleep, last 7 days", badge = "Recorded") { if (a.recorded == 0) Txt("No sleep recorded in the last 7 days.", mute = true) else { val was = { x: Double -> if (b.recorded > 0) ", week before ${Words.span(x.toLong())}" else "" }; Line("bed", "${Words.span(a.total.toLong())} a day", "On ${a.recorded} of 7 days with sleep recorded${was(b.total)}"); Line(null, "Naps ${Words.span(a.nap.toLong())}, nights ${Words.span(a.night.toLong())}", "Average nap ${Words.span(a.averageNap.toLong())}; longest sleep ${Words.span(a.longest)}"); a.wakings?.let { Line(null, "Night wakings: ${Words.number(it, 1)} a night", null) } } }
    if (p.sooth) { val s = remember(R, now / 600000) { ins.soothing(R, now) }; Panel(title = "Soothing sounds, 30 days", badge = "Detected") { if (s.isEmpty()) Txt("No sounds played in the last 30 days.", mute = true); for (x in s) Line("music", "${x.item.name}: ${x.n} ${if (x.n == 1) "time" else "times"}", "about ${Words.span(x.average.toLong())} each" + (x.settled?.let { "; crying usually ended ${Words.span(it.toLong())} after it started" } ?: "") + if (x.helped > 0) "; you noted it helped ${x.helped} times" else ""); Txt("Crying may have stopped for other reasons. This is not causation.", mute = true, small = true) } } }
@Composable private fun Reports(w: Watcher) { val app = LocalApp.current; val hands = LocalHands.current; val R = records(w); val now = careNow(w); var back by remember { mutableIntStateOf(0) }; val ins = remember { Insights(app.days) }; val r = remember(R, back, app.days.startOf(now)) { ins.weekly(R, now, back) }; val d = app.days; val who = w.client.care.babies.takeIf { it.size > 1 }?.firstOrNull { it.id == w.client.care.baby }?.name
    val head = "${d.short(r.from)} to ${d.short(d.add(r.to, -1))}"; val rows = ins.rows.map { (k, t, u) -> listOf(t, ins.show(u, r.now.getValue(k), app.words), ins.show(u, r.before.getValue(k), app.words), ins.show(u, r.average.getValue(k), app.words, 1)) }
    Panel(title = "Weekly report") { Row(verticalAlignment = Alignment.CenterVertically) { IconButton({ back++ }, enabled = back < 26) { Ic("back", label = "Week before") }; Txt(head, Modifier.weight(1f)); IconButton({ back-- }, enabled = back > 0) { Ic("chev", label = "Week after") } }
        for (x in rows) Column(Modifier.fillMaxWidth().semantics(true) {}) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Txt(x[0], Modifier.weight(1f)); Txt(x[1], bold = true) }; Txt("week before ${x[2]}, 4-week average ${x[3]}", mute = true, small = true) }; Txt("Counts what was logged or detected. Missing entries lower the numbers.", mute = true, small = true) }
    Panel(title = "Take it with you") { fun e(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        Btn("Print or save as PDF", Modifier.fillMaxWidth(), "share") { hands.print("Lullo care report", "<html><head><meta charset=utf-8><style>body{font:14px sans-serif;margin:24px}td,th{text-align:left;padding:4px 12px 4px 0;border-bottom:1px solid #ccc}</style></head><body><h1>Care report${who?.let { ": " + e(it) } ?: ""}</h1><p>${e(head)}</p><table><tr><th></th><th>This week</th><th>Week before</th><th>4-week average</th></tr>" + rows.joinToString("") { x -> "<tr>" + x.joinToString("") { "<td>${e(it)}</td>" } + "</tr>" } + "</table><p>Made on this phone from entries caregivers logged and sounds the nursery detected. Not a medical record. Lullo is not a medical device and does not monitor breathing.</p></body></html>") }
        Btn("Share all entries as a spreadsheet", Modifier.fillMaxWidth(), "share") { hands.share("lullo-care-${d.iso(now)}.csv", "text/csv", app.words.csv(R, now)) }; Txt("The file is made on this phone and holds private care details. Lullo doesn’t send it anywhere; you choose where it goes.", mute = true, small = true) } }
