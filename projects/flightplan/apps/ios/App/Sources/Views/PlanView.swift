import SwiftUI

/// What agents propose for your time (day plans, your weekly routine, tasks) and what you've
/// asked of them.
struct PlanView: View {
  @Environment(AppModel.self) private var model
  @Binding var showSpaces: Bool
  @State private var newTask = false

  var body: some View {
    NavigationStack {
      let tasks = model.tasks
      List {
        SpaceErrors()
        let drafts = model.draftPlans
        if !drafts.isEmpty {
          Section("Plans to accept") {
            ForEach(drafts) { p in
              NavigationLink { PlanDraftView(plan: p) } label: { PlanRow(plan: p.item) }
            }
          }
        }
        ForEach(model.routineDrafts, id: \.draft.id) { d in
          Section("Weekly routine · proposed") {
            NavigationLink { RoutineDraftView(space: d.space, draft: d.draft) } label: {
              Label {
                VStack(alignment: .leading, spacing: 2) {
                  Text("\(d.draft.proposed_by_name) proposes a new routine").font(.headline)
                  Text(d.draft.why ?? "").font(.caption).foregroundStyle(.secondary).lineLimit(2)
                }
              } icon: { Image(systemName: "calendar.badge.clock").foregroundStyle(Theme.agent) }
            }
          }
        }
        let accepted = model.acceptedPlans.filter { $0.item.day >= Date().dayKey }.sorted { $0.item.day < $1.item.day }
        if !accepted.isEmpty {
          Section("Accepted") {
            ForEach(accepted) { p in
              NavigationLink { PlanDraftView(plan: p) } label: { PlanRow(plan: p.item) }
            }
          }
        }
        Section {
          ForEach(model.detailSpaces, id: \.self) { id in
            if let r = model.states[id]?.routine {
              NavigationLink { RoutineView(space: id) } label: {
                Label {
                  VStack(alignment: .leading, spacing: 2) {
                    Text(model.detailSpaces.count > 1 ? "Weekly routine · \(model.space(id)?.name ?? "")" : "Weekly routine")
                    Text("Agents may book \(Fmt.mins(r.daily_cap_min)) a day, \(r.day_start)–\(r.quiet_start)").font(.caption).foregroundStyle(.secondary)
                  }
                } icon: { Image(systemName: "repeat") }
              }
            }
          }
        } footer: {
          Text("To change it, talk it through with an agent: in Claude Code, run /mcp__flightplan__weekly_routine.")
        }
        let proposed = tasks.filter { $0.item.status == "proposed" }
        if !proposed.isEmpty {
          Section("Proposed by agents") {
            ForEach(proposed) { t in
              TaskRow(task: t)
                .swipeActions {
                  Button("Drop", role: .destructive) { Task { await model.act(t.space, "PATCH", "/api/tasks/\(t.item.id)", ["status": "dropped"]) } }
                  Button("Accept") { Task { await model.act(t.space, "PATCH", "/api/tasks/\(t.item.id)", ["status": "todo"], done: "Accepted") } }.tint(.green)
                }
            }
          }
        }
        let todo = tasks.filter { $0.item.status == "todo" }
        Section {
          if todo.isEmpty { EmptyRow(text: "Nothing queued") }
          ForEach(todo) { t in TaskRow(task: t) }
        } header: { Text("To do") } footer: {
          Text("Agents can pull a task (pull_task) only when you turn on \"Agent may start\".")
        }
        let active = tasks.filter { $0.item.status == "running" || $0.item.status == "review" }
        if !active.isEmpty {
          Section("With agents") { ForEach(active) { t in TaskRow(task: t) } }
        }
      }
      .navigationTitle("Plan")
      .toolbar {
        ToolbarItem(placement: .topBarTrailing) { SpaceButton(show: $showSpaces) }
        ToolbarItem(placement: .topBarTrailing) { Button { newTask = true } label: { Image(systemName: "plus") }.accessibilityLabel("New task") }
      }
      .refreshable { await model.refresh() }
      .sheet(isPresented: $newTask) { TaskEditor() }
    }
  }
}

