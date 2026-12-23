package app.lullo.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lullo.*
import app.lullo.core.*

private const val PLACE = "Put the device at least 1 m (3 ft) from the crib, out of reach, with the cable where a baby can’t pull it."

/** Asks for the camera and microphone, then this device becomes the nursery. */
@Composable fun NurseryIntro(back: () -> Unit) { val app = LocalApp.current; val ctx = LocalContext.current; var err by remember { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { val mic = Permissions.has(ctx, Manifest.permission.RECORD_AUDIO); val cam = Permissions.has(ctx, Manifest.permission.CAMERA)
        if (!mic && !cam) err = "Lullo needs the camera or the microphone here. Allow them in Android’s settings for Lullo." else if (!app.startNursery()) err = "This device can’t be used as a nursery." }
    Page(back = back) { Title("Set up the nursery"); Txt("Step 1 of 4", mute = true); Panel(title = "Camera and microphone") { Txt("Lullo uses them only while this device is the nursery, and sends them only to phones you accept. Nothing is recorded."); Txt("Without the microphone there is no cry detection. Without the camera you hear but don’t see.", mute = true, small = true); if (err.isNotEmpty()) { Banner(err, false); Btn("Open settings") { Permissions.settings(ctx) } }
        Btn("Allow and continue", Modifier.fillMaxWidth(), main = true) { ask.launch(if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) } }; Safety() } }

@Composable fun NurseryScreens(n: Nursery, s: NurseryState) { val app = LocalApp.current; var step by remember { mutableIntStateOf(if (app.files.load("n-set") != null && app.files.load("n-done") == "1") 5 else 2) }; var night by remember { mutableStateOf(false) }
    fun done() { app.files.save("n-done", "1"); step = 5 }
    if (night) return CompositionLocalProvider(LocalRoles provides Night) { NightScreen(n, s) { night = false } }
    when (step) {
        2 -> Page { Title("Check the picture"); Txt("Step 2 of 4", mute = true); View(app); Capabilities(s); Btn("Next", Modifier.fillMaxWidth(), main = true) { step = 3 }; Btn("Skip the guide") { done() } }
        3 -> Page { Title("Place it safely"); Txt("Step 3 of 4", mute = true); View(app); Panel { for (t in listOf(PLACE, "Keep it on its charger all night.", "Point it so you see the whole crib.", "Leave Lullo open. The night screen is black, so it doesn’t light the room.")) Line("check", t) }; Safety(); Btn("Next", Modifier.fillMaxWidth(), main = true) { step = 4 }; Btn("Skip the guide") { done() } }
        4 -> Page { Title("Invite a caregiver"); Txt("Step 4 of 4", mute = true); Asked(n, s); Inviting(n, s); Btn(if (s.devices.isEmpty()) "Do this later" else "Finish", Modifier.fillMaxWidth(), main = s.devices.isNotEmpty()) { done() } }
        else -> Dashboard(n, s) { night = true }
    } }
@Composable private fun View(app: Lullo) { val d = app.device as? NurseryDevice; val st = remember { PictureState() }; Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(16.dp)).background(Fixed.black), Alignment.Center) { if (d != null) Picture(d.preview, { d.egl }, Modifier.aspectRatio(st.ratio), st) } }
@Composable private fun Capabilities(s: NurseryState) = Panel(title = "What this nursery can do") { val m = s.media; fun w(v: Int) = when (v) { 1 -> "Working"; 2 -> "Stopped. Another app may be using it."; else -> "Not in use" }
    Line(if (m.mic == 1) "check" else "x", "Microphone and cry detection", w(m.mic)); Line(if (m.cam == 1) "check" else "x", "Camera and movement", w(m.cam)); Line(if (m.charging) "check" else "alert", "Power", (if (m.battery >= 0) "${m.battery}%" else "Battery not reported") + if (m.charging) ", charging" else ". Plug it in for the night."); Line(if (s.online) "check" else "x", "Pairing service", if (s.online) "Reachable" else "Not reachable. Phones already watching stay connected.") }
