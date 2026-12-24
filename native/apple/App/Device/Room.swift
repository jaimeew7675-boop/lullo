import AVFoundation
import LulloCore
import UIKit
import WebRTC

/// This device as the nursery: its camera, microphone, speaker and battery, for the shared core.
final class NurseryDevice: AppleHost, NurseryHost, RTCVideoCapturerDelegate {
    let db: CareDb; weak var nursery: Nursery?
    private var source: RTCVideoSource?; private var camera: RTCVideoTrack?; private var capture: RTCCameraVideoCapturer?; private var voice: RTCAudioTrack?; private var pattern: Pattern?
    private let lock = NSLock(); private var _frameAt: Int64 = 0; private var _soundAt: Int64 = 0; private var lookAt: Int64 = 0
    private var frameAt: Int64 { get { lock.withLock { _frameAt } } set { lock.withLock { _frameAt = newValue } } }
    private var soundAt: Int64 { get { lock.withLock { _soundAt } } set { lock.withLock { _soundAt = newValue } } }
    private var cam = 0; private var wantCam = false; private var wantMic = false; private var retryAt: Int64 = 0; private var running = false; private var hearing: String?
    /// False while another app is on screen: iOS then stops the camera, and the phones are told the nursery isn't on screen.
    var visible = true
    /// The nursery's own preview.
    let preview: UIView; private let plainView = Picture(); private let live = RTCCameraPreviewView()
    /// A drawn room in place of a camera (the simulator has none).
    static var drawn: Bool { #if targetEnvironment(simulator)
        true
        #else
        false
        #endif
    }

    init(_ files: Files, _ engine: Engine, _ vault: Vault) { db = CareDatabase(files.folder, vault); preview = Self.drawn ? plainView.view : live; super.init(files, engine); if !Self.drawn { live.isAccessibilityElement = true; live.accessibilityLabel = "What this device’s camera sees" } }

    private var cameras: [AVCaptureDevice] { RTCCameraVideoCapturer.captureDevices().sorted { ($0.position == .back ? 0 : 1) < ($1.position == .back ? 0 : 1) } }
    func begin() {
        running = true; wantMic = AVCaptureDevice.authorizationStatus(for: .audio) == .authorized; wantCam = AVCaptureDevice.authorizationStatus(for: .video) == .authorized || Self.drawn; startCamera()
        engine.sound.onMic = { [weak self] p, n in guard let self else { return }; self.soundAt = self.now(); let x = Data(bytes: p, count: n * 4); DispatchQueue.main.async { self.hear(x, n) } }
        engine.sound.set(wantMic ? .nursery : .listen); engine.sound.soothe(nursery?.synth)
        UIDevice.current.isBatteryMonitoringEnabled = true
    }
    func end() { running = false; stopCamera(); engine.sound.onMic = nil; engine.sound.soothe(nil); engine.sound.set(.off); voice = nil }
    private func hear(_ x: Data, _ n: Int) { guard running, let nursery else { return }; var d = x; d.withUnsafeMutableBytes { nursery.onAudio(x: Apple.shared.floats(p: $0.baseAddress!.assumingMemoryBound(to: Float.self), n: Int32(n)), n: Int32(n)) } }
    #if DEBUG
    /// Test builds only: made-up room sound in place of the microphone.
    func pretend(_ x: [Float]) { wantMic = true; soundAt = now(); hear(x.withUnsafeBytes { Data($0) }, x.count) }
    #endif

