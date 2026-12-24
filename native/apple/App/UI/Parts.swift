import LulloCore
import SwiftUI

/// Colour roles (docs/DESIGN_SYSTEM.md). Screens use roles, never raw colours; "T" roles are for text and icons on surfaces.
struct Roles { let bg, p1, p2, line, ink, mute, glow, onGlow, glowT, rose, onRose, roseT, deep, onDeep, deepT, warn, onWarn, warnT: Color; let dark: Bool; let hex: [UInt32]
    init(_ h: [UInt32], _ dark: Bool) { let c = h.map(Color.init(hex:)); bg = c[0]; p1 = c[1]; p2 = c[2]; line = c[3]; ink = c[4]; mute = c[5]; glow = c[6]; onGlow = c[7]; glowT = c[8]; rose = c[9]; onRose = c[10]; roseT = c[11]; deep = c[12]; onDeep = c[13]; deepT = c[14]; warn = c[15]; onWarn = c[16]; warnT = c[17]; self.dark = dark; hex = h }
    static let midnight = Roles([0x0f1724, 0x18233a, 0x22304d, 0x3a4d72, 0xeef3fb, 0xa9b8d1, 0x7cc4ff, 0x08182b, 0x7cc4ff, 0xff5d6c, 0x1f0509, 0xff7f8b, 0x5fd3b0, 0x0f1724, 0x6fdcbc, 0xffc266, 0x2a1a00, 0xffc670], true)
    static let daylight = Roles([0xeef2f8, 0xffffff, 0xe3eaf4, 0xc6d2e3, 0x0f1d36, 0x45556f, 0x0b67b3, 0xffffff, 0x0a5ea3, 0xd42638, 0xffffff, 0xb3172a, 0x1c9a79, 0x0f1724, 0x0a6b53, 0xc97f00, 0x2a1a00, 0x8a4f00], false)
    static let night = Roles([0x03060c, 0x0a1019, 0x111a29, 0x1f2c42, 0xc4cedd, 0x8b98ad, 0x5a9ad0, 0x020c18, 0x71ade0, 0xe0475a, 0x1a0407, 0xf07480, 0x4db394, 0x000000, 0x5cc3a3, 0xc99a4e, 0x140c00, 0xd8ab62], true)
    func tone(_ t: String) -> Color { switch t { case "cry", "off": roseT; case "fuss", "warn": warnT; case "quiet": deepT; default: mute } }
}
/// Overlays on the live picture and the black night screens keep these in every theme.
enum Fixed { static let scrim = Color(hex: 0x080d18).opacity(0.7), ink = Color(hex: 0xeef3fb), clock = Color(hex: 0xd3dbe7), dim = Color(hex: 0x717d93), rose = Color(hex: 0xf07480), calm = Color(hex: 0x4db394), warn = Color(hex: 0xc99a4e)
    static func tone(_ t: String, _ other: Color) -> Color { switch t { case "cry", "off": rose; case "fuss", "warn": warn; case "quiet": other == dim ? calm : other; default: other } } }
extension Color { init(hex: UInt32) { self.init(.sRGB, red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255) } }

private struct RolesKey: EnvironmentKey { static let defaultValue = Roles.midnight }
private struct ScaleKey: EnvironmentKey { static let defaultValue: CGFloat = 1 }
private struct PadKey: EnvironmentKey { static let defaultValue: CGFloat = 18 }
extension EnvironmentValues { var roles: Roles { get { self[RolesKey.self] } set { self[RolesKey.self] = newValue } }; var scale: CGFloat { get { self[ScaleKey.self] } set { self[ScaleKey.self] = newValue } }; var pad: CGFloat { get { self[PadKey.self] } set { self[PadKey.self] = newValue } } }

/// Lullo's look: theme, text size and density from this device's preferences.
struct Themed<C: View>: View { let prefs: Prefs?; @ViewBuilder let content: C; @Environment(\.colorScheme) private var system
    var body: some View { let t = prefs?.theme ?? "dark"; let r = t == "light" ? Roles.daylight : t == "dark" ? .midnight : t == "night" ? .night : system == .dark ? .midnight : .daylight; let s: CGFloat = prefs?.text == "l" ? 1.125 : prefs?.text == "xl" ? 1.25 : 1
        content.environment(\.roles, r).environment(\.scale, s).environment(\.pad, prefs?.compact == true ? 13 : 18).tint(r.glow).preferredColorScheme(t == "system" ? nil : r.dark ? .dark : .light).transaction { if prefs?.still == true { $0.animation = nil; $0.disablesAnimations = true } } } }
