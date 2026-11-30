import SwiftUI

/// Home: Now, Up next, Agents. Plain iOS; agent-placed rows have a dashed edge and a reason.
struct TodayView: View {
  @Environment(AppModel.self) private var model
  @Binding var tab: Tab
  @Binding var showSpaces: Bool
  @Binding var showSettings: Bool
  @State private var selected: CalItem?
  @State private var selectedRun: InSpace<Run>?

  var body: some View {
    NavigationStack {
      TimelineView(.periodic(from: .now, by: 60)) { ctx in
        let now = ctx.date
        let today = model.calItems(from: now.startOfDay, to: now.startOfDay.adding(days: 1))
        let current = today.filter { !$0.allDay && $0.start <= now && $0.end > now }
        let next = today.filter { !$0.allDay && $0.start > now }
        let allDay = today.filter(\.allDay)
        List {
          SpaceErrors()
          ForEach(model.draftPlans.filter { $0.item.day == now.dayKey || $0.item.day == now.adding(days: 1).dayKey }) { p in
            Section {
              NavigationLink { PlanDraftView(plan: p) } label: {
                Label {
                  VStack(alignment: .leading, spacing: 2) {
                    Text(p.item.day == now.dayKey ? "Today's plan is ready" : "Tomorrow's plan is ready").font(.headline)
                    Text("\(p.item.placed_by_name) · \(p.item.blocks.count) blocks · tap to review").font(.caption).foregroundStyle(.secondary)
                  }
                } icon: { Image(systemName: "sparkles").foregroundStyle(Theme.agent) }
              }
            }
          }
          Section("Now") {
            if current.isEmpty {
              let free = next.first.map { "Free until \(Fmt.time($0.start))" } ?? "Free for the rest of the day"
              EmptyRow(text: free, icon: "sun.max")
            }
            ForEach(current) { c in
              Button { selected = c } label: { NowRow(item: c, now: now) }.tint(.primary)
            }
          }
          if !allDay.isEmpty {
            Section("All day") {
              ForEach(allDay) { c in Button { selected = c } label: { TimeRow(item: c) }.tint(.primary) }
            }
          }
          Section("Up next") {
            if next.isEmpty { EmptyRow(text: "Nothing else today") }
            ForEach(next.prefix(8)) { c in
              Button { selected = c } label: { TimeRow(item: c) }.tint(.primary)
            }
          }
          Section {
            if model.activeRuns.isEmpty { EmptyRow(text: "No agents running", icon: "moon.zzz") }
            ForEach(model.activeRuns) { r in
              Button { selectedRun = r } label: { RunRow(run: r.item) }.tint(.primary)
            }
          } header: {
            let waiting = model.activeRuns.filter(\.item.isWaiting).count
            Text("Agents · \(model.activeRuns.count) running" + (waiting > 0 ? " · \(waiting) waiting" : ""))
          }
          let pending = model.pendingLandings
          if !pending.isEmpty {
            Section("To review") {
              Button { tab = .review } label: {
                HStack {
                  Label("\(pending.count) landing\(pending.count == 1 ? "" : "s")", systemImage: "tray.full")
                  Spacer()
                  Text("skim \(pending.reduce(0) { $0 + $1.item.skim.min }) min").foregroundStyle(.secondary)
                  Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary)
                }
              }.tint(.primary)
            }
          }
          Section {} footer: { Text(footer(now)).frame(maxWidth: .infinity) }
        }
        .listStyle(.insetGrouped)
      }
      .navigationTitle("Today")
      .subtitle(Date().formatted(.dateTime.weekday(.wide).month(.abbreviated).day()))
      .toolbar {
        ToolbarItem(placement: .topBarTrailing) { SpaceButton(show: $showSpaces) }
        ToolbarItem(placement: .topBarTrailing) {
          Button { showSettings = true } label: { Image(systemName: "gearshape") }.accessibilityLabel("Settings")
        }
      }
      .refreshable { await model.refresh() }
      .sheet(item: $selected) { ItemSheet(item: $0) }
      .sheet(item: $selectedRun) { RunSheet(run: $0) }
    }
  }

  func footer(_ now: Date) -> String {
    let b = model.booked(on: now)
    var s = "\(b.booked) of \(b.cap) min booked by agents"
    if let p = model.acceptedPlans.first(where: { $0.item.day == now.dayKey }), let t = p.item.decided_at {
      s += " · plan accepted \(Fmt.time(t))"
    }
    return s
  }
}

struct NowRow: View {
  var item: CalItem
  var now: Date
  var body: some View {
    HStack(spacing: 10) {
      Group { if item.isAgent { AgentEdge() } else { SolidEdge(color: item.color) } }.frame(height: 52)
      VStack(alignment: .leading, spacing: 4) {
        Text(item.title).font(.headline)
        let left = Int(item.end.timeIntervalSince(now) / 60)
        Text("Until \(Fmt.time(item.end)) · \(Fmt.mins(max(0, left))) left" + (item.isAgent ? " · placed by \(item.placedBy ?? "Planner")" : ""))
          .font(.caption).foregroundStyle(.secondary)
        Bar(value: now.timeIntervalSince(item.start) / max(60, item.end.timeIntervalSince(item.start)), tint: item.isAgent ? Theme.agent : item.color)
      }
    }
    .padding(.vertical, 4)
  }
}

extension View {
  /// The date under the large title (iOS 26); older systems show the title alone.
  @ViewBuilder func subtitle(_ text: String) -> some View {
    if #available(iOS 26.0, *) { navigationSubtitle(text) } else { self }
  }
}
