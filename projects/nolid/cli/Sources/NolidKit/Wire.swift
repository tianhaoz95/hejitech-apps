import Foundation
import CryptoKit

/// The phone link: pairing codes, encrypted envelopes and Bluetooth framing, shared by the Mac's
/// `nolid agent` and the iPhone app.

public enum BLEIDs {
  public static let service = "B7E1D0A0-4C1D-4E55-9A0D-0D1D5EEB1E00"
  /// Mac → phone (notify): sealed Events.
  public static let events = "B7E1D0A0-4C1D-4E55-9A0D-0D1D5EEB1E01"
  /// Phone → Mac (write with response): sealed Requests.
  public static let commands = "B7E1D0A0-4C1D-4E55-9A0D-0D1D5EEB1E02"
}

/// What `nolid pair` shows as a QR code: nolid://pair?v=1&id=<mac id>&n=<mac name>&k=<key>.
public struct Pairing: Codable, Sendable, Equatable, Identifiable {
  public var id: String
  public var name: String
  /// 32 random bytes, base64url. Only the Mac and the paired phones have it.
  public var key: String
  public var createdAt: Date

  public init(id: String, name: String, key: String, createdAt: Date) {
    self.id = id; self.name = name; self.key = key; self.createdAt = createdAt
  }

  public static func make(name: String, now: Date = Date()) -> Pairing {
    let key = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
    return Pairing(id: derivedId(key), name: name, key: Base64URL.encode(key), createdAt: now)
  }

  /// The Mac's id, derived from the key so a typed code (key only) is enough to pair.
  public static func derivedId(_ key: Data) -> String {
    var b = Array(SHA256.hash(data: Data("nolid-id".utf8) + key).prefix(16))
    b[6] = (b[6] & 0x0F) | 0x40; b[8] = (b[8] & 0x3F) | 0x80
    return UUID(uuid: (b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7], b[8], b[9], b[10], b[11], b[12], b[13], b[14], b[15]))
      .uuidString.lowercased()
  }

  /// The pairing as a code to type: the key plus one checksum byte in Crockford base32, groups of
  /// five (53 characters). Only pairings whose id is derived from the key have one.
  public var code: String? {
    guard let raw = Base64URL.decode(key), raw.count == 32, id == Pairing.derivedId(raw) else { return nil }
    let sum = Pairing.checksum(raw)
    let chars = Array(Base32.encode(raw + [sum]))
    return stride(from: 0, to: chars.count, by: 5).map { String(chars[$0..<min($0 + 5, chars.count)]) }.joined(separator: "-")
  }

  static func checksum(_ raw: Data) -> UInt8 { Array(SHA256.hash(data: Data("nolid-code".utf8) + raw))[0] }

  /// A typed code: case, spaces, dashes and the usual look-alikes (O/0, I/L/1) don't matter.
  public static func parseCode(_ text: String, now: Date = Date()) -> Pairing? {
    guard let data = Base32.decode(text), data.count == 33 else { return nil }
    let raw = data.prefix(32), sum = data.last!
    guard checksum(Data(raw)) == sum else { return nil }
    return Pairing(id: derivedId(Data(raw)), name: "Mac", key: Base64URL.encode(Data(raw)), createdAt: now)
  }

  public var url: String {
    var c = URLComponents()
    c.scheme = "nolid"; c.host = "pair"
    c.queryItems = [.init(name: "v", value: "1"), .init(name: "id", value: id), .init(name: "n", value: name), .init(name: "k", value: key)]
    return c.string ?? ""
  }

  /// A nolid://pair link or a typed code.
  public static func parse(_ text: String, now: Date = Date()) -> Pairing? {
    if !text.contains("://") { return parseCode(text, now: now) }
    guard let c = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
          c.scheme == "nolid", c.host == "pair" else { return nil }
    func q(_ n: String) -> String? { c.queryItems?.first(where: { $0.name == n })?.value }
    guard q("v") == "1", let id = q("id"), !id.isEmpty, let key = q("k"),
          let raw = Base64URL.decode(key), raw.count == 32 else { return nil }
    return Pairing(id: id, name: q("n") ?? "Mac", key: key, createdAt: now)
  }

  public var symmetricKey: SymmetricKey { SymmetricKey(data: Base64URL.decode(key) ?? Data()) }
}

/// Crockford base32 (no padding), for codes people type.
public enum Base32 {
  static let alphabet = Array("0123456789ABCDEFGHJKMNPQRSTVWXYZ")

  public static func encode(_ d: Data) -> String {
    var out = "", buffer = 0, bits = 0
    for byte in d {
      buffer = (buffer << 8) | Int(byte); bits += 8
      while bits >= 5 { bits -= 5; out.append(alphabet[(buffer >> bits) & 31]) }
    }
    if bits > 0 { out.append(alphabet[(buffer << (5 - bits)) & 31]) }
    return out
  }

  public static func decode(_ s: String) -> Data? {
    var out = Data(), buffer = 0, bits = 0
    for ch in s.uppercased() {
      if ch == "-" || ch == " " || ch.isNewline { continue }
      let c: Character = ch == "O" ? "0" : (ch == "I" || ch == "L") ? "1" : ch
      guard let v = alphabet.firstIndex(of: c) else { return nil }
      buffer = ((buffer << 5) | v) & 0xFFFF; bits += 5
      if bits >= 8 { bits -= 8; out.append(UInt8((buffer >> bits) & 0xFF)) }
    }
    return out
  }
}

public enum Base64URL {
  public static func encode(_ d: Data) -> String {
    d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
      .replacingOccurrences(of: "=", with: "")
  }
  public static func decode(_ s: String) -> Data? {
    var b = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
    while b.count % 4 != 0 { b.append("=") }
    return Data(base64Encoded: b)
  }
}