/// Lullo's typefaces, following the phone's own text size.
struct Face: ViewModifier { let size: CGFloat; let weight: String; @Environment(\.scale) private var scale
    func body(content: Content) -> some View { content.font(.custom(weight == "Serif" ? "YoungSerif-Regular" : "NunitoSansLullo-" + weight, size: size * scale, relativeTo: size >= 20 ? .title2 : size <= 13 ? .caption : .body)) } }
extension View { func face(_ s: CGFloat, _ w: String = "Regular") -> some View { modifier(Face(size: s, weight: w)) }; func ink(_ c: Color) -> some View { foregroundStyle(c) } }

/// Draws Lullo's icons from the same path data as the web app.
struct Drawn: Shape { let d: String
    private static var made: [String: Path] = [:]
    func path(in r: CGRect) -> Path { let p = Self.made[d] ?? { let x = Self.read(d); Self.made[d] = x; return x }(); let k = min(r.width, r.height) / 24; return p.applying(CGAffineTransform(a: k, b: 0, c: 0, d: k, tx: r.minX, ty: r.minY)) }
    /// A small SVG path reader: M L H V C S Q T A Z and their relative forms.
    static func read(_ d: String) -> Path {
        var p = Path(), at = CGPoint.zero, start = CGPoint.zero, ctl: CGPoint?, cmd: Character = "M"; let u = Array(d); var i = 0
        func gap() { while i < u.count, u[i] == " " || u[i] == "," || u[i] == "\n" { i += 1 } }
        func num() -> CGFloat { gap(); var s = ""; if i < u.count, u[i] == "-" || u[i] == "+" { s.append(u[i]); i += 1 }; var dot = false; while i < u.count, u[i].isNumber || u[i] == "." && !dot || u[i] == "e" { if u[i] == "." { dot = true }; if u[i] == "e" { s.append("e"); i += 1; if i < u.count, u[i] == "-" { s.append("-"); i += 1 }; continue }; s.append(u[i]); i += 1 }; return CGFloat(Double(s) ?? 0) }
        func flag() -> Bool { gap(); let f = i < u.count && u[i] == "1"; i += 1; return f }
        while true { gap(); if i >= u.count { break }; let before = i; if u[i].isLetter { cmd = u[i]; i += 1 } else if cmd == "M" { cmd = "L" } else if cmd == "m" { cmd = "l" }
            let rel = cmd.isLowercase; func pt() -> CGPoint { let x = num(), y = num(); return rel ? CGPoint(x: at.x + x, y: at.y + y) : CGPoint(x: x, y: y) }; func mirror() -> CGPoint { ctl.map { CGPoint(x: 2 * at.x - $0.x, y: 2 * at.y - $0.y) } ?? at }; var keep: CGPoint?
            switch cmd.uppercased() {
            case "M": at = pt(); start = at; p.move(to: at)
            case "L": at = pt(); p.addLine(to: at)
            case "H": let x = num(); at.x = rel ? at.x + x : x; p.addLine(to: at)
            case "V": let y = num(); at.y = rel ? at.y + y : y; p.addLine(to: at)
            case "C": let a = pt(), b = pt(), e = pt(); p.addCurve(to: e, control1: a, control2: b); keep = b; at = e
            case "S": let a = mirror(), b = pt(), e = pt(); p.addCurve(to: e, control1: a, control2: b); keep = b; at = e
            case "Q": let a = pt(), e = pt(); p.addQuadCurve(to: e, control: a); keep = a; at = e
            case "T": let a = mirror(), e = pt(); p.addQuadCurve(to: e, control: a); keep = a; at = e
            case "A": let rx = abs(num()), ry = abs(num()), rot = num() * .pi / 180, large = flag(), sweep = flag(), e = pt(); arc(&p, at, e, rx, ry, rot, large, sweep); at = e
            case "Z": p.closeSubpath(); at = start
            default: return p }
            ctl = keep; if i == before { break } }
        return p }
    private static func arc(_ p: inout Path, _ a: CGPoint, _ b: CGPoint, _ r1: CGFloat, _ r2: CGFloat, _ f: CGFloat, _ large: Bool, _ sweep: Bool) {
        guard r1 > 0, r2 > 0, a != b else { p.addLine(to: b); return }; let dx = (a.x - b.x) / 2, dy = (a.y - b.y) / 2, x = cos(f) * dx + sin(f) * dy, y = -sin(f) * dx + cos(f) * dy; let over = x * x / (r1 * r1) + y * y / (r2 * r2), k = over > 1 ? over.squareRoot() : 1, rx = r1 * k, ry = r2 * k
        let q = max(0, (rx * rx * ry * ry - rx * rx * y * y - ry * ry * x * x) / (rx * rx * y * y + ry * ry * x * x)).squareRoot() * (large == sweep ? -1 : 1), cx = q * rx * y / ry, cy = -q * ry * x / rx
        let t = CGAffineTransform(translationX: cos(f) * cx - sin(f) * cy + (a.x + b.x) / 2, y: sin(f) * cx + cos(f) * cy + (a.y + b.y) / 2).rotated(by: f).scaledBy(x: rx, y: ry); let s = atan2((y - cy) / ry, (x - cx) / rx), e = atan2((-y - cy) / ry, (-x - cx) / rx)
        var o = Path(); o.addArc(center: .zero, radius: 1, startAngle: .radians(s), endAngle: .radians(e), clockwise: !sweep, transform: t); var first = true; o.forEach { switch $0 { case .move: first = false; case .line(let l): if !first { p.addLine(to: l) }; first = false; case .curve(let e, let c1, let c2): p.addCurve(to: e, control1: c1, control2: c2); default: break } } }
}
struct Ic: View { let k: String; var size: CGFloat = 22; var color: Color?; var label: String?; @ScaledMetric(relativeTo: .body) private var one: CGFloat = 1
    init(_ k: String, _ color: Color? = nil, size: CGFloat = 22, label: String? = nil) { self.k = k; self.color = color; self.size = size; self.label = label }
    private func drawn(_ s: CGFloat) -> some View { Drawn(d: paths[k] ?? paths["help"]!).stroke(style: StrokeStyle(lineWidth: 1.8 * s / 24, lineCap: .round, lineJoin: .round)).frame(width: s, height: s) }
    /// Without a colour of its own, an icon takes the colour of the text beside it.
    var body: some View { let s = size * min(one, 1.8); Group { if let color { drawn(s).foregroundStyle(color) } else { drawn(s) } }.accessibilityHidden(label == nil).accessibilityLabel(label ?? "") } }

