import ActivityKit
import CoreBluetooth
import CoreMotion
import Foundation
import NolidKit
import Security
import SwiftUI

/// Everything the app knows: paired Macs (Keychain), their latest snapshot, and the link.
@MainActor
final class LinkModel: ObservableObject {
  static let shared = LinkModel()

  @Published private(set) var macs: [Pairing] = PairingKeychain.load()
  @Published private(set) var snapshots: [String: Snapshot] = [:]
  @Published private(set) var connected: Set<String> = []
  @Published private(set) var bluetooth: CBManagerState = .unknown
  @AppStorage("bagWarning") var bagWarning = false

  private let ble = BLEClient()
  private let motion = CMMotionActivityManager()
  private var lastWalkingSent: (Bool, Date)?
  /// Commands tapped on a notification before the Mac was connected.
  private var queued: [(Request, String)] = []

  private init() {
    ble.pairings = { [weak self] in MainActor.assumeIsolated { self?.macs ?? [] } }
    ble.onState = { [weak self] s in MainActor.assumeIsolated { self?.bluetooth = s } }
    ble.onConnection = { [weak self] mac, up in
      MainActor.assumeIsolated {
        guard let self else { return }
        if up { self.connected.insert(mac); self.flushQueue() } else { self.connected.remove(mac) }
      }
    }
    ble.onEnvelope = { [weak self] env, pairing in MainActor.assumeIsolated { self?.received(env, from: pairing) } }
    if let cached = SnapshotCache.load() { snapshots = cached }
  }

  func start() { ble.start() }

  // MARK: pairing

  @discardableResult
  func pair(_ text: String) -> Pairing? {
    guard let p = Pairing.parse(text) else { return nil }
    macs.removeAll { $0.id == p.id }
    macs.append(p)
    PairingKeychain.save(macs)
    ble.start()
    return p
  }

  func unpair(_ id: String) {
    macs.removeAll { $0.id == id }
    PairingKeychain.save(macs)
    snapshots[id] = nil
    connected.remove(id)
    SnapshotCache.save(snapshots)
    ble.forget(macId: id)
    LiveActivities.end(macId: id)
  }

  // MARK: commands

  func sleepNow(_ mac: String) { send(Request(op: .sleepNow, summary: "Sleep now, from the phone"), to: mac) }
  func extend(_ mac: String, job: String, seconds: Double = 3600) { send(Request(op: .extend, id: job, seconds: seconds), to: mac) }
  func cancel(_ mac: String, job: String) { send(Request(op: .cancel, id: job, summary: "Stopped from the phone"), to: mac) }
  func refresh() { for m in macs { send(Request(op: .status), to: m.id) }; ble.start() }

  func send(_ r: Request, to mac: String) {
    guard let p = macs.first(where: { $0.id == mac }) else { return }
    if !ble.send(r, to: p) { queued.append((r, mac)); ble.start() }
  }

  private func flushQueue() {
    let pending = queued; queued = []
    for (r, mac) in pending { send(r, to: mac) }
  }

  // MARK: events

  private func received(_ env: Envelope, from pairing: Pairing) {
    connected.insert(pairing.id)
    // A typed code carries no name: take the Mac's from its first update.
    if let name = env.event?.snapshot?.macName, !name.isEmpty, name != pairing.name,
       let i = macs.firstIndex(where: { $0.id == pairing.id }) {
      macs[i].name = name
      PairingKeychain.save(macs)
    }
    if var s = env.event?.snapshot {
      s.macId = pairing.id
      snapshots[pairing.id] = s
      SnapshotCache.save(snapshots)
      LiveActivities.update(macId: pairing.id, name: pairing.name, snapshot: s)
      checkWalking(pairing.id, s)
    }
    if let n = env.event?.notice {
      Notifier.post(n, mac: pairing)
      if n.level == .needsInput { LiveActivities.markNeedsYou(macId: pairing.id) }
    }
  }

