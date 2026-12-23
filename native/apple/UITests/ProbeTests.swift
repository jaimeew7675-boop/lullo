import XCTest

/// Temporary: finds out what hides an iPad's keyboard when a button is touched.
final class ProbeTests: XCTestCase {
    private func go(_ n: String, _ a: [String], _ button: String, near: Bool = false) {
        let app = XCUIApplication(), t0 = Date(); func t() -> String { String(format: "%.1f", Date().timeIntervalSince(t0)) }
        app.launchArguments = ["-lulloDemo", "watch"] + a; app.launch(); XCTAssertTrue(app.buttons["Care"].waitForExistence(timeout: 40)); app.buttons["Care"].tap(); app.buttons["Bottle"].firstMatch.tap(); let f = app.textFields["Taken (ml)"]; XCTAssertTrue(f.waitForExistence(timeout: 10)); f.tap()
        for k in ["9", "5"] { if app.keys[k].firstMatch.waitForExistence(timeout: 10) { app.keys[k].firstMatch.tap() } }; print("PROBE \(n) typed \(t()) value \(f.value ?? "-")")
        Thread.sleep(forTimeInterval: 4); let b = app.buttons[button].firstMatch, was = b.frame; print("PROBE \(n) frame \(was) at \(t()), keyboard \(app.keyboards.firstMatch.frame)")
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: was.midX, dy: was.midY)).tap(); print("PROBE \(n) tapped at \(t())"); Thread.sleep(forTimeInterval: 2)
        print("PROBE \(n) after: form open \(f.exists), button \(b.exists ? "\(b.frame)" : "gone"), selected \(b.exists && b.isSelected), keyboard \(app.keyboards.firstMatch.exists ? "\(app.keyboards.firstMatch.frame)" : "gone") at \(t())") }
    func test1Now() { go("now/Save", [], "Save") }
    func test2Never() { go("never/Save", ["-lulloKeys", "never"], "Save") }
    func test3Immediately() { go("immediately/Save", ["-lulloKeys", "immediately"], "Save") }
    func test4Choice() { go("now/Mixed", [], "Mixed") }
}
