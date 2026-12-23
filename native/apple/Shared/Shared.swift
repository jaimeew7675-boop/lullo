import ActivityKit
import Foundation

/// What the widget, the Live Activity and the watch may show: the state word and when it was true. Never claims to be live.
struct Snapshot: Codable, Equatable {
    var on = false; var word = ""; var tone = ""; var at: Int64 = 0; var since: Int64 = 0; var feed: Int64 = 0; var name = "Nursery"
    static var group: UserDefaults? { UserDefaults(suiteName: Bundle.main.object(forInfoDictionaryKey: "LulloGroup") as? String) }
    static func load() -> Snapshot? { group?.data(forKey: "snapshot").flatMap { try? JSONDecoder().decode(Snapshot.self, from: $0) } }
    static func save(_ s: Snapshot?) { if let s, let d = try? JSONEncoder().encode(s) { group?.set(d, forKey: "snapshot") } else { group?.removeObject(forKey: "snapshot") } }
}
func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

struct WatchingAttributes: ActivityAttributes { struct ContentState: Codable, Hashable { var word: String; var tone: String; var since: Date; var at: Date }; var name: String }
