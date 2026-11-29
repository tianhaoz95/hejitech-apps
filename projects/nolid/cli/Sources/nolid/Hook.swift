import Foundation
import NolidKit

/// `nolid hook`: a Claude Code hook. A prompt opens a job keyed by the session (so the Mac stays
/// awake while Claude works), the end of the turn finishes it (the owner hears "Done", and the idle
/// time starts), and Claude's "needs you" notifications go to the phone. It never blocks Claude:
/// no output, always exit 0, and nothing happens when no daemon runs.
enum Hook {
  static func run() -> Never {
    let input = FileHandle.standardInput.readDataToEndOfFile()
    guard let j = try? JSONSerialization.jsonObject(with: input) as? [String: Any],
          let event = j["hook_event_name"] as? String,
          let session = j["session_id"] as? String,
          let client = DaemonClient.connect(timeout: 1) else { exit(0) }
    let key = "claude:" + session
    let project = (j["cwd"] as? String).map { URL(fileURLWithPath: $0).lastPathComponent } ?? "Claude"
    switch event {
    case "UserPromptSubmit":
      let prompt = (j["prompt"] as? String ?? "").replacingOccurrences(of: "\n", with: " ")
      let short = prompt.count > 70 ? String(prompt.prefix(69)) + "…" : prompt
      _ = try? client.send(Request(op: .start, key: key, title: short.isEmpty ? "\(project): Claude" : "\(project): \(short)",
                                   message: "Claude is working", pid: agentPid(), source: .hook))
    case "PostToolUse":
      if let tool = j["tool_name"] as? String { _ = try? client.send(Request(op: .update, key: key, message: "Claude: \(tool)")) }
    case "Notification":
      let message = j["message"] as? String ?? "Claude needs your input"
      _ = try? client.send(Request(op: .notify, title: "\(project): Claude needs you", body: message, level: .needsInput))
    case "Stop":
      _ = try? client.send(Request(op: .finish, key: key, outcome: .succeeded, summary: "Claude finished its turn in \(project)"))
    case "SessionEnd":
      _ = try? client.send(Request(op: .finish, key: key, outcome: .ended))
    default: break
    }
    exit(0)
  }

  /// The agent's process: the nearest ancestor that isn't a shell or nolid itself.
  static func agentPid() -> Int32? {
    let skip: Set<String> = ["sh", "bash", "zsh", "dash", "fish", "env", "nolid", "timeout", "sudo", "login"]
    var pid = getppid()
    for _ in 0..<12 {
      guard pid > 1, let info = process(pid) else { return nil }
      if !skip.contains(info.name) { return pid }
      pid = info.ppid
    }
    return nil
  }

  static func process(_ pid: Int32) -> (ppid: Int32, name: String)? {
    var info = kinfo_proc()
    var size = MemoryLayout<kinfo_proc>.stride
    var mib: [Int32] = [CTL_KERN, KERN_PROC, KERN_PROC_PID, pid]
    guard sysctl(&mib, 4, &info, &size, nil, 0) == 0, size > 0 else { return nil }
    let comm = info.kp_proc.p_comm
    let name = withUnsafeBytes(of: comm) { raw in
      String(decoding: raw.prefix(while: { $0 != 0 }), as: UTF8.self)
    }
    return (info.kp_eproc.e_ppid, name)
  }

  /// `nolid setup claude`: adds the hooks to ~/.claude/settings.json (keeping everything else) and
  /// registers the MCP server with `claude mcp add` when the claude command is around.
  static func setupClaude(settingsPath: String?, binary: String) throws {
    let path = settingsPath ?? (NSHomeDirectory() + "/.claude/settings.json")
    var root: [String: Any] = [:]
    if let d = FileManager.default.contents(atPath: path), !d.isEmpty {
      guard let obj = try JSONSerialization.jsonObject(with: d) as? [String: Any] else { throw CLIError("\(path) isn't a JSON object") }
      root = obj
      try d.write(to: URL(fileURLWithPath: path + ".nolid-backup"))
    }
    var hooks = root["hooks"] as? [String: Any] ?? [:]
    let command = "\(binary) hook"
    var added: [String] = []
    for event in ["UserPromptSubmit", "Stop", "Notification", "SessionEnd"] {
      var groups = hooks[event] as? [[String: Any]] ?? []
      let present = groups.contains { g in
        (g["hooks"] as? [[String: Any]] ?? []).contains { ($0["command"] as? String)?.hasSuffix("nolid hook") == true }
      }
      if present { continue }
      groups.append(["hooks": [["type": "command", "command": command, "timeout": 5]]])
      hooks[event] = groups
      added.append(event)
    }
    root["hooks"] = hooks
    try FileManager.default.createDirectory(atPath: (path as NSString).deletingLastPathComponent, withIntermediateDirectories: true)
    let out = try JSONSerialization.data(withJSONObject: root, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
    try out.write(to: URL(fileURLWithPath: path), options: .atomic)
    print(added.isEmpty ? "Claude Code hooks were already set up in \(path)." : "Added nolid hooks (\(added.joined(separator: ", "))) to \(path).")
    if let claude = Shell.which("claude") {
      let list = Shell.run(claude, ["mcp", "get", "nolid"])
      if list.status == 0 {
        print("The nolid MCP server is already registered with Claude Code.")
      } else {
        let r = Shell.run(claude, ["mcp", "add", "--scope", "user", "nolid", "--", binary, "mcp"])
        print(r.status == 0 ? "Registered the nolid MCP server with Claude Code (user scope)." : "Couldn't register the MCP server: \(r.err.trimmingCharacters(in: .whitespacesAndNewlines)). Run: claude mcp add --scope user nolid -- \(binary) mcp")
      }
    } else {
      print("To give Claude Code the nolid tools too: claude mcp add --scope user nolid -- \(binary) mcp")
    }
  }
}