struct Txt: View { let t: String; var mute = false, small = false, bold = false; var color: Color?; @Environment(\.roles) private var r
    init(_ t: String, mute: Bool = false, small: Bool = false, bold: Bool = false, color: Color? = nil) { self.t = t; self.mute = mute; self.small = small; self.bold = bold; self.color = color }
    var body: some View { Text(t).face(small ? 14 : 16, bold ? "Bold" : "Regular").ink(color ?? (mute ? r.mute : r.ink)).fixedSize(horizontal: false, vertical: true) } }
struct Title: View { let t: String; @Environment(\.roles) private var r; init(_ t: String) { self.t = t }; var body: some View { Text(t).face(28, "Serif").ink(r.ink).fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader) } }
struct Sub: View { let t: String; @Environment(\.roles) private var r; init(_ t: String) { self.t = t }; var body: some View { Text(t).face(20, "Serif").ink(r.ink).fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader) } }
/// A code people compare or type: a plain typeface, so 1, l and I can be told apart, and read out letter by letter.
struct Code: View { let t: String; @Environment(\.roles) private var r; init(_ t: String) { self.t = t }; var body: some View { Text(t).font(.system(.title, design: .monospaced).bold()).ink(r.ink).accessibilityLabel(t.map(String.init).joined(separator: " ")) } }
struct Safety: View { var body: some View { Txt("Lullo is not a medical device and does not monitor breathing.", mute: true, small: true) } }
struct Badge: View { let t: String; @Environment(\.roles) private var r; init(_ t: String) { self.t = t }; var body: some View { Text(t).face(12, "Bold").ink(r.mute).padding(.horizontal, 10).padding(.vertical, 4).background(r.p2, in: Capsule()) } }

