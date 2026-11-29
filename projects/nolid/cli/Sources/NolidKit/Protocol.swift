import Foundation

/// Everything the daemon, the CLI, the MCP server, the phone link and the iPhone app say to each
/// other. One JSON object per line on the daemon's Unix socket; the same types, encrypted and
/// framed, over Bluetooth (Wire.swift).

public enum JobSource: String, Codable, Sendable {
  case cli, mcp, hook, phone
}

public struct Job: Codable, Sendable, Equatable, Identifiable {
  public var id: String
  /// The caller's own id (a Claude Code session id): starting a job with an open job's key renews it.
  public var key: String?
  public var title: String
  public var source: JobSource
  public var message: String?
  /// 0…1 when the caller knows it.
  public var progress: Double?
  /// The job ends when this process exits.
  public var pid: Int32?
  public var startedAt: Date
  public var updatedAt: Date
  /// The job is abandoned when nothing renews it for this long (nil: no lease).
  public var leaseSeconds: Double?
  /// Hard cap from the start (nil: none). Extended from the phone ("+1 hour").
  public var endsAt: Date?
  /// How long the Mac stays awake after this job ends, waiting for more work.
  public var idleSeconds: Double

  public init(id: String, key: String? = nil, title: String, source: JobSource, message: String? = nil,
              progress: Double? = nil, pid: Int32? = nil, startedAt: Date, updatedAt: Date,
              leaseSeconds: Double? = nil, endsAt: Date? = nil, idleSeconds: Double) {
    self.id = id; self.key = key; self.title = title; self.source = source; self.message = message
    self.progress = progress; self.pid = pid; self.startedAt = startedAt; self.updatedAt = updatedAt
    self.leaseSeconds = leaseSeconds; self.endsAt = endsAt; self.idleSeconds = idleSeconds
  }
}

public enum JobOutcome: String, Codable, Sendable, CaseIterable {
  /// The caller said it finished well / badly.
  case succeeded, failed
  /// Someone stopped it (Ctrl-C, "Sleep now", the phone).
  case cancelled
  /// Its process exited.
  case ended
  /// Nothing renewed its lease.
  case abandoned
  /// It hit its time limit.
  case expired
  /// A safety rule stopped it (low battery, heat).
  case stopped

  /// Whether the Mac keeps waiting `idleSeconds` for more work after a job ends this way.
  public var keepsGrace: Bool {
    switch self {
    case .succeeded, .failed, .ended: return true
    case .cancelled, .abandoned, .expired, .stopped: return false
    }
  }
}

public struct ClosedJob: Codable, Sendable, Equatable {
  public var job: Job
  public var outcome: JobOutcome
  public var summary: String?
  public var closedAt: Date
  public init(job: Job, outcome: JobOutcome, summary: String?, closedAt: Date) {
    self.job = job; self.outcome = outcome; self.summary = summary; self.closedAt = closedAt
  }
}

public enum Thermal: String, Codable, Sendable, Comparable {
  case nominal, fair, serious, critical
  var rank: Int { switch self { case .nominal: 0; case .fair: 1; case .serious: 2; case .critical: 3 } }
  public static func < (a: Thermal, b: Thermal) -> Bool { a.rank < b.rank }
}

public struct PowerInfo: Codable, Sendable, Equatable {
  public var batteryPercent: Int?
  public var onBattery: Bool
  public var charging: Bool
  public var lidClosed: Bool?
  public var thermal: Thermal
  public init(batteryPercent: Int?, onBattery: Bool, charging: Bool, lidClosed: Bool?, thermal: Thermal) {
    self.batteryPercent = batteryPercent; self.onBattery = onBattery; self.charging = charging
    self.lidClosed = lidClosed; self.thermal = thermal
  }
  public static let unknown = PowerInfo(batteryPercent: nil, onBattery: false, charging: false, lidClosed: nil, thermal: .nominal)
}

public struct Snapshot: Codable, Sendable, Equatable {
  public var macId: String?
  public var macName: String
  public var version: String
  /// Sleep is disabled right now (by this daemon or another holder).
  public var awake: Bool
  /// Why: "2 jobs", "waiting for more work until 14:30", "battery low", "idle".
  public var reason: String
  /// When the idle grace ends and the Mac may sleep again (nil while jobs run or when asleep).
  public var sleepAt: Date?
  public var jobs: [Job]
  public var recent: [ClosedJob]
  public var power: PowerInfo
  /// A safety rule is holding sleep enabled ("battery low", "too hot").
  public var blockedBy: String?
  public var phoneWalking: Bool?
  public var at: Date

