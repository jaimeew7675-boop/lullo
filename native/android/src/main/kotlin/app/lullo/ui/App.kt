package app.lullo.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lullo.*
import app.lullo.core.*

val LocalApp = staticCompositionLocalOf<Lullo> { error("no app") }
/** What the activity does for the screens. */
class Hands(val pip: () -> Unit = {}, val share: (name: String, mime: String, text: String) -> Unit = { _, _, _ -> }, val send: (String) -> Unit = {}, val print: (title: String, html: String) -> Unit = { _, _ -> }, val open: (String) -> Unit = {}, val bright: (Float?) -> Unit = {}, val full: (Boolean) -> Unit = {})
val LocalHands = staticCompositionLocalOf { Hands() }

@Composable fun Root(app: Lullo?, hands: Hands = Hands(), small: Boolean = false, retry: () -> Unit = {}) {
    val p = app?.prefs
    LulloTheme(p?.theme ?: "dark", p?.text ?: "m", p?.compact == true, p?.still == true) {
        if (app == null) { var ask by remember { mutableStateOf<Ask?>(null) }; val ctx = LocalContext.current
            Page { Title("Lullo can’t open its storage"); Txt("This phone’s secure storage didn’t answer. Nothing has been deleted. Restart the phone, then try again."); Btn("Try again", main = true, onClick = retry); Txt("If it never opens again, for example after the phone was reset, you can start over.", mute = true, small = true); Btn("Delete everything and start over", danger = true) { ask = Ask("Delete all Lullo data on this device?", "Pairings, keys and any care diary kept here are deleted. This can’t be undone.", "Delete") { LulloApp.erase(ctx) } } }
            Asking(ask) { ask = null }; return@LulloTheme }
        CompositionLocalProvider(LocalApp provides app, LocalHands provides hands) {
            val w = app.watcher()
            when {
                small && w != null -> SmallPicture(w)
                app.invite != null -> Invited(app.invite!!)
                app.nursery != null && app.room != null -> NurseryScreens(app.nursery!!, app.room!!)
                w != null && w.watching && w.client.pairedRoom == null -> Joining(w)
                app.grid && app.watchers.count { it.watching } > 1 -> Cameras()
                w != null && w.watching -> Caregiver(w)
                else -> Start()
            }
        }
    }
}

/** A plain scrolling page, no wider than is comfortable to read. */
@Composable fun Page(m: Modifier = Modifier, back: (() -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().background(roles.bg).then(m).safeDrawingPadding(), Alignment.TopCenter) {
    if (back != null) BackHandler(onBack = back)
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(16.dp)) { if (back != null) Btn("Back", icon = "back", onClick = back); body() }
}

@Composable private fun Start() { val app = LocalApp.current; var at by remember { mutableStateOf("") }; val ctx = LocalContext.current
    val note = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { app.watch() }
    fun watch() { if (android.os.Build.VERSION.SDK_INT >= 33 && !Permissions.notifications(ctx) && !app.prefs.asked.contains("note")) { app.prefs.set("asked", app.prefs.asked + "note"); note.launch(Manifest.permission.POST_NOTIFICATIONS) } else app.watch() }
    when (at) {
        "join" -> Join { at = "" }
        "nursery" -> NurseryIntro { at = "" }
        else -> Page {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Ic("moon", roles.glowT, 36.dp); Title("Lullo") }
            Txt("One device stays in the nursery. You watch and listen from this one. Video and sound go straight between them; nothing is recorded.")
            val paired = app.watchers.filter { it.client.pairedRoom != null }
            if (paired.isNotEmpty()) Panel(title = "Watch the nursery") { Txt(if (paired.size == 1) app.prefs.camera(paired[0].slot) else paired.joinToString { app.prefs.camera(it.slot) }, mute = true); Btn("Start watching", Modifier.fillMaxWidth(), "video", main = true) { watch() }; if (app.free() != null) Btn("Add another nursery", Modifier.fillMaxWidth(), "plus") { at = "join" } }
            else Panel(title = "Watch from this device") { Txt("Join with an invitation from the nursery device.", mute = true); Btn("Join a nursery", Modifier.fillMaxWidth(), "phone", main = true) { at = "join" } }
            Panel(title = "Use this device in the nursery") { Txt("Its camera and microphone become the monitor. A spare phone or tablet on a charger works well.", mute = true); Btn("Make this the nursery", Modifier.fillMaxWidth(), "tablet") { at = "nursery" } }
            Safety(); Txt("Always follow safe sleep advice, and never rely on Lullo alone.", mute = true, small = true)
        }
    }
}