    // ---- camera ----
    private func startCamera() {
        guard wantCam, camera == nil else { return }
        let s = engine.factory.videoSource(); source = s; camera = engine.factory.videoTrack(with: s, trackId: "camera"); frameAt = now()
        if Self.drawn { pattern = Pattern(self); return }
        let all = cameras; guard !all.isEmpty else { wantCam = false; source = nil; camera = nil; return }
        cam = min(max(0, Int(load(key: "n-cam") ?? "") ?? 0), all.count - 1); let c = RTCCameraVideoCapturer(delegate: self); capture = c; live.captureSession = c.captureSession; open(all[cam], c)
    }
    private func open(_ d: AVCaptureDevice, _ c: RTCCameraVideoCapturer) {
        let formats = RTCCameraVideoCapturer.supportedFormats(for: d); func off(_ f: AVCaptureDevice.Format) -> Int { let s = CMVideoFormatDescriptionGetDimensions(f.formatDescription); return abs(Int(s.width) - 1280) + abs(Int(s.height) - 720) }
        guard let f = formats.min(by: { off($0) < off($1) }) else { return }
        c.startCapture(with: d, format: f, fps: 30) { _ in if d.isLowLightBoostSupported, (try? d.lockForConfiguration()) != nil { d.automaticallyEnablesLowLightBoostWhenAvailable = true; d.unlockForConfiguration() } }
    }
    private func stopCamera() { pattern?.stop(); pattern = nil; capture?.stopCapture(); capture = nil; camera = nil; source = nil; frameAt = 0 }
    func capturer(_ c: RTCVideoCapturer, didCapture f: RTCVideoFrame) {
        source?.capturer(c, didCapture: f); let t = now(); frameAt = t; if Self.drawn { plainView.renderFrame(f) }
        // twice a second, a 48×27 brightness picture for movement; it stays in memory and is never kept
        if t - lookAt < 500 { return }; lookAt = t; let g = Self.small(f); DispatchQueue.main.async { if self.running { self.nursery?.onPicture(g: Apple.shared.bytes(d: g)) } }
    }
    static func small(_ f: RTCVideoFrame) -> Data {
        var g = Data(count: 48 * 27); let w = Int(f.buffer.width), h = Int(f.buffer.height)
        func fill(_ y: UnsafePointer<UInt8>, _ stride: Int) { g.withUnsafeMutableBytes { (o: UnsafeMutableRawBufferPointer) -> Void in for r in 0..<27 { for x in 0..<48 { let x0 = x * w / 48, x1 = max(x0 + 1, (x + 1) * w / 48), y0 = r * h / 27, y1 = max(y0 + 1, (r + 1) * h / 27); var s = 0, n = 0; for b in Swift.stride(from: y0, to: y1, by: 4) { for a in Swift.stride(from: x0, to: x1, by: 4) { s += Int(y[b * stride + a]); n += 1 } }; o[r * 48 + x] = UInt8(s / max(1, n)) } } } }
        if let b = (f.buffer as? RTCCVPixelBuffer)?.pixelBuffer, CVPixelBufferIsPlanar(b), CVPixelBufferGetWidth(b) == w, CVPixelBufferLockBaseAddress(b, .readOnly) == kCVReturnSuccess { if let p = CVPixelBufferGetBaseAddressOfPlane(b, 0) { fill(p.assumingMemoryBound(to: UInt8.self), CVPixelBufferGetBytesPerRowOfPlane(b, 0)) }; CVPixelBufferUnlockBaseAddress(b, .readOnly) }
        else { let i = f.buffer.toI420(); fill(i.dataY, Int(i.strideY)) }
        return g
    }
    func flip() { let all = cameras; guard all.count > 1, let c = capture else { return }; cam = (cam + 1) % all.count; save(key: "n-cam", value: "\(cam)"); let d = all[cam]; c.stopCapture { DispatchQueue.main.async { if self.running { self.open(d, c); self.nursery?.mediaChanged() } } } }
    /// Another app or a call can take the camera; try to get it back every 10 seconds. The sound system is checked every second.
    func check() { engine.sound.check(); let t = now(); if running && visible && wantCam && t - frameAt > 8000 && t >= retryAt { retryAt = t + 10000; stopCamera(); startCamera(); nursery?.mediaChanged() } }

    func media() -> Media {
        let t = now(), d = UIDevice.current, on = d.batteryState != .unknown
        return Media(cam: !wantCam ? 0 : t - frameAt < 5000 ? 1 : 2, mic: !wantMic ? 0 : t - soundAt < 2000 ? 1 : 2, cams: Int32(Self.drawn ? 1 : cameras.count), visible: visible, battery: on ? Int32((d.batteryLevel * 100).rounded()) : -1, charging: !on || d.batteryState != .unplugged)
    }

