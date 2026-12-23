package app.lullo.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lullo.*
import app.lullo.core.*

/** The screens' own place in the app; moving around never touches the connection. */
class Place(start: String) { var sec by mutableStateOf(start); var care by mutableStateOf("today"); var full by mutableStateOf(false); var stand by mutableStateOf(false); var pic by mutableStateOf(false); val zoom = Zoom() }
class Zoom { var by by mutableFloatStateOf(1f); var at by mutableStateOf(Offset.Zero); fun set(s: Float, o: Offset, w: Float, h: Float) { by = s.coerceIn(1f, 4f); val mx = w * (by - 1) / 2; val my = h * (by - 1) / 2; at = Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my)) } }
val LocalPlace = staticCompositionLocalOf { Place("home") }
private val SECTIONS = listOf(Triple("home", "Home", "home"), Triple("monitor", "Monitor", "video"), Triple("soothe", "Soothe", "music"), Triple("care", "Care", "heart"), Triple("settings", "Settings", "sliders"))

@Composable fun Caregiver(w: Watcher) { val app = LocalApp.current; val hands = LocalHands.current; val place = remember(w.slot) { Place(app.prefs.start) }; val talk = rememberTalk(w)
    CompositionLocalProvider(LocalPlace provides place) {
        if (place.stand) return@CompositionLocalProvider CompositionLocalProvider(LocalRoles provides Midnight) { Nightstand(w) { place.stand = false } }
        if (place.full) { DisposableEffect(Unit) { hands.full(true); onDispose { hands.full(false) } }; BackHandler { place.full = false }; return@CompositionLocalProvider FullPicture(w, talk) { place.full = false } }
        BackHandler(place.sec != "home") { place.sec = "home" }
        // one page that moves between the layouts: turning the phone, resizing the window or larger text must never close a form or lose what was typed
        val page = remember(w) { movableContentOf { Section(w) } }
        BoxWithConstraints(Modifier.fillMaxSize().background(roles.bg).safeDrawingPadding()) { val low = LocalConfiguration.current.screenHeightDp < 480; val big = LocalDensity.current.fontScale >= 1.6f; val wide = !low && maxWidth >= (if (big) 1000.dp else 840.dp); val tall = maxHeight; val video = place.sec == "home" || place.sec == "monitor"
            if (wide) Row(Modifier.fillMaxSize()) { Rail(w); Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) { Stage(w, talk); Status(w); Tools(w, talk) }; Box(Modifier.weight(1f)) { page() } }
            // a phone on its side: the picture stays beside the page
            else if (low) Row(Modifier.fillMaxSize()) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(8.dp)) { Stage(w, talk); Status(w); Tools(w, talk) }; Column(Modifier.weight(1f)) { Box(Modifier.weight(1f)) { page() }; Tabs() } }
            else Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) {
                    // very large text: the picture and alarms stay, the rest scrolls with the page, so nothing is squeezed away
                    if (video && big) { Column(Modifier.padding(12.dp, 8.dp), Arrangement.spacedBy(8.dp)) { Alarms(w); Stage(w, talk, Modifier.heightIn(max = tall * .36f)) }; Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalLead provides { Status(w, false); Tools(w, talk) }) { page() } } }
                    else if (video) { Column(Modifier.padding(12.dp, 8.dp), Arrangement.spacedBy(8.dp)) { Stage(w, talk, Modifier.heightIn(max = tall * .36f)); Status(w); Tools(w, talk) }; Box(Modifier.weight(1f)) { page() } }
                    else { Bar(w, talk); Box(Modifier.weight(1f)) { page() } } }
                Tabs() }
        }
        Snack(w)
        if (place.pic) Sheet("Picture", { place.pic = false }) { PictureSettings(w, place.zoom); Btn("Float over other apps", Modifier.fillMaxWidth(), "layout") { place.pic = false; hands.pip() } }
    }
}
@Composable private fun Snack(w: Watcher) { val app = LocalApp.current; val n = w.note ?: return; if (app.now - n.first > 5000) return
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 84.dp, start = 16.dp, end = 16.dp), Alignment.BottomCenter) { Txt(n.second, Modifier.clip(RoundedCornerShape(14.dp)).background(roles.p2).border(1.dp, roles.line, RoundedCornerShape(14.dp)).padding(16.dp, 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) } }

@Composable private fun Section(w: Watcher) { val place = LocalPlace.current
    when (place.sec) { "monitor" -> Monitor(w); "soothe" -> Soothe(w); "care" -> CareScreen(w); "settings" -> Settings(w); else -> Home(w) } }
