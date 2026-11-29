import XCTest
@testable import NolidKit

final class JobBookTests: XCTestCase {
  let t0 = Date(timeIntervalSince1970: 1_800_000_000)
  func at(_ s: Double) -> Date { t0.addingTimeInterval(s) }

  func testIdleGraceAfterLastJob() throws {
    var b = JobBook()
    let j = try b.start(Request(op: .start, title: "build", source: .mcp), now: t0)
    XCTAssertEqual(b.want(now: t0).awake, true)
    XCTAssertEqual(j.leaseSeconds, 3600, "agent jobs without a process get a lease")
    try b.finish(Request(op: .finish, id: j.id, outcome: .succeeded), now: at(60))
    let w = b.want(now: at(61))
    XCTAssertTrue(w.awake)
    XCTAssertEqual(w.sleepAt, at(60 + 1800))
    XCTAssertFalse(b.want(now: at(60 + 1801)).awake)
  }

  func testCancelledJobsSkipGrace() throws {
    var b = JobBook()
    let j = try b.start(Request(op: .start, source: .cli, idleSeconds: 0), now: t0)
    try b.finish(Request(op: .finish, id: j.id, outcome: .cancelled), now: at(5))
    XCTAssertFalse(b.want(now: at(6)).awake)
  }

  func testLeaseAbandonsSilentJob() throws {
    var b = JobBook()
    _ = try b.start(Request(op: .start, title: "x", source: .mcp, leaseSeconds: 120), now: t0)
    XCTAssertTrue(b.tick(now: at(100), isAlive: { _ in true }).isEmpty)
    let closed = b.tick(now: at(121), isAlive: { _ in true })
    XCTAssertEqual(closed.map(\.outcome), [.abandoned])
    XCTAssertFalse(b.want(now: at(122)).awake, "abandoned jobs don't keep the grace")
  }

  func testUpdateRenewsLease() throws {
    var b = JobBook()
    let j = try b.start(Request(op: .start, source: .mcp, leaseSeconds: 120), now: t0)
    _ = try b.update(Request(op: .update, id: j.id, message: "tests", progress: 2), now: at(100))
    XCTAssertEqual(b.jobs.first?.progress, 1, "progress is clamped")
    XCTAssertTrue(b.tick(now: at(200), isAlive: { _ in true }).isEmpty)
  }

  func testProcessExitEndsJobWithGrace() throws {
    var b = JobBook()
    _ = try b.start(Request(op: .start, pid: 42, source: .hook), now: t0)
    XCTAssertNil(b.jobs.first?.leaseSeconds, "a watched process needs no lease")
    let closed = b.tick(now: at(10), isAlive: { $0 != 42 })
    XCTAssertEqual(closed.first?.outcome, .ended)
    XCTAssertTrue(b.want(now: at(11)).awake)
  }

  func testKeyReusesOpenJob() throws {
    var b = JobBook()
    let a = try b.start(Request(op: .start, key: "session-1", title: "first"), now: t0)
    let again = try b.start(Request(op: .start, key: "session-1", title: "second"), now: at(5))
    XCTAssertEqual(a.id, again.id)
    XCTAssertEqual(b.jobs.count, 1)
    XCTAssertEqual(b.jobs[0].title, "second")
    try b.finish(Request(op: .finish, key: "session-1"), now: at(10))
    let fresh = try b.start(Request(op: .start, key: "session-1"), now: at(20))
    XCTAssertNotEqual(fresh.id, a.id, "a closed key starts a new job")
  }

  func testTimeLimitAndExtend() throws {
    var b = JobBook()
    let j = try b.start(Request(op: .start, forSeconds: 600), now: t0)
    _ = try b.extend(Request(op: .extend, id: j.id, seconds: 3600), now: at(300))
    XCTAssertTrue(b.tick(now: at(700), isAlive: { _ in true }).isEmpty)
    XCTAssertEqual(b.tick(now: at(4201), isAlive: { _ in true }).first?.outcome, .expired)
  }

  func testMaxCapsEveryJob() throws {
    var b = JobBook()
    let j = try b.start(Request(op: .start, forSeconds: 10 * 86400), now: t0)
    XCTAssertEqual(j.endsAt, at(12 * 3600))
  }

