import UserNotifications

/// Runs for a moment when an alert arrives, even with Lullo closed. It confirms that this phone got the alert; the words are already in it.
final class NotifyService: UNNotificationServiceExtension {
    private var done: ((UNNotificationContent) -> Void)?; private var content: UNNotificationContent?
    override func didReceive(_ r: UNNotificationRequest, withContentHandler h: @escaping (UNNotificationContent) -> Void) {
        done = h; content = r.content; let i = r.content.userInfo
        guard let a = i["r"] as? String, let x = i["x"] as? String, let g = Bundle.main.object(forInfoDictionaryKey: "LulloGroup") as? String, let api = UserDefaults(suiteName: g)?.string(forKey: "api"), let u = URL(string: api + "/v1/push/rcpt"), u.scheme == "https", let body = try? JSONSerialization.data(withJSONObject: ["r": a, "x": x]) else { finish(); return }
        var q = URLRequest(url: u, timeoutInterval: 8); q.httpMethod = "POST"; q.httpBody = body; q.setValue("application/json", forHTTPHeaderField: "content-type")
        URLSession(configuration: .ephemeral).dataTask(with: q) { _, _, _ in self.finish() }.resume()
    }
    override func serviceExtensionTimeWillExpire() { finish() }
    private func finish() { DispatchQueue.main.async { if let c = self.content { self.done?(c) }; self.done = nil } }
}
