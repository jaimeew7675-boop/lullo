import AVFoundation
import LulloCore
import Observation
import Security
import SwiftUI
import WidgetKit

// The shared core and SwiftUI use the same names for these; in Lullo's screens they mean the following.
typealias State = SwiftUI.State
typealias Snap = LulloCore.State
typealias Link = LulloCore.Link
typealias Rec = LulloCore.Rec
typealias Option = LulloCore.Option

extension Rec {
    func s(_ k: String) -> String { s(k: k) }
    func l(_ k: String) -> Int64 { l(k: k) }
    func i(_ k: String) -> Int { Int(i(k: k)) }
    func b(_ k: String) -> Bool { b(k: k) }
    func n(_ k: String) -> Double? { n(k: k)?.doubleValue }
    func o(_ k: String) -> Rec? { o(k: k) }
    func has(_ k: String) -> Bool { has(k: k) }
    /// A record from Swift values; nil and missing are the same.
    static func of(_ f: [String: Any?]) -> Rec { Rec.companion.make(fields: f.mapValues { $0 ?? NSNull() }) }
}

/// Choices that belong to this device. Anything unknown reads as the default.
@Observable final class Prefs {
    @ObservationIgnored private let files: Files; private var j: Rec
    init(_ files: Files) { self.files = files; j = files.load("prefs").flatMap { Rec.companion.parse(t: $0) } ?? Rec.of([:]) }
    private func one(_ k: String, _ v: String...) -> String { let x = j.s(k); return v.contains(x) ? x : v[0] }
    private func on(_ k: String, _ d: Bool = true) -> Bool { j.has(k) ? j.b(k) : d }
    private func list(_ k: String) -> [String] { j.strings(k: k) }
    func set(_ k: String, _ v: Any?) { j = Lists.shared.set(r: j, k: k, v: v); files.save("prefs", j.text) }
    var theme: String { one("theme", "system", "light", "dark", "night") }; var text: String { one("text", "m", "l", "xl") }; var compact: Bool { on("compact", false) }; var still: Bool { on("still", false) }
    var clock: String { one("clock", "auto", "12", "24") }; var start: String { one("start", "home", "monitor", "soothe", "care") }
    var oz: Bool { on("oz", false) }; var lb: Bool { on("lb", false) }; var inches: Bool { on("in", false) }
    var name: String { let n = j.s("name"); return n.isEmpty ? "Phone" : n }
    var chime: Bool { on("chime") }; var moves: Bool { on("moves") }; var fuss: Bool { on("fuss", false) }; var awake: Bool { on("awake", false) }
    private func pct(_ k: String, _ r: ClosedRange<Int>) -> Int { min(max(Int(j.n(k) ?? 100), r.lowerBound), r.upperBound) }
    func look(_ slot: Int) -> Look3 { Look3(bright: pct("vb\(slot)", 50...250), contrast: pct("vc\(slot)", 50...200), lift: pct("vg\(slot)", 50...250)) }
    var favourites: [String] { list("favs").filter { Lists.shared.item(k: $0) != nil } }
    var hidden: [String] { list("hidden") }
    var order: [String] { let k = Self.cards.map(\.0); let o = list("order").filter(k.contains); return o + k.filter { !o.contains($0) } }
    var insights: Bool { on("ai") }; var nap: Bool { insights && on("aiNap") }; var sooth: Bool { insights && on("aiSth") }; var context: Bool { insights && on("aiCtx") }; var routines: Bool { insights && on("aiRtn") }
    func raw(_ k: String) -> Bool { on(k) }
    var shift: Int { let s = j.i("shift"); return [-30, -15, 0, 15, 30].contains(s) ? s : 0 }
    var stand: String { one("stand", "status", "meter", "video", "full", "minimal") }; var standDim: Int { min(max(Int(j.n("dim") ?? 60), 15), 100) }; var autoDim: Bool { on("autoDim") }
    /// nursery, watch or nothing: what to open again after a restart.
    var role: String { one("role", "", "nursery", "watch") }
    var topic: String? { let t = j.s("ntfy"); return Lists.shared.topic(s: t) ? t : nil }; var topicOn: Bool { on("ntfyOn", false) }
    func quality(_ s: Int) -> String { one("q\(s)", "auto", "low", "std", "high", "audio") }
    func camera(_ s: Int) -> String { let n = j.s("cam\(s)"); return n.isEmpty ? "Nursery" + (s > 1 ? " \(s)" : "") : n }
    var layout: String { one("grid", "grid", "split", "focus") }; var snooze: Rec { j.o("snooze") ?? Rec.of([:]) }; var asked: [String] { list("asked") }
    static let cards = [("quick", "Quick actions"), ("care", "Last care"), ("alerts", "Recent alerts"), ("sound", "Soothing"), ("health", "Nursery and connection"), ("ins", "Insights"), ("duty", "On duty")]
}

