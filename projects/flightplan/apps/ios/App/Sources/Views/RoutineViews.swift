import SwiftUI

/// The weekly shape at a glance: one column per weekday, bands for each window.
struct RoutineWeekChart: View {
  var routine: Routine
  private let from = 6.0, to = 23.0

  var body: some View {
    VStack(spacing: 6) {
      HStack(alignment: .top, spacing: 4) {
        VStack(alignment: .trailing, spacing: 0) {
          ForEach([6, 9, 12, 15, 18, 21], id: \.self) { h in
            Text("\(h)").font(.system(size: 8).monospacedDigit()).foregroundStyle(.secondary).frame(height: 30, alignment: .top)
          }
        }
        .frame(width: 14)
        ForEach(1...7, id: \.self) { d in
          VStack(spacing: 3) {
            GeometryReader { g in
              let h = g.size.height
              ZStack(alignment: .top) {
                RoundedRectangle(cornerRadius: 4).fill(Color.secondary.opacity(0.08))
                band(routine.day_start, routine.quiet_start, h, g.size.width).fill(Color.secondary.opacity(0.08))
                ForEach(Array(routine.windows.filter { $0.days.contains(d) }.enumerated()), id: \.offset) { _, w in
                  band(w.start, w.end, h, g.size.width).fill(color(w.kind).opacity(w.kind == "life" || w.kind == "no_agents" ? 0.35 : 0.55))
                }
              }
              .clipShape(RoundedRectangle(cornerRadius: 4))
            }
            .frame(height: 180)
            Text(Fmt.weekdayNames[d].prefix(1)).font(.caption2).foregroundStyle(.secondary)
          }
        }
      }
      HStack(spacing: 10) {
        ForEach(["focus", "review", "launch", "life"], id: \.self) { k in
          HStack(spacing: 3) { RoundedRectangle(cornerRadius: 2).fill(color(k).opacity(0.6)).frame(width: 9, height: 9); Text(k.capitalized) }
        }
      }
      .font(.caption2).foregroundStyle(.secondary)
    }
    .padding(.vertical, 6)
  }

  func minutes(_ s: String) -> Double { let p = s.split(separator: ":").compactMap { Double($0) }; return p.count == 2 ? p[0] * 60 + p[1] : 0 }
  func band(_ a: String, _ b: String, _ h: CGFloat, _ w: CGFloat) -> Path {
    let y0 = max(0, (minutes(a) / 60 - from) / (to - from)) * h, y1 = min(1, (minutes(b) / 60 - from) / (to - from)) * h
    return Path(roundedRect: CGRect(x: 0, y: y0, width: w, height: max(2, y1 - y0)), cornerRadius: 3)
  }
  func color(_ k: String) -> Color {
    switch k { case "focus": return Theme.agent; case "review": return .teal; case "launch": return .indigo; default: return .gray }
  }
}

struct WindowRow: View {
  var w: RoutineWindow
  var body: some View {
    HStack {
      VStack(alignment: .leading, spacing: 2) {
        Text(w.label ?? w.kind.capitalized)
        Text("\(w.kind == "no_agents" ? "No agents" : w.kind.capitalized) · \(Fmt.days(w.days))").font(.caption).foregroundStyle(.secondary)
      }
      Spacer()
      Text("\(w.start)–\(w.end)").font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
    }
  }
}

