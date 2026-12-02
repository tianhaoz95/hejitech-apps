import FolioKit
import Foundation

/// How the Apple Watch displays an artifact on Page 2. Set once in the Watch's Settings tab
/// and persisted in UserDefaults (`@AppStorage`).
public enum WatchDisplayMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case reader
    case fullPage

    public static let storageKey = "watchArtifactDisplayMode"

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .reader: "Reader Mode"
        case .fullPage: "Full Page"
        }
    }

    public var subtitle: String {
        switch self {
        case .reader: "Native OLED text"
        case .fullPage: "Visual page layout"
        }
    }
}

/// Keys exchanged between iPhone and Apple Watch over WatchConnectivity.
public enum WatchMessage {
    public static let payloadData = "folioWatchPayload"
    public static let kind = "kind"
    public static let kindRequestSession = "requestSession"
}

/// The signed-in session and server coordinates synced from the iPhone app to the Apple Watch.
public struct WatchSyncPayload: Codable, Sendable {
    public var session: AuthSession?
    public var site: String
    public var supabaseURL: String
    public var anonKey: String
    public var updatedAt: Double

    public init(session: AuthSession?, config: ServerConfig, updatedAt: Double = Date().timeIntervalSince1970) {
        self.session = session
        self.site = config.site.absoluteString
        self.supabaseURL = config.supabaseURL.absoluteString
        self.anonKey = config.anonKey
        self.updatedAt = updatedAt
    }

    public var serverConfig: ServerConfig? {
        guard let siteURL = URL(string: site), let supaURL = URL(string: supabaseURL) else { return nil }
        return ServerConfig(site: siteURL, supabaseURL: supaURL, anonKey: anonKey)
    }

    public func encode() -> Data? {
        try? JSONEncoder().encode(self)
    }

    public static func decode(from data: Data) -> WatchSyncPayload? {
        try? JSONDecoder().decode(WatchSyncPayload.self, from: data)
    }
}