/** With very large text, the state and its buttons scroll at the top of the page. */
private val LocalLead = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }
/** A section's own scrolling column. */
@Composable fun Scroll(body: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp, 8.dp, 12.dp, 24.dp), Arrangement.spacedBy(12.dp)) { LocalLead.current?.invoke(); body() }

/** The five names always fit in full: like the phone's own bars, they stop growing at 1.4 times. The icons carry the same names for a screen reader. */
@Composable private fun Tabs() { val p = LocalPlace.current; val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1.4f))) { Row(Modifier.fillMaxWidth().background(roles.p1).selectableGroup()) { for ((k, t, i) in SECTIONS) { val on = p.sec == k; Column(Modifier.weight(1f).heightIn(min = 60.dp).selectable(on, role = Role.Tab) { p.sec = k }.padding(vertical = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) { val c = if (on) roles.glowT else roles.mute; Ic(i, c, 24.dp); Text(t, color = c, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } } } } }
@Composable private fun Rail(w: Watcher) { val p = LocalPlace.current
    Column(Modifier.fillMaxHeight().width(168.dp).background(roles.p1).verticalScroll(rememberScrollState()).padding(12.dp).selectableGroup(), Arrangement.spacedBy(6.dp)) { Sub(LocalApp.current.prefs.camera(w.slot), Modifier.padding(6.dp, 10.dp))
        for ((k, t, i) in SECTIONS) { val on = p.sec == k; Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) roles.p2 else roles.p1).selectable(on, role = Role.Tab) { p.sec = k }.padding(12.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { val c = if (on) roles.glowT else roles.mute; Ic(i, c); Text(t, color = c, style = MaterialTheme.typography.labelLarge) } } } }

// ---- the live picture ----
@Composable fun Live(w: Watcher, m: Modifier = Modifier, zoom: Zoom? = null, state: PictureState = remember(w) { PictureState() }) { val app = LocalApp.current; val s = w.state; val media = w.media
    Box(m.clip(RoundedCornerShape(16.dp)).background(Fixed.black).clipToBounds(), Alignment.Center) {
        val zm = if (zoom == null) Modifier else Modifier.pointerInput(zoom) { detectTransformGestures { _, pan, z, _ -> zoom.set(zoom.by * z, zoom.at + pan, size.width.toFloat(), size.height.toFloat()) } }.graphicsLayer { scaleX = zoom.by; scaleY = zoom.by; translationX = zoom.at.x; translationY = zoom.at.y }
        if (media != null) Picture(media.screen, { media.egl }, Modifier.aspectRatio(state.ratio).then(zm), state, app.prefs.bright(w.slot), app.prefs.contrast(w.slot))
        val say = when { s.lost -> "Lost connection. Trying again…"; s.link != Link.CONNECTED -> s.message; app.prefs.quality(w.slot) == "audio" -> "Audio only. The picture is off to save data."; s.info?.b("video") == false -> "Sound only: the nursery has no camera."; s.health?.i("cam") == 2 -> "Camera unavailable"; !s.live && !s.frozen -> "Waiting for the picture…"; else -> "" }
        if (say.isNotEmpty()) Box(Modifier.fillMaxSize().background(Fixed.scrim).padding(16.dp), Alignment.Center) { Text(say, color = Fixed.ink, style = MaterialTheme.typography.titleMedium) }
        Row(Modifier.align(Alignment.TopStart).padding(8.dp), Arrangement.spacedBy(6.dp)) { if (s.live) Over("Live", Fixed.calm) else if (say.isEmpty() || s.frozen || s.lost) Over("Not live", Fixed.warn) }
    } }
@Composable private fun Over(t: String, dot: androidx.compose.ui.graphics.Color) = Row(Modifier.clip(CircleShape).background(Fixed.scrim).padding(10.dp, 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(CircleShape).background(dot)); Text(t, color = Fixed.ink, style = MaterialTheme.typography.labelSmall) }
@Composable private fun Stage(w: Watcher, talk: Talk, m: Modifier = Modifier) = Live(w, m.fillMaxWidth().aspectRatio(16f / 9).testTag("picture"), LocalPlace.current.zoom, talk.picture)

