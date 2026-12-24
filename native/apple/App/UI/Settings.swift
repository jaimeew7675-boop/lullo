import LulloCore
import SwiftUI

struct Settings: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(\.openURL) private var open; @State private var ask: Ask?
    private func every(_ f: (Watcher) -> Void) { app.watchers.forEach(f) }
    var body: some View { let p = app.prefs, _ = app.beat
        Scroll {
            Panel("Alerts on this phone") {
                Switched("Chime for crying", "Lullo rings and vibrates like an alarm, even when the phone is on silent. The lost-connection alarm can’t be turned off.", p.chime) { p.set("chime", $0); every { $0.apply() } }
                Switched("Chime for movement", "Movement in the picture. This is not a breathing monitor.", p.moves) { p.set("moves", $0); every { $0.apply() } }
                Btn("Try the alarm sound", icon: "bell") { app.alerts.tryIt() }
                if app.alerts.allowed != true { Banner("Notifications are off, so alerts can’t show on a locked phone.", alarm: false); Btn(app.alerts.allowed == nil ? "Allow notifications" : "Open settings") { if app.alerts.allowed == nil { app.alerts.ask {} } else { Permission.settings() } } }
                Txt("While you watch, Lullo keeps playing the room’s sound with the phone locked, so it can alert you. iOS can still stop it, for example during a phone call, or if you swipe Lullo away. This phone then shows “Lullo stopped” within about a minute, if notifications are allowed. Keep this phone charging at night, with the volume up.", mute: true, small: true)
                Switched("Keep the screen on", "Uses more battery.", p.awake) { p.set("awake", $0); app.keepAwake() }
            }
            if w.can("push") { closed(p) }
            Panel("Appearance") {
                Choice("Theme", [("system", "Same as phone"), ("light", "Light"), ("dark", "Dark"), ("night", "Night")], p.theme) { p.set("theme", $0) }; Choice("Text size", [("m", "Standard"), ("l", "Large"), ("xl", "Extra large")], p.text) { p.set("text", $0) }
                Switched("Compact", nil, p.compact) { p.set("compact", $0) }; Switched("Reduce motion", "Lullo also follows the phone’s own setting.", p.still) { p.set("still", $0) }; Choice("Clock", [("auto", "Same as phone"), ("12", "12-hour"), ("24", "24-hour")], p.clock) { p.set("clock", $0) }; Choice("Open on", [("home", "Home"), ("monitor", "Monitor"), ("soothe", "Soothe"), ("care", "Care")], p.start) { p.set("start", $0) }
                Choice("Milk", [(false, "ml"), (true, "oz")], p.oz) { p.set("oz", $0) }; Choice("Weight", [(false, "kg"), (true, "lb and oz")], p.lb) { p.set("lb", $0) }; Choice("Length", [(false, "cm"), (true, "inches")], p.inches) { p.set("in", $0) }
            }
            if w.can("hist") { smart(p) }
            Family(w: w) { ask = $0 }
            Panel("Cameras") { ForEach(app.watchers, id: \.slot) { x in Named(label: "Name of camera \(x.slot)", start: p.camera(x.slot)) { p.set("cam\(x.slot)", $0) }; if x.client.pairedRoom != nil { Btn("Forget \(p.camera(x.slot))", danger: true) { ask = Ask(title: "Forget this nursery?", text: "This phone stops watching it and deletes its copy of the care diary. To come back you need a new invite.", yes: "Forget") { app.forget(x) } } } }; if app.free != nil { Txt("To add a nursery, stop watching and choose “Add another nursery”, or open its invitation link.", mute: true, small: true) } }
            Panel("Privacy") {
                Txt("Video and sound go straight from the nursery to your phones, encrypted. Nothing is recorded and there are no accounts, ads or tracking. This phone’s copy of the care diary is encrypted and left out of backups.")
                if w.can("manage") { let _ = w.diary; Choice("Keep care history on the nursery for", [(7, "7 days"), (30, "30 days"), (90, "90 days"), (365, "1 year"), (730, "2 years"), (0, "Forever")], Int(w.client.care.retention)) { d in let go = { _ = w.act { $0.retention(days: Int32(d)) } }; if d == 0 { go() } else { ask = Ask(title: "Change how long history is kept?", text: "Older entries are deleted for everyone.", yes: "Change", then: go) } }
                    Btn("Clear care history", danger: true) { ask = Ask(title: "Clear all care history?", text: "Every entry, for every baby, is deleted on the nursery and all phones. This can’t be undone.", yes: "Clear") { w.act { $0.clearHistory() } } } }
                Btn("Delete all Lullo data on this phone", danger: true) { ask = Ask(title: "Delete everything on this phone?", text: "Pairings, keys, care copies and settings on this phone are deleted. The nursery keeps its diary.", yes: "Delete") { app.wipe() } }
            }
            Help(); Btn("Stop watching", icon: "power", wide: true) { ask = Ask(title: "Stop watching?", text: "This phone won’t alert you until you start again.", yes: "Stop", danger: false) { app.unwatch() } }
            Safety(); Txt("Lullo \(Lullo.version)", mute: true, small: true)
        }.asking($ask) }
    private func closed(_ p: Prefs) -> some View { let why = Push.why(app), W = app.words; return Panel("Alerts while Lullo is closed") {
        Line("bell", "Lullo alerts through Apple", !why.isEmpty ? why : app.push == "on" ? "On for this phone. Apple sees the kind of alert, never sound or pictures." : app.push.isEmpty ? "Setting up…" : app.push)
        if let n = w.look.alertStatus { let t = n.b("test") ? "Test" : "Last alert"; Txt(n.b("rcv") ? "\(t) received by this phone at \(W.time(t: n.l("at")))." : "\(t) sent at \(W.time(t: n.l("at"))). No confirmation yet that this phone received it.", small: true) }
        if why.isEmpty { Switched("Also for fussing", nil, p.fuss) { p.set("fuss", $0); every { if $0.connected { Push.register(app, $0) } } } }
        Switched("Alerts through the ntfy app", "The free ntfy app shows “Crying in the nursery” even when Lullo is closed. ntfy.sh sees that text and a random topic, nothing else.", p.topicOn) { on in if on && p.topic == nil { p.set("ntfy", w.client.doNewTopic()) }; p.set("ntfyOn", on); every { x in if x.can("push") && x.connected { x.act { $0.topic(t: on ? p.topic : nil) } } } }
        if p.topicOn, let t = p.topic { Txt("In the ntfy app, subscribe to this topic. Anyone who has it can read the alerts.", mute: true, small: true); Txt(t, bold: true).textSelection(.enabled); Btn("Open ntfy", icon: "link") { if let u = URL(string: "ntfy://ntfy.sh/\(t)") { open(u) { ok in if !ok { w.say("The ntfy app isn’t installed on this phone.") } } } } }
        if p.topicOn || app.push == "on" { Btn("Send a test through the nursery", icon: "bell") { w.act { $0.testAlert() }; w.say(w.connected ? "Test sent. Check that it appears on this phone." : "Connect to the nursery first.") } }
        Txt("No alert can be guaranteed to arrive. Keep a phone nearby with Lullo open when it matters.", mute: true, small: true) } }
    private func smart(_ p: Prefs) -> some View { Panel("Intelligence") {
        Switched("Insights", "Summaries worked out on this phone from what was logged.", p.raw("ai")) { p.set("ai", $0) }
        if p.insights { ForEach([("aiNap", "Nap estimate"), ("aiSth", "Soothing summaries"), ("aiCtx", "Last care while crying"), ("aiRtn", "Routine reminders")], id: \.0) { k, t in Switched(t, nil, p.raw(k)) { p.set(k, $0) } }; Choice("Shift the nap estimate", [(-30, "30 min earlier"), (-15, "15 min earlier"), (0, "As estimated"), (15, "15 min later"), (30, "30 min later")], p.shift) { p.set("shift", $0) } }
        if let a = w.look.analysis { let h = Lists.shared.heard(k: a.s("l")).lowercased(); Txt("Sound analysis (experimental): \(a.b("on") ? "on, last heard: " + (h.isEmpty ? "quiet" : h) : "off")", bold: true); Txt("Labels sounds as cry-like, talking, music or noise. Tested only on made-up sounds, and it never changes or delays an alert.", mute: true, small: true)
            if w.can("manage") { Switched("Sound analysis", nil, a.b("on")) { on in w.act { $0.analysis(a: on ? "on" : "off") } }; if a.b("on") { Btn(a.b("lr") ? "Learn the quiet room again" : "Learn the quiet room (30 seconds)") { w.act { $0.analysis(a: "learn") } } }; Btn("Clear intelligence history", danger: true) { ask = Ask(title: "Clear intelligence history?", text: "Detected crying, soothing sessions and what the nursery learned are deleted for everyone. Care entries stay.", yes: "Clear") { w.act { $0.analysis(a: "clear") } } } } } } } }
