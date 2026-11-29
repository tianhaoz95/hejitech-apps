import Foundation
import NolidKit

/// `nolid`, `nolid 3h`, `nolid -- make release`: keep the Mac awake from this terminal.
/// Through the daemon when one runs (no password); otherwise a small root helper (`_hold`, started
/// with sudo) holds sleep off and gives it back when this process ends in any way.
enum Foreground {
  static func run(seconds: Double?, command: [String], title: String?) throws -> Int32 {
    let name = title ?? (command.isEmpty ? "Keep awake (Terminal)" : command.joined(separator: " "))
    if let client = DaemonClient.connect() {
      return try viaDaemon(client, seconds: seconds, command: command, title: name)
    }
    return try viaHelper(seconds: seconds, command: command, title: name)
  }

  // MARK: through the daemon

  private static func viaDaemon(_ client: DaemonClient, seconds: Double?, command: [String], title: String) throws -> Int32 {
    let resp = try client.must(Request(op: .start, title: title, pid: getpid(), source: .cli, forSeconds: seconds, idleSeconds: 0))
    guard let job = resp.job else { throw CLIError("the daemon didn't open a job") }
    if let b = resp.snapshot?.blockedBy { stderrPrint("nolid: \(b), so your Mac can still sleep until that clears.") }
    banner(seconds: seconds, command: command, via: "the nolid daemon, job \(job.id)")
    let (code, outcome, summary) = wait(seconds: seconds, command: command)
    _ = try? DaemonClient.connect()?.send(Request(op: .finish, id: job.id, outcome: outcome, summary: summary))
    return code
  }

  // MARK: with a root helper

