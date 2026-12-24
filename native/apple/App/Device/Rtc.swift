import Foundation
import LulloCore
import WebRTC

/// The time; the tests move it by hand.
enum Clock { static var source: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }; static func now() -> Int64 { source() } }

/// A host that reports back to one session.
protocol Wired: AnyObject { var core: Endpoint? { get set } }

/// One WebRTC engine and one sound system for the app.
final class Engine {
    let sound = Sound(); let factory: RTCPeerConnectionFactory
    init() { RTCInitializeSSL(); factory = RTCPeerConnectionFactory(encoderFactory: RTCDefaultVideoEncoderFactory(), decoderFactory: RTCDefaultVideoDecoderFactory(), audioDevice: sound) }
}

/// The rest of the internet: signalling sockets and small requests. Nothing is cached, no cookies, no redirects.
final class Lines: NSObject, URLSessionWebSocketDelegate {
    static let shared = Lines()
    private lazy var session: URLSession = { let c = URLSessionConfiguration.ephemeral; c.httpCookieStorage = nil; c.urlCache = nil; c.httpShouldSetCookies = false; c.timeoutIntervalForRequest = 8; c.waitsForConnectivity = false; return URLSession(configuration: c, delegate: self, delegateQueue: .main) }()
    /// Sockets are quiet for hours, and iOS ends one that hears nothing for the request timeout. Pings find a dead one instead.
    private lazy var sockets: URLSession = { let c = URLSessionConfiguration.ephemeral; c.httpCookieStorage = nil; c.urlCache = nil; c.httpShouldSetCookies = false; c.timeoutIntervalForRequest = 7 * 86400; c.timeoutIntervalForResource = 7 * 86400; c.waitsForConnectivity = false; return URLSession(configuration: c, delegate: self, delegateQueue: .main) }()
    private func beat(_ t: URLSessionWebSocketTask, _ answered: Bool = true) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 20) { [weak self, weak t] in
            guard let self, let t, ends[t.taskIdentifier] != nil else { return }; if !answered { t.cancel(); end(t); return }
            var ok = false; t.sendPing { e in DispatchQueue.main.async { ok = e == nil } }
            DispatchQueue.main.asyncAfter(deadline: .now() + 8) { [weak self, weak t] in if let self, let t { self.beat(t, ok) } }
        }
    }
    private var ends: [Int: () -> Void] = [:]
    func http(_ method: String, _ url: String, _ headers: [String: String], _ body: String?, _ done: @escaping (Int, String?) -> Void) {
        guard let u = URL(string: url) else { DispatchQueue.main.async { done(0, nil) }; return }
        var r = URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData); r.httpMethod = method; for (k, v) in headers { r.setValue(v, forHTTPHeaderField: k) }; if method != "GET" { r.httpBody = Data((body ?? "").utf8) }
        session.dataTask(with: r) { d, x, _ in let c = (x as? HTTPURLResponse)?.statusCode ?? 0; done(c, c == 0 ? nil : d.flatMap { $0.count > 1_000_000 ? nil : String(data: $0, encoding: .utf8) }) }.resume()
    }
    func socket(_ url: String, _ origin: String?, _ text: @escaping (String) -> Void, _ gone: @escaping () -> Void) -> URLSessionWebSocketTask? {
        guard let u = URL(string: url), u.scheme == "wss" || u.scheme == "ws" else { return nil }
        var r = URLRequest(url: u); if let origin { r.setValue(origin, forHTTPHeaderField: "Origin") }
        let t = sockets.webSocketTask(with: r); t.maximumMessageSize = 200_000; ends[t.taskIdentifier] = gone; listen(t, text); t.resume(); beat(t); return t
    }
    private func listen(_ t: URLSessionWebSocketTask, _ text: @escaping (String) -> Void) { t.receive { [weak self, weak t] r in DispatchQueue.main.async { guard let self, let t else { return }; switch r { case .success(let m): if case .string(let s) = m { text(s) }; self.listen(t, text); case .failure: self.end(t) } } } }
    private func end(_ t: URLSessionTask) { ends.removeValue(forKey: t.taskIdentifier)?() }
    func drop(_ t: URLSessionWebSocketTask) { ends[t.taskIdentifier] = nil; t.cancel(with: .normalClosure, reason: nil) }
    func urlSession(_ s: URLSession, webSocketTask t: URLSessionWebSocketTask, didCloseWith c: URLSessionWebSocketTask.CloseCode, reason: Data?) { end(t) }
    func urlSession(_ s: URLSession, task t: URLSessionTask, didCompleteWithError e: Error?) { end(t) }
    func urlSession(_ s: URLSession, task t: URLSessionTask, willPerformHTTPRedirection r: HTTPURLResponse, newRequest q: URLRequest, completionHandler h: @escaping (URLRequest?) -> Void) { h(nil) }
}

