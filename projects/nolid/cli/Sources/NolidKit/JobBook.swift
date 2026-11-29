import Foundation

/// The defaults the daemon starts with (`nolid install --idle 45m` changes idle).
public struct Policy: Codable, Sendable, Equatable {
  /// After the last job ends the Mac stays awake this long, waiting for more work.
  public var idleSeconds: Double = 30 * 60
  /// Agent jobs with no process to watch are abandoned when nothing renews them for this long.
  public var leaseSeconds: Double = 60 * 60
  /// Every job ends after this long unless it's extended.
  public var maxSeconds: Double = 12 * 60 * 60
  /// On battery at or below this, sleep comes back and jobs stop.
  public var lowBatteryPercent: Int = 10
  public init() {}
}

public enum JobError: Error, CustomStringConvertible, Equatable {
  case notFound(String)
  case invalid(String)
  public var description: String {
    switch self {
    case .notFound(let id): return "no open job \(id)"
    case .invalid(let why): return why
    }
  }
}

/// Open jobs, recently closed ones, and whether the Mac should stay awake. Pure: the caller passes
/// the time and how to check a process, so every rule is testable without a daemon.
public struct JobBook: Sendable {
  public private(set) var jobs: [Job] = []
  public private(set) var recent: [ClosedJob] = []
  /// The Mac stays awake until then (the idle grace after the last job).
  public private(set) var graceUntil: Date?
  public var policy: Policy

  public init(policy: Policy = Policy()) { self.policy = policy }

  // MARK: changes

