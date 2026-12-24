import LulloCore
import SwiftUI

private let tabs = [("today", "Today"), ("ins", "Insights"), ("feed", "Feeding"), ("sleep", "Sleep"), ("diaper", "Diapers"), ("pump", "Pumping"), ("milk", "Milk"), ("growth", "Growth"), ("act", "Activities"), ("rtn", "Routines"), ("hand", "Handoff"), ("hist", "History"), ("rep", "Reports")]
private let icons = ["feed": "bottle", "breast": "drop", "bottle": "bottle", "diaper": "diaper", "sleep": "bed", "wake": "sun", "pump": "pump", "milk": "milk", "growth": "ruler", "act": "move", "appt": "cal", "note": "note", "rem": "bell", "hand": "hand", "rtn": "clock", "epi": "ear", "sth": "music"]
/// The form to show: a new entry of a kind, or an entry to look at.
struct Open: Identifiable { let id = UUID(); let kind: String; var rec: Rec?; var preset: [String: Any] = [:]; init(_ k: String, _ r: Rec? = nil, preset: [String: Any] = [:]) { kind = k; rec = r; self.preset = preset } }
private typealias Opener = (Open) -> Void
let dayMs: Int64 = 86_400_000
extension Lullo {
    /// The nursery's clock, for screens that move on once a minute.
    func careNow(_ w: Watcher) -> Int64 { _ = minute; return w.client.care.now() }
    func summary(_ w: Watcher) -> Summary { Summary(days: days, l: w.records, now: careNow(w)) }
    func told(_ r: Rec, _ now: Int64) -> Told { Tell(w: words).describe(r: r, now: now) }
}
extension Watcher { func last(_ k: String...) -> Rec? { _ = diary; return care.last(kinds: k) }; func put(_ f: [String: Any?]) -> Bool { ask { _ in care.put(r: Rec.of(f)) } } }

struct CareScreen: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(Place.self) private var p; @Environment(\.roles) private var r; @State private var form: Open?
    var body: some View { let c = w.client.care
        if !w.can("hist") { Scroll { Panel("Care") { Txt("This phone can watch and listen. Care history is for owners and parents.", mute: true) } } } else {
            let known = w.look.analysis != nil
            VStack(spacing: 0) {
                ScrollViewReader { sv in ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 8) { ForEach(tabs.filter { ($0.0 != "rtn" || known) && ($0.0 != "ins" || app.prefs.insights) }, id: \.0) { k, t in let on = p.care == k; Button { p.care = k } label: { Text(t).face(16, "Bold").ink(on ? r.onGlow : r.ink).padding(.horizontal, 16).frame(minHeight: 48).background(on ? r.glow : r.p2, in: Capsule()) }.buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : []).id(k) } }.padding(.horizontal, 12).padding(.vertical, 4) }.onAppear { sv.scrollTo(p.care, anchor: .center) } }
                Scroll { let _ = w.diary
                    if c.babies.count > 1 { Panel { Choice("Baby", c.babies.map { ($0.id, $0.name) }, c.baby) { id in if !w.ask({ $0.care.choose(id: id) }) { w.say("Wait until this baby’s changes have reached the nursery.") } } } }
                    if c.waiting > 0 { Banner("\(size(Int(c.waiting), "change is", "changes are")) waiting for the nursery. Nothing is lost.", alarm: false) } else if !c.ready { Txt("Showing this phone’s copy from earlier.", mute: true, small: true) }
                    ForEach(Array(w.care.clashes().enumerated()), id: \.0) { _, x in Clashed(w: w, x: x) }
                    tab { form = $0 } }.id(p.care)
            }.sheet(item: $form) { f in Dressed { Entry(w: w, o: f) { form = nil } } } } }
    @ViewBuilder private func tab(_ open: @escaping Opener) -> some View { switch p.care {
        case "ins": InsightsTab(w: w); case "feed": Feeding(w: w, open: open); case "sleep": SleepTab(w: w, open: open); case "diaper": DiaperTab(w: w, open: open)
        case "pump": let s = app.summary(w); Kind(w: w, k: "pump", title: "Pumping", open: open) { Chart(title: "Pumped each day", w: w) { a, b in let v = s.pumped(a: a, b: b); return (v, app.words.volume(ml: KotlinDouble(double: v))) } }
        case "milk": MilkTab(w: w, open: open); case "growth": GrowthTab(w: w, open: open); case "act": ActivityTab(w: w, open: open); case "rtn": Routines(w: w, open: open); case "hand": Handoff(w: w, open: open); case "hist": History(w: w, open: open); case "rep": Reports(w: w); default: Today(w: w, open: open) } } }