/** The state in words, how loud the room is, and anything wrong. */
@Composable private fun Alarms(w: Watcher) { val s = w.state; if (s.tone == "cry") Banner("Crying in the nursery") else if (s.lost) Banner("Lost connection to the nursery. Check on your baby.") }
@Composable fun Status(w: Watcher, alarms: Boolean = true) { val app = LocalApp.current; val s = w.state
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (alarms) Alarms(w)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Word(s); Txt(when { s.lost -> "Last heard ${app.words.time(s.lastSeen)}"; s.link == Link.CONNECTED && s.since > 0 -> "since ${app.words.time(s.since)}"; else -> s.message }, mute = true, small = true) }
            if (s.link == Link.CONNECTED && app.now - s.levelAt > 4000) Txt("No sound data", mute = true, small = true) else Meter(w.levels.toList(), s.cry, Modifier.width(150.dp)) }
        for (x in s.warnings) Banner(x, false)
    } }
@Composable private fun Word(s: app.lullo.core.State) = Text(s.word, Modifier.semantics { liveRegion = LiveRegionMode.Polite; heading() }, toneColor(s.tone, roles), style = MaterialTheme.typography.titleLarge)

class Talk(val on: () -> Unit, val off: () -> Unit, val picture: PictureState)
@Composable private fun rememberTalk(w: Watcher): Talk { val ctx = LocalContext.current; val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> w.note = Clock.now() to if (ok) "Microphone allowed. Hold Talk again to speak." else "Lullo needs the microphone to talk to the nursery." }
    return remember(w) { Talk({ if (Permissions.has(ctx, Manifest.permission.RECORD_AUDIO)) w.act { talk(true) } else ask.launch(Manifest.permission.RECORD_AUDIO) }, { w.act { talk(false) } }, PictureState()) } }
/** Hold to talk. With a screen reader or switch it turns on and off instead, since holding isn't possible there. */
@Composable fun TalkBtn(w: Watcher, talk: Talk, m: Modifier = Modifier) { val on = w.state.talking; val r = roles; if (!w.client.can("talk")) return
    DisposableEffect(w) { onDispose { if (w.client.talking) talk.off() } }
    Column(m.heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(if (on) r.rose else r.glow).pointerInput(w) { detectTapGestures(onPress = { talk.on(); tryAwaitRelease(); talk.off() }) }
        .clearAndSetSemantics { contentDescription = "Talk"; role = Role.Button; stateDescription = if (on) "Talking" else "Off"; onClick("Start or stop talking") { if (w.client.talking) talk.off() else talk.on(); true } }.padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) { val c = if (on) r.onRose else r.onGlow; Ic("mic", c); Text(if (on) "Talking" else "Hold to talk", Modifier.padding(top = 3.dp), c, style = MaterialTheme.typography.labelSmall, maxLines = 1) } }
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Tools(w: Watcher, talk: Talk) { val place = LocalPlace.current; val hands = LocalHands.current; val ctx = LocalContext.current
    val roomy = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / androidx.compose.ui.platform.LocalDensity.current.fontScale >= 340
    if (!roomy) TalkBtn(w, talk, Modifier.fillMaxWidth())
    val buttons: @Composable (Modifier) -> Unit = { m -> IconBtn(if (w.listening) "ear" else "mute", if (w.listening) "Sound" else "Muted", m, w.listening) { w.listen(!w.listening) }
        IconBtn("snap", "Photo", m) { if (!w.state.live) w.note = Clock.now() to "There is no live picture to save." else talk.picture.photo { b -> val t = Clock.now(); w.note = t to if (b != null && savePhoto(ctx, b, t)) "Saved in Pictures, Lullo. If your gallery backs up photos, this one is backed up too." else "The photo couldn’t be saved." } }
        IconBtn("sun", "Picture", m) { place.pic = true }; IconBtn("full", "Full", m) { place.full = true } }
    if (roomy) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { TalkBtn(w, talk, Modifier.weight(1.6f)); buttons(Modifier.weight(1f)) } else FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { buttons(Modifier.widthIn(min = 72.dp)) } }
