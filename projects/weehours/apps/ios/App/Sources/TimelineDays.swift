import LogCore
import SwiftUI

/// Timeline → Days: one 24-hour row per day, newest at the top, aligned by clock time so the days
/// line up (sleep as bars, feeds as ticks, diapers as dots, the household's night hours shaded, the
/// same marks as Now's Today vs yesterday). Tap a mark to open its entry; scrolling
/// to the end loads earlier days, back to the birth date. The web app's Timeline → Days and Android's are the same view.
struct DaysRhythmSection: View {
    let log: DerivedLog
    let child: UUID?
    let household: Household
    @Binding var count: Int
    let onSelect: (LogEvent) -> Void
    @State private var now = Date()
    private let tick = Timer.publish(every: 60, on: .main, in: .common).autoconnect()
    private var cal: Calendar { Calendar.current }

    private func endText(shown: Int, today: Date) -> String {
        let first = cal.date(byAdding: .day, value: -(shown - 1), to: today) ?? today
        let births = household.babies.filter { child == nil || $0.id == child }.compactMap(\.birthDate)
        if shown >= limit, let born = births.min() { return "Born \(born.formatted(date: .abbreviated, time: .omitted))" }
        return shown >= limit ? "Since \(first.formatted(date: .abbreviated, time: .omitted))" : "Loading earlier days…"
    }

    /// How far back the rows go: the child's birth (the earliest among everyone shown), else a year.
    private var limit: Int {
        let births = household.babies.filter { child == nil || $0.id == child }.compactMap(\.birthDate)
        guard let born = births.min() else { return 366 }
        let days = cal.dateComponents([.day], from: cal.startOfDay(for: born), to: cal.startOfDay(for: now)).day ?? 0
        return max(1, min(3 * 366, days + 1))
    }

    var body: some View {
        let today = cal.startOfDay(for: now)
        let shown = min(count, limit)
        Section {
            ForEach(0..<shown, id: \.self) { i in
                let day = cal.date(byAdding: .day, value: -i, to: today) ?? today
                DayRibbonRow(day: day, now: now, isToday: i == 0, marks: DayMarks.marks(log: log, child: child, dayStart: day, now: now),
                             night: (household.nightStart, household.nightEnd)) { id in
                    if let e = log.all.first(where: { $0.id == id }) { onSelect(e) }
                }
                .listRowInsets(EdgeInsets(top: 0, leading: 12, bottom: 0, trailing: 12))
                // Infinite scroll: near the end, add three more weeks (up to the birth date).
                .onAppear { if i >= shown - 5 && count < limit { count = min(limit, count + 21) } }
            }
            Text(endText(shown: shown, today: today))
                .font(.footnote).foregroundStyle(.secondary)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
        } header: {
            VStack(alignment: .trailing, spacing: 2) {
                if log.sessions.contains(where: { $0.kind == .breast && (child == nil || $0.babyId == child) }) {
                    HStack(spacing: 8) {
                        sideKey(NursingSides.left, "Left"); sideKey(NursingSides.right, "Right")
                    }
                    .textCase(nil)
                }
                HourAxis()
            }
            .padding(.horizontal, -8)
        }
        .onReceive(tick) { now = $0 }
    }

    /// Nursing's side colors, over the ribbons.
    private func sideKey(_ color: Color, _ label: String) -> some View {
        HStack(spacing: 3) {
            RoundedRectangle(cornerRadius: 2).fill(color).frame(width: 12, height: 6)
            Text(label).font(.system(size: 10)).foregroundStyle(.secondary)
        }
    }
}

/// The marks on one day's ribbon, by clock time (0 to 1 across the day).
enum DayMarks {
    struct Mark { enum Kind { case sleep, feed, diaper, nursing }; let kind: Kind; let from: Double; let to: Double; let event: UUID?; var symbol: String? = nil; var parts: [SidePart] = [] }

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
            out.append(Mark(kind: .sleep, from: frac(max(start, dayStart), in: dayStart), to: frac(min(end, next), in: dayStart), event: s.startEvent, symbol: "moon.fill"))
        }
        let byId = Dictionary(log.all.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        for s in sessions where s.kind == .breast {
            let parts = NursingSides.parts(s, byId: byId, now: now, dayStart: dayStart, next: next) { frac($0, in: dayStart, calendar: cal) }
            if let a = parts.first, let b = parts.last { out.append(Mark(kind: .nursing, from: a.from, to: b.to, event: s.startEvent, parts: parts)) }
        }
        for s in sessions where s.kind != .sleep && s.anchor >= dayStart && s.anchor < next {
            let f = frac(s.anchor, in: dayStart)
            out.append(Mark(kind: .feed, from: f, to: f, event: s.startEvent ?? s.endEvent, symbol: s.kind == .breast ? "heart.fill" : "waterbottle.fill"))
        }
        for e in log.counted where (child == nil || e.babyId == child) && (e.type == "diaper" || e.type == "feed.solids")
            && e.occurredAt >= dayStart && e.occurredAt < next {
            let f = frac(e.occurredAt, in: dayStart)
            out.append(Mark(kind: e.type == "diaper" ? .diaper : .feed, from: f, to: f, event: e.id, symbol: e.type == "diaper" ? "humidity.fill" : "fork.knife"))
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
                let firstOfMonth = Calendar.current.component(.day, from: day) == 1
                Text(firstOfMonth ? day.formatted(.dateTime.month(.abbreviated)) : day.formatted(.dateTime.weekday(.abbreviated)))
                    .font(.system(size: 10, weight: firstOfMonth ? .semibold : .regular))
                    .foregroundStyle(firstOfMonth ? Theme.accent : .secondary)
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
                            SleepBar(width: max(3, (m.to - m.from) * w), symbol: m.symbol).offset(x: m.from * w)
                        case .nursing:
                            ForEach(Array(m.parts.enumerated()), id: \.offset) { _, p in
                                NursingStrip(part: p, width: w).offset(x: p.from * w, y: 4)
                            }
                        case .feed:
                            RibbonIcon(symbol: m.symbol, color: Theme.feed).offset(x: RibbonIcon.x(m.from, in: w), y: -8)
                        case .diaper:
                            RibbonIcon(symbol: m.symbol, color: Theme.diaper).offset(x: RibbonIcon.x(m.from, in: w), y: 8)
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
                    let points = marks.filter { $0.kind != .sleep && $0.kind != .nursing }
                    if let hit = points.min(by: { abs($0.from - x) < abs($1.from - x) }), abs(hit.from - x) * w < 12, let id = hit.event {
                        onSelect(id)
                    } else if let bar = marks.first(where: { ($0.kind == .sleep || $0.kind == .nursing) && x >= $0.from && x <= $0.to }), let id = bar.event {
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
