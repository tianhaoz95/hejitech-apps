import Foundation

/// "Try the demo": a Flightplan server that lives inside the app, so anyone (App Review included)
/// can use every screen without running a server. It answers the same API the real server does
/// (services/server/src/core/http.ts) through a URLProtocol on a reserved host, from an in-memory
/// sample day like the server's `demo` command. Nothing leaves the phone; it resets on relaunch.
enum Demo {
  static let host = "demo.flightplan.invalid"
  static let url = "https://\(host)"
  static let token = "fpd_demo"
  static func isDemo(_ space: Space) -> Bool { URL(string: space.url)?.host == host }
}

final class DemoURLProtocol: URLProtocol {
  override class func canInit(with request: URLRequest) -> Bool { request.url?.host == Demo.host }
  override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
  override func stopLoading() {}

  override func startLoading() {
    let body = request.httpBody ?? request.httpBodyStream.map(Self.read) ?? Data()
    let (status, data) = DemoServer.shared.handle(method: request.httpMethod ?? "GET", url: request.url!, body: body)
    let resp = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
    client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
    client?.urlProtocol(self, didLoad: data)
    client?.urlProtocolDidFinishLoading(self)
  }

  private static func read(_ s: InputStream) -> Data {
    s.open(); defer { s.close() }
    var d = Data(); var buf = [UInt8](repeating: 0, count: 16384)
    while s.hasBytesAvailable { let n = s.read(&buf, maxLength: buf.count); if n <= 0 { break }; d.append(buf, count: n) }
    return d
  }
}

final class DemoServer {
  static let shared = DemoServer()
  private let lock = NSLock()

  private var settings = Settings(timezone: TimeZone.current.identifier, auto_accept_first_plan: false)
  private var version = 2
  private var routine: Routine
  private var routineDraft: Routine?
  private var entries: [Entry] = []
  private var blocks: [Block] = []
  private var plans: [Plan] = []
  private var replaced: [String: [Block]] = [:]
  private var landings: [Landing] = []
  private var tasks: [TaskItem] = []
  private var runs: [Run] = []
  private var agents: [Agent] = []

  private let encoder: JSONEncoder = {
    let e = JSONEncoder()
    e.dateEncodingStrategy = .custom { d, enc in var c = enc.singleValueContainer(); try c.encode(JSONCoding.iso(d)) }
    return e
  }()

  private init() {
    let now = Date()
    routine = Routine(id: "rt_default", status: "active", windows: [
      RoutineWindow(kind: "focus", days: [1, 2, 3, 4, 5], start: "09:00", end: "11:30", label: "Morning focus"),
      RoutineWindow(kind: "review", days: [1, 2, 3, 4, 5], start: "13:30", end: "14:30", label: "Review"),
      RoutineWindow(kind: "launch", days: [1, 2, 3, 4, 5], start: "17:30", end: "18:00", label: "Launch before you log off"),
    ], daily_cap_min: 180, day_start: "08:00", quiet_start: "18:00", notes: "The starting routine.", why: nil, proposed_by: "me", proposed_by_name: "Flightplan", created_at: now)
    seed(now)
  }

  // MARK: sample day (mirrors services/server/src/core/demo.ts)

  private func at(_ day: Date, _ hhmm: String) -> Date {
    let p = hhmm.split(separator: ":").compactMap { Int($0) }
    return Calendar.current.date(bySettingHour: p[0], minute: p[1], second: 0, of: day)!
  }

