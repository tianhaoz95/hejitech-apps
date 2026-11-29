import Foundation

/// When nolid gives sleep back on its own, whatever the jobs want.
public enum Safety {
  public struct Verdict: Equatable, Sendable {
    /// Sleep must come back now (jobs are stopped): "Battery at 9%", "The Mac is too hot".
    public var block: String?
    /// Worth telling the user, once: "Your Mac may be in your bag and is getting warm".
    public var warning: String?
  }

  /// `latched` is the block from the last check: it holds until the cause is clearly gone
  /// (charging or 5 points above the limit; heat back to fair or below), so it doesn't flap.
  public static func check(power: PowerInfo, phoneWalking: Bool?, policy: Policy, latched: String?) -> Verdict {
    var v = Verdict()
    if let pct = power.batteryPercent, power.onBattery, !power.charging {
      if pct <= policy.lowBatteryPercent {
        v.block = "Battery at \(pct)%"
      } else if latched?.hasPrefix("Battery") == true, pct < policy.lowBatteryPercent + 5 {
        v.block = latched
      }
    }
    if v.block == nil {
      if power.thermal == .critical {
        v.block = "The Mac is too hot"
      } else if latched == "The Mac is too hot", power.thermal >= .serious {
        v.block = latched
      }
    }
    let bagLikely = power.lidClosed == true && power.onBattery && phoneWalking == true
    if v.block == nil, bagLikely, power.thermal >= .serious {
      v.warning = "Your Mac may be in your bag and is getting warm"
    }
    return v
  }
}
