import SwiftUI
import ObjectiveC
/// Temporary: switches parts of the form off, and records what hides the keyboard.
enum Pv { static let v = Set((UserDefaults.standard.string(forKey: "lulloKeys") ?? "").split(separator: ",").map(String.init)); static func has(_ s: String) -> Bool { v.contains(s) }
    static func log(_ s: String) { guard let p = UserDefaults.standard.string(forKey: "lulloLog") else { return }; let l = String(format: "%.3f ", Date().timeIntervalSince1970.truncatingRemainder(dividingBy: 10000)) + s + "\n"; if let h = FileHandle(forWritingAtPath: p) { h.seekToEndOfFile(); h.write(Data(l.utf8)); try? h.close() } else { try? l.write(toFile: p, atomically: false, encoding: .utf8) } }
    static func stack() -> String { Thread.callStackSymbols.dropFirst(2).prefix(45).map { $0.split(separator: " ", omittingEmptySubsequences: true).dropFirst().joined(separator: " ") }.joined(separator: "\n      ") }
    static func swap(_ c: AnyClass, _ a: Selector, _ b: Selector) { if let x = class_getInstanceMethod(c, a), let y = class_getInstanceMethod(c, b) { method_exchangeImplementations(x, y) } }
    static func trace() { guard UserDefaults.standard.string(forKey: "lulloLog") != nil else { return }
        for n in [UIResponder.keyboardWillHideNotification, UIResponder.keyboardWillShowNotification, UIWindow.didBecomeKeyNotification, UIWindow.didResignKeyNotification, UIApplication.willResignActiveNotification] { NotificationCenter.default.addObserver(forName: n, object: nil, queue: nil) { m in log("NOTE \(n.rawValue) \(m.object.map { String(describing: type(of: $0)) } ?? "") \(n == UIResponder.keyboardWillHideNotification ? "\n      " + stack() : "")") } }
        swap(UIView.self, #selector(UIView.endEditing(_:)), #selector(UIView.pv_end(_:))); swap(UITextField.self, #selector(UIResponder.resignFirstResponder), #selector(UITextField.pv_resign)); swap(UIApplication.self, #selector(UIApplication.sendEvent(_:)), #selector(UIApplication.pv_send(_:))); swap(UIResponder.self, #selector(UIResponder.reloadInputViews), #selector(UIResponder.pv_reload)) } }
extension UIView { @objc func pv_end(_ f: Bool) -> Bool { Pv.log("endEditing \(type(of: self))\n      " + Pv.stack()); return pv_end(f) } }
extension UITextField { @objc func pv_resign() -> Bool { Pv.log("resign\n      " + Pv.stack()); return pv_resign() } }
extension UIResponder { @objc func pv_reload() { Pv.log("reloadInputViews \(type(of: self))\n      " + Pv.stack()); pv_reload() } }
extension UIApplication { @objc func pv_send(_ e: UIEvent) { for t in e.allTouches ?? [] where t.phase != .stationary { Pv.log("touch \(t.phase.rawValue) \(t.location(in: nil)) \(t.view.map { String(describing: type(of: $0)).prefix(60).description } ?? "-") in \(t.window.map { String(describing: type(of: $0)) } ?? "-")") }; pv_send(e) } }

/// A form with nothing of Lullo's in it.
struct PlainForm: View { @State private var t = ""; @State private var u = ""; @State private var n = 0
    private var inner: some View { VStack(spacing: 40) { TextField("Amount", text: $t).textFieldStyle(.roundedBorder).keyboardType(.decimalPad).accessibilityLabel("Taken (ml)"); if Pv.has("note") { TextField("N", text: $u, axis: .vertical).lineLimit(2...8) }; Button("Save") { n += 1 }; Text("Pressed \(n)") }.padding(60) }
    var body: some View { if Pv.has("scroll") { ScrollView { inner } } else { inner } } }
struct Plain: View { let app: Lullo?; @State private var on = false
    var body: some View { Button("Open") { on = true }.sheet(isPresented: $on) { if Pv.has("entry"), let app, let w = app.watcher() { Dressed { Entry(w: w, o: Open("bottle")) { on = false } }.environment(app) } else { PlainForm() } } } }
