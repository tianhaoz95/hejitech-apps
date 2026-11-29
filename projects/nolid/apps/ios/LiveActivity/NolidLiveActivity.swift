import ActivityKit
import SwiftUI
import WidgetKit

@main
struct NolidWidgets: WidgetBundle {
  var body: some Widget { NolidLiveActivity() }
}

struct NolidLiveActivity: Widget {
  var body: some WidgetConfiguration {
    ActivityConfiguration(for: NolidActivityAttributes.self) { context in
      LockScreenView(name: context.attributes.macName, state: context.state)
        .padding(16)
        .activityBackgroundTint(Color(red: 0.06, green: 0.09, blue: 0.19))
        .activitySystemActionForegroundColor(.white)
    } dynamicIsland: { context in
      let s = context.state
      return DynamicIsland {
        DynamicIslandExpandedRegion(.leading) {
          Label(context.attributes.macName, systemImage: "laptopcomputer")
            .font(.caption).foregroundStyle(.secondary).lineLimit(1)
        }
        DynamicIslandExpandedRegion(.trailing) {
          if let start = s.startedAt {
            Text(start, style: .timer).font(.caption.monospacedDigit()).multilineTextAlignment(.trailing)
          } else if let at = s.sleepAt {
            Text(at, style: .time).font(.caption)
          }
        }
        DynamicIslandExpandedRegion(.bottom) {
          VStack(alignment: .leading, spacing: 4) {
            Text(s.title).font(.headline).lineLimit(1)
            if let m = s.message { Text(m).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
            if let p = s.progress { ProgressView(value: p).tint(.orange) }
          }
        }
      } compactLeading: {
        Image(systemName: s.needsYou ? "exclamationmark.bubble.fill" : "laptopcomputer")
          .foregroundStyle(s.needsYou ? .yellow : .orange)
      } compactTrailing: {
        if let start = s.startedAt {
          Text(start, style: .timer).monospacedDigit().frame(maxWidth: 44)
        } else {
          Text(s.jobCount == 0 ? "idle" : "\(s.jobCount)")
        }
      } minimal: {
        Image(systemName: "laptopcomputer").foregroundStyle(.orange)
      }
    }
  }
}

struct LockScreenView: View {
  let name: String
  let state: NolidActivityAttributes.ContentState

  var body: some View {
    VStack(alignment: .leading, spacing: 8) {
      HStack {
        Image(systemName: "laptopcomputer").foregroundStyle(.orange)
        Text(name).font(.subheadline.weight(.semibold))
        Spacer()
        if let b = state.battery {
          Label("\(b)%", systemImage: state.onBattery ? "battery.75percent" : "powerplug.fill")
            .font(.caption).foregroundStyle(.secondary)
        }
      }
      Text(state.title).font(.headline).lineLimit(1)
      HStack {
        if let m = state.message { Text(m).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
        Spacer()
        if let start = state.startedAt {
          Text(start, style: .timer).font(.caption.monospacedDigit()).multilineTextAlignment(.trailing)
        } else if let at = state.sleepAt {
          Text("Sleeps after \(at, style: .time)").font(.caption).foregroundStyle(.secondary)
        }
      }
      if let p = state.progress { ProgressView(value: p).tint(.orange) }
      if state.jobCount > 1 { Text("+\(state.jobCount - 1) more").font(.caption2).foregroundStyle(.secondary) }
    }
    .foregroundStyle(.white)
  }
}
