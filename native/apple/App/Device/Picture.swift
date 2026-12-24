import AVFoundation
import AVKit
import UIKit
import WebRTC

/// The picture's own adjustments; they change only what this phone shows.
struct Look3: Equatable { var bright = 100, contrast = 100, lift = 100; var plain: Bool { bright == 100 && contrast == 100 && lift == 100 } }

/// Shows WebRTC's frames on one system video layer, which is also what Picture in Picture floats over other apps.
final class Picture: NSObject, RTCVideoRenderer, AVPictureInPictureControllerDelegate, AVPictureInPictureSampleBufferPlaybackDelegate {
    let view = UIView(); let layer = AVSampleBufferDisplayLayer()
    /// Width over height of the last frame.
    var onRatio: ((CGFloat) -> Void)?; private(set) var ratio: CGFloat = 16 / 9
    var look = Look3() { didSet { if look != oldValue { let l = look; work.async { self.table(l) } } } }
    /// A red edge while the nursery hears crying, so the floating picture says so too.
    var edge = false { didSet { let e = edge; if e != oldValue { work.async { self.red = e } } } }
    private(set) var shown: Int64 = 0
    private let work = DispatchQueue(label: "lullo.picture", qos: .userInteractive); private var busy = false; private let gate = NSLock()
    private var red = false; private var luma: [UInt8]?; private var chroma: [UInt8]?; private var pool: CVPixelBufferPool?; private var size = (0, 0); private var last: CVPixelBuffer?
    private var pip: AVPictureInPictureController?