/// Carries Lullo's look into a sheet, which starts with the system's.
struct Dressed<C: View>: View { @ViewBuilder let content: C; @Environment(Lullo.self) private var app; var body: some View { Themed(prefs: app.prefs) { content } } }

private struct Clashed: View { let w: Watcher; let x: Clash; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    private func line(_ e: Rec) -> String { let t = app.told(e, w.client.care.now()); return t.title + " " + t.detail }
    var body: some View { Panel("A change needs you", tone: r.warn) { Txt(["conflict": "Someone else changed this entry first.", "gone": "This entry was deleted on another phone.", "running": "Another phone already started this timer.", "profile": "This change was made for another baby and was not sent."][x.why] ?? "The nursery didn’t answer."); if let e = x.entry { Txt("Yours: \(line(e))", mute: true, small: true) }; if let e = x.theirs { Txt("Nursery’s: \(line(e))", mute: true, small: true) }
        Flow { if x.why != "profile" && x.why != "running" { Btn("Apply mine", main: true) { w.act { _ in w.care.applyMine(x: x) } } }; Btn("Discard") { w.act { _ in w.care.discard(x: x) } } } } } }
/// One entry: tap to see, change or delete it.
private struct Entered: View { let w: Watcher; let r: Rec; let now: Int64; var day = false; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let t = app.told(r, now); Line(icons[r.kind] ?? "edit", t.title, list(day ? app.words.dateTime(t: r.start) : app.words.time(t: r.start), t.detail, r.has("pend") ? "not sent yet" : "")) { open(Open(r.kind, r)) } } }
private struct Entries: View { let w: Watcher; let l: [Rec]; var empty = "Nothing logged yet."; var day = true; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let now = app.careNow(w); if l.isEmpty { Txt(empty, mute: true) }; ForEach(l, id: \.id) { Entered(w: w, r: $0, now: now, day: day, open: open) } } }
private struct Kind<C: View>: View { let w: Watcher; let k, title: String; let open: Opener; @ViewBuilder let content: C
    var body: some View { Timers(w: w, kinds: [k]); if w.can("log") { Btn("Add \(title.lowercased())", icon: "plus", wide: true, main: true) { open(Open(k)) } }; content; Panel("Recent") { Entries(w: w, l: Array(w.records.filter { $0.kind == k }.sorted { $0.start > $1.start }.prefix(20)), open: open) } } }

/// Seven days as bars, each with its value in words so it needs no colour or sight to read.
private struct Chart: View { let title: String; let w: Watcher; let value: (Int64, Int64) -> (Double, String); @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { let d = app.days, now = app.careNow(w), days = d.list(from: d.add(t: d.startOf(t: now), n: -6), n: 7).map(\.int64Value), v = days.map { value($0, d.add(t: $0, n: 1)) }, top = v.map(\.0).max() ?? 0
        Panel(title) { if top <= 0 { Txt("Nothing in the last 7 days.", mute: true) } else { ForEach(0..<7, id: \.self) { i in HStack(spacing: 8) { Txt(i == 6 ? "Today" : Days.companion.WD[Int(d.weekday(t: days[i]))], mute: true, small: true).frame(width: 56, alignment: .leading); GeometryReader { g in if v[i].0 > 0 { RoundedRectangle(cornerRadius: 4).fill(r.glow).frame(width: max(3, g.size.width * v[i].0 / top), height: 16).frame(maxHeight: .infinity) } }; Txt(v[i].1, small: true).frame(width: 92, alignment: .leading) }.frame(minHeight: 24).accessibilityElement(children: .combine) } } } } }

