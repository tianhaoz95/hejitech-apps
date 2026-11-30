import SwiftUI

/// Tapping something on the calendar: your entry opens the editor; an agent block shows why it's
/// there and lets you move or remove it.
struct ItemSheet: View {
  @Environment(AppModel.self) private var model
  var item: CalItem
  var body: some View {
    switch item.kind {
    case .entry:
      EntryEditor(spaceID: item.space, entry: model.entry(item), start: item.start)
    case .block:
      if let pid = item.draftPlan, let p = model.states[item.space]?.plans.first(where: { $0.id == pid }) {
        NavigationStack { PlanDraftView(plan: InSpace(space: item.space, item: p)) }
      } else if let b = model.block(item) { BlockSheet(space: item.space, block: b) } else { Text("Gone").padding() }
    case .busy:
      NavigationStack {
        List { Text("Time from \(model.space(item.space)?.name ?? "another space"). Its policy shows it here only as busy.") }
          .navigationTitle(Fmt.range(item.start, item.end)).navigationBarTitleDisplayMode(.inline)
      }
      .presentationDetents([.medium])
    }
  }
}

struct BlockSheet: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var space: String
  var block: Block
  @State private var start = Date()
  @State private var minutes = 30

  var body: some View {
    NavigationStack {
      List {
        Section {
          VStack(alignment: .leading, spacing: 6) {
            Label(block.kind.capitalized, systemImage: Theme.blockIcon(block.kind)).font(.caption.weight(.semibold)).foregroundStyle(Theme.agent)
            Text(block.title).font(.title3.weight(.semibold))
            Text(Fmt.range(block.start, block.end)).foregroundStyle(.secondary)
          }
        }
        Section("Why") {
          Text(block.why)
          Text("Placed by \(block.placed_by_name)").font(.caption).foregroundStyle(.secondary)
        }
        let refs = block.refs.compactMap { ref -> (String, String)? in
          if let l = model.landing(space, ref) { return (ref, "Landing: \(l.title)") }
          if let t = model.task(space, ref) { return (ref, "Task: \(t.title)") }
          return nil
        }
        if !refs.isEmpty {
          Section("For") {
            ForEach(refs, id: \.0) { r in
              if let l = model.landing(space, r.0) {
                NavigationLink(r.1) { LandingDetailView(ref: InSpace(space: space, item: l)) }
              } else { Text(r.1) }
            }
          }
        }
        Section("Move") {
          DatePicker("Start", selection: $start)
          Stepper("\(Fmt.mins(minutes))", value: $minutes, in: 5...240, step: 5)
          Button("Move block") {
            Task {
              await model.act(space, "PATCH", "/api/blocks/\(block.id)", ["start": start, "end": start.adding(minutes: minutes), "why": "Moved by you"], done: "Moved")
              dismiss()
            }
          }
          .disabled(start == block.start && minutes == Int(block.end.timeIntervalSince(block.start) / 60))
        }
        Section {
          Button("Remove from calendar", role: .destructive) {
            Task { await model.act(space, "DELETE", "/api/blocks/\(block.id)", done: "Removed"); dismiss() }
          }
        } footer: { Text("Agents re-plan around your changes; they never move your own entries.") }
      }
      .navigationTitle("Placed by agents")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
      .onAppear { start = block.start; minutes = Int(block.end.timeIntervalSince(block.start) / 60) }
    }
  }
}

