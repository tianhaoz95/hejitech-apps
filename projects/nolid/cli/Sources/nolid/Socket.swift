import Foundation
import NolidKit

/// The daemon's Unix socket: one JSON Request per line, one Response per line. After `subscribe`
/// the connection also receives Event lines.
enum UnixSocket {
  /// The longest socket path sockaddr_un holds (103 bytes + NUL). Longer paths would be cut short.
  static let maxPath = MemoryLayout.size(ofValue: sockaddr_un().sun_path) - 1

  static func address(_ path: String) -> sockaddr_un {
    var addr = sockaddr_un()
    addr.sun_family = sa_family_t(AF_UNIX)
    let bytes = Array(path.utf8CString)
    withUnsafeMutableBytes(of: &addr.sun_path) { raw in
      for (i, b) in bytes.prefix(raw.count - 1).enumerated() { raw[i] = UInt8(bitPattern: b) }
    }
    return addr
  }

  static func connect(_ path: String) -> Int32? {
    guard path.utf8.count <= maxPath else { return nil }
    let fd = socket(AF_UNIX, SOCK_STREAM, 0)
    guard fd >= 0 else { return nil }
    var addr = address(path)
    let ok = withUnsafePointer(to: &addr) {
      $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { Darwin.connect(fd, $0, socklen_t(MemoryLayout<sockaddr_un>.size)) }
    }
    guard ok == 0 else { close(fd); return nil }
    var one: Int32 = 1
    setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
    return fd
  }

  static func writeAll(_ fd: Int32, _ data: Data) -> Bool {
    data.withUnsafeBytes { raw -> Bool in
      var off = 0
      while off < raw.count {
        let n = write(fd, raw.baseAddress! + off, raw.count - off)
        if n <= 0 { if n < 0 && errno == EINTR { continue }; return false }
        off += n
      }
      return true
    }
  }
}

/// Reads newline-separated lines from a file descriptor.
final class LineReader {
  let fd: Int32
  private var buffer = Data()
  init(fd: Int32) { self.fd = fd }

  func next() -> Data? {
    while true {
      if let nl = buffer.firstIndex(of: 0x0A) {
        let line = buffer[buffer.startIndex..<nl]
        buffer.removeSubrange(buffer.startIndex...nl)
        return Data(line)
      }
      var chunk = [UInt8](repeating: 0, count: 16384)
      let n = read(fd, &chunk, chunk.count)
      if n < 0 && errno == EINTR { continue }
      if n <= 0 { return nil }
      buffer.append(contentsOf: chunk[0..<n])
      if buffer.count > 4 << 20 { return nil }
    }
  }
}

/// A connection to the daemon from the CLI, the MCP server, the hook or the phone link.
final class DaemonClient {
  let fd: Int32
  private let reader: LineReader

  static func connect(path: String = Paths.socket, timeout: Double = 2) -> DaemonClient? {
    guard let fd = UnixSocket.connect(path) else { return nil }
    var tv = timeval(tv_sec: Int(timeout), tv_usec: Int32((timeout - floor(timeout)) * 1_000_000))
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
    return DaemonClient(fd: fd)
  }

  private init(fd: Int32) { self.fd = fd; reader = LineReader(fd: fd) }
  deinit { close(fd) }

  func send(_ r: Request) throws -> Response {
    guard UnixSocket.writeAll(fd, try NolidJSON.line(r)) else { throw CLIError("lost the connection to the nolid daemon") }
    guard let line = reader.next() else { throw CLIError("the nolid daemon didn't answer") }
    return try NolidJSON.decoder.decode(Response.self, from: line)
  }

  /// Sends a request and throws its error, if any.
  @discardableResult
  func must(_ r: Request) throws -> Response {
    let resp = try send(r)
    if !resp.ok { throw CLIError(resp.error ?? "the daemon refused \(r.op.rawValue)") }
    return resp
  }

  /// Subscribes and calls `onEvent` for every event until the connection drops.
  func stream(_ onEvent: (Event) -> Void) throws {
    var tv = timeval(tv_sec: 0, tv_usec: 0)
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
    _ = try must(Request(op: .subscribe))
    while let line = reader.next() {
      if let e = try? NolidJSON.decoder.decode(Event.self, from: line) { onEvent(e) }
    }
  }
}
