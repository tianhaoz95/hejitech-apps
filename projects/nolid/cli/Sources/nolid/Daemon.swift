import Foundation
import NolidKit

/// The installed daemon's settings (`nolid install` writes them, root-owned).
struct DaemonConfig: Codable {
  var ownerUid: UInt32
  var policy: Policy
  var phone: Bool

  static var file: String { Paths.stateDir + "/config.json" }
  static func load() -> DaemonConfig? {
    guard let d = FileManager.default.contents(atPath: file) else { return nil }
    return try? NolidJSON.decoder.decode(DaemonConfig.self, from: d)
  }
  func save() throws {
    try FileManager.default.createDirectory(atPath: Paths.stateDir, withIntermediateDirectories: true)
    try NolidJSON.encoder.encode(self).write(to: URL(fileURLWithPath: Self.file), options: .atomic)
  }
}

/// Runs as root (launchd, or `nolid serve`): holds the jobs, decides when the Mac stays awake,
/// applies the safety rules and serves the socket.
final class Daemon {
  private let q = DispatchQueue(label: "nolid.daemon")
  private var book: JobBook
  private let ownerUid: uid_t
  private var held = false
  private var latched: String?
  private var walking: (value: Bool, at: Date)?
  private var lastWarning: Date?
  private var subscribers: [Int32: Bool] = [:]
  private var lastPublished: Snapshot?
  private var lastPublishedAt = Date.distantPast
  private var power = PowerInfo.unknown
  private var sleepDisabled = false
  private let macName = computerName()
  private var listenFd: Int32 = -1
  private var signalSources: [DispatchSourceSignal] = []
  private var timer: DispatchSourceTimer?
  var log: (String) -> Void = { stderrPrint("[nolid] " + $0) }

  init(policy: Policy, ownerUid: uid_t) {
    book = JobBook(policy: policy)
    self.ownerUid = ownerUid
  }

  func run() throws -> Never {
    if !Paths.fake && geteuid() != 0 { throw CLIError("the daemon runs as root (nolid serve / nolid install)") }
    if try SleepGuard.reconcile() { log("gave back sleep that an earlier nolid left off") }
    try listen()
    for sig in [SIGTERM, SIGINT, SIGHUP] {
      signal(sig, SIG_IGN)
      let s = DispatchSource.makeSignalSource(signal: sig, queue: q)
      s.setEventHandler { [weak self] in self?.shutdown(signal: sig) }
      s.resume(); signalSources.append(s)
    }
    let t = DispatchSource.makeTimerSource(queue: q)
    t.schedule(deadline: .now(), repeating: 5)
    t.setEventHandler { [weak self] in self?.step() }
    t.resume(); timer = t
    log("listening on \(Paths.socket) (idle \(Duration.words(book.policy.idleSeconds)), version \(NolidVersion.current))")
    dispatchMain()
  }

  private func shutdown(signal: Int32) {
    log("stopping (signal \(signal)); sleep goes back to normal")
    if held { try? SleepGuard.release(pid: getpid()) }
    unlink(Paths.socket)
    exit(0)
  }

  // MARK: socket