/// Lays children out in rows, wrapping on narrow phones and with large text.
struct Flow: Layout { var gap: CGFloat = 8
    private func rows(_ w: CGFloat, _ s: Subviews) -> [(CGPoint, CGSize)] { var o: [(CGPoint, CGSize)] = [], x: CGFloat = 0, y: CGFloat = 0, h: CGFloat = 0; for v in s { var z = v.sizeThatFits(.unspecified); if z.width > w { z = v.sizeThatFits(ProposedViewSize(width: w, height: nil)) }; if x > 0 && x + z.width > w + 0.5 { x = 0; y += h + gap; h = 0 }; o.append((CGPoint(x: x, y: y), z)); x += z.width + gap; h = max(h, z.height) }; return o }
    func sizeThatFits(proposal p: ProposedViewSize, subviews s: Subviews, cache: inout ()) -> CGSize { let r = rows(p.width ?? .infinity, s); return CGSize(width: p.width ?? r.map { $0.0.x + $0.1.width }.max() ?? 0, height: r.map { $0.0.y + $0.1.height }.max() ?? 0) }
    func placeSubviews(in b: CGRect, proposal p: ProposedViewSize, subviews s: Subviews, cache: inout ()) { for (v, r) in zip(s, rows(b.width, s)) { v.place(at: CGPoint(x: b.minX + r.0.x, y: b.minY + r.0.y), proposal: ProposedViewSize(r.1)) } } }

/// One row where everything fits; otherwise the first child gets a row of its own and the rest follow below. The views stay the same ones either way, so a held button stays held.
/// `lead`: the first child needs only this much room and takes all that is left, and the others go under it at full width.
struct Fit: Layout { var gap: CGFloat = 6; var lead: CGFloat?
    private func plan(_ w: CGFloat, _ s: Subviews) -> [(CGPoint, CGSize)] {
        guard !s.isEmpty else { return [] }; var x = s.map { $0.sizeThatFits(.unspecified).width }; if let lead { x[0] = min(x[0], lead) }
        func size(_ i: Int, _ w: CGFloat) -> CGSize { CGSize(width: w, height: s[i].sizeThatFits(ProposedViewSize(width: w, height: nil)).height) }
        let need = x.reduce(0, +) + gap * CGFloat(s.count - 1); var o: [(CGPoint, CGSize)] = []
        if need <= w + 0.5 { let more = w.isFinite ? max(0, w - need) : 0; if lead != nil { x[0] += more } else { x = x.map { $0 + more / CGFloat(s.count) } }
            let z = x.indices.map { size($0, x[$0]) }, h = z.map(\.height).max()!; var at: CGFloat = 0; for v in z { o.append((CGPoint(x: at, y: (h - v.height) / 2), v)); at += v.width + gap }; return o }
        var at: CGFloat = 0, y: CGFloat = 0, h: CGFloat = 0; for i in s.indices { let z = size(i, i == 0 || lead != nil ? w : min(w, x[i])); if at > 0 && at + z.width > w + 0.5 { at = 0; y += h + gap; h = 0 }; o.append((CGPoint(x: at, y: y), z)); at += z.width + gap; h = max(h, z.height) }; return o }
    func sizeThatFits(proposal p: ProposedViewSize, subviews s: Subviews, cache: inout ()) -> CGSize { let r = plan(p.width ?? .infinity, s); return CGSize(width: r.map { $0.0.x + $0.1.width }.max() ?? 0, height: r.map { $0.0.y + $0.1.height }.max() ?? 0) }
    func placeSubviews(in b: CGRect, proposal p: ProposedViewSize, subviews s: Subviews, cache: inout ()) { for (v, r) in zip(s, plan(b.width, s)) { v.place(at: CGPoint(x: b.minX + r.0.x, y: b.minY + r.0.y), proposal: ProposedViewSize(r.1)) } } }