struct PlanRow: View {
  var plan: Plan
  var body: some View {
    let day = Fmt.dayFromKey(plan.day) ?? Date()
    VStack(alignment: .leading, spacing: 3) {
      Text(day.isSameDay(Date()) ? "Today" : (day.isSameDay(Date().adding(days: 1)) ? "Tomorrow" : Fmt.dayTitle(day))).font(.headline)
      Text("\(plan.blocks.count) blocks · \(Fmt.mins(plan.blocks.reduce(0) { $0 + Int($1.end.timeIntervalSince($1.start) / 60) })) · \(plan.placed_by_name)")
        .font(.caption).foregroundStyle(.secondary)
      if let n = plan.note { Text(n).font(.caption).foregroundStyle(Theme.agent).lineLimit(2) }
    }
  }
}

struct PlanDraftView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var plan: InSpace<Plan>

  var body: some View {
    let p = model.states[plan.space]?.plans.first { $0.id == plan.item.id } ?? plan.item
    let day = Fmt.dayFromKey(p.day) ?? Date()
    let mine = model.calItems(from: day, to: day.adding(days: 1)).filter { !$0.allDay && ($0.kind != .block || p.status != "draft") }
    let proposed = p.status == "draft" ? p.blocks.enumerated().map { i, b in
      CalItem(id: "draft\(i)", space: plan.space, kind: .block, title: b.title, start: b.start, end: b.end, allDay: false, category: "work", blockKind: b.kind, why: b.why, placedBy: p.placed_by_name, color: Theme.agent)
    } : []
    List {
      Section {
        VStack(alignment: .leading, spacing: 4) {
          Text(Fmt.dayTitle(day)).font(.title3.weight(.semibold))
          Text("Planned by \(p.placed_by_name) · \(Fmt.relative(p.created_at))").font(.caption).foregroundStyle(.secondary)
          if let n = p.note { Text(n).font(.callout).foregroundStyle(Theme.agent).padding(.top, 2) }
        }
      }
      Section("Blocks") {
        ForEach(Array(p.blocks.enumerated()), id: \.offset) { _, b in
          HStack(spacing: 10) {
            Text(Fmt.time(b.start)).font(.subheadline.monospacedDigit()).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.75).frame(width: 72, alignment: .leading)
            AgentEdge().frame(height: 34)
            VStack(alignment: .leading, spacing: 2) {
              Label(b.title, systemImage: Theme.blockIcon(b.kind)).lineLimit(1)
              Text("\(Fmt.mins(Int(b.end.timeIntervalSince(b.start) / 60))) · \(b.why)").font(.caption).foregroundStyle(Theme.agent).lineLimit(2)
            }
          }
        }
      }
      if !p.warnings.isEmpty {
        Section("Notes") { ForEach(p.warnings, id: \.self) { Label($0, systemImage: "info.circle").font(.caption) } }
      }
      Section("The day") {
        DayGrid(day: day, items: mine + proposed, runs: [], windows: [], hourHeight: 34, fromHour: 7, toHour: 20, compact: true)
          .listRowInsets(EdgeInsets(top: 8, leading: 4, bottom: 8, trailing: 8))
      }
      Section {
        if p.status == "draft" {
          Button {
            Task { await model.act(plan.space, "POST", "/api/plans/\(p.id)/accept", done: "Plan accepted"); dismiss() }
          } label: { HStack { Spacer(); Text("Accept plan").bold(); Spacer() } }
          Button(role: .destructive) {
            Task { await model.act(plan.space, "POST", "/api/plans/\(p.id)/reject", done: "Plan rejected"); dismiss() }
          } label: { HStack { Spacer(); Text("Reject"); Spacer() } }
        } else if p.status == "accepted" {
          Button(role: .destructive) {
            Task { await model.act(plan.space, "POST", "/api/plans/\(p.id)/undo", done: "Plan undone"); dismiss() }
          } label: { HStack { Spacer(); Text("Undo this plan"); Spacer() } }
        }
      } footer: {
        Text(p.status == "draft" ? "The first plan of each day waits for you. Later re-plans apply at once and can be undone." : "Accepted \(p.decided_at.map(Fmt.relative) ?? "").")
      }
    }
    .navigationTitle(p.status == "draft" ? "Proposed plan" : "Plan")
    .navigationBarTitleDisplayMode(.inline)
  }
}

