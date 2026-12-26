import LogCore
import SwiftUI

/// The 20 baby teeth as the spec lists them (`teething.tooth` options): the upper arch then the lower,
/// each from the child's right to their left, which is left to right for someone facing the child.
enum Teeth {
    struct Tooth: Identifiable, Hashable {
        let key: String
        let label: String
        let index: Int
        var id: String { key }
        var upper: Bool { index < 10 }
        /// central_incisor, lateral_incisor, canine, first_molar or second_molar
        var kind: String {
            for k in ["central_incisor", "lateral_incisor", "canine", "first_molar", "second_molar"] where key.hasSuffix(k) { return k }
            return "canine"
        }
    }

    static let all: [Tooth] = {
        let options = EventRegistry.shared.types.first { $0.id == "teething" }?.fields?.first { $0.key == "tooth" }?.options ?? []
        return options.enumerated().map { Tooth(key: $1.key, label: $1.label, index: $0) }
    }()

    static func tooth(_ key: String?) -> Tooth? { all.first { $0.key == key } }

    static func color(_ kind: String) -> Color {
        switch kind {
        case "central_incisor": return Color(red: 0.93, green: 0.42, blue: 0.38)
        case "lateral_incisor": return Color(red: 0.96, green: 0.62, blue: 0.30)
        case "canine": return Color(red: 0.90, green: 0.75, blue: 0.25)
        case "first_molar": return Color(red: 0.55, green: 0.76, blue: 0.36)
        default: return Color(red: 0.35, green: 0.68, blue: 0.75)
        }
    }

    enum State: Equatable { case none, coming(Date), erupted(Date) }

    /// Each tooth's state from a child's teething entries: came through on its first "erupted" entry
    /// (an entry naming a tooth without a stage counts as came through), else coming in.
    static func states(_ events: [LogEvent]) -> [String: State] {
        var out: [String: State] = [:]
        for e in events.sorted(by: { $0.occurredAt < $1.occurredAt }) where e.type == "teething" {
            guard let key = e.string("tooth") else { continue }
            let erupted = (e.string("stage") ?? "erupted") == "erupted"
            switch out[key] {
            case .erupted: continue
            default: out[key] = erupted ? .erupted(e.occurredAt) : .coming(e.occurredAt)
            }
        }
        return out
    }

    /// "1y 2m 30d (week 66)": the child's age on that day.
    static func age(at date: Date, birth: Date?) -> String? {
        guard let birth, date >= birth else { return nil }
        let c = Calendar.current.dateComponents([.year, .month, .day], from: birth, to: date)
        let days = Calendar.current.dateComponents([.day], from: birth, to: date).day ?? 0
        var parts: [String] = []
        if let y = c.year, y > 0 { parts.append("\(y)y") }
        if let m = c.month, m > 0 || !parts.isEmpty { parts.append("\(m)m") }
        parts.append("\(c.day ?? 0)d")
        return parts.joined(separator: " ") + " (week \(days / 7 + 1))"
    }
}

/// The two arches drawn as an oval of teeth: came through is filled, coming in is outlined in the
/// tooth's colour, the rest are dashed. Tapping a tooth selects it when `selected` is bound.
struct ToothChart: View {
    let states: [String: Teeth.State]
    var selected: Binding<String?>? = nil
    var size: CGSize = CGSize(width: 230, height: 236)

    var body: some View {
        ZStack {
            ForEach(Teeth.all) { t in
                let p = position(t)
                let dims = dims(t)
                toothShape(t, dims: dims)
                    .rotationEffect(.radians(p.angle))
                    .position(x: p.point.x, y: p.point.y)
                    .onTapGesture { selected?.wrappedValue = selected?.wrappedValue == t.key ? nil : t.key }
                    .accessibilityElement()
                    .accessibilityLabel(t.label)
                    .accessibilityValue(stateText(states[t.key] ?? .none))
                    .accessibilityAddTraits(selected?.wrappedValue == t.key ? [.isButton, .isSelected] : .isButton)
                    .accessibilityIdentifier("tooth-\(t.key)")
            }
            VStack(spacing: 2) {
                Text("Upper").font(.caption2.weight(.semibold))
                Spacer().frame(height: 6)
                Text("Lower").font(.caption2.weight(.semibold))
            }
            .foregroundStyle(.tertiary)
            .accessibilityHidden(true)
        }
        .frame(width: size.width, height: size.height)
    }

    private func stateText(_ s: Teeth.State) -> String {
        switch s {
        case .none: return "not yet"
        case .coming: return "coming in"
        case .erupted(let d): return "came through \(d.formatted(date: .abbreviated, time: .omitted))"
        }
    }

