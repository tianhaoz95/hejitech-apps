import NolidKit
import SwiftUI
import UserNotifications

@main
struct NolidApp: App {
  @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate
  @StateObject private var link = LinkModel.shared
  @Environment(\.scenePhase) private var phase

  var body: some Scene {
    WindowGroup {
      HomeView()
        .environmentObject(link)
        .onOpenURL { url in _ = link.pair(url.absoluteString) }
        .onChange(of: phase) { _, p in if p == .active { link.refresh() } }
    }
  }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
  func application(_ app: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
    UNUserNotificationCenter.current().delegate = self
    Notifier.register()
    // Also when iOS relaunches the app in the background for a Bluetooth event.
    MainActor.assumeIsolated {
      #if DEBUG
      // Tests: `-pair <code or link>` pairs at launch, like typing the code.
      if let i = CommandLine.arguments.firstIndex(of: "-pair"), i + 1 < CommandLine.arguments.count {
        _ = LinkModel.shared.pair(CommandLine.arguments[i + 1])
      }
      #endif
      LinkModel.shared.start()
    }
    return true
  }

  func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification) async -> UNNotificationPresentationOptions {
    [.banner, .list, .sound]
  }

  func userNotificationCenter(_ c: UNUserNotificationCenter, didReceive r: UNNotificationResponse) async {
    let info = r.notification.request.content.userInfo
    guard let mac = info["mac"] as? String else { return }
    let job = info["job"] as? String ?? ""
    await MainActor.run {
      switch r.actionIdentifier {
      case Notifier.extendAction where !job.isEmpty: LinkModel.shared.extend(mac, job: job)
      case Notifier.sleepAction: LinkModel.shared.sleepNow(mac)
      default: break
      }
    }
    // Give the Bluetooth write a moment before iOS suspends the app again.
    try? await Task.sleep(for: .seconds(3))
  }
}