struct TaskRow: View {
  @Environment(AppModel.self) private var model
  var task: InSpace<TaskItem>
  var body: some View {
    let t = task.item
    HStack(alignment: .top, spacing: 10) {
      if t.status == "todo" && t.kind == "focus" {
        Button { Task { await model.act(task.space, "PATCH", "/api/tasks/\(t.id)", ["status": "done"], done: "Done") } } label: {
          Image(systemName: "circle").font(.title3).foregroundStyle(.secondary)
        }.buttonStyle(.plain)
      } else {
        Image(systemName: Theme.taskIcon(t.kind)).font(.subheadline).foregroundStyle(t.created_by == "me" ? Color.accentColor : Theme.agent).frame(width: 22)
      }
      VStack(alignment: .leading, spacing: 3) {
        Text(t.title)
        Text(caption(t)).font(.caption).foregroundStyle(.secondary).lineLimit(2)
        ForEach(t.open_questions, id: \.self) { q in Label(q, systemImage: "questionmark.circle").font(.caption).foregroundStyle(.orange) }
        if t.status == "todo" && t.kind != "focus" {
          Toggle("Agent may start", isOn: Binding(get: { t.agent_may_start }, set: { v in Task { await model.act(task.space, "PATCH", "/api/tasks/\(t.id)", ["agent_may_start": v]) } }))
            .font(.caption).tint(Theme.agent)
        }
        if t.status == "proposed" {
          HStack {
            Button("Accept") { Task { await model.act(task.space, "PATCH", "/api/tasks/\(t.id)", ["status": "todo"], done: "Accepted") } }
              .buttonStyle(.borderedProminent).controlSize(.small)
            Button("Drop") { Task { await model.act(task.space, "PATCH", "/api/tasks/\(t.id)", ["status": "dropped"]) } }
              .buttonStyle(.bordered).controlSize(.small)
          }
          .padding(.top, 2)
        }
      }
    }
  }
  func caption(_ t: TaskItem) -> String {
    var p = [t.kind.capitalized]
    if t.created_by != "me" { p.append("from \(t.created_by_name)") }
    if t.est.run_min > 0 { p.append("runs ~\(Fmt.mins(t.est.run_min))") }
    if t.est.land_min > 0 { p.append("review \(Fmt.mins(t.est.land_min))") }
    if t.status == "running" { p.append("running") }
    if t.status == "review" { p.append("landed, in review") }
    return p.joined(separator: " · ")
  }
}

struct TaskEditor: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  @State private var title = ""
  @State private var kind = "focus"
  @State private var mayStart = false
  @State private var runMin = 60
  @State private var space: String = ""

  var body: some View {
    NavigationStack {
      Form {
        TextField("What needs doing?", text: $title)
        Picker("Kind", selection: $kind) {
          Text("Focus · needs you throughout").tag("focus")
          Text("Supervise · occasional check-ins").tag("supervise")
          Text("Delegate · runs on its own").tag("delegate")
        }
        if kind != "focus" {
          Toggle("Agent may start", isOn: $mayStart)
          Stepper("Runs about \(Fmt.mins(runMin))", value: $runMin, in: 0...1440, step: 15)
        }
        if model.spaces.count > 1 {
          Picker("Space", selection: $space) { ForEach(model.spaces) { Text($0.name).tag($0.id) } }
        }
      }
      .navigationTitle("New task")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
        ToolbarItem(placement: .confirmationAction) {
          Button("Add") {
            Task {
              await model.act(space, "POST", "/api/tasks", ["title": title, "kind": kind, "agent_may_start": mayStart, "est": ["run_min": kind == "focus" ? 0 : runMin]], done: "Added")
              dismiss()
            }
          }.disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
        }
      }
      .onAppear { space = defaultSpace(model) }
    }
  }
}

@MainActor func defaultSpace(_ model: AppModel) -> String {
  if case .space(let id) = model.selection { return id }
  return model.detailSpaces.first ?? model.spaces.first?.id ?? ""
}