/// Running timers, with everything a tired person needs in one place.
struct Timers: View { let w: Watcher; var kinds: [String]?; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { let l = w.records.filter { $0.running && (kinds == nil || kinds!.contains($0.kind)) }; ForEach(l, id: \.id) { one($0) } }
    private func one(_ e: Rec) -> some View { _ = app.now; let now = w.client.care.now(), t = app.told(e, now), s = e.duration(now: now) / 1000, id = e.id
        return Panel(tone: r.glow) { HStack { Txt(t.title, bold: true); Spacer(); Text(s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)).face(20, "Serif").ink(r.glowT).monospacedDigit() }.accessibilityElement(children: .combine); Txt("Started \(app.words.time(t: e.start))" + (t.detail.isEmpty ? "" : " · \(t.detail)"), mute: true, small: true)
            if w.can("log") { Flow { if e.kind == "breast" { if !e.openSide.isEmpty { Btn("Switch side") { go(id, "switch") }; Btn("Pause") { go(id, "pause") } } else { Btn("Resume") { go(id, "resume") } } }; Btn(e.kind == "sleep" ? "Woke up" : "Finish", main: true) { go(id, "stop") } } } } }
    private func go(_ id: String, _ a: String) { w.act { $0.care.timer(id: id, action: a, side: nil) } } }

private struct Dock: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app; @State private var more = false
    private func start(_ f: [String: Any?]) { _ = w.put(["id": "", "t": w.client.care.now(), "e": 0].merging(f) { $1 }) }
    var body: some View { if w.can("log") { let run = Set(w.records.filter(\.running).map(\.kind)); Panel("Log") { Flow {
        if !run.contains("breast") { ForEach(w.last("breast")?.lastSide == "L" ? ["R", "L"] : ["L", "R"], id: \.self) { s in Btn("Breast \(s == "L" ? "left" : "right")", icon: "drop") { start(["k": "breast", "sg": [[s, w.client.care.now(), 0] as [Any]]]) } } }
        Btn("Bottle", icon: "bottle") { open(Open("bottle")) }; ForEach(Lists.shared.diaper.filter { $0.id != "dry" }, id: \.id) { o in Btn(o.label, icon: "diaper") { _ = w.put(["id": "", "k": "diaper", "t": w.client.care.now(), "ty": o.id]) } }
        if !run.contains("sleep") { Btn("Asleep", icon: "bed") { let h = app.days.hour(t: w.client.care.now()); start(["k": "sleep", "ca": h >= 19 || h < 6 ? "night" : "nap"]) } }; if !run.contains("pump") { Btn("Pump", icon: "pump") { start(["k": "pump", "sd": "B"]) } }
        Btn("More", icon: "plus") { more = true } } }.form("What would you like to log?", $more) { ForEach(["breast", "bottle", "pump", "milk", "diaper", "sleep", "wake", "act", "growth", "appt", "note", "rem", "hand"], id: \.self) { k in Line(icons[k], Lists.shared.kind(k: k)) { more = false; DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { open(Open(k)) } } } } } } }

struct LastCare: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(Place.self) private var p
    private func one(_ t: String, _ i: String, _ r: Rec?) -> Line { let now = app.careNow(w); return Line(i, t, r.map { let x = app.told($0, now); return list(app.words.ago(t: $0.start, now: now), x.title, x.detail) } ?? "None recorded") }
    var body: some View { Panel("Last care") { one("Feed", "bottle", w.last("feed", "breast", "bottle")); one("Diaper", "diaper", w.last("diaper")); one("Sleep", "bed", w.last("sleep")); if p.sec != "care" { Btn("Open Care", icon: "heart") { p.sec = "care"; p.care = "today" } } } } }