struct RoutineDraftView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var space: String
  var draft: Routine

  var body: some View {
    let current = model.states[space]?.routine
    List {
      Section {
        VStack(alignment: .leading, spacing: 4) {
          Text("From \(draft.proposed_by_name)").font(.caption).foregroundStyle(.secondary)
          if let w = draft.why { Text(w).font(.callout) }
        }
      }
      Section("Proposed week") { RoutineWeekChart(routine: draft) }
      Section("Limits") {
        compare("Agents may book", Fmt.mins(draft.daily_cap_min), current.map { Fmt.mins($0.daily_cap_min) })
        compare("Day starts", draft.day_start, current?.day_start)
        compare("Quiet from", draft.quiet_start, current?.quiet_start)
      }
      Section("Windows") { ForEach(Array(draft.windows.enumerated()), id: \.offset) { _, w in WindowRow(w: w) } }
      if let n = draft.notes, !n.isEmpty { Section("Your preferences, for planners") { Text(n) } }
      Section {
        Button { Task { await model.act(space, "POST", "/api/routine/\(draft.id)/accept", done: "Routine accepted"); dismiss() } } label: {
          HStack { Spacer(); Text("Accept routine").bold(); Spacer() }
        }
        Button(role: .destructive) { Task { await model.act(space, "POST", "/api/routine/\(draft.id)/reject"); dismiss() } } label: {
          HStack { Spacer(); Text("Reject"); Spacer() }
        }
      } footer: { Text("Plans from tomorrow on follow the accepted routine.") }
    }
    .navigationTitle("Proposed routine")
    .navigationBarTitleDisplayMode(.inline)
  }

  func compare(_ label: String, _ new: String, _ old: String?) -> some View {
    HStack {
      Text(label)
      Spacer()
      if let old, old != new { Text(old).strikethrough().foregroundStyle(.secondary) }
      Text(new).bold()
    }
  }
}

struct RoutineView: View {
  @Environment(AppModel.self) private var model
  var space: String
  @State private var cap = 180
  @State private var dayStart = Date()
  @State private var quiet = Date()
  @State private var loaded = false

  var body: some View {
    if let r = model.states[space]?.routine {
      List {
        Section { RoutineWeekChart(routine: r) }
        Section {
          Stepper("Agents may book \(Fmt.mins(cap)) a day", value: $cap, in: 0...720, step: 15)
          DatePicker("Day starts", selection: $dayStart, displayedComponents: .hourAndMinute)
          DatePicker("Quiet from", selection: $quiet, displayedComponents: .hourAndMinute)
          if changed(r) {
            Button("Save") { Task { await save(r, windows: r.windows) } }.bold()
          }
        } header: { Text("Limits") } footer: {
          Text("No focus or review after quiet hours start; a short launch block is fine until 23:00.")
        }
        Section {
          ForEach(Array(r.windows.enumerated()), id: \.offset) { _, w in WindowRow(w: w) }
            .onDelete { idx in
              var ws = r.windows
              ws.remove(atOffsets: idx)
              Task { await save(r, windows: ws) }
            }
        } header: { Text("Windows") } footer: {
          Text("Agents place focus, review and launch blocks inside these windows, and never inside life time.")
        }
        if let n = r.notes, !n.isEmpty { Section("Preferences for planners") { Text(n) } }
        Section {
          LabeledContent("Set by", value: r.proposed_by_name)
          LabeledContent("Since", value: r.created_at.formatted(date: .abbreviated, time: .shortened))
        }
      }
      .navigationTitle("Weekly routine")
      .onAppear {
        guard !loaded else { return }
        loaded = true
        cap = r.daily_cap_min
        dayStart = time(r.day_start)
        quiet = time(r.quiet_start)
      }
    }
  }

  func time(_ s: String) -> Date {
    let p = s.split(separator: ":").compactMap { Int($0) }
    return Calendar.current.date(bySettingHour: p.first ?? 9, minute: p.last ?? 0, second: 0, of: Date())!
  }
  func hhmm(_ d: Date) -> String { String(format: "%02d:%02d", Calendar.current.component(.hour, from: d), Calendar.current.component(.minute, from: d)) }
  func changed(_ r: Routine) -> Bool { cap != r.daily_cap_min || hhmm(dayStart) != r.day_start || hhmm(quiet) != r.quiet_start }

  func save(_ r: Routine, windows: [RoutineWindow]) async {
    let ws: [[String: Any]] = windows.map { w in
      var o: [String: Any] = ["kind": w.kind, "days": w.days, "start": w.start, "end": w.end]
      if let l = w.label { o["label"] = l }
      return o
    }
    await model.act(space, "PUT", "/api/routine", ["windows": ws, "daily_cap_min": cap, "day_start": hhmm(dayStart), "quiet_start": hhmm(quiet)], done: "Routine saved")
  }
}