@Composable private fun Join(back: () -> Unit) { val app = LocalApp.current; var room by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    Page(back = back) {
        Title("Join a nursery"); Txt("On the nursery device, choose “New invite”. Invitations work once and last 10 minutes.", mute = true)
        Panel(title = "Scan the code") { Scanner { app.invite = it } }
        Panel(title = "Or type it in") { Field("Room code (12 letters and numbers)", room) { room = it.uppercase() }; Field("Invite code (10 letters and numbers)", code) { code = it.uppercase() }; if (err.isNotEmpty()) Banner(err, false)
            Btn("Join", Modifier.fillMaxWidth(), main = true) { val i = Invite.typed(room, code); if (i == null) err = "Check the codes: the room code has 12 characters and the invite code has 10." else app.invite = i } }
    }
}

/** An invitation always asks first, so a link someone sends can't quietly connect this phone. */
@Composable private fun Invited(i: Invite) { val app = LocalApp.current; val close = { app.invite = null }; val same = app.watchers.firstOrNull { it.client.pairedRoom == i.room }; val free = app.free(); var name by remember { mutableStateOf(app.prefs.name) }
    if (app.nursery != null) return Page(back = close) { Title("This device is the nursery"); Txt("Turn off the nursery first if you want to watch from this device instead.") }
    Page(back = close) {
        Title("Join this nursery?"); Txt("Only continue if you got this invitation from your own nursery device or family."); Txt("Room ${fours(i.room)}", bold = true)
        Field("Name for this phone (the nursery shows it)", name) { name = it.take(24) }
        fun go(slot: Int) { app.prefs.set("name", name.trim()); app.join(i, slot) }
        if (same != null) Btn("Join again", Modifier.fillMaxWidth(), main = true) { go(same.slot) }
        else { if (free != null) Btn(if (app.watchers.any { it.client.pairedRoom != null }) "Add as another camera" else "Join", Modifier.fillMaxWidth(), main = true) { go(free) }
            val cur = app.watcher(); if (cur?.client?.pairedRoom != null) Btn("Replace ${app.prefs.camera(cur.slot)}", Modifier.fillMaxWidth()) { val s = cur.slot; app.forget(cur); go(s) } }
        Btn("Cancel", Modifier.fillMaxWidth(), onClick = close)
    }
}

@Composable private fun Joining(w: Watcher) { val app = LocalApp.current; val s = w.state; val step = when (s.link) { Link.CONNECTING -> 0; Link.AUTHENTICATING -> 1; Link.WAITING -> 2; Link.CONNECTED -> 3; else -> -1 }; val cancel = { app.forget(w) }
    Page(back = cancel) {
        Title(if (step < 0) "That didn’t work" else "Joining the nursery"); Txt(s.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (step >= 0) Panel { listOf("Reaching the nursery", "Checking both devices", "Waiting for someone to tap Accept on the nursery").forEachIndexed { i, t -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Ic(if (step > i) "check" else "clock", if (step > i) roles.deepT else if (step == i) roles.glowT else roles.mute, label = if (step > i) "Done" else if (step == i) "Now" else "Next"); Txt(t, bold = step == i) } } }
        if (step == 2) Panel(title = "This phone’s number") { Code(shortId(w.client.me)); Txt("The nursery shows the same number. Accept only if they match.", mute = true) }
        Btn(if (step < 0) "Back" else "Cancel", Modifier.fillMaxWidth(), onClick = cancel)
    }
}