private struct Today: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let now = app.careNow(w), d = app.days, a = d.startOf(t: now), b = d.add(t: a, n: 1), m = app.summary(w), f = m.feeds(a: a, b: b), s = m.sleep(a: a, b: b), x = m.diapers(a: a, b: b), R = w.records
        Timers(w: w); Dock(w: w, open: open); LastCare(w: w)
        Panel("Today so far") { Line("bottle", size(Int(f.n), "feed", "feeds"), [f.bottleMl > 0 ? "\(app.words.volume(ml: KotlinDouble(double: f.bottleMl))) from bottles" : "", f.left + f.right > 0 ? "\(Lists.shared.span(ms: Double(f.left + f.right))) breastfeeding" : ""].filter { !$0.isEmpty }.joined(separator: ", ")); Line("bed", s.total == 0 ? "No sleep recorded" : "\(Lists.shared.span(ms: Double(s.total))) asleep (recorded)", s.naps > 0 ? size(Int(s.naps), "nap", "naps") : nil); Line("diaper", size(Int(x.n), "diaper", "diapers"), x.n > 0 ? "\(x.wet + x.mixed) wet, \(x.dirty + x.mixed) dirty" : nil) }
        let due = R.filter { $0.kind == "rem" && !$0.b("dn") }.sorted { $0.start < $1.start } + R.filter { $0.kind == "appt" && $0.start > now }.sorted { $0.start < $1.start }.prefix(3)
        if !due.isEmpty { Panel("Coming up") { ForEach(due, id: \.id) { r in if r.kind == "rem" && w.can("log") { Acted(r.s("nm"), app.told(r, now).detail, "Done") { w.act { _ in w.care.done(r: r, days: d) } } } else { Entered(w: w, r: r, now: now, day: true, open: open) } } } }
        Panel("Today’s entries") { Entries(w: w, l: Array(R.filter { $0.start >= a && $0.start < b && !["rem", "appt", "rtn", "milk"].contains($0.kind) }.sorted { $0.start > $1.start }.prefix(40)), empty: "Nothing logged today.", day: false, open: open) } } }
private struct Feeding: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let m = app.summary(w), W = app.words; Timers(w: w, kinds: ["breast"]); if w.can("log") { Flow { Btn("Breastfeeding", icon: "plus", main: true) { open(Open("breast")) }; Btn("Bottle", icon: "plus") { open(Open("bottle")) } } }
        Chart(title: "Feeds each day", w: w) { a, b in let n = m.feeds(a: a, b: b).n; return (Double(n), "\(n)") }; Chart(title: "From bottles each day", w: w) { a, b in let v = m.feeds(a: a, b: b).bottleMl; return (v, W.volume(ml: KotlinDouble(double: v))) }
        Panel("Recent") { Entries(w: w, l: Array(w.records.filter { ["feed", "breast", "bottle"].contains($0.kind) }.sorted { $0.start > $1.start }.prefix(20)), open: open) } } }