/// One nursery this phone watches (camera slot 1 to 4), with its own key, pairing and alarms.
@Observable final class Watcher: NSObject, Listener {
    @ObservationIgnored private unowned let app: Lullo; let slot: Int; @ObservationIgnored let host: AppleHost; @ObservationIgnored private(set) var client: Client!
    private(set) var state: Snap!; private(set) var look: Look!
    /// Changes when anything about the care diary may have, so the screens read it again.
    private(set) var diary = ""; var note: (Int64, String)?; private(set) var levels: [Double] = []; private(set) var listening = true
    private(set) var records: [Rec] = []; private(set) var ratio: CGFloat = 16 / 9
    @ObservationIgnored private var unseen: Int64 = 0; @ObservationIgnored private(set) var care: Diary!
    init(_ app: Lullo, _ slot: Int) throws {
        self.app = app; self.slot = slot; host = app.parts.host(slot); let key = try app.parts.key(slot); super.init()
        client = Client(host: host, key: key, verifier: Checker(), listener: self, slot: Int32(slot)); host.core = client; care = Diary(c: client.care); state = client.state; look = Look(s: state); host.screen.onRatio = { [weak self] in self?.ratio = $0 }; refresh()
    }
    var connected: Bool { state.link == Link.connected }
    var watching: Bool { state.link != Link.idle }
    func can(_ c: String) -> Bool { client.can(c: c) }
    /// Lets the picture rest while nobody can see it: sound, state and alarms carry on, battery and data are saved.
    func show(_ on: Bool) {
        let t = Clock.now(); if on { unseen = 0 } else if unseen == 0 { unseen = t }; let long = !on && t - unseen > 10_000; let m = long ? "audio" : app.prefs.quality(slot)
        if watching && client.auth && client.qualityWanted != m && (on || long) { client.quality(m: m) }
    }
    func listen(_ on: Bool) { listening = on; host.listening = on }
    func apply() { let p = app.prefs; client.name = p.name; client.alertsOn = p.chime; client.moveAlerts = p.moves; client.infra = app.infra; client.ownRelay = app.relay; host.screen.look = p.look(slot) }
    func tick() { if watching { client.second() } }
    func changed() {
        guard let was = state, client != nil else { return }; state = client.state; look = Look(s: state); refresh()
        if state.levelAt != was.levelAt { levels.append(state.level); if levels.count > 60 { levels.removeFirst() } }
        host.screen.edge = state.tone == "cry"; if state.lost && !was.lost { host.screen.say("Lost connection to the nursery") }
        if was.link != Link.connected && connected { app.connected(self) }; if was.word != state.word || was.since != state.since { app.snapshot() }
    }
    private func refresh() { let c = client.care; let d = "\(c.version) \(c.waiting) \(c.conflicts.count) \(c.baby) \(c.babies.count) \(c.ready) \(client.role)"; if d != diary { diary = d; records = care.all() } }
    /// A change made on this phone, shown at once.
    func act(_ f: (Client) -> Void) { f(client); changed() }
    /// The same, when the answer matters.
    func ask<T>(_ f: (Client) -> T) -> T { let r = f(client); changed(); return r }
    func say(_ t: String) { note = (Clock.now(), t) }
    func alarm(kind: Alarm) { app.alerts.raise(self, kind) }
    func calm(kind: Alarm) { app.alerts.clear(self, kind) }
    func message(text: String) { say(text) }
}

