import Foundation

// Mirrors of the server's records (services/server/src/core/types.ts). Unknown fields are ignored,
// so an older app keeps working against a newer server.

struct ServerInfo: Codable, Hashable {
  var name: String
  var space_name: String
  var display_policy: String // side_by_side | busy | separate
  var version: String
  var schema: String?
}

struct Settings: Codable, Hashable {
  var timezone: String
  var auto_accept_first_plan: Bool
}

struct Entry: Codable, Identifiable, Hashable {
  struct Source: Codable, Hashable { var kind: String; var external_id: String; var calendar: String? }
  var id: String
  var title: String
  var start: Date
  var end: Date
  var all_day: Bool
  var busy: Bool
  var category: String // work | life
  var notes: String?
  var source: Source?
}

struct Block: Codable, Identifiable, Hashable {
  var id: String
  var kind: String // focus | review | launch
  var title: String
  var start: Date
  var end: Date
  var refs: [String]
  var why: String
  var placed_by: String
  var placed_by_name: String
  var plan_id: String?
}

struct ProposedBlock: Codable, Hashable {
  var id: String?
  var kind: String
  var title: String
  var start: Date
  var end: Date
  var refs: [String]
  var why: String
}

struct Plan: Codable, Identifiable, Hashable {
  var id: String
  var day: String
  var status: String // draft | accepted
  var blocks: [ProposedBlock]
  var note: String?
  var warnings: [String]
  var placed_by: String
  var placed_by_name: String
  var created_at: Date
  var decided_at: Date?
}

struct Estimate: Codable, Hashable {
  var launch_min: Int
  var run_min: Int
  var land_min: Int
  var likely_interruptions: Int
}

struct TaskItem: Codable, Identifiable, Hashable {
  var id: String
  var title: String
  var kind: String // focus | supervise | delegate
  var est: Estimate
  var blocks: [String]
  var blocked_by: [String]
  var spec_ref: String?
  var open_questions: [String]
  var status: String // proposed | todo | running | review | done | dropped
  var agent_may_start: Bool
  var priority: Int
  var created_by: String
  var created_by_name: String
  var created_at: Date
}

struct Run: Codable, Identifiable, Hashable {
  var id: String
  var task_id: String?
  var title: String
  var lane: String
  var agent: String
  var agent_name: String
  var started_at: Date
  var expected_end: Date
  var ended_at: Date?
  var progress: Double
  var eta: Date?
  var health: String // ok | waiting | failed
  var note: String?
  var status: String // running | landed | failed | withdrawn | cancelled
  var cancel_requested: Bool
  var last_heartbeat_at: Date

  var end: Date { ended_at ?? eta ?? expected_end }
  var isWaiting: Bool { status == "running" && health == "waiting" }
}

struct Option: Codable, Hashable, Identifiable { var id: String; var label: String }

struct Landing: Codable, Identifiable, Hashable {
  struct Skim: Codable, Hashable { var min: Int; var summary: String }
  struct Deep: Codable, Hashable { var min: Int; var artifact_ref: String? }
  var id: String
  var run_id: String?
  var title: String
  var decision: String
  var options: [Option]
  var recommendation: String?
  var skim: Skim
  var deep: Deep
  var blocks: [String]
  var expires_at: Date?
  var calibrated_min: Int
  var agent: String
  var agent_name: String
  var status: String // pending | decided
  var chosen_option: String?
  var note: String?
  var review_started_at: Date?
  var decided_at: Date?
  var created_at: Date

  var isExpired: Bool { status == "pending" && (expires_at.map { $0 < Date() } ?? false) }
  var recommendedLabel: String? { options.first { $0.id == recommendation }?.label ?? recommendation }
}

struct RoutineWindow: Codable, Hashable {
  var kind: String // focus | review | launch | life | no_agents
  var days: [Int]
  var start: String
  var end: String
  var label: String?
}

struct Routine: Codable, Identifiable, Hashable {
  var id: String
  var status: String
  var windows: [RoutineWindow]
  var daily_cap_min: Int
  var day_start: String
  var quiet_start: String
  var notes: String?
  var why: String?
  var proposed_by: String
  var proposed_by_name: String
  var created_at: Date
}

struct Agent: Codable, Identifiable, Hashable {
  struct Calibration: Codable, Hashable { var factor: Double; var samples: Int }
  var id: String
  var name: String
  var created_at: Date
  var last_seen_at: Date?
  var calibration: Calibration
}

struct UserInfo: Codable, Hashable { var id: String; var name: String }

/// GET /api/state: everything for a range in one call.
struct SpaceState: Codable {
  var server: ServerInfo
  var user: UserInfo
  var now: Date
  var from: Date
  var to: Date
  var version: Int
  var settings: Settings
  var routine: Routine
  var routine_draft: Routine?
  var entries: [Entry]
  var blocks: [Block]
  var plans: [Plan]
  var landings: [Landing]
  var tasks: [TaskItem]
  var runs: [Run]
  var agents: [Agent]
}

struct PairResponse: Codable {
  var token: String
  var user: UserInfo
  var space: ServerInfo
}

struct AgentSetup: Codable {
  var mcp_url: String
  var claude_code: String
  var hook_url: String
}

struct NewAgentResponse: Codable {
  var agent: Agent
  var token: String
  var setup: AgentSetup
}

struct APIErrorBody: Codable {
  struct E: Codable { var code: String; var message: String }
  var error: E
}

enum JSONCoding {
  static let decoder: JSONDecoder = {
    let d = JSONDecoder()
    let frac = ISO8601DateFormatter()
    frac.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    let plain = ISO8601DateFormatter()
    plain.formatOptions = [.withInternetDateTime]
    d.dateDecodingStrategy = .custom { dec in
      let s = try dec.singleValueContainer().decode(String.self)
      if let v = frac.date(from: s) ?? plain.date(from: s) { return v }
      throw DecodingError.dataCorrupted(.init(codingPath: dec.codingPath, debugDescription: "Bad date \(s)"))
    }
    return d
  }()

  static func iso(_ d: Date) -> String {
    let f = ISO8601DateFormatter()
    f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    return f.string(from: d)
  }
}
