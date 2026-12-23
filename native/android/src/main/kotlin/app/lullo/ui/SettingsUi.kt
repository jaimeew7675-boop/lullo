package app.lullo.ui

import android.content.Intent
import android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lullo.*
import app.lullo.core.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable fun Settings(w: Watcher) { val app = LocalApp.current; val p = app.prefs; val s = w.state; val ctx = LocalContext.current; val hands = LocalHands.current; var ask by remember { mutableStateOf<Ask?>(null) }
    Scroll {
        Panel(title = "Alerts on this phone") {
            Switched("Chime for crying", "Lullo rings and vibrates like an alarm. The lost-connection alarm can’t be turned off.", p.chime) { p.set("chime", it); w.apply() }
            Switched("Chime for movement", "Movement in the picture. This is not a breathing monitor.", p.moves) { p.set("moves", it); app.watchers.forEach { x -> x.apply() } }
            Btn("Try the alarm sound", icon = "bell") { app.alerts.tryIt() }
            if (!Permissions.notifications(ctx)) { Banner("Notifications are off, so alerts can’t show on a locked phone.", false); Btn("Open notification settings") { ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } }
            Txt("While you watch, Lullo keeps running with the screen off and shows a notification. Some phones still stop apps to save battery, so keep this phone charging at night.", mute = true, small = true)
            if (!ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) Acted("Battery settings", "Setting Lullo to “Unrestricted” makes it less likely that this phone stops it.", "Open") { try { ctx.startActivity(Intent(ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) { Permissions.settings(ctx) } }
            Switched("Keep the screen on", "Uses more battery.", p.awake) { p.set("awake", it) }
        }
        if (w.client.can("push")) Panel(title = "Alerts while Lullo is closed") {
            val why = Push.why(app); Line("bell", "Lullo alerts through Google", why.ifEmpty { if (app.push == "on") "On for this phone. Google sees the kind of alert, never sound or pictures." else app.push.ifEmpty { "Setting up…" } })
            s.alertStatus?.let { n -> Txt(if (n.b("rcv")) "${if (n.b("test")) "Test" else "Last alert"} shown on this phone at ${app.words.time(n.l("at"))}." else "${if (n.b("test")) "Test" else "Last alert"} sent at ${app.words.time(n.l("at"))}. No confirmation yet that this phone showed it.", small = true) }
            if (why.isEmpty()) Switched("Also for fussing", null, p.fuss) { p.set("fuss", it); app.watchers.forEach { x -> if (x.state.link == Link.CONNECTED) Push.register(app, x) } }
            Switched("Alerts through the ntfy app", "The free ntfy app shows “Crying in the nursery” even when Lullo is closed. ntfy.sh sees that text and a random topic, nothing else.", p.topicOn) { on -> if (on && p.topic == null) p.set("ntfy", w.client.newTopic()); p.set("ntfyOn", on); app.watchers.forEach { x -> if (x.client.can("push") && x.state.link == Link.CONNECTED) x.act { topic(if (on) p.topic else null) } } }
            if (p.topicOn && p.topic != null) { Txt("In the ntfy app, subscribe to this topic. Anyone who has it can read the alerts.", mute = true, small = true); SelectionContainer { Txt(p.topic!!, bold = true) }; Btn("Open ntfy", icon = "link") { hands.open("ntfy://ntfy.sh/${p.topic}") } }
            if (p.topicOn || app.push == "on") Btn("Send a test through the nursery", icon = "bell") { w.act { testAlert() }; w.note = Clock.now() to if (s.link == Link.CONNECTED) "Test sent. Check that it appears on this phone." else "Connect to the nursery first." }
            Txt("No alert can be guaranteed to arrive. Keep a phone nearby with Lullo open when it matters.", mute = true, small = true)
        }
        Panel(title = "Appearance") {
            Choice("Theme", listOf("system" to "Same as phone", "light" to "Light", "dark" to "Dark", "night" to "Night"), p.theme) { p.set("theme", it) }; Choice("Text size", listOf("m" to "Standard", "l" to "Large", "xl" to "Extra large"), p.text) { p.set("text", it) }
            Switched("Compact", null, p.compact) { p.set("compact", it) }; Choice("Clock", listOf("auto" to "Same as phone", "12" to "12-hour", "24" to "24-hour"), p.clock) { p.set("clock", it) }; Choice("Open on", listOf("home" to "Home", "monitor" to "Monitor", "soothe" to "Soothe", "care" to "Care"), p.start) { p.set("start", it) }
            Choice("Milk", listOf(false to "ml", true to "oz"), p.oz) { p.set("oz", it) }; Choice("Weight", listOf(false to "kg", true to "lb and oz"), p.lb) { p.set("lb", it) }; Choice("Length", listOf(false to "cm", true to "inches"), p.inches) { p.set("in", it) }
        }
        if (w.client.can("hist")) Panel(title = "Intelligence") {
            Switched("Insights", "Summaries worked out on this phone from what was logged.", p.raw("ai")) { p.set("ai", it) }
            if (p.insights) { for ((k, t) in listOf("aiNap" to "Nap estimate", "aiSth" to "Soothing summaries", "aiCtx" to "Last care while crying", "aiRtn" to "Routine reminders")) Switched(t, null, p.raw(k)) { p.set(k, it) }; Choice("Shift the nap estimate", listOf(-30 to "30 min earlier", -15 to "15 min earlier", 0 to "As estimated", 15 to "15 min later", 30 to "30 min later"), p.shift) { p.set("shift", it) } }
            s.analysis?.let { a -> Txt("Sound analysis (experimental): ${if (!a.b("on")) "off" else "on, last heard: " + (Words.HEARD[a.s("l")]?.lowercase() ?: "quiet")}", bold = true); Txt("Labels sounds as cry-like, talking, music or noise. Tested only on made-up sounds, and it never changes or delays an alert.", mute = true, small = true)
                if (w.client.can("manage")) { Switched("Sound analysis", null, a.b("on")) { on -> w.act { analysis(if (on) "on" else "off") } }; if (a.b("on")) Btn(if (a.b("lr")) "Learn the quiet room again" else "Learn the quiet room (30 seconds)") { w.act { analysis("learn") } }; Btn("Clear intelligence history", danger = true) { ask = Ask("Clear intelligence history?", "Detected crying, soothing sessions and what the nursery learned are deleted for everyone. Care entries stay.", "Clear") { w.act { analysis("clear") } } } } }
        }
        Family(w) { ask = it }
        Panel(title = "Cameras") { for (x in app.watchers.toList()) { var n by remember(x.slot) { mutableStateOf(p.camera(x.slot)) }; Field("Name of camera ${x.slot}", n) { v -> n = v.take(24); p.set("cam${x.slot}", n.trim()) }; if (x.client.pairedRoom != null) Btn("Forget ${p.camera(x.slot)}", danger = true) { ask = Ask("Forget this nursery?", "This phone stops watching it and deletes its copy of the care diary. To come back you need a new invite.", "Forget") { app.forget(x) } } }; if (app.free() != null) Txt("To add a nursery, stop watching and choose “Add another nursery”, or open its invitation link.", mute = true, small = true) }
        Panel(title = "Privacy") {
            Txt("Video and sound go straight from the nursery to your phones, encrypted. Nothing is recorded and there are no accounts, ads or tracking. This phone’s copy of the care diary is encrypted and left out of backups.")
            if (w.client.can("manage")) { Choice("Keep care history on the nursery for", listOf(7 to "7 days", 30 to "30 days", 90 to "90 days", 365 to "1 year", 730 to "2 years", 0 to "Forever"), w.client.care.retention) { d -> val go = { w.act { retention(d) }; Unit }; if (d != 0) ask = Ask("Change how long history is kept?", "Older entries are deleted for everyone.", "Change", then = go) else go() }; Btn("Clear care history", danger = true) { ask = Ask("Clear all care history?", "Every entry, for every baby, is deleted on the nursery and all phones. This can’t be undone.", "Clear") { w.act { clearHistory() } } } }
            Btn("Delete all Lullo data on this phone", danger = true) { ask = Ask("Delete everything on this phone?", "Pairings, keys, care copies and settings on this phone are deleted. The nursery keeps its diary.", "Delete") { app.wipe() } }
        }
        Help()
        Btn("Stop watching", Modifier.fillMaxWidth(), "power") { ask = Ask("Stop watching?", "This phone won’t alert you until you start again.", "Stop", false) { app.unwatch() } }
        Safety(); Txt("Lullo ${BuildConfig.VERSION_NAME}", mute = true, small = true)
    }
    Asking(ask) { ask = null }
}

@Composable private fun Family(w: Watcher, ask: (Ask) -> Unit) { val app = LocalApp.current; val s = w.state; val hands = LocalHands.current; var name by remember { mutableStateOf(app.prefs.name) }; var role by remember { mutableStateOf("parent") }; val boss = w.client.can("manage"); val on = s.link == Link.CONNECTED
    Panel(title = "Family and access") {
        Field("This phone’s name", name) { name = it.take(24) }; if (name.trim() != app.prefs.name && name.isNotBlank()) Btn("Save name") { app.prefs.set("name", name.trim()); app.watchers.forEach { it.client.name = name } }
        Line("lock", "Role: ${Words.ROLE[s.role] ?: "not connected"}", "Device number ${shortId(w.client.me)}"); if (!boss) { Txt("Owners can invite and remove phones.", mute = true, small = true); return@Panel }
        val d = s.phones; for (x in d?.a("pend").orEmpty()) if (x is JsonObject) { Banner("${x.s("name")} is asking to join as ${Words.ROLE[x.s("role")]?.lowercase()}", false); Txt("Number ${shortId(x.s("fp"))}. Accept only if it matches that phone.", small = true); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Accept", main = true) { w.act { approve(x.s("rid")) } }; Btn("Reject", danger = true) { w.act { reject(x.s("rid")) } } } }
        for (x in d?.a("list").orEmpty()) if (x is JsonObject) { val id = x.s("id"); val me = id == w.client.me; Acted(x.s("name") + if (me) " (this phone)" else "", listOf(Words.ROLE[x.s("role")] ?: "", if (x.b("on")) "watching now" else if (x.l("last") > 0) "last seen ${app.words.dateTime(x.l("last"))}" else "", if (x.l("exp") > 0) "until ${app.words.dateTime(x.l("exp"))}" else "").filter { it.isNotEmpty() }.joinToString(" · "), "Remove", true) { ask(Ask("Remove ${x.s("name")}?", "It is cut off at once and needs a new invite to come back.", "Remove") { w.act { revoke(id) } }) }
            val pr = s.access?.a("list")?.filterIsInstance<JsonObject>()?.firstOrNull { it.s("id") == id }; if (pr != null && w.client.care.babies.size > 1 && x.s("role") == "parent") { val all = w.client.care.babies; val set = pr.a("pr").mapNotNull { (it as? JsonPrimitive)?.content }.takeIf { "pr" in pr && pr["pr"] is kotlinx.serialization.json.JsonArray } ?: all.map { it.id }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { for (b in all) Toggle(b.name, b.id in set) { v -> val l = all.map { it.id }.filter { if (it == b.id) v else it in set }; if (l.isNotEmpty()) w.act { allow(id, l.takeIf { it.size < all.size }) } } } } }
        Choice("Invite someone as", listOf("parent" to "Parent", "babysitter" to "Babysitter (12 hours)", "viewer" to "Viewer", "owner" to "Owner"), role) { role = it }; Btn("Make an invite", icon = "qr", main = true, enabled = on) { w.act { makeInvite(role) } }
        s.invite?.takeIf { it.l("exp") > app.now }?.let { i -> InviteCard(i.s("link"), i.s("room"), i.s("short"), app.words.time(i.l("exp"))) { hands.send(i.s("link")) }; Btn("Hide invite") { w.act { dismissInvite() } } }
    }
    if (boss && w.client.care.babies.isNotEmpty()) Panel(title = "Babies") { var add by remember { mutableStateOf("") }; val l = w.client.care.babies
        for (b in l) { var n by remember(b.id, b.name) { mutableStateOf(b.name) }; Field("Name", n) { n = it.take(24) }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (n.trim() != b.name && n.isNotBlank()) Btn("Save") { w.act { baby("ren", b.id, n.trim()) } }; if (b.id != "a") Btn("Delete", danger = true) { ask(Ask("Delete ${b.name}?", "Every care entry for ${b.name} is deleted for everyone. This can’t be undone.", "Delete") { w.act { baby("del", b.id) } }) } } }
        if (l.size < 6) { Field("Add a baby", add) { add = it.take(24) }; Btn("Add", icon = "plus", enabled = add.isNotBlank() && on) { w.act { baby("add", null, add.trim()) }; add = "" } } }
}
/** An invitation: a QR code to scan, a link to send, or two codes to type. */
@Composable fun InviteCard(link: String, room: String, code: String, until: String, send: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { QrImage(link); Txt("Scan with the other phone. Works once, until $until.", mute = true, small = true); Txt("Or type: room ${fours(room)}, invite ${fours(code)}", small = true); Btn("Send the link", icon = "share", onClick = send); Txt("Anyone with this invite can ask to join; you still have to accept.", mute = true, small = true) }

@Composable fun Help() { val app = LocalApp.current; val ctx = LocalContext.current; val hands = LocalHands.current; var show by remember { mutableStateOf(false) }; var u by remember { mutableStateOf(app.relay?.urls?.first() ?: "") }; var n by remember { mutableStateOf(app.relay?.username ?: "") }; var p by remember { mutableStateOf("") }
    Panel(title = "Help and permissions") {
        for ((t, ok) in Permissions.all(ctx)) Line(if (ok) "check" else "x", t, if (ok) "Allowed" else "Not allowed"); Btn("Open Android’s settings for Lullo") { Permissions.settings(ctx) }
        Folded("Diagnostic summary") { val t = remember(app.now / 5000) { app.diagnostics() }; Txt("No codes, keys, names or care entries are in it.", mute = true, small = true); SelectionContainer { Txt(t, small = true) }; Btn("Share", icon = "share") { hands.send(t) } }
        Folded("Your own relay (TURN) server") { Txt("Only needed if phones can’t connect from outside your home and you run a relay yourself. It is kept on this device and never sees your video unencrypted.", mute = true, small = true); Field("Address (turn: or turns:)", u) { u = it.trim() }; Field("User name", n) { n = it }; Field("Password", p) { p = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Save", enabled = Regex("^turns?:[^\\s]{3,200}$").matches(u) && n.isNotEmpty() && p.isNotEmpty()) { app.files.save("relay", obj("u" to u, "n" to n, "p" to p).toString()); app.watchers.forEach { it.apply() }; show = true }; if (app.relay != null) Btn("Remove") { app.files.save("relay", null); app.watchers.forEach { it.apply() }; u = ""; n = ""; p = "" } }; if (show) Txt("Saved. It is used from the next connection.", small = true) }
    } }
