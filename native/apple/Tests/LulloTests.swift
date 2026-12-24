import ActivityKit
import AVFoundation
import CryptoKit
import LulloCore
import SwiftUI
import WebRTC
import XCTest
@testable import Lullo

/// Runs the main loop until something is true.
func until(_ s: Double = 20, _ what: String, file: StaticString = #filePath, line: UInt = #line, _ f: () -> Bool) { let end = Date().addingTimeInterval(s); while !f() && Date() < end { RunLoop.main.run(until: Date().addingTimeInterval(0.05)) }; XCTAssertTrue(f(), what, file: file, line: line) }
private func folder() throws -> URL { try Files.place(FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)) }

final class StorageTests: XCTestCase {
    func testVaultSealsAndRefusesChanges() throws { let v = Vault(key: SymmetricKey(size: .bits256)); var d = try v.seal("café 🌙"); XCTAssertEqual(v.open(d), "café 🌙"); XCTAssertNil(String(data: d, encoding: .utf8)?.range(of: "café")); d[d.count - 1] ^= 1; XCTAssertNil(v.open(d)); XCTAssertNil(Vault(key: SymmetricKey(size: .bits256)).open(try v.seal("x"))) }
    func testFilesKeepEncryptAndWipe() throws { let u = try folder(), v = Vault(key: SymmetricKey(size: .bits256)); let f = Files(u, v); f.save("s2-pair", "secret-room"); f.save("prefs", "p"); f.flush()
        for x in try FileManager.default.contentsOfDirectory(at: u, includingPropertiesForKeys: nil) { XCTAssertNil(try Data(contentsOf: x).range(of: Data("secret".utf8))) }
        let g = Files(u, v); XCTAssertEqual(g.load("s2-pair"), "secret-room"); g.wipe("s2-"); XCTAssertNil(g.load("s2-pair")); XCTAssertEqual(Files(u, v).load("prefs"), "p"); XCTAssertNil(Files(u, v).load("s2-pair")); g.save("prefs", nil); g.flush(); XCTAssertNil(Files(u, v).load("prefs"))
        XCTAssertEqual(try u.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup, true) }
    func testCareDatabase() throws { let u = try folder(), v = Vault(key: SymmetricKey(size: .bits256)); let d = CareDatabase(u, v); XCTAssertNil(d.meta()); XCTAssertTrue(d.commit(put: ["a": "{one}", "b": "{two}"], delete: Set<String>(), meta: "m1", clear: false)); XCTAssertTrue(d.commit(put: ["a": "{three}"], delete: Set(["b"]), meta: "m2", clear: false)); XCTAssertEqual(CareDatabase(u, v).all(), ["{three}"]); XCTAssertEqual(CareDatabase(u, v).meta(), "m2"); XCTAssertTrue(d.commit(put: [:], delete: [String](), meta: "m3", clear: true)); XCTAssertEqual(d.all(), []); XCTAssertEqual(d.meta(), "m3") }
    func testDeviceKeyStaysTheSameAndSigns() throws { defer { Keychain.erase("key-test") }; let k: EnclaveKey; do { k = try EnclaveKey("key-test") } catch { return XCTFail("keychain: \(error)") }
        print("LULLO device key in the Secure Enclave: \(k.inHardware)"); XCTAssertEqual(try EnclaveKey("key-test").publicKey, k.publicKey); let m = Apple.shared.bytes(d: Data("hello".utf8)), pub = Apple.shared.bytes(d: Data(base64URL: k.publicKey)); let s = try XCTUnwrap(k.sign(message: m)); XCTAssertEqual(s.size, 64); XCTAssertTrue(Checker().verify(publicKey: pub, signature: s, message: m)); XCTAssertFalse(Checker().verify(publicKey: pub, signature: s, message: Apple.shared.bytes(d: Data("hullo".utf8)))) }
}
private extension Data { init(base64URL s: String) { let t = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/"); self = Data(base64Encoded: t + String(repeating: "=", count: (4 - t.count % 4) % 4))! } }

final class MediaTests: XCTestCase {
    func testResamplerKeepsLengthAndPitch() { for rate in [16000.0, 24000, 44100, 48000] { var r = Resampler(from: rate), n = 0, up = 0; var last: Float = 0; var out = [Float](repeating: 0, count: 16384); for b in 0..<100 { let k = Int(rate / 100); let x = (0..<k).map { Float(sin(2 * .pi * 440 * Double(b * k + $0) / rate)) }; let got = r.run(x, k, &out, 16384); for i in 0..<got { if last < 0 && out[i] >= 0 { up += 1 }; last = out[i] }; n += got }; XCTAssertEqual(Double(n), 48000, accuracy: 4, "\(rate)"); XCTAssertEqual(Double(up), 440, accuracy: 2, "\(rate)") } }
    func testPictureTurnsUpright() throws { let p = Picture(); func at(_ b: CVPixelBuffer, _ x: Int, _ y: Int) -> Int { CVPixelBufferLockBaseAddress(b, .readOnly); defer { CVPixelBufferUnlockBaseAddress(b, .readOnly) }; return Int(CVPixelBufferGetBaseAddressOfPlane(b, 0)!.assumingMemoryBound(to: UInt8.self)[y * CVPixelBufferGetBytesPerRowOfPlane(b, 0) + x]) }
        let up = try XCTUnwrap(p.convert(Pattern.frame(0))); XCTAssertEqual(CVPixelBufferGetWidth(up), 640); let lamp = at(up, 540, 80), wall = at(up, 20, 20); XCTAssertGreaterThan(lamp, wall + 100)
        let r90 = try XCTUnwrap(p.convert(Pattern.frame(0, ._90))); XCTAssertEqual([CVPixelBufferGetWidth(r90), CVPixelBufferGetHeight(r90)], [360, 640]); XCTAssertEqual(at(r90, 359 - 80, 540), lamp)
        let r180 = try XCTUnwrap(p.convert(Pattern.frame(0, ._180))); XCTAssertEqual(at(r180, 99, 279), lamp); let r270 = try XCTUnwrap(p.convert(Pattern.frame(0, ._270))); XCTAssertEqual(at(r270, 80, 99), lamp) }
    /// Apple's sound engine raises an exception for some failures, which would end the app. (It can also end the app itself when the sound service hangs; nothing in the app can stop that, so `Alerts.lease` tells the parent.)
    func testSoundFailureNeverEndsTheApp() { let s = Sound(); defer { Sound.faults = 0; s.set(.off) }; var told: [Bool] = []; s.onInterruption = { told.append($0) }
        Sound.faults = 1; XCTAssertFalse(s.set(.listen)); XCTAssertTrue(s.interrupted); XCTAssertEqual(s.problem, "lullo.test -1"); s.check(); XCTAssertFalse(s.interrupted, s.problem); XCTAssertEqual(s.problem, ""); XCTAssertEqual(told, [true, false])
        s.set(.off); Sound.faults = 1; s.ring(.cry); XCTAssertEqual(Sound.faults, 0); XCTAssertFalse(s.interrupted, "the alarm tries again with a fresh engine") }
    func testMovementPicture() { let g = NurseryDevice.small(Pattern.frame(0)); XCTAssertEqual(g.count, 48 * 27); XCTAssertGreaterThan(g[6 * 48 + 40], g[48] + 100) }
    func testEveryIconDraws() { for (k, d) in paths { let b = Drawn.read(d).boundingRect; XCTAssertFalse(b.isEmpty && b.width + b.height == 0, k); XCTAssertTrue(CGRect(x: -0.5, y: -0.5, width: 25, height: 25).contains(b), "\(k) \(b)") } }
    /// Every pair of text and ground the screens use, in the three themes and over the picture (WCAG 2: 4.5 to 1).
    func testColoursAreReadable() {
        func lum(_ h: UInt32) -> Double { func l(_ s: UInt32) -> Double { let v = Double(h >> s & 255) / 255; return v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }; return 0.2126 * l(16) + 0.7152 * l(8) + 0.0722 * l(0) }
        func ratio(_ a: UInt32, _ b: UInt32) -> Double { let x = lum(a), y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }
        let n = ["bg", "p1", "p2", "line", "ink", "mute", "glow", "onGlow", "glowT", "rose", "onRose", "roseT", "deep", "onDeep", "deepT", "warn", "onWarn", "warnT"]
        for (name, t) in [("dark", Roles.midnight), ("light", .daylight), ("night", .night)] { XCTAssertEqual(t.hex.count, n.count); func c(_ x: String) -> UInt32 { t.hex[n.firstIndex(of: x)!] }
            for g in ["bg", "p1", "p2"] { for x in ["ink", "mute", "glowT", "roseT", "deepT", "warnT"] { XCTAssertGreaterThanOrEqual(ratio(c(x), c(g)), 4.5, "\(name): \(x) on \(g)") } }
            for x in ["Glow", "Rose", "Deep", "Warn"] { XCTAssertGreaterThanOrEqual(ratio(c("on" + x), c(x.lowercased())), 4.5, "\(name): on\(x)") } }
        // the words over the picture: 70% scrim on the brightest picture there can be
        func mix(_ s: UInt32) -> UInt32 { UInt32((Double(s) * 0.7 + 255 * 0.3).rounded()) }; XCTAssertGreaterThanOrEqual(ratio(0xeef3fb, mix(8) << 16 | mix(13) << 8 | mix(24)), 4.5, "over a white picture") }
    func testPictureConversionSpeed() { let p = Picture(); p.look = Look3(bright: 150, contrast: 120, lift: 130); RunLoop.main.run(until: Date().addingTimeInterval(0.1)); let f = Pattern.frame(0, ._90); let t = Date(); for _ in 0..<60 { _ = p.convert(f) }; print("LULLO picture conversion, 640×360 turned and adjusted: \(String(format: "%.2f", Date().timeIntervalSince(t) / 60 * 1000)) ms a frame (simulator)") }
}

/// A nursery and phones in one process, over real WebRTC, with the real handshake.
final class SessionTests: XCTestCase {
    private var demo: Demo!; private var app: Lullo!
    override func setUpWithError() throws { demo = try Demo(); app = Lullo(demo); demo.room() }
    override func tearDown() { app.unwatch(); demo.off(); AppleHost.local = nil }
    private func watch(_ role: String = "owner") -> Watcher { app.join(demo.invite(role), 1); let w = app.watcher()!; until(30, "connected: \(w.state.message)") { w.connected }; return w }