struct Panel<C: View>: View { var title: String?; var badge: String?; var tone: Color?; let content: C; @Environment(\.roles) private var r; @Environment(\.pad) private var pad
    init(_ title: String? = nil, badge: String? = nil, tone: Color? = nil, @ViewBuilder content: () -> C) { self.title = title; self.badge = badge; self.tone = tone; self.content = content() }
    var body: some View { VStack(alignment: .leading, spacing: 10) { if let title { HStack { Sub(title); Spacer(minLength: 8); if let badge { Badge(badge) } } }; content }.frame(maxWidth: .infinity, alignment: .leading).padding(pad).background(r.p1, in: RoundedRectangle(cornerRadius: 20)).overlay(RoundedRectangle(cornerRadius: 20).stroke(tone ?? r.line)) } }

/// A button at least 48 pt high. `main`: the screen's one primary action.
struct Btn: View { let t: String; var icon: String?; var wide = false, main = false, danger = false; let go: () -> Void; @Environment(\.roles) private var r; @Environment(\.isEnabled) private var on
    init(_ t: String, icon: String? = nil, wide: Bool = false, main: Bool = false, danger: Bool = false, go: @escaping () -> Void) { self.t = t; self.icon = icon; self.wide = wide; self.main = main; self.danger = danger; self.go = go }
    var body: some View { let fg = !on ? r.mute : main ? r.onGlow : danger ? r.roseT : r.ink
        Button(action: go) { HStack(spacing: 8) { if let icon { Ic(icon, size: 20) }; Text(t).face(16, "Bold").multilineTextAlignment(.center) }.frame(maxWidth: wide ? .infinity : nil, minHeight: 28).padding(.horizontal, 16).padding(.vertical, 10).ink(fg).background(!on ? r.p2.opacity(0.5) : main ? r.glow : danger ? .clear : r.p2, in: RoundedRectangle(cornerRadius: 14)).overlay { if danger { RoundedRectangle(cornerRadius: 14).stroke(r.roseT) } }.contentShape(Rectangle()) }.buttonStyle(Press()) } }
struct Press: ButtonStyle { func makeBody(configuration c: Configuration) -> some View { c.label.opacity(c.isPressed ? 0.7 : 1) } }
struct IconBtn: View { let k, label: String; var on: Bool?; let go: () -> Void; @Environment(\.roles) private var r
    init(_ k: String, _ label: String, on: Bool? = nil, go: @escaping () -> Void) { self.k = k; self.label = label; self.on = on; self.go = go }
    var body: some View { Button(action: go) { VStack(spacing: 3) { Ic(k); Text(label).face(12, "Bold").lineLimit(1) }.frame(maxWidth: .infinity, minHeight: 44).padding(6).ink(on == true ? r.onGlow : r.ink).background(on == true ? r.glow : r.p2, in: RoundedRectangle(cornerRadius: 14)) }.buttonStyle(Press()).accessibilityLabel(label).accessibilityAddTraits(on == true ? .isSelected : []) } }
struct Tap: View { let k, label: String; var color: Color?; let go: () -> Void; init(_ k: String, _ label: String, _ color: Color? = nil, go: @escaping () -> Void) { self.k = k; self.label = label; self.color = color; self.go = go }
    @Environment(\.roles) private var r; @Environment(\.isEnabled) private var on
    var body: some View { Button(action: go) { Ic(k, !on ? r.line : color ?? r.ink).frame(width: 48, height: 48).contentShape(Rectangle()) }.accessibilityLabel(label) } }

struct Switched: View { let title: String; var about: String?; let on: Bool; let set: (Bool) -> Void
    init(_ title: String, _ about: String? = nil, _ on: Bool, set: @escaping (Bool) -> Void) { self.title = title; self.about = about; self.on = on; self.set = set }
    var body: some View { Toggle(isOn: Binding(get: { on }, set: set)) { VStack(alignment: .leading, spacing: 2) { Txt(title, bold: true); if let about { Txt(about, mute: true, small: true) } } }.frame(minHeight: 48) } }
struct Acted: View { let title: String; var about: String?; let action: String; var danger = false; let go: () -> Void
    init(_ title: String, _ about: String?, _ action: String, danger: Bool = false, go: @escaping () -> Void) { self.title = title; self.about = about; self.action = action; self.danger = danger; self.go = go }
    var body: some View { HStack(spacing: 12) { VStack(alignment: .leading, spacing: 2) { Txt(title, bold: true); if let about, !about.isEmpty { Txt(about, mute: true, small: true) } }; Spacer(minLength: 0); Btn(action, danger: danger, go: go) } } }
