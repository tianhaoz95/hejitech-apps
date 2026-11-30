import SwiftUI

/// Landings: finished agent work waiting for your decision, soonest-expiring first.
struct ReviewView: View {
  @Environment(AppModel.self) private var model
  @Binding var showSpaces: Bool

  var body: some View {
    NavigationStack {
      let pending = model.pendingLandings
      List {
        SpaceErrors()
        Section {
          if pending.isEmpty { EmptyRow(text: "Nothing to review. Agents land work here.", icon: "tray") }
          ForEach(pending) { l in
            NavigationLink { LandingDetailView(ref: l) } label: {
              LandingCard(landing: l.item, spaceName: model.spaces.count > 1 ? model.space(l.space)?.name : nil)
            }
          }
        } header: {
          if !pending.isEmpty {
            Text("\(pending.count) to review · skim \(Fmt.mins(pending.reduce(0) { $0 + $1.item.skim.min })) · deep \(Fmt.mins(pending.reduce(0) { $0 + $1.item.calibrated_min }))")
          }
        }
        let done = model.decidedLandings.prefix(15)
        if !done.isEmpty {
          Section("Recently decided") {
            ForEach(Array(done)) { l in
              NavigationLink { LandingDetailView(ref: l) } label: {
                VStack(alignment: .leading, spacing: 2) {
                  Text(l.item.title)
                  Text(decidedCaption(l.item)).font(.caption).foregroundStyle(.secondary)
                }
              }
            }
          }
        }
      }
      .navigationTitle("Review")
      .toolbar { ToolbarItem(placement: .topBarTrailing) { SpaceButton(show: $showSpaces) } }
      .refreshable { await model.refresh() }
    }
  }

  func decidedCaption(_ l: Landing) -> String {
    if l.isExpired { return "Expired" }
    let chosen = l.options.first { $0.id == l.chosen_option }?.label ?? l.chosen_option ?? "Decided"
    return "\(chosen) · \(l.decided_at.map(Fmt.relative) ?? "")"
  }
}

struct LandingDetailView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.openURL) private var openURL
  @Environment(\.dismiss) private var dismiss
  var ref: InSpace<Landing>
  @State private var choice: String?
  @State private var note = ""
  @State private var busy = false

  var landing: Landing { model.landing(ref.space, ref.item.id) ?? ref.item }

  var body: some View {
    let l = landing
    List {
      Section {
        VStack(alignment: .leading, spacing: 6) {
          Text("\(l.agent_name) · \(Fmt.relative(l.created_at))").font(.caption).foregroundStyle(.secondary)
          Text(l.title).font(.title3.weight(.semibold))
          Text(l.decision).foregroundStyle(.secondary)
          if let e = l.expires_at { Label("Decide before \(e.formatted(date: .abbreviated, time: .shortened))", systemImage: "clock").font(.caption).foregroundStyle(.orange) }
        }
        .padding(.vertical, 4)
      }
      if !l.skim.summary.isEmpty {
        Section("Skim · \(l.skim.min) min") { Text(l.skim.summary).font(.callout) }
      }
      if l.status == "pending" {
        if !l.options.isEmpty {
          Section("Your decision") {
            ForEach(l.options) { o in
              Button { choice = o.id } label: {
                HStack {
                  Image(systemName: (choice ?? l.recommendation) == o.id ? "largecircle.fill.circle" : "circle").foregroundStyle(Color.accentColor)
                  Text(o.label).foregroundStyle(.primary)
                  Spacer()
                  if o.id == l.recommendation { Text("Recommended").font(.caption.weight(.semibold)).foregroundStyle(.green) }
                }
              }
              .tint(.primary)
            }
            TextField("Note for the agent (optional)", text: $note, axis: .vertical).lineLimit(1...4)
          }
        }
        Section {
          Button { Task { await decide(l) } } label: {
            HStack { Spacer(); Text(l.options.isEmpty ? "Mark reviewed" : "Decide: \(label(l))").bold(); Spacer() }
          }
          .disabled(busy || (!l.options.isEmpty && (choice ?? l.recommendation) == nil))
        } footer: {
          Text("The agent reads your decision with get_decision.")
        }
        Section("Deep review") {
          if let a = l.deep.artifact_ref {
            Button {
              Task {
                await model.act(ref.space, "POST", "/api/landings/\(l.id)/start-review")
                if let u = URL(string: a), u.scheme?.hasPrefix("http") == true { openURL(u) } else { UIPasteboard.general.string = a; model.toast = "Copied \(a)" }
              }
            } label: {
              Label(l.review_started_at == nil ? "Start deep review · \(l.calibrated_min) min" : "Open the artifact again", systemImage: "doc.text.magnifyingglass")
            }
            Text(a).font(.caption.monospaced()).foregroundStyle(.secondary).lineLimit(2)
          }
          if let s = l.review_started_at {
            TimelineView(.periodic(from: .now, by: 30)) { ctx in
              Label("Reviewing for \(Fmt.mins(max(0, Int(ctx.date.timeIntervalSince(s) / 60))))", systemImage: "timer").foregroundStyle(.secondary)
            }
          }
          Text("Agent estimate \(l.deep.min) min · calibrated \(l.calibrated_min) min from how long your reviews of its work take.")
            .font(.caption).foregroundStyle(.secondary)
          if let b = bookedBlock {
            Label("Review booked \(Fmt.shortDay(b.start)) \(Fmt.range(b.start, b.end))", systemImage: "calendar.badge.clock").foregroundStyle(Theme.agent)
          }
        }
      } else {
        Section("Decision") {
          Text(l.options.first { $0.id == l.chosen_option }?.label ?? (l.isExpired ? "Expired" : "Reviewed"))
          if let n = l.note, !n.isEmpty { Text(n).foregroundStyle(.secondary) }
        }
      }
      if !l.blocks.isEmpty {
        Section("Waiting on this") {
          ForEach(l.blocks, id: \.self) { b in Text(model.task(ref.space, b)?.title ?? b) }
        }
      }
    }
    .navigationTitle("Landing")
    .navigationBarTitleDisplayMode(.inline)
  }

  var bookedBlock: Block? { model.states[ref.space]?.blocks.first { $0.refs.contains(ref.item.id) } }

  func label(_ l: Landing) -> String { l.options.first { $0.id == (choice ?? l.recommendation) }?.label ?? "…" }

  func decide(_ l: Landing) async {
    busy = true
    defer { busy = false }
    var body: [String: Any] = ["note": note]
    if let c = choice ?? l.recommendation, !l.options.isEmpty { body["option"] = c }
    await model.act(ref.space, "POST", "/api/landings/\(l.id)/decide", body, done: "Decided · \(l.agent_name) will pick it up")
    dismiss()
  }
}