@Composable private fun PictureSettings(w: Watcher, z: Zoom) { val app = LocalApp.current; val s = w.state; val k = w.slot
    Txt("Zoom ${"%.1f".format(z.by)}×", bold = true); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Closer", icon = "plus") { z.set(z.by + .5f, z.at, 1000f, 560f) }; Btn("Wider") { z.set(z.by - .5f, z.at, 1000f, 560f) }; Btn("Whole room") { z.set(1f, Offset.Zero, 1f, 1f) } }
    if (z.by > 1f) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((t, x, y) in listOf(Triple("Left", 80f, 0f), Triple("Right", -80f, 0f), Triple("Up", 0f, 60f), Triple("Down", 0f, -60f))) Btn(t) { z.set(z.by, z.at + Offset(x, y), 1000f, 560f) } }
    Slide("Brightness", "${app.prefs.bright(k)}%", app.prefs.bright(k), 50..250) { app.prefs.set("vb$k", it) }; Slide("Contrast", "${app.prefs.contrast(k)}%", app.prefs.contrast(k), 50..200) { app.prefs.set("vc$k", it) }
    Txt("These change only what you see here. They don’t light the room.", mute = true, small = true)
    Btn("Reset") { app.prefs.set("vb$k", null); app.prefs.set("vc$k", null) }
    if (w.client.can("ctl") && (s.info?.i("cams") ?: 0) > 1) Btn("Switch the nursery’s camera", icon = "flip") { w.act { switchCamera() } }
}
/** The compact bar that stays on every other section, so the state is always in view. */
@Composable private fun Bar(w: Watcher, talk: Talk) { val s = w.state; val place = LocalPlace.current; val app = LocalApp.current
    Column(Modifier.padding(12.dp, 8.dp), Arrangement.spacedBy(8.dp)) { if (s.tone == "cry") Banner("Crying in the nursery") else if (s.lost) Banner("Lost connection to the nursery. Check on your baby.")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(roles.p1).border(1.dp, roles.line, RoundedCornerShape(16.dp)).padding(8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = "Show the picture", role = Role.Button) { place.sec = "monitor" }.padding(4.dp), Arrangement.Center) { Word(s); Txt(if (s.warnings.isNotEmpty()) s.warnings[0] else app.prefs.camera(w.slot), mute = true, small = true, lines = 1) }; TalkBtn(w, talk, Modifier.widthIn(min = 112.dp)) } } }
@Composable private fun FullPicture(w: Watcher, talk: Talk, close: () -> Unit) { val s = w.state
    Box(Modifier.fillMaxSize().background(Fixed.black)) { Live(w, Modifier.fillMaxSize(), LocalPlace.current.zoom, talk.picture)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Fixed.scrim).safeDrawingPadding().padding(16.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text(s.word, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, when (s.tone) { "cry", "off" -> Fixed.rose; "fuss", "warn" -> Fixed.warn; else -> Fixed.ink }, style = MaterialTheme.typography.titleLarge); TalkBtn(w, talk, Modifier.widthIn(min = 120.dp)); Btn("Close", onClick = close) } } }
/** Picture-in-picture: the picture and the state word, nothing to tap. */
@Composable fun SmallPicture(w: Watcher) { val s = w.state; Box(Modifier.fillMaxSize().background(Fixed.black)) { Live(w, Modifier.fillMaxSize()); Text(s.word, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(if (s.tone == "cry" || s.lost) roles.rose else Fixed.scrim).padding(6.dp), if (s.tone == "cry" || s.lost) roles.onRose else Fixed.ink, style = MaterialTheme.typography.labelMedium) } }