@Composable private fun Asked(n: Nursery, s: NurseryState) { for (a in s.asking) Panel(title = "Asking to join", tone = roles.warn) { Txt("${a.name} (${Words.ROLE[a.role]?.lowercase()}${if (a.hours > 0) ", for ${a.hours} hours" else ""})", Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, bold = true); Code(a.print); Txt("Accept only a phone you recognise whose screen shows this same number.", mute = true, small = true); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Accept", main = true) { n.accept(a.rid) }; Btn("Reject", danger = true) { n.reject(a.rid) } } } }
@Composable private fun Inviting(n: Nursery, s: NurseryState) { val app = LocalApp.current; val hands = LocalHands.current; var role by remember { mutableStateOf(if (s.devices.isEmpty()) "owner" else "parent") }; var made by remember { mutableIntStateOf(0) }
    Panel(title = "New invite") { Choice(null, listOf("owner" to "Owner", "parent" to "Parent", "temp" to "Babysitter (12 hours)", "viewer" to "Viewer"), role) { role = it }; Txt(when (role) { "owner" -> "Can do everything, and add or remove phones."; "parent" -> "Can watch, talk, control sounds and use the care diary."; "temp" -> "Like a parent, for 12 hours."; else -> "Can watch and listen only." }, mute = true, small = true); Btn("Make an invite", Modifier.fillMaxWidth(), "qr", main = true) { n.invite(role); n.apply(); made++ }
        s.invite?.let { i -> InviteCard(i.link, i.room, i.code, app.words.time(i.expires)) { hands.send(i.link) } } } }

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Dashboard(n: Nursery, s: NurseryState, night: () -> Unit) { val app = LocalApp.current; var ask by remember { mutableStateOf<Ask?>(null) }; val hands = LocalHands.current; val ctx = LocalContext.current; var note by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) note = try { val t = ctx.contentResolver.openInputStream(u)!!.use { x -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); while (o.size() < 40_000_000) { val k = x.read(b); if (k < 0) break; o.write(b, 0, k) }; o.toByteArray() }.decodeToString(); n.care.restore(t) } catch (_: Exception) { "That file couldn’t be read." } }
    Page { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Title("Nursery"); Badge(if (s.watching.isEmpty()) "No one watching" else "${s.watching.size} watching") }
        if (s.warning.isNotEmpty()) Banner(s.warning, false); if (s.covered.isNotEmpty()) Banner(if (s.covered == "dark") "The picture is very dark. Is the camera covered?" else "The camera may be covered or facing a wall.", false)
        Btn("Start night screen", Modifier.fillMaxWidth(), "moon", main = true, onClick = night); Asked(n, s); View(app)
        Panel(title = Words.STATE[s.quiet] ?: "") { val l = remember { ArrayDeque<Double>() }; val shown = remember(app.now) { l.addLast(s.level); if (l.size > 60) l.removeFirst(); l.toList() }; Meter(shown, s.cry); Txt("since ${app.words.time(s.since)}" + if (s.watching.isEmpty()) "" else ". Watching: ${s.watching.joinToString()}", mute = true, small = true); Slide("Cry sensitivity", "${s.sensitivity}", s.sensitivity, 10..100) { n.sensitivity(it); n.apply() } }
        Capabilities(s); if (s.media.cams > 1) Btn("Switch camera", icon = "flip") { app.device?.flip() }
        Panel(title = "Soothing") { Txt(s.playing?.let { "Playing ${Words.item(it.k)?.name}" } ?: "Nothing playing", bold = true); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (i in Words.ITEMS) { val on = s.playing?.k == i.k; Btn(i.name, icon = if (on) "stop" else "play", main = on) { if (on) n.stopPlay() else n.play(i.kind, i.k) } } }; Slide("Volume", "${s.volume}%", s.volume, 0..100) { n.volume(it); n.apply() }; Txt("Keep the volume low and the device at least 1 m (3 ft) from the crib.", mute = true, small = true); Slide("Night light", if (s.light == 0) "Off" else "${s.light}%", s.light, 0..100) { n.light(s.lightColour, it); n.apply() } }
        Inviting(n, s)
        Panel(title = "Paired phones") { if (s.devices.isEmpty()) Txt("None yet.", mute = true); for ((id, d) in s.devices) Acted(d.name, listOf(Words.ROLE[d.role] ?: "", if (id in s.connected) "watching now" else "last seen ${app.words.dateTime(d.last)}", if (d.exp > 0) "until ${app.words.dateTime(d.exp)}" else "", if (s.duty == id) "on duty" else "").filter { it.isNotEmpty() }.joinToString(" · "), "Remove", true) { ask = Ask("Remove ${d.name}?", "It is cut off at once and needs a new invite to come back.", "Remove") { n.remove(id) } }; if (s.devices.isNotEmpty()) Btn("Remove all phones", danger = true) { ask = Ask("Remove all phones?", "Every phone is cut off and the room code changes.", "Remove all") { n.removeAll() } } }
        Panel(title = "Care diary") { Txt("${s.careEntries} entries, ${s.babies.joinToString { it.name }}. This device keeps the family’s only full copy, encrypted.", mute = true); if (note.isNotEmpty()) Txt(note, Modifier.semantics { liveRegion = LiveRegionMode.Polite }); Btn("Save a backup", icon = "share") { hands.share("lullo-care-backup-${app.days.iso(app.now)}.json", "application/json", n.care.backup(BuildConfig.VERSION_NAME, java.time.Instant.ofEpochMilli(app.now).toString())) }; Btn("Restore a backup") { pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }; Txt("A backup is not encrypted. Keep it somewhere private. Backups from the web nursery work here too.", mute = true, small = true); Btn("Clear care history", danger = true) { ask = Ask("Clear all care history?", "Every entry, for every baby, is deleted here and on all phones. This can’t be undone.", "Clear") { n.clearHistory() } } }
        Help(); Panel(title = "Turn off") { Btn("Turn off nursery", Modifier.fillMaxWidth(), "power", danger = true) { ask = Ask("Turn off the nursery?", "Phones stop seeing and hearing the room.", "Turn off") { app.stopNursery() } }; Btn("Delete all Lullo data", Modifier.fillMaxWidth(), danger = true) { ask = Ask("Delete all Lullo data?", "Pairings, keys, settings and the whole care diary on this device are deleted. This can’t be undone.", "Delete") { app.wipe() } } }
        Safety(); Txt("Lullo ${BuildConfig.VERSION_NAME}", mute = true, small = true) }
    Asking(ask) { ask = null } }

