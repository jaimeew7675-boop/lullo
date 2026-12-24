import ActivityKit
import AudioToolbox
import LulloCore
import UIKit
import UserNotifications
import WatchConnectivity
import WidgetKit

/// Chimes and notifications. Lullo plays its own chime, which ignores the silent switch, as long as iOS keeps it running.
final class Alerts: NSObject, UNUserNotificationCenterDelegate {
    static let title = ["cry": "Crying in the nursery", "fuss": "Fussing in the nursery", "lost": "Lullo can’t reach the nursery", "rem": "Care reminder", "rtn": "Routine reminder", "test": "Test alert from your nursery"]
    var onScreen = UIApplication.shared.applicationState == .active; private(set) var last: (Int, Alarm)?
    private unowned let app: Lullo; private var center: UNUserNotificationCenter { .current() }
    /// nil until iOS has answered.
    private(set) var allowed: Bool?
    init(_ app: Lullo) { self.app = app; super.init(); center.delegate = self; lease(false); refresh() }
    func refresh() { center.getNotificationSettings { s in DispatchQueue.main.async { self.allowed = s.authorizationStatus == .notDetermined ? nil : s.authorizationStatus == .authorized || s.authorizationStatus == .provisional; self.app.beat += 1 } } }
    func ask(_ done: @escaping () -> Void) { center.requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in DispatchQueue.main.async { self.refresh(); done() } } }
    private func id(_ slot: Int, _ k: Alarm) -> String { "lullo-\(slot)-\(k == .cry ? "cry" : k == .lost ? "lost" : k == .join ? "join" : "move")" }
    func raise(_ w: Watcher, _ k: Alarm) {
        last = (w.slot, k); let loud = k == .cry || k == .lost; app.engine?.sound.ring(k); if loud { AudioServicesPlayAlertSound(kSystemSoundID_Vibrate) }; app.wrist.alarm(w, k)
        if onScreen { return }
        let s = w.client.state; let where_ = app.watchers.count > 1 ? app.prefs.camera(w.slot) + ": " : ""; let c = UNMutableNotificationContent()
        switch k {
        case .cry: c.title = "Crying in the nursery"; c.body = "Lullo is hearing crying now."
        case .lost: c.title = s.lost ? "Lost connection to the nursery" : "Check the nursery"; c.body = s.lost ? "Trying again. Check on your baby." : s.warnings.first ?? "Lullo can’t monitor properly right now."
        case .join: c.title = "A phone is asking to join"; c.body = "Open Lullo to accept or reject it."
        default: c.title = "Movement in the nursery"; c.body = "The camera sees movement. This is not a breathing monitor."
        }
        c.title = where_ + c.title; c.interruptionLevel = loud ? .timeSensitive : .active; c.sound = .default; c.threadIdentifier = "nursery"; c.userInfo = ["slot": w.slot]
        center.add(UNNotificationRequest(identifier: id(w.slot, k), content: c, trigger: nil))
    }
    func clear(_ w: Watcher, _ k: Alarm) { center.removeDeliveredNotifications(withIdentifiers: [id(w.slot, k)]) }
    func clear(_ w: Watcher) { center.removeDeliveredNotifications(withIdentifiers: [Alarm.cry, .lost, .move, .join].map { id(w.slot, $0) }) }
    /// iOS took the sound away (a call, another app). Off screen, iOS may stop Lullo now, so say it before that happens.
    func paused(_ on: Bool, nursery: Bool) {
        guard on else { center.removeDeliveredNotifications(withIdentifiers: ["lullo-paused"]); return }; if onScreen { return }
        let c = UNMutableNotificationContent(); c.title = "Monitoring may have stopped"; c.body = nursery ? "Another app is using the sound, so this nursery can’t hear the room. Open Lullo here." : "A call or another app is using the sound. Open Lullo afterwards to carry on, and check on your baby."; c.interruptionLevel = .timeSensitive; c.sound = .default; c.threadIdentifier = "nursery"
        center.add(UNNotificationRequest(identifier: "lullo-paused", content: c, trigger: nil))
    }
    /// Whether the notice below is set.
    private(set) var leased = false
    /// Says "Lullo stopped" when nobody else can: iOS holds this notice, due a minute ahead, and Lullo keeps moving it on while it runs. If iOS ends or suspends the app, someone swipes it away or it crashes, the notice appears.
    func lease(_ on: Bool, nursery: Bool = false) {
        leased = on; center.removeDeliveredNotifications(withIdentifiers: ["lullo-stopped"]); guard on else { center.removePendingNotificationRequests(withIdentifiers: ["lullo-stopped"]); return }
        let c = UNMutableNotificationContent(); c.title = "Lullo stopped"; c.body = nursery ? "This nursery is no longer monitoring. Open Lullo here." : "This device is no longer watching the nursery. Open Lullo and check on your baby."; c.interruptionLevel = .timeSensitive; c.sound = .default; c.threadIdentifier = "nursery"
        center.add(UNNotificationRequest(identifier: "lullo-stopped", content: c, trigger: UNTimeIntervalNotificationTrigger(timeInterval: 60, repeats: false)))
    }
    func tryIt() { app.engine?.sound.ring(.cry); AudioServicesPlayAlertSound(kSystemSoundID_Vibrate) }
    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        // Lullo is open and connected to every nursery: it raises crying and lost-connection alarms itself, sooner (it has none for fussing)
        let k = n.request.content.userInfo["k"] as? String; done(k == nil || (["cry", "lost"].contains(k!) && !app.watchers.isEmpty && app.watchers.allSatisfy { $0.state.link == .connected }) ? [] : [.banner, .sound])
    }
    func userNotificationCenter(_ c: UNUserNotificationCenter, didReceive r: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) { if let s = r.notification.request.content.userInfo["slot"] as? Int, app.watcher(s) != nil { app.look(s) } else if app.nursery == nil && !app.watchers.isEmpty && !app.watchers.contains(where: { $0.watching }) { app.watch() }; done() }
}

