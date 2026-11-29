import Foundation
import NolidKit

/// `nolid install` / `uninstall`: the same binary as a launchd daemon (root, sleep + jobs) and a
/// launchd agent for the logged-in user (the Bluetooth phone link).
enum Installer {
  static var isInstalled: Bool { FileManager.default.fileExists(atPath: Paths.daemonPlist) }

  /// Re-runs this command with sudo when it isn't root (asks for the password in the terminal).
  static func requireRoot(_ args: [String]) throws {
    guard geteuid() != 0 && !Paths.fake else { return }
    let p = Process()
    p.executableURL = URL(fileURLWithPath: "/usr/bin/sudo")
    p.arguments = ["-p", "nolid needs your password (once) for this. Password for %u: ", Paths.executable] + args
    try p.run(); p.waitUntilExit()
    exit(p.terminationStatus)
  }

  static func install(policy: Policy, phone: Bool, refresh: Bool) throws {
    let owner = Paths.ownerUid
    var config = DaemonConfig(ownerUid: owner, policy: policy, phone: phone)
    if refresh, let old = DaemonConfig.load() { config = old }
    let fm = FileManager.default
    try fm.createDirectory(atPath: (Paths.libexec as NSString).deletingLastPathComponent, withIntermediateDirectories: true)
    let src = Paths.executable
    if src != Paths.libexec {
      try? fm.removeItem(atPath: Paths.libexec + ".new")
      try fm.copyItem(atPath: src, toPath: Paths.libexec + ".new")
      chmod(Paths.libexec + ".new", 0o755)
      _ = rename(Paths.libexec + ".new", Paths.libexec)
    }
    try config.save()

    let daemon: [String: Any] = [
      "Label": Paths.daemonLabel,
      "ProgramArguments": [Paths.libexec, "_daemon"],
      "RunAtLoad": true, "KeepAlive": true,
      "StandardErrorPath": "/var/log/nolid.log", "StandardOutPath": "/var/log/nolid.log",
    ]
    try writePlist(daemon, to: Paths.daemonPlist)
    Shell.run("/bin/launchctl", ["bootout", "system/\(Paths.daemonLabel)"])
    waitGone(Paths.daemonLabel, domain: "system")
    let boot = Shell.run("/bin/launchctl", ["bootstrap", "system", Paths.daemonPlist])
    if boot.status != 0 { throw CLIError("launchctl bootstrap failed: \(boot.err.trimmingCharacters(in: .whitespacesAndNewlines))") }

    let agentPath = Paths.agentPlist(uid: config.ownerUid)
    let domain = "gui/\(config.ownerUid)"
    Shell.run("/bin/launchctl", ["bootout", "\(domain)/\(Paths.agentLabel)"])
    if config.phone {
      let home = Paths.home(uid: config.ownerUid)
      let agent: [String: Any] = [
        "Label": Paths.agentLabel,
        "ProgramArguments": [Paths.libexec, "agent"],
        "RunAtLoad": true, "KeepAlive": ["SuccessfulExit": false],
        "ProcessType": "Background",
        "StandardErrorPath": home + "/Library/Logs/nolid-agent.log",
      ]
      try fm.createDirectory(atPath: (agentPath as NSString).deletingLastPathComponent, withIntermediateDirectories: true)
      try writePlist(agent, to: agentPath)
      chown(agentPath, config.ownerUid, getpwuid(config.ownerUid)?.pointee.pw_gid ?? 20)
      waitGone(Paths.agentLabel, domain: domain)
      let r = Shell.run("/bin/launchctl", ["bootstrap", domain, agentPath])
      if r.status != 0 { stderrPrint("nolid: the phone link didn't start (\(r.err.trimmingCharacters(in: .whitespacesAndNewlines))); log out and in, or run nolid install again.") }
    } else {
      try? fm.removeItem(atPath: agentPath)
    }

    for _ in 0..<50 where DaemonClient.connect() == nil { usleep(100_000) }
    guard DaemonClient.connect() != nil else { throw CLIError("the daemon didn't come up; see /var/log/nolid.log") }
    print(refresh ? "nolid \(NolidVersion.current) is running again." : """
    nolid \(NolidVersion.current) is installed and running. It starts with the Mac and keeps it awake only while jobs are open,
    then \(Duration.words(config.policy.idleSeconds)) more, then lets it sleep. No more passwords: `nolid`, `nolid job …`, `nolid mcp`.

    Next:
      nolid setup claude     Claude Code keeps the Mac awake while it works (hooks + MCP)
      nolid pair             show a QR code for the nolid iPhone app
    """)
  }