  private func seed(_ now: Date) {
    let today = now.startOfDay, tomorrow = today.adding(days: 1)
    agents = [
      Agent(id: "ag_a", name: "Coding agent · api", created_at: now, last_seen_at: now.adding(minutes: -3), calibration: .init(factor: 1.4, samples: 9)),
      Agent(id: "ag_b", name: "Coding agent · web", created_at: now, last_seen_at: now.adding(minutes: -8), calibration: .init(factor: 1.1, samples: 4)),
      Agent(id: "ag_c", name: "Research agent", created_at: now, last_seen_at: now.adding(minutes: -1), calibration: .init(factor: 0.9, samples: 3)),
    ]
    func entry(_ day: Date, _ a: String, _ b: String, _ title: String, _ cat: String) {
      entries.append(Entry(id: "en_\(entries.count)", title: title, start: at(day, a), end: at(day, b), all_day: false, busy: true, category: cat))
    }
    for i in -1..<14 {
      let d = today.adding(days: i), w = d.isoWeekday
      if w <= 5 {
        entry(d, "09:30", "09:45", "Standup", "work")
        if w == 1 || w == 3 { entry(d, "15:00", "15:45", "1:1 with Priya", "work") }
        if w == 2 || w == 4 { entry(d, "16:30", "17:15", "School pickup", "life") }
        if w == 5 { entry(d, "11:00", "12:00", "Design review", "work") }
      }
      if i == 0 { entry(d, "12:00", "13:00", "Lunch with Sam", "life") }
      if i == 2 { entry(d, "13:00", "15:00", "Dentist", "life") }
    }
    entries.append(Entry(id: "en_bday", title: "Mom's birthday", start: today.adding(days: 3), end: today.adding(days: 4), all_day: true, busy: false, category: "life"))

    let est = Estimate(launch_min: 10, run_min: 90, land_min: 20, likely_interruptions: 1)
    func task(_ id: String, _ title: String, _ kind: String, _ status: String, by: Agent?, may: Bool = false, pri: Int = 50, q: [String] = [], e: Estimate = est) {
      tasks.append(TaskItem(id: id, title: title, kind: kind, est: e, blocks: [], blocked_by: [], spec_ref: nil, open_questions: q, status: status, agent_may_start: may, priority: pri, created_by: by?.id ?? "me", created_by_name: by?.name ?? "You", created_at: now))
    }
    task("tk_retries", "Design payment retries", "focus", "todo", by: nil, pri: 10, e: .init(launch_min: 0, run_min: 0, land_min: 0, likely_interruptions: 0))
    task("tk_migrate", "Migrate billing tests to the new fixtures", "delegate", "todo", by: agents[0], may: true, pri: 20)
    task("tk_flaky", "Find the flaky checkout test", "supervise", "proposed", by: agents[1], q: ["OK to quarantine it meanwhile?"], e: .init(launch_min: 5, run_min: 120, land_min: 15, likely_interruptions: 2))
    task("tk_index", "Add an index for the search query", "delegate", "proposed", by: agents[0], e: .init(launch_min: 5, run_min: 40, land_min: 10, likely_interruptions: 0))

    func run(_ id: String, _ title: String, _ a: Agent, lane: String, ago: Int, endsIn: Int, health: String = "ok", note: String? = nil, status: String = "running") {
      runs.append(Run(id: id, task_id: nil, title: title, lane: lane, agent: a.id, agent_name: a.name, started_at: now.adding(minutes: -ago), expected_end: now.adding(minutes: endsIn), ended_at: status == "running" ? nil : now.adding(minutes: endsIn), progress: status == "running" ? 0 : 1, eta: nil, health: health, note: note, status: status, cancel_requested: false, last_heartbeat_at: now.adding(minutes: -2)))
    }
    run("rn_a", "Refactor auth middleware", agents[0], lane: "local", ago: 70, endsIn: 40)
    run("rn_b", "Upgrade the web app to React 20", agents[1], lane: "cloud", ago: 50, endsIn: 95, health: "waiting", note: "Waiting for you · answer in its app")
    run("rn_c", "Benchmark GPU inference v3", agents[2], lane: "cluster", ago: 300, endsIn: 25)
    run("rn_d", "Cache layer prototypes A and B", agents[0], lane: "cluster", ago: 14 * 60, endsIn: -7 * 60, status: "landed")

    landings = [
      Landing(id: "ln_cache", run_id: "rn_d", title: "Cache layer: A or B?", decision: "Which cache layer should the API ship with?",
              options: [Option(id: "a", label: "A · in-process LRU"), Option(id: "b", label: "B · Redis with write-through")], recommendation: "b",
              skim: .init(min: 3, summary: "B is 38% faster at p95 under the replay load and survives restarts; A is simpler but cold-starts every deploy. B adds Redis to the stack (already in staging)."),
              deep: .init(min: 30, artifact_ref: "https://tianhaoz95.github.io/hejitech-apps/flightplan/agents"), blocks: ["tk_migrate", "Rate limiter", "Session store"],
              expires_at: nil, calibrated_min: 42, agent: agents[0].id, agent_name: agents[0].name, status: "pending", created_at: now.adding(minutes: -7 * 60)),
      Landing(id: "ln_gpu", run_id: nil, title: "GPU benchmark v3 results", decision: "Move inference to the new GPU pool?",
              options: [Option(id: "a", label: "Move now"), Option(id: "b", label: "Wait for v4 drivers")], recommendation: "a",
              skim: .init(min: 2, summary: "1.8× throughput at the same cost per token; two models need re-quantizing."), deep: .init(min: 15, artifact_ref: nil),
              blocks: [], expires_at: at(today.adding(days: 4), "17:00"), calibrated_min: 14, agent: agents[2].id, agent_name: agents[2].name, status: "pending", created_at: now.adding(minutes: -180)),
      Landing(id: "ln_daycare", run_id: nil, title: "Daycare enrollment form", decision: "Submit the filled-in form for the spring term?",
              options: [Option(id: "a", label: "Submit"), Option(id: "b", label: "I'll edit it first")], recommendation: "a",
              skim: .init(min: 2, summary: "Filled from last year's form; the new allergy question is answered \"none\"."), deep: .init(min: 5, artifact_ref: nil),
              blocks: [], expires_at: nil, calibrated_min: 5, agent: agents[2].id, agent_name: agents[2].name, status: "pending", created_at: now.adding(minutes: -30)),
    ]

    let todayBlocks = [
      ProposedBlock(id: "bk_1", kind: "focus", title: "Focus: payment retries design", start: at(today, "10:00"), end: at(today, "11:30"), refs: ["tk_retries"], why: "Your hardest thinking, in your morning window"),
      ProposedBlock(id: "bk_2", kind: "review", title: "Review: cache layer A or B", start: at(today, "13:30"), end: at(today, "14:15"), refs: ["ln_cache"], why: "Unblocks 3 tasks; 42 min calibrated"),
      ProposedBlock(id: "bk_3", kind: "review", title: "Skim: GPU benchmark v3", start: at(today, "14:15"), end: at(today, "14:30"), refs: ["ln_gpu"], why: "Expires Friday"),
      ProposedBlock(id: "bk_4", kind: "launch", title: "Launch overnight runs", start: at(today, "17:30"), end: at(today, "17:45"), refs: ["tk_migrate"], why: "2 runs ready · ~9 agent-hours overnight"),
    ]
    plans = [
      Plan(id: "pl_today", day: today.dayKey, status: "accepted", blocks: todayBlocks, note: "Focus first while you're fresh; reviews after lunch.", warnings: [], placed_by: "ag_a", placed_by_name: "Planner", created_at: now.adding(minutes: -90), decided_at: now.adding(minutes: -80)),
      Plan(id: "pl_tomorrow", day: tomorrow.dayKey, status: "draft", blocks: [
        ProposedBlock(id: nil, kind: "focus", title: "Focus: payment retries, part 2", start: at(tomorrow, "10:00"), end: at(tomorrow, "11:30"), refs: ["tk_retries"], why: "Finish the design while it's fresh"),
        ProposedBlock(id: nil, kind: "review", title: "Review: React 20 upgrade", start: at(tomorrow, "13:30"), end: at(tomorrow, "14:00"), refs: [], why: "Expected to land tonight"),
        ProposedBlock(id: nil, kind: "launch", title: "Launch: flaky test hunt", start: at(tomorrow, "17:30"), end: at(tomorrow, "17:45"), refs: ["tk_flaky"], why: "Runs overnight on CI"),
      ], note: "Reviews early, before the GPU decision expires; Thursday stays light.", warnings: [], placed_by: "ag_a", placed_by_name: "Planner", created_at: now.adding(minutes: -20), decided_at: nil),
    ]
    blocks = todayBlocks.map { b in Block(id: b.id!, kind: b.kind, title: b.title, start: b.start, end: b.end, refs: b.refs, why: b.why, placed_by: "ag_a", placed_by_name: "Planner", plan_id: "pl_today") }

    routineDraft = Routine(id: "rt_draft", status: "draft", windows: [
      RoutineWindow(kind: "focus", days: [1, 2, 3, 4, 5], start: "09:45", end: "12:00", label: "Deep work"),
      RoutineWindow(kind: "review", days: [1, 2, 3, 4, 5], start: "13:30", end: "14:30", label: "Reviews after lunch"),
      RoutineWindow(kind: "life", days: [2, 4], start: "16:15", end: "17:30", label: "School pickup"),
      RoutineWindow(kind: "launch", days: [1, 2, 3, 4, 5], start: "17:30", end: "18:00", label: "Launch before logging off"),
      RoutineWindow(kind: "no_agents", days: [6, 7], start: "08:00", end: "22:00", label: "Weekend"),
    ], daily_cap_min: 180, day_start: "08:30", quiet_start: "18:00", notes: "Best thinking before lunch. Fridays light. Never book weekends.",
       why: "From our chat: you think best mid-morning, pick up the kids Tue/Thu, and want weekends off.", proposed_by: "ag_c", proposed_by_name: "Research agent", created_at: now.adding(minutes: -20))
  }