/** Black, so the screen doesn't light the room. A tap shows the controls for 20 seconds. */
@Composable private fun NightScreen(n: Nursery, s: NurseryState, close: () -> Unit) { val app = LocalApp.current; val hands = LocalHands.current; var at by remember { mutableLongStateOf(0L) }; val menu = app.now - at < 20000 || s.asking.isNotEmpty(); BackHandler { at = Clock.now() }
    DisposableEffect(Unit) { hands.full(true); onDispose { hands.full(false); hands.bright(null) } }; LaunchedEffect(s.light, menu) { hands.bright(if (menu) null else if (s.light > 0) .05f + s.light / 105f else .01f) }
    val c = Color(0xff000000 or (Wire.LIGHTS[s.lightColour] ?: 0xffb385).toLong())
    Box(Modifier.fillMaxSize().background(Fixed.black).then(if (s.light > 0) Modifier.background(Brush.radialGradient(listOf(c.copy(alpha = s.light / 100f), c.copy(alpha = s.light / 300f), Color.Transparent))) else Modifier).quiet { at = Clock.now(); app.now = at }.semantics { contentDescription = "Night screen. Double tap for controls." }.safeDrawingPadding().padding(20.dp)) {
        if (s.warning.isNotEmpty()) Text(s.warning, Modifier.align(Alignment.TopCenter), Fixed.warn, style = MaterialTheme.typography.bodyMedium)
        if (menu) Column(Modifier.align(Alignment.Center).widthIn(max = 480.dp).clip(RoundedCornerShape(20.dp)).background(roles.p1).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) { Text(app.words.time(app.now), color = roles.ink, fontFamily = Serif, fontSize = 44.sp); Txt(if (s.watching.isEmpty()) "No one is watching" else "Watching: ${s.watching.joinToString()}"); Asked(n, s); if (s.playing != null) Btn("Stop ${Words.item(s.playing!!.k)?.name}", Modifier.fillMaxWidth(), "stop") { n.stopPlay() }; if (s.light > 0) Btn("Night light off", Modifier.fillMaxWidth()) { n.light(s.lightColour, 0); n.apply() }; Btn("Close night screen", Modifier.fillMaxWidth(), main = true, onClick = close) }
    } }
