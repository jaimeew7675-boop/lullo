import AVFoundation
import LulloCore
import Photos
import SwiftUI

/// The screens' own place in the app; moving around never touches the connection.
@Observable final class Place { var sec: String; var care = "today"; var full = false; var stand = false; var pic = false; var by: CGFloat = 1; var at = CGSize.zero; init(_ s: String) { sec = s }
    func zoom(_ s: CGFloat, _ o: CGSize, _ z: CGSize) { by = min(4, max(1, s)); let mx = z.width * (by - 1) / 2, my = z.height * (by - 1) / 2; at = CGSize(width: min(mx, max(-mx, o.width)), height: min(my, max(-my, o.height))) } }
private let sections = [("home", "Home", "home"), ("monitor", "Monitor", "video"), ("soothe", "Soothe", "music"), ("care", "Care", "heart"), ("settings", "Settings", "sliders")]

struct Caregiver: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r; @State private var place: Place?; @Environment(\.dynamicTypeSize) private var type; @Environment(\.verticalSizeClass) private var tall
    var body: some View { Group { if let place { inside(place).environment(place) } else { r.bg } }.onAppear { if place == nil { place = Place(app.prefs.start) }; w.host.screen.prepare(automatic: true) } }
    @ViewBuilder private func inside(_ p: Place) -> some View {
        if p.stand { Nightstand(w: w) { p.stand = false }.environment(\.roles, .midnight).environment(\.colorScheme, .dark) } else if p.full { FullPicture(w: w) { p.full = false } } else {
            GeometryReader { g in let big = type >= .accessibility1, wide = tall != .compact && g.size.width >= (big ? 1180 : 840), rail: CGFloat = big ? 250 : 168, picture = p.sec == "home" || p.sec == "monitor", high = max(0, min((g.size.width - 24) * 9 / 16, g.size.height * 0.36))
                // The four parts are always the same views, and only their places change. Turning the phone, resizing the window or larger text must never close a form or lose what was typed.
                let side = tall == .compact, lead = big && picture && !wide && !side
                Deck(mode: wide ? .wide(rail) : side ? .side : .stack) {
                    VStack(spacing: 0) { if wide { Rail(w: w, width: rail) } }
                    VStack(spacing: 0) {
                        if wide || side { ScrollView { VStack(spacing: wide ? 12 : 8) { Stage(w: w); Status(w: w); Tools(w: w) }.padding(wide ? 16 : 12) } } // on its side, a phone keeps the picture beside the page
                        else if picture { VStack(spacing: 8) { if big { Alarms(w: w) }; Stage(w: w).frame(height: high); if !big { Status(w: w); Tools(w: w) } }.padding(.horizontal, 12).padding(.vertical, 8) }
                        else { Bar(w: w) } }
                    Sections(w: w).environment(\.lead, lead ? w : nil) // very large text: the state and its buttons scroll with the page, so the picture isn't squeezed away
                    VStack(spacing: 0) { if !wide { Tabs() } } }
            }.background(r.bg.ignoresSafeArea()).overlay(alignment: .bottom) { Snack(w: w) }.form("Picture", Binding(get: { p.pic }, set: { p.pic = $0 })) { PictureSettings(w: w, z: p) { p.pic = false } } } } }
/// Places the side menu, the picture, the page and the tabs, in that order.
private struct Deck: Layout { enum Mode { case wide(CGFloat), side, stack }; let mode: Mode
    func sizeThatFits(proposal p: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize { p.replacingUnspecifiedDimensions() }
    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews s: Subviews, cache: inout ()) {
        func put(_ i: Int, _ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) { s[i].place(at: CGPoint(x: b.minX + x, y: b.minY + y), proposal: ProposedViewSize(width: max(0, w), height: max(0, h))) }
        let W = b.width, H = b.height, foot = { (w: CGFloat) in s[3].sizeThatFits(ProposedViewSize(width: w, height: nil)).height }
        switch mode {
        case .wide(let r): let v = (W - r) * 0.54; put(0, 0, 0, r, H); put(1, r, 0, v, H); put(2, r + v, 0, W - r - v, H); put(3, 0, H, 0, 0)
        case .side: let v = W * 0.5, t = foot(W - v); put(0, 0, 0, 0, 0); put(1, 0, 0, v, H); put(2, v, 0, W - v, H - t); put(3, v, H - t, W - v, t)
        case .stack: let t = foot(W), v = min(H - t, s[1].sizeThatFits(ProposedViewSize(width: W, height: nil)).height); put(0, 0, 0, 0, 0); put(1, 0, 0, W, v); put(2, 0, v, W, H - t - v); put(3, 0, H - t, W, t) } } }
