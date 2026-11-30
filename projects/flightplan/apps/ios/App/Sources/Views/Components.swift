import SwiftUI

/// The one visual idea of the design: agent-placed things have a dashed edge and say why.
struct AgentEdge: View {
  var color: Color = Theme.agent
  var body: some View {
    Rectangle()
      .stroke(color, style: StrokeStyle(lineWidth: 2.5, dash: [3.5, 2.5]))
      .frame(width: 1.5)
  }
}

struct SolidEdge: View {
  var color: Color
  var body: some View { RoundedRectangle(cornerRadius: 1.5).fill(color).frame(width: 3) }
}

struct Bar: View {
  var value: Double
  var tint: Color = .accentColor
  var body: some View {
    GeometryReader { g in
      ZStack(alignment: .leading) {
        Capsule().fill(Color.secondary.opacity(0.18))
        Capsule().fill(tint).frame(width: max(4, g.size.width * min(1, max(0, value))))
      }
    }
    .frame(height: 4)
  }
}

/// A time-ordered row: time on the left, title and caption, solid or dashed edge.
struct TimeRow: View {
  var item: CalItem
  var showTime = true
  var body: some View {
    HStack(spacing: 10) {
      if showTime {
        Text(item.allDay ? "all-day" : Fmt.time(item.start))
          .font(.subheadline.monospacedDigit())
          .foregroundStyle(.secondary)
          .lineLimit(1).minimumScaleFactor(0.75).frame(width: 72, alignment: .leading)
      }
      Group { if item.isAgent { AgentEdge() } else { SolidEdge(color: item.color) } }
        .frame(height: 34)
      VStack(alignment: .leading, spacing: 2) {
        Text(item.title).font(.body).lineLimit(1)
        Text(caption).font(.caption).foregroundStyle(item.isAgent ? Theme.agent : .secondary).lineLimit(1)
      }
      Spacer(minLength: 0)
    }
  }
  var caption: String {
    switch item.kind {
    case .block: return "\(item.placedBy ?? "Planner") · \(item.why ?? "")"
    case .busy: return "Another space · busy"
    case .entry: return item.allDay ? "Yours · all day" : "Yours · \(Fmt.mins(item.minutes))"
    }
  }
}

struct RunRow: View {
  var run: Run
  var body: some View {
    HStack(spacing: 10) {
      Text(run.status != "running" ? "—" : (run.isWaiting ? "—" : Fmt.time(run.end)))
        .font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
        .lineLimit(1).minimumScaleFactor(0.75).frame(width: 72, alignment: .leading)
      VStack(alignment: .leading, spacing: 4) {
        Text(run.title).lineLimit(1)
        if run.isWaiting {
          HStack(spacing: 4) {
            Image(systemName: "hand.raised.fill")
            Text(run.note ?? "Waiting on you · answer in \(run.agent_name)").lineLimit(1)
          }
          .font(.caption.weight(.medium)).foregroundStyle(Theme.waiting)
        } else if run.status == "running" {
          HStack(spacing: 6) {
            Text("\(run.agent_name) · \(run.lane) · \(Int(run.progress * 100))%").font(.caption).foregroundStyle(.secondary).lineLimit(1)
            if run.cancel_requested { Text("stopping").font(.caption2.weight(.semibold)).foregroundStyle(.red) }
          }
          Bar(value: run.progress, tint: Theme.agent.opacity(0.7))
        } else {
          Text("\(run.agent_name) · \(run.status)").font(.caption).foregroundStyle(run.status == "failed" ? .red : .secondary)
        }
      }
    }
  }
}

struct LandingCard: View {
  var landing: Landing
  var spaceName: String?
  var body: some View {
    VStack(alignment: .leading, spacing: 6) {
      HStack {
        Text([spaceName?.uppercased(), landing.agent_name.uppercased(), Fmt.time(landing.created_at)].compactMap { $0 }.joined(separator: " · "))
          .font(.caption2.weight(.semibold)).foregroundStyle(.secondary).lineLimit(1)
        Spacer()
        if let e = landing.expires_at {
          Text("expires \(Fmt.relative(e))").font(.caption2.weight(.semibold)).foregroundStyle(.orange)
        }
      }
      Text(landing.title).font(.headline)
      Text(landing.decision).font(.subheadline).foregroundStyle(.secondary)
      if let rec = landing.recommendedLabel {
        Label("Recommends \(rec)", systemImage: "checkmark.circle.fill").font(.subheadline.weight(.medium)).foregroundStyle(.green)
      }
      HStack(spacing: 12) {
        if !landing.blocks.isEmpty { Text("unblocks \(landing.blocks.count)") }
        Text("skim \(landing.skim.min) min")
        Text("deep \(landing.calibrated_min) min")
      }
      .font(.caption).foregroundStyle(.secondary)
    }
    .padding(.vertical, 4)
  }
}

struct EmptyRow: View {
  var text: String
  var icon: String = "checkmark.circle"
  var body: some View {
    Label(text, systemImage: icon).foregroundStyle(.secondary)
  }
}