    // ---- calls ----
    func send(pc: String, video: Bool, audio: Bool) {
        guard let c = conns[pc] else { return }; if voice == nil && wantMic { voice = engine.factory.audioTrack(with: engine.factory.audioSource(with: RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)), trackId: "room") }
        c.audio?.track = audio ? voice : nil; c.video?.track = video ? camera : nil
    }
    func limit(pc: String, bitrate: Int32, fps: Int32, scale: Int32) { guard let s = conns[pc]?.video else { return }; let p = s.parameters; guard let e = p.encodings.first else { return }; e.maxBitrateBps = bitrate > 0 ? NSNumber(value: bitrate) : nil; e.maxFramerate = fps > 0 ? NSNumber(value: fps) : nil; e.scaleResolutionDownBy = NSNumber(value: scale); s.parameters = p }
    func sendStats(pc: String, done: @escaping (SendStats?) -> Void) {
        guard let c = conns[pc] else { done(nil); return }
        c.pc.statistics { r in
            var loss: KotlinDouble?, rtt: KotlinInt?, room: KotlinDouble?, limited = "", frames: Int64 = -1
            for x in r.statistics.values { let v = x.values; func d(_ k: String) -> Double? { (v[k] as? NSNumber)?.doubleValue }
                if x.type == "remote-inbound-rtp", v["kind"] as? String == "video" { loss = d("fractionLost").map(KotlinDouble.init(double:)); rtt = d("roundTripTime").map { KotlinInt(int: Int32($0 * 1000)) } }
                if x.type == "outbound-rtp", v["kind"] as? String == "video" { limited = v["qualityLimitationReason"] as? String ?? ""; frames = d("framesSent").map { Int64($0) } ?? -1 }
                if x.type == "candidate-pair", (v["nominated"] as? NSNumber)?.boolValue == true { room = d("availableOutgoingBitrate").map(KotlinDouble.init(double:)) } }
            let o = SendStats(loss: loss, rttMs: rtt, available: room, limited: limited, frames: frames); DispatchQueue.main.async { done(o) }
        }
    }
    private func voices(_ on: Bool) { if let h = hearing { for t in conns[h]?.tracks ?? [] { t.isEnabled = on } } }
    func hear(pc: String?) { voices(false); hearing = pc; voices(true) }
    override func closing(_ pc: String) { if hearing == pc { hearing = nil } }
}

/// A drawn nursery at 15 frames a second, for the simulator and the tests. Never used on a real iPhone or iPad.
final class Pattern: RTCVideoCapturer {
    private var timer: DispatchSourceTimer?; private var n = 0
    init(_ d: RTCVideoCapturerDelegate) { super.init(delegate: d); let t = DispatchSource.makeTimerSource(queue: DispatchQueue(label: "lullo.pattern")); t.schedule(deadline: .now(), repeating: 1.0 / 15); t.setEventHandler { [weak self] in self?.step() }; t.resume(); timer = t }
    func stop() { timer?.cancel(); timer = nil }
    static func frame(_ n: Int, _ rotation: RTCVideoRotation = ._0) -> RTCVideoFrame {
        var made: CVPixelBuffer?; CVPixelBufferCreate(nil, 640, 360, kCVPixelFormatType_420YpCbCr8BiPlanarFullRange, [kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &made); let b = made!
        CVPixelBufferLockBaseAddress(b, []); let y = CVPixelBufferGetBaseAddressOfPlane(b, 0)!.assumingMemoryBound(to: UInt8.self), ys = CVPixelBufferGetBytesPerRowOfPlane(b, 0), c = CVPixelBufferGetBaseAddressOfPlane(b, 1)!.assumingMemoryBound(to: UInt8.self), cs = CVPixelBufferGetBytesPerRowOfPlane(b, 1); let sway = Int(6 * sin(Double(n) / 20))
        for r in 0..<360 { for x in 0..<640 { var v = 46 + r / 9; let crib = x > 130 && x < 510 && r > 150 && r < 300; if crib { v = (x - 130) % 38 < 7 || r < 160 || r > 290 ? 150 : 66 }; let dx = x - 540 - sway, dy = r - 80; if dx * dx + dy * dy < 1600 { v = 205 }; y[r * ys + x] = UInt8(v) } }
        for r in 0..<180 { for x in 0..<320 { c[r * cs + 2 * x] = 142; c[r * cs + 2 * x + 1] = 120 } }
        CVPixelBufferUnlockBaseAddress(b, []); return RTCVideoFrame(buffer: RTCCVPixelBuffer(pixelBuffer: b), rotation: rotation, timeStampNs: Int64(ProcessInfo.processInfo.systemUptime * 1e9))
    }
    private func step() { n += 1; delegate?.capturer(self, didCapture: Self.frame(n)) }
}
