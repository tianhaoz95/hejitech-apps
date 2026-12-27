import LogCore
import SwiftUI

/// Settings → Timeline: "Today vs yesterday" at the top of Now (on by default).
enum NowRhythm {
    static let key = "nowRhythmCompare"
}

/// Today and yesterday as two 24-hour ribbons aligned by clock time: sleep as bars, feeds as
/// ticks, diapers as dots, with how today compares to yesterday at the same time of day. Tap a
/// mark to open its entry. Swipe right for earlier days (two whole days compared), left to come
/// back. Shown on Now when the setting is on (the Timeline has the day strip).
struct RhythmCompare: View {
    let log: DerivedLog
    let child: UUID?
    let household: Household
    let onSelect: (LogEvent) -> Void
    @State private var now = Date()
    /// Days back from today the card is swiped (0: today vs yesterday, up to now).
    @State private var back = 0
    static let maxBack = 60
    private let tick = Timer.publish(every: 60, on: .main, in: .common).autoconnect()

    struct Mark { let kind: Kind; let from: Double; let to: Double; let event: UUID?; var symbol: String? = nil; var parts: [SidePart] = [] }
    enum Kind { case sleep, feed, diaper, cluster, nursing }

    private var cal: Calendar { Calendar.current }

    var body: some View {
        let live = back == 0
        let start = cal.startOfDay(for: now)
        let today = cal.date(byAdding: .day, value: -back, to: start) ?? start
        let yesterday = cal.date(byAdding: .day, value: -1, to: today) ?? today
        let end = live ? now : (cal.date(byAdding: .day, value: 1, to: today) ?? now)
        let cutoff = live ? yesterday.addingTimeInterval(now.timeIntervalSince(today)) : today
        let t = totals(from: today, to: end), y = totals(from: yesterday, to: cutoff)
        let cluster = clusterFeeding(today, until: end)
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title(today, yesterday)).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                    .contentTransition(.numericText())
                Spacer()
                HStack(spacing: 8) {
                    legend(Theme.sleep, "Sleep"); legend(Theme.feed, "Feed"); legend(Theme.diaper, "Diaper")
                }
            }
            ribbon(live ? "Today" : back == 1 ? "Yest" : today.formatted(.dateTime.weekday(.abbreviated)), start: today,
                   extra: cluster.map { [Mark(kind: .cluster, from: frac($0.0, in: today), to: frac($0.1, in: today), event: nil)] } ?? [],
                   nowMark: live ? frac(now, in: today) : 1)
            ribbon(back == 0 ? "Yest" : yesterday.formatted(.dateTime.weekday(.abbreviated)), start: yesterday, extra: [], nowMark: live ? frac(cutoff, in: yesterday) : 1)
            HStack(spacing: 0) {
                Spacer().frame(width: 42)
                ForEach(Array(["12a", "6a", "12p", "6p", "12a"].enumerated()), id: \.offset) { i, h in
                    Text(h).font(.system(size: 9)).foregroundStyle(.tertiary)
                    if i < 4 { Spacer(minLength: 0) }
                }
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    chip("moon.zzz.fill", Theme.sleep, "Sleep \(StatusSnapshot.duration(t.sleep))", delta(t.sleep - y.sleep, minutes: true))
                    chip("waterbottle.fill", Theme.feed, "\(t.feeds) feed\(t.feeds == 1 ? "" : "s")", delta(Double(t.feeds - y.feeds)))
                    if t.ml > 0 || y.ml > 0 { chip("drop.fill", Theme.feed, "\(Int(t.ml)) ml", delta(t.ml - y.ml, unit: " ml")) }
                    chip("humidity.fill", Theme.diaper, "\(t.diapers) diaper\(t.diapers == 1 ? "" : "s")", delta(Double(t.diapers - y.diapers)))
                    if let cluster {
                        chip("bolt.heart.fill", .red, "Cluster feeding \(cluster.0.formatted(date: .omitted, time: .shortened))–\(cluster.1.formatted(date: .omitted, time: .shortened))", nil)
                    }
                }
            }
            HStack {
                Text(live ? "Compared with yesterday up to \(now.formatted(date: .omitted, time: .shortened))" : "Whole days compared · swipe for more")
                    .font(.system(size: 10)).foregroundStyle(.tertiary)
                Spacer()
                if sessions.contains(where: { $0.kind == .breast && $0.anchor >= yesterday && $0.anchor < end }) {
                    HStack(spacing: 6) {
                        sideKey(NursingSides.left, "Left"); sideKey(NursingSides.right, "Right")
                    }
                }
                if !live {
                    Button("Today") { go(-back) }
                        .font(.caption2.weight(.semibold)).foregroundStyle(Theme.accent).buttonStyle(.borderless)
                }
            }
        }
        .padding(.vertical, 4)
        .contentShape(Rectangle())
        // Right for an earlier day, left to come back. Mostly sideways, so the list still scrolls.
        .simultaneousGesture(DragGesture(minimumDistance: 24).onEnded { v in
            let dx = v.translation.width, dy = v.translation.height
            guard abs(dx) > 50, abs(dx) > abs(dy) * 1.5 else { return }
            go(dx > 0 ? 1 : -1)
        })
        .accessibilityAction(named: "Previous day") { go(1) }
        .accessibilityAction(named: "Next day") { go(-1) }
        .onReceive(tick) { now = $0 }
        .sensoryFeedback(.selection, trigger: back)
        .accessibilityIdentifier("rhythmCompare")
    }

    private func go(_ by: Int) {
        let next = min(Self.maxBack, max(0, back + by))
        guard next != back else { return }
        withAnimation(.snappy) { back = next }
    }

    private func title(_ day: Date, _ prev: Date) -> String {
        if back == 0 { return "Today vs yesterday" }
        let f: (Date) -> String = { $0.formatted(.dateTime.weekday(.abbreviated).month(.abbreviated).day()) }
        return "\(back == 1 ? "Yesterday" : f(day)) vs \(f(prev))"
    }

    // MARK: data

    private var sessions: [Session] { log.sessions.filter { child == nil || $0.babyId == child } }
    private var events: [LogEvent] { log.counted.filter { child == nil || $0.babyId == child } }

    /// Position in the day by clock time (so both ribbons line up even across a DST change).
    private func frac(_ d: Date, in dayStart: Date) -> Double {
        guard let next = cal.date(byAdding: .day, value: 1, to: dayStart) else { return 0 }
        if d <= dayStart { return 0 }
        if d >= next { return 1 }
        let c = cal.dateComponents([.hour, .minute], from: d)
        return Double((c.hour ?? 0) * 60 + (c.minute ?? 0)) / 1440
    }

    private func marks(_ dayStart: Date) -> [Mark] {
        guard let next = cal.date(byAdding: .day, value: 1, to: dayStart) else { return [] }
        var out: [Mark] = []
        for s in sessions where s.kind == .sleep {
            guard let start = s.start else { continue }
            let end = s.end ?? (s.isOpen ? now : start)
            guard end > dayStart, start < next else { continue }
            out.append(Mark(kind: .sleep, from: frac(max(start, dayStart), in: dayStart), to: frac(min(end, next), in: dayStart), event: s.startEvent, symbol: "moon.fill"))
        }
        let byId = Dictionary(log.all.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        for s in sessions where s.kind == .breast {
            let parts = NursingSides.parts(s, byId: byId, now: now, dayStart: dayStart, next: next) { frac($0, in: dayStart) }
            if let a = parts.first, let b = parts.last { out.append(Mark(kind: .nursing, from: a.from, to: b.to, event: s.startEvent, parts: parts)) }
        }
        for s in sessions where s.kind != .sleep && s.anchor >= dayStart && s.anchor < next {
            let f = frac(s.anchor, in: dayStart)
            out.append(Mark(kind: .feed, from: f, to: f, event: s.startEvent ?? s.endEvent, symbol: s.kind == .breast ? "heart.fill" : "waterbottle.fill"))
        }
        for e in events where (e.type == "diaper" || e.type == "feed.solids") && e.occurredAt >= dayStart && e.occurredAt < next {
            let f = frac(e.occurredAt, in: dayStart)
            out.append(Mark(kind: e.type == "diaper" ? .diaper : .feed, from: f, to: f, event: e.id, symbol: e.type == "diaper" ? "humidity.fill" : "fork.knife"))
        }
        return out
    }

    private func totals(from: Date, to: Date) -> (sleep: Double, feeds: Int, ml: Double, diapers: Int) {
        var sleep = 0.0, feeds = 0, ml = 0.0
        for s in sessions {
            if s.kind == .sleep, let start = s.start {
                let end = s.end ?? (s.isOpen ? now : start)
                sleep += max(0, min(end, to).timeIntervalSince(max(start, from)))
            } else if s.kind != .sleep, s.anchor >= from, s.anchor < to {
                feeds += 1
                if s.kind == .bottle {
                    ml += s.consumedMl ?? (s.consumedFraction.map { $0 * household.bottleMl(for: s.babyId) } ?? 0)
                }
            }
        }
        let diapers = events.filter { $0.type == "diaper" && $0.occurredAt >= from && $0.occurredAt < to }.count
        return (sleep, feeds, ml, diapers)
    }

    /// Four or more feeds starting within three hours today: the stretch they cover.
    private func clusterFeeding(_ today: Date, until end: Date) -> (Date, Date)? {
        let starts = sessions.filter { $0.kind != .sleep && $0.anchor >= today && $0.anchor < end }.map(\.anchor).sorted()
        guard starts.count >= 4 else { return nil }
        var best: (Date, Date)?
        for i in 0...(starts.count - 4) {
            var j = i + 3
            guard starts[j].timeIntervalSince(starts[i]) <= 3 * 3600 else { continue }
            while j + 1 < starts.count, starts[j + 1].timeIntervalSince(starts[i]) <= 3 * 3600 { j += 1 }
            if best == nil || starts[j] > best!.1 { best = (starts[i], starts[j]) }
        }
        return best
    }

    // MARK: views

    private func ribbon(_ label: String, start: Date, extra: [Mark], nowMark: Double) -> some View {
        let items = extra + marks(start)
        return HStack(spacing: 8) {
            Text(label).font(.caption2.weight(.semibold)).foregroundStyle(.secondary).frame(width: 34, alignment: .leading)
            GeometryReader { geo in
                let w = geo.size.width
                ZStack(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 5).fill(Color(.tertiarySystemFill))
                    ForEach(Array(items.enumerated()), id: \.offset) { _, m in
                        switch m.kind {
                        case .cluster:
                            RoundedRectangle(cornerRadius: 5).fill(Color.red.opacity(0.18))
                                .frame(width: max(6, (m.to - m.from) * w)).offset(x: m.from * w)
                        case .sleep:
                            SleepBar(width: max(3, (m.to - m.from) * w), symbol: m.symbol).offset(x: m.from * w)
                        case .nursing:
                            ForEach(Array(m.parts.enumerated()), id: \.offset) { _, p in
                                NursingStrip(part: p, width: w).offset(x: p.from * w, y: 5)
                            }
                        case .feed:
                            RibbonIcon(symbol: m.symbol, color: Theme.feed).offset(x: RibbonIcon.x(m.from, in: w), y: -7)
                        case .diaper:
                            RibbonIcon(symbol: m.symbol, color: Theme.diaper).offset(x: RibbonIcon.x(m.from, in: w), y: 7)
                        }
                    }
                    if nowMark > 0, nowMark < 1 {
                        Rectangle().fill(Color.primary.opacity(0.35)).frame(width: 1, height: 26).offset(x: nowMark * w)
                    }
                }
                .contentShape(Rectangle())
                .onTapGesture { p in
                    let x = p.x / max(1, w)
                    // nearest tick or dot within ~12pt, else a sleep bar under the finger
                    let points = items.filter { $0.kind == .feed || $0.kind == .diaper }
                    if let hit = points.min(by: { abs($0.from - x) < abs($1.from - x) }), abs(hit.from - x) * w < 12, let id = hit.event {
                        select(id)
                    } else if let bar = items.first(where: { ($0.kind == .sleep || $0.kind == .nursing) && x >= $0.from && x <= $0.to }), let id = bar.event {
                        select(id)
                    }
                }
            }
            .frame(height: 26)
        }
    }

    private func select(_ id: UUID) {
        if let e = log.all.first(where: { $0.id == id }) { onSelect(e) }
    }

    /// Nursing's side colors: a short strip, as on the ribbon.
    private func sideKey(_ color: Color, _ label: String) -> some View {
        HStack(spacing: 3) {
            RoundedRectangle(cornerRadius: 2).fill(color).frame(width: 10, height: 5)
            Text(label).font(.system(size: 10)).foregroundStyle(.secondary)
        }
    }

    private func legend(_ color: Color, _ label: String) -> some View {
        HStack(spacing: 3) {
            Circle().fill(color).frame(width: 6, height: 6)
            Text(label).font(.system(size: 10)).foregroundStyle(.secondary)
        }
    }

    private func delta(_ d: Double, minutes: Bool = false, unit: String = "") -> String? {
        if minutes {
            guard abs(d) >= 60 else { return "same" }
            return (d > 0 ? "+" : "−") + StatusSnapshot.duration(abs(d))
        }
        guard d != 0 else { return "same" }
        return (d > 0 ? "+" : "−") + "\(Int(abs(d).rounded()))\(unit)"
    }

    private func chip(_ icon: String, _ color: Color, _ text: String, _ delta: String?) -> some View {
        HStack(spacing: 4) {
            Image(systemName: icon).font(.caption2).foregroundStyle(color)
            Text(text).font(.caption.weight(.medium))
            if let delta { Text(delta).font(.caption).foregroundStyle(.secondary) }
        }
        .padding(.horizontal, 8).padding(.vertical, 4)
        .background(Color(.tertiarySystemFill), in: Capsule())
    }
}