private struct SleepTab: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let m = app.summary(w); NapCard(w: w); Kind(w: w, k: "sleep", title: "Sleep", open: open) { Chart(title: "Sleep each day (recorded)", w: w) { a, b in let v = m.sleep(a: a, b: b).total; return (Double(v), v == 0 ? "None" : Lists.shared.span(ms: Double(v))) }; Txt("Lullo shows sleep you log. It doesn’t work out whether your baby is asleep.", mute: true, small: true) } } }
private struct DiaperTab: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let m = app.summary(w), since = app.careNow(w) - 2 * dayMs; Kind(w: w, k: "diaper", title: "Diaper", open: open) { if w.records.contains(where: { $0.kind == "diaper" && ["red", "black", "pale"].contains($0.s("co")) && $0.start > since }) { Banner("Red, black or white stools can need medical advice. Contact your baby’s doctor if you haven’t already.", alarm: false) }; Chart(title: "Diapers each day", w: w) { a, b in let n = m.diapers(a: a, b: b).n; return (Double(n), "\(n)") } } } }
private struct GrowthTab: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let R = w.records.filter { $0.kind == "growth" }.sorted { $0.start < $1.start }, W = app.words, d = app.days; Kind(w: w, k: "growth", title: "Measurement", open: open) { if R.count > 1 { Panel("Change since the first entry") { ForEach([("wg", "Weight"), ("ln", "Length"), ("hc", "Head")], id: \.0) { k, t in let v = R.compactMap { r in r.n(k).map { (r.start, $0) } }; if v.count > 1 { let f = { (x: Double) in k == "wg" ? W.weight(g: x) : W.length(mm: x) }; Line(nil, t, "\(f(v.first!.1)) on \(d.short(t: v.first!.0)), \(f(v.last!.1)) on \(d.short(t: v.last!.0))") } } } }
        Txt("Lullo records measurements. It doesn’t judge them or show percentiles; ask your baby’s doctor.", mute: true, small: true) } } }
private struct ActivityTab: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let m = app.summary(w); if w.can("log") && !w.records.contains(where: { $0.kind == "act" && $0.running && $0.s("a") == "tummy" }) { Btn("Start tummy time", icon: "play", wide: true) { _ = w.put(["id": "", "k": "act", "a": "tummy", "t": w.client.care.now(), "e": 0]) } }
        Kind(w: w, k: "act", title: "Activity", open: open) { Chart(title: "Tummy time each day", w: w) { a, b in let v = m.tummy(a: a, b: b); return (Double(v), v == 0 ? "None" : Lists.shared.span(ms: Double(v))) }; Panel("Appointments and vaccinations") { if w.can("log") { Btn("Add appointment", icon: "plus") { open(Open("appt")) } }; Entries(w: w, l: Array(w.records.filter { $0.kind == "appt" }.sorted { $0.start > $1.start }.prefix(10)), open: open) } } } }

private struct MilkTab: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app; @State private var use: (Rec, String)?; @State private var amount = ""
    private func move(_ id: String, _ a: String, _ to: String? = nil) { w.act { $0.care.milk(id: id, action: a, ml: nil, to: to) } }
    var body: some View { let now = app.careNow(w), W = app.words, tell = Tell(w: W), can = w.can("log"), l = w.records.filter { $0.kind == "milk" && $0.s("x").isEmpty && ($0.n("lf") ?? 0) > 0 }.sorted { (tell.guide(r: $0)?.by ?? 0) < (tell.guide(r: $1)?.by ?? 0) }
        if can { Btn("Add stored milk", icon: "plus", wide: true, main: true) { open(Open("milk")) } }
        Panel("In stock") { Txt("\(W.volume(ml: KotlinDouble(double: l.reduce(0) { $0 + ($1.n("lf") ?? 0) }))) in \(size(l.count, "container", "containers"))", mute: true) }
        ForEach(l, id: \.id) { r in let g = tell.guide(r: r), id = r.id, st = r.s("st"); Panel("\(W.volume(ml: r.n(k: "lf"))) · \(Lists.shared.store.first { $0.id == st }?.label ?? "")") { Txt(list("Stored \(W.dateTime(t: r.l("pa") > 0 ? r.l("pa") : r.start))", r.s("lb"), r.s("lc")), mute: true, small: true)
            if let g { if now > (g.late > 0 ? g.late : g.by) { Banner("Past the guidance time", alarm: false) }; Txt("\(g.text). That is \(W.dateTime(t: g.by)).", mute: true, small: true) }
            if can { Flow { Btn("Use") { ask(r, "use") }; if st == "freezer" { Btn("Thaw") { move(id, "thaw") } }; if st == "room" { Btn("Move to fridge") { move(id, "move", "fridge") } }; if st == "room" || st == "fridge" { Btn("Freeze") { move(id, "move", "freezer") } }; Btn("Discard", danger: true) { ask(r, "discard") }; Btn("Edit", icon: "edit") { open(Open("milk", r)) } } } } }
        Txt("Guidance is from the CDC. Lullo can’t tell whether milk is safe; when in doubt, throw it out.", mute: true, small: true)
            .form(use?.1 == "use" ? "Use milk" : "Discard milk", Binding(get: { use != nil }, set: { if !$0 { use = nil } })) { if let (r, _) = use { let left = r.n("lf") ?? 0, ml = Amount.ml(W, amount), ok = ml != nil && ml! > 0 && ml! <= left + 0.5; Field("Amount (\(Amount.unit(W)))", amount, number: true) { amount = $0 }; if !ok { Txt("Enter up to \(W.volume(ml: KotlinDouble(double: left))).", mute: true) } } } foot: { if let (r, a) = use { let left = r.n("lf") ?? 0, ml = Amount.ml(W, amount), ok = ml != nil && ml! > 0 && ml! <= left + 0.5; Btn(a == "use" ? "Use" : "Discard", wide: true, main: true) { w.act { $0.care.milk(id: r.id, action: a, ml: KotlinDouble(double: min(ml!, left)), to: nil) }; use = nil }.disabled(!ok) } } }
    private func ask(_ r: Rec, _ a: String) { amount = Amount.text(app.words, r.n("lf")); use = (r, a) } }