  func testEndAllClearsGrace() throws {
    var b = JobBook()
    let j = try b.start(Request(op: .start), now: t0)
    try b.finish(Request(op: .finish, id: j.id), now: at(1))
    _ = try b.start(Request(op: .start), now: at(2))
    XCTAssertEqual(b.endAll(.cancelled, summary: "Sleep now", now: at(3)).count, 1)
    XCTAssertFalse(b.want(now: at(4)).awake)
  }

  func testUnknownJob() {
    var b = JobBook()
    XCTAssertThrowsError(try b.finish(Request(op: .finish, id: "j_nope"), now: t0)) { e in
      XCTAssertEqual(e as? JobError, .notFound("j_nope"))
    }
  }
}

final class DurationTests: XCTestCase {
  func testParse() {
    XCTAssertEqual(Duration.parse("90m"), 5400)
    XCTAssertEqual(Duration.parse("1h30m"), 5400)
    XCTAssertEqual(Duration.parse("2h"), 7200)
    XCTAssertEqual(Duration.parse("45s"), 45)
    XCTAssertEqual(Duration.parse("3600"), 3600)
    XCTAssertEqual(Duration.parse("1.5h"), 5400)
    XCTAssertNil(Duration.parse("soon"))
    XCTAssertNil(Duration.parse("10"+"x"))
    XCTAssertNil(Duration.parse("5h3"))
    XCTAssertNil(Duration.parse("-- make"))
  }
  func testWords() {
    XCTAssertEqual(Duration.words(30), "30 s")
    XCTAssertEqual(Duration.words(1800), "30 min")
    XCTAssertEqual(Duration.words(5400), "1 h 30 min")
    XCTAssertEqual(Duration.words(7200), "2 h")
  }
}

final class SafetyTests: XCTestCase {
  let policy = Policy()
  func power(_ pct: Int?, battery: Bool = true, charging: Bool = false, lid: Bool? = true, thermal: Thermal = .nominal) -> PowerInfo {
    PowerInfo(batteryPercent: pct, onBattery: battery, charging: charging, lidClosed: lid, thermal: thermal)
  }
  func testLowBatteryBlocksAndLatches() {
    XCTAssertEqual(Safety.check(power: power(9), phoneWalking: nil, policy: policy, latched: nil).block, "Battery at 9%")
    XCTAssertEqual(Safety.check(power: power(12), phoneWalking: nil, policy: policy, latched: "Battery at 9%").block, "Battery at 9%")
    XCTAssertNil(Safety.check(power: power(15), phoneWalking: nil, policy: policy, latched: "Battery at 9%").block)
    XCTAssertNil(Safety.check(power: power(9, battery: false), phoneWalking: nil, policy: policy, latched: nil).block)
  }
  func testHeat() {
    XCTAssertEqual(Safety.check(power: power(80, thermal: .critical), phoneWalking: nil, policy: policy, latched: nil).block, "The Mac is too hot")
    XCTAssertNotNil(Safety.check(power: power(80, thermal: .serious), phoneWalking: nil, policy: policy, latched: "The Mac is too hot").block)
    XCTAssertNil(Safety.check(power: power(80, thermal: .fair), phoneWalking: nil, policy: policy, latched: "The Mac is too hot").block)
  }
  func testBagWarning() {
    let v = Safety.check(power: power(80, thermal: .serious), phoneWalking: true, policy: policy, latched: nil)
    XCTAssertNil(v.block)
    XCTAssertNotNil(v.warning)
    XCTAssertNil(Safety.check(power: power(80, thermal: .serious), phoneWalking: false, policy: policy, latched: nil).warning)
    XCTAssertNil(Safety.check(power: power(80, lid: false, thermal: .serious), phoneWalking: true, policy: policy, latched: nil).warning)
  }
}

final class WireTests: XCTestCase {
  func testPairingURLRoundTrip() {
    let p = Pairing.make(name: "Jo's MacBook Pro")
    let back = Pairing.parse(p.url)
    XCTAssertEqual(back?.id, p.id)
    XCTAssertEqual(back?.key, p.key)
    XCTAssertEqual(back?.name, "Jo's MacBook Pro")
    XCTAssertNil(Pairing.parse("nolid://pair?v=1&id=x&k=short"))
    XCTAssertNil(Pairing.parse("https://example.com"))
  }

