import LulloCore
import SwiftUI

/// A dark bedside clock with the nursery's state. Warnings are never dimmed.
struct Nightstand: View { let w: Watcher; let close: () -> Void; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r; @State private var menu = false; @State private var touched = Clock.now(); @State private var was = UIScreen.main.brightness
    private var trouble: Bool { w.state.tone == "cry" || w.state.lost || !w.state.warnings.isEmpty }
    private func quiet(_ t: String) -> some View { Text(t).face(16).ink(Fixed.dim) }
    private func ago(_ e: Rec?) -> String { e.map { app.words.ago(t: $0.start, now: app.careNow(w)) } ?? "none recorded" }
    var body: some View { let p = app.prefs, s = w.state!, l = p.stand, dim = trouble ? 1 : p.autoDim && app.now - touched > 30_000 ? min(Double(p.standDim), 25) / 100 : Double(p.standDim) / 100
        ZStack { Color.black.ignoresSafeArea()
            ScrollView { VStack(spacing: 12) {
                if trouble { VStack(spacing: 8) { Alarms(w: w); ForEach(s.warnings, id: \.self) { Banner($0, alarm: false) } }.frame(maxWidth: 520) }
                VStack(spacing: 12) {
                    Text(app.words.time(t: app.now)).face(72, "Serif").ink(Fixed.clock).lineLimit(1).minimumScaleFactor(0.4)
                    Text(s.word).face(20, "Serif").ink(Fixed.tone(s.tone, Fixed.dim)).accessibilityIdentifier("state").onChange(of: s.word) { _, t in tell(t) }
                    if l == "meter" || l == "full" { Meter(levels: w.levels, cry: s.cry, dim: true).frame(width: 280) }; if l == "video" || l == "full" { Live(w: w).aspectRatio(16 / 9, contentMode: .fit).frame(maxWidth: 420) }
                    if l != "minimal" && w.can("hist") { quiet("Last feed \(ago(w.last("feed", "breast", "bottle")))"); quiet("Last diaper \(ago(w.last("diaper")))") }
                    if l != "minimal" { if let i = w.look.info?.o("play").flatMap({ Lists.shared.item(k: $0.s("k")) }) { quiet("Playing \(i.name)") }; if let d = w.look.info?.s("dutyName"), !d.isEmpty { quiet("On duty: \(d)") } }
                }.opacity(dim)
            }.padding(20).frame(maxWidth: .infinity) }.scrollBounceBehavior(.basedOnSize).defaultScrollAnchor(.center)
        }.contentShape(Rectangle()).onTapGesture { touched = Clock.now(); menu.toggle() }.accessibilityAction(named: "Nightstand options") { menu.toggle() }.accessibilityAction(.escape, close)
            .overlay(alignment: .bottom) { if menu { ScrollView { VStack(alignment: .leading, spacing: 12) { Choice("Show", [("status", "Status"), ("meter", "Sound"), ("video", "Video"), ("full", "Everything"), ("minimal", "Clock")], l) { p.set("stand", $0) }; Slide("Brightness", "\(p.standDim)%", p.standDim, 15...100) { p.set("dim", $0) }; Switched("Dim after 30 seconds", nil, p.autoDim) { p.set("autoDim", $0) }; Btn("Close Nightstand", wide: true, main: true, go: close) }.padding(16) }.scrollBounceBehavior(.basedOnSize).fixedSize(horizontal: false, vertical: true).frame(maxWidth: 560).background(r.p1, in: RoundedRectangle(cornerRadius: 20)).padding(12) } }
            .statusBarHidden().persistentSystemOverlays(.hidden)
            .onAppear { was = UIScreen.main.brightness; UIApplication.shared.isIdleTimerDisabled = true; UIScreen.main.brightness = trouble ? was : 0.02 }.onDisappear { UIScreen.main.brightness = was; app.keepAwake() }.onChange(of: trouble) { UIScreen.main.brightness = trouble ? max(was, 0.5) : 0.02 } } }

/// Every camera at once. Each keeps its own connection, state and alarms; one is heard at a time.
struct Cameras: View { @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    private func tile(_ w: Watcher) -> some View { let s = w.state!, bad = s.tone == "cry" || s.lost, on = w.listening && app.current == w.slot
        return VStack(alignment: .leading, spacing: 8) { Live(w: w).aspectRatio(16 / 9, contentMode: .fit); VStack(alignment: .leading, spacing: 2) { Txt(app.prefs.camera(w.slot), mute: true, small: true); Text(s.word).face(20, "Serif").ink(r.tone(s.tone)); ForEach(s.warnings.prefix(2), id: \.self) { Txt($0, small: true, color: r.warnT) } }.accessibilityElement(children: .combine).onChange(of: s.word) { _, t in tell("\(app.prefs.camera(w.slot)): \(t)", urgent: bad) }
            Flow { Btn("Open", icon: "video") { app.look(w.slot); app.grid = false }; Btn(on ? "Mute" : "Listen", icon: on ? "mute" : "ear") { if on { w.listen(false) } else { app.look(w.slot); w.listen(true) } } } }.padding(8).background(r.p1, in: RoundedRectangle(cornerRadius: 18)).overlay(RoundedRectangle(cornerRadius: 18).stroke(bad ? r.rose : r.line, lineWidth: bad ? 3 : 1)) }
    var body: some View { let l = app.watchers.filter(\.watching), k = app.prefs.layout; GeometryReader { g in let wide = g.size.width > g.size.height || g.size.width > 700, two = [GridItem(.flexible(), spacing: 12, alignment: .top), GridItem(.flexible(), alignment: .top)]
        ScrollView { VStack(alignment: .leading, spacing: 12) { HStack { Title("All cameras"); Spacer(); Btn("Close") { app.grid = false } }; Choice(nil, [("grid", "Grid"), ("split", "Side by side"), ("focus", "Focus")], k) { app.prefs.set("grid", $0) }
            if k == "focus", let c = l.first(where: { $0.slot == app.current }) ?? l.first { tile(c); LazyVGrid(columns: wide ? two : [two[1]], spacing: 12) { ForEach(l.filter { $0 !== c }, id: \.slot) { tile($0) } } } else { LazyVGrid(columns: k == "split" || wide ? two : [two[1]], spacing: 12) { ForEach(l, id: \.slot) { tile($0) } } }
            Safety() }.padding(12) } }.background(r.bg.ignoresSafeArea()) } }
