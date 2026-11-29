import Foundation
import NolidKit

/// `nolid mcp`: an MCP server over stdio (JSON-RPC 2.0, one message per line) that agents launch.
/// It talks to the daemon; jobs it opens carry this process's pid, so they end when the agent quits.
enum MCPServer {
  static let instructions = """
  nolid keeps this Mac awake, even with the lid closed, while you work, and tells the owner's iPhone \
  and watch what happened. Call start_job before work that may take more than a few minutes (builds, \
  test runs, long agent tasks) and finish_job when it's done, with status and a one-line summary. \
  Call update_job with progress now and then (at least every lease period). Call notify with \
  level needs_input when you're blocked on the owner. After the last job ends the Mac stays awake \
  for the idle time (30 minutes by default) and then may sleep again.
  """

  static var tools: [[String: Any]] {
    [
      tool("start_job", "Keep the Mac awake (lid closed too) for a piece of work. Returns job_id.", [
        "title": ["type": "string", "description": "What you're doing, in a few words (shown on the owner's phone)."],
        "detail": ["type": "string", "description": "Optional first status line."],
        "max_minutes": ["type": "number", "description": "Stop holding the Mac awake after this long (default and cap: 12 hours)."],
        "idle_minutes": ["type": "number", "description": "How long the Mac stays awake after this job ends, waiting for more work (default 30)."],
        "lease_minutes": ["type": "number", "description": "The job is abandoned if no nolid tool is called for this long (default 60)."],
      ], required: ["title"]),
      tool("update_job", "Report progress on a job (also renews its lease).", [
        "job_id": ["type": "string"],
        "message": ["type": "string", "description": "Current step, e.g. \"running the integration tests\"."],
        "progress": ["type": "number", "description": "0 to 1, when you know it."],
      ], required: ["job_id"]),
      tool("finish_job", "End a job. The owner gets a notification with the summary.", [
        "job_id": ["type": "string"],
        "status": ["type": "string", "enum": ["succeeded", "failed", "cancelled"]],
        "summary": ["type": "string", "description": "One line on the result."],
      ], required: ["job_id", "status"]),
      tool("notify", "Send the owner a notification on their iPhone and watch (when the nolid app is paired).", [
        "title": ["type": "string"],
        "body": ["type": "string"],
        "level": ["type": "string", "enum": ["info", "needs_input", "done", "failed", "warning"], "description": "needs_input when you're blocked on the owner."],
        "job_id": ["type": "string"],
      ], required: ["title"]),
      tool("status", "Whether the Mac is being kept awake, the open jobs, battery, lid and heat.", [:], required: []),
    ]
  }

  static func tool(_ name: String, _ description: String, _ props: [String: Any], required: [String]) -> [String: Any] {
    ["name": name, "description": description,
     "inputSchema": ["type": "object", "properties": props, "required": required, "additionalProperties": false]]
  }

  static func run() -> Never {
    setvbuf(stdout, nil, _IOLBF, 0)
    while let line = readLine(strippingNewline: true) {
      guard !line.isEmpty, let data = line.data(using: .utf8),
            let msg = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { continue }
      let id = msg["id"]
      let method = msg["method"] as? String ?? ""
      let params = msg["params"] as? [String: Any] ?? [:]
      guard id != nil, !(id is NSNull) else { continue } // notifications need no answer
      switch method {
      case "initialize":
        let version = params["protocolVersion"] as? String ?? "2025-06-18"
        reply(id, result: ["protocolVersion": version, "capabilities": ["tools": [:]],
                           "serverInfo": ["name": "nolid", "version": NolidVersion.current], "instructions": instructions])
      case "ping": reply(id, result: [:])
      case "tools/list": reply(id, result: ["tools": tools])
      case "tools/call":
        let name = params["name"] as? String ?? ""
        let args = params["arguments"] as? [String: Any] ?? [:]
        reply(id, result: call(name, args))
      default:
        reply(id, error: ["code": -32601, "message": "method not found: \(method)"])
      }
    }
    exit(0)
  }

