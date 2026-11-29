import ActivityKit
import Foundation

/// One Live Activity per paired Mac while it's kept awake.
struct NolidActivityAttributes: ActivityAttributes {
  struct ContentState: Codable, Hashable {
    var awake: Bool
    /// The first open job's title, or "Waiting for more work".
    var title: String
    var message: String?
    var jobCount: Int
    var progress: Double?
    var startedAt: Date?
    var sleepAt: Date?
    var battery: Int?
    var onBattery: Bool
    var needsYou: Bool
  }

  var macId: String
  var macName: String
}