/// What differs between a real device and the tests.
protocol Parts: AnyObject { func key(_ slot: Int) throws -> DeviceKey; func host(_ slot: Int) -> AppleHost; func nursery() -> NurseryDevice?; var files: Files { get }; var engine: Engine { get }; var site: String { get }; func erase() }

/// The real thing: Secure Enclave keys, encrypted files and WebRTC.
final class Phone: Parts {
    let files: Files; let vault: Vault; lazy var engine = Engine()
    let site = Bundle.main.object(forInfoDictionaryKey: "LulloSite") as? String ?? ""
    init() throws { let f = try Files.place(); vault = try Vault(folder: f); files = Files(f, vault) }
    func key(_ slot: Int) throws -> DeviceKey { try EnclaveKey(slot == 0 ? "key-nursery" : "key-\(slot)") }
    func host(_ slot: Int) -> AppleHost { AppleHost(files, engine) }
    func nursery() -> NurseryDevice? { NurseryDevice(files, engine, vault) }
    func erase() { Self.eraseAll(files) }
    static func eraseAll(_ files: Files? = nil) { files?.flush(); Keychain.erase(); if let f = files?.folder ?? (try? Files.place()) { try? FileManager.default.removeItem(at: f) }; Snapshot.save(nil) }
}

/// The whole app: which role this device has, its sessions, preferences and alerts. Everything here runs on the main thread.
@Observable final class Lullo {
    static let slots = 4
    @ObservationIgnored let parts: Parts; @ObservationIgnored let files: Files; let prefs: Prefs; @ObservationIgnored private(set) var alerts: Alerts!; @ObservationIgnored private(set) var wrist: Wrist!; @ObservationIgnored let island = Island()
    private(set) var infra: Infra?; var watchers: [Watcher] = []; var current = 1
    /// All cameras on one screen.
    var grid = false
    private(set) var nursery: Nursery?; private(set) var room: NurseryState?; @ObservationIgnored private(set) var device: NurseryDevice?
    /// An invitation opened from a link, waiting for the person to confirm it.
    var invite: Invite?; var push = ""; var beat = 0; private(set) var interrupted = false
    /// The time the screens show, moved on once a second while Lullo runs.
    var now = Clock.now() { didSet { if now / 60_000 != minute { minute = now / 60_000 } } }
    /// Changes once a minute, for screens that work through many records.
    private(set) var minute: Int64 = 0
    @ObservationIgnored let days = Days { t in KotlinLong(longLong: Int64(TimeZone.current.secondsFromGMT(for: Date(timeIntervalSince1970: t.doubleValue / 1000))) * 1000) }
    var words: Words { let p = prefs; let h24 = p.clock == "24" || p.clock == "auto" && !(DateFormatter.dateFormat(fromTemplate: "j", options: 0, locale: .current) ?? "").contains("a"); return Words(days: days, units: Units(oz: p.oz, lb: p.lb, inches: p.inches, h24: h24)) }
    @ObservationIgnored private var timer: Timer?; @ObservationIgnored private var ticks = 0; @ObservationIgnored private var started = false
    var engine: Engine? { started || parts is Phone == false ? parts.engine : nil }
    static let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""