/// The plaintext of one Bluetooth message. `n` only grows (microseconds, monotonic per sender), so a
/// recorded message can't be replayed; `ts` bounds how old a message may be.
public struct Envelope: Codable, Sendable, Equatable {
  public enum From: String, Codable, Sendable { case mac, phone }
  public var v: Int = 1
  public var mac: String
  public var from: From
  public var n: UInt64
  public var ts: Date
  public var event: Event?
  public var request: Request?
  public init(mac: String, from: From, n: UInt64, ts: Date, event: Event? = nil, request: Request? = nil) {
    self.mac = mac; self.from = from; self.n = n; self.ts = ts; self.event = event; self.request = request
  }
}

public enum SealError: Error, Equatable { case badMessage, wrongMac, replayed, stale }

/// Encrypts envelopes with the pairing key (ChaCha20-Poly1305) after zlib-compressing the JSON.
public struct Sealer: Sendable {
  public let pairing: Pairing
  public let from: Envelope.From
  private let counter = Counter()

  public init(pairing: Pairing, from: Envelope.From) { self.pairing = pairing; self.from = from }

  public func seal(event: Event? = nil, request: Request? = nil, now: Date = Date()) throws -> Data {
    let env = Envelope(mac: pairing.id, from: from, n: counter.next(now: now), ts: now, event: event, request: request)
    let json = try NolidJSON.encoder.encode(env)
    let packed = (try? (json as NSData).compressed(using: .zlib) as Data) ?? json
    let flagged = Data([packed.count < json.count ? 1 : 0]) + (packed.count < json.count ? packed : json)
    return try ChaChaPoly.seal(flagged, using: pairing.symmetricKey).combined
  }

  /// Opens a message from the other side. `lastN` is the highest `n` accepted from it so far.
  public static func open(_ data: Data, pairing: Pairing, expectFrom: Envelope.From, lastN: UInt64, now: Date = Date(), maxAge: TimeInterval = 600) throws -> Envelope {
    guard let box = try? ChaChaPoly.SealedBox(combined: data),
          let flagged = try? ChaChaPoly.open(box, using: pairing.symmetricKey), let flag = flagged.first else {
      throw SealError.badMessage
    }
    let body = flagged.dropFirst()
    let json: Data
    if flag == 1 {
      guard let raw = try? (Data(body) as NSData).decompressed(using: .zlib) as Data else { throw SealError.badMessage }
      json = raw
    } else { json = Data(body) }
    guard let env = try? NolidJSON.decoder.decode(Envelope.self, from: json) else { throw SealError.badMessage }
    guard env.mac == pairing.id, env.from == expectFrom else { throw SealError.wrongMac }
    guard env.n > lastN else { throw SealError.replayed }
    guard abs(env.ts.timeIntervalSince(now)) <= maxAge else { throw SealError.stale }
    return env
  }

  final class Counter: @unchecked Sendable {
    private var last: UInt64 = 0
    private let lock = NSLock()
    func next(now: Date) -> UInt64 {
      lock.lock(); defer { lock.unlock() }
      let us = UInt64(max(0, now.timeIntervalSince1970) * 1_000_000)
      last = max(last + 1, us)
      return last
    }
  }
}

/// Splits a message into Bluetooth-sized chunks: [message id: 2 bytes][index][count][payload…].
public enum Frames {
  public static let headerSize = 4

  public static func split(_ message: Data, id: UInt16, maxChunk: Int) -> [Data] {
    let room = max(16, maxChunk - headerSize)
    let count = max(1, (message.count + room - 1) / room)
    precondition(count <= 255, "message too big for the phone link")
    return (0..<count).map { i in
      let start = message.startIndex + i * room
      let end = min(message.endIndex, start + room)
      var d = Data([UInt8(id >> 8), UInt8(id & 0xFF), UInt8(i), UInt8(count)])
      d.append(message[start..<end])
      return d
    }
  }

  /// Puts chunks back together; partial messages older than 30 s are dropped.
  public final class Assembler: @unchecked Sendable {
    private var parts: [UInt16: (count: Int, chunks: [Int: Data], started: Date)] = [:]
    public init() {}

    public func add(_ chunk: Data, now: Date = Date()) -> Data? {
      guard chunk.count >= Frames.headerSize else { return nil }
      let b = [UInt8](chunk.prefix(Frames.headerSize))
      let id = UInt16(b[0]) << 8 | UInt16(b[1]), index = Int(b[2]), count = Int(b[3])
      guard count > 0, index < count else { return nil }
      parts = parts.filter { now.timeIntervalSince($0.value.started) < 30 }
      var entry = parts[id] ?? (count, [:], now)
      if entry.count != count { entry = (count, [:], now) }
      entry.chunks[index] = Data(chunk.dropFirst(Frames.headerSize))
      if entry.chunks.count == count {
        parts[id] = nil
        return (0..<count).reduce(into: Data()) { $0.append(entry.chunks[$1]!) }
      }
      parts[id] = entry
      return nil
    }
  }
}

extension Snapshot {
  /// What goes to the phone: fewer finished jobs and shorter texts, so it fits a few Bluetooth packets.
  public func forPhone() -> Snapshot {
    var s = self
    s.recent = Array(recent.prefix(5))
    s.jobs = Array(jobs.prefix(10)).map { j in
      var j = j; j.message = j.message.map { String($0.prefix(160)) }; j.title = String(j.title.prefix(80)); return j
    }
    s.recent = s.recent.map { c in var c = c; c.summary = c.summary.map { String($0.prefix(160)) }; c.job.message = nil; return c }
    return s
  }
}