/// A feed or diaper on a day ribbon: a small round icon (bottle, nursing, solids, diaper). Feeds sit a
/// little above the middle and diapers below, so a change and a feed minutes apart both show.
struct RibbonIcon: View {
    let symbol: String?
    let color: Color
    static let size: CGFloat = 16

    /// The icon's leading edge for a mark at `f` (0 to 1) across width `w`, kept inside the ribbon.
    static func x(_ f: Double, in w: CGFloat) -> CGFloat { min(w - size, max(0, f * w - size / 2)) }

    var body: some View {
        Circle().fill(color)
            .overlay { Image(systemName: symbol ?? "circle.fill").font(.system(size: 8, weight: .bold)).foregroundStyle(.white) }
            .overlay { Circle().stroke(Color(.systemBackground), lineWidth: 1.5) }
            .frame(width: Self.size, height: Self.size)
    }
}

/// Sleep on a day ribbon: a bar with a moon at its start when it's wide enough.
struct SleepBar: View {
    let width: CGFloat
    let symbol: String?
    var height: CGFloat = 14

    var body: some View {
        RoundedRectangle(cornerRadius: 3).fill(Theme.sleep.opacity(0.85))
            .frame(width: width, height: height)
            .overlay(alignment: .leading) {
                if width >= 16, let symbol {
                    Image(systemName: symbol).font(.system(size: 8, weight: .bold)).foregroundStyle(.white).padding(.leading, 3)
                }
            }
    }
}

