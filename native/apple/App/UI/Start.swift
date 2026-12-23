import AVFoundation
import CoreImage.CIFilterBuiltins
import LulloCore
import SwiftUI

struct Root: View { let app: Lullo?
    var body: some View { Themed(prefs: app?.prefs) { if let app { Main().environment(app) } else { Locked() } } } }
private struct Main: View { @Environment(Lullo.self) private var app
    var body: some View { let w = app.watcher()
        if let i = app.invite { Invited(i: i) } else if let n = app.nursery, let s = app.room { NurseryScreens(n: n, s: s) } else if let w, w.watching, w.client.pairedRoom == nil { Joining(w: w) }
        else if app.grid && app.watchers.filter({ $0.watching }).count > 1 { Cameras() } else if let w, w.watching { Caregiver(w: w).id(w.slot) } else { Start() } } }
private struct Locked: View { @State private var ask: Ask?
    var body: some View { Page { Title("Lullo can’t open its storage"); Txt("This device’s secure storage didn’t answer. Nothing has been deleted. Restart the device, then try again."); Btn("Try again", main: true) { LulloApp.open() }; Txt("If it never opens again, for example after the device was reset, you can start over.", mute: true, small: true)
        Btn("Delete everything and start over", danger: true) { ask = Ask(title: "Delete all Lullo data on this device?", text: "Pairings, keys and any care diary kept here are deleted. This can’t be undone.", yes: "Delete") { Phone.eraseAll(); LulloApp.open() } } }.asking($ask) } }

/// A plain scrolling page, no wider than is comfortable to read.
struct Page<C: View>: View { var back: (() -> Void)?; let content: C; @Environment(\.roles) private var r
    init(back: (() -> Void)? = nil, @ViewBuilder content: () -> C) { self.back = back; self.content = content() }
    var body: some View { ScrollView { VStack(alignment: .leading, spacing: 16) { if let back { Btn("Back", icon: "back", go: back) }; content }.frame(maxWidth: 640, alignment: .leading).padding(18).frame(maxWidth: .infinity) }.background(r.bg.ignoresSafeArea()).scrollDismissesKeyboard(.interactively) } }

private struct Start: View { @Environment(Lullo.self) private var app; @Environment(\.roles) private var r; @State private var at = ""
    private func watch() { if app.alerts.allowed == nil && !app.prefs.asked.contains("note") { app.prefs.set("asked", app.prefs.asked + ["note"]); app.alerts.ask { app.watch() } } else { app.watch() } }
    var body: some View {
        if at == "join" { Join { at = "" } } else if at == "nursery" { NurseryIntro { at = "" } } else {
            Page {
                HStack(spacing: 12) { Ic("moon", r.glowT, size: 36); Title("Lullo") }
                Txt("One device stays in the nursery. You watch and listen from this one. Video and sound go straight between them; nothing is recorded.")
                let paired = app.watchers.filter { $0.client.pairedRoom != nil }
                if !paired.isEmpty { Panel("Watch the nursery") { Txt(paired.map { app.prefs.camera($0.slot) }.joined(separator: ", "), mute: true); Btn("Start watching", icon: "video", wide: true, main: true) { watch() }; if app.free != nil { Btn("Add another nursery", icon: "plus", wide: true) { at = "join" } } } }
                else { Panel("Watch from this device") { Txt("Join with an invitation from the nursery device.", mute: true); Btn("Join a nursery", icon: "phone", wide: true, main: true) { at = "join" } } }
                Panel("Use this device in the nursery") { Txt("Its camera and microphone become the monitor. A spare iPhone or iPad on a charger works well.", mute: true); Btn("Make this the nursery", icon: "tablet", wide: true) { at = "nursery" } }
                Safety(); Txt("Always follow safe sleep advice, and never rely on Lullo alone.", mute: true, small: true)
            } } } }

private struct Join: View { let back: () -> Void; @Environment(Lullo.self) private var app; @State private var room = ""; @State private var code = ""; @State private var err = ""
    var body: some View { Page(back: back) {
        Title("Join a nursery"); Txt("On the nursery device, choose “New invite”. Invitations work once and last 10 minutes.", mute: true)
        Panel("Scan the code") { Scanner { app.invite = $0 } }
        Panel("Or type it in") { Field("Room code (12 letters and numbers)", room) { room = $0.uppercased() }; Field("Invite code (10 letters and numbers)", code) { code = $0.uppercased() }; if !err.isEmpty { Banner(err, alarm: false) }
            Btn("Join", wide: true, main: true) { if let i = Invite.companion.typed(room: room, code: code) { app.invite = i } else { err = "Check the codes: the room code has 12 characters and the invite code has 10." } } } } } }

/// An invitation always asks first, so a link someone sends can't quietly connect this phone.
private struct Invited: View { let i: Invite; @Environment(Lullo.self) private var app; @State private var name = ""
    private func go(_ s: Int) { app.prefs.set("name", name.trimmingCharacters(in: .whitespaces)); app.join(i, s) }
    var body: some View { let close = { app.invite = nil }
        if app.nursery != nil { Page(back: close) { Title("This device is the nursery"); Txt("Turn off the nursery first if you want to watch from this device instead.") } }
        else { Page(back: close) {
            Title("Join this nursery?"); Txt("Only continue if you got this invitation from your own nursery device or family."); Txt("Room \(fours(i.room))", bold: true)
            Field("Name for this phone (the nursery shows it)", name) { name = String($0.prefix(24)) }
            if let s = app.watchers.first(where: { $0.client.pairedRoom == i.room }) { Btn("Join again", wide: true, main: true) { go(s.slot) } }
            else { if let f = app.free { Btn(app.watchers.contains { $0.client.pairedRoom != nil } ? "Add as another camera" : "Join", wide: true, main: true) { go(f) } }
                if let c = app.watcher(), c.client.pairedRoom != nil { Btn("Replace \(app.prefs.camera(c.slot))", wide: true) { let s = c.slot; app.forget(c); go(s) } } }
            Btn("Cancel", wide: true, go: close) }.onAppear { name = app.prefs.name } } } }

