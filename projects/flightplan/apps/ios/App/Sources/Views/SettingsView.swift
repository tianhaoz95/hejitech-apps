import EventKit
import SwiftUI

struct SettingsView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  @State private var whatsNew = false
  @State private var notify = Notifier.shared.enabled

  var body: some View {
    NavigationStack {
      List {
        Section("Spaces") {
          ForEach(model.spaces) { s in
            NavigationLink { SpaceSettingsView(spaceID: s.id) } label: {
              HStack { Circle().fill(s.color).frame(width: 10, height: 10); Text(s.name); Spacer(); Text(s.userName).foregroundStyle(.secondary) }
            }
          }
        }
        Section {
          Toggle("Heads-up before agent blocks", isOn: $notify)
            .onChange(of: notify) { _, v in Notifier.shared.enabled = v; Notifier.shared.reschedule(model) }
        } header: { Text("Notifications") } footer: {
          Text("When an agent needs you mid-run, its own app tells you. Flightplan only reminds you of the time agents booked and new landings.")
        }
        Section {
          Button("What's New") { whatsNew = true }
          LabeledContent("Version", value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")
          Link("Docs and self-hosting", destination: URL(string: "https://tianhaoz95.github.io/hejitech-apps/flightplan/")!)
        }
      }
      .navigationTitle("Settings")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
      .sheet(isPresented: $whatsNew) { WhatsNewView() }
    }
  }
}

struct SpaceSettingsView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var spaceID: String
  @State private var newAgent = false
  @State private var confirmRemove = false

  var body: some View {
    if let s = model.space(spaceID) {
      let st = model.states[spaceID]
      List {
        Section {
          LabeledContent("Server", value: s.url)
          LabeledContent("Signed in as", value: s.userName)
          LabeledContent("Policy", value: policyName(s.policy))
          if let st { LabeledContent("Server version", value: st.server.version) }
          Picker("Color", selection: Binding(get: { s.colorIndex % Space.palette.count }, set: { var x = s; x.colorIndex = $0; model.update(x) })) {
            ForEach(0..<Space.palette.count, id: \.self) { i in Text(["Blue", "Orange", "Green", "Pink", "Teal", "Indigo"][i]).tag(i) }
          }
          Toggle("Ask for Face ID", isOn: Binding(get: { s.locked }, set: { var x = s; x.locked = $0; model.update(x); if $0 { model.unlocked.insert(s.id) } }))
        } footer: { Text("A locked space shows only as busy time in All until you unlock it.") }
        Section {
          NavigationLink { CalendarImportView(spaceID: spaceID) } label: {
            LabeledContent("Import from Calendar", value: s.importCalendars ? "\(s.calendarIDs.count) calendars" : "Off")
          }
          if let st {
            Toggle("Accept the first plan of the day for me", isOn: Binding(get: { st.settings.auto_accept_first_plan }, set: { v in Task { await model.act(spaceID, "PATCH", "/api/settings", ["auto_accept_first_plan": v]) } }))
          }
        } footer: { Text("Imported events stay yours; agents see them only as busy time.") }
        Section {
          ForEach(st?.agents ?? []) { a in
            VStack(alignment: .leading, spacing: 2) {
              Text(a.name)
              Text("Calibration ×\(String(format: "%.2f", a.calibration.factor)) from \(a.calibration.samples) reviews · last seen \(a.last_seen_at.map(Fmt.relative) ?? "never")")
                .font(.caption).foregroundStyle(.secondary)
            }
            .swipeActions { Button("Revoke", role: .destructive) { Task { await model.act(spaceID, "DELETE", "/api/agents/\(a.id)", done: "Revoked \(a.name)") } } }
          }
          Button { newAgent = true } label: { Label("Connect an agent", systemImage: "plus") }
        } header: { Text("Agents") } footer: { Text("Each agent gets its own token, so everything it adds shows its name. Swipe to revoke.") }
        Section {
          Button("Remove this space from the phone", role: .destructive) { confirmRemove = true }
        }
      }
      .navigationTitle(s.name)
      .sheet(isPresented: $newAgent) { NewAgentView(spaceID: spaceID) }
      .confirmationDialog("Remove \(s.name)?", isPresented: $confirmRemove, titleVisibility: .visible) {
        Button("Remove", role: .destructive) { Task { await model.remove(spaceID); dismiss() } }
      } message: { Text("The phone forgets this space and its token. Nothing on the server is deleted.") }
    }
  }
}

struct NewAgentView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  var spaceID: String
  @State private var name = "Claude Code"
  @State private var result: NewAgentResponse?
  @State private var error: String?

  var body: some View {
    NavigationStack {
      Form {
        if let r = result {
          Section {
            Text("Run this where the agent works. The token is shown only once.").font(.callout)
            Text(r.setup.claude_code).font(.caption.monospaced()).textSelection(.enabled)
            ShareLink(item: r.setup.claude_code) { Label("Share", systemImage: "square.and.arrow.up") }
            Button { UIPasteboard.general.string = r.setup.claude_code; model.toast = "Copied" } label: { Label("Copy", systemImage: "doc.on.doc") }
          } header: { Text("Claude Code") }
          Section {
            LabeledContent("MCP URL", value: r.setup.mcp_url)
            Button { UIPasteboard.general.string = r.token; model.toast = "Copied the token" } label: { Label("Copy the token", systemImage: "key") }
          } header: { Text("Other MCP clients") } footer: {
            Text("Send it as the header Authorization: Bearer <token>. For Claude Code, optional hooks mark runs \"waiting\" without using tokens: see the docs.")
          }
        } else {
          Section {
            TextField("Name, e.g. Claude Code · laptop", text: $name)
          } footer: { Text("Shown on everything this agent adds to your calendar.") }
          if let error { Section { Text(error).foregroundStyle(.orange) } }
        }
      }
      .navigationTitle(result == nil ? "Connect an agent" : name)
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) { if result == nil { Button("Cancel") { dismiss() } } }
        ToolbarItem(placement: .confirmationAction) {
          if result == nil {
            Button("Create") { Task { do { result = try await model.createAgent(spaceID, name: name) } catch { self.error = error.localizedDescription } } }
              .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
          } else { Button("Done") { dismiss() } }
        }
      }
    }
  }
}

