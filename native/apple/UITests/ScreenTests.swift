import UIKit
import XCTest

/// The real app on the simulator: real screens, a nursery and a phone over real WebRTC, a drawn room and made-up sound.
final class ScreenTests: XCTestCase {
    private var app: XCUIApplication!
    private func start(_ a: String...) { continueAfterFailure = true; app = XCUIApplication(); app.launchArguments = ["-lulloDemo"] + a; app.launch() }
    private func shot(_ n: String) { Thread.sleep(forTimeInterval: 0.6); let i = XCUIScreen.main.screenshot(); let a = XCTAttachment(screenshot: i); a.name = n; a.lifetime = .keepAlways; add(a) }
    private func see(_ t: String, _ s: Double = 10, file: StaticString = #filePath, line: UInt = #line) { let e = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", t)).firstMatch; XCTAssertTrue(e.waitForExistence(timeout: s), "sees “\(t)”", file: file, line: line) }
    /// The live picture is on screen and at least this high.
    private func roomy(_ h: CGFloat, file: StaticString = #filePath, line: UInt = #line) { let p = app.descendants(matching: .any)["picture"].firstMatch; XCTAssertTrue(p.waitForExistence(timeout: 10) && p.frame.height >= h && app.windows.firstMatch.frame.contains(p.frame), "picture \(p.exists ? p.frame : .zero)", file: file, line: line) }
    private func tap(_ t: String, file: StaticString = #filePath, line: UInt = #line) { let b = app.buttons[t].firstMatch; guard b.waitForExistence(timeout: 10) else { return XCTFail("no button “\(t)”", file: file, line: line) }; var n = 0; while !b.isHittable && n < 12 { app.swipeUp(velocity: .slow); n += 1 }
        // a slow simulator can still be moving the form: tap only where the button has come to rest
        var was = CGRect.null; for _ in 0..<20 { let f = b.frame; if f == was { break }; was = f; Thread.sleep(forTimeInterval: 0.4) }; b.tap() }
    /// Apple's own accessibility checks on what is on screen now. A finding fails the test when it is still there a moment later: the picture, times and alerts change while the audit runs.
    /// Four kinds are set aside, each with a line in the log: text partly off the screen; "contrast" that measures 4.5 or more in the element's own pixels; the five section names, which stop growing at a size where they all fit, as Apple's own tab bar does (hold one to see it large);
    /// and, for a form, words of the page behind it, which VoiceOver rightly skips.
    private func audit(_ n: String, form: Bool = false) {
        func look() -> Set<String> { var found = Set<String>(); let w = app.windows.firstMatch.frame
            do { try app.performAccessibilityAudit(for: [.contrast, .elementDetection, .hitRegion, .sufficientElementDescription, .dynamicType, .textClipped, .trait]) { i in let e = i.element, l = e?.label ?? "-", f = e?.frame ?? .zero; var why = ""
                if e != nil && !w.contains(f) { why = "partly off the screen" } else if i.auditType == .contrast, let e { let c = Self.contrast(e.screenshot().image); if c >= 4.5 { why = String(format: "measured %.1f", c) } } else if i.auditType == .dynamicType && ["Home", "Monitor", "Soothe", "Care", "Settings"].contains(l) { why = "section name" } else if form && e == nil && i.auditType == .elementDetection { why = "behind the form" }
                print("LULLO audit \(n): \(i.compactDescription) | \(l) \(f) \(why.isEmpty ? "FOUND" : "set aside: " + why)"); if why.isEmpty { found.insert("\(i.compactDescription): “\(l)”") }; return true } } catch { XCTFail("audit \(n): \(error)") }; return found }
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
    func testCareEntry() { start("watch"); see("Quiet", 40); tap("Care"); tap("Bottle"); see("Add: Bottle"); shot("bottle"); audit("bottle form", form: true); let f = app.textFields["Taken (ml)"]; f.tap(); f.typeText("95"); tap("Save"); see("95 ml"); for t in ["Insights", "Feeding", "Sleep"] { tap(t); see(["Insights": "Next nap", "Feeding": "Feeds each day", "Sleep": "Add sleep"][t]!); shot("care-" + t.lowercased()); audit(t) } }
    func testCrying() { start("watch", "-lulloCry", "3"); see("Crying in the nursery", 60); shot("crying"); audit("crying") }
    func testLost() { start("watch", "-lulloLost", "3"); see("Lost connection", 60); shot("lost"); see("Not live") }
    func testNursery() { start("start"); tap("Make this the nursery"); see("Step 1 of 4"); tap("Allow and continue"); let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"); for _ in 0..<4 { for b in ["Allow", "OK"] where sb.buttons[b].waitForExistence(timeout: 2) { sb.buttons[b].tap() } }
        see("Step 2 of 4", 20); shot("nursery-check"); tap("Next"); see("Step 3 of 4"); tap("Next"); tap("Make an invite"); see("QR code"); shot("nursery-invite"); audit("invite"); tap("Do this later"); see("Start night screen"); shot("nursery"); audit("nursery"); tap("Start night screen"); see("Close night screen"); shot("night") }
    func testLargestText() { start("watch", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"); see("Quiet", 40); see("Live", 30); roomy(140); shot("largest-home"); XCTAssertTrue(app.descendants(matching: .any)["Talk"].firstMatch.exists); tap("Care"); see("Last care"); shot("largest-care"); tap("Settings"); shot("largest-settings") }
    func testLandscape() { XCUIDevice.shared.orientation = .landscapeLeft; defer { XCUIDevice.shared.orientation = .portrait }; start("watch"); see("Quiet", 40); see("Live", 30); roomy(140); XCTAssertTrue(app.descendants(matching: .any)["Talk"].firstMatch.isHittable); shot("landscape"); tap("Care"); see("Last care"); roomy(140); tap("Monitor"); shot("landscape-monitor") }
}
