import Foundation
import NolidKit

let usage = """
nolid \(NolidVersion.current): keep your Mac awake, even with the lid closed.

Just the command (asks for your password unless the daemon is installed):
  nolid                         stay awake until Ctrl-C
  nolid 3h                      … for a while (90m, 1h30m, 45s)
  nolid [3h] -- make release    … until the command exits (its exit code is passed through)
  nolid status [--json]         what's holding the Mac awake, battery, lid, heat
  nolid restore                 put sleep back to normal right now

With the daemon (agents, the phone; no more passwords):
  nolid install [--idle 30m] [--no-phone]   start the daemon with the Mac (asks for your password once)
  nolid uninstall [--all]       remove it (--all: the command and pairing too)
  nolid serve [--idle 30m]      run the daemon in this terminal instead of installing it
  nolid sleep-now               end every job and let the Mac sleep
  nolid job start <title> [--key K] [--for 2h] [--idle 30m] [--lease 15m] [--pid N]
  nolid job update <id> [--message M] [--progress 0.5]
  nolid job finish <id> [--failed | --cancelled] [--summary S]
  nolid job extend <id> [--by 1h]
  nolid job list [--json]
  nolid notify <title> [--body B] [--level info|needs_input|done|failed|warning]

Agents:
  nolid mcp                     MCP server over stdio (claude mcp add nolid -- nolid mcp)
  nolid setup claude            Claude Code hooks + MCP: awake while Claude works, "done" on your phone
  nolid hook                    the Claude Code hook itself (reads the hook's JSON on stdin)

Phone (the nolid iPhone app, over Bluetooth, end-to-end encrypted):
  nolid pair [--reset]          show the pairing QR code

  nolid update [version]        install the newest release (or that version)
  nolid version

After the last job ends the daemon keeps the Mac awake for the idle time (30 min), then lets it
sleep. It always gives sleep back: low battery, too hot, a job's time limit, or the daemon stopping.
"""

/// Minimal flag parsing: positional words, `--flag value`, `--switch`, and everything after `--`.
struct Args {
  var words: [String] = []
  var flags: [String: String] = [:]
  var switches: Set<String> = []
  var rest: [String] = []
  static let valued: Set<String> = ["key", "for", "idle", "lease", "pid", "message", "progress", "summary", "body", "level", "by", "title", "settings", "parent"]

  init(_ argv: [String]) throws {
    var i = 0
    while i < argv.count {
      let a = argv[i]
      if a == "--" { rest = Array(argv[(i + 1)...]); break }
      if a.hasPrefix("--") {
        var name = String(a.dropFirst(2)), value: String?
        if let eq = name.firstIndex(of: "=") { value = String(name[name.index(after: eq)...]); name = String(name[..<eq]) }
        if Args.valued.contains(name) {
          if value == nil {
            guard i + 1 < argv.count else { throw CLIError("--\(name) needs a value") }
            i += 1; value = argv[i]
          }
          flags[name] = value
        } else { switches.insert(name) }
      } else if a == "-h" { switches.insert("help") } else { words.append(a) }
      i += 1
    }
  }

  func duration(_ name: String) throws -> Double? {
    guard let v = flags[name] else { return nil }
    guard let d = Duration.parse(v) else { throw CLIError("--\(name) \(v): use a duration like 30m, 2h or 1h30m") }
    return d
  }
}

func daemon() throws -> DaemonClient {
  guard let c = DaemonClient.connect() else {
    throw CLIError("the nolid daemon isn't running. Run `nolid install` (once) or `nolid serve` in another terminal.")
  }
  return c
}

func printJSON<T: Encodable>(_ v: T) throws {
  let e = JSONEncoder(); e.outputFormatting = [.prettyPrinted, .sortedKeys]; e.dateEncodingStrategy = .iso8601
  print(String(decoding: try e.encode(v), as: UTF8.self))
}

func ago(_ d: Date) -> String { Duration.words(max(0, Date().timeIntervalSince(d))) }

func describe(job j: Job) -> String {
  var line = "  \(j.id)  \(j.title)  (\(j.source.rawValue), \(ago(j.startedAt)))"
  if let m = j.message { line += "  · \(m)" }
  if let p = j.progress { line += "  \(Int(p * 100))%" }
  return line
}