private struct Snack: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { if let n = w.note, app.now - n.0 < 5000 { Txt(n.1).padding(.horizontal, 16).padding(.vertical, 12).background(r.p2, in: RoundedRectangle(cornerRadius: 14)).overlay(RoundedRectangle(cornerRadius: 14).stroke(r.line)).padding(16).padding(.bottom, 68).onAppear { tell(n.1) }.id(n.0) } } }
private struct Sections: View { let w: Watcher; @Environment(Place.self) private var p
    var body: some View { switch p.sec { case "monitor": Monitor(w: w); case "soothe": Soothe(w: w); case "care": CareScreen(w: w); case "settings": Settings(w: w); default: Home(w: w) } } }
/// With very large text, the state and its buttons scroll at the top of the page.
private struct LeadKey: EnvironmentKey { static var defaultValue: Watcher? { nil } }
private extension EnvironmentValues { var lead: Watcher? { get { self[LeadKey.self] } set { self[LeadKey.self] = newValue } } }
/// A section's own scrolling column.
struct Scroll<C: View>: View { @ViewBuilder let content: C; @Environment(\.lead) private var lead; var body: some View { ScrollView { VStack(alignment: .leading, spacing: 12) { if let lead { Status(w: lead, alarms: false); Tools(w: lead) }; content }.frame(maxWidth: 760).padding(.horizontal, 12).padding(.top, 8).padding(.bottom, 24).frame(maxWidth: .infinity) }.scrollDismissesKeyboard(.interactively) } }
private struct Tabs: View { @Environment(Place.self) private var p; @Environment(\.roles) private var r
    var body: some View { HStack(spacing: 0) { ForEach(sections, id: \.0) { k, t, i in let on = p.sec == k; Button { p.sec = k } label: { VStack(spacing: 2) { Ic(i, size: 24); Text(t).face(12, "Bold").lineLimit(1).minimumScaleFactor(0.6) }.ink(on ? r.glowT : r.mute).frame(maxWidth: .infinity, minHeight: 56).contentShape(Rectangle()) }.accessibilityLabel(t).accessibilityAddTraits(on ? [.isSelected, .isButton] : .isButton).accessibilityShowsLargeContentViewer { Text(t) } } }.dynamicTypeSize(...DynamicTypeSize.accessibility1).background(r.p1.ignoresSafeArea(edges: .bottom)) } }
private struct Rail: View { let w: Watcher; let width: CGFloat; @Environment(\.dynamicTypeSize) private var type; @Environment(Place.self) private var p; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { ScrollView { VStack(alignment: .leading, spacing: 6) { Sub(app.prefs.camera(w.slot)).padding(.horizontal, 6).padding(.vertical, 10); ForEach(sections, id: \.0) { k, t, i in let on = p.sec == k; Button { p.sec = k } label: { (type >= .accessibility1 ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 12))) { Ic(i); Text(t).face(16, "Bold") }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 8).ink(on ? r.glowT : r.mute).padding(.horizontal, 12).frame(minHeight: 48).background(on ? r.p2 : r.p1, in: RoundedRectangle(cornerRadius: 12)) }.accessibilityAddTraits(on ? .isSelected : []) } }.padding(12) }.frame(width: width).background(r.p1.ignoresSafeArea()) } }

// ---- the live picture ----
/// Puts the one real video view wherever the picture is shown now.
private struct Screen: UIViewRepresentable { let picture: Picture
    final class Box: UIView { weak var picture: Picture?; override func layoutSubviews() { super.layoutSubviews(); guard let p = picture, p.view.superview === self else { return }; p.view.frame = bounds; CATransaction.begin(); CATransaction.setDisableActions(true); p.layer.frame = bounds; CATransaction.commit() }; override func didMoveToWindow() { super.didMoveToWindow(); if window != nil, let p = picture { take(p) } }; func take(_ p: Picture) { picture = p; if p.view.superview !== self { addSubview(p.view); setNeedsLayout() } } }
    func makeUIView(context: Context) -> Box { let b = Box(); b.picture = picture; return b }
    func updateUIView(_ b: Box, context: Context) {} }