// ---- Home ----
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Home(w: Watcher) { val app = LocalApp.current; val place = LocalPlace.current; val s = w.state; val p = app.prefs; var custom by remember { mutableStateOf(false) }
    Scroll {
        if (w.client.can("hist")) ContextCard(w)
        for (k in p.order) if (k !in p.hidden) when (k) {
            "quick" -> Panel(title = "Quick actions") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (w.client.can("ctl")) { val pl = s.info?.o("play"); if (pl != null) Btn("Stop sound", icon = "stop") { w.act { stopSound() } } else for (f in p.favourites.ifEmpty { listOf("shush", "white") }.take(3)) Words.item(f)?.let { i -> Btn(i.name, icon = "play") { w.act { sound(i.kind, i.k) } } } }
                if (w.client.can("log")) { Btn("Diaper", icon = "diaper") { place.sec = "care"; place.care = "diaper" }; Btn("Feed", icon = "bottle") { place.sec = "care"; place.care = "feed" } }; Btn("Nightstand", icon = "moon") { place.stand = true }; if (app.watchers.count { it.watching } > 1) Btn("All cameras", icon = "grid") { app.grid = true } } }
            "care" -> if (w.client.can("hist")) LastCare(w)
            "alerts" -> Panel(title = "Recent alerts") { val l = (s.events.filter { it.second != "quiet" }.map { it.first to (Words.STATE[it.second] ?: "") } + s.moves.map { it to "Movement" }).sortedByDescending { it.first }.take(5); if (!w.client.can("hist")) Txt("This phone’s role doesn’t include history.", mute = true) else if (l.isEmpty()) Txt("Nothing in the last 24 hours.", mute = true); for ((t, x) in l) Line(if (x == "Movement") "move" else "bell", x, app.words.dateTime(t)) }
            "sound" -> Panel(title = "Soothing") { NowPlaying(w); Btn("Open Soothe", icon = "music") { place.sec = "soothe" } }
            "health" -> Panel(title = "Nursery and connection") { Health(w) }
            "ins" -> if (w.client.can("hist") && p.insights) NapCard(w)
            "duty" -> if (w.client.can("duty")) Panel(title = "On duty") { val d = s.info?.s("duty") ?: ""; val mine = d == w.client.me; Txt(if (d.isEmpty()) "No one. Every phone chimes for crying." else if (mine) "This phone. Other phones stay quiet for the first 3 minutes of crying." else "${s.info?.s("dutyName")}. This phone stays quiet for the first 3 minutes of crying.", mute = true); Btn(if (mine) "Hand over" else "Take over", icon = "users") { w.act { duty(!mine) } } }
        }
        Btn("Customise Home", icon = "layout") { custom = true }; Safety()
    }
    if (custom) Sheet("Customise Home", { custom = false }) { val o = p.order; for ((i, k) in o.withIndex()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.weight(1f)) { Switched(Prefs.CARDS.getValue(k), null, k !in p.hidden) { on -> p.set("hidden", (if (on) p.hidden - k else p.hidden + k).toList()) } }
        fun move(d: Int) { val l = o.toMutableList(); l.add(i + d, l.removeAt(i)); p.set("order", l) }; IconButton({ move(-1) }, enabled = i > 0) { Ic("up", label = "Move ${Prefs.CARDS[k]} up") }; IconButton({ move(1) }, enabled = i < o.size - 1) { Ic("down", label = "Move ${Prefs.CARDS[k]} down") } } }
}
@Composable fun NowPlaying(w: Watcher) { val app = LocalApp.current; val pl = w.state.info?.o("play"); val it = pl?.let { Words.item(it.s("k")) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Column(Modifier.weight(1f)) { Txt(it?.name ?: "Nothing playing", bold = true); if (pl != null) Txt(listOfNotNull(if (pl.b("auto")) "started by auto-soothe" else null, if (pl.l("end") > 0) "until ${app.words.time(pl.l("end"))}" else "until you stop it").joinToString(", "), mute = true, small = true) }; if (it != null && w.client.can("ctl")) Btn("Stop", icon = "stop") { w.act { stopSound() } } } }
@Composable private fun Health(w: Watcher) { val s = w.state; val h = s.health; val ok = s.link == Link.CONNECTED
    if (!ok || h == null) return Txt(if (s.lost) "Not connected. Nothing here is live." else "Checking…", mute = true)
    fun word(v: Int) = when (v) { 1 -> "Working"; 2 -> "Stopped"; else -> "Not in use" }
    Line("ear", "Nursery microphone", word(h.i("mic"))); Line("video", "Nursery camera", word(h.i("cam"))); Line("power", "Nursery battery", if (h.i("bat") < 0) "Not reported" else "${h.i("bat")}%" + if (h.b("chg")) ", charging" else "")
    val n = s.net; Line("link", "Connection", if (n == null || !n.hasPath) "Measuring…" else (if (n.relayed) "Through a relay" else "Direct") + if (n.rttMs >= 0) ", ${n.rttMs} ms" else "") }

