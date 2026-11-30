import BackgroundTasks
import SwiftUI

@main
struct FlightplanApp: App {
  @State private var model = AppModel()
  @Environment(\.scenePhase) private var phase

  init() {
    BGTaskScheduler.shared.register(forTaskWithIdentifier: Notifier.refreshID, using: nil) { task in
      Task { @MainActor in
        let m = AppModel()
        await m.refresh()
        await Notifier.shared.announceNewLandings(m)
        Notifier.shared.scheduleRefresh()
        task.setTaskCompleted(success: true)
      }
    }
  }

  var body: some Scene {
    WindowGroup {
      RootView()
        .environment(model)
        .task { if !LaunchArgs.noPrompts { await Notifier.shared.requestAuthorization() } }
    }
    .onChange(of: phase) { _, p in
      switch p {
      case .active: Task { await model.refresh() }
      case .background:
        model.relock()
        Notifier.shared.markLandingsSeen(model)
        Notifier.shared.scheduleRefresh()
      default: break
      }
    }
  }
}

/// Debug launch arguments (`-fpServer http://… -fpCode ABCD2345`, `-fpTab calendar`,
/// `-fpCalMode week`, `-fpOpen review`) to reach any screen without taps.
enum LaunchArgs {
  static var server: String? { UserDefaults.standard.string(forKey: "fpServer") }
  static var code: String? { UserDefaults.standard.string(forKey: "fpCode") }
  static var tab: String? { UserDefaults.standard.string(forKey: "fpTab") }
  static var calMode: String? { UserDefaults.standard.string(forKey: "fpCalMode") }
  static var open: String? { UserDefaults.standard.string(forKey: "fpOpen") }
  /// Screenshots: skip the notification permission prompt.
  static var noPrompts: Bool { UserDefaults.standard.bool(forKey: "fpNoPrompts") }
  /// Prefills "Add space" (e.g. when auto-pairing couldn't reach the server yet).
  static var pairPrefill: (server: String, code: String)? {
    #if DEBUG
    if let s = server, let c = code { return (s, c) }
    #endif
    return nil
  }
}
