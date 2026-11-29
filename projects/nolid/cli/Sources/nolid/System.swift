import Foundation
import IOKit
import IOKit.ps
import NolidKit

/// Stamped by scripts/build_cli.sh from apps/ios/project.yml's MARKETING_VERSION (the one version
/// every nolid surface shares). Local `swift build`s say "dev".
enum NolidVersion { static let current = "dev" }

enum Paths {
  static let env = ProcessInfo.processInfo.environment
  /// Test hook: a file holding "0"/"1" instead of `pmset disablesleep` (and no root needed).
  static var fakePmset: String? { env["NOLID_FAKE_PMSET"] }
  /// Test hook: a JSON PowerInfo file read instead of the battery, lid and thermal sensors.
  static var fakePower: String? { env["NOLID_FAKE_POWER"] }
  static var fake: Bool { fakePmset != nil }

  static var socket: String { env["NOLID_SOCKET"] ?? "/var/run/nolid.sock" }
  /// Root-owned: who holds sleep off (holders.json), the installed daemon's config.
  static var stateDir: String { env["NOLID_STATE_DIR"] ?? "/Library/Application Support/nolid" }
  static let libexec = "/usr/local/libexec/nolid/nolid"
  static let daemonLabel = "com.hejitech.nolid"
  static let agentLabel = "com.hejitech.nolid.agent"
  static let daemonPlist = "/Library/LaunchDaemons/\(daemonLabel).plist"
  static let installScript = "https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh"

  static func home(uid: uid_t) -> String {
    if let pw = getpwuid(uid), let dir = pw.pointee.pw_dir { return String(cString: dir) }
    return NSHomeDirectory()
  }
  /// The user nolid works for: the sudo caller when run with sudo.
  static var ownerUid: uid_t {
    if let s = env["SUDO_UID"], let u = uid_t(s) { return u }
    return getuid()
  }
  static func userDir(uid: uid_t = ownerUid) -> String { env["NOLID_USER_DIR"] ?? home(uid: uid) + "/Library/Application Support/nolid" }
  static func agentPlist(uid: uid_t) -> String { home(uid: uid) + "/Library/LaunchAgents/\(agentLabel).plist" }

  static var executable: String {
    let raw = CommandLine.arguments[0]
    let path = raw.contains("/") ? raw : (Shell.which(raw) ?? raw)
    return URL(fileURLWithPath: path).resolvingSymlinksInPath().path
  }
}

enum Shell {
  @discardableResult
  static func run(_ path: String, _ args: [String], input: Data? = nil) -> (status: Int32, out: String, err: String) {
    let p = Process()
    p.executableURL = URL(fileURLWithPath: path)
    p.arguments = args
    let out = Pipe(), err = Pipe(), inp = Pipe()
    p.standardOutput = out; p.standardError = err
    if input != nil { p.standardInput = inp }
    do { try p.run() } catch { return (127, "", "\(error)") }
    if let input { inp.fileHandleForWriting.write(input); try? inp.fileHandleForWriting.close() }
    let o = out.fileHandleForReading.readDataToEndOfFile(), e = err.fileHandleForReading.readDataToEndOfFile()
    p.waitUntilExit()
    return (p.terminationStatus, String(decoding: o, as: UTF8.self), String(decoding: e, as: UTF8.self))
  }

  static func which(_ name: String) -> String? {
    for dir in (ProcessInfo.processInfo.environment["PATH"] ?? "/usr/bin:/bin").split(separator: ":") {
      let p = "\(dir)/\(name)"
      if FileManager.default.isExecutableFile(atPath: p) { return p }
    }
    return nil
  }
}

func isAlive(_ pid: Int32) -> Bool { pid > 0 && (kill(pid, 0) == 0 || errno == EPERM) }

func stderrPrint(_ s: String) { FileHandle.standardError.write(Data((s + "\n").utf8)) }

func computerName() -> String {
  let r = Shell.run("/usr/sbin/scutil", ["--get", "ComputerName"])
  let name = r.out.trimmingCharacters(in: .whitespacesAndNewlines)
  return name.isEmpty ? (Host.current().localizedName ?? "Mac") : name
}

