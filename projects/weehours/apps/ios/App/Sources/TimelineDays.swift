import LogCore
import SwiftUI

/// Timeline → Days: one 24-hour row per day, newest at the top, aligned by clock time so the days
/// line up (sleep as bars, feeds as ticks, diapers as dots, the household's night hours shaded, the
/// same marks as Now's Today vs yesterday). Tap a mark to open its entry; Show more days goes further
/// back. The web app's Timeline → Days and Android's are the same view.
struct DaysRhythmSection: View {
    let log: DerivedLog
    let child: UUID?
    let household: Household
    @Binding var count: Int
    let onSelect: (LogEvent) -> Void
    @State private var now = Date()
    private let tick = Timer.publish(every: 60, on: .main, in: .common).autoconnect()
    private var cal: Calendar { Calendar.current }

    var body: some View {
        let today = cal.startOfDay(for: now)
        Section {
            ForEach(0..<count, id: \.self) { i in
                let day = cal.date(byAdding: .day, value: -i, to: today) ?? today
                DayRibbonRow(day: day, now: now, isToday: i == 0, marks: DayMarks.marks(log: log, child: child, dayStart: day, now: now),
                             night: (household.nightStart, household.nightEnd)) { id in
                    if let e = log.all.first(where: { $0.id == id }) { onSelect(e) }
                }
                .listRowInsets(EdgeInsets(top: 0, leading: 12, bottom: 0, trailing: 12))
            }
            if count < 120 {
                Button("Show more days") { count = min(120, count + 14) }
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
            }
        } header: {
            HourAxis().padding(.horizontal, -8)
        }
        .onReceive(tick) { now = $0 }
    }
}

/// The marks on one day's ribbon, by clock time (0 to 1 across the day).
enum DayMarks {
    struct Mark { enum Kind { case sleep, feed, diaper }; let kind: Kind; let from: Double; let to: Double; let event: UUID? }

    static func frac(_ d: Date, in dayStart: Date, calendar cal: Calendar = .current) -> Double {
        guard let next = cal.date(byAdding: .day, value: 1, to: dayStart) else { return 0 }
        if d <= dayStart { return 0 }
        if d >= next { return 1 }
        let c = cal.dateComponents([.hour, .minute], from: d)
        return Double((c.hour ?? 0) * 60 + (c.minute ?? 0)) / 1440
    }

    static func marks(log: DerivedLog, child: UUID?, dayStart: Date, now: Date, calendar cal: Calendar = .current) -> [Mark] {
        guard let next = cal.date(byAdding: .day, value: 1, to: dayStart) else { return [] }
        let sessions = log.sessions.filter { child == nil || $0.babyId == child }
        var out: [Mark] = []
        for s in sessions where s.kind == .sleep {
            guard let start = s.start else { continue }
            let end = s.end ?? (s.isOpen ? now : start)
            guard end > dayStart, start < next else { continue }
            out.append(Mark(kind: .sleep, from: frac(max(start, dayStart), in: dayStart), to: frac(min(end, next), in: dayStart), event: s.startEvent))
        }
        for s in sessions where s.kind != .sleep && s.anchor >= dayStart && s.anchor < next {
            let f = frac(s.anchor, in: dayStart)
            out.append(Mark(kind: .feed, from: f, to: f, event: s.startEvent ?? s.endEvent))
        }
        for e in log.counted where (child == nil || e.babyId == child) && (e.type == "diaper" || e.type == "feed.solids")
            && e.occurredAt >= dayStart && e.occurredAt < next {
            let f = frac(e.occurredAt, in: dayStart)
            out.append(Mark(kind: e.type == "diaper" ? .diaper : .feed, from: f, to: f, event: e.id))
        }
        return out
    }
}

private let dateColumn: CGFloat = 40