struct Live: View { let w: Watcher; var zoom: Place?; @Environment(Lullo.self) private var app; @State private var by: CGFloat = 1; @State private var at = CGSize.zero
    private var say: String { let s = w.state!; if s.lost { return "Lost connection. Trying again…" }; if !w.connected { return s.message }; if app.prefs.quality(w.slot) == "audio" { return "Audio only. The picture is off to save data." }; if w.look.info?.b("video") == false { return "Sound only: the nursery has no camera." }; if w.look.health?.i("cam") == 2 { return "Camera unavailable" }; return !s.live && !s.frozen ? "Waiting for the picture…" : "" }
    var body: some View { GeometryReader { g in
        ZStack { Color.black; Screen(picture: w.host.screen).aspectRatio(w.ratio, contentMode: .fit).scaleEffect(zoom?.by ?? 1).offset(zoom?.at ?? .zero)
            if !say.isEmpty { Fixed.scrim; Text(say).face(16, "Bold").ink(Fixed.ink).multilineTextAlignment(.center).padding(16) } }
            .overlay(alignment: .topLeading) { if w.state.live || say.isEmpty || w.state.frozen || w.state.lost { HStack(spacing: 6) { Circle().fill(w.state.live ? Fixed.calm : Fixed.warn).frame(width: 8, height: 8); Text(w.state.live ? "Live" : "Not live").face(12, "Bold").ink(Fixed.ink) }.fixedSize().padding(.horizontal, 10).padding(.vertical, 4).background(Fixed.scrim, in: Capsule()).padding(8) } }
            .clipShape(RoundedRectangle(cornerRadius: 16)).contentShape(Rectangle())
            .gesture(MagnifyGesture().onChanged { v in if let z = zoom { z.zoom(by * v.magnification, z.at, g.size) } }.onEnded { _ in by = zoom?.by ?? 1 }, including: zoom == nil ? .none : .all)
            .simultaneousGesture(DragGesture(minimumDistance: 8).onChanged { v in if let z = zoom, z.by > 1 { z.zoom(z.by, CGSize(width: at.width + v.translation.width, height: at.height + v.translation.height), g.size) } }.onEnded { _ in at = zoom?.at ?? .zero }, including: (zoom?.by ?? 1) > 1 ? .all : .none)
            .onChange(of: zoom?.by) { by = zoom?.by ?? 1; at = zoom?.at ?? .zero } } } }
private struct Stage: View { let w: Watcher; @Environment(Place.self) private var p; var body: some View { Live(w: w, zoom: p).aspectRatio(16 / 9, contentMode: .fit).accessibilityElement(children: .contain).accessibilityIdentifier("picture").frame(maxWidth: .infinity) } }

/// The state in words, how loud the room is, and anything wrong.
struct Status: View { let w: Watcher; var alarms = true; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { let s = w.state!
        VStack(alignment: .leading, spacing: 8) { if alarms { Alarms(w: w) }
            HStack { VStack(alignment: .leading, spacing: 2) { Word(w: w); Txt(s.lost ? "Last heard \(app.words.time(t: s.lastSeen))" : w.connected && s.since > 0 ? "since \(app.words.time(t: s.since))" : s.message, mute: true, small: true) }; Spacer(minLength: 8)
                if w.connected && app.now - s.levelAt > 4000 { Txt("No sound data", mute: true, small: true) } else { Meter(levels: w.levels, cry: s.cry).frame(width: 150) } }
            if app.interrupted { Banner("This device can’t play sound right now: a call or another app is using it. Lullo carries on afterwards.") }
            ForEach(s.warnings, id: \.self) { Banner($0, alarm: false) } } } }
struct Alarms: View { let w: Watcher; var body: some View { if w.state.tone == "cry" { Banner("Crying in the nursery") } else if w.state.lost { Banner("Lost connection to the nursery. Check on your baby.") } } }
private struct Word: View { let w: Watcher; @Environment(\.roles) private var r; var body: some View { Text(w.state.word).face(20, "Serif").ink(r.tone(w.state.tone)).fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader).accessibilityIdentifier("state").onChange(of: w.state.word) { _, t in tell(t) } } }