private struct Handoff: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    var body: some View { let now = app.careNow(w), l = w.records.filter { $0.kind == "hand" }.sorted { $0.start > $1.start }.prefix(10); if w.can("log") { Btn("Write a handoff note", icon: "plus", wide: true, main: true) { open(Open("hand")) } }; LastCare(w: w)
        Panel("Notes") { if l.isEmpty { Txt("No handoff notes yet.", mute: true) }; ForEach(l, id: \.id) { r in Entered(w: w, r: r, now: now, day: true, open: open); if !r.readers.contains(w.client.name) && r.s("by") != w.client.name && w.can("log") { Btn("I’ve read this", icon: "check") { w.act { $0.care.acknowledge(id: r.id) } } } } }
        if w.can("duty") { let d = w.look.info?.s("dutyName") ?? "unknown"; Txt("On duty: \(d.isEmpty ? "no one" : d). Change it on Home.", mute: true) } } }
private struct Routines: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app
    private func later(_ c: String, _ days: Int64) { let z = Lists.shared.set(r: app.prefs.snooze, k: c, v: app.careNow(w) + days * dayMs); app.prefs.set("snooze", z) }
    var body: some View { let now = app.careNow(w), can = w.can("log"), z = app.prefs.snooze; if can { Btn("Add a routine", icon: "plus", wide: true, main: true) { open(Open("rtn")) } }
        Panel("Routines") { Entries(w: w, l: w.records.filter { $0.kind == "rtn" }.sorted { $0.i("tm") < $1.i("tm") }, empty: "No routines yet. A routine is a time of day Lullo can remind you about.", day: false, open: open) }
        if app.prefs.insights { ForEach(app.summary(w).suggestions().filter { z.l($0.category) < now }, id: \.category) { s in Panel("Suggestion", badge: "Estimated") { Txt("\(s.label) around \(app.words.clock(minutes: Double(s.minute))), from \(s.n) recent entries."); Flow { if can { Btn("Review", main: true) { open(Open("rtn", preset: ["nm": s.label, "ca": s.category, "tm": Double(s.minute)])) } }; Btn("Later") { later(s.category, 3) }; Btn("Dismiss") { later(s.category, 3650) } } } } } } }