  public init(macId: String? = nil, macName: String, version: String, awake: Bool, reason: String, sleepAt: Date?,
              jobs: [Job], recent: [ClosedJob], power: PowerInfo, blockedBy: String?, phoneWalking: Bool?, at: Date) {
    self.macId = macId; self.macName = macName; self.version = version; self.awake = awake; self.reason = reason
    self.sleepAt = sleepAt; self.jobs = jobs; self.recent = recent; self.power = power; self.blockedBy = blockedBy
    self.phoneWalking = phoneWalking; self.at = at
  }
}

public enum NoticeLevel: String, Codable, Sendable, CaseIterable {
  case info, done, failed, warning
  /// An agent is blocked on the user.
  case needsInput = "needs_input"
}

public struct Notice: Codable, Sendable, Equatable, Identifiable {
  public var id: String
  public var title: String
  public var body: String?
  public var level: NoticeLevel
  public var jobId: String?
  public var at: Date
  public init(id: String = UUID().uuidString, title: String, body: String? = nil, level: NoticeLevel, jobId: String? = nil, at: Date = Date()) {
    self.id = id; self.title = title; self.body = body; self.level = level; self.jobId = jobId; self.at = at
  }
}

public enum Op: String, Codable, Sendable {
  case ping, status, start, update, finish, notify, extend, cancel
  case sleepNow = "sleep_now"
  /// The phone reports whether its owner is walking (the in-a-bag warning).
  case activity
  /// Stream events (snapshots, notices) on this connection.
  case subscribe
}

public struct Request: Codable, Sendable, Equatable {
  public var op: Op
  public var id: String?
  public var key: String?
  public var title: String?
  public var message: String?
  public var progress: Double?
  public var pid: Int32?
  public var source: JobSource?
  public var leaseSeconds: Double?
  /// Relative: the job ends this many seconds from now.
  public var forSeconds: Double?
  public var idleSeconds: Double?
  public var outcome: JobOutcome?
  public var summary: String?
  public var body: String?
  public var level: NoticeLevel?
  public var seconds: Double?
  public var walking: Bool?

  public init(op: Op, id: String? = nil, key: String? = nil, title: String? = nil, message: String? = nil,
              progress: Double? = nil, pid: Int32? = nil, source: JobSource? = nil, leaseSeconds: Double? = nil,
              forSeconds: Double? = nil, idleSeconds: Double? = nil, outcome: JobOutcome? = nil, summary: String? = nil,
              body: String? = nil, level: NoticeLevel? = nil, seconds: Double? = nil, walking: Bool? = nil) {
    self.op = op; self.id = id; self.key = key; self.title = title; self.message = message; self.progress = progress
    self.pid = pid; self.source = source; self.leaseSeconds = leaseSeconds; self.forSeconds = forSeconds
    self.idleSeconds = idleSeconds; self.outcome = outcome; self.summary = summary; self.body = body
    self.level = level; self.seconds = seconds; self.walking = walking
  }
}

public struct Response: Codable, Sendable {
  public var ok: Bool
  public var error: String?
  public var job: Job?
  public var closed: ClosedJob?
  public var snapshot: Snapshot?
  public init(ok: Bool, error: String? = nil, job: Job? = nil, closed: ClosedJob? = nil, snapshot: Snapshot? = nil) {
    self.ok = ok; self.error = error; self.job = job; self.closed = closed; self.snapshot = snapshot
  }
  public static func failure(_ message: String) -> Response { Response(ok: false, error: message) }
}

public struct Event: Codable, Sendable, Equatable {
  public enum Kind: String, Codable, Sendable { case snapshot, notice }
  public var kind: Kind
  public var snapshot: Snapshot?
  public var notice: Notice?
  public static func snapshot(_ s: Snapshot) -> Event { Event(kind: .snapshot, snapshot: s, notice: nil) }
  public static func notice(_ n: Notice) -> Event { Event(kind: .notice, snapshot: nil, notice: n) }
}

public enum NolidJSON {
  public static let encoder: JSONEncoder = {
    let e = JSONEncoder()
    e.dateEncodingStrategy = .millisecondsSince1970
    e.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
    return e
  }()
  public static let decoder: JSONDecoder = {
    let d = JSONDecoder()
    d.dateDecodingStrategy = .millisecondsSince1970
    return d
  }()
  public static func line<T: Encodable>(_ value: T) throws -> Data {
    var d = try encoder.encode(value)
    d.append(0x0A)
    return d
  }
}