  func testPairingCodeRoundTrip() throws {
    let p = Pairing.make(name: "Jo's MacBook Pro")
    let code = try XCTUnwrap(p.code)
    XCTAssertEqual(code.replacingOccurrences(of: "-", with: "").count, 53)
    let back = try XCTUnwrap(Pairing.parse(code))
    XCTAssertEqual(back.id, p.id); XCTAssertEqual(back.key, p.key)
    // Typing is forgiving: lower case, spaces, O for 0, I/L for 1.
    let sloppy = code.lowercased().replacingOccurrences(of: "-", with: " ")
      .replacingOccurrences(of: "0", with: "o").replacingOccurrences(of: "1", with: "l")
    XCTAssertEqual(Pairing.parse(sloppy)?.key, p.key)
    // One wrong character is caught by the checksum.
    var chars = Array(code); let i = chars.firstIndex(where: { $0 != "-" })!
    chars[i] = chars[i] == "A" ? "B" : "A"
    XCTAssertNil(Pairing.parse(String(chars)))
    XCTAssertNil(Pairing.parse("ABCDE-FGHJK"))
    // A pairing whose id isn't derived from its key (made before codes) has no code.
    var old = p; old.id = "dee22f65-2c8f-4b99-8195-a75bad9f0001"
    XCTAssertNil(old.code)
  }

  func testSealOpen() throws {
    let p = Pairing.make(name: "Mac")
    let mac = Sealer(pairing: p, from: .mac)
    let snap = Snapshot(macName: "Mac", version: "1", awake: true, reason: "1 job", sleepAt: nil,
                        jobs: [], recent: [], power: .unknown, blockedBy: nil, phoneWalking: nil, at: Date())
    let data = try mac.seal(event: .snapshot(snap))
    let env = try Sealer.open(data, pairing: p, expectFrom: .mac, lastN: 0)
    XCTAssertEqual(env.event?.snapshot?.reason, "1 job")
    XCTAssertThrowsError(try Sealer.open(data, pairing: p, expectFrom: .mac, lastN: env.n)) { XCTAssertEqual($0 as? SealError, .replayed) }
    XCTAssertThrowsError(try Sealer.open(data, pairing: p, expectFrom: .phone, lastN: 0)) { XCTAssertEqual($0 as? SealError, .wrongMac) }
    let other = Pairing.make(name: "Other")
    XCTAssertThrowsError(try Sealer.open(data, pairing: other, expectFrom: .mac, lastN: 0)) { XCTAssertEqual($0 as? SealError, .badMessage) }
    var tampered = data; tampered[tampered.count / 2] ^= 0xFF
    XCTAssertThrowsError(try Sealer.open(tampered, pairing: p, expectFrom: .mac, lastN: 0))
  }

  func testStaleMessageRejected() throws {
    let p = Pairing.make(name: "Mac")
    let old = Date().addingTimeInterval(-3600)
    let data = try Sealer(pairing: p, from: .phone).seal(request: Request(op: .sleepNow), now: old)
    XCTAssertThrowsError(try Sealer.open(data, pairing: p, expectFrom: .phone, lastN: 0)) { XCTAssertEqual($0 as? SealError, .stale) }
  }

  func testFramesRoundTrip() {
    let message = Data((0..<2000).map { UInt8($0 % 251) })
    let chunks = Frames.split(message, id: 7, maxChunk: 182)
    XCTAssertTrue(chunks.allSatisfy { $0.count <= 182 })
    let a = Frames.Assembler()
    var out: Data?
    for c in chunks.reversed() { out = a.add(c) ?? out }
    XCTAssertEqual(out, message)
  }

  func testSnapshotFitsAFewPackets() throws {
    let now = Date()
    let jobs = (0..<10).map { i in
      Job(id: "j_\(i)", title: String(repeating: "t", count: 200), source: .mcp, message: String(repeating: "m", count: 500),
          startedAt: now, updatedAt: now, idleSeconds: 1800)
    }
    let s = Snapshot(macName: "Mac", version: "1", awake: true, reason: "10 jobs", sleepAt: nil, jobs: jobs, recent: [],
                     power: .unknown, blockedBy: nil, phoneWalking: nil, at: now)
    let p = Pairing.make(name: "Mac")
    let sealed = try Sealer(pairing: p, from: .mac).seal(event: .snapshot(s.forPhone()))
    XCTAssertLessThan(sealed.count, 4000)
  }
}