private struct Joining: View { let w: Watcher; @Environment(Lullo.self) private var app; @Environment(\.roles) private var r
    var body: some View { let s = w.state!, step = s.link == Link.connecting ? 0 : s.link == Link.authenticating ? 1 : s.link == Link.waiting ? 2 : s.link == Link.connected ? 3 : -1; let cancel = { app.forget(w) }
        Page(back: cancel) {
            Title(step < 0 ? "That didn’t work" : "Joining the nursery"); Txt(s.message).onChange(of: s.message) { _, m in tell(m) }
            if step >= 0 { Panel { ForEach(Array(["Reaching the nursery", "Checking both devices", "Waiting for someone to tap Accept on the nursery"].enumerated()), id: \.0) { i, t in HStack(spacing: 12) { Ic(step > i ? "check" : "clock", step > i ? r.deepT : step == i ? r.glowT : r.mute, label: step > i ? "Done" : step == i ? "Now" : "Next"); Txt(t, bold: step == i) } } } }
            if step == 2 { Panel("This phone’s number") { Code(shortId(w.client.me)); Txt("The nursery shows the same number. Accept only if they match.", mute: true) } }
            Btn(step < 0 ? "Back" : "Cancel", wide: true, go: cancel) } } }

/// Reads the nursery's QR code with this phone's camera. The pictures never leave the camera system.
private struct Scanner: View { let got: (Invite) -> Void; @State private var ok = AVCaptureDevice.authorizationStatus(for: .video) == .authorized; @State private var wrong = false; @State private var asked = false
    var body: some View {
        if AVCaptureDevice.default(for: .video) == nil { Txt("This device has no camera Lullo can use. Type the codes instead.", mute: true) }
        else if ok { ScanView { t in if let i = Invite.companion.parse(link: t) { got(i); return true }; wrong = true; return false }.aspectRatio(1, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 16)).accessibilityLabel("Camera view for scanning"); Txt(wrong ? "That code isn’t a Lullo invitation. Point the camera at the code on the nursery screen." : "Point the camera at the code on the nursery screen.", mute: true, small: true) }
        else { Txt("Lullo needs the camera to read the code. You can also type the codes below.", mute: true); Btn(asked ? "Open settings" : "Use the camera", icon: "qr", wide: true) { if asked { Permission.settings() } else { AVCaptureDevice.requestAccess(for: .video) { o in DispatchQueue.main.async { ok = o; asked = !o } } } } } } }
private struct ScanView: UIViewRepresentable { let read: (String) -> Bool
    final class Cam: UIView, AVCaptureMetadataOutputObjectsDelegate { let s = AVCaptureSession(); var read: ((String) -> Bool)?; private var done = false; override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        func begin() { guard let d = AVCaptureDevice.default(for: .video), let i = try? AVCaptureDeviceInput(device: d), s.canAddInput(i) else { return }; s.addInput(i); let o = AVCaptureMetadataOutput(); guard s.canAddOutput(o) else { return }; s.addOutput(o); o.setMetadataObjectsDelegate(self, queue: .main); o.metadataObjectTypes = [.qr]; let l = layer as! AVCaptureVideoPreviewLayer; l.session = s; l.videoGravity = .resizeAspectFill; DispatchQueue.global().async { self.s.startRunning() } }
        func metadataOutput(_ o: AVCaptureMetadataOutput, didOutput m: [AVMetadataObject], from c: AVCaptureConnection) { if !done, let t = (m.first as? AVMetadataMachineReadableCodeObject)?.stringValue { done = read?(t) == true } } }
    func makeUIView(context: Context) -> Cam { let c = Cam(); c.read = read; c.begin(); return c }
    func updateUIView(_ v: Cam, context: Context) { v.read = read }
    static func dismantleUIView(_ v: Cam, coordinator: ()) { DispatchQueue.global().async { v.s.stopRunning() } } }

/// An invitation: a QR code to scan, a link to send, or two codes to type.
struct InviteCard: View { let link, room, code, until: String
    var body: some View { VStack(spacing: 10) { if let q = Self.qr(link) { Image(uiImage: q).interpolation(.none).resizable().scaledToFit().frame(maxWidth: 240).padding(14).background(.white, in: RoundedRectangle(cornerRadius: 12)).accessibilityLabel("QR code of the invitation") }; Txt("Scan with the other phone. Works once, until \(until).", mute: true, small: true); Txt("Or type: room \(fours(room)), invite \(fours(code))", small: true); Btn("Send the link", icon: "share") { Share.text(link) }; Txt("Anyone with this invite can ask to join; you still have to accept.", mute: true, small: true) }.frame(maxWidth: .infinity).multilineTextAlignment(.center) }
    static func qr(_ s: String) -> UIImage? { let f = CIFilter.qrCodeGenerator(); f.message = Data(s.utf8); f.correctionLevel = "M"; return f.outputImage.flatMap { CIContext().createCGImage($0, from: $0.extent) }.map { UIImage(cgImage: $0) } } }