private struct History: View { let w: Watcher; let open: Opener; @Environment(Lullo.self) private var app; @State private var k = ""; @State private var q = ""; @State private var n = 50
    var body: some View { let now = app.careNow(w), R = w.records, kinds = Set(R.map(\.kind)); Choice(nil, [("", "All")] + Lists.shared.kinds.filter { kinds.contains($0.id) }.map { ($0.id, $0.label) }, k) { k = $0; n = 50 }; Field("Search", q) { q = $0; n = 50 }
        let find = q.trimmingCharacters(in: .whitespaces); let l = R.filter { r in (k.isEmpty || r.kind == k) && (find.isEmpty || { let t = app.told(r, now); return "\(t.title) \(t.detail) \(r.s("by"))".localizedCaseInsensitiveContains(find) }()) }.sorted { $0.start > $1.start }; let shown = Array(l.prefix(n)), days = shown.map { app.days.short(t: $0.start) }
        Panel(size(l.count, "entry", "entries")) { ForEach(Array(shown.enumerated()), id: \.1.id) { i, r in if i == 0 || days[i] != days[i - 1] { Txt(days[i], bold: true).padding(.top, 6).accessibilityAddTraits(.isHeader) }; Entered(w: w, r: r, now: now, open: open) }; if l.count > n { Btn("Show more") { n += 100 } } } } }

// ---- estimates and summaries ----
struct NapCard: View { let w: Watcher; @Environment(Lullo.self) private var app
    var body: some View { if app.prefs.nap { let n = app.summary(w).nap(shift: Int32(app.prefs.shift)), W = app.words; Panel("Next nap", badge: "Estimated") {
        if n.learning { Txt("Learning your routine: \(n.n) of 6 awake times recorded, on \(n.days) of 3 days.", mute: true) } else { if n.nextFrom > 0 { Txt("Usually between \(W.time(t: n.nextFrom)) and \(W.time(t: n.nextTo))", bold: true) } else { Txt(n.nightWaking ? "Awake in the night: no nap estimate until morning." : "No estimate right now.", mute: true) }
            Txt("From \(n.n) recorded awake times of \(Lists.shared.span(ms: n.lo)) to \(Lists.shared.span(ms: n.hi)). Confidence: \(n.confidence). Watch your baby, not the clock.", mute: true, small: true) } } } } }
/// While crying is detected: what was logged last. Facts, never a reason.
struct ContextCard: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { let s = w.state!; if app.prefs.context && !s.lost && (s.tone == "cry" || s.tone == "fuss") { let now = app.careNow(w), W = app.words; Panel("While you check", badge: "Recorded", tone: r.warn) { ForEach([("Last feed", w.last("feed", "breast", "bottle")), ("Last diaper", w.last("diaper"))], id: \.0) { t, e in Txt("\(t): " + (e.map { W.ago(t: $0.start, now: now) } ?? "none recorded")) }
        if let e = w.last("sleep") { Txt("Last sleep: " + (e.running ? "logged as asleep" : "ended \(W.ago(t: max(e.l("e"), e.start), now: now))")) }; Txt("This is what was logged, not the reason for crying.", mute: true, small: true) } } } }