  public mutating func start(_ r: Request, now: Date) throws -> Job {
    let title = (r.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    if let key = r.key, let i = jobs.firstIndex(where: { $0.key == key }) {
      if !title.isEmpty { jobs[i].title = title }
      if let m = r.message { jobs[i].message = m }
      if let p = r.progress { jobs[i].progress = Self.clamp(p) }
      if let pid = r.pid { jobs[i].pid = pid }
      jobs[i].updatedAt = now
      return jobs[i]
    }
    let source = r.source ?? .cli
    let lease = r.leaseSeconds ?? ((r.pid == nil && source != .cli) ? policy.leaseSeconds : nil)
    let limit = r.forSeconds.map { min($0, policy.maxSeconds) } ?? policy.maxSeconds
    guard limit > 0 else { throw JobError.invalid("the duration must be positive") }
    let job = Job(
      id: Self.newId(), key: r.key, title: title.isEmpty ? "Keep awake" : String(title.prefix(200)), source: source,
      message: r.message.map { String($0.prefix(500)) }, progress: r.progress.map(Self.clamp), pid: r.pid,
      startedAt: now, updatedAt: now, leaseSeconds: lease.map { max($0, 30) }, endsAt: now.addingTimeInterval(limit),
      idleSeconds: max(0, r.idleSeconds ?? policy.idleSeconds))
    jobs.append(job)
    return job
  }

  public mutating func update(_ r: Request, now: Date) throws -> Job {
    let i = try index(r)
    if let m = r.message { jobs[i].message = String(m.prefix(500)) }
    if let p = r.progress { jobs[i].progress = Self.clamp(p) }
    if let t = r.title, !t.isEmpty { jobs[i].title = String(t.prefix(200)) }
    jobs[i].updatedAt = now
    return jobs[i]
  }

  /// Renews every lease of jobs a process owns (an MCP server calling any tool is alive).
  public mutating func renew(pid: Int32, now: Date) {
    for i in jobs.indices where jobs[i].pid == pid { jobs[i].updatedAt = now }
  }

  @discardableResult
  public mutating func finish(_ r: Request, now: Date) throws -> ClosedJob {
    let i = try index(r)
    return close(at: i, outcome: r.outcome ?? .succeeded, summary: r.summary, now: now)
  }

  public mutating func extend(_ r: Request, now: Date) throws -> Job {
    let i = try index(r)
    let seconds = r.seconds ?? 3600
    guard seconds > 0 else { throw JobError.invalid("extend needs a positive number of seconds") }
    let base = max(jobs[i].endsAt ?? now, now)
    jobs[i].endsAt = base.addingTimeInterval(seconds)
    jobs[i].updatedAt = now
    return jobs[i]
  }

  /// Ends every job and the idle grace: the Mac may sleep now.
  @discardableResult
  public mutating func endAll(_ outcome: JobOutcome, summary: String?, now: Date) -> [ClosedJob] {
    var closed: [ClosedJob] = []
    while !jobs.isEmpty { closed.append(close(at: 0, outcome: outcome, summary: summary, now: now)) }
    graceUntil = nil
    return closed
  }

  /// Applies the lease, process and time rules. Returns the jobs it closed.
  public mutating func tick(now: Date, isAlive: (Int32) -> Bool) -> [ClosedJob] {
    var closed: [ClosedJob] = []
    var i = 0
    while i < jobs.count {
      let j = jobs[i]
      if let pid = j.pid, !isAlive(pid) {
        closed.append(close(at: i, outcome: .ended, summary: nil, now: now)); continue
      }
      if let lease = j.leaseSeconds, now.timeIntervalSince(j.updatedAt) > lease {
        closed.append(close(at: i, outcome: .abandoned, summary: "Nothing heard for \(Duration.words(lease))", now: now)); continue
      }
      if let end = j.endsAt, now >= end {
        let limit = end.timeIntervalSince(j.startedAt)
        closed.append(close(at: i, outcome: .expired, summary: "Reached its \(Duration.words(limit)) limit", now: now)); continue
      }
      i += 1
    }
    if let g = graceUntil, now >= g { graceUntil = nil }
    return closed
  }

  private mutating func close(at i: Int, outcome: JobOutcome, summary: String?, now: Date) -> ClosedJob {
    let job = jobs.remove(at: i)
    let c = ClosedJob(job: job, outcome: outcome, summary: summary.map { String($0.prefix(500)) }, closedAt: now)
    recent.insert(c, at: 0)
    if recent.count > 20 { recent.removeLast(recent.count - 20) }
    if outcome.keepsGrace, job.idleSeconds > 0 {
      let until = now.addingTimeInterval(job.idleSeconds)
      graceUntil = max(graceUntil ?? until, until)
    }
    return c
  }

  // MARK: state

  public struct Want: Equatable, Sendable {
    public var awake: Bool
    public var reason: String
    public var sleepAt: Date?
  }

  public func want(now: Date) -> Want {
    if !jobs.isEmpty {
      return Want(awake: true, reason: jobs.count == 1 ? "1 job" : "\(jobs.count) jobs", sleepAt: nil)
    }
    if let g = graceUntil, g > now {
      return Want(awake: true, reason: "waiting for more work", sleepAt: g)
    }
    return Want(awake: false, reason: "idle", sleepAt: nil)
  }

  private func index(_ r: Request) throws -> Int {
    if let id = r.id, let i = jobs.firstIndex(where: { $0.id == id }) { return i }
    if let key = r.key, let i = jobs.firstIndex(where: { $0.key == key }) { return i }
    if r.id == nil, r.key == nil { throw JobError.invalid("which job? pass its id") }
    throw JobError.notFound(r.id ?? r.key ?? "")
  }

  static func clamp(_ p: Double) -> Double { min(1, max(0, p.isFinite ? p : 0)) }

  static func newId() -> String {
    let alphabet = Array("abcdefghjkmnpqrstuvwxyz23456789")
    return "j_" + String((0..<6).map { _ in alphabet.randomElement()! })
  }
}

/// "90m", "1h30m", "2h", "45s", "3600" (seconds) ↔ seconds, and seconds → "1 h 30 min".
public enum Duration {
  public static func parse(_ text: String) -> Double? {
    let s = text.lowercased().trimmingCharacters(in: .whitespaces)
    if s.isEmpty { return nil }
    if let n = Double(s), n > 0 { return n }
    var total = 0.0, number = ""
    var sawUnit = false
    for ch in s {
      if ch.isNumber || ch == "." { number.append(ch); continue }
      guard let n = Double(number) else { return nil }
      switch ch {
      case "d": total += n * 86400
      case "h": total += n * 3600
      case "m": total += n * 60
      case "s": total += n
      default: return nil
      }
      number = ""; sawUnit = true
    }
    if !number.isEmpty { return nil }
    return sawUnit && total > 0 ? total : nil
  }

  public static func words(_ seconds: Double) -> String {
    let s = Int(seconds.rounded())
    if s < 60 { return "\(s) s" }
    let h = s / 3600, m = (s % 3600) / 60
    if h == 0 { return "\(m) min" }
    return m == 0 ? "\(h) h" : "\(h) h \(m) min"
  }
}