/// One WebRTC connection and what hangs on it. Its callbacks arrive on WebRTC's own thread and are passed on to the main one.
final class Conn: NSObject, RTCPeerConnectionDelegate, RTCDataChannelDelegate {
    let id: String; let kind: RtcKind; var pc: RTCPeerConnection!; weak var host: AppleHost?
    var channel: RTCDataChannel?; var audio: RTCRtpSender?; var video: RTCRtpSender?; var remote = false; var early: [RTCIceCandidate] = []; var tracks: [RTCMediaStreamTrack] = []
    init(_ id: String, _ kind: RtcKind, _ host: AppleHost) { self.id = id; self.kind = kind; self.host = host }
    func ui(_ f: @escaping (AppleHost) -> Void) { DispatchQueue.main.async { if let h = self.host, h.conns[self.id] === self { f(h) } } }
    func gone() { ui { $0.core?.onRtcClosed(pc: self.id) } }
    func peerConnection(_ p: RTCPeerConnection, didGenerate c: RTCIceCandidate) { ui { $0.core?.onLocalCandidate(pc: self.id, candidate: c.sdp, mid: c.sdpMid, line: c.sdpMLineIndex) } }
    func peerConnection(_ p: RTCPeerConnection, didChange s: RTCPeerConnectionState) { if s == .failed || s == .closed { gone() } }
    func peerConnection(_ p: RTCPeerConnection, didOpen d: RTCDataChannel) { d.delegate = self; ui { _ in self.channel = d }; dataChannelDidChangeState(d) }
    // off until the core has checked who sent it (F25)
    func peerConnection(_ p: RTCPeerConnection, didStartReceivingOn t: RTCRtpTransceiver) { guard let x = t.receiver.track else { return }; x.isEnabled = false; ui { _ in self.tracks.append(x) } }
    func peerConnection(_ p: RTCPeerConnection, didChange s: RTCSignalingState) {}
    func peerConnection(_ p: RTCPeerConnection, didAdd s: RTCMediaStream) {}
    func peerConnection(_ p: RTCPeerConnection, didRemove s: RTCMediaStream) {}
    func peerConnectionShouldNegotiate(_ p: RTCPeerConnection) {}
    func peerConnection(_ p: RTCPeerConnection, didChange s: RTCIceConnectionState) {}
    func peerConnection(_ p: RTCPeerConnection, didChange s: RTCIceGatheringState) {}
    func peerConnection(_ p: RTCPeerConnection, didRemove c: [RTCIceCandidate]) {}
    private var opened = false
    func dataChannelDidChangeState(_ d: RTCDataChannel) { let s = d.readyState; if s == .open { ui { h in if !self.opened { self.opened = true; h.core?.onDataOpen(pc: self.id) } } } else if s == .closed { gone() } }
    func dataChannel(_ d: RTCDataChannel, didReceiveMessageWith b: RTCDataBuffer) { let x = b.data; ui { $0.core?.onData(pc: self.id, data: Apple.shared.bytes(d: x)) } }
}

/// Carries out what the shared core decides, on an iPhone or iPad. Everything here runs on the main thread.
class AppleHost: NSObject, Host, Wired {
    weak var core: Endpoint?
    let files: Files; let engine: Engine; var conns: [String: Conn] = [:]; private var sockets: [Int32: URLSessionWebSocketTask] = [:]
    init(_ files: Files, _ engine: Engine) { self.files = files; self.engine = engine }