/// Hold to talk. Its width never changes while held: another layout would end the talk. With VoiceOver or a switch it turns on and off instead, since holding isn't possible there.
struct TalkBtn: View { let w: Watcher; @Environment(\.roles) private var r; @GestureState private var held = false
    private func on() { switch AVCaptureDevice.authorizationStatus(for: .audio) { case .authorized: w.act { $0.talk(on: true) }; case .notDetermined: AVCaptureDevice.requestAccess(for: .audio) { ok in DispatchQueue.main.async { w.say(ok ? "Microphone allowed. Hold Talk again to speak." : "Lullo needs the microphone to talk to the nursery.") } }; default: w.say("Lullo needs the microphone to talk to the nursery. Allow it in the phone’s settings.") } }
    private func off() { if w.client.talking { w.act { $0.talk(on: false) } } }
    var body: some View { if w.can("talk") { let t = w.state.talking
        VStack(spacing: 3) { Ic("mic"); Text("Hold to talk").hidden().overlay { Text(t ? "Talking" : "Hold to talk") }.face(12, "Bold").lineLimit(1) }.frame(maxWidth: .infinity, minHeight: 44).padding(6).ink(t ? r.onRose : r.onGlow).background(t ? r.rose : r.glow, in: RoundedRectangle(cornerRadius: 14))
            .gesture(DragGesture(minimumDistance: 0).updating($held) { _, h, _ in h = true }).onChange(of: held) { _, h in h ? on() : off() }.onDisappear { off() }
            .accessibilityElement().accessibilityLabel("Talk").accessibilityValue(t ? "Talking" : "Off").accessibilityHint("Starts or stops talking to the nursery").accessibilityAddTraits(.isButton).accessibilityAction { w.client.talking ? off() : on() } } } }
private struct Tools: View { let w: Watcher; @Environment(Place.self) private var p
    // one row where the words fit, otherwise as many as they need
    var body: some View { Fit { if w.can("talk") { TalkBtn(w: w).frame(minWidth: 96) }; buttons } }
    @ViewBuilder private var buttons: some View { IconBtn(w.listening ? "ear" : "mute", w.listening ? "Sound" : "Muted", on: w.listening) { w.listen(!w.listening) }; IconBtn("snap", "Photo") { photo() }; IconBtn("sun", "Picture") { p.pic = true }; IconBtn("full", "Full") { p.full = true } }
    private func photo() { guard w.state.live, let i = w.host.screen.photo() else { w.say("There is no live picture to save."); return }
        PHPhotoLibrary.requestAuthorization(for: .addOnly) { a in if a == .authorized || a == .limited { PHPhotoLibrary.shared().performChanges({ PHAssetChangeRequest.creationRequestForAsset(from: i) }) { ok, _ in DispatchQueue.main.async { w.say(ok ? "Saved in Photos. If iCloud backs up your photos, this one is backed up too." : "The photo couldn’t be saved.") } } } else { DispatchQueue.main.async { w.say("Lullo isn’t allowed to add photos.") } } } } }
private struct PictureSettings: View { let w: Watcher; let z: Place; let close: () -> Void; @Environment(Lullo.self) private var app; private let frame = CGSize(width: 360, height: 200)
    private func set(_ k: String, _ v: Int?) { app.prefs.set(k + "\(w.slot)", v); w.host.screen.look = app.prefs.look(w.slot) }
    var body: some View { let l = app.prefs.look(w.slot)
        Txt("Zoom \(String(format: "%.1f", z.by))×", bold: true); Flow { Btn("Closer", icon: "plus") { z.zoom(z.by + 0.5, z.at, frame) }; Btn("Wider") { z.zoom(z.by - 0.5, z.at, frame) }; Btn("Whole room") { z.zoom(1, .zero, frame) } }
        if z.by > 1 { Flow { ForEach([("Left", 40.0, 0.0), ("Right", -40, 0), ("Up", 0, 30), ("Down", 0, -30)], id: \.0) { t, x, y in Btn(t) { z.zoom(z.by, CGSize(width: z.at.width + x, height: z.at.height + y), frame) } } } }
        Slide("Brightness", "\(l.bright)%", l.bright, 50...250) { set("vb", $0) }; Slide("Contrast", "\(l.contrast)%", l.contrast, 50...200) { set("vc", $0) }; Slide("Lift dark areas", "\(l.lift)%", l.lift, 50...250) { set("vg", $0) }
        Txt("These change only what you see here. They don’t light the room.", mute: true, small: true); Btn("Reset") { set("vb", nil); set("vc", nil); set("vg", nil) }
        if w.can("ctl") && (w.look.info?.i("cams") ?? 0) > 1 { Btn("Switch the nursery’s camera", icon: "flip") { w.act { $0.switchCamera() } } }
        if Picture.canFloat { Btn("Float over other apps", icon: "layout", wide: true) { close(); if !w.host.screen.float() { w.say("There is no live picture to float yet.") } } } } }