/// The lock-screen Live Activity and Dynamic Island while watching.
final class Island {
    private var now: Activity<WatchingAttributes>?; private var last: (String, Int64) = ("", 0)
    func show(_ s: Snapshot) {
        guard s.on, ActivityAuthorizationInfo().areActivitiesEnabled else { end(); return }
        let t = Clock.now(); if last.0 == s.word + s.tone && t - last.1 < 25_000 { return }; last = (s.word + s.tone, t)
        // Lullo renews it every half minute; if Lullo ends, iOS marks it as out of date at this moment, so "Quiet" never stays behind
        let c = ActivityContent(state: WatchingAttributes.ContentState(word: s.word, tone: s.tone, since: date(s.since > 0 ? s.since : t), at: date(t)), staleDate: date(t + 90_000))
        // after a crash or a swipe away the last one is still there: carry on with it instead of adding a second
        if now == nil { for a in Activity<WatchingAttributes>.activities where a.activityState == .active || a.activityState == .stale { if now == nil && a.attributes.name == s.name { now = a } else { Task { await a.end(nil, dismissalPolicy: .immediate) } } } }
        if let a = now, a.activityState == .active || a.activityState == .stale { Task { await a.update(c) } } else if UIApplication.shared.applicationState == .active { now = try? Activity.request(attributes: WatchingAttributes(name: s.name), content: c) }
    }
    func end() { last = ("", 0); now = nil; for a in Activity<WatchingAttributes>.activities { Task { await a.end(nil, dismissalPolicy: .immediate) } } }
}

/// The Apple Watch: the state word, the last feed, and Shush. The iPhone does the watching; the watch only shows and asks.
final class Wrist: NSObject, WCSessionDelegate {
    private unowned let app: Lullo; private var on: WCSession? { let s = WCSession.isSupported() ? WCSession.default : nil; return s?.activationState == .activated && s?.isWatchAppInstalled == true ? s : nil }
    init(_ app: Lullo) { self.app = app; super.init(); if WCSession.isSupported() { WCSession.default.delegate = self; WCSession.default.activate() } }
    func show(_ s: Snapshot?) { guard let on else { return }; try? on.updateApplicationContext(s.flatMap { try? JSONEncoder().encode($0) }.map { ["s": $0] } ?? [:]) }
    func alarm(_ w: Watcher, _ k: Alarm) { if k == .cry || k == .lost, let on, on.isReachable { on.sendMessage(["alarm": k == .cry ? "cry" : "lost"], replyHandler: nil) } }
    func session(_ s: WCSession, activationDidCompleteWith a: WCSessionActivationState, error: Error?) { DispatchQueue.main.async { self.app.snapshot() } }
    func sessionDidBecomeInactive(_ s: WCSession) {}
    func sessionDidDeactivate(_ s: WCSession) { s.activate() }
    func session(_ s: WCSession, didReceiveMessage m: [String: Any], replyHandler done: @escaping ([String: Any]) -> Void) {
        DispatchQueue.main.async { let a = self.app; let w = a.watchers.first { $0.watching }; let say: String
            switch m["do"] as? String { case "shush": say = w == nil ? "Start watching on the iPhone first." : w!.ask { $0.sound(kind: "sound", k: "shush") } ? "Shush is on its way." : "This phone can’t do that right now."; case "stop": say = w?.ask { $0.stopSound() } == true ? "Stopping the sound." : "This phone can’t do that right now."; default: say = "" }
            var o: [String: Any] = ["say": say]; if let d = try? JSONEncoder().encode(a.shot()) { o["s"] = d }; done(o) }
    }
}