    @ViewBuilder private func toothShape(_ t: Teeth.Tooth, dims: CGSize) -> some View {
        let color = Teeth.color(t.kind)
        let shape = RoundedRectangle(cornerRadius: min(dims.width, dims.height) * 0.45, style: .continuous)
        let isSelected = selected?.wrappedValue == t.key
        ZStack {
            switch states[t.key] ?? .none {
            case .erupted:
                shape.fill(color)
            case .coming:
                shape.fill(color.opacity(0.18))
                shape.strokeBorder(color, lineWidth: 2)
            case .none:
                shape.strokeBorder(Color.secondary.opacity(0.45), style: StrokeStyle(lineWidth: 1.2, dash: [3, 2.5]))
            }
            if isSelected {
                shape.inset(by: -4).strokeBorder(Theme.accent, lineWidth: 2.5)
            }
        }
        .frame(width: dims.width, height: dims.height)
        .contentShape(Rectangle().inset(by: -6))
    }

    private func dims(_ t: Teeth.Tooth) -> CGSize {
        let s = size.width / 220
        switch t.kind {
        case "second_molar": return CGSize(width: 27 * s, height: 24 * s)
        case "first_molar": return CGSize(width: 24 * s, height: 21 * s)
        case "canine": return CGSize(width: 18 * s, height: 19 * s)
        case "lateral_incisor": return CGSize(width: 17 * s, height: 18 * s)
        default: return CGSize(width: 19 * s, height: 18 * s)
        }
    }

    /// On an oval: each arch spans the half of it on its side, molars at the back (the middle of the
    /// chart's height), incisors at the front, with a gap between the arches.
    private func position(_ t: Teeth.Tooth) -> (point: CGPoint, angle: Double) {
        let i = Double(t.upper ? t.index : t.index - 10)
        let cx = size.width / 2, cy = size.height / 2
        let a = size.width / 2 - 16, b = size.height / 2 - 16
        let gap = size.height * 0.05
        // 0..9 sweep from the left back to the right back, more room for the bigger back teeth
        let phi = Double.pi * (0.97 - 0.94 * (i + 0.5) / 10)
        let x = cx + a * cos(phi)
        let dy = b * sin(phi) + gap
        let y = t.upper ? cy - dy : cy + dy
        // tangent to the oval, so teeth follow the arch
        let angle = t.upper ? -(Double.pi / 2 - phi) : (Double.pi / 2 - phi)
        return (CGPoint(x: x, y: y), angle)
    }
}

