import SwiftUI

/// Switch between spaces (each a backend you run, or your company runs), or see them all at once.
struct SpacesSheet: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  @State private var adding = false

  var body: some View {
    NavigationStack {
      List {
        if model.spaces.count > 1 {
          Section {
            Button { Task { await model.select(.all); dismiss() } } label: {
              HStack {
                Label("All spaces", systemImage: "square.3.layers.3d")
                Spacer()
                if model.selection == .all { Image(systemName: "checkmark").foregroundStyle(Color.accentColor) }
              }
            }.tint(.primary)
          } footer: {
            Text("Spaces only meet on this phone. A company space can ask to appear as busy time only, or not at all, next to your others.")
          }
        }
        Section("Spaces") {
          ForEach(model.spaces) { s in
            Button { Task { await model.select(.space(s.id)); dismiss() } } label: {
              HStack(spacing: 12) {
                Circle().fill(s.color).frame(width: 12, height: 12)
                VStack(alignment: .leading, spacing: 2) {
                  HStack(spacing: 4) {
                    Text(s.name).font(.body.weight(.medium))
                    if s.locked { Image(systemName: "faceid").font(.caption).foregroundStyle(.secondary) }
                  }
                  Text(Demo.isDemo(s) ? "Sample data inside the app" : "\(URL(string: s.url)?.host ?? s.url) · \(policyName(s.policy))").font(.caption).foregroundStyle(.secondary)
                  if let e = model.errors[s.id] { Text(e).font(.caption).foregroundStyle(.orange).lineLimit(1) }
                }
                Spacer()
                if model.selection == .space(s.id) { Image(systemName: "checkmark").foregroundStyle(Color.accentColor) }
              }
            }
            .tint(.primary)
          }
          Button { adding = true } label: { Label("Add space", systemImage: "plus") }
          if !model.hasDemo {
            Button { Task { await model.addDemo(); dismiss() } } label: { Label("Add the demo space", systemImage: "sparkles") }
          }
        }
      }
      .navigationTitle("Spaces")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
      .navigationDestination(isPresented: $adding) { AddSpaceView(server: "", code: "") }
    }
  }
}

func policyName(_ p: String) -> String {
  switch p { case "busy": return "shows as busy in All"; case "separate": return "kept separate"; default: return "side by side" }
}

struct AddSpaceView: View {
  @Environment(AppModel.self) private var model
  @Environment(\.dismiss) private var dismiss
  @State var server: String
  @State var code: String
  var isSheet = false
  @State private var busy = false
  @State private var error: String?

  var body: some View {
    Form {
      Section {
        TextField("Server address", text: $server)
          .textContentType(.URL).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
        TextField("Pairing code", text: $code)
          .textInputAutocapitalization(.characters).autocorrectionDisabled().font(.body.monospaced())
      } footer: {
        Text("On the server, run `flightplan pair` (or `docker compose exec flightplan node src/main.ts pair`) for a one-time code. Use https for anything beyond your home network.")
      }
      if let error { Section { Label(error, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) } }
      Section {
        Button {
          Task {
            busy = true; error = nil
            do { try await model.pair(server: server, code: code); dismiss() } catch { self.error = (error as? APIError)?.message ?? error.localizedDescription }
            busy = false
          }
        } label: { HStack { Spacer(); if busy { ProgressView() } else { Text("Add space").bold() }; Spacer() } }
        .disabled(busy || server.isEmpty || code.count < 6)
      }
    }
    .navigationTitle("Add space")
    .navigationBarTitleDisplayMode(.inline)
    .toolbar { if isSheet { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } } }
  }
}

struct WelcomeView: View {
  @Environment(AppModel.self) private var model
  var prefill: (server: String, code: String)?
  var body: some View {
    NavigationStack {
      ScrollView {
        VStack(alignment: .leading, spacing: 22) {
          Image(systemName: "airplane.departure").font(.system(size: 44)).foregroundStyle(Theme.agent).padding(.top, 30)
          Text("Flightplan").font(.largeTitle.bold())
          Text("Your calendar for working with agents. You put in what's yours; agents plan the rest of your time and land their work here for you to review.")
            .font(.title3).foregroundStyle(.secondary)
          VStack(alignment: .leading, spacing: 14) {
            point("calendar", "Your entries stay yours", "Agents see them only as busy time and never move them.")
            point("sparkles", "Agents plan your focus and review time", "Inside your weekly routine and a daily cap you set.")
            point("tray.full", "Landings to review", "Finished work arrives with a recommendation and an honest time estimate.")
            point("server.rack", "Self-hosted", "Each space is a server you or your company run. Work and personal stay apart.")
          }
          NavigationLink { AddSpaceView(server: prefill?.server ?? "", code: prefill?.code ?? "") } label: {
            Text("Add your first space").bold().frame(maxWidth: .infinity).padding(.vertical, 6)
          }
          .buttonStyle(.borderedProminent).padding(.top, 8)
          Button { Task { await model.addDemo() } } label: {
            Text("Try the demo").bold().frame(maxWidth: .infinity).padding(.vertical, 6)
          }
          .buttonStyle(.bordered)
          Text("The demo runs inside the app with a sample day: agents, landings to review and proposed plans. Nothing leaves your phone.")
            .font(.footnote).foregroundStyle(.secondary)
          Text("Run the server with `docker compose up -d` or `node src/main.ts serve`; it prints a pairing code on first start.")
            .font(.footnote).foregroundStyle(.secondary)
        }
        .padding(24)
      }
    }
  }
  func point(_ icon: String, _ title: String, _ text: String) -> some View {
    HStack(alignment: .top, spacing: 14) {
      Image(systemName: icon).font(.title3).foregroundStyle(Theme.agent).frame(width: 28)
      VStack(alignment: .leading, spacing: 2) { Text(title).font(.headline); Text(text).font(.subheadline).foregroundStyle(.secondary) }
    }
  }
}