func status(json: Bool) throws {
  let snap = (try? DaemonClient.connect()?.send(Request(op: .status)))?.snapshot
  if json {
    struct Out: Encodable { var daemon: Bool; var installed: Bool; var sleepDisabled: Bool; var snapshot: Snapshot?; var paired: Bool }
    try printJSON(Out(daemon: snap != nil, installed: Installer.isInstalled, sleepDisabled: PowerSwitch.isDisabled(), snapshot: snap, paired: PairingStore.load() != nil))
    return
  }
  let disabled = PowerSwitch.isDisabled()
  print("nolid \(NolidVersion.current)")
  if let s = snap {
    print("Daemon: running\(Installer.isInstalled ? " (installed)" : " (nolid serve)")\(s.version != NolidVersion.current ? ", version \(s.version): run nolid install again to update it" : "")")
    print(s.awake ? "Mac: kept awake, lid closed too (\(s.reason))" : "Mac: sleeps normally (\(s.reason))")
    if let b = s.blockedBy { print("Safety: \(b), so nolid lets the Mac sleep until that clears") }
    if let at = s.sleepAt { print("Sleeps again after \(Foreground.clock(at)) unless more work starts") }
    for j in s.jobs { print(describe(job: j)) }
    if let last = s.recent.first { print("Last finished: \(last.job.title) (\(last.outcome.rawValue), \(ago(last.closedAt)) ago)") }
  } else {
    print("Daemon: \(Installer.isInstalled ? "installed but not running (see /var/log/nolid.log)" : "not installed (nolid install)")")
    let peek = SleepGuard.peek()
    if !peek.live.isEmpty { print("Mac: kept awake by nolid in a terminal (pid \(peek.live.map(String.init).joined(separator: ", ")))") }
    else if peek.stale { print("Mac: sleep was left off by a nolid that's gone. Fix it: sudo nolid restore") }
    else { print(disabled ? "Mac: sleep is disabled, but not by nolid (another app or pmset)" : "Mac: sleeps normally") }
  }
  let p = snap?.power ?? PowerProbe.read()
  var parts: [String] = []
  if let b = p.batteryPercent { parts.append("battery \(b)%\(p.charging ? " charging" : p.onBattery ? " on battery" : "")") }
  if let lid = p.lidClosed { parts.append(lid ? "lid closed" : "lid open") }
  parts.append("heat \(p.thermal.rawValue)")
  print("Power: " + parts.joined(separator: " · "))
  if let pair = PairingStore.load() { print("Phone: paired as \"\(pair.name)\"\(Installer.isInstalled ? "" : " (the phone link runs with the daemon)")") }
}

func pair(reset: Bool) throws {
  if geteuid() == 0 && !Paths.fake { throw CLIError("run nolid pair without sudo: the pairing belongs to your user") }
  var p = PairingStore.load()
  if p == nil || reset || p?.code == nil {
    p = Pairing.make(name: computerName())
    try PairingStore.save(p!)
    if reset { print("Made a new pairing key: phones paired before need to scan again.") }
  }
  let url = p!.url
  if let qr = TerminalQR.render(url) { print(qr) }
  print("Scan this with the nolid iPhone app (or the Camera app), or type this code in the app:\n\n  \(p!.code ?? "")\n")
  print("Or paste the link: \(url)\n")
  print("Keep it private: anyone with this code can see your jobs and put this Mac to sleep.")
  let uid = getuid()
  if FileManager.default.fileExists(atPath: Paths.agentPlist(uid: uid)) {
    Shell.run("/bin/launchctl", ["kickstart", "-k", "gui/\(uid)/\(Paths.agentLabel)"])
    print("The phone link restarted with this pairing.")
  } else if Installer.isInstalled {
    print("The daemon was installed with --no-phone: run nolid install to start the phone link.")
  } else {
    print("Next: nolid install (or nolid serve) starts the phone link.")
  }
}

/// `nolid serve`: the daemon in this terminal, with the phone link as the user when paired.
func serve(policy: Policy) throws -> Never {
  var agent: Process?
  let uid = Paths.ownerUid
  if FileManager.default.fileExists(atPath: Paths.userDir(uid: uid) + "/pairing.json") {
    let p = Process()
    if geteuid() == 0 && !Paths.fake {
      p.executableURL = URL(fileURLWithPath: "/usr/bin/sudo")
      p.arguments = ["-u", "#\(uid)", Paths.executable, "agent"]
    } else {
      p.executableURL = URL(fileURLWithPath: Paths.executable)
      p.arguments = ["agent"]
    }
    try? p.run()
    agent = p
  }
  atexit_b { agent?.terminate() }
  stderrPrint("nolid serve: the daemon runs in this terminal; Ctrl-C stops it and puts sleep back.")
  try Daemon(policy: policy, ownerUid: uid).run()
}