  /// The bag warning: when the Mac is closed on battery, tell it whether we're walking.
  private func checkWalking(_ mac: String, _ s: Snapshot) {
    guard bagWarning, CMMotionActivityManager.isActivityAvailable(), s.power.lidClosed == true, s.power.onBattery else { return }
    let now = Date()
    motion.queryActivityStarting(from: now.addingTimeInterval(-300), to: now, to: .main) { [weak self] acts, _ in
      MainActor.assumeIsolated {
        guard let self, let last = acts?.last else { return }
        let walking = last.walking || last.running || last.cycling
        if let (prev, at) = self.lastWalkingSent, prev == walking, now.timeIntervalSince(at) < 600 { return }
        self.lastWalkingSent = (walking, now)
        self.send(Request(op: .activity, walking: walking), to: mac)
      }
    }
  }
}

/// Paired Macs (with their keys) in the Keychain, this device only.
enum PairingKeychain {
  static let service = "com.hejitech.nolid.pairings"

  static func load() -> [Pairing] {
    let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                            kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]
    var out: AnyObject?
    guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return [] }
    return (try? NolidJSON.decoder.decode([Pairing].self, from: d)) ?? []
  }

  static func save(_ list: [Pairing]) {
    let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service]
    SecItemDelete(base as CFDictionary)
    guard !list.isEmpty, let d = try? NolidJSON.encoder.encode(list) else { return }
    var add = base
    add[kSecValueData as String] = d
    add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
    SecItemAdd(add as CFDictionary, nil)
  }
}

/// The last snapshot of each Mac, so the app opens with something while it reconnects.
enum SnapshotCache {
  static var url: URL { FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("snapshots.json") }
  static func load() -> [String: Snapshot]? {
    (try? Data(contentsOf: url)).flatMap { try? NolidJSON.decoder.decode([String: Snapshot].self, from: $0) }
  }
  static func save(_ s: [String: Snapshot]) { try? NolidJSON.encoder.encode(s).write(to: url, options: .atomic) }
}

/// The Lock Screen / Dynamic Island view of each Mac while it's kept awake.
@MainActor
enum LiveActivities {
  static func current(_ macId: String) -> Activity<NolidActivityAttributes>? {
    Activity<NolidActivityAttributes>.activities.first { $0.attributes.macId == macId }
  }

  static func update(macId: String, name: String, snapshot s: Snapshot) {
    let first = s.jobs.first
    let state = NolidActivityAttributes.ContentState(
      awake: s.awake, title: first?.title ?? (s.sleepAt != nil ? "Waiting for more work" : "Kept awake"),
      message: first?.message, jobCount: s.jobs.count, progress: first?.progress, startedAt: first?.startedAt,
      sleepAt: s.sleepAt, battery: s.power.batteryPercent, onBattery: s.power.onBattery, needsYou: false)
    let content = ActivityContent(state: state, staleDate: Date().addingTimeInterval(15 * 60))
    let wanted = s.awake && (!s.jobs.isEmpty || s.sleepAt != nil)
    if let a = current(macId) {
      Task { wanted ? await a.update(content) : await a.end(content, dismissalPolicy: .after(Date().addingTimeInterval(120))) }
    } else if wanted, !s.jobs.isEmpty, ActivityAuthorizationInfo().areActivitiesEnabled {
      // Starting needs the app in the foreground; from a background wake this may be refused, and
      // the next snapshot while the app is open starts it.
      _ = try? Activity.request(attributes: NolidActivityAttributes(macId: macId, macName: name), content: content)
    }
  }

  static func markNeedsYou(macId: String) {
    guard let a = current(macId) else { return }
    var st = a.content.state
    st.needsYou = true
    Task { await a.update(ActivityContent(state: st, staleDate: a.content.staleDate)) }
  }

  static func end(macId: String) {
    guard let a = current(macId) else { return }
    Task { await a.end(nil, dismissalPolicy: .immediate) }
  }
}