    init(_ parts: Parts) {
        self.parts = parts; files = parts.files; prefs = Prefs(files); if files.load("sv") == nil { files.save("sv", "1") }
        infra = Infra.companion.parse(text: files.load("infra"), origin: origin, dev: false); alerts = Alerts(self); wrist = Wrist(self)
        for s in 1...Self.slots where files.load(s == 1 ? "pair" : "s\(s)-pair") != nil { if let w = try? Watcher(self, s) { watchers.append(w) } }; config()
    }
    /// iOS stopped or gave back the sound.
    private func sound(_ off: Bool) { interrupted = off; alerts.paused(off, nursery: nursery != nil); snapshot() }
    private var origin: String { guard let u = URL(string: parts.site), let s = u.scheme, let h = u.host else { return "" }; return "\(s)://\(h)" + (u.port.map { ":\($0)" } ?? "") }
    /// Where Lullo's servers are, from the same file the web app reads; the last answer is kept for a start without internet.
    private func config() {
        guard !parts.site.isEmpty else { return }
        Lines.shared.http("GET", parts.site + "lullo-config.json", [:], nil) { [weak self] c, t in guard let self, c == 200, let t, t.count <= 4000 else { return }; files.save("infra", t); infra = Infra.companion.parse(text: t, origin: origin, dev: false); watchers.forEach { $0.apply() }; nursery?.infra = infra; Push.start(self) }
    }

    /// Runs the watchdogs ten times a second while this device watches or is the nursery.
    private func pace() {
        let need = nursery != nil || watchers.contains { $0.watching }; UIApplication.shared.isIdleTimerDisabled = nursery != nil || need && prefs.awake
        if need && parts.engine.sound.onInterruption == nil { parts.engine.sound.onInterruption = { [weak self] off in self?.sound(off) } }
        if need && timer == nil { let t = Timer(timeInterval: 0.1, repeats: true) { [weak self] _ in self?.tick() }; RunLoop.main.add(t, forMode: .common); timer = t } else if !need { timer?.invalidate(); timer = nil }
        alerts.lease(need, nursery: nursery != nil)
    }
    private func tick() {
        ticks += 1; nursery?.tick(); guard ticks % 10 == 0 else { return }
        now = Clock.now(); device?.check(); let s = parts.engine.sound; s.check(); if interrupted != s.interrupted { sound(s.interrupted) }
        for w in watchers { w.tick(); w.show(alerts.onScreen && (grid || w.slot == current) || w.host.screen.floating) }
        if ticks % 150 == 0 { alerts.lease(true, nursery: nursery != nil); if let s = shot(), s.on { island.show(s) } }; if ticks % 3000 == 0 { snapshot() }
    }
    /// Lullo came to the screen or left it.
    func screen(_ on: Bool) { alerts.onScreen = on; device?.visible = on; nursery?.mediaChanged(); if on { alerts.refresh(); now = Clock.now(); if timer != nil { parts.engine.sound.check() } }; snapshot() }
    func keepAwake() { pace() }

    // ---- caregiver ----
    func watcher(_ slot: Int? = nil) -> Watcher? { watchers.first { $0.slot == slot ?? current } }
    /// Free camera slot for another nursery, or nil when all four are used.
    var free: Int? { (1...Self.slots).first { s in !watchers.contains { $0.slot == s && $0.client.pairedRoom != nil } } }
    func join(_ i: Invite, _ slot: Int) {
        let w: Watcher; if let x = watcher(slot) { w = x } else if let x = try? Watcher(self, slot) { w = x; watchers.append(x) } else { return }
        start(); w.apply(); w.client.join(i: i); w.changed(); look(slot); prefs.set("role", "watch"); invite = nil; pace()
    }
    private func start() { started = true; alerts.lease(true); if nursery == nil { parts.engine.sound.set(.listen) } }
    func watch() { start(); for w in watchers { w.apply(); if !w.watching { _ = w.client.resume(); w.changed() } }; look(current); if watcher()?.watching != true, let w = watchers.first(where: { $0.watching }) { look(w.slot) }; prefs.set("role", "watch"); pace(); snapshot() }
    /// Look at another camera. Its sound comes with it; alarms from every camera carry on.
    func look(_ slot: Int) { let on = watcher()?.listening ?? true; current = slot; watchers.forEach { $0.listen($0.slot == slot && on) } }
    func unwatch() { for w in watchers { alerts.clear(w); w.host.screen.land(); w.client.stop(); w.changed() }; prefs.set("role", nil); grid = false; pace(); if started && nursery == nil { parts.engine.sound.set(.off) }; snapshot() }
    /// Forget one nursery: its pairing, key use, care copy and alerts.
    func forget(_ w: Watcher) {
        if w.client.pushRegistered { w.client.unregisterPush() }; alerts.clear(w); w.client.forget(); watchers.removeAll { $0 === w }; files.wipe(w.slot == 1 ? "care-" : "s\(w.slot)-"); current = watchers.first?.slot ?? 1
        if watchers.isEmpty { prefs.set("role", nil); if started && nursery == nil { parts.engine.sound.set(.off) } }; pace(); snapshot()
    }
    func connected(_ w: Watcher) { if w.can("push") { _ = w.client.topic(t: prefs.topicOn ? prefs.topic : nil); Push.register(self, w) } }