struct Choice<T: Hashable>: View { var label: String?; let options: [(T, String)]; let value: T; let set: (T) -> Void; @Environment(\.roles) private var r
    init(_ label: String?, _ options: [(T, String)], _ value: T, set: @escaping (T) -> Void) { self.label = label; self.options = options; self.value = value; self.set = set }
    var body: some View { VStack(alignment: .leading, spacing: 6) { if let label { Txt(label, bold: true) }; Flow { ForEach(options, id: \.0) { o in Pick(o.1, o.0 == value) { set(o.0) } } } } } }
extension Choice where T == String { init(_ label: String?, _ o: [Option], _ value: String, set: @escaping (String) -> Void) { self.init(label, o.map { ($0.id, $0.label) }, value, set: set) } }
struct Pick: View { let t: String; let on: Bool; var check = false; let go: () -> Void; @Environment(\.roles) private var r
    init(_ t: String, _ on: Bool, check: Bool = false, go: @escaping () -> Void) { self.t = t; self.on = on; self.check = check; self.go = go }
    var body: some View { Button(action: go) { HStack(spacing: 6) { if on && check { Ic("check", size: 18) }; Text(t).face(16, "Bold") }.frame(minHeight: 28).padding(.horizontal, 14).padding(.vertical, 10).ink(on ? r.onGlow : r.ink).background(on ? r.glow : r.p2, in: RoundedRectangle(cornerRadius: 14)) }.buttonStyle(Press()).accessibilityAddTraits(on ? .isSelected : []) } }
struct Slide: View { let label, shown: String; let value: Int; let range: ClosedRange<Int>; let set: (Int) -> Void; @State private var v: Double?
    init(_ label: String, _ shown: String, _ value: Int, _ range: ClosedRange<Int>, set: @escaping (Int) -> Void) { self.label = label; self.shown = shown; self.value = value; self.range = range; self.set = set }
    var body: some View { VStack(spacing: 2) { HStack { Txt(label, bold: true); Spacer(); Txt(shown, mute: true) }
        Slider(value: Binding(get: { v ?? Double(value) }, set: { v = $0 }), in: Double(range.lowerBound)...Double(range.upperBound), step: 1) { moving in if !moving, let x = v { set(Int(x)); v = nil } }.frame(minHeight: 44) }
        // one adjustable element, covering the words as well as the track
        .accessibilityElement(children: .ignore).accessibilityLabel(label).accessibilityValue(shown).accessibilityAdjustableAction { d in let s = max(1, (range.upperBound - range.lowerBound) / 10); set(min(max(value + (d == .increment ? s : -s), range.lowerBound), range.upperBound)) } } }
struct Field: View { let label: String; let value: String; var number = false; var lines = 1; let set: (String) -> Void; @Environment(\.roles) private var r; @FocusState private var focus: Bool
    init(_ label: String, _ value: String, number: Bool = false, lines: Int = 1, set: @escaping (String) -> Void) { self.label = label; self.value = value; self.number = number; self.lines = lines; self.set = set }
    var body: some View { VStack(alignment: .leading, spacing: 6) { Txt(label, small: true, bold: true).accessibilityHidden(true)
        TextField("", text: Binding(get: { value }, set: { if $0 != value { set($0) } }), axis: lines > 1 ? .vertical : .horizontal).lineLimit(lines > 1 ? lines...8 : 1...1).keyboardType(number ? .decimalPad : .default).autocorrectionDisabled(lines == 1).focused($focus).face(16).ink(r.ink).padding(.horizontal, 14).frame(minHeight: 48).background(r.bg, in: RoundedRectangle(cornerRadius: 12)).overlay(RoundedRectangle(cornerRadius: 12).stroke(focus ? r.glow : r.mute)).accessibilityLabel(label) } } }