struct EntryEditor: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var spaceID: String?
  var entry: Entry?
  var start: Date
  @State private var title = ""
  @State private var from = Date()
  @State private var to = Date()
  @State private var allDay = false
  @State private var category = "work"
  @State private var notes = ""
  @State private var space = ""

  var body: some View {
    NavigationStack {
      Form {
        Section {
          TextField("Title", text: $title)
          Picker("Kind", selection: $category) { Text("Work").tag("work"); Text("Life").tag("life") }.pickerStyle(.segmented)
        }
        Section {
          Toggle("All day", isOn: $allDay)
          DatePicker("Starts", selection: $from, displayedComponents: allDay ? .date : [.date, .hourAndMinute])
          DatePicker("Ends", selection: $to, in: from..., displayedComponents: allDay ? .date : [.date, .hourAndMinute])
        }
        if entry == nil && model.spaces.count > 1 {
          Picker("Space", selection: $space) { ForEach(model.spaces) { Text($0.name).tag($0.id) } }
        }
        Section {
          TextField("Notes", text: $notes, axis: .vertical).lineLimit(2...6)
        } footer: {
          Text(entry?.source != nil ? "Imported from your calendar \(entry?.source?.calendar ?? ""); edit it there." : "Yours. Agents see it only as busy time and never move it.")
        }
        if let e = entry, e.source == nil {
          Section {
            Button("Delete", role: .destructive) { Task { await model.act(spaceID ?? space, "DELETE", "/api/entries/\(e.id)"); dismiss() } }
          }
        }
      }
      .disabled(entry?.source != nil)
      .navigationTitle(entry == nil ? "New entry" : "Entry")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        if entry?.source == nil {
          ToolbarItem(placement: .confirmationAction) {
            Button(entry == nil ? "Add" : "Save") { Task { await save() } }
              .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
          }
        }
      }
      .onAppear(perform: load)
    }
  }

  func load() {
    space = spaceID ?? defaultSpace(model)
    if let e = entry {
      title = e.title; from = e.start; to = e.all_day ? e.end.adding(days: -1) : e.end; allDay = e.all_day; category = e.category; notes = e.notes ?? ""
    } else {
      from = start; to = start.adding(minutes: 60)
    }
  }

  func save() async {
    var s = from, e = to
    if allDay { s = from.startOfDay; e = to.startOfDay.adding(days: 1) }
    if e <= s { e = s.adding(minutes: 15) }
    let body: [String: Any] = ["title": title, "start": s, "end": e, "all_day": allDay, "category": category, "notes": notes]
    if let entry { await model.act(space, "PATCH", "/api/entries/\(entry.id)", body, done: "Saved") }
    else { await model.act(space, "POST", "/api/entries", body, done: "Added") }
    dismiss()
  }
}

struct RunSheet: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var run: InSpace<Run>
  var body: some View {
    let r = model.states[run.space]?.runs.first { $0.id == run.item.id } ?? run.item
    NavigationStack {
      List {
        Section {
          VStack(alignment: .leading, spacing: 6) {
            Text(r.agent_name).font(.caption).foregroundStyle(.secondary)
            Text(r.title).font(.title3.weight(.semibold))
            if r.status == "running" { Bar(value: r.progress, tint: Theme.agent) }
          }
        }
        if r.isWaiting {
          Section {
            Label(r.note ?? "Waiting on you", systemImage: "hand.raised.fill").foregroundStyle(Theme.waiting)
          } footer: { Text("Answer in \(r.agent_name)'s own app or terminal; Flightplan only shows that it's waiting.") }
        }
        Section {
          LabeledContent("Where", value: r.lane)
          LabeledContent("Started", value: r.started_at.formatted(date: .omitted, time: .shortened))
          LabeledContent(r.status == "running" ? "Expected" : "Ended", value: (r.ended_at ?? r.end).formatted(date: .abbreviated, time: .shortened))
          LabeledContent("Progress", value: "\(Int(r.progress * 100))%")
          LabeledContent("Last heard", value: Fmt.relative(r.last_heartbeat_at))
          LabeledContent("Status", value: r.status)
        }
        Section {
          if r.status == "running" {
            Button(r.cancel_requested ? "Stop requested" : "Ask it to stop", role: .destructive) {
              Task { await model.act(run.space, "POST", "/api/runs/\(r.id)/cancel", done: "The agent will see it on its next heartbeat") }
            }.disabled(r.cancel_requested)
          } else {
            Button("Dismiss") { Task { await model.act(run.space, "POST", "/api/runs/\(r.id)/dismiss"); dismiss() } }
          }
        }
      }
      .navigationTitle("Run")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
    }
    .presentationDetents([.medium, .large])
  }
}
