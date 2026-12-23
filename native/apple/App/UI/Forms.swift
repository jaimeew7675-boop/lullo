import LulloCore
import SwiftUI

enum Amount {
    static let oz = 29.5735
    static func unit(_ w: Words) -> String { w.units.oz ? "oz" : "ml" }
    static func parse(_ s: String) -> Double? { Double(s.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")).flatMap { $0.isFinite && $0 >= 0 ? $0 : nil } }
    static func ml(_ w: Words, _ s: String) -> Double? { parse(s).map { w.units.oz ? $0 * oz : $0 } }
    static func plain(_ v: Double, _ d: Int) -> String { Lists.shared.number(v: v, d: Int32(d)).replacingOccurrences(of: ",", with: "") }
    static func text(_ w: Words, _ ml: Double?) -> String { ml.map { plain(w.units.oz ? $0 / oz : $0, w.units.oz ? 1 : 0) } ?? "" }
}
/// A date and a time, with the phone's own pickers.
private struct When: View { let label: String; let t: Int64; let set: (Int64) -> Void; @Environment(Lullo.self) private var app
    var body: some View { DatePicker(selection: Binding(get: { date(t) }, set: { set(Int64($0.timeIntervalSince1970 * 1000)) }), displayedComponents: [.date, .hourAndMinute]) { Txt(label, bold: true) }.environment(\.locale, Locale(identifier: app.words.units.h24 ? "en_GB" : "en_US")).frame(minHeight: 48) } }

/// One form for every kind of entry; the core checks it again before it is sent, and so does the nursery.
struct Entry: View { let w: Watcher; let o: Open; let close: () -> Void
    @Environment(Lullo.self) private var app; @Environment(\.roles) private var roles; @State private var v: [String: Any]; @State private var text: [String: String] = [:]; @State private var t: Int64; @State private var e: Int64?; @State private var err = ""; @State private var ask: Ask?; private let now: Int64
    init(w: Watcher, o: Open, close: @escaping () -> Void) { self.w = w; self.o = o; self.close = close; let n = w.client.care.now(); now = n; let r = o.rec; var p = o.preset
        let first: [String: String] = ["bottle": "mk formula", "pump": "sd B", "diaper": "ty wet", "act": "a tummy", "appt": "a doctor", "milk": "st fridge", "rtn": "ca custom"]; if r == nil, let f = first[o.kind]?.split(separator: " "), p[String(f[0])] == nil { p[String(f[0])] = String(f[1]) }
        if r == nil && o.kind == "sleep" { let h = Calendar.current.component(.hour, from: date(n)); p["ca"] = h >= 19 || h < 6 ? "night" : "nap" }; if r == nil && o.kind == "rtn" && p["tm"] == nil { p["tm"] = 540.0 }
        _v = State(initialValue: p); _t = State(initialValue: r?.start ?? n); _e = State(initialValue: r.flatMap { $0.has("e") ? $0.l("e") : nil }) }
    private func s(_ x: String) -> String { v[x] as? String ?? (v[x] == nil ? o.rec?.s(x) ?? "" : "") }
    private func num(_ x: String) -> Double? { v.keys.contains(x) ? v[x] as? Double : o.rec?.n(x) }
    private func yes(_ x: String, _ d: Bool = false) -> Bool { v[x] as? Bool ?? (o.rec?.has(x) == true ? o.rec!.b(x) : d) }
    private func shown(_ x: String, _ d: @autoclosure () -> String) -> String { text[x] ?? d() }

    private func vol(_ x: String, _ label: String) -> some View { let W = app.words; return Field("\(label) (\(Amount.unit(W)))", shown(x, Amount.text(W, num(x))), number: true) { text[x] = $0; v[x] = Amount.ml(W, $0) ?? "" } }
    private func note(_ label: String = "Note", _ x: String = "n", _ max: Int = 300, _ lines: Int = 2) -> some View { Field(label, s(x), lines: lines) { v[x] = String($0.filter { $0 != "<" && $0 != ">" }.prefix(max)) } }
    private func pick(_ x: String, _ label: String?, _ m: [(String, String)]) -> some View { Choice(label, m, s(x)) { v[x] = $0 } }
    private func pick(_ x: String, _ label: String?, _ m: [Option]) -> some View { pick(x, label, m.map { ($0.id, $0.label) }) }
    @ViewBuilder private func ends(_ label: String) -> some View { if e == 0 { Txt("The timer is running.", mute: true) } else { Switched("Add \(label)", nil, e != nil) { e = $0 ? max(t, now) : nil }; if let x = e { When(label: label.prefix(1).uppercased() + label.dropFirst(), t: x) { e = $0 } } } }
    private func measure(_ x: String, _ l: String, _ per: Double, _ d: Int) -> some View { Field(l, shown(x, num(x).map { Amount.plain($0 / per, d) } ?? ""), number: true) { text[x] = $0; v[x] = Amount.parse($0).map { $0 * per } ?? "" } }
    private var minutesOf: (String) -> String { { x in let ms = o.rec?.sideMs(side: x, now: now) ?? 0; return shown(x, ms > 0 ? "\(Int((Double(ms) / 60000).rounded()))" : "") } }

    var body: some View { let r = o.rec, k = o.kind, can = w.can("log"), W = app.words
        PvScroll { VStack(alignment: .leading, spacing: 14) {
            HStack { Sub((r == nil ? "Add: " : "") + Lists.shared.kind(k: k)); Spacer(); Btn("Close", go: close) }
            if let r { let x = Tell(w: W).describe(r: r, now: now); Txt(x.title, bold: true); Txt(list(W.dateTime(t: r.start), x.detail, r.s("by").isEmpty ? "" : "logged by \(r.s("by"))"), mute: true, small: true) }
            if k == "epi", let r { if can { Feedback(w: w, r: r, close: close) } }
            else if k != "sth" && can { if k != "rtn" { When(label: Lists.shared.timed(k: k) || k == "bottle" ? "Start" : "When", t: t) { t = $0 } }; fields(k, W); if !err.isEmpty { Banner(err, alarm: false).id(err) }; Btn("Save", wide: true, main: true) { err = ""; save() } }
            if let r, can { Btn("Delete", icon: "trash", wide: true, danger: true) { ask = Ask(title: "Delete this entry?", text: "It is removed from the nursery and every phone.", yes: "Delete") { w.act { $0.care.delete(id: r.id) }; close() } } }
        }.padding(20).frame(maxWidth: 640).frame(maxWidth: .infinity) }.background(roles.p1.ignoresSafeArea()).modifier(PvEnd(ask: $ask)) }

    @ViewBuilder private func fields(_ k: String, _ W: Words) -> some View { let L = Lists.shared, blank = [("", "Not set")]
        switch k {
        case "breast": if o.rec?.running == true { Txt("The timer is running. Finish it to change the minutes.", mute: true) } else { Field("Left side (minutes)", minutesOf("L"), number: true) { text["L"] = $0 }; Field("Right side (minutes)", minutesOf("R"), number: true) { text["R"] = $0 } }; note()
        case "bottle": pick("mk", "Milk", L.milk); vol("ml", "Taken"); vol("of", "Offered"); note()
        case "pump": pick("sd", "Side", [("L", "Left"), ("R", "Right"), ("B", "Both")]); vol("l", "Left"); vol("r", "Right"); if num("l") == nil && num("r") == nil { vol("tot", "Or total") }; if o.rec?.has("inv") != true { pick("iv", "Add to stored milk", [("", "No"), ("room", "Room"), ("fridge", "Fridge"), ("freezer", "Freezer")]) }; ends("end time"); note()
        case "diaper": pick("ty", "Type", L.diaper); if s("ty") == "dirty" || s("ty") == "mixed" { pick("co", "Colour (optional)", blank + L.colour.map { ($0.id, $0.label) }); pick("cs", "Texture (optional)", blank + L.texture.map { ($0.id, $0.label) }) }; note()
        case "sleep": pick("ca", "Kind", [("nap", "Nap"), ("night", "Night")]); ends("wake time"); note()
        case "growth": let lb = W.units.lb, inch = W.units.inches; measure("wg", lb ? "Weight (lb)" : "Weight (kg)", lb ? 453.59237 : 1000, 2); measure("ln", inch ? "Length (in)" : "Length (cm)", inch ? 25.4 : 10, 1); measure("hc", inch ? "Head (in)" : "Head (cm)", inch ? 25.4 : 10, 1); note()
        case "act": pick("a", "Activity", L.activity); if s("a") == "other" { note("Name", "nm", 40, 1) }; ends("end time"); note()
        case "appt": pick("a", "Kind", L.visit); note("Name", "nm", 60, 1); note()
        case "note": note("Note", "n", 600, 4)
        case "hand": note("What should the next caregiver know?", "n", 600, 4)
        case "rem": note("Remind me about", "nm", 80, 1); Switched("Every day", nil, s("rp") == "day") { v["rp"] = $0 ? "day" : "" }; Switched("Also send an alert to phones", "The alert says only “Care reminder”.", yes("pu")) { v["pu"] = $0 }
        case "milk": vol("ml", "Amount"); pick("st", "Where", L.store.filter { o.rec != nil || $0.id != "thawed" }); let pa = num("pa"); Switched("Set when it was pumped", nil, pa != nil) { v["pa"] = $0 ? Double(t) : "" as Any }; if let pa { When(label: "Pumped", t: Int64(pa)) { v["pa"] = Double($0) } }; note("Label", "lb", 24, 1); note("Place", "lc", 30, 1); note()
        case "rtn": note("Name", "nm", 60, 1); pick("ca", "Kind", L.routine); let m = Int(num("tm") ?? 540), base = app.days.startOf(t: now)
            DatePicker(selection: Binding(get: { Calendar.current.date(bySettingHour: m / 60, minute: m % 60, second: 0, of: date(base)) ?? date(base) }, set: { let c = Calendar.current.dateComponents([.hour, .minute], from: $0); v["tm"] = Double(c.hour! * 60 + c.minute!) }), displayedComponents: .hourAndMinute) { Txt("Time", bold: true) }.environment(\.locale, Locale(identifier: W.units.h24 ? "en_GB" : "en_US"))
            let dw = Int(num("dw") ?? 127); Txt("Days", bold: true); Flow(gap: 6) { ForEach([1, 2, 3, 4, 5, 6, 0], id: \.self) { i in let on = dw >> i & 1 == 1; Pick(Days.companion.WD[i], on, check: true) { let x = dw ^ (1 << i); if x != 0 { v["dw"] = Double(x) } } } }
            Switched("On", nil, yes("on", true)) { v["on"] = $0 }; Switched("Also send an alert to phones", "The alert says only “Routine reminder”.", yes("pu")) { v["pu"] = $0 }; note()
        default: note() } }

    private func save() { let k = o.kind, r = o.rec
        func str(_ x: String) -> String? { let z = s(x).trimmingCharacters(in: .whitespacesAndNewlines); return z.isEmpty ? nil : z }
        func whole(_ x: String) -> Int64? { num(x).map { Int64($0.rounded()) } }
        var f: [String: Any?] = ["id": r?.id ?? "", "k": k, "t": t, "n": str("n")]
        switch k {
        case "breast":
            if let r, r.running { if w.ask({ _ in w.care.put(r: r.change(fields: ["t": t, "n": str("n") ?? NSNull()])) }) { close() } else { err = Self.no }; return }
            let l = Amount.parse(minutesOf("L")) ?? 0, q = Amount.parse(minutesOf("R")) ?? 0; if l + q <= 0 { err = "Enter the minutes for at least one side."; return }
            let a = t + Int64(l * 60000), b = a + Int64(q * 60000); f["sg"] = (l > 0 ? [["L", t, a] as [Any]] : []) + (q > 0 ? [["R", a, b] as [Any]] : []); f["e"] = b
        case "bottle": f["mk"] = s("mk"); f["ml"] = num("ml"); f["of"] = num("of"); f["e"] = e
        case "pump": f["sd"] = s("sd"); f["l"] = num("l"); f["r"] = num("r"); f["tot"] = num("l") == nil && num("r") == nil ? num("tot") : nil; f["iv"] = str("iv"); f["e"] = e
        case "diaper": f["ty"] = s("ty"); f["co"] = str("co"); f["cs"] = str("cs")
        case "sleep": f["ca"] = s("ca"); f["e"] = e
        case "growth": if whole("wg") == nil && whole("ln") == nil && whole("hc") == nil { err = "Enter at least one measurement."; return }; for x in ["wg", "ln", "hc"] { f[x] = whole(x) }
        case "act": f["a"] = s("a"); f["nm"] = str("nm"); f["e"] = e
        case "appt": if str("nm") == nil { err = "Give it a name."; return }; f["a"] = s("a"); f["nm"] = str("nm")
        case "note": if str("n") == nil { err = "Write a note first."; return }
        case "rem": if str("nm") == nil { err = "What should Lullo remind you about?"; return }; f["nm"] = str("nm"); f["rp"] = str("rp"); f["pu"] = yes("pu"); f["dn"] = yes("dn"); f["n"] = nil
        case "milk": if num("ml") == nil { err = "Enter the amount."; return }; f["ml"] = num("ml"); f["st"] = s("st"); f["pa"] = whole("pa"); f["lb"] = str("lb"); f["lc"] = str("lc")
        case "rtn": if str("nm") == nil { err = "Give it a name."; return }; f["nm"] = str("nm"); f["ca"] = s("ca"); f["tm"] = whole("tm") ?? 540; f["dw"] = whole("dw") ?? 127; f["on"] = yes("on", true); f["pu"] = yes("pu")
        default: break }
        if w.put(f) { close() } else { err = Self.no } }
    private static let no = "Lullo can’t save that. Check the times and amounts: an end must be after its start, and sleep can’t be longer than 2 days." }
private struct Feedback: View { let w: Watcher; let r: Rec; let close: () -> Void; @State private var o: [String] = []; @State private var nc = ""
    var body: some View { Group { Txt("What helped? (optional)", bold: true); Flow { ForEach(Lists.shared.outcomes, id: \.id) { x in Pick(x.label, o.contains(x.id), check: true) { if o.contains(x.id) { o.removeAll { $0 == x.id } } else { o.append(x.id) } } } }
        Choice("Wasn’t crying?", [("", "It was crying")] + Lists.shared.notCrying.map { ($0.id, $0.label) }, nc) { nc = $0 }; Txt("Your notes stay in your home. If the owner turned on sound analysis, they help it label sounds here; they never change alerts.", mute: true, small: true)
        Btn("Save", wide: true, main: true) { w.act { $0.care.feedback(id: r.id, outcomes: o, notCrying: nc) }; close() } }.onAppear { o = r.strings(k: "o"); nc = r.s("nc") } } }

struct PvScroll<C: View>: View { @ViewBuilder let c: C; var body: some View { if Pv.has("noscroll") { c.frame(maxHeight: .infinity, alignment: .top) } else { ScrollView { c } } } }
struct PvEnd: ViewModifier { @Binding var ask: Ask?; func body(content: Content) -> some View { if Pv.has("noask") { content } else { content.scrollDismissesKeyboard(.interactively).asking($ask) } } }