/// One stretch of a nursing feed on a day ribbon (0 to 1 across the day), by side.
struct SidePart { let from: Double; let to: Double; let side: String? }

/// Nursing on the day ribbons: the heart where it started, then a strip to where it finished along
/// just under the feed icons' row (so even a short feed shows whole beside its heart), colored by
/// side (left in the feed color, right in rose, both split).
enum NursingSides {
    static let left = Theme.feed
    static let right = Color(red: 0.90, green: 0.40, blue: 0.56)
    static func color(_ side: String?) -> Color { side == "right" ? right : side == "left" ? left : Theme.feed.opacity(0.5) }

    /// The feed's stretches between side switches, clipped to the day. Empty for a start that never finished.
    static func parts(_ s: Session, byId: [UUID: LogEvent], now: Date, dayStart: Date, next: Date, frac: (Date) -> Double) -> [SidePart] {
        guard s.kind == .breast, let start = s.start else { return [] }
        let end = s.end ?? (s.isOpen ? now : start)
        guard end > start, end > dayStart, start < next else { return [] }
        var points: [(Date, String?)] = [(start, s.startEvent.flatMap { byId[$0]?.string("side") } ?? s.sides.first)]
        for id in s.switchEvents { if let e = byId[id] { points.append((e.occurredAt, e.string("side"))) } }
        points.sort { $0.0 < $1.0 }
        var out: [SidePart] = []
        for (i, p) in points.enumerated() {
            let to = i + 1 < points.count ? points[i + 1].0 : end
            let a = max(p.0, dayStart), b = min(to, next)
            if b > a { out.append(SidePart(from: frac(a), to: frac(b), side: p.1)) }
        }
        return out
    }
}

/// One side's stretch of a nursing feed.
struct NursingStrip: View {
    let part: SidePart
    let width: CGFloat

    var body: some View {
        Group {
            if part.side == "both" {
                VStack(spacing: 0) { NursingSides.left; NursingSides.right }
            } else {
                NursingSides.color(part.side)
            }
        }
        .frame(width: max(2, (part.to - part.from) * width), height: 6)
        .clipShape(RoundedRectangle(cornerRadius: 2))
    }
}
