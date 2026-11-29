import NolidKit
import SwiftUI

struct HomeView: View {
  @EnvironmentObject var link: LinkModel
  @State private var pairing = false
  @State private var settings = false
  @State private var whatsNew = WhatsNewView.shouldShowAutomatically

  var body: some View {
    NavigationStack {
      Group {
        if link.macs.isEmpty {
          SetupGuide(scan: { pairing = true })
        } else {
          ScrollView {
            VStack(spacing: 16) {
              if link.bluetooth == .poweredOff || link.bluetooth == .unauthorized {
                Banner(text: link.bluetooth == .poweredOff ? "Bluetooth is off, so nolid can't reach your Mac." : "nolid isn't allowed to use Bluetooth. Turn it on in Settings › nolid.", systemImage: "antenna.radiowaves.left.and.right.slash")
              }
              ForEach(link.macs) { mac in
                MacCard(mac: mac, snapshot: link.snapshots[mac.id], connected: link.connected.contains(mac.id))
              }
            }
            .padding()
          }
          .refreshable { link.refresh() }
        }
      }
      .background(Theme.background.ignoresSafeArea())
      .navigationTitle("nolid")
      .toolbar {
        ToolbarItem(placement: .topBarLeading) {
          Button { settings = true } label: { Image(systemName: "gearshape") }.accessibilityLabel("Settings")
        }
        if !link.macs.isEmpty {
          ToolbarItem(placement: .topBarTrailing) {
            Button { pairing = true } label: { Image(systemName: "plus") }.accessibilityLabel("Pair another Mac")
          }
        }
      }
      .sheet(isPresented: $pairing) { PairView() }
      .sheet(isPresented: $settings) { SettingsView() }
      .sheet(isPresented: $whatsNew) { WhatsNewView() }
      .task { _ = await Notifier.requestPermission() }
    }
    .tint(Theme.accent)
  }
}

enum Theme {
  static let accent = Color(red: 1.0, green: 0.62, blue: 0.2)
  static let background = Color(uiColor: .systemGroupedBackground)
}

struct Banner: View {
  let text: String
  let systemImage: String
  var body: some View {
    Label(text, systemImage: systemImage)
      .font(.subheadline)
      .frame(maxWidth: .infinity, alignment: .leading)
      .padding()
      .background(.yellow.opacity(0.2), in: RoundedRectangle(cornerRadius: 12))
  }
}

struct MacCard: View {
  @EnvironmentObject var link: LinkModel
  let mac: Pairing
  let snapshot: Snapshot?
  let connected: Bool
  @State private var confirmSleep = false

  var body: some View {
    VStack(alignment: .leading, spacing: 12) {
      HStack(alignment: .firstTextBaseline) {
        Image(systemName: "laptopcomputer").foregroundStyle(Theme.accent)
        Text(mac.name).font(.headline)
        Spacer()
        StatusPill(snapshot: snapshot, connected: connected)
      }
      if let s = snapshot {
        Text(headline(s)).font(.subheadline).foregroundStyle(.secondary)
        if let b = s.blockedBy {
          Label("\(b): nolid is letting it sleep", systemImage: "exclamationmark.triangle.fill")
            .font(.caption).foregroundStyle(.orange)
        }
        PowerRow(power: s.power)
        if !s.jobs.isEmpty {
          Divider()
          ForEach(s.jobs) { job in JobRow(mac: mac.id, job: job, connected: connected) }
        }
        if s.awake {
          Button(role: .destructive) { confirmSleep = true } label: {
            Label("Let it sleep now", systemImage: "moon.zzz.fill").frame(maxWidth: .infinity)
          }
          .buttonStyle(.bordered)
          .disabled(!connected)
          .confirmationDialog("End every job on \(mac.name) and let it sleep?", isPresented: $confirmSleep, titleVisibility: .visible) {
            Button("Let it sleep", role: .destructive) { link.sleepNow(mac.id) }
          }
        }
        if !s.recent.isEmpty {
          Divider()
          Text("Recently").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
          ForEach(s.recent.prefix(3), id: \.job.id) { c in RecentRow(closed: c) }
        }
        if !connected {
          Text("Last heard \(s.at, style: .relative) ago").font(.caption2).foregroundStyle(.tertiary)
        }
      } else {
        Text(connected ? "Connected, waiting for the first update…" : "Looking for \(mac.name). Make sure nolid install (or nolid serve) is running on it and it's within Bluetooth range.")
          .font(.subheadline).foregroundStyle(.secondary)
      }
    }
    .padding()
    .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
  }

  func headline(_ s: Snapshot) -> String {
    if s.awake {
      if !s.jobs.isEmpty { return "Kept awake, lid closed too: \(s.reason)" }
      if let at = s.sleepAt { return "Waiting for more work, then sleeps after \(at.formatted(date: .omitted, time: .shortened))" }
      return "Kept awake (\(s.reason))"
    }
    return "Sleeps normally"
  }
}

struct StatusPill: View {
  let snapshot: Snapshot?
  let connected: Bool
  var body: some View {
    let (text, color): (String, Color) = !connected ? ("Out of range", .gray) : (snapshot?.awake == true ? ("Awake", Theme.accent) : ("Sleeps normally", .green))
    Text(text).font(.caption.weight(.semibold))
      .padding(.horizontal, 8).padding(.vertical, 3)
      .background(color.opacity(0.18), in: Capsule())
      .foregroundStyle(color)
  }
}