/// The compact bar that stays on every other section, so the state is always in view.
private struct Bar: View { let w: Watcher; @Environment(Place.self) private var p; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    private var word: some View { Button { p.sec = "monitor" } label: { VStack(alignment: .leading, spacing: 2) { Word(w: w); Text(w.state.warnings.first ?? app.prefs.camera(w.slot)).face(14).ink(r.mute).lineLimit(2) }.frame(maxWidth: .infinity, minHeight: 48, alignment: .leading).contentShape(Rectangle()) }.buttonStyle(Press()).accessibilityHint("Shows the picture") }
    var body: some View { VStack(spacing: 8) { Alarms(w: w); Fit(gap: 10, lead: 130) { word; if w.can("talk") { TalkBtn(w: w).frame(minWidth: 112) } }.padding(8).background(r.p1, in: RoundedRectangle(cornerRadius: 16)).overlay(RoundedRectangle(cornerRadius: 16).stroke(r.line)) }.padding(.horizontal, 12).padding(.vertical, 8) } }
private struct FullPicture: View { let w: Watcher; let close: () -> Void; @Environment(Place.self) private var p
    var body: some View { ZStack(alignment: .bottom) { Color.black.ignoresSafeArea(); Live(w: w, zoom: p).ignoresSafeArea(); HStack(spacing: 12) { Text(w.state.word).face(20, "Serif").ink(Fixed.tone(w.state.tone, Fixed.ink)).accessibilityIdentifier("state"); Spacer(); TalkBtn(w: w).frame(minWidth: 120).fixedSize(horizontal: true, vertical: false); Btn("Close", go: close) }.padding(.horizontal, 16).padding(.vertical, 10).background(Fixed.scrim.ignoresSafeArea()) }.statusBarHidden().persistentSystemOverlays(.hidden) } }

// ---- Home ----
private struct Home: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(Place.self) private var p; @State private var custom = false
    var body: some View { let prefs = app.prefs; Scroll { if w.can("hist") { ContextCard(w: w) }; ForEach(prefs.order.filter { !prefs.hidden.contains($0) }, id: \.self) { card($0) }; Btn("Customise Home", icon: "layout") { custom = true }; Safety() }
        .form("Customise Home", $custom) { let o = prefs.order; ForEach(Array(o.enumerated()), id: \.1) { i, k in let t = Prefs.cards.first { $0.0 == k }!.1; HStack { Switched(t, nil, !prefs.hidden.contains(k)) { on in prefs.set("hidden", on ? prefs.hidden.filter { $0 != k } : prefs.hidden + [k]) }; Tap("up", "Move \(t) up") { move(o, i, -1) }.disabled(i == 0); Tap("down", "Move \(t) down") { move(o, i, 1) }.disabled(i == o.count - 1) } } } }
    private func move(_ o: [String], _ i: Int, _ d: Int) { var l = o; l.swapAt(i, i + d); app.prefs.set("order", l) }
    @ViewBuilder private func card(_ k: String) -> some View { let hist = w.can("hist"), info = w.look.info
        switch k {
        case "quick": Panel("Quick actions") { Flow {
            if w.can("ctl") { if info?.o("play") != nil { Btn("Stop sound", icon: "stop") { w.act { $0.stopSound() } } } else { let f = app.prefs.favourites; ForEach((f.isEmpty ? ["shush", "white"] : Array(f.prefix(3))).compactMap { Lists.shared.item(k: $0) }, id: \.k) { x in Btn(x.name, icon: "play") { w.act { $0.sound(kind: x.kind, k: x.k) } } } } }
            if w.can("log") { Btn("Diaper", icon: "diaper") { p.sec = "care"; p.care = "diaper" }; Btn("Feed", icon: "bottle") { p.sec = "care"; p.care = "feed" } }; Btn("Nightstand", icon: "moon") { p.stand = true }; if app.watchers.filter({ $0.watching }).count > 1 { Btn("All cameras", icon: "grid") { app.grid = true } } } }
        case "care": if hist { LastCare(w: w) }
        case "alerts": Panel("Recent alerts") { let l = (w.look.events.filter { $0.what != "quiet" } + w.look.moves).sorted { $0.at > $1.at }.prefix(5); if !hist { Txt("This phone’s role doesn’t include history.", mute: true) } else if l.isEmpty { Txt("Nothing in the last 24 hours.", mute: true) }; ForEach(Array(l.enumerated()), id: \.0) { _, x in Line(x.what == "move" ? "move" : "bell", x.what == "move" ? "Movement" : Lists.shared.state(k: x.what), app.words.dateTime(t: x.at)) } }
        case "sound": Panel("Soothing") { NowPlaying(w: w); Btn("Open Soothe", icon: "music") { p.sec = "soothe" } }
        case "health": Panel("Nursery and connection") { Health(w: w) }
        case "ins": if hist && app.prefs.insights { NapCard(w: w) }
        case "duty": if w.can("duty") { Panel("On duty") { let d = info?.s("duty") ?? "", mine = d == w.client.me; Txt(d.isEmpty ? "No one. Every phone chimes for crying." : mine ? "This phone. Other phones stay quiet for the first 3 minutes of crying." : "\(info?.s("dutyName") ?? ""). This phone stays quiet for the first 3 minutes of crying.", mute: true); Btn(mine ? "Hand over" : "Take over", icon: "users") { w.act { $0.duty(on: !mine) } } } }
        default: EmptyView() } } }
