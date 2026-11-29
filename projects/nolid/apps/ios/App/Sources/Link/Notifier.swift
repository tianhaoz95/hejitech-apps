import Foundation
import NolidKit
import UserNotifications

/// Local notifications for the Mac's notices. iOS shows them on a worn Apple Watch when the phone
/// is locked, with the same buttons, so the watch needs no app of its own.
enum Notifier {
  static let jobCategory = "NOLID_JOB"
  static let macCategory = "NOLID_MAC"
  static let extendAction = "EXTEND_1H"
  static let sleepAction = "SLEEP_NOW"

  static func register() {
    let extend = UNNotificationAction(identifier: extendAction, title: "+1 hour", options: [])
    let sleep = UNNotificationAction(identifier: sleepAction, title: "Let it sleep", options: [.destructive])
    UNUserNotificationCenter.current().setNotificationCategories([
      UNNotificationCategory(identifier: jobCategory, actions: [extend, sleep], intentIdentifiers: []),
      UNNotificationCategory(identifier: macCategory, actions: [sleep], intentIdentifiers: []),
    ])
  }

  static func requestPermission() async -> Bool {
    (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
  }

  static func post(_ n: Notice, mac: Pairing) {
    let c = UNMutableNotificationContent()
    c.title = n.title
    c.subtitle = mac.name
    if let b = n.body { c.body = b }
    c.sound = n.level == .info ? nil : .default
    c.threadIdentifier = mac.id
    c.interruptionLevel = (n.level == .needsInput || n.level == .warning || n.level == .failed) ? .timeSensitive : .active
    c.userInfo = ["mac": mac.id, "job": n.jobId ?? ""]
    // A job that's still open can get more time; everything else offers "Let it sleep".
    c.categoryIdentifier = (n.level == .needsInput || n.level == .warning) && n.jobId != nil ? jobCategory : macCategory
    UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: n.id, content: c, trigger: nil))
  }
}