  // MARK: API

  func handle(method: String, url: URL, body: Data) -> (Int, Data) {
    lock.lock(); defer { lock.unlock() }
    let o = (try? JSONSerialization.jsonObject(with: body)) as? [String: Any] ?? [:]
    let parts = url.path.split(separator: "/").map(String.init) // ["api", "landings", id, "decide"]
    guard parts.first == "api" else { return error(404, "No such route") }
    let rest = Array(parts.dropFirst())
    let now = Date()
    func id(_ i: Int) -> String { rest.count > i ? rest[i] : "" }
    func date(_ k: String) -> Date? { (o[k] as? String).flatMap { ISO8601DateFormatter.flexible($0) } }

    switch (method, rest.first ?? "", rest.count) {
    case ("GET", "info", _):
      return ok(ServerInfo(name: "Flightplan", space_name: "Demo", display_policy: "side_by_side", version: "demo", schema: "v1"))
    case ("GET", "state", _):
      return ok(state(now))
    case ("PATCH", "settings", _):
      if let v = o["auto_accept_first_plan"] as? Bool { settings.auto_accept_first_plan = v }
      if let tz = o["timezone"] as? String { settings.timezone = tz }
      return ok(settings)
    case ("POST", "entries", 1):
      guard let s = date("start"), let e = date("end"), let t = o["title"] as? String else { return error(400, "title, start and end are required") }
      entries.append(Entry(id: "en_\(UUID().uuidString.prefix(8))", title: t, start: s, end: e, all_day: o["all_day"] as? Bool ?? false, busy: !(o["all_day"] as? Bool ?? false), category: o["category"] as? String ?? "work", notes: o["notes"] as? String))
      version += 1; return ok(["ok": true])
    case ("PUT", "entries", 2) where id(1) == "import":
      let items = o["items"] as? [[String: Any]] ?? []
      entries.removeAll { $0.source?.kind == "ios-calendar" }
      for it in items {
        guard let s = (it["start"] as? String).flatMap(ISO8601DateFormatter.flexible), let e = (it["end"] as? String).flatMap(ISO8601DateFormatter.flexible) else { continue }
        entries.append(Entry(id: "en_\(UUID().uuidString.prefix(8))", title: it["title"] as? String ?? "Busy", start: s, end: e, all_day: it["all_day"] as? Bool ?? false, busy: it["busy"] as? Bool ?? true, category: it["category"] as? String ?? "work", source: .init(kind: "ios-calendar", external_id: it["external_id"] as? String ?? "", calendar: it["calendar"] as? String)))
      }
      version += 1; return ok(["upserted": items.count, "removed": 0, "version": version])
    case ("PATCH", "entries", 2):
      guard let i = entries.firstIndex(where: { $0.id == id(1) }) else { return error(404, "No such entry") }
      if let t = o["title"] as? String { entries[i].title = t }
      if let s = date("start") { entries[i].start = s }
      if let e = date("end") { entries[i].end = e }
      if let c = o["category"] as? String { entries[i].category = c }
      if let a = o["all_day"] as? Bool { entries[i].all_day = a }
      entries[i].notes = o["notes"] as? String ?? entries[i].notes
      version += 1; return ok(entries[i])
    case ("DELETE", "entries", 2):
      entries.removeAll { $0.id == id(1) }; version += 1; return ok(["ok": true])
    case ("PATCH", "blocks", 2):
      guard let i = blocks.firstIndex(where: { $0.id == id(1) }), let s = date("start"), let e = date("end") else { return error(404, "No such block") }
      blocks[i].start = s; blocks[i].end = e; blocks[i].placed_by = "me"; blocks[i].placed_by_name = "You"
      version += 1; return ok(["status": "ok"])
    case ("DELETE", "blocks", 2):
      blocks.removeAll { $0.id == id(1) }; version += 1; return ok(["ok": true])
    case ("POST", "plans", 3):
      guard let i = plans.firstIndex(where: { $0.id == id(1) }) else { return error(404, "No such plan") }
      switch id(2) {
      case "accept":
        guard plans[i].status == "draft" else { return error(404, "No such draft plan") }
        let day = Fmt.dayFromKey(plans[i].day) ?? now
        let old = blocks.filter { $0.start >= day && $0.start < day.adding(days: 1) }
        replaced[plans[i].id] = old
        blocks.removeAll { b in old.contains { $0.id == b.id } }
        for j in plans.indices where plans[j].day == plans[i].day && plans[j].status == "accepted" { plans[j].status = "superseded" }
        for (k, b) in plans[i].blocks.enumerated() {
          let bid = b.id ?? "bk_\(plans[i].id)_\(k)"
          plans[i].blocks[k].id = bid
          blocks.append(Block(id: bid, kind: b.kind, title: b.title, start: b.start, end: b.end, refs: b.refs, why: b.why, placed_by: plans[i].placed_by, placed_by_name: plans[i].placed_by_name, plan_id: plans[i].id))
        }
        plans[i].status = "accepted"; plans[i].decided_at = now
      case "reject":
        plans[i].status = "rejected"; plans[i].decided_at = now
      case "undo":
        let day = Fmt.dayFromKey(plans[i].day) ?? now
        blocks.removeAll { $0.start >= day && $0.start < day.adding(days: 1) }
        blocks.append(contentsOf: replaced[plans[i].id] ?? [])
        plans[i].status = "undone"
      default: return error(404, "No such route")
      }
      version += 1; return ok(plans[i])
    case ("POST", "landings", 3):
      guard let i = landings.firstIndex(where: { $0.id == id(1) }) else { return error(404, "No pending landing") }
      if id(2) == "start-review" { landings[i].review_started_at = landings[i].review_started_at ?? now; return ok(landings[i]) }
      landings[i].status = "decided"; landings[i].chosen_option = o["option"] as? String; landings[i].note = o["note"] as? String; landings[i].decided_at = now
      if let r = landings[i].run_id, let j = runs.firstIndex(where: { $0.id == r }) { runs[j].status = "landed" }
      return ok(landings[i])
    case ("POST", "tasks", 1):
      let kind = o["kind"] as? String ?? "focus"
      let runMin = (o["est"] as? [String: Any])?["run_min"] as? Int ?? 0
      tasks.append(TaskItem(id: "tk_\(UUID().uuidString.prefix(8))", title: o["title"] as? String ?? "Task", kind: kind, est: .init(launch_min: 5, run_min: runMin, land_min: 10, likely_interruptions: 0), blocks: [], blocked_by: [], spec_ref: nil, open_questions: [], status: "todo", agent_may_start: o["agent_may_start"] as? Bool ?? false, priority: 50, created_by: "me", created_by_name: "You", created_at: now))
      return ok(["ok": true])
    case ("PATCH", "tasks", 2):
      guard let i = tasks.firstIndex(where: { $0.id == id(1) }) else { return error(404, "No such task") }
      if let s = o["status"] as? String { tasks[i].status = s }
      if let m = o["agent_may_start"] as? Bool { tasks[i].agent_may_start = m }
      if let t = o["title"] as? String { tasks[i].title = t }
      return ok(tasks[i])
    case ("POST", "runs", 3):
      guard let i = runs.firstIndex(where: { $0.id == id(1) }) else { return error(404, "No such run") }
      if id(2) == "cancel" { runs[i].cancel_requested = true } else { runs.remove(at: i); return ok(["ok": true]) }
      return ok(runs[i])
    case ("PUT", "routine", _):
      var r = routine
      if let c = o["daily_cap_min"] as? Int { r.daily_cap_min = c }
      if let s = o["day_start"] as? String { r.day_start = s }
      if let q = o["quiet_start"] as? String { r.quiet_start = q }
      if let ws = o["windows"] as? [[String: Any]] {
        r.windows = ws.map { RoutineWindow(kind: $0["kind"] as? String ?? "focus", days: $0["days"] as? [Int] ?? [], start: $0["start"] as? String ?? "09:00", end: $0["end"] as? String ?? "10:00", label: $0["label"] as? String) }
      }
      r.id = "rt_\(UUID().uuidString.prefix(8))"; r.proposed_by = "me"; r.proposed_by_name = "You"; r.created_at = now
      routine = r; return ok(r)
    case ("POST", "routine", 3):
      guard var d = routineDraft, d.id == id(1) else { return error(404, "No such routine draft") }
      if id(2) == "accept" { d.status = "active"; routine = d }
      routineDraft = nil; return ok(d)
    case ("POST", "agents", 1):
      let a = Agent(id: "ag_\(UUID().uuidString.prefix(8))", name: o["name"] as? String ?? "Agent", created_at: now, last_seen_at: nil, calibration: .init(factor: 1, samples: 0))
      agents.append(a)
      let setup = AgentSetup(mcp_url: "\(Demo.url)/mcp", claude_code: "This is the demo space, which runs inside the app. Add your own Flightplan server to connect a real agent: claude mcp add --transport http flightplan https://<your-server>/mcp --header \"Authorization: Bearer fpa_…\"", hook_url: "\(Demo.url)/hooks/claude-code")
      return ok(NewAgentResponse(agent: a, token: "fpa_demo_only", setup: setup))
    case ("DELETE", "agents", 2):
      agents.removeAll { $0.id == id(1) }; return ok(["ok": true])
    case ("POST", "devices", _):
      return ok(["ok": true])
    default:
      return error(404, "This isn't available in the demo")
    }
  }

