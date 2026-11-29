import CoreBluetooth
import Foundation
import NolidKit

/// The phone side of the link: a Bluetooth central that finds paired Macs (`nolid agent`),
/// subscribes to their events and writes commands. State restoration lets iOS relaunch the app in
/// the background when a Mac sends something, even after the system ended it.
final class BLEClient: NSObject, CBCentralManagerDelegate, CBPeripheralDelegate {
  static let restoreId = "com.hejitech.nolid.central"
  private static let knownKey = "knownPeripherals"

  private var central: CBCentralManager!
  private var peripherals: [UUID: CBPeripheral] = [:]
  private var commandChars: [UUID: CBCharacteristic] = [:]
  private var assemblers: [UUID: Frames.Assembler] = [:]
  /// Which Mac (pairing id) each peripheral turned out to be.
  private(set) var macOf: [UUID: String] = [:]
  private var writes: [UUID: [Data]] = [:]
  private var writing: Set<UUID> = []
  private var messageId: UInt16 = 0
  private var sealers: [String: Sealer] = [:]

  var pairings: () -> [Pairing] = { [] }
  var onEnvelope: (Envelope, Pairing) -> Void = { _, _ in }
  var onState: (CBManagerState) -> Void = { _ in }
  var onConnection: (String, Bool) -> Void = { _, _ in }

  override init() {
    super.init()
    central = CBCentralManager(delegate: self, queue: .main, options: [CBCentralManagerOptionRestoreIdentifierKey: Self.restoreId])
  }

  var state: CBManagerState { central.state }

  func start() {
    guard central.state == .poweredOn, !pairings().isEmpty else { return }
    let ids = (UserDefaults.standard.stringArray(forKey: Self.knownKey) ?? []).compactMap(UUID.init)
    for p in central.retrievePeripherals(withIdentifiers: ids) where peripherals[p.identifier] == nil { adopt(p) }
    central.scanForPeripherals(withServices: [CBUUID(string: BLEIDs.service)], options: nil)
  }

  /// Sends a request to one Mac. Returns false when that Mac isn't connected right now.
  @discardableResult
  func send(_ request: Request, to pairing: Pairing) -> Bool {
    guard let pid = macOf.first(where: { $0.value == pairing.id })?.key,
          let p = peripherals[pid], p.state == .connected, commandChars[pid] != nil else { return false }
    let sealer = sealers[pairing.id] ?? Sealer(pairing: pairing, from: .phone)
    sealers[pairing.id] = sealer
    guard let data = try? sealer.seal(request: request) else { return false }
    messageId &+= 1
    let max = p.maximumWriteValueLength(for: .withResponse)
    writes[pid, default: []].append(contentsOf: Frames.split(data, id: messageId, maxChunk: max))
    pump(pid)
    return true
  }

  func forget(macId: String) {
    for (pid, mac) in macOf where mac == macId {
      if let p = peripherals[pid] { central.cancelPeripheralConnection(p) }
      peripherals[pid] = nil; macOf[pid] = nil
    }
    sealers[macId] = nil
    saveKnown()
  }

  private func pump(_ pid: UUID) {
    guard !writing.contains(pid), let p = peripherals[pid], let c = commandChars[pid], var q = writes[pid], !q.isEmpty else { return }
    let next = q.removeFirst(); writes[pid] = q
    writing.insert(pid)
    p.writeValue(next, for: c, type: .withResponse)
  }

  private func adopt(_ p: CBPeripheral) {
    peripherals[p.identifier] = p
    p.delegate = self
    if p.state != .connected { central.connect(p, options: nil) }
    else { p.discoverServices([CBUUID(string: BLEIDs.service)]) }
    saveKnown()
  }

  private func saveKnown() {
    UserDefaults.standard.set(peripherals.keys.map(\.uuidString), forKey: Self.knownKey)
  }

  // MARK: CBCentralManagerDelegate

  func centralManager(_ c: CBCentralManager, willRestoreState dict: [String: Any]) {
    for p in (dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral]) ?? [] {
      peripherals[p.identifier] = p
      p.delegate = self
    }
  }

  func centralManagerDidUpdateState(_ c: CBCentralManager) {
    onState(c.state)
    guard c.state == .poweredOn else { return }
    for p in peripherals.values { adopt(p) }
    start()
  }

  func centralManager(_ c: CBCentralManager, didDiscover p: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber) {
    if peripherals[p.identifier] == nil { adopt(p) }
  }

  func centralManager(_ c: CBCentralManager, didConnect p: CBPeripheral) {
    p.delegate = self
    p.discoverServices([CBUUID(string: BLEIDs.service)])
  }

  func centralManager(_ c: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
    c.connect(p, options: nil)
  }

  func centralManager(_ c: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
    commandChars[p.identifier] = nil
    writing.remove(p.identifier)
    if let mac = macOf[p.identifier] { onConnection(mac, false) }
    // A pending connect never times out: iOS completes it (and wakes the app) when the Mac is back.
    if peripherals[p.identifier] != nil { c.connect(p, options: nil) }
  }

  // MARK: CBPeripheralDelegate

  func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
    guard let s = p.services?.first(where: { $0.uuid == CBUUID(string: BLEIDs.service) }) else { return }
    p.discoverCharacteristics([CBUUID(string: BLEIDs.events), CBUUID(string: BLEIDs.commands)], for: s)
  }

  func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
    for c in s.characteristics ?? [] {
      if c.uuid == CBUUID(string: BLEIDs.events) { p.setNotifyValue(true, for: c) }
      if c.uuid == CBUUID(string: BLEIDs.commands) { commandChars[p.identifier] = c }
    }
    // The Mac sends its snapshot when we subscribe, which tells us which pairing it is. With one
    // pairing (or a Mac seen before) ask for a fresh one right away too.
    let all = pairings()
    if macOf[p.identifier] == nil, all.count == 1 { macOf[p.identifier] = all[0].id }
    if let mac = macOf[p.identifier], let pairing = all.first(where: { $0.id == mac }) {
      onConnection(mac, true)
      send(Request(op: .status), to: pairing)
    }
  }

  func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
    guard let value = c.value else { return }
    let a = assemblers[p.identifier] ?? Frames.Assembler()
    assemblers[p.identifier] = a
    guard let message = a.add(value) else { return }
    for pairing in pairings() {
      let last = LastSeen.get(pairing.id)
      if let env = try? Sealer.open(message, pairing: pairing, expectFrom: .mac, lastN: last) {
        LastSeen.set(pairing.id, env.n)
        macOf[p.identifier] = pairing.id
        onConnection(pairing.id, true)
        onEnvelope(env, pairing)
        return
      }
    }
  }

  func peripheral(_ p: CBPeripheral, didWriteValueFor c: CBCharacteristic, error: Error?) {
    writing.remove(p.identifier)
    pump(p.identifier)
  }
}

/// The highest message counter accepted from each Mac, kept across launches (no replays).
enum LastSeen {
  static func get(_ mac: String) -> UInt64 { UInt64(UserDefaults.standard.string(forKey: "lastN." + mac) ?? "0") ?? 0 }
  static func set(_ mac: String, _ n: UInt64) { UserDefaults.standard.set(String(n), forKey: "lastN." + mac) }
}
