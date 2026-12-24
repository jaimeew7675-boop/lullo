import AVFoundation
import os
import LulloCore
import WebRTC

/// Turns any microphone rate into 48 kHz, which the cry detector and WebRTC both expect.
struct Resampler {
    private let step: Double; private var at = 0.0; private var last: Float = 0
    init(from rate: Double) { step = rate / Sound.rate }
    /// Writes into `out` and returns how many samples were written.
    mutating func run(_ x: UnsafePointer<Float>, _ n: Int, _ out: UnsafeMutablePointer<Float>, _ room: Int) -> Int {
        if step == 1 { let k = min(n, room); out.update(from: x, count: k); return k }
        var k = 0
        while at < Double(n) && k < room { let i = Int(at); let a = i == 0 ? last : x[i - 1]; out[k] = a + (x[i] - a) * Float(at - Double(i)); k += 1; at += step }
        at -= Double(n); if at < 0 { at = 0 }; if n > 0 { last = x[n - 1] }
        return k
    }
}

/// All of Lullo's sound on this device, in one audio engine: what WebRTC plays and records, the soothing sounds, and the chimes.
/// WebRTC gets it as its audio device, so the microphone is on only when Lullo says so: while Talk is held, or in the nursery.
final class Sound: NSObject, RTCAudioDevice {
    enum Use { case off, listen, talk, nursery }
    static let rate = 48000.0
    private var engine = AVAudioEngine(); private var loop = AVAudioPlayerNode(); private var bell = AVAudioPlayerNode()
    private let mono = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: Sound.rate, channels: 1, interleaved: false)!
    private(set) var use = Use.off
    /// The iPhone's own reason for stopping sound: a call, Siri, another app.
    private(set) var interrupted = false { didSet { if interrupted != oldValue { onInterruption?(interrupted) } } }
    var onInterruption: ((Bool) -> Void)?
    /// Microphone samples at 48 kHz, 50 ms at a time, on the audio thread.
    var onMic: ((UnsafeMutablePointer<Float>, Int) -> Void)?
    /// What the nursery hears of itself is not played back while this phone talks.
    var hushed = false
    private(set) var problem = ""
    // buffers used on the audio threads, made once
    private let pcm = UnsafeMutablePointer<Int16>.allocate(capacity: 16384); private let rec = UnsafeMutablePointer<Int16>.allocate(capacity: 16384); private let mic = UnsafeMutablePointer<Float>.allocate(capacity: 16384); private let chunk = UnsafeMutablePointer<Float>.allocate(capacity: 2400)
    private var filled = 0; private var resampler = Resampler(from: Sound.rate)

    override init() {
        super.init(); let c = NotificationCenter.default
        c.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            guard let self, let t = (n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init) else { return }
            if t == .began { self.interrupted = self.use != .off } else { self.restart() }
        }
        c.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main) { [weak self] _ in self?.restart() }
        c.addObserver(forName: .AVAudioEngineConfigurationChange, object: nil, queue: .main) { [weak self] n in if let self, n.object as? AVAudioEngine === self.engine, self.use != .off { self.restart() } }
    }

    /// Changes what the sound system is for. Does nothing when it is already so and running.
    @discardableResult func set(_ u: Use) -> Bool { if u == use && (u == .off || engine.isRunning) { return true }; use = u; return restart() }
    /// Starts again after a call, Siri or a lost route. Safe to call often.
    func check() { if use != .off && !engine.isRunning { restart() } }

    @discardableResult private func restart() -> Bool {
        engine.stop(); let s = AVAudioSession.sharedInstance()
        if let d = delegate { d.dispatchAsync { d.notifyAudioInputInterrupted(); d.notifyAudioOutputInterrupted() } } // the next samples may come on another thread
        guard use != .off else { looping = 0; try? s.setActive(false, options: .notifyOthersOnDeactivation); interrupted = false; problem = ""; return true }
        do {
            if use == .listen { try s.setCategory(.playback, mode: .default) } else { try s.setCategory(.playAndRecord, mode: .default, options: use == .talk ? [.defaultToSpeaker, .allowBluetoothHFP] : [.defaultToSpeaker]) }
            try s.setPreferredSampleRate(Sound.rate); try s.setPreferredIOBufferDuration(0.02); try s.setActive(true)
            try run { build(); engine.prepare(); try engine.start(); again() }; interrupted = false; problem = ""; return true
        } catch { failed(error); return false }
    }
    /// Runs something on the sound engine. Whatever goes wrong comes back as an error and never ends the app (see Guarded.h).
    private func run(_ f: () throws -> Void) throws {
        var e: Error?; let raised = LulloGuarded { do { try f() } catch let x { e = x } }; if let x = raised ?? e { throw x }
    }
    /// Sound isn't working. The engine is thrown away; `check()` builds a new one a second later, and the app says so meanwhile.
    private func failed(_ e: Error) {
        let x = e as NSError, was = problem; problem = "\(x.domain) \(x.code)"; if problem != was { Self.log.error("sound: \(self.problem, privacy: .public) \(x.localizedDescription, privacy: .public)") }
        looping += 1; engine = AVAudioEngine(); loop = AVAudioPlayerNode(); bell = AVAudioPlayerNode(); interrupted = true
    }
    private static let log = Logger(subsystem: "app.lullo.monitor", category: "sound")
    #if DEBUG
    /// Tests only: how many more times setting up the sound fails the way Apple's engine does.
    static var faults = 0
    #endif

    private func build() {
        engine = AVAudioEngine(); loop = AVAudioPlayerNode(); bell = AVAudioPlayerNode(); let mix = engine.mainMixerNode
        #if DEBUG
        if Self.faults > 0 { Self.faults -= 1; NSException(name: NSExceptionName("lullo.test"), reason: "required condition is false", userInfo: nil).raise() }
        #endif
        let source = AVAudioSourceNode(format: mono) { [weak self] silent, time, n, list in
            guard let self, let out = UnsafeMutableAudioBufferListPointer(list)[0].mData?.assumingMemoryBound(to: Float.self) else { return noErr }
            let k = Int(n); guard self.isPlaying, let d = self.delegate, k <= 16384 else { silent.pointee = true; out.update(repeating: 0, count: k); return noErr }
            var flags = AudioUnitRenderActionFlags(); var l = AudioBufferList(mNumberBuffers: 1, mBuffers: AudioBuffer(mNumberChannels: 1, mDataByteSize: n * 2, mData: self.pcm))
            let r = d.getPlayoutData(&flags, time, 0, n, &l); let gain: Float = r == noErr && !self.hushed ? 1 / 32768 : 0
            for i in 0..<k { out[i] = Float(self.pcm[i]) * gain }
            return noErr
        }
        for n in [source, loop, bell] as [AVAudioNode] { engine.attach(n); engine.connect(n, to: mix, format: mono) }
        guard use != .listen else { return }
        let input = engine.inputNode; let f = input.outputFormat(forBus: 0); guard f.sampleRate > 0, f.channelCount > 0 else { return }
        resampler = Resampler(from: f.sampleRate); filled = 0
        let sink = AVAudioSinkNode { [weak self] time, n, list in
            guard let self, let x = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: list))[0].mData?.assumingMemoryBound(to: Float.self) else { return noErr }
            self.heard(self.resampler.run(x, Int(n), self.mic, 16384), time); return noErr
        }
        engine.attach(sink); engine.connect(input, to: sink, format: f)
    }
    private func heard(_ n: Int, _ time: UnsafePointer<AudioTimeStamp>) {
        if isRecording, let d = delegate {
            for i in 0..<n { rec[i] = Int16(max(-1, min(1, mic[i])) * 32767) }
            var flags = AudioUnitRenderActionFlags(); var l = AudioBufferList(mNumberBuffers: 1, mBuffers: AudioBuffer(mNumberChannels: 1, mDataByteSize: UInt32(n * 2), mData: rec))
            _ = d.deliverRecordedData(&flags, time, 1, UInt32(n), &l, nil, nil)
        }
        guard let onMic else { return }
        for i in 0..<n { chunk[filled] = mic[i]; filled += 1; if filled == 2400 { onMic(chunk, 2400); filled = 0 } }
    }

    // ---- soothing sounds and chimes ----
    private var synth: Synth?; private var looping = 0
    /// Keeps playing a synth (the nursery's sounds) until `soothe(nil)`.
    func soothe(_ s: Synth?) { synth = s; if engine.isRunning { do { try run { again() } } catch { failed(error) } } }
    private func again() {
        looping += 1; loop.stop(); guard let synth, use != .off else { return }
        let me = looping; for _ in 0..<3 { feed(synth, me) }; loop.play()
    }
    private func feed(_ s: Synth, _ me: Int) {
        guard me == looping, engine.isRunning, let b = AVAudioPCMBuffer(pcmFormat: mono, frameCapacity: 4800) else { return }
        b.frameLength = 4800; Apple.shared.render(s: s, into: b.floatChannelData![0], n: 4800)
        do { try run { loop.scheduleBuffer(b, completionCallbackType: .dataConsumed) { [weak self] _ in DispatchQueue.main.async { self?.feed(s, me) } } } } catch { failed(error) }
    }
    /// An alarm chime, over whatever else is playing. Lullo's sound ignores the silent switch, like an alarm clock.
    func ring(_ a: Alarm) {
        if use == .off { set(.listen) } else { check() }
        guard let b = AVAudioPCMBuffer(pcmFormat: mono, frameCapacity: 120_000) else { return }
        let s = Synth(rate: 48000); s.chime(a: a); b.frameLength = 120_000; Apple.shared.render(s: s, into: b.floatChannelData![0], n: 120_000);
        // an alarm is worth a second try with a fresh engine
        for _ in 0..<2 { if engine.isRunning || restart() { do { try run { bell.scheduleBuffer(b, at: nil, options: .interrupts); bell.play() }; return } catch { failed(error) } } }
    }

    // ---- WebRTC's side: it only says whether it wants sound; the engine above decides what the hardware does ----
    private var delegate: RTCAudioDeviceDelegate?
    var deviceInputSampleRate: Double { Sound.rate }
    var inputIOBufferDuration: TimeInterval { 0.02 }
    var inputNumberOfChannels: Int { 1 }
    var inputLatency: TimeInterval { 0.01 }
    var deviceOutputSampleRate: Double { Sound.rate }
    var outputIOBufferDuration: TimeInterval { 0.02 }
    var outputNumberOfChannels: Int { 1 }
    var outputLatency: TimeInterval { 0.01 }
    private(set) var isInitialized = false; private(set) var isPlayoutInitialized = false; private(set) var isPlaying = false; private(set) var isRecordingInitialized = false; private(set) var isRecording = false
    func initialize(with delegate: RTCAudioDeviceDelegate) -> Bool { self.delegate = delegate; isInitialized = true; return true }
    func terminateDevice() -> Bool { isPlaying = false; isRecording = false; isInitialized = false; delegate = nil; return true }
    func initializePlayout() -> Bool { isPlayoutInitialized = true; return true }
    func startPlayout() -> Bool { isPlaying = true; return true }
    func stopPlayout() -> Bool { isPlaying = false; isPlayoutInitialized = false; return true }
    func initializeRecording() -> Bool { isRecordingInitialized = true; return true }
    func startRecording() -> Bool { isRecording = true; return true }
    func stopRecording() -> Bool { isRecording = false; isRecordingInitialized = false; return true }
}