// ---- Monitor ----
@Composable private fun Monitor(w: Watcher) { val app = LocalApp.current; val place = LocalPlace.current; val s = w.state; val q = s.quality; val k = w.slot
    Scroll {
        if (app.watchers.size > 1) Panel(title = "Cameras") { Choice(null, app.watchers.map { it.slot to app.prefs.camera(it.slot) }, app.current) { app.look(it) }; if (app.watchers.count { it.watching } > 1) Btn("All cameras", icon = "grid") { app.grid = true } }
        Panel(title = "Nursery and connection") { Health(w); s.net?.let { n -> Folded("Details") { Line(null, "Picture", if (n.fps == null) "Not measured" else "${n.fps!!.toInt()} frames a second, ${n.width}×${n.height}"); Line(null, "Data", "${n.kbps.toInt()} kbit/s"); Line(null, "Lost packets", n.lossPct?.let { "%.1f%%".format(it) } ?: "Not measured"); Line(null, "Nursery’s Lullo", s.info?.s("ver")?.ifEmpty { "Not reported" } ?: "Not reported") } } }
        Panel(title = "Quality") { Choice(null, listOf("auto" to "Automatic", "low" to "Low", "std" to "Standard", "high" to "High", "audio" to "Audio only"), app.prefs.quality(k)) { app.prefs.set("q$k", it); w.act { quality(it) } }
            if (q != null && app.prefs.quality(k) == "auto") Txt("Now: ${listOf("Low", "Standard", "High")[q.i("lv").coerceIn(0, 2)]}" + when (q.s("why")) { "loss" -> ", because data is getting lost"; "delay" -> ", because the connection is slow"; "bandwidth" -> ", because the connection is narrow"; "cpu" -> ", because the nursery device is busy"; else -> "" }, mute = true); Txt("The picture also rests while Lullo isn’t on screen. Sound and alerts carry on.", mute = true, small = true) }
        if (w.client.can("ctl")) Panel(title = "Cry sensitivity") { val v = s.info?.i("sens") ?: 60; Slide("Sensitivity", "$v", v, 10..100) { x -> w.act { sensitivity(x) } }; Txt("Higher reacts to quieter sounds. The dashed line on the meter is the crying level.", mute = true, small = true) }
        Btn("Nightstand", Modifier.fillMaxWidth(), "moon") { place.stand = true }; Safety()
    }
}

// ---- Soothe ----
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Soothe(w: Watcher) { val app = LocalApp.current; val s = w.state; val i = s.info; val fav = app.prefs.favourites; var cat by rememberSaveable { mutableStateOf("all") }
    Scroll {
        if (!w.client.can("ctl")) { Panel(title = "Soothing") { NowPlaying(w); Txt("This phone can watch and listen, but not change the nursery’s sounds.", mute = true) }; return@Scroll }
        Panel(title = "Playing") { NowPlaying(w); val v = i?.i("vol") ?: 40; Slide("Volume", "$v%", v, 0..100) { x -> w.act { volume(x) } }; Txt("Keep the device at least 1 m (3 ft) from the crib and the volume low.", mute = true, small = true); Choice("Fade out after", listOf(15 to "15 min", 30 to "30 min", 60 to "60 min", 0 to "Never"), i?.i("timer") ?: 30) { x -> w.act { timer(x) } } }
        Choice(null, listOf("all" to "All", "fav" to "Favourites", "shush" to "Shush", "white" to "Noise", "nature" to "Nature", "rhythm" to "Rhythm", "lull" to "Lullabies"), cat) { cat = it }
        val l = Words.ITEMS.filter { cat == "all" || cat == "fav" && it.k in fav || it.group == cat }; if (l.isEmpty()) Txt("Tap a star to keep a sound here.", mute = true)
        Panel { for (x in l) { val on = i?.o("play")?.s("k") == x.k; Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).background(if (on) roles.p2 else roles.p1).clickable(role = Role.Button, onClickLabel = if (on) "Stop" else "Play") { w.act { if (on) stopSound() else sound(x.kind, x.k) } }.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ic(if (on) "stop" else "play", if (on) roles.glowT else roles.mute); Column { Txt(x.name, bold = true); Txt(x.about, mute = true, small = true) } }
            val f = x.k in fav; IconToggleButton(f, { app.prefs.set("favs", if (f) fav - x.k else fav + x.k) }, Modifier.size(48.dp)) { Ic("star", if (f) roles.warnT else roles.mute, label = "Favourite ${x.name}") } } } }
        Panel { Switched("Auto-soothe", "Plays shush after 5 seconds of crying and stops after 2 minutes of quiet. You still get the alert.", i?.b("auto") == true) { on -> w.act { autoSoothe(on) } } }
        Panel(title = "Night light") { val li = i?.o("light"); val c = li?.s("c")?.ifEmpty { null } ?: "peach"; val b = li?.i("b") ?: 0; Choice("Colour", listOf("peach" to "Peach", "candle" to "Candle", "rose" to "Rose", "lilac" to "Lilac", "sea" to "Sea"), c) { x -> w.act { light(x, b.takeIf { it > 0 } ?: 30) } }; Slide("Brightness", if (b == 0) "Off" else "$b%", b, 0..100) { x -> w.act { light(c, x) } }; Txt("Shows on the nursery screen while its night screen is open.", mute = true, small = true) }
    }
}