func main() -> Int32 {
  let argv = Array(CommandLine.arguments.dropFirst())
  do {
    let a = try Args(argv)
    if a.switches.contains("help") || a.words.first == "help" { print(usage); return 0 }
    var policy = Policy()
    if let idle = try a.duration("idle") { policy.idleSeconds = idle }
    let command = a.words.first ?? ""
    switch command {
    case "":
      return try Foreground.run(seconds: nil, command: a.rest, title: a.flags["title"])
    case _ where Duration.parse(command) != nil && a.words.count == 1:
      return try Foreground.run(seconds: Duration.parse(command), command: a.rest, title: a.flags["title"])
    case "version", "--version":
      print(NolidVersion.current)
    case "status":
      try status(json: a.switches.contains("json"))
    case "restore":
      try Installer.requireRoot(argv)
      if let c = DaemonClient.connect() { _ = try? c.send(Request(op: .sleepNow, summary: "nolid restore")) }
      let fixed = try SleepGuard.reconcile()
      if !SleepGuard.peek().live.isEmpty {
        print("Other nolid runs still hold the Mac awake (pid \(SleepGuard.peek().live.map(String.init).joined(separator: ", "))); stop them with Ctrl-C.")
      } else if PowerSwitch.isDisabled() && (fixed || a.switches.contains("force")) {
        try PowerSwitch.set(false); print("Sleep is back to normal.")
      } else if PowerSwitch.isDisabled() {
        print("Sleep is disabled, but not by nolid (another app or pmset). nolid restore --force turns it back on anyway.")
      } else { print("Sleep is back to normal.") }
    case "install":
      try Installer.requireRoot(argv)
      try Installer.install(policy: policy, phone: !a.switches.contains("no-phone"), refresh: a.switches.contains("refresh"))
    case "uninstall":
      try Installer.requireRoot(argv)
      try Installer.uninstall(all: a.switches.contains("all"))
    case "serve":
      try Installer.requireRoot(argv)
      try serve(policy: policy)
    case "_daemon":
      let config = DaemonConfig.load()
      try Daemon(policy: config?.policy ?? policy, ownerUid: config?.ownerUid ?? Paths.ownerUid).run()
    case "_hold":
      guard let p = a.flags["parent"].flatMap(Int32.init) ?? a.words.dropFirst().first.flatMap(Int32.init) else { throw CLIError("_hold --parent <pid>") }
      try Foreground.hold(parent: p)
    case "sleep-now":
      try daemon().must(Request(op: .sleepNow, summary: "nolid sleep-now"))
      print("Every job ended; the Mac sleeps normally again.")
    case "job":
      try job(a)
    case "notify":
      guard a.words.count >= 2 else { throw CLIError("nolid notify <title> [--body B] [--level L]") }
      let level = try a.flags["level"].map { try NoticeLevel(rawValue: $0) ?? { throw CLIError("--level: info, needs_input, done, failed or warning") }() }
      try daemon().must(Request(op: .notify, title: a.words.dropFirst().joined(separator: " "), body: a.flags["body"], level: level ?? .info))
    case "mcp":
      MCPServer.run()
    case "hook":
      Hook.run()
    case "setup":
      guard a.words.dropFirst().first == "claude" else { throw CLIError("nolid setup claude") }
      try Hook.setupClaude(settingsPath: a.flags["settings"], binary: Paths.executable == Paths.libexec ? "/usr/local/bin/nolid" : Paths.executable)
    case "pair":
      try pair(reset: a.switches.contains("reset"))
    case "agent":
      try PhoneLink.run()
    case "update":
      var script = "curl -fsSL \(Paths.installScript) | sh"
      if let v = a.words.dropFirst().first { script += " -s -- \(v.replacingOccurrences(of: "nolid-v", with: ""))" }
      let p = Process()
      p.executableURL = URL(fileURLWithPath: "/bin/sh"); p.arguments = ["-c", script]
      try p.run(); p.waitUntilExit()
      return p.terminationStatus
    default:
      throw CLIError("unknown command \"\(command)\" (nolid --help)")
    }
    return 0
  } catch {
    stderrPrint("nolid: \(error)")
    return 1
  }
}

func job(_ a: Args) throws {
  let sub = a.words.dropFirst().first ?? "list"
  let target = a.words.dropFirst(2).first
  switch sub {
  case "start":
    guard let title = target.map({ _ in a.words.dropFirst(2).joined(separator: " ") }) else { throw CLIError("nolid job start <title>") }
    let r = try daemon().must(Request(op: .start, key: a.flags["key"], title: title, message: a.flags["message"],
                                      pid: try a.flags["pid"].map { try Int32($0) ?? { throw CLIError("--pid must be a number") }() },
                                      source: .cli, leaseSeconds: try a.duration("lease"), forSeconds: try a.duration("for"),
                                      idleSeconds: try a.duration("idle")))
    print(r.job?.id ?? "")
  case "update":
    guard let id = target else { throw CLIError("nolid job update <id> [--message M] [--progress P]") }
    try daemon().must(Request(op: .update, id: id, message: a.flags["message"], progress: a.flags["progress"].flatMap(Double.init)))
  case "finish":
    guard let id = target else { throw CLIError("nolid job finish <id> [--failed|--cancelled] [--summary S]") }
    let outcome: JobOutcome = a.switches.contains("failed") ? .failed : a.switches.contains("cancelled") ? .cancelled : .succeeded
    try daemon().must(Request(op: .finish, id: id, outcome: outcome, summary: a.flags["summary"]))
  case "extend":
    guard let id = target else { throw CLIError("nolid job extend <id> [--by 1h]") }
    let r = try daemon().must(Request(op: .extend, id: id, seconds: try a.duration("by") ?? 3600))
    if let end = r.job?.endsAt { print("\(id) now runs until \(Foreground.clock(end)) at the latest") }
  case "list":
    let s = try daemon().must(Request(op: .status)).snapshot
    if a.switches.contains("json") { try printJSON(s?.jobs ?? []); return }
    if s?.jobs.isEmpty ?? true { print("No open jobs.") }
    for j in s?.jobs ?? [] { print(describe(job: j)) }
  default:
    throw CLIError("nolid job start|update|finish|extend|list")
  }
}

exit(main())