private struct InsightsTab: View { let w: Watcher; @Environment(Lullo.self) private var app
    private func span(_ x: Double) -> String { Lists.shared.span(ms: x) }
    var body: some View { let m = app.summary(w), W = app.words, d = app.days, t0 = d.add(t: d.startOf(t: app.careNow(w)), n: 1), a = m.period(a: d.add(t: t0, n: -7), b: t0), b = m.period(a: d.add(t: t0, n: -14), b: d.add(t: t0, n: -7)); NapCard(w: w)
        Panel("Nights", badge: "Estimated") { ForEach([("Bedtime", m.bedtime), ("Morning waking", m.waking)], id: \.0) { t, u in Line("clock", t, u.learning ? "Learning: \(u.n) of 4 nights recorded" : "Usually \(W.clock(minutes: u.lo)) to \(W.clock(minutes: u.hi)), from \(u.n) nights. Confidence: \(u.confidence)") } }
        Panel("Sleep, last 7 days", badge: "Recorded") { if a.recorded == 0 { Txt("No sleep recorded in the last 7 days.", mute: true) } else { Line("bed", "\(span(a.total)) a day", "On \(a.recorded) of 7 days with sleep recorded" + (b.recorded > 0 ? ", week before \(span(b.total))" : "")); Line(nil, "Naps \(span(a.nap)), nights \(span(a.night))", "Average nap \(span(a.averageNap)); longest sleep \(span(Double(a.longest)))"); if let k = a.wakings { Line(nil, "Night wakings: \(Lists.shared.number(v: k.doubleValue, d: 1)) a night") } } }
        if app.prefs.sooth { let s = m.soothing(); Panel("Soothing sounds, 30 days", badge: "Detected") { if s.isEmpty { Txt("No sounds played in the last 30 days.", mute: true) }; ForEach(s, id: \.item.k) { x in Line("music", "\(x.item.name): \(size(Int(x.n), "time", "times"))", "about \(span(x.average)) each" + (x.settled.map { "; crying usually ended \(span($0.doubleValue)) after it started" } ?? "") + (x.helped > 0 ? "; you noted it helped \(x.helped) times" : "")) }; Txt("Crying may have stopped for other reasons. This is not causation.", mute: true, small: true) } } } }
private struct Reports: View { let w: Watcher; @Environment(Lullo.self) private var app; @State private var back = 0
    private func e(_ s: String) -> String { s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;").replacingOccurrences(of: ">", with: "&gt;") }
    var body: some View { let r = app.summary(w).report(back: Int32(back), w: app.words), d = app.days, head = "\(d.short(t: r.from)) to \(d.short(t: d.add(t: r.to, n: -1)))", c = w.client.care, who = c.babies.count > 1 ? c.babies.first { $0.id == c.baby }?.name : nil
        Panel("Weekly report") { HStack { Tap("back", "Week before") { back += 1 }.disabled(back >= 26); Txt(head); Spacer(); Tap("chev", "Week after") { back -= 1 }.disabled(back == 0) }
            ForEach(r.rows, id: \.label) { x in VStack(alignment: .leading) { HStack { Txt(x.label); Spacer(); Txt(x.now, bold: true) }; Txt("week before \(x.before), 4-week average \(x.average)", mute: true, small: true) }.accessibilityElement(children: .combine) }; Txt("Counts what was logged or detected. Missing entries lower the numbers.", mute: true, small: true) }
        Panel("Take it with you") {
            Btn("Print or save as PDF", icon: "share", wide: true) { let rows = r.rows.map { "<tr><td>\(e($0.label))</td><td>\(e($0.now))</td><td>\(e($0.before))</td><td>\(e($0.average))</td></tr>" }.joined()
                Share.print("Lullo care report", "<html><head><meta charset=utf-8><style>body{font:13px sans-serif}td,th{text-align:left;padding:4px 12px 4px 0;border-bottom:1px solid #ccc}</style></head><body><h1>Care report\(who.map { ": " + e($0) } ?? "")</h1><p>\(e(head))</p><table><tr><th></th><th>This week</th><th>Week before</th><th>4-week average</th></tr>\(rows)</table><p>Made on this phone from entries caregivers logged and sounds the nursery detected. Not a medical record. Lullo is not a medical device and does not monitor breathing.</p></body></html>") }
            Btn("Share all entries as a spreadsheet", icon: "share", wide: true) { let now = w.client.care.now(); Share.file("lullo-care-\(d.iso(t: now)).csv", Tell(w: app.words).csv(l: w.records, now: now)) }; Txt("The file is made on this phone and holds private care details. Lullo doesn’t send it anywhere; you choose where it goes.", mute: true, small: true) } } }
