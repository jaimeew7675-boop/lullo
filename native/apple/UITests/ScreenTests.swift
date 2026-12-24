import UIKit
import XCTest

/// The real app on the simulator: real screens, a nursery and a phone over real WebRTC, a drawn room and made-up sound.
final class ScreenTests: XCTestCase {
    private var app: XCUIApplication!
    private func start(_ a: String...) { continueAfterFailure = true; app = XCUIApplication(); app.launchArguments = ["-lulloDemo"] + a; app.launch() }
    private func shot(_ n: String) { Thread.sleep(forTimeInterval: 0.6); let i = XCUIScreen.main.screenshot(); let a = XCTAttachment(screenshot: i); a.name = n; a.lifetime = .keepAlways; add(a) }
    private func see(_ t: String, _ s: Double = 10, file: StaticString = #filePath, line: UInt = #line) { let e = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", t)).firstMatch; XCTAssertTrue(e.waitForExistence(timeout: s), "sees “\(t)”", file: file, line: line) }
    /// The app's own window. An iPad also lists one without a size, so the first isn't it.
    private var window: CGRect { app.windows.allElementsBoundByIndex.map(\.frame).max { $0.width * $0.height < $1.width * $1.height } ?? .zero }
    /// The live picture is on screen and at least this high.
    private func roomy(_ h: CGFloat, file: StaticString = #filePath, line: UInt = #line) { let p = app.descendants(matching: .any)["picture"].firstMatch; XCTAssertTrue(p.waitForExistence(timeout: 10) && p.frame.height >= h && window.contains(p.frame), "picture \(p.exists ? p.frame : .zero)", file: file, line: line) }
    private func tap(_ t: String, file: StaticString = #filePath, line: UInt = #line) { let b = app.buttons[t].firstMatch; guard b.waitForExistence(timeout: 10) else { return XCTFail("no button “\(t)”", file: file, line: line) }; var n = 0; while !b.isHittable && n < 12 { app.swipeUp(velocity: .slow); n += 1 }
        // a slow simulator can still be moving the form: tap only where the button has come to rest
        var was = CGRect.null; for _ in 0..<20 { let f = b.frame; if f == was { break }; was = f; Thread.sleep(forTimeInterval: 0.4) }; b.tap() }
    /// Apple's own accessibility checks on what is on screen now. A finding fails the test when it is still there a moment later: the picture, times and alerts change while the audit runs.
    /// Findings are set aside only for these reasons, each with a line in the log: text partly off the screen; "contrast" that measures 4.5 or more in the element's own pixels; the five section names, which stop growing at a size where they all fit, as Apple's own tab bar does (hold one to see it large);
    /// for a form, words of the page behind it, which VoiceOver rightly skips; and findings that name nothing on the page: while it enlarges the text, the audit loses hold of the parts that a larger text lays out anew.
    /// Those are checked where they can be seen: clipped text in testLargestText (`largest`, where nothing of the kind is set aside), colours in testColoursAreReadable.
    private func audit(_ n: String, form: Bool = false, largest: Bool = false) { let kinds: XCUIAccessibilityAuditType = largest ? [.contrast, .elementDetection, .hitRegion, .sufficientElementDescription, .textClipped, .trait] : [.contrast, .elementDetection, .hitRegion, .sufficientElementDescription, .dynamicType, .textClipped, .trait]
        func look() -> Set<String> { var found = Set<String>(); let w = window; XCTAssertGreaterThan(w.width, 300)
            // on a slow machine the check can run out of time without an answer; only then it runs again
            for go in 1...3 { found = []; do { try app.performAccessibilityAudit(for: kinds) { i in let e = i.element, l = e?.label ?? "-", f = e?.frame ?? .zero; var why = ""
                if e != nil && !w.contains(f) { why = "partly off the screen" } else if i.auditType == .contrast, let e { let c = Self.contrast(e.screenshot().image); if c >= 4.5 { why = String(format: "measured %.1f", c) } } else if i.auditType == .dynamicType && ["Home", "Monitor", "Soothe", "Care", "Settings"].contains(l) { why = "section name" } else if form && e == nil && i.auditType == .elementDetection { why = "behind the form" } else if !largest && e == nil && (i.auditType == .textClipped || i.auditType == .contrast) { why = "names nothing on the page" }
                print("LULLO audit \(n): \(i.compactDescription) | \(l) \(f) \(why.isEmpty ? "FOUND" : "set aside: " + why)\(e == nil ? " | " + i.detailedDescription.replacingOccurrences(of: "\n", with: " ") : "")"); if why.isEmpty { found.insert("\(i.compactDescription): “\(l)”") }; return true }; return found } catch { if (error as NSError).code == -56 && go < 3 { print("LULLO audit \(n): ran out of time, try \(go)") } else { XCTFail("audit \(n): \(error)"); return found } } }; return found }
        var bad = look(); if !bad.isEmpty { Thread.sleep(forTimeInterval: 2); bad.formIntersection(look()) }; for b in bad.sorted() { XCTFail("audit \(n): \(b)") } }
    /// The contrast between an element's most common brightness and its lightest or darkest strokes (WCAG 2).
    private static func contrast(_ i: UIImage) -> Double {
        guard let g = i.cgImage else { return 0 }; let w = g.width, h = g.height; var b = [UInt8](repeating: 0, count: w * h * 4)
        guard w * h > 50, let c = CGContext(data: &b, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return 0 }
        c.draw(g, in: CGRect(x: 0, y: 0, width: w, height: h)); func lin(_ x: UInt8) -> Double { let v = Double(x) / 255; return v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        let l = stride(from: 0, to: b.count, by: 4).map { 0.2126 * lin(b[$0]) + 0.7152 * lin(b[$0 + 1]) + 0.0722 * lin(b[$0 + 2]) }.sorted(), m = l[l.count / 2] + 0.05
        return max((l[l.count * 98 / 100] + 0.05) / m, m / (l[l.count * 2 / 100] + 0.05)) }

    func testStartAndJoin() { start("start"); see("Watch from this device"); see("does not monitor breathing"); shot("start"); audit("start"); tap("Join a nursery"); see("Or type it in"); shot("join"); audit("join"); tap("Join"); see("Check the codes") }
    func testWatching() { start("watch"); see("Quiet", 40); see("Live", 30); shot("home"); audit("home")
        for (t, s) in [("Monitor", "Quality"), ("Soothe", "White noise"), ("Care", "Last care"), ("Settings", "Alerts on this phone")] { tap(t); see(s); shot(t.lowercased()); audit(t) }
        tap("Home"); tap("Nightstand"); see("Last feed"); shot("nightstand") }
    func testCareEntry() { defer { XCUIDevice.shared.orientation = .portrait }; start("watch"); see("Quiet", 40); tap("Care"); tap("Bottle"); see("Add: Bottle"); shot("bottle"); audit("bottle form", form: true); let f = app.textFields["Taken (ml)"]; f.tap(); 
        // on the keyboard on the screen, as a person would: text sent by typeText counts as an outside keyboard, and an iPad then hides its own at the next touch
        for k in ["9", "5"] { let b = app.keys[k].firstMatch; if b.waitForExistence(timeout: 10) { b.tap() } else { XCTFail("no key \(k)") } }
        // turning the device must not close the form or lose what was typed
        for o in [UIDeviceOrientation.landscapeLeft, .portrait] { XCUIDevice.shared.orientation = o; Thread.sleep(forTimeInterval: 2); XCTAssertTrue(f.waitForExistence(timeout: 10), "the form is still open"); XCTAssertEqual(f.value as? String, "95") }
        tap("Save"); see("95 ml", 15); XCTAssertFalse(f.exists, "one tap on Save closes the form"); for t in ["Insights", "Feeding", "Sleep"] { tap(t); see(["Insights": "Next nap", "Feeding": "Feeds each day", "Sleep": "Add sleep"][t]!); shot("care-" + t.lowercased()); audit(t) } }
    /// Temporary measurement: how many short taps on the Care pages' names do nothing.
    private func lost(_ n: Int, _ name: String, _ audited: Bool, _ a: [String]) { continueAfterFailure = true; app = XCUIApplication(); app.launchArguments = ["-lulloDemo", "watch"] + a; app.launch(); see("Quiet", 40); tap("Care"); see("Last care")
        let l = ["Insights", "Feeding", "Sleep", "Today"], b = l.map { app.buttons[$0].firstMatch }, c = b.map { app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: $0.frame.midX, dy: $0.frame.midY)) }; var gone = 0; let t = Date()
        for i in 0..<n { let k = i % 4; if audited { try? app.performAccessibilityAudit(for: [.dynamicType, .textClipped]) { _ in true } }; c[k].tap(); var ok = false; for _ in 0..<6 where !ok { ok = b[k].isSelected; if !ok { Thread.sleep(forTimeInterval: 0.3) } }; if !ok { gone += 1; print("LULLO lost \(name) at \(i): \(l[k])") } }
        print("LULLO taps \(name): \(gone) of \(n) lost in \(Int(Date().timeIntervalSince(t))) s") }
    func testTapsA() { lost(200, "as now", false, []) }
    func testTapsB() { lost(120, "as now, 60 rebuilds a second", false, ["-lulloFast"]) }
    func testTapsC() { lost(120, "own view, 60 rebuilds a second", false, ["-lulloFast", "-lulloStrip"]) }
    func testTapsD() { lost(40, "as now, after an audit", true, []) }
    func testCrying() { start("watch", "-lulloCry", "3"); see("Crying in the nursery", 60); shot("crying"); audit("crying") }
    func testLost() { start("watch", "-lulloLost", "3"); see("Lost connection", 60); shot("lost"); see("Not live") }
    /// How many pixels in the Dynamic Island have this colour.
    private func island(_ r: Int, _ g: Int, _ b: Int) -> Int { guard let i = XCUIScreen.main.screenshot().image.cgImage else { return -1 }; let w = i.width, h = i.height; var p = [UInt8](repeating: 0, count: w * h * 4)
        guard let c = CGContext(data: &p, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return -1 }; c.draw(i, in: CGRect(x: 0, y: 0, width: w, height: h)); var n = 0
        for y in w * 4 / 100 ..< w * 12 / 100 { for x in w * 28 / 100 ..< w * 74 / 100 { let o = (y * w + x) * 4; if abs(Int(p[o]) - r) < 24 && abs(Int(p[o + 1]) - g) < 24 && abs(Int(p[o + 2]) - b) < 24 { n += 1 } } }; return n }
    /// When the app is ended from outside, iOS itself must tell the parent. After Stop watching it must not.
    func testStoppedAppIsAnnounced() { let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"), notice = sb.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "Lullo stopped")).firstMatch
        start("watch", "-lulloAsk"); if sb.buttons["Allow"].waitForExistence(timeout: 15) { sb.buttons["Allow"].tap() }; see("Quiet", 40); Thread.sleep(forTimeInterval: 20); XCTAssertFalse(notice.exists, "nothing while it runs"); app.terminate(); XCTAssertTrue(notice.waitForExistence(timeout: 90), "iOS says that Lullo stopped"); shot("stopped")
        // the Dynamic Island must not go on saying Quiet (an iPad has none: LulloTests checks the time for both)
        if UIDevice.current.userInterfaceIdiom == .phone { print("LULLO island at the notice: quiet \(island(0x6f, 0xdc, 0xbc)), check \(island(0xff, 0x7f, 0x8b))"); Thread.sleep(forTimeInterval: 60); shot("stopped-later"); let q = island(0x6f, 0xdc, 0xbc), c = island(0xff, 0x7f, 0x8b); print("LULLO island a minute later: quiet \(q), check \(c)"); XCTAssertEqual(q, 0, "no longer says Quiet"); XCTAssertGreaterThan(c, 50, "asks the parent to check") }
        start("watch", "-lulloAsk"); see("Quiet", 40); tap("Settings"); tap("Stop watching"); tap("Stop"); see("Start watching"); Thread.sleep(forTimeInterval: 2); app.terminate(); XCTAssertFalse(notice.waitForExistence(timeout: 75), "no alarm after a choice to stop") }
    func testNursery() { start("start"); tap("Make this the nursery"); see("Step 1 of 4"); tap("Allow and continue"); let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"); for _ in 0..<4 { for b in ["Allow", "OK"] where sb.buttons[b].waitForExistence(timeout: 2) { sb.buttons[b].tap() } }
        see("Step 2 of 4", 20); shot("nursery-check"); tap("Next"); see("Step 3 of 4"); tap("Next"); tap("Make an invite"); see("QR code"); shot("nursery-invite"); audit("invite"); tap("Do this later"); see("Start night screen"); shot("nursery"); audit("nursery"); tap("Start night screen"); see("Close night screen"); shot("night") }
    func testLargestText() { start("watch", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"); see("Quiet", 40); see("Live", 30); roomy(140); shot("largest-home"); XCTAssertTrue(app.descendants(matching: .any)["Talk"].firstMatch.exists); audit("largest home", largest: true); tap("Care"); see("Last care"); shot("largest-care"); audit("largest care", largest: true); tap("Settings"); see("Alerts on"); shot("largest-settings"); audit("largest settings", largest: true) }
    func testLandscape() { XCUIDevice.shared.orientation = .landscapeLeft; defer { XCUIDevice.shared.orientation = .portrait }; start("watch"); see("Quiet", 40); see("Live", 30); roomy(140); XCTAssertTrue(app.descendants(matching: .any)["Talk"].firstMatch.isHittable); shot("landscape"); tap("Care"); see("Last care"); roomy(140); tap("Monitor"); shot("landscape-monitor") }
}