/// 12a 3a 6a … over the ribbons.
private struct HourAxis: View {
    var body: some View {
        HStack(spacing: 8) {
            Spacer().frame(width: dateColumn)
            GeometryReader { geo in
                ForEach([0, 3, 6, 9, 12, 15, 18, 21], id: \.self) { h in
                    Text(Self.label(h)).font(.system(size: 10)).foregroundStyle(.secondary).fixedSize()
                        .position(x: max(8, CGFloat(h) / 24 * geo.size.width), y: 7)
                }
            }
            .frame(height: 14)
        }
        .textCase(nil)
    }

    static func label(_ h: Int) -> String {
        let d = Calendar.current.date(bySettingHour: h, minute: 0, second: 0, of: Date()) ?? Date()
        return d.formatted(.dateTime.hour(.defaultDigits(amPM: .narrow))).replacingOccurrences(of: "\\s", with: "", options: .regularExpression)
    }
}

private struct DayRibbonRow: View {
    let day: Date
    let now: Date
    let isToday: Bool
    let marks: [DayMarks.Mark]
    let night: (Int, Int)
    let onSelect: (UUID) -> Void

    var body: some View {
        HStack(spacing: 8) {
            VStack(spacing: 0) {
                Text(day.formatted(.dateTime.weekday(.abbreviated))).font(.system(size: 10)).foregroundStyle(.secondary)
                Text(day.formatted(.dateTime.day())).font(.subheadline.weight(.semibold).monospacedDigit())
                    .foregroundStyle(isToday ? Theme.accent : .primary)
            }
            .frame(width: dateColumn)
            GeometryReader { geo in
                let w = geo.size.width, h = geo.size.height
                ZStack(alignment: .leading) {
                    ForEach(nightBands, id: \.0) { band in
                        Rectangle().fill(Theme.sleep.opacity(0.09)).frame(width: (band.1 - band.0) * w).offset(x: band.0 * w)
                    }
                    ForEach([3, 6, 9, 12, 15, 18, 21], id: \.self) { hr in
                        Rectangle().fill(Color.primary.opacity(hr % 6 == 0 ? 0.1 : 0.05)).frame(width: 1).offset(x: CGFloat(hr) / 24 * w)
                    }
                    ForEach(Array(marks.enumerated()), id: \.offset) { _, m in
                        switch m.kind {
                        case .sleep:
                            RoundedRectangle(cornerRadius: 3).fill(Theme.sleep.opacity(0.85))
                                .frame(width: max(3, (m.to - m.from) * w), height: 14).offset(x: m.from * w)
                        case .feed:
                            Capsule().fill(Theme.feed).frame(width: 3, height: 22).offset(x: min(w - 3, m.from * w - 1.5))
                        case .diaper:
                            Circle().fill(Theme.diaper).frame(width: 6, height: 6).offset(x: min(w - 6, max(0, m.from * w - 3)), y: 10)
                        }
                    }
                    if isToday {
                        Rectangle().fill(Theme.accent).frame(width: 2, height: h).offset(x: DayMarks.frac(now, in: day) * w - 1)
                    }
                }
                .frame(height: h)
                .contentShape(Rectangle())
                .onTapGesture { p in
                    let x = p.x / max(1, w)
                    let points = marks.filter { $0.kind != .sleep }
                    if let hit = points.min(by: { abs($0.from - x) < abs($1.from - x) }), abs(hit.from - x) * w < 12, let id = hit.event {
                        onSelect(id)
                    } else if let bar = marks.first(where: { $0.kind == .sleep && x >= $0.from && x <= $0.to }), let id = bar.event {
                        onSelect(id)
                    }
                }
            }
        }
        .frame(height: 44)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
    }

    /// Night hours as one or two bands (21:00–07:00 wraps midnight).
    private var nightBands: [(Double, Double)] {
        let s = Double(night.0) / 1440, e = Double(night.1) / 1440
        return s > e ? [(0, e), (s, 1)] : [(s, e)]
    }

    private var accessibilityText: String {
        let feeds = marks.filter { $0.kind == .feed }.count, diapers = marks.filter { $0.kind == .diaper }.count
        let sleeps = marks.filter { $0.kind == .sleep }.count
        return "\(day.formatted(date: .complete, time: .omitted)): \(feeds) feeds, \(diapers) diapers, \(sleeps) sleeps"
    }
}