struct PowerRow: View {
  let power: PowerInfo
  var body: some View {
    HStack(spacing: 14) {
      if let b = power.batteryPercent {
        Label("\(b)%\(power.charging ? " charging" : "")", systemImage: power.onBattery ? "battery.75percent" : "powerplug.fill")
      }
      if let lid = power.lidClosed { Label(lid ? "Lid closed" : "Lid open", systemImage: lid ? "laptopcomputer.slash" : "laptopcomputer") }
      Label(heat, systemImage: "thermometer.medium").foregroundStyle(power.thermal >= .serious ? .orange : .secondary)
    }
    .font(.caption).foregroundStyle(.secondary)
  }
  var heat: String {
    switch power.thermal { case .nominal: "Cool"; case .fair: "Warm"; case .serious: "Hot"; case .critical: "Too hot" }
  }
}

struct JobRow: View {
  @EnvironmentObject var link: LinkModel
  let mac: String
  let job: Job
  let connected: Bool

  var body: some View {
    VStack(alignment: .leading, spacing: 6) {
      HStack(alignment: .firstTextBaseline) {
        Image(systemName: icon).foregroundStyle(.secondary).frame(width: 18)
        Text(job.title).font(.subheadline.weight(.medium)).lineLimit(2)
        Spacer()
        Text(job.startedAt, style: .timer).font(.caption.monospacedDigit()).foregroundStyle(.secondary)
      }
      if let m = job.message { Text(m).font(.caption).foregroundStyle(.secondary).lineLimit(2).padding(.leading, 26) }
      if let p = job.progress { ProgressView(value: p).padding(.leading, 26) }
      HStack {
        if let end = job.endsAt {
          Text("Until \(end.formatted(date: .omitted, time: .shortened)) at the latest").font(.caption2).foregroundStyle(.tertiary)
        }
        Spacer()
        Button("+1 h") { link.extend(mac, job: job.id) }.font(.caption).buttonStyle(.bordered).disabled(!connected)
        Button("Stop", role: .destructive) { link.cancel(mac, job: job.id) }.font(.caption).buttonStyle(.bordered).disabled(!connected)
      }
      .padding(.leading, 26)
    }
  }

  var icon: String {
    switch job.source { case .hook, .mcp: "sparkles"; case .cli: "terminal"; case .phone: "iphone" }
  }
}

struct RecentRow: View {
  let closed: ClosedJob
  var body: some View {
    HStack(alignment: .firstTextBaseline) {
      Image(systemName: symbol).foregroundStyle(color).frame(width: 18)
      VStack(alignment: .leading, spacing: 2) {
        Text(closed.job.title).font(.caption).lineLimit(1)
        if let s = closed.summary { Text(s).font(.caption2).foregroundStyle(.secondary).lineLimit(1) }
      }
      Spacer()
      Text(closed.closedAt, style: .relative).font(.caption2).foregroundStyle(.tertiary)
    }
  }
  var symbol: String {
    switch closed.outcome {
    case .succeeded, .ended: "checkmark.circle.fill"
    case .failed: "xmark.octagon.fill"
    case .cancelled: "stop.circle"
    case .abandoned, .expired, .stopped: "exclamationmark.triangle.fill"
    }
  }
  var color: Color {
    switch closed.outcome {
    case .succeeded, .ended: .green
    case .failed: .red
    case .cancelled: .secondary
    case .abandoned, .expired, .stopped: .orange
    }
  }
}

struct SetupGuide: View {
  let scan: () -> Void
  @State private var copied = false
  static let install = "curl -fsSL https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh | sh"

  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 22) {
        VStack(alignment: .leading, spacing: 8) {
          Image(systemName: "laptopcomputer").font(.system(size: 44)).foregroundStyle(Theme.accent)
          Text("Close the lid, keep working").font(.title.bold())
          Text("nolid keeps your Mac awake with the lid closed while a build or an AI agent works, tells you here and on your watch when it's done, and lets it sleep when the work ends. Your phone talks to the Mac over Bluetooth only.")
            .foregroundStyle(.secondary)
        }
        Step(n: 1, title: "Install nolid on your Mac", detail: "In Terminal:") {
          HStack {
            Text(Self.install).font(.caption.monospaced()).textSelection(.enabled)
            Spacer(minLength: 4)
            Button(copied ? "Copied" : "Copy") { UIPasteboard.general.string = Self.install; copied = true }.font(.caption).buttonStyle(.bordered)
          }
        }
        Step(n: 2, title: "Start the daemon", detail: "nolid install asks for your password once and starts with the Mac. Then nolid setup claude makes Claude Code keep it awake while it works.") {
          Text("nolid install\nnolid setup claude").font(.caption.monospaced()).textSelection(.enabled)
        }
        Step(n: 3, title: "Pair this iPhone", detail: "nolid pair shows a QR code. Scan it here (or with the Camera app).") {
          Button(action: scan) { Label("Scan the pairing code", systemImage: "qrcode.viewfinder").frame(maxWidth: .infinity) }
            .buttonStyle(.borderedProminent)
        }
      }
      .padding(24)
    }
  }
}

struct Step<Content: View>: View {
  let n: Int
  let title: String
  let detail: String
  @ViewBuilder var content: Content
  var body: some View {
    HStack(alignment: .top, spacing: 14) {
      Text("\(n)").font(.headline).frame(width: 30, height: 30).background(Theme.accent.opacity(0.2), in: Circle())
      VStack(alignment: .leading, spacing: 6) {
        Text(title).font(.headline)
        Text(detail).font(.subheadline).foregroundStyle(.secondary)
        content.padding(10).background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10))
      }
    }
  }
}
