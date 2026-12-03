import HeadwayKit
import SwiftUI

struct PlannerLaunch: Identifiable, Hashable {
    let id = UUID()
    let from: String
    let to: String
    let day: ServiceDay
    let hour: Int
    let subtitle: String?
}

/// Proposal C: Time-Window Planner sheet for checking Caltrain's static weekday/weekend timetable.
struct TimetablePlannerView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    enum Anchor: String, CaseIterable, Identifiable {
        case dep = "Leave after"
        case arr = "Arrive by"
        var id: String { rawValue }
    }

    @State private var fromId: String
    @State private var toId: String
    @State private var day: ServiceDay
    @State private var anchor: Anchor = .dep
    @State private var hour: Int
    @State private var schedule: StaticSchedule?
    @State private var loading = false
    @State private var error: String?
    private let subtitle: String?

    init(initial: PlannerLaunch) {
        _fromId = State(initialValue: initial.from)
        _toId = State(initialValue: initial.to)
        _day = State(initialValue: initial.day)
        _hour = State(initialValue: min(24, max(5, initial.hour)))
        subtitle = initial.subtitle
    }

    private var allTrains: [StaticScheduleTrain] { schedule?.trains ?? [] }

    private var matchingTrains: [StaticScheduleTrain] {
        let targetMin = hour * 60
        switch anchor {
        case .dep:
            return Array(allTrains.filter { $0.depMin >= targetMin }.prefix(10))
        case .arr:
            return Array(allTrains.filter { $0.arrMin <= targetMin }.suffix(10).reversed())
        }
    }

    private var hourBuckets: [(hour: Int, trains: [StaticScheduleTrain])] {
        (5...24).map { h in
            let list = allTrains.filter { t in
                let ref = anchor == .dep ? t.depMin : t.arrMin
                let bucket = min(24, max(5, ref / 60))
                return bucket == h
            }
            return (h, list)
        }
    }

    private func stationName(for id: String) -> String {
        model.stations.first(where: { $0.id == id })?.name ?? id
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Service day", selection: $day) {
                        ForEach(ServiceDay.allCases) { d in
                            Text(d.title).tag(d)
                        }
                    }
                    .pickerStyle(.segmented)
                    .padding(.vertical, 2)

                    HStack(spacing: 8) {
                        Menu {
                            Picker("From", selection: $fromId) {
                                ForEach(model.stations) { s in Text(s.name).tag(s.id) }
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Text(stationName(for: fromId))
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.caption2.weight(.semibold))
                            }
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(Color.accentColor)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("From station: \(stationName(for: fromId))")

                        Button {
                            let tmp = fromId
                            fromId = toId
                            toId = tmp
                        } label: {
                            Image(systemName: "arrow.left.arrow.right")
                                .font(.footnote.weight(.semibold))
                                .foregroundStyle(Color.accentColor)
                                .frame(width: 30, height: 30)
                                .background(Color.accentColor.opacity(0.14), in: Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Swap stations")

                        Menu {
                            Picker("To", selection: $toId) {
                                ForEach(model.stations) { s in Text(s.name).tag(s.id) }
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Text(stationName(for: toId))
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.caption2.weight(.semibold))
                            }
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(Color.accentColor)
                            .frame(maxWidth: .infinity, alignment: .trailing)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("To station: \(stationName(for: toId))")
                    }
                    .padding(.vertical, 2)

                    HStack(spacing: 10) {
                        Picker("Filter", selection: $anchor) {
                            ForEach(Anchor.allCases) { a in Text(a.rawValue).tag(a) }
                        }
                        .pickerStyle(.segmented)

                        Menu {
                            Picker("Hour", selection: $hour) {
                                ForEach(5...24, id: \.self) { h in
                                    Text(Self.formatHourLong(h)).tag(h)
                                }
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Text(Self.formatHourLong(hour))
                                    .monospacedDigit()
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.caption2.weight(.semibold))
                            }
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.primary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(Color(.tertiarySystemFill), in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .fixedSize()
                        .accessibilityLabel("Time: \(Self.formatHourLong(hour))")
                    }
                    .padding(.vertical, 2)
                } header: {
                    if let subtitle {
                        Text(subtitle).textCase(nil)
                    }
                }

                if !allTrains.isEmpty {
                    Section {
                        DensityChartView(buckets: hourBuckets, selectedHour: $hour)
                    } header: {
                        HStack(spacing: 8) {
                            Text("Trains per hour")
                                .lineLimit(1)
                            Spacer(minLength: 4)
                            HStack(spacing: 6) {
                                Label("EXP", systemImage: "circle.fill").foregroundStyle(.red)
                                Label("LTD", systemImage: "circle.fill").foregroundStyle(.orange)
                                Label("LOC", systemImage: "circle.fill").foregroundStyle(Color.accentColor)
                            }
                            .font(.caption2.weight(.semibold))
                            .labelStyle(.titleAndIcon)
                            .fixedSize()
                        }
                        .textCase(nil)
                    }
                }

                Section {
                    if loading && schedule == nil {
                        HStack {
                            Spacer()
                            ProgressView()
                            Spacer()
                        }
                        .padding(.vertical, 12)
                    } else if let error {
                        Text(error).font(.footnote).foregroundStyle(.red)
                    } else if fromId == toId {
                        Text("Pick two different stations above.")
                            .foregroundStyle(.secondary)
                    } else if matchingTrains.isEmpty {
                        Text("No trains in this time window. Tap another hour bar above.")
                            .foregroundStyle(.secondary)
                    } else {
                        let maxDur = max(allTrains.map(\.durationMin).max() ?? 1, 1)
                        let minDur = allTrains.map(\.durationMin).min() ?? 0
                        ForEach(matchingTrains) { t in
                            PlannerTrainRow(train: t, maxDuration: maxDur, isFastest: t.durationMin == minDur)
                        }
                    }
                } header: {
                    if !allTrains.isEmpty {
                        HStack {
                            Text(anchor == .dep ? "Departing after \(Self.formatMin(hour * 60))" : "Arriving by \(Self.formatMin(hour * 60))")
                            Spacer()
                            Text("\(matchingTrains.count) of \(allTrains.count)")
                                .font(.caption.monospacedDigit())
                        }
                        .textCase(nil)
                    }
                } footer: {
                    if let s = schedule {
                        Text("Static Caltrain schedule (valid \(Self.formatFeedDate(s.feedStart)) – \(Self.formatFeedDate(s.feedEnd))). Times in Pacific.")
                    }
                }
            }
            .navigationTitle("Plan a Trip")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .task(id: "\(fromId)>\(toId):\(day.rawValue)") {
                await load()
            }
        }
    }

    private func load() async {
        guard fromId != toId else { schedule = nil; error = nil; return }
        loading = true
        error = nil
        do {
            schedule = try await model.backend.timetable(from: fromId, to: toId, day: day)
        } catch {
            self.error = error.localizedDescription
        }
        loading = false
    }

    static func formatMin(_ mins: Int) -> String {
        let m = ((mins % 1440) + 1440) % 1440
        let h24 = m / 60
        let mm = m % 60
        let h12 = h24 % 12 == 0 ? 12 : h24 % 12
        return String(format: "%d:%02d%@", h12, mm, h24 >= 12 ? "p" : "a")
    }

    static func formatHourLong(_ h: Int) -> String {
        if h == 24 { return "12:00a" }
        let h12 = h % 12 == 0 ? 12 : h % 12
        return "\(h12):00\(h >= 12 ? "p" : "a")"
    }

    static func formatDuration(_ d: Int) -> String {
        d >= 60 ? "\(d / 60)h \(d % 60)m" : "\(d)m"
    }

    static func formatFeedDate(_ s: String) -> String {
        guard s.count == 8 else { return s }
        let y = s.prefix(4), m = s.dropFirst(4).prefix(2), d = s.suffix(2)
        return "\(y)-\(m)-\(d)"
    }
}