/// A name that is saved as it is typed.
private struct Named: View { let label, start: String; let set: (String) -> Void; @State private var t: String?; var body: some View { Field(label, t ?? start) { let v = String($0.prefix(24)); t = v; set(v.trimmingCharacters(in: .whitespaces)) } } }

private struct Family: View { let w: Watcher; let ask: (Ask) -> Void; @Environment(Lullo.self) private var app; @State private var name: String?; @State private var role = "parent"; @State private var add = ""; @State private var names: [String: String] = [:]
    private var c: Care { w.client.care }
    var body: some View { let boss = w.can("manage"), W = app.words, n = name ?? app.prefs.name, _ = w.diary
        Panel("Family and access") {
            Field("This phone’s name", n) { name = String($0.prefix(24)) }; let clean = n.trimmingCharacters(in: .whitespaces); if clean != app.prefs.name && !clean.isEmpty { Btn("Save name") { app.prefs.set("name", clean); app.watchers.forEach { $0.client.name = clean } } }
            Line("lock", "Role: \(Lists.shared.role(k: w.state.role).isEmpty ? "not connected" : Lists.shared.role(k: w.state.role))", "Device number \(shortId(w.client.me))")
            if !boss { Txt("Owners can invite and remove phones.", mute: true, small: true) } else {
                ForEach(w.look.phones?.list(k: "pend") ?? [], id: \.pend) { x in Banner("\(x.s("name")) is asking to join as \(Lists.shared.role(k: x.s("role")).lowercased())", alarm: false); Txt("Number \(shortId(x.s("fp"))). Accept only if it matches that phone.", small: true); Flow { Btn("Accept", main: true) { w.act { $0.approve(rid: x.s("rid")) } }; Btn("Reject", danger: true) { w.act { $0.reject(rid: x.s("rid")) } } } }
                ForEach(w.look.phones?.list(k: "list") ?? [], id: \.id) { x in Acted(x.s("name") + (x.id == w.client.me ? " (this phone)" : ""), list(Lists.shared.role(k: x.s("role")), x.b("on") ? "watching now" : x.l("last") > 0 ? "last seen \(W.dateTime(t: x.l("last")))" : "", x.l("exp") > 0 ? "until \(W.dateTime(t: x.l("exp")))" : ""), "Remove", danger: true) { ask(Ask(title: "Remove \(x.s("name"))?", text: "It is cut off at once and needs a new invite to come back.", yes: "Remove") { w.act { $0.revoke(id: x.id) } }) }
                    if x.s("role") == "parent" && c.babies.count > 1, let a = w.look.access?.list(k: "list").first(where: { $0.id == x.id }) { let all = c.babies.map(\.id), set = a.isList(k: "pr") ? a.strings(k: "pr") : all; Flow { ForEach(c.babies, id: \.id) { b in Pick(b.name, set.contains(b.id), check: true) { let l = all.filter { $0 == b.id ? !set.contains($0) : set.contains($0) }; if !l.isEmpty { w.act { $0.allow(device: x.id, babies: l.count < all.count ? l : nil) } } } } } } }
                Choice("Invite someone as", [("parent", "Parent"), ("temp", "Babysitter (12 hours)"), ("viewer", "Viewer"), ("owner", "Owner")], role) { role = $0 }; Btn("Make an invite", icon: "qr", main: true) { w.act { $0.makeInvite(role: role) } }.disabled(!w.connected)
                if let i = w.look.invite, i.l("exp") > app.now { InviteCard(link: i.s("link"), room: i.s("room"), code: i.s("short"), until: W.time(t: i.l("exp"))); Btn("Hide invite") { w.act { $0.dismissInvite() } } } } }
        if boss && !c.babies.isEmpty { Panel("Babies") {
            ForEach(c.babies, id: \.id) { b in let v = names[b.id] ?? b.name, t = v.trimmingCharacters(in: .whitespaces); Field("Name", v) { names[b.id] = String($0.prefix(24)) }; Flow { if t != b.name && !t.isEmpty { Btn("Save") { w.act { $0.baby(action: "ren", id: b.id, name: t) } } }; if b.id != "a" { Btn("Delete \(b.name)", danger: true) { ask(Ask(title: "Delete \(b.name)?", text: "Every care entry for \(b.name) is deleted for everyone. This can’t be undone.", yes: "Delete") { w.act { $0.baby(action: "del", id: b.id, name: nil) } }) } } } }
            if c.babies.count < 6 { Field("Add a baby", add) { add = String($0.prefix(24)) }; Btn("Add", icon: "plus") { w.act { $0.baby(action: "add", id: nil, name: add.trimmingCharacters(in: .whitespaces)) }; add = "" }.disabled(add.trimmingCharacters(in: .whitespaces).isEmpty || !w.connected) } } } } }