    func testPictureStateAndHealth() { let w = watch(); XCTAssertEqual(w.state.role, "owner"); until(30, "live picture") { w.state.live && w.host.screen.shown > 5 }; XCTAssertEqual(w.state.word, "Quiet"); until(10, "nursery health") { w.look.health?.i("mic") == 1 && w.look.health?.i("cam") == 1 }; XCTAssertEqual(w.ratio, 640.0 / 360, accuracy: 0.05); XCTAssertNotNil(w.host.screen.photo()); let d = app.diagnostics(); for x in [w.client.me, w.client.pairedRoom ?? "?", "Nursery picture"] { XCTAssertFalse(d.contains(x)) } }
    func testCryingRaisesTheAlarmAndCalms() { let w = watch(); demo.crying = true; until(20, "crying") { w.state.tone == "cry" }; XCTAssertEqual(app.alerts.last?.0, 1); XCTAssertEqual(app.alerts.last?.1, .cry); XCTAssertEqual(app.shot()?.tone, "cry"); demo.crying = false; until(40, "quiet again") { w.state.tone == "quiet" } }
    func testLostConnectionRaisesTheAlarm() { let w = watch(); demo.off(); until(30, "lost") { w.state.lost }; XCTAssertEqual(app.alerts.last?.1, .lost); XCTAssertFalse(w.state.live) }
    /// Set only while this device monitors: a choice to stop must not alarm anyone.
    func testStoppedNoticeIsSetOnlyWhileMonitoring() { XCTAssertFalse(app.alerts.leased); _ = watch(); XCTAssertTrue(app.alerts.leased); app.unwatch(); XCTAssertFalse(app.alerts.leased); _ = watch(); XCTAssertTrue(app.alerts.leased); app.forget(app.watcher()!); XCTAssertFalse(app.alerts.leased) }
    /// If the app ends, "Quiet" must not stay on the lock screen: iOS marks it as out of date within 90 seconds. A new start carries on with the same one.
    func testLiveActivityGoesOutOfDateSoon() throws { try XCTSkipUnless(ActivityAuthorizationInfo().areActivitiesEnabled, "Live Activities are off here"); typealias A = Activity<WatchingAttributes>; let w = watch(); app.snapshot()
        until(20, "on the lock screen") { A.activities.contains { $0.content.state.word == w.state.word } }; let left = A.activities.compactMap { $0.content.staleDate?.timeIntervalSinceNow }; XCTAssertEqual(left.count, 1); XCTAssertTrue(left.allSatisfy { $0 > 0 && $0 <= 90 }, "\(left)")
        Island().show(app.shot()!); RunLoop.main.run(until: Date().addingTimeInterval(1)); XCTAssertEqual(A.activities.filter { $0.activityState == .active }.count, 1); app.unwatch(); until(20, "gone after Stop watching") { !A.activities.contains { $0.activityState == .active || $0.activityState == .stale } } }
    func testCareReachesTheNurseryAndItsDatabase() { let w = watch(); until(20, "care ready") { w.client.care.ready }; let t = w.client.care.now(); XCTAssertTrue(w.put(["id": "", "k": "bottle", "t": t, "mk": "formula", "ml": 90.0])); until(20, "saved") { w.client.care.waiting == 0 && w.records.contains { $0.kind == "bottle" && $0.n("ml") == 90 && !$0.has("pend") } }; XCTAssertTrue(demo.device!.db.all().contains { $0.contains("formula") }); XCTAssertFalse(w.put(["id": "", "k": "sleep", "t": t, "e": t - 1000, "ca": "nap"]))
        let r = w.records.first { $0.kind == "bottle" }!; w.act { $0.care.delete(id: r.id) }; until(20, "deleted") { !w.records.contains { $0.kind == "bottle" } }
        w.put(["id": "", "k": "breast", "t": t, "e": 0, "sg": [["L", t, 0] as [Any]]]) ? () : XCTFail("breast timer"); until(20, "running") { w.records.contains { $0.kind == "breast" && $0.running && $0.openSide == "L" } } }
    func testViewerLimits() { let w = watch("viewer"); until(20, "viewer") { w.state.role == "viewer" }; for c in ["hist", "log", "ctl", "talk", "manage"] { XCTAssertFalse(w.can(c), c) }; XCTAssertTrue(w.records.isEmpty) }
    func testRemovedPhoneIsCutOff() { let w = watch("parent"); let me = w.client.me; demo.core!.remove(id: me); until(20, "cut off") { !w.connected }; XCTAssertFalse(demo.core!.state.devices.keys.contains(me)) }
    func testQualityAudioOnlyStopsThePicture() { let w = watch(); until(30, "live") { w.state.live }; app.prefs.set("q1", "audio"); w.act { $0.quality(m: "audio") }; RunLoop.main.run(until: Date().addingTimeInterval(4)); let n = w.host.screen.shown; RunLoop.main.run(until: Date().addingTimeInterval(3)); XCTAssertLessThanOrEqual(w.host.screen.shown - n, 1); XCTAssertTrue(w.connected) }
    func testForgetDeletesThisPhonesCopy() { let w = watch(); until(20, "care") { w.client.care.ready }; app.forget(w); demo.files.flush(); XCTAssertNil(demo.files.load("pair")); XCTAssertTrue(app.watchers.isEmpty); XCTAssertNil(app.shot()) }
    func testInvitationsFromLinks() { XCTAssertNil(Invite.companion.parse(link: "https://example.com/#r=ABC")); let n = demo.core!.invite(role: "parent"); XCTAssertNotNil(Invite.companion.typed(room: n.room, code: n.code)); XCTAssertNil(Invite.companion.typed(room: "x", code: "y")); XCTAssertNotNil(InviteCard.qr(n.link)) }
}