    // ---- nursery ----
    func startNursery() -> Bool {
        if nursery != nil { return true }; unwatch(); guard let d = parts.nursery(), let key = try? parts.key(0) else { return false }; started = true; device = d
        let n = Nursery(host: d, key: key, verifier: Checker(), changed: { [weak self] in self?.room = self?.nursery?.state }, version: Self.version, micRate: 48000); nursery = n; n.infra = infra; n.site = parts.site
        alerts.lease(true, nursery: true); d.core = n; d.nursery = n; d.begin(); n.start(); room = n.state; prefs.set("role", "nursery"); pace(); return true
    }
    func stopNursery() { guard let n = nursery else { return }; n.stop(); device?.end(); nursery = nil; room = nil; device = nil; prefs.set("role", nil); pace() }

    /// What the widget, the Live Activity and the watch show; it says when it was true and never claims to be live.
    func shot() -> Snapshot? { guard let w = watchers.first(where: { $0.watching }) ?? watchers.first, let s = w.state else { return nil }; return Snapshot(on: w.watching, word: s.word, tone: s.tone, at: Clock.now(), since: s.since, feed: w.can("hist") ? w.care.last(kinds: ["feed", "breast", "bottle"])?.start ?? 0 : 0, name: prefs.camera(w.slot)) }
    func snapshot() { let s = shot(); Snapshot.save(s); WidgetCenter.shared.reloadAllTimelines(); if let s { island.show(s) } else { island.end() }; wrist?.show(s) }

    /// Deletes everything Lullo keeps on this device, keys included.
    func wipe() { stopNursery(); for w in watchers { if w.client.pushRegistered { w.client.unregisterPush() }; w.client.forget() }; watchers = []; unwatch(); files.wipe(""); parts.erase(); LulloApp.open() }

    var relay: IceServer? { files.load("relay").flatMap { Rec.companion.parse(t: $0) }.map { IceServer(urls: [$0.s("u")], username: $0.s("n"), credential: $0.s("p")) } }
    /// Measurements for troubleshooting: no codes, keys, names, topics or care entries.
    func diagnostics() -> String {
        func yes(_ b: Bool) -> String { b ? "yes" : "no" }
        var o = ["Lullo for iPhone and iPad \(Self.version)", "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion), \(UIDevice.current.model)", "Role: \(prefs.role.isEmpty ? "none" : prefs.role)"]
        o += Permission.all(self).map { "\($0.0): \($0.1 ? "allowed" : "not allowed")" }
        o += ["Low Power Mode: \(yes(ProcessInfo.processInfo.isLowPowerModeEnabled)); sound interrupted: \(yes(interrupted))\(parts.engine.sound.problem.isEmpty ? "" : " (\(parts.engine.sound.problem))")", "Own services: \(yes(infra != nil)); Apple alerts: \(push.isEmpty ? "off" : push)"]
        for w in watchers { let s = w.state!; o.append("Camera \(w.slot): \(s.link.name), role \(s.role.isEmpty ? "none" : s.role), nursery Lullo \(w.look.info?.s("ver") ?? "?"), quality \(w.look.quality?.s("m") ?? "?")")
            if let n = s.net { o.append("  \(!n.hasPath ? "no path" : n.relayed ? "relayed" : "direct"), \(n.rttMs) ms, \(n.fps.map { "\($0.intValue)" } ?? "?") frames/s, \(n.width)×\(n.height), \(Int(n.kbps)) kbit/s, loss \(n.lossPct.map { String(format: "%.1f", $0.doubleValue) } ?? "?")%") }; if !s.warnings.isEmpty { o.append("  \(s.warnings.count) warning(s) showing") } }
        if let r = room { o.append("Nursery: online \(yes(r.online)), camera \(r.media.cam), microphone \(r.media.mic), phones \(r.watching.count), battery \(r.media.battery)%"); o += (nursery?.notes as? [String] ?? []).suffix(8).map { "  " + $0 } }
        return o.joined(separator: "\n")
    }
}