/// `pmset disablesleep`: the only switch that keeps a Mac awake with the lid closed. Needs root.
enum PowerSwitch {
  static func isDisabled() -> Bool {
    if let f = Paths.fakePmset {
      return (try? String(contentsOfFile: f, encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines) == "1"
    }
    let out = Shell.run("/usr/bin/pmset", ["-g"]).out
    for line in out.split(separator: "\n") where line.contains("SleepDisabled") {
      return line.split(whereSeparator: { $0 == " " || $0 == "\t" }).last == "1"
    }
    return false
  }

  static func set(_ disabled: Bool) throws {
    if let f = Paths.fakePmset {
      try (disabled ? "1" : "0").write(toFile: f, atomically: true, encoding: .utf8)
      return
    }
    let r = Shell.run("/usr/bin/pmset", ["-a", "disablesleep", disabled ? "1" : "0"])
    if r.status != 0 {
      throw CLIError("pmset -a disablesleep failed (\(r.status)): \(r.err.trimmingCharacters(in: .whitespacesAndNewlines)). nolid needs root for this.")
    }
  }
}

/// Battery, lid and heat, for the safety rules and the phone.
enum PowerProbe {
  static func read() -> PowerInfo {
    if let f = Paths.fakePower, let d = FileManager.default.contents(atPath: f),
       let p = try? JSONDecoder().decode(PowerInfo.self, from: d) { return p }
    var info = PowerInfo.unknown
    if let blob = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(),
       let list = IOPSCopyPowerSourcesList(blob)?.takeRetainedValue() as? [CFTypeRef] {
      for ps in list {
        guard let d = IOPSGetPowerSourceDescription(blob, ps)?.takeUnretainedValue() as? [String: Any],
              (d[kIOPSTypeKey] as? String) == kIOPSInternalBatteryType else { continue }
        if let cur = d[kIOPSCurrentCapacityKey] as? Int, let max = d[kIOPSMaxCapacityKey] as? Int, max > 0 {
          info.batteryPercent = Int((Double(cur) / Double(max) * 100).rounded())
        }
        info.onBattery = (d[kIOPSPowerSourceStateKey] as? String) == kIOPSBatteryPowerValue
        info.charging = (d[kIOPSIsChargingKey] as? Bool) ?? false
      }
    }
    let root = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("IOPMrootDomain"))
    if root != 0 {
      if let v = IORegistryEntryCreateCFProperty(root, "AppleClamshellState" as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() {
        info.lidClosed = (v as? Bool) ?? ((v as? NSNumber)?.boolValue)
      }
      IOObjectRelease(root)
    }
    switch ProcessInfo.processInfo.thermalState {
    case .nominal: info.thermal = .nominal
    case .fair: info.thermal = .fair
    case .serious: info.thermal = .serious
    case .critical: info.thermal = .critical
    @unknown default: info.thermal = .fair
    }
    return info
  }
}

/// Who is holding sleep off, shared by the daemon and foreground `nolid` runs (holders.json under a
/// file lock). The first holder remembers whether sleep was already disabled (another app, or the
/// owner by hand) and the last one to leave puts that back, so nolid never turns off a setting it
/// didn't turn on. A holder that died without cleaning up is dropped the next time anyone looks.
enum SleepGuard {
  struct State: Codable { var prior: Bool; var holders: [Int32]; var since: Date }

  static var file: String { Paths.stateDir + "/holders.json" }

  static func withLock<T>(_ body: () throws -> T) throws -> T {
    try FileManager.default.createDirectory(atPath: Paths.stateDir, withIntermediateDirectories: true)
    let fd = open(Paths.stateDir + "/.lock", O_CREAT | O_RDWR, 0o644)
    guard fd >= 0 else { throw CLIError("can't open \(Paths.stateDir)/.lock: \(String(cString: strerror(errno)))") }
    defer { flock(fd, LOCK_UN); close(fd) }
    flock(fd, LOCK_EX)
    return try body()
  }

  static func load() -> State? {
    guard let d = FileManager.default.contents(atPath: file) else { return nil }
    return try? NolidJSON.decoder.decode(State.self, from: d)
  }

  static func save(_ s: State?) throws {
    if let s {
      try NolidJSON.encoder.encode(s).write(to: URL(fileURLWithPath: file), options: .atomic)
    } else {
      try? FileManager.default.removeItem(atPath: file)
    }
  }

  static func acquire(pid: Int32) throws {
    try withLock {
      var s = load()
      s?.holders.removeAll { !isAlive($0) || $0 == pid }
      if s == nil || s!.holders.isEmpty {
        let prior = s?.prior ?? PowerSwitch.isDisabled()
        if !PowerSwitch.isDisabled() { try PowerSwitch.set(true) }
        s = State(prior: prior, holders: [], since: Date())
      }
      s!.holders.append(pid)
      try save(s)
    }
  }

  static func release(pid: Int32) throws {
    try withLock {
      guard var s = load() else { return }
      s.holders.removeAll { $0 == pid || !isAlive($0) }
      if s.holders.isEmpty {
        if !s.prior { try PowerSwitch.set(false) }
        try save(nil)
      } else {
        try save(s)
      }
    }
  }

  /// Drops holders that died. Returns true when it gave sleep back.
  @discardableResult
  static func reconcile() throws -> Bool {
    try withLock {
      guard var s = load() else { return false }
      s.holders.removeAll { !isAlive($0) }
      if s.holders.isEmpty {
        if !s.prior { try PowerSwitch.set(false) }
        try save(nil)
        return !s.prior
      }
      try save(s)
      return false
    }
  }

  /// Read-only view for `nolid status` (no root needed): live holders, and whether dead ones left
  /// sleep off.
  static func peek() -> (live: [Int32], stale: Bool) {
    guard let s = load() else { return ([], false) }
    let live = s.holders.filter(isAlive)
    return (live, live.isEmpty && !s.prior && PowerSwitch.isDisabled())
  }
}

struct CLIError: Error, CustomStringConvertible {
  let description: String
  init(_ d: String) { description = d }
}