/// A line in a list: icon, text, and something to open.
struct Line: View { var icon: String?; let title: String; var about: String?; var go: (() -> Void)?; @Environment(\.roles) private var r
    init(_ icon: String?, _ title: String, _ about: String? = nil, go: (() -> Void)? = nil) { self.icon = icon; self.title = title; self.about = about; self.go = go }
    private var row: some View { HStack(spacing: 12) { if let icon { Ic(icon, r.mute) }; VStack(alignment: .leading, spacing: 1) { Txt(title); if let about, !about.isEmpty { Txt(about, mute: true, small: true) } }; Spacer(minLength: 0) }.frame(minHeight: 48).contentShape(Rectangle()) }
    var body: some View { if let go { Button(action: go) { row }.buttonStyle(Press()) } else { row.accessibilityElement(children: .combine) } } }
struct Banner: View { let t: String; var alarm = true; @Environment(\.roles) private var r; init(_ t: String, alarm: Bool = true) { self.t = t; self.alarm = alarm }
    var body: some View { HStack(spacing: 10) { Ic("alert"); Text(t).face(16, "Bold").fixedSize(horizontal: false, vertical: true); Spacer(minLength: 0) }.ink(alarm ? r.onRose : r.onWarn).padding(14).background(alarm ? r.rose : r.warn, in: RoundedRectangle(cornerRadius: 14)).accessibilityElement(children: .combine).onAppear { tell(t, urgent: alarm) } } }
/// Reads something out with VoiceOver, once.
func tell(_ t: String, urgent: Bool = false) { var a = AttributedString(t); a.accessibilitySpeechAnnouncementPriority = urgent ? .high : .default; AccessibilityNotification.Announcement(a).post() }
struct Folded<C: View>: View { let title: String; @ViewBuilder let content: C; @State private var open = false; @Environment(\.roles) private var r
    var body: some View { VStack(alignment: .leading, spacing: 8) { Button { open.toggle() } label: { HStack { Txt(title, bold: true); Spacer(); Ic(open ? "up" : "down", r.mute) }.frame(minHeight: 48).contentShape(Rectangle()) }.buttonStyle(Press()).accessibilityValue(open ? "Expanded" : "Collapsed"); if open { content } } } }

/// A question before something that can't be undone.
struct Ask: Identifiable { let id = UUID(); let title, text, yes: String; var danger = true; let then: () -> Void }
extension View {
    func asking(_ a: Binding<Ask?>) -> some View { alert(a.wrappedValue?.title ?? "", isPresented: Binding(get: { a.wrappedValue != nil }, set: { if !$0 { a.wrappedValue = nil } }), presenting: a.wrappedValue) { x in Button(x.yes, role: x.danger ? .destructive : nil) { x.then() }; Button("Cancel", role: .cancel) {} } message: { Text($0.text) } }
    /// A form that slides up from the bottom, in Lullo's own colours.
    func form<C: View>(_ title: String, _ on: Binding<Bool>, @ViewBuilder _ content: @escaping () -> C) -> some View { form(title, on, content) { EmptyView() } }
    func form<C: View, F: View>(_ title: String, _ on: Binding<Bool>, @ViewBuilder _ content: @escaping () -> C, @ViewBuilder foot: @escaping () -> F) -> some View { modifier(Sheeted(title: title, on: on, inner: content, foot: foot)) }
}
private struct Sheeted<C: View, F: View>: ViewModifier { let title: String; @Binding var on: Bool; @ViewBuilder let inner: () -> C; @ViewBuilder let foot: () -> F; @Environment(\.roles) private var r; @Environment(\.scale) private var s; @Environment(\.pad) private var p; @Environment(Lullo.self) private var app
    func body(content: Content) -> some View { content.sheet(isPresented: $on) { Paper(title: title, close: { on = false }) { inner() } foot: { foot() }.background(r.p1.ignoresSafeArea()).environment(\.roles, r).environment(\.scale, s).environment(\.pad, p).environment(app).tint(r.glow).presentationDetents([.large]).presentationDragIndicator(.visible) } } }

