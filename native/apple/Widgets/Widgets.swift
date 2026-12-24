import ActivityKit
import SwiftUI
import WidgetKit

private let ground = Color(red: 0x0f / 255, green: 0x17 / 255, blue: 0x24 / 255), ink = Color(red: 0xee / 255, green: 0xf3 / 255, blue: 0xfb / 255), mute = Color(red: 0xa9 / 255, green: 0xb8 / 255, blue: 0xd1 / 255)
private func colour(_ t: String) -> Color { switch t { case "cry", "off": Color(red: 1, green: 0x7f / 255, blue: 0x8b / 255); case "fuss", "warn": Color(red: 1, green: 0xc6 / 255, blue: 0x70 / 255); case "quiet": Color(red: 0x6f / 255, green: 0xdc / 255, blue: 0xbc / 255); default: mute } }
private func sign(_ t: String) -> String { switch t { case "cry": "exclamationmark.triangle.fill"; case "off": "wifi.slash"; case "fuss", "warn": "exclamationmark.circle"; case "quiet": "moon.zzz.fill"; default: "moon.fill" } }
private func serif(_ s: CGFloat) -> Font { .custom("YoungSerif-Regular", size: s, relativeTo: .headline) }
private func sans(_ s: CGFloat) -> Font { .custom("NunitoSansLullo-SemiBold", size: s, relativeTo: .caption) }

struct Seen: TimelineEntry { let date: Date; let s: Snapshot?
    /// iOS decides when a widget updates, so an older state is shown as "earlier", never as now.
    var old: Bool { guard let s else { return true }; return !s.on || date.timeIntervalSince(when(s.at)) > 900 } }
private func when(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }
struct Source: TimelineProvider {
    func placeholder(in c: Context) -> Seen { Seen(date: .now, s: Snapshot(on: true, word: "Quiet", tone: "quiet", at: Int64(Date.now.timeIntervalSince1970 * 1000))) }
    func getSnapshot(in c: Context, completion f: @escaping (Seen) -> Void) { f(c.isPreview ? placeholder(in: c) : Seen(date: .now, s: Snapshot.load())) }
    func getTimeline(in c: Context, completion f: @escaping (Timeline<Seen>) -> Void) { let s = Snapshot.load(); var l = [Seen(date: .now, s: s)]; if let s, s.on { let d = when(s.at).addingTimeInterval(901); if d > .now { l.append(Seen(date: d, s: s)) } }; f(Timeline(entries: l, policy: .after(.now.addingTimeInterval(1800)))) }
}
struct Card: View { let e: Seen; @Environment(\.widgetFamily) private var f
    private var word: String { guard let s = e.s else { return "Not set up" }; return !s.on ? "Not watching" : s.word }
    var body: some View { let s = e.s, tone = e.old ? "" : s?.tone ?? ""
        switch f {
        case .accessoryInline: Label { if let s, s.on { Text("\(word) at ") + Text(when(s.at), style: .time) } else { Text(word) } } icon: { Image(systemName: sign(tone)) }
        case .accessoryCircular: ZStack { AccessoryWidgetBackground(); VStack(spacing: 2) { Image(systemName: sign(tone)); if let s, s.on { Text(when(s.at), style: .time).font(.system(size: 10)).minimumScaleFactor(0.6) } } }.accessibilityLabel("Lullo: \(word)")
        case .accessoryRectangular: VStack(alignment: .leading) { Label(word, systemImage: sign(tone)).font(.headline).lineLimit(1).minimumScaleFactor(0.7); if let s, s.on { Text("as of ") + Text(when(s.at), style: .time) }; if let s, s.feed > 0 { Text("Fed ") + Text(when(s.feed), style: .time) } }.frame(maxWidth: .infinity, alignment: .leading)
        default: VStack(alignment: .leading, spacing: 4) { HStack { Text(s?.name ?? "Lullo").font(sans(13)).foregroundStyle(mute).lineLimit(1); Spacer(); Image(systemName: sign(tone)).foregroundStyle(colour(tone)) }; Spacer(minLength: 0); Text(word).font(serif(21)).foregroundStyle(e.old ? ink : colour(tone)).minimumScaleFactor(0.6)
            if let s, s.on { (Text(e.old ? "earlier, " : "as of ") + Text(when(s.at), style: .time)).font(sans(13)).foregroundStyle(mute) }; if let s, s.feed > 0 { (Text("Last feed ") + Text(when(s.feed), style: .time)).font(sans(13)).foregroundStyle(mute) }; Text(s?.on == true ? "Open Lullo for live" : "Tap to open Lullo").font(sans(11)).foregroundStyle(mute) } } } }
struct StateWidget: Widget { var body: some WidgetConfiguration { StaticConfiguration(kind: "state", provider: Source()) { Card(e: $0).containerBackground(ground, for: .widget) }.configurationDisplayName("Nursery").description("The last state Lullo saw and when. Not live, and never an alarm.").supportedFamilies([.systemSmall, .accessoryInline, .accessoryCircular, .accessoryRectangular]) } }

/// On the lock screen and in the Dynamic Island while this phone watches.
struct Watching: Widget { var body: some WidgetConfiguration { ActivityConfiguration(for: WatchingAttributes.self) { c in let old = c.isStale
    HStack(spacing: 12) { Image(systemName: sign(old ? "off" : c.state.tone)).font(.title2).foregroundStyle(colour(old ? "warn" : c.state.tone)); VStack(alignment: .leading, spacing: 2) { Text(old ? "No recent news. Open Lullo." : c.state.word).font(serif(19)).foregroundStyle(old ? ink : colour(c.state.tone)); (Text("\(c.attributes.name), as of ") + Text(c.state.at, style: .time)).font(sans(13)).foregroundStyle(mute) }; Spacer(minLength: 0) }.padding(16).activityBackgroundTint(ground).activitySystemActionForegroundColor(ink)
} dynamicIsland: { c in let t = c.isStale ? "off" : c.state.tone, w = c.isStale ? "No recent news" : c.state.word
    return DynamicIsland { DynamicIslandExpandedRegion(.leading) { Image(systemName: sign(t)).foregroundStyle(colour(t)) }; DynamicIslandExpandedRegion(.center) { Text(w).font(serif(18)).foregroundStyle(colour(t)) }; DynamicIslandExpandedRegion(.bottom) { (Text("\(c.attributes.name), as of ") + Text(c.state.at, style: .time)).font(sans(13)).foregroundStyle(mute) } } compactLeading: { Image(systemName: sign(t)).foregroundStyle(colour(t)) } compactTrailing: { Text(c.isStale ? "Check" : w).font(sans(13)).foregroundStyle(colour(t)).lineLimit(1).frame(maxWidth: 70) } minimal: { Image(systemName: sign(t)).foregroundStyle(colour(t)).accessibilityLabel(w) } } } }
@main struct LulloWidgets: WidgetBundle { var body: some Widget { StateWidget(); Watching() } }
