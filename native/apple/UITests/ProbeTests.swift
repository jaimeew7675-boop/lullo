import XCTest

/// Temporary: finds out what hides an iPad's keyboard when a button is touched.
final class ProbeTests: XCTestCase {
    private func go(_ v: String) { let app = XCUIApplication(), log = "/tmp/lullo-probe-\(v.replacingOccurrences(of: ",", with: "-")).txt"; try? FileManager.default.removeItem(atPath: log)
        app.launchArguments = ["-lulloDemo", "watch", "-lulloKeys", v, "-lulloLog", log]; app.launch()
        if v.contains("plain") { Thread.sleep(forTimeInterval: 10); app.buttons["Open"].tap() } else { XCTAssertTrue(app.buttons["Care"].waitForExistence(timeout: 40)); app.buttons["Care"].tap(); app.buttons["Bottle"].firstMatch.tap() }
        let f = app.textFields["Taken (ml)"]; XCTAssertTrue(f.waitForExistence(timeout: 10)); f.tap(); for k in ["9", "5"] { if app.keys[k].firstMatch.waitForExistence(timeout: 10) { app.keys[k].firstMatch.tap() } }
        Thread.sleep(forTimeInterval: 2); let b = app.buttons["Save"].firstMatch, was = b.frame, typed = "\(f.value ?? "-")"; app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: was.midX, dy: was.midY)).tap(); Thread.sleep(forTimeInterval: 2)
        let up = app.keyboards.firstMatch.exists && app.keyboards.firstMatch.frame.height > 0; print("PROBE [\(v)] typed \(typed): \(!f.exists ? "SAVED, form closed" : app.staticTexts["Pressed 1"].exists ? "PRESSED" : "LOST") keyboard up after: \(up)") }
    func test01() { go("base") }
    func test02() { go("inner,nodress") }
    func test03() { go("inner") }
    func test04() { go("plain,entry") }
    func test05() { go("noscroll") }
    func test06() { go("nonote") }
    func test07() { go("noask") }
    func test08() { go("noscheme") }
    func test09() { go("plain,scroll") }
    func test10() { go("plain,scroll,note") }
}
