import XCTest

/// The real app on the simulator: real screens, a nursery and a phone over real WebRTC, a drawn room and made-up sound.
final class ScreenTests: XCTestCase {
    private var app: XCUIApplication!
    private func start(_ a: String...) { continueAfterFailure = true; app = XCUIApplication(); app.launchArguments = ["-lulloDemo"] + a; app.launch() }
    private func shot(_ n: String) { let i = app.screenshot(); let a = XCTAttachment(screenshot: i); a.name = n; a.lifetime = .keepAlways; add(a) }
    private func see(_ t: String, _ s: Double = 10, file: StaticString = #filePath, line: UInt = #line) { let e = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", t)).firstMatch; XCTAssertTrue(e.waitForExistence(timeout: s), "sees “\(t)”", file: file, line: line) }
    private func tap(_ t: String, file: StaticString = #filePath, line: UInt = #line) { let b = app.buttons[t].firstMatch; guard b.waitForExistence(timeout: 10) else { return XCTFail("no button “\(t)”", file: file, line: line) }; var n = 0; while !b.isHittable && n < 12 { app.swipeUp(velocity: .slow); n += 1 }; b.tap() }
    /// Apple's own accessibility checks on what is on screen now.
    private func audit(_ n: String) { do { try app.performAccessibilityAudit(for: [.contrast, .elementDetection, .hitRegion, .sufficientElementDescription, .dynamicType, .textClipped, .trait]) { i in print("LULLO audit \(n): \(i.auditType) \(i.compactDescription) | \(i.element?.label ?? "-") \(i.element?.frame ?? .zero)"); return false } } catch { XCTFail("audit \(n): \(error)") } }

    func testStartAndJoin() { start("start"); see("Watch from this device"); see("does not monitor breathing"); shot("start"); audit("start"); tap("Join a nursery"); see("Or type it in"); shot("join"); audit("join"); tap("Join"); see("Check the codes") }
    func testWatching() { start("watch"); see("Quiet", 40); see("Live", 30); shot("home"); audit("home")
        for (t, s) in [("Monitor", "Quality"), ("Soothe", "White noise"), ("Care", "Last care"), ("Settings", "Alerts on this phone")] { tap(t); see(s); shot(t.lowercased()); audit(t) }
        tap("Home"); tap("Nightstand"); see("Last feed"); shot("nightstand") }
    func testCareEntry() { start("watch"); see("Quiet", 40); tap("Care"); tap("Bottle"); see("Add: Bottle"); shot("bottle"); audit("bottle form"); let f = app.textFields["Taken (ml)"]; f.tap(); f.typeText("95"); tap("Save"); see("95 ml"); for t in ["Insights", "Feeding", "Sleep"] { tap(t); shot("care-" + t.lowercased()); audit(t) } }
    func testCrying() { start("watch", "-lulloCry", "3"); see("Crying in the nursery", 60); shot("crying"); audit("crying") }
    func testLost() { start("watch", "-lulloLost", "3"); see("Lost connection", 60); shot("lost"); see("Not live") }
    func testNursery() { start("start"); tap("Make this the nursery"); see("Step 1 of 4"); tap("Allow and continue"); let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"); for _ in 0..<4 { for b in ["Allow", "OK"] where sb.buttons[b].waitForExistence(timeout: 2) { sb.buttons[b].tap() } }
        see("Step 2 of 4", 20); shot("nursery-check"); tap("Next"); see("Step 3 of 4"); tap("Next"); tap("Make an invite"); see("QR code"); shot("nursery-invite"); audit("invite"); tap("Do this later"); see("Start night screen"); shot("nursery"); audit("nursery"); tap("Start night screen"); see("Close night screen"); shot("night") }
    func testLargestText() { start("watch", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"); see("Quiet", 40); shot("largest-home"); XCTAssertTrue(app.descendants(matching: .any)["Talk"].firstMatch.isHittable); tap("Care"); see("Last care"); shot("largest-care"); tap("Settings"); shot("largest-settings") }
    func testLandscape() { XCUIDevice.shared.orientation = .landscapeLeft; defer { XCUIDevice.shared.orientation = .portrait }; start("watch"); see("Quiet", 40); XCTAssertTrue(app.descendants(matching: .any)["Talk"].firstMatch.isHittable); shot("landscape"); tap("Monitor"); shot("landscape-monitor") }
}