private struct DensityChartView: View {
    let buckets: [(hour: Int, trains: [StaticScheduleTrain])]
    @Binding var selectedHour: Int

    var body: some View {
        HStack(alignment: .bottom, spacing: 2) {
            ForEach(buckets, id: \.hour) { b in
                let isSelected = b.hour == selectedHour
                Button {
                    selectedHour = b.hour
                } label: {
                    VStack(spacing: 3) {
                        Spacer(minLength: 0)
                        VStack(spacing: 1.5) {
                            ForEach(Array(b.trains.prefix(6).reversed().enumerated()), id: \.offset) { _, t in
                                RoundedRectangle(cornerRadius: 1.5)
                                    .fill(Self.color(for: t.kind))
                                    .frame(height: 6)
                            }
                        }
                        .frame(maxWidth: .infinity)
                        Text((b.hour % 3 == 0 || isSelected) ? Self.shortHour(b.hour) : "")
                            .font(.system(size: 8.5, weight: isSelected ? .bold : .regular).monospacedDigit())
                            .foregroundStyle(isSelected ? Color.accentColor : .secondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: 64)
                    .padding(.vertical, 3)
                    .background(isSelected ? Color.accentColor.opacity(0.14) : Color.clear, in: RoundedRectangle(cornerRadius: 5))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.vertical, 4)
    }

    private static func color(for kind: String) -> Color {
        switch kind {
        case "EXP": return .red
        case "LTD": return .orange
        case "SCC": return .blue
        default: return .accentColor.opacity(0.75)
        }
    }

    private static func shortHour(_ h: Int) -> String {
        if h == 24 { return "12a" }
        let h12 = h % 12 == 0 ? 12 : h % 12
        return "\(h12)\(h >= 12 ? "p" : "a")"
    }
}

private struct PlannerTrainRow: View {
    let train: StaticScheduleTrain
    let maxDuration: Int
    let isFastest: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline) {
                HStack(spacing: 5) {
                    Text(TimetablePlannerView.formatMin(train.depMin))
                        .font(.headline.monospacedDigit())
                    Text("→ \(TimetablePlannerView.formatMin(train.arrMin))")
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Text(TimetablePlannerView.formatDuration(train.durationMin) + (isFastest ? " · Fastest" : ""))
                    .font(.caption.weight(isFastest ? .bold : .medium).monospacedDigit())
                    .padding(.horizontal, 7).padding(.vertical, 2)
                    .background(isFastest ? Color.accentColor.opacity(0.15) : Color.secondary.opacity(0.12), in: Capsule())
                    .foregroundStyle(isFastest ? Color.accentColor : .secondary)
            }

            HStack(spacing: 6) {
                Text(train.kind)
                    .font(.caption2.weight(.bold).monospaced())
                    .padding(.horizontal, 5).padding(.vertical, 1.5)
                    .background(badgeColor.opacity(0.15), in: RoundedRectangle(cornerRadius: 4))
                    .foregroundStyle(badgeColor)
                Text("#\(train.train)")
                    .font(.caption.monospaced())
                    .foregroundStyle(.secondary)
                Text("· \(train.stopsBetween == 0 ? "Nonstop" : "\(train.stopsBetween) stop\(train.stopsBetween == 1 ? "" : "s")")")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                if train.overtaken {
                    Spacer()
                    Text("Overtaken")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.orange)
                }
            }

            GeometryReader { geo in
                let fraction = min(1, max(0.12, CGFloat(train.durationMin) / CGFloat(maxDuration)))
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.secondary.opacity(0.14))
                    Capsule().fill(badgeColor).frame(width: geo.size.width * fraction)
                }
            }
            .frame(height: 5)
        }
        .padding(.vertical, 3)
    }

    private var badgeColor: Color {
        switch train.kind {
        case "EXP": return .red
        case "LTD": return .orange
        case "SCC": return .blue
        default: return .accentColor
        }
    }
}
