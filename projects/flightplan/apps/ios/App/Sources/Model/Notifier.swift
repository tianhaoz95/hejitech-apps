import BackgroundTasks
import Foundation
import UserNotifications

/// Local notifications only (self-hosted servers have no push yet): a heads-up before agent-placed
/// blocks, and new landings found by a background refresh. Mid-run questions come from the agent's
/// own app, never from Flightplan.
@MainActor
final class Notifier {
  static let shared = Notifier()
  static let refreshID = "com.hejitech.flightplan.refresh"
  private let center = UNUserNotificationCenter.current()
  private let seenKey = "seenLandings"
  private let prefix = "fp.block."

  var enabled: Bool {
    get { UserDefaults.standard.object(forKey: "notify") as? Bool ?? true }
    set { UserDefaults.standard.set(newValue, forKey: "notify") }
  }

  func requestAuthorization() async {
    _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
  }

  func reschedule(_ model: AppModel) {
    let pending = model.pendingLandings
    center.setBadgeCount(pending.count)
    Task {
      let ids = await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(prefix) }
      center.removePendingNotificationRequests(withIdentifiers: ids)
      guard enabled else { return }
      let now = Date()
      let items = model.calItems(from: now, to: now.adding(days: 2)).filter { $0.kind == .block && $0.draftPlan == nil && $0.start > now.adding(minutes: 2) }
      for b in items.prefix(40) {
        let c = UNMutableNotificationContent()
        c.title = b.title
        c.body = [b.minutes > 0 ? Fmt.mins(b.minutes) : nil, b.why].compactMap { $0 }.joined(separator: " · ")
        c.sound = .default
        let fire = b.start.adding(minutes: -2)
        let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: fire)
        let req = UNNotificationRequest(identifier: prefix + b.id, content: c, trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false))
        try? await center.add(req)
      }
    }
  }

  /// After a background refresh: tell the owner about landings they haven't seen.
  func announceNewLandings(_ model: AppModel) async {
    guard enabled else { return }
    let seen = Set(UserDefaults.standard.stringArray(forKey: seenKey) ?? [])
    let pending = model.pendingLandings
    let fresh = pending.filter { !seen.contains($0.id) }
    UserDefaults.standard.set(pending.map(\.id), forKey: seenKey)
    guard !seen.isEmpty || UserDefaults.standard.bool(forKey: "announcedOnce") else {
      UserDefaults.standard.set(true, forKey: "announcedOnce")
      return
    }
    for l in fresh.prefix(3) {
      let c = UNMutableNotificationContent()
      c.title = "Landed: \(l.item.title)"
      c.body = "\(l.item.agent_name) · \(l.item.decision)"
      c.sound = .default
      try? await center.add(UNNotificationRequest(identifier: "fp.landing.\(l.id)", content: c, trigger: nil))
    }
  }

  func markLandingsSeen(_ model: AppModel) {
    UserDefaults.standard.set(model.pendingLandings.map(\.id), forKey: seenKey)
  }

  func scheduleRefresh() {
    let r = BGAppRefreshTaskRequest(identifier: Self.refreshID)
    r.earliestBeginDate = Date().addingTimeInterval(20 * 60)
    try? BGTaskScheduler.shared.submit(r)
  }
}