struct CalendarImportView: View {
  @Environment(AppModel.self) private var model
  var spaceID: String
  @State private var authorized = CalendarSync.authorized
  @State private var calendars: [EKCalendar] = []

  var body: some View {
    if let s = model.space(spaceID) {
      List {
        Section {
          Toggle("Import from Calendar", isOn: Binding(get: { s.importCalendars }, set: { v in
            var x = s; x.importCalendars = v; model.update(x)
            if v { Task { authorized = await CalendarSync.requestAccess(); calendars = CalendarSync.calendars() } }
          }))
        } footer: {
          Text("Copies the next two weeks of the calendars you pick to \(s.name) as your entries, so agents plan around them. It refreshes when you open the app.")
        }
        if s.importCalendars {
          if !authorized {
            Section { Text("Allow full calendar access in Settings › Flightplan.").foregroundStyle(.orange) }
          }
          ForEach(Dictionary(grouping: calendars, by: { $0.source.title }).sorted { $0.key < $1.key }, id: \.key) { source, cals in
            Section(source) {
              ForEach(cals, id: \.calendarIdentifier) { c in
                let on = s.calendarIDs.contains(c.calendarIdentifier)
                VStack(alignment: .leading, spacing: 4) {
                  Button { toggle(s, c.calendarIdentifier) } label: {
                    HStack {
                      Circle().fill(Color(cgColor: c.cgColor)).frame(width: 10, height: 10)
                      Text(c.title).foregroundStyle(.primary)
                      Spacer()
                      if on { Image(systemName: "checkmark").foregroundStyle(Color.accentColor) }
                    }
                  }
                  if on {
                    Picker("Counts as", selection: Binding(get: { s.lifeCalendarIDs.contains(c.calendarIdentifier) ? "life" : "work" }, set: { v in
                      var x = s
                      x.lifeCalendarIDs.removeAll { $0 == c.calendarIdentifier }
                      if v == "life" { x.lifeCalendarIDs.append(c.calendarIdentifier) }
                      model.update(x)
                    })) { Text("Work").tag("work"); Text("Life").tag("life") }
                      .pickerStyle(.segmented)
                  }
                }
              }
            }
          }
          Section { Button("Import now") { Task { await model.syncCalendarsIfNeeded(force: true); model.toast = "Imported" } } }
        }
      }
      .navigationTitle("Calendar import")
      .onAppear { authorized = CalendarSync.authorized; calendars = CalendarSync.calendars() }
    }
  }

  func toggle(_ s: Space, _ id: String) {
    var x = s
    if x.calendarIDs.contains(id) { x.calendarIDs.removeAll { $0 == id } } else { x.calendarIDs.append(id) }
    model.update(x)
  }
}

/// What changed in each version. `scripts/cut_release.sh flightplan` refuses a release until
/// `currentVersion` and the top entry describe it.
struct WhatsNewView: View {
  static let currentVersion = "1.0.0"
  static let seenKey = "whatsNewSeen"
  @Environment(\.dismiss) private var dismiss

  struct Release: Identifiable {
    let version: String
    let items: [(String, String, String)]
    var id: String { version }
  }

  static let releases: [Release] = [
    Release(version: "1.0.0", items: [
      ("sparkles", "Try the demo", "No server yet? The demo space runs inside the app with a sample day: agents at work, landings to review and plans to accept."),
      ("calendar", "Your calendar, planned with agents", "You enter what's yours; agents book focus, review and launch time into what's left, within your daily cap."),
      ("server.rack", "Self-hosted spaces", "Add your own Flightplan server and your company's; see them side by side or keep them apart."),
    ]),
    Release(version: "0.1.0", items: [
      ("calendar", "Your calendar, planned with agents", "You enter what's yours; agents book focus, review and launch time into what's left, within your daily cap."),
      ("tray.full", "Landings", "Finished agent work arrives with a decision, a recommendation and a calibrated review estimate."),
      ("repeat", "A weekly routine", "Talk your week through with an agent; accept the routine it proposes and daily plans follow it."),
      ("server.rack", "Self-hosted spaces", "Add your own server and your company's; see them side by side or keep them apart."),
    ]),
  ]

  static var shouldShowAutomatically: Bool {
    let seen = UserDefaults.standard.string(forKey: seenKey)
    if seen == nil { UserDefaults.standard.set(currentVersion, forKey: seenKey); return false }
    return seen != currentVersion
  }

  var body: some View {
    NavigationStack {
      List(Self.releases) { r in
        Section("Version \(r.version)") {
          ForEach(r.items, id: \.1) { item in
            HStack(alignment: .top, spacing: 14) {
              Image(systemName: item.0).font(.title3).foregroundStyle(Theme.agent).frame(width: 30)
              VStack(alignment: .leading, spacing: 4) {
                Text(item.1).font(.headline)
                Text(item.2).font(.subheadline).foregroundStyle(.secondary)
              }
            }.padding(.vertical, 4)
          }
        }
      }
      .navigationTitle("What's New")
      .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
      .onDisappear { UserDefaults.standard.set(Self.currentVersion, forKey: Self.seenKey) }
    }
  }
}
