import Foundation

struct APIError: LocalizedError {
  var status: Int
  var code: String
  var message: String
  var errorDescription: String? { message }
}

/// Talks to one Flightplan server with one device token.
struct API {
  var baseURL: URL
  var token: String?

  static let session: URLSession = {
    let c = URLSessionConfiguration.default
    c.timeoutIntervalForRequest = 15
    c.waitsForConnectivity = false
    c.protocolClasses = [DemoURLProtocol.self] + (c.protocolClasses ?? [])
    return URLSession(configuration: c)
  }()

  func request(_ method: String, _ path: String, query: [String: String] = [:], body: [String: Any]? = nil) async throws -> Data {
    var comps = URLComponents(url: baseURL.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
    if !query.isEmpty { comps.queryItems = query.map { URLQueryItem(name: $0.key, value: $0.value) } }
    var req = URLRequest(url: comps.url!)
    req.httpMethod = method
    if let token { req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
    if let body {
      req.setValue("application/json", forHTTPHeaderField: "Content-Type")
      req.httpBody = try JSONSerialization.data(withJSONObject: Self.jsonable(body))
    }
    let (data, resp) = try await Self.session.data(for: req)
    let status = (resp as? HTTPURLResponse)?.statusCode ?? 0
    guard (200..<300).contains(status) else {
      if let e = try? JSONCoding.decoder.decode(APIErrorBody.self, from: data) {
        throw APIError(status: status, code: e.error.code, message: e.error.message)
      }
      throw APIError(status: status, code: "http_\(status)", message: "The server answered \(status).")
    }
    return data
  }

  func get<T: Decodable>(_ path: String, query: [String: String] = [:], as: T.Type = T.self) async throws -> T {
    try JSONCoding.decoder.decode(T.self, from: try await request("GET", path, query: query))
  }

  @discardableResult
  func send(_ method: String, _ path: String, _ body: [String: Any]? = nil) async throws -> Data {
    try await request(method, path, body: body)
  }

  func send<T: Decodable>(_ method: String, _ path: String, _ body: [String: Any]? = nil, as: T.Type) async throws -> T {
    try JSONCoding.decoder.decode(T.self, from: try await request(method, path, body: body))
  }

  /// Dates become ISO strings; nested arrays/dictionaries are converted too.
  static func jsonable(_ v: Any) -> Any {
    switch v {
    case let d as Date: return JSONCoding.iso(d)
    case let a as [Any]: return a.map(jsonable)
    case let m as [String: Any]: return m.mapValues(jsonable)
    default: return v
    }
  }

  /// Accepts "host:port", "http://…" or "https://…"; defaults to https except for local addresses.
  static func normalize(_ raw: String) -> URL? {
    var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
    while s.hasSuffix("/") { s.removeLast() }
    if s.isEmpty { return nil }
    if !s.contains("://") {
      let host = s.split(separator: ":").first.map(String.init) ?? s
      let local = host == "localhost" || host.hasSuffix(".local") || host.first?.isNumber == true
      s = (local ? "http://" : "https://") + s
    }
    guard let u = URL(string: s), u.host != nil else { return nil }
    return u
  }
}
