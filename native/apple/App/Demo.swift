#if DEBUG
import AudioToolbox
import CryptoKit
import Foundation
import LulloCore

/// Test builds only. Stands in for the PeerJS server: passes messages between peers in this process.
final class Switchboard {
    final class Line { let peer: String; unowned let board: Switchboard; let text: (String) -> Void; let gone: () -> Void
        init(_ p: String, _ b: Switchboard, _ t: @escaping (String) -> Void, _ g: @escaping () -> Void) { peer = p; board = b; text = t; gone = g }
        func send(_ s: String) { board.pass(s, self) }
        func drop() { if board.lines[peer] === self { board.lines[peer] = nil } } }
    fileprivate var lines: [String: Line] = [:]
    func open(_ url: String, _ text: @escaping (String) -> Void, _ gone: @escaping () -> Void) -> Line {
        let id = URLComponents(string: url)?.queryItems?.first { $0.name == "id" }?.value ?? ""; let l = Line(id, self, text, gone); let taken = lines[id] != nil; if !taken { lines[id] = l }
        DispatchQueue.main.async { text(taken ? "{\"type\":\"ID-TAKEN\",\"payload\":{\"msg\":\"ID is taken\"}}" : "{\"type\":\"OPEN\"}") }; return l }
    fileprivate func pass(_ s: String, _ from: Line) {
        guard var m = (try? JSONSerialization.jsonObject(with: Data(s.utf8))) as? [String: Any], let to = m["dst"] as? String else { return }; m["src"] = from.peer
        guard let l = lines[to], let d = try? JSONSerialization.data(withJSONObject: m), let t = String(data: d, encoding: .utf8) else { DispatchQueue.main.async { from.text("{\"type\":\"EXPIRE\",\"src\":\"\(to)\",\"dst\":\"\(from.peer)\"}") }; return }
        DispatchQueue.main.async { l.text(t) } }
}
/// A key that lives only as long as the test.
final class SoftKey: NSObject, DeviceKey { private let k = P256.Signing.PrivateKey(); lazy var publicKey = Codec.shared.b64u(b: Apple.shared.bytes(d: k.publicKey.x963Representation)); func sign(message: KotlinByteArray) -> KotlinByteArray? { (try? k.signature(for: Apple.shared.data(b: message)).rawRepresentation).map { Apple.shared.bytes(d: $0) } } }

/// Test builds only: a nursery and a phone in one process, over real WebRTC, with a drawn room, made-up sound and no internet.
/// Started with `-lulloDemo watch` or `-lulloDemo start`; `-lulloCry 5` makes the room cry and `-lulloLost 5` turns the nursery off after so many seconds.
final class Demo: Parts {
    let engine = Engine(); let files: Files; let site = ""; private let vault = Vault(key: SymmetricKey(size: .bits256)); private let root: URL; private var keys: [Int: SoftKey] = [:]
    private(set) var core: Nursery?; private(set) var device: NurseryDevice?; private var beat: Timer?; private var n = 0; private var phase = 0.0; private let args = ProcessInfo.processInfo.arguments
    /// Whether the made-up room is crying.
    var crying = false; private var logged = false; private weak var app: Lullo?
    static func parts() -> Demo? { ProcessInfo.processInfo.arguments.contains("-lulloDemo") ? try? Demo() : nil }
    init() throws { root = FileManager.default.temporaryDirectory.appendingPathComponent("demo-" + UUID().uuidString); files = Files(try Files.place(root.appendingPathComponent("phone")), vault); AppleHost.local = Switchboard(); Self.warm() }
    /// In the simulator Apple's sound service runs inside the app. The first time, it reads its own files, and on a slow Mac that took longer than Apple waits before it ends the app (docs/PHASE_10_TEST_RESULTS.md). Reading them first keeps that out of the tests. A real device has a separate sound service, so this proves nothing about one.
    private static func warm() { var d = AudioChannelDescription(), n = UInt32(MemoryLayout<Unmanaged<CFString>?>.size), s: Unmanaged<CFString>?; d.mChannelLabel = kAudioChannelLabel_Left; _ = AudioFormatGetProperty(kAudioFormatProperty_ChannelShortName, UInt32(MemoryLayout<AudioChannelDescription>.size), &d, &n, &s); s?.release() }
    func key(_ slot: Int) -> DeviceKey { keys[slot] ?? { let k = SoftKey(); keys[slot] = k; return k }() }
    func host(_ slot: Int) -> AppleHost { AppleHost(files, engine) }
    func nursery() -> NurseryDevice? { NurseryDevice(files, engine, vault) }
    func erase() { try? FileManager.default.removeItem(at: root) }
    private func after(_ k: String) -> Double? { args.firstIndex(of: k).flatMap { $0 + 1 < args.count ? Double(args[$0 + 1]) : nil } }
    func ready(_ a: Lullo) { app = a; if args.contains("-lulloAsk") { a.alerts.ask {} }; if args.contains("watch") { room(); a.join(invite("owner"), 1) } }
    func invite(_ role: String) -> Invite { Invite.companion.parse(link: core!.invite(role: role).link)! }
    /// Starts the made-up nursery. It accepts every phone that has an invitation.
    func room() {
        let d = NurseryDevice(Files(try! Files.place(root.appendingPathComponent("room")), vault), engine, vault); device = d; let x = Nursery(host: d, key: SoftKey(), verifier: Checker(), changed: {}, version: Lullo.version, micRate: 48000); core = x; x.site = "https://lullo.invalid/"; d.core = x; d.nursery = x; d.begin(); x.start()
        let t = Timer(timeInterval: 0.05, repeats: true) { [weak self] _ in self?.step() }; RunLoop.main.add(t, forMode: .common); beat = t
        if args.contains("-lulloFast") { let f = Timer(timeInterval: 1.0 / 60, repeats: true) { [weak self] _ in self?.app?.watcher()?.changed() }; RunLoop.main.add(f, forMode: .common) }
    }
    func off() { core?.stop(); device?.end(); beat?.invalidate(); beat = nil; core = nil; device = nil }
    private func step() {
        guard let x = core, let d = device else { return }; n += 1; if n % 2 == 0 { x.tick() }; for a in x.state.asking { x.accept(rid: a.rid) }
        d.pretend((0..<2400).map { _ in phase += 1 / 48000; return crying ? Float(0.3 * sin(2 * .pi * 450 * phase) + 0.2 * sin(2 * .pi * 900 * phase) + 0.1 * sin(2 * .pi * 1350 * phase)) : Float.random(in: -0.002...0.002) })
        guard let w = app?.watcher(), w.connected else { return }; if !logged && w.client.care.ready { logged = true; log(w); n = 0 }
        if logged, let s = after("-lulloCry"), Double(n) / 20 > s { crying = true }; if logged, let s = after("-lulloLost"), Double(n) / 20 > s { off() }
    }
    private func log(_ w: Watcher) { let t = w.client.care.now(), h: Int64 = 3_600_000
        for f in [["k": "bottle", "t": t - 2 * h, "mk": "formula", "ml": 110.0], ["k": "diaper", "t": t - h, "ty": "wet"], ["k": "sleep", "t": t - 5 * h, "e": t - 3 * h, "ca": "nap"], ["k": "growth", "t": t - 48 * h, "wg": 4200], ["k": "growth", "t": t - 4 * h, "wg": 4350], ["k": "note", "t": t - 3 * h, "n": "Slept well after the walk"]] as [[String: Any?]] { _ = w.put(f.merging(["id": ""]) { a, _ in a }) } }
}
#endif