private extension Rec { var pend: String { s("rid") } }

struct Help: View { @Environment(Lullo.self) private var app; @State private var u = ""; @State private var n = ""; @State private var p = ""; @State private var said = false; @State private var text = ""
    private func save(_ v: String?) { app.files.save("relay", v); app.watchers.forEach { $0.apply() } }
    var body: some View { let _ = app.beat; Panel("Help and permissions") {
        ForEach(Permission.all(app), id: \.0) { t, ok in Line(ok ? "check" : "x", t, ok ? "Allowed" : "Not allowed") }; Btn("Open the phone’s settings for Lullo") { Permission.settings() }
        Folded(title: "Diagnostic summary") { Txt("No codes, keys, names or care entries are in it.", mute: true, small: true); Txt(text, small: true).textSelection(.enabled).onAppear { text = app.diagnostics() }; Flow { Btn("Refresh") { text = app.diagnostics() }; Btn("Share", icon: "share") { Share.text(app.diagnostics()) } } }
        Folded(title: "Your own relay (TURN) server") { Txt("Only needed if phones can’t connect from outside your home and you run a relay yourself. It is kept on this device and never sees your video unencrypted.", mute: true, small: true); Field("Address (turn: or turns:)", u) { u = $0.trimmingCharacters(in: .whitespaces) }; Field("User name", n) { n = $0 }; Field("Password", p) { p = $0 }
            Flow { Btn("Save") { save(Rec.of(["u": u, "n": n, "p": p]).text); said = true }.disabled(u.range(of: "^turns?:[^\\s]{3,200}$", options: .regularExpression) == nil || n.isEmpty || p.isEmpty); if app.relay != nil { Btn("Remove") { save(nil); u = ""; n = ""; p = "" } } }; if said { Txt("Saved. It is used from the next connection.", small: true) } } }.onAppear { if let r = app.relay { u = r.urls.first ?? ""; n = r.username ?? "" } } } }
