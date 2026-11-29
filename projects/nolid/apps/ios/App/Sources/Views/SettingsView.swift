import CoreMotion
import NolidKit
import SwiftUI

struct SettingsView: View {
  @EnvironmentObject var link: LinkModel
  @Environment(\.dismiss) private var dismiss
  @State private var whatsNew = false
  @State private var unpairing: Pairing?

  var body: some View {
    NavigationStack {
      Form {
        Section {
          Toggle("Bag warning", isOn: $link.bagWarning)
            .onChange(of: link.bagWarning) { _, on in
              // Asks for Motion & Fitness permission the first time.
              if on { CMMotionActivityManager().queryActivityStarting(from: .now.addingTimeInterval(-60), to: .now, to: .main) { _, _ in } }
            }
        } footer: {
          Text("When your Mac is closed, on battery and getting hot while you're walking, it may be in your bag: nolid warns you here and on your watch. Uses Motion & Fitness on this iPhone; nothing leaves it except \"walking or not\" to your Mac.")
        }
        Section("Paired Macs") {
          if link.macs.isEmpty { Text("None yet").foregroundStyle(.secondary) }
          ForEach(link.macs) { m in
            HStack {
              VStack(alignment: .leading) {
                Text(m.name)
                Text("Paired \(m.createdAt.formatted(date: .abbreviated, time: .omitted))").font(.caption).foregroundStyle(.secondary)
              }
              Spacer()
              Button("Unpair", role: .destructive) { unpairing = m }.font(.callout)
            }
          }
        }
        Section {
          Button("What's New") { whatsNew = true }
          Link("How nolid works", destination: URL(string: "https://tianhaoz95.github.io/hejitech-apps/nolid/")!)
          Link("Privacy", destination: URL(string: "https://tianhaoz95.github.io/hejitech-apps/nolid/privacy")!)
          Link("Support", destination: URL(string: "https://tianhaoz95.github.io/hejitech-apps/nolid/support")!)
        } footer: {
          Text("nolid \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "") · No account, no servers: your phone and Mac talk over Bluetooth, end-to-end encrypted.")
        }
      }
      .navigationTitle("Settings")
      .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
      .sheet(isPresented: $whatsNew) { WhatsNewView() }
      .alert("Unpair \(unpairing?.name ?? "")?", isPresented: Binding(get: { unpairing != nil }, set: { if !$0 { unpairing = nil } })) {
        Button("Unpair", role: .destructive) { if let m = unpairing { link.unpair(m.id) } }
        Button("Cancel", role: .cancel) {}
      } message: {
        Text("This iPhone forgets the key. To stop every phone, run nolid pair --reset on the Mac.")
      }
    }
  }
}

/// What changed in each version. `scripts/cut_release.sh nolid` refuses a release until
/// `currentVersion` and the top entry describe it.
struct WhatsNewView: View {
  static let currentVersion = "0.1.0"
  static let seenKey = "whatsNewSeen"
  @Environment(\.dismiss) private var dismiss

  struct Release: Identifiable {
    let version: String
    let items: [(String, String, String)]
    var id: String { version }
  }

  static let releases: [Release] = [
    Release(version: "0.1.0", items: [
      ("laptopcomputer", "Lid closed, still working", "nolid keeps your Mac awake with the lid closed while jobs run, then lets it sleep 30 minutes after the last one ends."),
      ("sparkles", "Made for AI agents", "Claude Code and any MCP agent open and finish jobs, and tell you when they need you."),
      ("applewatch", "On your wrist", "Done, failed and needs-you alerts arrive here and on your Apple Watch, with +1 hour and Let it sleep buttons."),
      ("lock.shield", "Private by design", "Bluetooth only, end-to-end encrypted, no account and no servers."),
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
              Image(systemName: item.0).font(.title3).foregroundStyle(Theme.accent).frame(width: 30)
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