    override init() { super.init(); layer.videoGravity = .resizeAspect; view.layer.addSublayer(layer); view.backgroundColor = .black; view.isAccessibilityElement = true; view.accessibilityLabel = "Nursery picture"; view.accessibilityTraits = .image }
    func setSize(_ size: CGSize) {}
    func renderFrame(_ frame: RTCVideoFrame?) {
        guard let frame else { return }
        gate.lock(); let skip = busy; if !skip { busy = true }; gate.unlock(); if skip { return } // never let pictures pile up
        work.async { [self] in if let b = Self.ready(frame, luma == nil && !red) ?? convert(frame) { last = b; show(b) }; gate.lock(); busy = false; gate.unlock() }
    }
    /// A hardware-decoded frame that needs no change goes to the screen as it is.
    private static func ready(_ f: RTCVideoFrame, _ plain: Bool) -> CVPixelBuffer? { guard plain, f.rotation == ._0, let b = f.buffer as? RTCCVPixelBuffer, !b.requiresCropping() else { return nil }; return b.pixelBuffer }
    private func show(_ b: CVPixelBuffer) {
        var format: CMVideoFormatDescription?; CMVideoFormatDescriptionCreateForImageBuffer(allocator: nil, imageBuffer: b, formatDescriptionOut: &format); guard let format else { return }
        var time = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()), decodeTimeStamp: .invalid); var out: CMSampleBuffer?
        CMSampleBufferCreateReadyWithImageBuffer(allocator: nil, imageBuffer: b, formatDescription: format, sampleTiming: &time, sampleBufferOut: &out); guard let out else { return }
        if let a = CMSampleBufferGetSampleAttachmentsArray(out, createIfNecessary: true) { CFDictionarySetValue(unsafeBitCast(CFArrayGetValueAtIndex(a, 0), to: CFMutableDictionary.self), Unmanaged.passUnretained(kCMSampleAttachmentKey_DisplayImmediately).toOpaque(), Unmanaged.passUnretained(kCFBooleanTrue).toOpaque()) }
        let r = CGFloat(CVPixelBufferGetWidth(b)) / CGFloat(max(1, CVPixelBufferGetHeight(b)))
        DispatchQueue.main.async { [self] in if layer.status == .failed { layer.flush() }; layer.enqueue(out); shown += 1; if abs(r - ratio) > 0.01 { ratio = r; onRatio?(r) } }
    }
    private func table(_ l: Look3) {
        if l.plain { luma = nil; chroma = nil; return }
        let b = Double(l.bright) / 100, c = Double(l.contrast) / 100, g = 100 / Double(l.lift)
        luma = (0..<256).map { i in let x = pow(max(0, (Double(i) - 16) / 219), g) * b; return UInt8(max(16, min(235, (((x - 0.5) * c + 0.5) * 219 + 16).rounded()))) }
        chroma = (0..<256).map { UInt8(max(16, min(240, ((Double($0) - 128) * b * c + 128).rounded()))) }
    }
    /// Any other frame is copied once into a video buffer, turned upright, with the adjustments applied. Tested in PictureTests.
    func convert(_ f: RTCVideoFrame) -> CVPixelBuffer? {
        let i = f.buffer.toI420(); let sw = Int(i.width), sh = Int(i.height); let turn = f.rotation == ._90 || f.rotation == ._270; let w = (turn ? sh : sw) & ~1, h = (turn ? sw : sh) & ~1; guard w > 1, h > 1 else { return nil }
        if size != (w, h) || pool == nil { size = (w, h); pool = nil; CVPixelBufferPoolCreate(nil, nil, [kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange, kCVPixelBufferWidthKey: w, kCVPixelBufferHeightKey: h, kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &pool) }
        var made: CVPixelBuffer?; guard let pool, CVPixelBufferPoolCreatePixelBuffer(nil, pool, &made) == kCVReturnSuccess, let out = made else { return nil }
        CVPixelBufferLockBaseAddress(out, []); defer { CVPixelBufferUnlockBaseAddress(out, []) }
        guard let y = CVPixelBufferGetBaseAddressOfPlane(out, 0)?.assumingMemoryBound(to: UInt8.self), let uv = CVPixelBufferGetBaseAddressOfPlane(out, 1)?.assumingMemoryBound(to: UInt8.self) else { return nil }
        let ys = CVPixelBufferGetBytesPerRowOfPlane(out, 0), uvs = CVPixelBufferGetBytesPerRowOfPlane(out, 1)
        // where the picture's first pixel is in the source, and how far to move for each step right and down
        func walk(_ stride: Int, _ cw: Int, _ ch: Int) -> (Int, Int, Int) { switch f.rotation { case ._90: return ((ch - 1) * stride, -stride, 1); case ._180: return ((ch - 1) * stride + cw - 1, -1, -stride); case ._270: return (cw - 1, stride, -1); default: return (0, 1, stride) } }
        let a = walk(Int(i.strideY), sw, sh), u = walk(Int(i.strideU), Int(i.chromaWidth), Int(i.chromaHeight)), v = walk(Int(i.strideV), Int(i.chromaWidth), Int(i.chromaHeight)); let same: [UInt8] = Array(0...255)
        (luma ?? same).withUnsafeBufferPointer { t in for r in 0..<h { var p = a.0 + r * a.2; let o = y + r * ys; if luma == nil && a.1 == 1 { memcpy(o, i.dataY + p, w) } else { for x in 0..<w { o[x] = t[Int(i.dataY[p])]; p += a.1 } } } }
        (chroma ?? same).withUnsafeBufferPointer { t in for r in 0..<(h / 2) { var p = u.0 + r * u.2, q = v.0 + r * v.2; let o = uv + r * uvs; for x in 0..<(w / 2) { o[2 * x] = t[Int(i.dataU[p])]; o[2 * x + 1] = t[Int(i.dataV[q])]; p += u.1; q += v.1 } } }
        if red { let e = max(8, h / 40) & ~1; for r in 0..<h { let o = y + r * ys; if r < e || r >= h - e { memset(o, 110, w) } else { memset(o, 110, e); memset(o + w - e, 110, e) } }
            for r in 0..<(h / 2) { let o = uv + r * uvs; for x in 0..<(w / 2) where r < e / 2 || r >= (h - e) / 2 || x < e / 2 || x >= (w - e) / 2 { o[2 * x] = 100; o[2 * x + 1] = 212 } } }
        return out
    }
    /// Nothing to show: the last picture must not look live.
    func clear() { work.async { [self] in last = nil; DispatchQueue.main.async { self.layer.flushAndRemoveImage() } } }
    /// Words in place of the picture, for the floating window, which shows nothing else.
    func say(_ text: String) {
        guard pip?.isPictureInPictureActive == true else { return }
        var made: CVPixelBuffer?; CVPixelBufferCreate(nil, 640, 360, kCVPixelFormatType_32BGRA, [kCVPixelBufferIOSurfacePropertiesKey: [:], kCVPixelBufferCGBitmapContextCompatibilityKey: true] as CFDictionary, &made); guard let b = made else { return }
        CVPixelBufferLockBaseAddress(b, []); let c = CGContext(data: CVPixelBufferGetBaseAddress(b), width: 640, height: 360, bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(b), space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
        if let c { c.translateBy(x: 0, y: 360); c.scaleBy(x: 1, y: -1); UIGraphicsPushContext(c); UIColor(red: 0.16, green: 0.04, blue: 0.06, alpha: 1).setFill(); UIRectFill(CGRect(x: 0, y: 0, width: 640, height: 360)); let p = NSMutableParagraphStyle(); p.alignment = .center; (text as NSString).draw(in: CGRect(x: 40, y: 110, width: 560, height: 200), withAttributes: [.font: UIFont.systemFont(ofSize: 46, weight: .bold), .foregroundColor: UIColor(red: 1, green: 0.5, blue: 0.55, alpha: 1), .paragraphStyle: p]); UIGraphicsPopContext() }
        CVPixelBufferUnlockBaseAddress(b, []); show(b)
    }
    func photo() -> UIImage? { work.sync { last.map { CIImage(cvPixelBuffer: $0) } }.flatMap { CIContext().createCGImage($0, from: $0.extent) }.map { UIImage(cgImage: $0) } }

    // ---- Picture in Picture ----
    static var canFloat: Bool { AVPictureInPictureController.isPictureInPictureSupported() }
    var floating: Bool { pip?.isPictureInPictureActive == true }
    /// Prepares the floating window, so leaving Lullo while the picture is on screen can float it by itself.
    func prepare(automatic: Bool) {
        guard Self.canFloat else { return }
        if pip == nil { pip = AVPictureInPictureController(contentSource: .init(sampleBufferDisplayLayer: layer, playbackDelegate: self)); pip?.requiresLinearPlayback = true; pip?.delegate = self }
        pip?.canStartPictureInPictureAutomaticallyFromInline = automatic
    }
    @discardableResult func float() -> Bool { prepare(automatic: true); guard let pip, pip.isPictureInPicturePossible else { return false }; pip.startPictureInPicture(); return true }
    func land() { pip?.stopPictureInPicture(); pip = nil }
    func pictureInPictureController(_ c: AVPictureInPictureController, setPlaying p: Bool) {}
    func pictureInPictureControllerTimeRangeForPlayback(_ c: AVPictureInPictureController) -> CMTimeRange { CMTimeRange(start: .negativeInfinity, duration: .positiveInfinity) }
    func pictureInPictureControllerIsPlaybackPaused(_ c: AVPictureInPictureController) -> Bool { false }
    func pictureInPictureController(_ c: AVPictureInPictureController, didTransitionToRenderSize s: CMVideoDimensions) {}
    func pictureInPictureController(_ c: AVPictureInPictureController, skipByInterval i: CMTime, completion done: @escaping () -> Void) { done() }
    func pictureInPictureController(_ c: AVPictureInPictureController, restoreUserInterfaceForPictureInPictureStopWithCompletionHandler done: @escaping (Bool) -> Void) { done(true) }
}