  static func uninstall(all: Bool) throws {
    let config = DaemonConfig.load()
    let uid = config?.ownerUid ?? Paths.ownerUid
    Shell.run("/bin/launchctl", ["bootout", "gui/\(uid)/\(Paths.agentLabel)"])
    Shell.run("/bin/launchctl", ["bootout", "system/\(Paths.daemonLabel)"])
    waitGone(Paths.daemonLabel, domain: "system")
    let fm = FileManager.default
    try? fm.removeItem(atPath: Paths.agentPlist(uid: uid))
    try? fm.removeItem(atPath: Paths.daemonPlist)
    _ = try? SleepGuard.reconcile()
    try? fm.removeItem(atPath: Paths.libexec)
    try? fm.removeItem(atPath: (Paths.libexec as NSString).deletingLastPathComponent)
    try? fm.removeItem(atPath: DaemonConfig.file)
    unlink(Paths.socket)
    if all {
      if SleepGuard.peek().live.isEmpty { try? fm.removeItem(atPath: Paths.stateDir) }
      try? fm.removeItem(atPath: Paths.userDir(uid: uid))
      try? fm.removeItem(atPath: Paths.home(uid: uid) + "/Library/Logs/nolid-agent.log")
      try? fm.removeItem(atPath: "/var/log/nolid.log")
      for bin in ["/usr/local/bin/nolid", Paths.home(uid: uid) + "/.local/bin/nolid"] where fm.fileExists(atPath: bin) {
        try? fm.removeItem(atPath: bin)
      }
      print("nolid is gone: daemon, phone link, pairing and the nolid command. Sleep is back to normal.")
    } else {
      print("Removed the nolid daemon and phone link; sleep is back to normal. The nolid command stays (nolid uninstall --all removes it too).")
    }
  }

  static func writePlist(_ dict: [String: Any], to path: String) throws {
    let d = try PropertyListSerialization.data(fromPropertyList: dict, format: .xml, options: 0)
    try d.write(to: URL(fileURLWithPath: path), options: .atomic)
    chmod(path, 0o644)
  }

  private static func waitGone(_ label: String, domain: String) {
    for _ in 0..<30 {
      if Shell.run("/bin/launchctl", ["print", "\(domain)/\(label)"]).status != 0 { return }
      usleep(100_000)
    }
  }
}

/// A QR code in the terminal, black on white whatever the terminal's colours are.
enum TerminalQR {
  static func render(_ text: String) -> String? {
    guard let modules = QRModules.make(text) else { return nil }
    let n = modules.count, quiet = 2
    func dark(_ x: Int, _ y: Int) -> Bool {
      let xx = x - quiet, yy = y - quiet
      return xx >= 0 && yy >= 0 && xx < n && yy < n && modules[yy][xx]
    }
    var out = ""
    let size = n + quiet * 2
    for y in stride(from: 0, to: size, by: 2) {
      out += "\u{1B}[30;107m"
      for x in 0..<size {
        switch (dark(x, y), dark(x, y + 1)) {
        case (true, true): out += "█"
        case (true, false): out += "▀"
        case (false, true): out += "▄"
        case (false, false): out += " "
        }
      }
      out += "\u{1B}[0m\n"
    }
    return out
  }
}