struct NowPlaying: View { let w: Watcher; @Environment(Lullo.self) private var app
    var body: some View { let pl = w.look.info?.o("play"), it = pl.flatMap { Lists.shared.item(k: $0.s("k")) }; HStack(spacing: 12) { VStack(alignment: .leading) { Txt(it?.name ?? "Nothing playing", bold: true); if let pl { Txt([pl.b("auto") ? "started by auto-soothe" : "", pl.l("end") > 0 ? "until \(app.words.time(t: pl.l("end")))" : "until you stop it"].filter { !$0.isEmpty }.joined(separator: ", "), mute: true, small: true) } }; Spacer(minLength: 0); if it != nil && w.can("ctl") { Btn("Stop", icon: "stop") { w.act { $0.stopSound() } } } } } }
private struct Health: View { let w: Watcher
    private func word(_ v: Int) -> String { v == 1 ? "Working" : v == 2 ? "Stopped" : "Not in use" }
    var body: some View { if w.connected, let h = w.look.health { let n = w.state.net; Line("ear", "Nursery microphone", word(h.i("mic"))); Line("video", "Nursery camera", word(h.i("cam"))); Line("power", "Nursery battery", (h.i("bat") < 0 ? "Not reported" : "\(h.i("bat"))%") + (h.b("chg") ? ", charging" : "")); Line("link", "Connection", n == nil || !n!.hasPath ? "Measuring…" : (n!.relayed ? "Through a relay" : "Direct") + (n!.rttMs >= 0 ? ", \(n!.rttMs) ms" : "")) }
        else { Txt(w.state.lost ? "Not connected. Nothing here is live." : "Checking…", mute: true) } } }

// ---- Monitor ----
private struct Monitor: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(Place.self) private var p
    private func why(_ y: String) -> String { ["loss": ", because data is getting lost", "delay": ", because the connection is slow", "bandwidth": ", because the connection is narrow", "cpu": ", because the nursery device is busy"][y] ?? "" }
    var body: some View { let q = app.prefs.quality(w.slot); Scroll {
        if app.watchers.count > 1 { Panel("Cameras") { Choice(nil, app.watchers.map { ($0.slot, app.prefs.camera($0.slot)) }, app.current) { app.look($0) }; if app.watchers.filter({ $0.watching }).count > 1 { Btn("All cameras", icon: "grid") { app.grid = true } } } }
        Panel("Nursery and connection") { Health(w: w); if let n = w.state.net { Folded(title: "Details") { Line(nil, "Picture", n.fps == nil ? "Not measured" : "\(n.fps!.intValue) frames a second, \(n.width)×\(n.height)"); Line(nil, "Data", "\(Int(n.kbps)) kbit/s"); Line(nil, "Lost packets", n.lossPct.map { String(format: "%.1f%%", $0.doubleValue) } ?? "Not measured"); Line(nil, "Nursery’s Lullo", w.look.info?.s("ver").isEmpty == false ? w.look.info!.s("ver") : "Not reported") } } }
        Panel("Quality") { Choice(nil, [("auto", "Automatic"), ("low", "Low"), ("std", "Standard"), ("high", "High"), ("audio", "Audio only")], q) { m in app.prefs.set("q\(w.slot)", m); w.act { $0.quality(m: m) } }
            if q == "auto", let x = w.look.quality { Txt("Now: \(["Low", "Standard", "High"][min(2, max(0, x.i("lv")))])\(why(x.s("why")))", mute: true) }; Txt("The picture also rests while Lullo isn’t on screen. Sound and alerts carry on.", mute: true, small: true) }
        if w.can("ctl") { Panel("Cry sensitivity") { let v = w.look.info?.i("sens") ?? 60; Slide("Sensitivity", "\(v)", v, 10...100) { x in w.act { $0.sensitivity(v: Int32(x)) } }; Txt("Higher reacts to quieter sounds. The dashed line on the meter is the crying level.", mute: true, small: true) } }
        Btn("Nightstand", icon: "moon", wide: true) { p.stand = true }; Safety() } } }

