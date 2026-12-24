import SwiftUI
import WatchConnectivity
import WatchKit

/// The same few facts the widget shows, sent by the iPhone.
struct Snapshot: Codable, Equatable { var on = false; var word = ""; var tone = ""; var at: Int64 = 0; var since: Int64 = 0; var feed: Int64 = 0; var name = "Nursery" }

/// Talks to Lullo on the iPhone. The watch never connects to the nursery itself.
@Observable final class Phone: NSObject, WCSessionDelegate {
    var s: Snapshot?; var say = ""; var near = false
    override init() { super.init(); #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-lulloDemo") { s = Snapshot(on: true, word: "Quiet", tone: "quiet", at: Int64(Date.now.timeIntervalSince1970 * 1000), feed: Int64(Date.now.timeIntervalSince1970 * 1000) - 5_400_000); near = true; return }
        #endif
        WCSession.default.delegate = self; WCSession.default.activate() }
    private func take(_ m: [String: Any]) { DispatchQueue.main.async { if let d = m["s"] as? Data { self.s = try? JSONDecoder().decode(Snapshot.self, from: d) } else if m.isEmpty { self.s = nil } } }
    func ask(_ what: String) { say = ""; WCSession.default.sendMessage(["do": what], replyHandler: { m in self.take(m); DispatchQueue.main.async { self.say = m["say"] as? String ?? ""; if what != "state" { WKInterfaceDevice.current().play(.click) } } }, errorHandler: { _ in DispatchQueue.main.async { self.say = "The iPhone didn’t answer." } }) }
    func session(_ x: WCSession, activationDidCompleteWith a: WCSessionActivationState, error: Error?) { take(x.receivedApplicationContext); sessionReachabilityDidChange(x) }
    func sessionReachabilityDidChange(_ x: WCSession) { let r = x.isReachable; DispatchQueue.main.async { self.near = r; if r { self.ask("state") } } }
    func session(_ x: WCSession, didReceiveApplicationContext c: [String: Any]) { take(c) }
    func session(_ x: WCSession, didReceiveMessage m: [String: Any]) { if m["alarm"] != nil { DispatchQueue.main.async { WKInterfaceDevice.current().play(.notification) } } }
}
struct Home: View { let p: Phone; @Environment(\.scenePhase) private var phase
    private func colour(_ t: String) -> Color { switch t { case "cry", "off": Color(red: 1, green: 0.5, blue: 0.55); case "fuss", "warn": Color(red: 1, green: 0.78, blue: 0.44); case "quiet": Color(red: 0.44, green: 0.86, blue: 0.74); default: Color(red: 0.66, green: 0.72, blue: 0.82) } }
    private func when(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }
    var body: some View { TimelineView(.periodic(from: .now, by: 30)) { t in ScrollView { VStack(alignment: .leading, spacing: 8) {
        if let s = p.s, s.on { let old = t.date.timeIntervalSince(when(s.at)) > 120
            Text(s.name).font(.custom("NunitoSansLullo-SemiBold", size: 13, relativeTo: .caption)).foregroundStyle(.secondary); Text(old ? "No recent news" : s.word).font(.custom("YoungSerif-Regular", size: 24, relativeTo: .title2)).foregroundStyle(old ? colour("warn") : colour(s.tone)).accessibilityAddTraits(.isHeader)
            Text("as of \(when(s.at), style: .time)").font(.footnote).foregroundStyle(.secondary); if s.feed > 0 { Text("Last feed \(when(s.feed), style: .relative) ago").font(.footnote) }
            Button("Play shush") { p.ask("shush") }.tint(Color(red: 0.49, green: 0.77, blue: 1)); Button("Stop sound") { p.ask("stop") } } else { Text("Not watching").font(.custom("YoungSerif-Regular", size: 22, relativeTo: .title2)).accessibilityAddTraits(.isHeader); Text("Start watching in Lullo on your iPhone.").font(.footnote) }
        if !p.near { Text("The iPhone isn’t in reach.").font(.footnote).foregroundStyle(colour("warn")) }; if !p.say.isEmpty { Text(p.say).font(.footnote) }
        Text("Alerts come from your iPhone. Lullo is not a medical device and does not monitor breathing.").font(.system(size: 11)).foregroundStyle(.secondary) }.frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 4) }.onChange(of: t.date) { if phase == .active && p.near { p.ask("state") } } }.containerBackground(Color(red: 0.06, green: 0.09, blue: 0.14).gradient, for: .navigation).onChange(of: phase) { if phase == .active && p.near { p.ask("state") } } } }
@main struct LulloWatchApp: App { @State private var p = Phone(); var body: some Scene { WindowGroup { NavigationStack { Home(p: p) } } } }