/// Teething: the tooth chart for the child being logged for. Tap a tooth, then say whether it's
/// coming in or came through (and when); below, the teeth that came through with the child's age then.
struct TeethingSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var selected: String?
    @State private var at = Date()
    @State private var note = ""
    @State private var babyId: UUID?

    private var baby: Baby? { babyId.flatMap { model.household.baby($0) } ?? model.targetBabies.first ?? model.household.babies.first }
    private var events: [LogEvent] {
        guard let id = baby?.id else { return [] }
        return model.logs[id]?.effective.filter { $0.type == "teething" } ?? []
    }

    var body: some View {
        let states = Teeth.states(events)
        let erupted = Teeth.all.compactMap { t -> (Teeth.Tooth, Date)? in
            if case .erupted(let d) = states[t.key] { return (t, d) } else { return nil }
        }.sorted { $0.1 > $1.1 }
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if model.targetBabies.count > 1 {
                        Picker("Child", selection: Binding { baby?.id } set: { babyId = $0; selected = nil }) {
                            ForEach(model.targetBabies) { Text($0.name).tag(Optional($0.id)) }
                        }
                        .pickerStyle(.segmented)
                    }
                    card {
                        HStack {
                            Text("\(erupted.count) of 20 teeth").font(.headline)
                            Spacer()
                            legend
                        }
                        ToothChart(states: states, selected: $selected)
                            .frame(maxWidth: .infinity)
                        Text(selected == nil ? "Tap a tooth to log it." : "")
                            .font(.footnote).foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity)
                            .opacity(selected == nil ? 1 : 0)
                    }
                    if let t = Teeth.tooth(selected) {
                        toothCard(t, state: states[t.key] ?? .none)
                    } else {
                        signsCard
                    }
                    if !erupted.isEmpty {
                        card {
                            Text("Came through").font(.headline)
                            ForEach(erupted, id: \.0.key) { t, d in
                                Button { selected = t.key } label: {
                                    HStack(spacing: 10) {
                                        RoundedRectangle(cornerRadius: 4).fill(Teeth.color(t.kind)).frame(width: 14, height: 14)
                                        VStack(alignment: .leading, spacing: 1) {
                                            Text(t.label).font(.subheadline)
                                            Text(Teeth.age(at: d, birth: baby?.birthDate) ?? d.formatted(date: .abbreviated, time: .omitted))
                                                .font(.caption).foregroundStyle(.secondary)
                                        }
                                        Spacer()
                                        Text(d.formatted(date: .abbreviated, time: .omitted)).font(.caption).foregroundStyle(.secondary)
                                    }
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                .padding()
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(baby.map { "\($0.name)'s teeth" } ?? "Teeth")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .onChange(of: selected) { at = Date(); note = "" }
        }
    }

    private var legend: some View {
        HStack(spacing: 10) {
            HStack(spacing: 4) { RoundedRectangle(cornerRadius: 3).fill(Color.secondary).frame(width: 10, height: 10); Text("Came through") }
            HStack(spacing: 4) { RoundedRectangle(cornerRadius: 3).strokeBorder(Color.secondary, lineWidth: 1.5).frame(width: 10, height: 10); Text("Coming") }
        }
        .font(.caption2).foregroundStyle(.secondary)
    }

    @ViewBuilder private func toothCard(_ t: Teeth.Tooth, state: Teeth.State) -> some View {
        card {
            HStack {
                RoundedRectangle(cornerRadius: 4).fill(Teeth.color(t.kind)).frame(width: 14, height: 14)
                Text(t.label).font(.headline)
                Spacer()
                Button { selected = nil } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
                    .accessibilityLabel("Close")
            }
            switch state {
            case .erupted(let d):
                Text("Came through \(d.formatted(date: .abbreviated, time: .omitted))" + (Teeth.age(at: d, birth: baby?.birthDate).map { " · \($0)" } ?? ""))
                    .font(.subheadline).foregroundStyle(.secondary)
            case .coming(let d):
                Text("Coming in since \(d.formatted(date: .abbreviated, time: .omitted))").font(.subheadline).foregroundStyle(.secondary)
            case .none:
                EmptyView()
            }
            if case .erupted = state {
                Button(role: .destructive) { remove(t) } label: { Label("Remove this tooth's entries", systemImage: "trash") }
                    .font(.subheadline)
            } else {
                DatePicker("When", selection: $at, in: (baby?.birthDate ?? .distantPast)...Date(), displayedComponents: .date)
                TextField("Signs or notes (optional)", text: $note)
                    .textFieldStyle(.roundedBorder)
                HStack {
                    if state == .none {
                        Button { log(t, "coming") } label: { Text("Coming in").frame(maxWidth: .infinity) }
                            .buttonStyle(.bordered)
                            .accessibilityIdentifier("toothComing")
                    }
                    Button { log(t, "erupted") } label: { Text("Came through").frame(maxWidth: .infinity) }
                        .buttonStyle(.borderedProminent)
                        .accessibilityIdentifier("toothErupted")
                }
                if case .coming = state {
                    Button(role: .destructive) { remove(t) } label: { Label("Remove this tooth's entries", systemImage: "trash") }
                        .font(.subheadline)
                }
            }
        }
    }

    /// No tooth picked: a teething day (sore gums, drooling) with optional notes.
    private var signsCard: some View {
        card {
            Text("Teething signs").font(.headline)
            TextField("Sore gums, drooling, chewing… (optional)", text: $note)
                .textFieldStyle(.roundedBorder)
            Button {
                let n = note.trimmingCharacters(in: .whitespaces)
                model.log("teething", n.isEmpty ? [:] : ["note": .string(n)], for: baby.map { [$0.id] })
                dismiss()
            } label: { Text("Log teething now").frame(maxWidth: .infinity) }
                .buttonStyle(.borderedProminent)
                .accessibilityIdentifier("teethingNow")
        }
    }

    private func log(_ t: Teeth.Tooth, _ stage: String) {
        var f: [String: FieldValue] = ["tooth": .string(t.key), "stage": .string(stage)]
        let n = note.trimmingCharacters(in: .whitespaces)
        if !n.isEmpty { f["note"] = .string(n) }
        // a date picked for an earlier day keeps today's time of day out of it: noon that day
        let day = Calendar.current.isDateInToday(at) ? Date() : Calendar.current.date(bySettingHour: 12, minute: 0, second: 0, of: at) ?? at
        model.log("teething", f, at: day, for: baby.map { [$0.id] })
        selected = nil
    }

    private func remove(_ t: Teeth.Tooth) {
        for e in events where e.string("tooth") == t.key { model.undo(e.id) }
        selected = nil
    }

    private func card<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 12) { content() }
            .padding()
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}