    func now() -> Int64 { Clock.now() }
    func random(n: Int32) -> KotlinByteArray { var g = SystemRandomNumberGenerator(); return Apple.shared.bytes(d: Data((0..<n).map { _ in UInt8.random(in: 0...255, using: &g) })) }
    func zone(t: Int64) -> Int64 { Int64(TimeZone.current.secondsFromGMT(for: Date(timeIntervalSince1970: Double(t) / 1000))) * 1000 }
    func load(key: String) -> String? { files.load(key) }
    func save(key: String, value: String?) { files.save(key, value) }

    #if DEBUG
    /// Test builds only: a switchboard in memory in place of the signalling server.
    static var local: Switchboard?; private var lines: [Int32: Switchboard.Line] = [:]
    #endif
    func wsOpen(id: Int32, url: String, origin: String?) {
        #if DEBUG
        if let l = Self.local { lines[id] = l.open(url, { [weak self] s in if self?.lines[id] != nil { self?.core?.onWsText(id: id, text: s) } }, { [weak self] in if self?.lines.removeValue(forKey: id) != nil { self?.core?.onWsClosed(id: id) } }); return }
        #endif
        let t = Lines.shared.socket(url, origin, { [weak self] s in if self?.sockets[id] != nil { self?.core?.onWsText(id: id, text: s) } }, { [weak self] in if self?.sockets.removeValue(forKey: id) != nil { self?.core?.onWsClosed(id: id) } })
        if let t { sockets[id] = t } else { DispatchQueue.main.async { self.core?.onWsClosed(id: id) } }
    }
    func wsSend(id: Int32, text: String) {
        #if DEBUG
        if let l = lines[id] { l.send(text); return }
        #endif
        sockets[id]?.send(.string(text)) { _ in }
    }
    func wsClose(id: Int32) {
        #if DEBUG
        lines.removeValue(forKey: id)?.drop()
        #endif
        sockets.removeValue(forKey: id).map(Lines.shared.drop)
    }
    func http(method: String, url: String, headers: [String: String], body: String?, done: @escaping (KotlinInt, String?) -> Void) { Lines.shared.http(method, url, headers, body) { done(KotlinInt(int: Int32($0)), $1) } }