// ---- Soothe ----
private struct Soothe: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r; @State private var cat = "all"
    var body: some View { let i = w.look.info, fav = app.prefs.favourites; Scroll {
        if !w.can("ctl") { Panel("Soothing") { NowPlaying(w: w); Txt("This phone can watch and listen, but not change the nursery’s sounds.", mute: true) } } else {
            Panel("Playing") { NowPlaying(w: w); let v = i?.i("vol") ?? 40; Slide("Volume", "\(v)%", v, 0...100) { x in w.act { $0.volume(v: Int32(x)) } }; Txt("Keep the device at least 1 m (3 ft) from the crib and the volume low.", mute: true, small: true); Choice("Fade out after", [(15, "15 min"), (30, "30 min"), (60, "60 min"), (0, "Never")], i?.i("timer") ?? 30) { x in w.act { $0.timer(minutes: Int32(x)) } } }
            Choice(nil, [("all", "All"), ("fav", "Favourites"), ("shush", "Shush"), ("white", "Noise"), ("nature", "Nature"), ("rhythm", "Rhythm"), ("lull", "Lullabies")], cat) { cat = $0 }
            let l = Lists.shared.items.filter { cat == "all" || cat == "fav" && fav.contains($0.k) || $0.group == cat }; if l.isEmpty { Txt("Tap a star to keep a sound here.", mute: true) }
            else { Panel { ForEach(l, id: \.k) { x in let on = i?.o("play")?.s("k") == x.k, f = fav.contains(x.k); HStack(spacing: 8) { Button { w.act { on ? $0.stopSound() : $0.sound(kind: x.kind, k: x.k) } } label: { HStack(spacing: 12) { Ic(on ? "stop" : "play", on ? r.glowT : r.mute); VStack(alignment: .leading) { Txt(x.name, bold: true); Txt(x.about, mute: true, small: true) }; Spacer(minLength: 0) }.padding(8).frame(minHeight: 52).background(on ? r.p2 : r.p1, in: RoundedRectangle(cornerRadius: 10)).contentShape(Rectangle()) }.buttonStyle(Press()).accessibilityHint(on ? "Stops it" : "Plays it in the nursery")
                Tap("star", "Favourite \(x.name)", f ? r.warnT : r.mute) { app.prefs.set("favs", f ? fav.filter { $0 != x.k } : fav + [x.k]) }.accessibilityAddTraits(f ? .isSelected : []) } } } }
            Panel { Switched("Auto-soothe", "Plays shush after 5 seconds of crying and stops after 2 minutes of quiet. You still get the alert.", i?.b("auto") == true) { on in w.act { $0.autoSoothe(on: on) } } }
            Panel("Night light") { let li = i?.o("light"), c = li?.s("c").isEmpty == false ? li!.s("c") : "peach", b = li?.i("b") ?? 0; Choice("Colour", [("peach", "Peach"), ("candle", "Candle"), ("rose", "Rose"), ("lilac", "Lilac"), ("sea", "Sea")], c) { x in w.act { $0.light(c: x, b: Int32(b > 0 ? b : 30)) } }; Slide("Brightness", b == 0 ? "Off" : "\(b)%", b, 0...100) { x in w.act { $0.light(c: c, b: Int32(x)) } }; Txt("Shows on the nursery screen while its night screen is open.", mute: true, small: true) } } } } }