enum Permission {
    static func has(_ t: AVMediaType) -> Bool { AVCaptureDevice.authorizationStatus(for: t) == .authorized }
    static func all(_ a: Lullo) -> [(String, Bool)] { [("Camera", has(.video)), ("Microphone", has(.audio)), ("Notifications", a.alerts.allowed == true)] }
    static func settings() { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }
}

/// Alerts through Apple while Lullo is closed. Needs Lullo's own alert service (Phase 9), which isn't running yet.
enum Push {
    private static var token = ""
    static func why(_ a: Lullo) -> String { a.infra?.push == true ? "" : "Lullo’s own alert service isn’t running yet." }
    static func start(_ a: Lullo) { if why(a).isEmpty { UIApplication.shared.registerForRemoteNotifications(); Snapshot.group?.set(a.infra?.api, forKey: "api") } else { a.push = "" } }
    static func fresh(_ a: Lullo, _ d: Data) { let t = d.map { String(format: "%02x", $0) }.joined(); let new = t != token; token = t; if new { for w in a.watchers where w.connected { register(a, w) } } }
    /// Apple keeps separate addresses for test builds and store builds; the build's own profile says which this is.
    private static var sandbox: Bool { guard let p = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"), let d = try? Data(contentsOf: p), let s = String(data: d, encoding: .isoLatin1) else { return false }; return s.contains("<key>aps-environment</key>\n\t\t<string>development</string>") }
    static func register(_ a: Lullo, _ w: Watcher) { if token.isEmpty || !why(a).isEmpty || !w.can("push") { return }; w.client.registerPush(type: sandbox ? "apnsSandbox" : "apns", pushToken: token, fussing: a.prefs.fuss) { ok in a.push = ok.boolValue ? "on" : "The alert service didn’t accept this phone." } }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ a: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken d: Data) { if let l = LulloApp.box.lullo { Push.fresh(l, d) } }
    func application(_ a: UIApplication, didFailToRegisterForRemoteNotificationsWithError e: Error) { LulloApp.box.lullo?.push = "Apple didn’t give this phone an address for alerts." }
}

@main struct LulloApp: App {
    /// nil when this phone's secure storage couldn't be opened; the start screen then says so instead of losing anything.
    @Observable final class Box { var lullo: Lullo? }
    static let box = Box()
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate; @Environment(\.scenePhase) private var phase; private let box = LulloApp.box
    static func open() {
        #if DEBUG
        if let d = Demo.parts() { box.lullo = Lullo(d); d.ready(box.lullo!); return }
        #endif
        box.lullo = (try? Phone()).map(Lullo.init); if let l = box.lullo { if l.prefs.role == "watch" { l.watch() } else if l.prefs.role == "nursery" { _ = l.startNursery() } }
    }
    init() { Self.open() }
    var body: some Scene {
        WindowGroup { Root(app: box.lullo).onOpenURL { u in link(u) }.onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { if let u = $0.webpageURL { link(u) } } }
            .onChange(of: phase) { _, p in if p != .inactive { box.lullo?.screen(p == .active) } }
    }
    private func link(_ u: URL) { if let i = Invite.companion.parse(link: u.absoluteString) { box.lullo?.invite = i } }
}