    private var plain: RTCMediaConstraints { RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil) }
    func rtcOpen(pc: String, kind: RtcKind, label: String, ice: [IceServer]) {
        let cfg = RTCConfiguration(); cfg.sdpSemantics = .unifiedPlan; cfg.continualGatheringPolicy = .gatherContinually; cfg.iceServers = ice.map { RTCIceServer(urlStrings: $0.urls, username: $0.username, credential: $0.credential) }
        #if DEBUG
        if Self.local != nil { cfg.iceServers = [] }
        #endif
        let c = Conn(pc, kind, self); guard let p = engine.factory.peerConnection(with: cfg, constraints: plain, delegate: c) else { DispatchQueue.main.async { self.core?.onRtcClosed(pc: pc) }; return }
        c.pc = p; conns[pc] = c
        if kind == .data { let i = RTCDataChannelConfiguration(); i.isOrdered = true; if let d = p.dataChannel(forLabel: label, configuration: i) { c.channel = d; d.delegate = c } }
        func line(_ t: RTCRtpMediaType, _ stream: String) -> RTCRtpSender? { let i = RTCRtpTransceiverInit(); i.direction = .sendOnly; i.streamIds = [stream]; return p.addTransceiver(of: t, init: i)?.sender }
        if kind == .talk { c.audio = line(.audio, "talk") }
        if kind == .send { c.audio = line(.audio, "nursery"); c.video = line(.video, "nursery") }
        if kind == .data || kind == .talk || kind == .send { p.offer(for: plain) { [weak self] d, _ in self?.described(c, d) } }
    }
    private func described(_ c: Conn, _ d: RTCSessionDescription?) {
        guard let d else { c.gone(); return }
        c.pc.setLocalDescription(d) { e in if e != nil { c.gone() } else { c.ui { $0.core?.onLocalDescription(pc: c.id, type: d.type == .offer ? "offer" : "answer", sdp: d.sdp) } } }
    }
    func rtcRemote(pc: String, type: String, sdp: String) {
        guard let c = conns[pc] else { return }
        c.pc.setRemoteDescription(RTCSessionDescription(type: type == "offer" ? .offer : .answer, sdp: sdp)) { e in
            if e != nil { c.gone(); return }
            c.ui { h in c.remote = true; for x in c.early { c.pc.add(x) { _ in } }; c.early = []; if type == "offer" { c.pc.answer(for: h.plain) { [weak h] d, _ in h?.described(c, d) } } }
        }
    }
    func rtcCandidate(pc: String, candidate: String, mid: String?, line: Int32) { guard let c = conns[pc] else { return }; let x = RTCIceCandidate(sdp: candidate, sdpMLineIndex: line, sdpMid: mid); if c.remote { c.pc.add(x) { _ in } } else if c.early.count < 100 { c.early.append(x) } }
    func rtcSend(pc: String, data: KotlinByteArray) { if let d = conns[pc]?.channel, d.readyState == .open { d.sendData(RTCDataBuffer(data: Apple.shared.data(b: data), isBinary: true)) } }
    func rtcClose(pc: String) { guard let c = conns.removeValue(forKey: pc) else { return }; if playing == pc { show(nil, c) }; closing(pc); c.host = nil; c.channel?.delegate = nil; c.pc.delegate = nil; c.pc.close() }
    func closing(_ pc: String) {}

    func rtcStats(pc: String, done: @escaping (RtcStats?) -> Void) {
        guard let c = conns[pc] else { done(nil); return }
        c.pc.statistics { r in
            var frames: Int64 = -1, audio: Int64 = -1, lost: Int64 = 0, got: Int64 = 0, bytes: Int64 = 0, w: Int64 = 0, h: Int64 = 0, rtt: Int32 = -1, relay = false, path = false; let all = r.statistics
            for x in all.values { let v = x.values; func n(_ k: String) -> Int64 { (v[k] as? NSNumber)?.int64Value ?? 0 }
                if x.type == "inbound-rtp" { lost += n("packetsLost"); got += n("packetsReceived"); bytes += n("bytesReceived"); if v["kind"] as? String == "video" { frames = n("framesDecoded"); w = n("frameWidth"); h = n("frameHeight") } else { audio = n("packetsReceived") } }
                if x.type == "candidate-pair", (v["nominated"] as? NSNumber)?.boolValue == true, v["state"] as? String == "succeeded" { path = true; if let t = v["currentRoundTripTime"] as? NSNumber { rtt = Int32(t.doubleValue * 1000) }; relay = ["localCandidateId", "remoteCandidateId"].contains { (v[$0] as? String).flatMap { all[$0]?.values["candidateType"] as? String } == "relay" } } }
            let o = RtcStats(framesDecoded: frames, audioPackets: audio, lost: lost, received: got, bytes: bytes, rttMs: rtt, relayed: relay, width: Int32(w), height: Int32(h), hasPath: path); DispatchQueue.main.async { done(o) }
        }
    }

    // ---- the caregiver side: showing the nursery, and talking to it ----
    /// The live picture. Frames reach it only from the verified connection.
    let screen = Picture()
    var listening = true { didSet { if let p = playing { for t in conns[p]?.tracks ?? [] where t is RTCAudioTrack { t.isEnabled = listening } } } }
    private(set) var playing: String?
    private func show(_ to: Conn?, _ from: Conn?) {
        for t in from?.tracks ?? [] { if let v = t as? RTCVideoTrack { v.remove(screen) }; t.isEnabled = false }
        playing = to?.id; for t in to?.tracks ?? [] { if let v = t as? RTCVideoTrack { v.isEnabled = true; v.add(screen) } else { t.isEnabled = listening } }; if to == nil { screen.clear() }
    }
    func play(pc: String?) { if pc != playing { show(pc.flatMap { conns[$0] }, playing.flatMap { conns[$0] }) } }
    /// The microphone is opened only while Talk is held, and only on the verified talk line.
    func talk(pc: String, on: Bool) {
        guard let s = conns[pc]?.audio else { if !on { quiet() }; return }
        if on { engine.sound.hushed = true; if engine.sound.use != .nursery { engine.sound.set(.talk) }; s.track = engine.factory.audioTrack(with: engine.factory.audioSource(with: plain), trackId: "talk") }
        else { s.track = nil; quiet() }
    }
    private func quiet() { engine.sound.hushed = false; if engine.sound.use == .talk { engine.sound.set(.listen) } }
}