/// A form's page: its title and Close, what it asks, and its main button. On an iPad the first and last stay outside the scrolling part, so they are always
/// in view above the keyboard, and so a touch on them counts: iPadOS can put its keyboard away at a touch inside a scrolling part, which moves the form from under the finger.
struct Paper<C: View, F: View>: View { let title: String; let close: () -> Void; @ViewBuilder let content: C; @ViewBuilder let foot: F
    private static var pad: Bool { UIDevice.current.userInterfaceIdiom == .pad }
    private var head: some View { HStack { Sub(title); Spacer(); Btn("Close", go: close) } }
    private func wide<V: View>(_ v: V) -> some View { v.frame(maxWidth: 640, alignment: .leading).frame(maxWidth: .infinity) }
    var body: some View { let pad = Self.pad; VStack(spacing: 0) {
        if pad { wide(head).padding(.horizontal, 20).padding(.vertical, 14) }
        ScrollView { wide(VStack(alignment: .leading, spacing: 14) { if !pad { head }; content; if !pad { foot } }).padding(.horizontal, 20).padding(.vertical, pad ? 6 : 20) }.scrollDismissesKeyboard(.interactively)
        if pad { wide(VStack(alignment: .leading, spacing: 10) { foot }).padding(.horizontal, 20).padding(.vertical, 14) } } } }

/// The room's sound level over the last 20 seconds, with the crying line. The state is in words next to it.
struct Meter: View { let levels: [Double]; let cry: Double; var dim = false; @Environment(\.roles) private var r
    var body: some View { Canvas { g, z in let w = z.width / 60, l = levels.suffix(60); for (i, v) in l.enumerated() { let h = z.height * min(1, max(0.03, v)); g.fill(Path(roundedRect: CGRect(x: CGFloat(60 - l.count + i) * w + w * 0.2, y: z.height - h, width: w * 0.6, height: h), cornerRadius: w * 0.3), with: .color(dim ? Fixed.dim : v > cry ? r.rose : r.glow)) }
        var p = Path(); p.move(to: CGPoint(x: 0, y: z.height * (1 - cry))); p.addLine(to: CGPoint(x: z.width, y: z.height * (1 - cry))); g.stroke(p, with: .color(dim ? Fixed.dim : r.mute), style: StrokeStyle(lineWidth: 1, dash: [5, 4])) }.frame(height: 44).accessibilityElement().accessibilityLabel("Sound level in the nursery") } }

/// Groups a code in fours so it is easy to read out.
func fours(_ s: String) -> String { stride(from: 0, to: s.count, by: 4).map { String(s.dropFirst($0).prefix(4)) }.joined(separator: " ") }
func shortId(_ s: String) -> String { s.count >= 8 ? s.prefix(4) + "-" + s.dropFirst(4).prefix(4) : s }
func list(_ l: String...) -> String { l.filter { !$0.isEmpty }.joined(separator: " · ") }
func size(_ n: Int, _ one: String, _ many: String) -> String { "\(n) \(n == 1 ? one : many)" }

/// Hands a file or text to the phone's own share sheet. Files are made for this and deleted afterwards.
enum Share {
    private static var top: UIViewController? { var v = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow?.rootViewController }.first; while let n = v?.presentedViewController { v = n }; return v }
    private static func show(_ item: Any, _ done: @escaping () -> Void = {}) { let a = UIActivityViewController(activityItems: [item], applicationActivities: nil); a.completionWithItemsHandler = { _, _, _, _ in done() }; guard let t = top else { return }; a.popoverPresentationController?.sourceView = t.view; a.popoverPresentationController?.sourceRect = CGRect(x: t.view.bounds.midX, y: t.view.bounds.midY, width: 0, height: 0); a.popoverPresentationController?.permittedArrowDirections = []; t.present(a, animated: true) }
    static func text(_ s: String) { show(s) }
    static func file(_ name: String, _ s: String) { let d = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString); try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true); let u = d.appendingPathComponent(name); if (try? Data(s.utf8).write(to: u, options: .completeFileProtection)) != nil { show(u) { try? FileManager.default.removeItem(at: d) } } }
    static func print(_ title: String, _ html: String) { let c = UIPrintInteractionController.shared; let i = UIPrintInfo.printInfo(); i.jobName = title; i.outputType = .general; c.printInfo = i; let f = UIMarkupTextPrintFormatter(markupText: html); f.perPageContentInsets = UIEdgeInsets(top: 48, left: 48, bottom: 48, right: 48); c.printFormatter = f; c.present(animated: true) }
}