  private static func viaHelper(seconds: Double?, command: [String], title: String) throws -> Int32 {
    if try canReconcile() { stderrPrint("nolid: an earlier nolid had left sleep off; that's fixed.") }
    var helperArgs = [Paths.executable, "_hold", "--parent", String(getpid())]
    var launcher = helperArgs.removeFirst()
    if !Paths.fake && geteuid() != 0 {
      stderrPrint("nolid needs your password once to turn off sleep (pmset). Tip: `nolid install` avoids this.")
      let v = Process()
      v.executableURL = URL(fileURLWithPath: "/usr/bin/sudo"); v.arguments = ["-v", "-p", "Password for %u: "]
      try v.run(); v.waitUntilExit()
      guard v.terminationStatus == 0 else { throw CLIError("sudo didn't succeed; sleep is unchanged") }
      helperArgs = ["-n", launcher] + helperArgs
      launcher = "/usr/bin/sudo"
    }
    let helper = Process()
    helper.executableURL = URL(fileURLWithPath: launcher)
    helper.arguments = helperArgs
    let toHelper = Pipe(), fromHelper = Pipe()
    helper.standardInput = toHelper
    helper.standardOutput = fromHelper
    // Its own process group: Ctrl-C reaches us, and we end the helper ourselves after cleanup.
    try helper.run()
    let ready = fromHelper.fileHandleForReading.availableLine(timeout: 20)
    guard ready == "ready" else {
      helper.terminate()
      throw CLIError("couldn't turn off sleep: \(ready ?? "the helper didn't start")")
    }
    banner(seconds: seconds, command: command, via: nil)
    let (code, _, _) = wait(seconds: seconds, command: command)
    try? toHelper.fileHandleForWriting.close()
    let deadline = Date().addingTimeInterval(5)
    while helper.isRunning && Date() < deadline { usleep(50_000) }
    if helper.isRunning { helper.terminate() }
    stderrPrint("nolid: sleep is back to normal.")
    return code
  }

  private static func canReconcile() throws -> Bool {
    guard Paths.fake || geteuid() == 0 else { return false }
    return try SleepGuard.reconcile()
  }

  /// `_hold --parent <pid>` (root): holds sleep off until the parent exits, stdin closes or a signal.
  static func hold(parent: Int32) throws -> Never {
    let me = getpid()
    do { try SleepGuard.acquire(pid: me) } catch {
      print("error: \(error)"); fflush(stdout); exit(1)
    }
    let q = DispatchQueue(label: "nolid.hold")
    var done = false
    func finish() {
      guard !done else { return }
      done = true
      try? SleepGuard.release(pid: me)
      exit(0)
    }
    let watch = DispatchSource.makeProcessSource(identifier: parent, eventMask: .exit, queue: q)
    watch.setEventHandler { finish() }
    watch.resume()
    var sources: [DispatchSourceSignal] = []
    for sig in [SIGINT, SIGTERM, SIGHUP] {
      signal(sig, SIG_IGN)
      let s = DispatchSource.makeSignalSource(signal: sig, queue: q)
      // Ctrl-C reaches the whole terminal group: wait for the parent (or stdin) to end instead, so
      // the parent's cleanup message comes after sleep is back. SIGTERM/SIGHUP end at once.
      s.setEventHandler { if sig != SIGINT { finish() } }
      s.resume(); sources.append(s)
    }
    if !isAlive(parent) { finish() }
    Thread.detachNewThread {
      var b = [UInt8](repeating: 0, count: 64)
      while read(0, &b, b.count) > 0 {}
      q.async { finish() }
    }
    print("ready"); fflush(stdout)
    withExtendedLifetime((watch, sources)) { dispatchMain() }
  }

  // MARK: waiting

  private static func banner(seconds: Double?, command: [String], via: String?) {
    var parts: [String] = []
    if !command.isEmpty { parts.append("until `\(command.joined(separator: " "))` exits") }
    if let s = seconds { parts.append("for \(Duration.words(s)) (until \(clock(Date().addingTimeInterval(s))))") }
    if parts.isEmpty { parts.append("until you press Ctrl-C") }
    stderrPrint("nolid: your Mac stays awake, lid closed too, \(parts.joined(separator: " or "))." + (via.map { " (\($0))" } ?? ""))
  }

  static func clock(_ d: Date) -> String {
    let f = DateFormatter(); f.dateFormat = "HH:mm"; return f.string(from: d)
  }

  /// Runs the command (or just waits) until it exits, the time is up or a signal arrives.
  private static func wait(seconds: Double?, command: [String]) -> (Int32, JobOutcome, String?) {
    let sem = DispatchSemaphore(value: 0)
    var result: (Int32, JobOutcome, String?) = (0, .cancelled, "Stopped in the terminal")
    let lock = NSLock()
    func end(_ r: (Int32, JobOutcome, String?)) {
      lock.lock(); defer { lock.unlock() }
      result = r; sem.signal()
    }
    var child: Process?
    var sources: [DispatchSourceSignal] = []
    for sig in [SIGINT, SIGTERM, SIGHUP] {
      signal(sig, SIG_IGN)
      let s = DispatchSource.makeSignalSource(signal: sig, queue: .global())
      s.setEventHandler {
        if let c = child, c.isRunning { kill(c.processIdentifier, sig) }
        else { end((130, .cancelled, "Stopped in the terminal")) }
      }
      s.resume(); sources.append(s)
    }
    if !command.isEmpty {
      let p = Process()
      p.executableURL = URL(fileURLWithPath: "/usr/bin/env")
      p.arguments = command
      p.terminationHandler = { p in
        let code = p.terminationStatus
        end((code, code == 0 ? .succeeded : .failed, "Exit code \(code)"))
      }
      do { try p.run(); child = p } catch {
        stderrPrint("nolid: can't run \(command[0]): \(error)")
        return (127, .failed, "Couldn't start")
      }
    }
    if let s = seconds {
      DispatchQueue.global().asyncAfter(deadline: .now() + s) {
        if let c = child, c.isRunning { c.terminate() }
        end((0, .succeeded, "Timer ended"))
      }
    }
    sem.wait()
    withExtendedLifetime(sources) {}
    return result
  }
}

extension FileHandle {
  /// One line within `timeout` seconds, or nil.
  func availableLine(timeout: Double) -> String? {
    let sem = DispatchSemaphore(value: 0)
    var line: String?
    Thread.detachNewThread {
      var data = Data()
      while true {
        let d = self.readData(ofLength: 1)
        if d.isEmpty || d == Data([0x0A]) { break }
        data.append(d)
      }
      line = String(decoding: data, as: UTF8.self)
      sem.signal()
    }
    return sem.wait(timeout: .now() + timeout) == .success ? line : nil
  }
}
