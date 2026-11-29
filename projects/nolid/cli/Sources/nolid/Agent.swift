import Foundation
import CoreBluetooth
import NolidKit

/// Where `nolid pair` keeps the pairing (the user's own Application Support, 0600).
enum PairingStore {
  static var file: String { Paths.userDir() + "/pairing.json" }
  static func load() -> Pairing? {
    guard let d = FileManager.default.contents(atPath: file) else { return nil }
    return try? NolidJSON.decoder.decode(Pairing.self, from: d)
  }
  static func save(_ p: Pairing) throws {
    try FileManager.default.createDirectory(atPath: Paths.userDir(), withIntermediateDirectories: true)
    try NolidJSON.encoder.encode(p).write(to: URL(fileURLWithPath: file), options: .atomic)
    chmod(file, 0o600)
  }
  static func remove() { try? FileManager.default.removeItem(atPath: file) }
}

/// `nolid agent`: the Bluetooth side of the phone link, as the logged-in user (launchd agent, or a
/// child of `nolid serve`). The Mac is a Bluetooth peripheral; the paired iPhone app subscribes to
/// `events` (snapshots and notices from the daemon, encrypted) and writes `commands` (sleep now,
/// +1 hour, cancel a job, "I'm walking"), which this forwards to the daemon.
final class PhoneLink: NSObject, CBPeripheralManagerDelegate {
  private let pairing: Pairing
  private let sealer: Sealer
  private var pm: CBPeripheralManager!
  private var events: CBMutableCharacteristic!
  private var commands: CBMutableCharacteristic!
  private var centrals: [UUID: CBCentral] = [:]
  private var assemblers: [UUID: Frames.Assembler] = [:]
  private var pending: [Data] = []
  private var messageId: UInt16 = 0
  private var lastFromPhone: UInt64 = 0
  private var lastSnapshot: Snapshot?
  private var added = false

  init(pairing: Pairing) {
    self.pairing = pairing
    sealer = Sealer(pairing: pairing, from: .mac)
    super.init()
    pm = CBPeripheralManager(delegate: self, queue: .main)
  }

  static func run() throws -> Never {
    guard let p = PairingStore.load() else {
      stderrPrint("nolid agent: no phone paired (run `nolid pair`); nothing to do.")
      exit(0)
    }
    let link = PhoneLink(pairing: p)
    link.followDaemon()
    withExtendedLifetime(link) { RunLoop.main.run() }
    exit(0)
  }

  private func log(_ s: String) { stderrPrint("[nolid agent] \(s)") }

  // MARK: daemon side

  private func followDaemon() {
    Thread.detachNewThread { [weak self] in
      var announced = false
      while self != nil {
        if let c = DaemonClient.connect() {
          announced = false
          self?.log("following the daemon")
          try? c.stream { e in DispatchQueue.main.async { self?.forward(e) } }
          self?.log("daemon connection closed")
        } else if !announced {
          announced = true
          self?.log("waiting for the daemon at \(Paths.socket)")
        }
        sleep(3)
      }
    }
  }

  private func forward(_ e: Event) {
    var e = e
    if var s = e.snapshot {
      s.macId = pairing.id; s.macName = pairing.name
      s = s.forPhone()
      lastSnapshot = s
      e = .snapshot(s)
    }
    send(e)
  }

  // MARK: Bluetooth

  func peripheralManagerDidUpdateState(_ p: CBPeripheralManager) {
    log("Bluetooth state \(p.state.rawValue)")
    guard p.state == .poweredOn else { return }
    if !added {
      events = CBMutableCharacteristic(type: CBUUID(string: BLEIDs.events), properties: [.notify], value: nil, permissions: [.readable])
      commands = CBMutableCharacteristic(type: CBUUID(string: BLEIDs.commands), properties: [.write], value: nil, permissions: [.writeable])
      let service = CBMutableService(type: CBUUID(string: BLEIDs.service), primary: true)
      service.characteristics = [events, commands]
      p.add(service)
      added = true
    }
  }

  func peripheralManager(_ p: CBPeripheralManager, didAdd service: CBService, error: Error?) {
    if let error { log("couldn't add the service: \(error)"); return }
    p.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [CBUUID(string: BLEIDs.service)], CBAdvertisementDataLocalNameKey: "nolid"])
  }

  func peripheralManagerDidStartAdvertising(_ p: CBPeripheralManager, error: Error?) {
    log(error.map { "advertising failed: \($0)" } ?? "advertising to paired phones")
  }

  func peripheralManager(_ p: CBPeripheralManager, central: CBCentral, didSubscribeTo c: CBCharacteristic) {
    centrals[central.identifier] = central
    log("phone subscribed (\(centrals.count) connected)")
    if let s = lastSnapshot { send(.snapshot(s)) }
  }

  func peripheralManager(_ p: CBPeripheralManager, central: CBCentral, didUnsubscribeFrom c: CBCharacteristic) {
    centrals[central.identifier] = nil
    assemblers[central.identifier] = nil
  }

  func peripheralManager(_ p: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
    for r in requests {
      guard r.characteristic.uuid == commands.uuid, let value = r.value else { continue }
      let a = assemblers[r.central.identifier] ?? Frames.Assembler()
      assemblers[r.central.identifier] = a
      if let message = a.add(value) { received(message) }
    }
    if let first = requests.first { p.respond(to: first, withResult: .success) }
  }

  private func received(_ message: Data) {
    guard let env = try? Sealer.open(message, pairing: pairing, expectFrom: .phone, lastN: lastFromPhone), let req = env.request else {
      log("ignored a message that isn't from a paired phone")
      return
    }
    lastFromPhone = env.n
    let allowed: Set<Op> = [.status, .ping, .sleepNow, .extend, .cancel, .activity]
    guard allowed.contains(req.op) else { return }
    log("phone: \(req.op.rawValue)")
    DispatchQueue.global().async { [weak self] in
      let resp = try? DaemonClient.connect()?.send(req)
      DispatchQueue.main.async {
        guard let self else { return }
        if let s = resp?.snapshot { self.forward(.snapshot(s)) }
        if let err = resp?.error { self.send(.notice(Notice(title: "Couldn't do that", body: err, level: .warning))) }
        if resp == nil { self.send(.notice(Notice(title: "The nolid daemon isn't running", body: "Run nolid install on the Mac.", level: .warning))) }
      }
    }
  }

  private func send(_ e: Event) {
    guard added, !centrals.isEmpty, let sealed = try? sealer.seal(event: e) else { return }
    let mtu = centrals.values.map(\.maximumUpdateValueLength).min() ?? 20
    messageId &+= 1
    pending.append(contentsOf: Frames.split(sealed, id: messageId, maxChunk: mtu))
    if pending.count > 400 { pending.removeFirst(pending.count - 400) }
    flush()
  }

  private func flush() {
    while let next = pending.first {
      guard pm.updateValue(next, for: events, onSubscribedCentrals: nil) else { return }
      pending.removeFirst()
    }
  }

  func peripheralManagerIsReady(toUpdateSubscribers p: CBPeripheralManager) { flush() }
}