  private func listen() throws {
    let path = Paths.socket
    guard path.utf8.count <= UnixSocket.maxPath else {
      throw CLIError("the socket path is \(path.utf8.count) bytes; macOS allows \(UnixSocket.maxPath): \(path)")
    }
    if let probe = UnixSocket.connect(path) {
      close(probe)
      throw CLIError("another nolid daemon is already listening on \(path)")
    }
    unlink(path)
    let fd = socket(AF_UNIX, SOCK_STREAM, 0)
    guard fd >= 0 else { throw CLIError("socket(): \(String(cString: strerror(errno)))") }
    var addr = UnixSocket.address(path)
    let bound = withUnsafePointer(to: &addr) {
      $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(fd, $0, socklen_t(MemoryLayout<sockaddr_un>.size)) }
    }
    guard bound == 0 else { throw CLIError("can't bind \(path): \(String(cString: strerror(errno)))") }
    if geteuid() == 0 { chown(path, ownerUid, getpwuid(ownerUid)?.pointee.pw_gid ?? 20) }
    chmod(path, 0o600)
    guard Darwin.listen(fd, 16) == 0 else { throw CLIError("listen(): \(String(cString: strerror(errno)))") }
    listenFd = fd
    Thread.detachNewThread { [weak self] in self?.acceptLoop() }
  }

  private func acceptLoop() {
    while true {
      let c = accept(listenFd, nil, nil)
      if c < 0 { if errno == EINTR { continue }; usleep(100_000); continue }
      var uid: uid_t = 0, gid: gid_t = 0
      getpeereid(c, &uid, &gid)
      guard uid == 0 || uid == ownerUid || Paths.fake else { close(c); continue }
      var one: Int32 = 1
      setsockopt(c, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
      var tv = timeval(tv_sec: 2, tv_usec: 0)
      setsockopt(c, SOL_SOCKET, SO_SNDTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
      Thread.detachNewThread { [weak self] in self?.serve(c) }
    }
  }

  private func serve(_ fd: Int32) {
    let reader = LineReader(fd: fd)
    defer { q.sync { subscribers[fd] = nil }; close(fd) }
    while let line = reader.next() {
      // Answer on the daemon queue, so a reply never interleaves with a broadcast on this socket.
      let ok: Bool = q.sync {
        guard let req = try? NolidJSON.decoder.decode(Request.self, from: line) else {
          return UnixSocket.writeAll(fd, (try? NolidJSON.line(Response.failure("not a nolid request"))) ?? Data())
        }
        let resp = handle(req)
        var out = (try? NolidJSON.line(resp)) ?? Data()
        if req.op == .subscribe, resp.ok, let s = resp.snapshot, let e = try? NolidJSON.line(Event.snapshot(s)) { out.append(e) }
        guard UnixSocket.writeAll(fd, out) else { return false }
        if req.op == .subscribe, resp.ok { subscribers[fd] = true }
        return true
      }
      if !ok { return }
    }
  }

  // MARK: requests (on q)

  private func handle(_ r: Request) -> Response {
    let now = Date()
    do {
      switch r.op {
      case .ping:
        if let pid = r.pid { book.renew(pid: pid, now: now) }
        return Response(ok: true, snapshot: snapshot(now))
      case .status, .subscribe:
        return Response(ok: true, snapshot: snapshot(now))
      case .start:
        let job = try book.start(r, now: now)
        log("start \(job.id) \(job.source.rawValue) \"\(job.title)\"")
        step()
        return Response(ok: true, job: job, snapshot: snapshot(now))
      case .update:
        let job = try book.update(r, now: now)
        if let pid = r.pid { book.renew(pid: pid, now: now) }
        publish(now)
        return Response(ok: true, job: job)
      case .finish, .cancel:
        var req = r
        if r.op == .cancel { req.outcome = .cancelled; req.summary = r.summary ?? "Stopped from your phone" }
        let closed = try book.finish(req, now: now)
        announce([closed])
        step()
        return Response(ok: true, closed: closed, snapshot: snapshot(now))
      case .extend:
        let job = try book.extend(r, now: now)
        publish(now)
        return Response(ok: true, job: job, snapshot: snapshot(now))
      case .notify:
        let title = (r.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { throw JobError.invalid("a notice needs a title") }
        if let pid = r.pid { book.renew(pid: pid, now: now) }
        broadcast(.notice(Notice(title: String(title.prefix(120)), body: r.body.map { String($0.prefix(400)) },
                                 level: r.level ?? .info, jobId: r.id, at: now)))
        return Response(ok: true)
      case .sleepNow:
        let closed = book.endAll(.cancelled, summary: r.summary ?? "Sleep now", now: now)
        log("sleep now (\(closed.count) jobs ended)")
        step()
        return Response(ok: true, snapshot: snapshot(now))
      case .activity:
        if let w = r.walking { walking = (w, now) }
        step()
        return Response(ok: true)
      }
    } catch {
      return .failure("\(error)")
    }
  }

  // MARK: the loop (on q)

  private func step() {
    let now = Date()
    let closed = book.tick(now: now, isAlive: isAlive)
    announce(closed)
    power = PowerProbe.read()
    let freshWalking = walking.flatMap { now.timeIntervalSince($0.at) < 600 ? $0.value : nil }
    let verdict = Safety.check(power: power, phoneWalking: freshWalking, policy: book.policy, latched: latched)
    if let block = verdict.block {
      if latched == nil {
        let stopped = book.endAll(.stopped, summary: block, now: now)
        log("safety: \(block); \(stopped.count) jobs stopped")
        broadcast(.notice(Notice(title: "\(block): your Mac can sleep again", body: stopped.isEmpty ? nil : "nolid stopped \(stopped.count == 1 ? "1 job" : "\(stopped.count) jobs").", level: .warning, at: now)))
      }
      latched = block
    } else {
      latched = nil
    }
    if let w = verdict.warning, held, lastWarning.map({ now.timeIntervalSince($0) > 1800 }) ?? true {
      lastWarning = now
      broadcast(.notice(Notice(title: w, body: "Tap Sleep now if it's in a bag.", level: .warning, at: now)))
    }
    let want = book.want(now: now).awake && latched == nil
    if want != held {
      do {
        if want { try SleepGuard.acquire(pid: getpid()) } else { try SleepGuard.release(pid: getpid()) }
        held = want
        log(want ? "sleep off (lid closed too)" : "sleep back to normal")
      } catch {
        log("couldn't change sleep: \(error)")
      }
    }
    sleepDisabled = PowerSwitch.isDisabled()
    publish(now)
  }

  private func announce(_ closed: [ClosedJob]) {
    for c in closed {
      log("\(c.outcome.rawValue) \(c.job.id) \"\(c.job.title)\"")
      let level: NoticeLevel, title: String
      switch c.outcome {
      case .succeeded: level = .done; title = "Done: \(c.job.title)"
      case .failed: level = .failed; title = "Failed: \(c.job.title)"
      case .abandoned: level = .warning; title = "Stopped waiting: \(c.job.title)"
      case .expired: level = .warning; title = "Time's up: \(c.job.title)"
      case .stopped, .cancelled, .ended: continue
      }
      broadcast(.notice(Notice(title: String(title.prefix(120)), body: c.summary, level: level, jobId: c.job.id, at: c.closedAt)))
    }
  }

  private func snapshot(_ now: Date) -> Snapshot {
    let want = book.want(now: now)
    let reason: String
    if let l = latched { reason = l } else if held || want.awake { reason = want.reason } else { reason = "idle" }
    return Snapshot(macName: macName, version: NolidVersion.current, awake: sleepDisabled, reason: reason,
                    sleepAt: want.sleepAt, jobs: book.jobs, recent: book.recent, power: power, blockedBy: latched,
                    phoneWalking: walking.map(\.value), at: now)
  }

  private func publish(_ now: Date) {
    guard !subscribers.isEmpty else { return }
    let s = snapshot(now)
    var a = s; a.at = .distantPast; a.power.batteryPercent = nil
    if let last = lastPublished {
      var b = last; b.at = .distantPast; b.power.batteryPercent = nil
      if a == b && now.timeIntervalSince(lastPublishedAt) < 300 && last.power.batteryPercent == s.power.batteryPercent { return }
    }
    lastPublished = s; lastPublishedAt = now
    broadcast(.snapshot(s))
  }

  private func broadcast(_ e: Event) {
    guard let line = try? NolidJSON.line(e) else { return }
    for fd in subscribers.keys where !UnixSocket.writeAll(fd, line) {
      subscribers[fd] = nil
      shutdownSocket(fd)
    }
  }

  private func shutdownSocket(_ fd: Int32) { Darwin.shutdown(fd, SHUT_RDWR) }
}