  static func call(_ name: String, _ a: [String: Any]) -> [String: Any] {
    guard let client = DaemonClient.connect() else {
      return text("The nolid daemon isn't running, so the Mac can't be kept awake. Ask the owner to run `nolid install` once (or `nolid serve` in a terminal).", error: true)
    }
    let me = getpid()
    func num(_ k: String) -> Double? { (a[k] as? NSNumber)?.doubleValue ?? (a[k] as? String).flatMap(Double.init) }
    func str(_ k: String) -> String? { (a[k] as? String).flatMap { $0.isEmpty ? nil : $0 } }
    do {
      switch name {
      case "start_job":
        guard let title = str("title") else { return text("title is required", error: true) }
        let lease = (num("lease_minutes") ?? 60) * 60
        let r = try client.must(Request(op: .start, title: title, message: str("detail"), pid: me, source: .mcp,
                                        leaseSeconds: lease, forSeconds: num("max_minutes").map { $0 * 60 },
                                        idleSeconds: num("idle_minutes").map { $0 * 60 }))
        guard let job = r.job else { return text("no job returned", error: true) }
        var t = "Started \(job.id). The Mac stays awake, lid closed too, until you call finish_job (or after \(Duration.words(job.endsAt?.timeIntervalSince(job.startedAt) ?? 0))). Call any nolid tool at least every \(Duration.words(lease)) or the job is abandoned."
        if let b = r.snapshot?.blockedBy { t += " Note: \(b), so the Mac may sleep until that clears." }
        return text(t, structured: ["job_id": job.id, "ends_at": iso(job.endsAt)])
      case "update_job":
        guard let id = str("job_id") else { return text("job_id is required", error: true) }
        let r = try client.must(Request(op: .update, id: id, message: str("message"), progress: num("progress"), pid: me))
        return text("Updated \(r.job?.id ?? id).")
      case "finish_job":
        guard let id = str("job_id") else { return text("job_id is required", error: true) }
        let outcome = JobOutcome(rawValue: str("status") ?? "succeeded") ?? .succeeded
        let r = try client.must(Request(op: .finish, id: id, outcome: outcome, summary: str("summary")))
        let s = r.snapshot.map { describe($0) } ?? ""
        return text("Finished \(id) (\(outcome.rawValue)). \(s)")
      case "notify":
        guard let title = str("title") else { return text("title is required", error: true) }
        let level = NoticeLevel(rawValue: str("level") ?? "info") ?? .info
        try client.must(Request(op: .notify, id: str("job_id"), title: title, pid: me, body: str("body"), level: level))
        return text("Sent. (It reaches the owner's iPhone and watch when the nolid app is paired and nearby.)")
      case "status":
        _ = try? client.send(Request(op: .ping, pid: me))
        let r = try client.must(Request(op: .status))
        guard let s = r.snapshot else { return text("no status", error: true) }
        return text(describe(s), structured: ["awake": s.awake, "reason": s.reason, "jobs": s.jobs.map { ["job_id": $0.id, "title": $0.title, "source": $0.source.rawValue] },
                                              "battery_percent": s.power.batteryPercent as Any, "lid_closed": s.power.lidClosed as Any, "thermal": s.power.thermal.rawValue])
      default:
        return text("unknown tool \(name)", error: true)
      }
    } catch {
      return text("\(error)", error: true)
    }
  }

  static func describe(_ s: Snapshot) -> String {
    var t = s.awake ? "The Mac is being kept awake (\(s.reason))." : "The Mac may sleep normally (\(s.reason))."
    if let at = s.sleepAt { t += " It may sleep after \(Foreground.clock(at)) unless more work starts." }
    if !s.jobs.isEmpty { t += " Open jobs: " + s.jobs.map { "\($0.id) \"\($0.title)\"" }.joined(separator: ", ") + "." }
    if let b = s.power.batteryPercent { t += " Battery \(b)%\(s.power.onBattery ? " on battery" : "")." }
    return t
  }

  static func iso(_ d: Date?) -> Any { d.map { ISO8601DateFormatter().string(from: $0) } ?? NSNull() }

  static func text(_ t: String, error: Bool = false, structured: [String: Any]? = nil) -> [String: Any] {
    var r: [String: Any] = ["content": [["type": "text", "text": t]], "isError": error]
    if let structured { r["structuredContent"] = structured }
    return r
  }

  static func reply(_ id: Any?, result: [String: Any]? = nil, error: [String: Any]? = nil) {
    var m: [String: Any] = ["jsonrpc": "2.0", "id": id ?? NSNull()]
    if let result { m["result"] = result }
    if let error { m["error"] = error }
    if let d = try? JSONSerialization.data(withJSONObject: m, options: [.withoutEscapingSlashes]) {
      FileHandle.standardOutput.write(d + Data([0x0A]))
    }
  }
}
