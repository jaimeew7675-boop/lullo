package app.lullo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lullo.Clock
import app.lullo.Watcher
import app.lullo.core.*

/** A dark bedside clock with the nursery's state. Warnings are never dimmed. */
@Composable fun Nightstand(w: Watcher, close: () -> Unit) { val app = LocalApp.current; val hands = LocalHands.current; val p = app.prefs; val s = w.state; var menu by remember { mutableStateOf(false) }; var touched by remember { mutableLongStateOf(app.now) }; BackHandler(onBack = close)
    val trouble = s.tone == "cry" || s.lost || s.warnings.isNotEmpty(); val dim = if (trouble) 1f else if (p.autoDim && app.now - touched > 30000) minOf(p.standDim, 25) / 100f else p.standDim / 100f
    DisposableEffect(Unit) { hands.full(true); onDispose { hands.full(false); hands.bright(null) } }; LaunchedEffect(trouble) { hands.bright(if (trouble) null else .02f) }
    val view = androidx.compose.ui.platform.LocalView.current; DisposableEffect(Unit) { val was = view.keepScreenOn; view.keepScreenOn = true; onDispose { view.keepScreenOn = was } }
    Box(Modifier.fillMaxSize().background(Fixed.black).quiet { touched = Clock.now(); menu = !menu }.safeDrawingPadding().padding(20.dp)) {
        Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            if (trouble) Column(Modifier.widthIn(max = 520.dp), Arrangement.spacedBy(8.dp)) { if (s.tone == "cry") Banner("Crying in the nursery") else if (s.lost) Banner("Lost connection to the nursery. Check on your baby."); for (x in s.warnings) Banner(x, false) }
            Column(Modifier.alpha(dim), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Text(app.words.time(app.now), color = Fixed.clock, fontFamily = Serif, fontSize = 72.sp, lineHeight = 78.sp, maxLines = 1, softWrap = false)
                Text(s.word, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, when (s.tone) { "cry", "off" -> Fixed.rose; "fuss", "warn" -> Fixed.warn; "quiet" -> Fixed.calm; else -> Fixed.dim }, style = MaterialTheme.typography.titleLarge)
                val l = p.stand; if (l == "meter" || l == "full") Meter(w.levels.toList(), s.cry, Modifier.width(280.dp), dim = true); if (l == "video" || l == "full") Live(w, Modifier.widthIn(max = 420.dp).aspectRatio(16f / 9))
                if (l != "minimal" && w.client.can("hist")) { val c = w.client.care; val f = remember(w.diary) { c.last("feed", "breast", "bottle") }; val d = remember(w.diary) { c.last("diaper") }; val ago = { r: kotlinx.serialization.json.JsonObject? -> r?.let { app.words.ago(it.l("t"), c.now()) } ?: "none recorded" }; Dim("Last feed ${ago(f)}"); Dim("Last diaper ${ago(d)}") }
                if (l != "minimal") { s.info?.o("play")?.let { x -> Words.item(x.s("k"))?.let { Dim("Playing ${it.name}") } }; val d = s.info?.s("dutyName") ?: ""; if (d.isNotEmpty()) Dim("On duty: $d") }
            }
        }
        if (menu) Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).clip(RoundedCornerShape(20.dp)).background(roles.p1).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Choice("Show", listOf("status" to "Status", "meter" to "Sound", "video" to "Video", "full" to "Everything", "minimal" to "Clock"), p.stand) { p.set("stand", it) }; Slide("Brightness", "${p.standDim}%", p.standDim, 15..100) { p.set("dim", it) }; Switched("Dim after 30 seconds", null, p.autoDim) { p.set("autoDim", it) }; Btn("Close Nightstand", Modifier.fillMaxWidth(), main = true, onClick = close) }
    } }
@Composable private fun Dim(t: String) = Text(t, color = Fixed.dim, style = MaterialTheme.typography.bodyMedium)

/** Every camera at once. Each keeps its own connection, state and alarms; one is heard at a time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Cameras() { val app = LocalApp.current; val l = app.watchers.filter { it.watching }; val p = app.prefs; val close = { app.grid = false }; BackHandler(onBack = close)
    BoxWithConstraints(Modifier.fillMaxSize().background(roles.bg).safeDrawingPadding()) { val wide = maxWidth > maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Title("All cameras"); Btn("Close", onClick = close) }
            Choice(null, listOf("grid" to "Grid", "split" to "Side by side", "focus" to "Focus"), p.layout) { p.set("grid", it) }
            @Composable fun tile(w: Watcher, m: Modifier) { val s = w.state; val bad = s.tone == "cry" || s.lost
                Column(m.clip(RoundedCornerShape(18.dp)).background(roles.p1).border(if (bad) 3.dp else 1.dp, if (bad) roles.rose else roles.line, RoundedCornerShape(18.dp)).padding(8.dp), Arrangement.spacedBy(8.dp)) {
                    Live(w, Modifier.fillMaxWidth().aspectRatio(16f / 9)); Column(Modifier.semantics(true) { liveRegion = if (bad) LiveRegionMode.Assertive else LiveRegionMode.Polite }) { Txt(p.camera(w.slot), mute = true, small = true); Text(s.word, color = toneColor(s.tone, roles), style = MaterialTheme.typography.titleLarge); for (x in s.warnings.take(2)) Txt(x, small = true, color = roles.warnT) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Open", icon = "video") { app.look(w.slot); app.grid = false }; val on = w.listening && app.current == w.slot; Btn(if (on) "Mute" else "Listen", icon = if (on) "mute" else "ear") { if (on) w.listen(false) else { app.look(w.slot); w.listen(true) } } } } }
            when { p.layout == "focus" -> { val c = l.firstOrNull { it.slot == app.current } ?: l.first(); tile(c, Modifier.fillMaxWidth()); for (x in l) if (x !== c) tile(x, Modifier.fillMaxWidth(if (wide) .5f else 1f)) }
                p.layout == "split" || wide -> l.chunked(2).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { r.forEach { tile(it, Modifier.weight(1f)) }; if (r.size == 1) Spacer(Modifier.weight(1f)) } }
                else -> l.forEach { tile(it, Modifier.fillMaxWidth()) } }
            Safety()
        } }
}