  private func state(_ now: Date) -> SpaceState {
    // Running agents make progress while you watch.
    let live = runs.map { r -> Run in
      var r = r
      if r.status == "running" && r.health == "ok" {
        let total = max(60, r.expected_end.timeIntervalSince(r.started_at))
        r.progress = min(0.97, max(0.05, now.timeIntervalSince(r.started_at) / total))
        r.last_heartbeat_at = now.adding(minutes: -1)
      }
      return r
    }
    return SpaceState(
      server: ServerInfo(name: "Flightplan", space_name: "Demo", display_policy: "side_by_side", version: "demo", schema: "v1"),
      user: UserInfo(id: "demo", name: "You"), now: now, from: now.adding(days: -10), to: now.adding(days: 31), version: version, settings: settings,
      routine: routine, routine_draft: routineDraft, entries: entries, blocks: blocks,
      plans: plans.filter { $0.status == "draft" || $0.status == "accepted" },
      landings: landings.sorted { $0.created_at > $1.created_at },
      tasks: tasks.filter { ["proposed", "todo", "running", "review"].contains($0.status) },
      runs: live.sorted { $0.started_at > $1.started_at }, agents: agents)
  }

  private func ok<T: Encodable>(_ v: T) -> (Int, Data) { (200, (try? encoder.encode(v)) ?? Data("{}".utf8)) }
  private func ok(_ v: [String: Any]) -> (Int, Data) { (200, (try? JSONSerialization.data(withJSONObject: v)) ?? Data("{}".utf8)) }
  private func error(_ status: Int, _ message: String) -> (Int, Data) {
    (status, (try? JSONSerialization.data(withJSONObject: ["error": ["code": "demo", "message": message]])) ?? Data())
  }
}

extension ISO8601DateFormatter {
  static func flexible(_ s: String) -> Date? {
    let f = ISO8601DateFormatter()
    f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    if let d = f.date(from: s) { return d }
    f.formatOptions = [.withInternetDateTime]
    return f.date(from: s)
  }
}
