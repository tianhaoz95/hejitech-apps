import Foundation

// What the Folio Worker's REST API (/api/*) returns. Fields the app doesn't need are left out, and
// most are optional so an older app keeps working when the server adds or drops one.

public enum Role: String, Codable, Sendable, CaseIterable {
    case owner, editor, viewer

    public var canEdit: Bool { self != .viewer }
    public var canReview: Bool { self != .viewer }
    public var label: String { rawValue.capitalized }
}

public enum Visibility: String, Codable, Sendable {
    case `private`, link
}

public struct ArtifactSummary: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var slug: String
    public var title: String
    public var description: String
    public var visibility: Visibility
    public var role: Role
    public var head_version: Int
    public var open_suggestions: Int
    /// The agent of the newest open suggestion (absent from servers older than 0.2.7).
    public var review_agent: String?
    /// Comments not yet resolved, replies included (absent from servers older than 0.2.7).
    public var unresolved_comments: Int?
    /// Starred by the signed-in person (absent from servers older than 0.2.4).
    public var favorite: Bool?
    /// Lightweight labels (absent from servers older than 0.3.5).
    public var tags: [String]?
    public var updated_at: Date
    public var created_at: Date

    public var isFavorite: Bool { favorite ?? false }
    public var tagList: [String] { tags ?? [] }
    /// Open suggestions the signed-in person can accept or reject (viewers can't review).
    public var needsReview: Bool { open_suggestions > 0 && role.canReview }
}

/// One search result: the artifact, where the words matched, and excerpts from its files.
public struct SearchHit: Codable, Hashable, Identifiable, Sendable {
    public struct FileMatch: Codable, Hashable, Sendable {
        public var path: String
        public var excerpt: String
    }
    public var artifact: ArtifactSummary
    public var matched_in: [String]
    public var files: [FileMatch]
    public var id: String { artifact.id }
}

/// The account's plan (GET /api/pro): Pro from the App Store, the web or an invite, and its limits.
public struct ProStatus: Codable, Hashable, Sendable {
    public struct Limits: Codable, Hashable, Sendable {
        public var artifacts: Int
        public var versionBytes: Int
        public var webhooks: Int
        /// New versions a month; nil means no fixed limit (or an older server).
        public var monthlySaves: Int?
    }
    public var pro: Bool
    /// app_store, stripe or grant; nil without Pro.
    public var source: String?
    /// annual or lifetime.
    public var plan: String?
    public var until: Date?
    /// Where it's managed: app_store or stripe.
    public var manage: String?
    public var had_purchase: Bool
    public var limits: Limits?
    public var free: Limits?
    public var pro_limits: Limits?
    public var artifacts: Int?

    public init(pro: Bool, source: String? = nil, plan: String? = nil, until: Date? = nil, manage: String? = nil, had_purchase: Bool = false) {
        self.pro = pro
        self.source = source
        self.plan = plan
        self.until = until
        self.manage = manage
        self.had_purchase = had_purchase
    }
}

public struct Artifact: Codable, Hashable, Sendable {
    public var id: String
    public var slug: String
    public var title: String
    public var description: String
    public var visibility: Visibility
    public var tags: [String]?
    public var max_versions: Int?
    public var head_version: Int
    public var updated_at: Date?

    public var tagList: [String] { tags ?? [] }
}

/// Retention preferences (nil = unlimited). Favorite artifacts are exempt from automatic pruning.
public struct RetentionSettings: Codable, Hashable, Sendable {
    public var max_artifacts: Int?
    public var max_versions: Int?

    public init(max_artifacts: Int? = nil, max_versions: Int? = nil) {
        self.max_artifacts = max_artifacts
        self.max_versions = max_versions
    }
}

/// Storage and monthly request usage returned by GET /api/settings.
public struct UsageSummary: Codable, Hashable, Sendable {
    public var period: String
    public var period_start: Date
    public var period_end: Date
    public var storage_bytes: Int64
    public var storage_limit_bytes: Int64
    public var requests: Int
    public var api_requests: Int
    public var mcp_requests: Int
    public var requests_limit: Int
    public var artifacts: Int
    public var favorite_artifacts: Int
    public var artifacts_limit: Int
    public var versions: Int
    /// New versions this month (nil from an older server) and the plan's limit (nil: no fixed limit).
    public var saves: Int?
    public var saves_limit: Int?
    /// Free plan: when its limits start, while that's ahead.
    public var limits_start: Date?

    /// "February 1, 2027". In UTC, the limits' own day: in the US the phone's zone would say January 31.
    public static func longDay(_ date: Date, locale: Locale = .current) -> String {
        var style = Date.FormatStyle(date: .long, time: .omitted, locale: locale)
        style.timeZone = .gmt
        return date.formatted(style)
    }

    public var savesRatio: Double {
        guard let saves, let limit = saves_limit, limit > 0 else { return 0 }
        return min(1, Double(saves) / Double(limit))
    }
    public var storageRatio: Double {
        storage_limit_bytes > 0 ? min(1, Double(storage_bytes) / Double(storage_limit_bytes)) : 0
    }
    public var requestsRatio: Double {
        requests_limit > 0 ? min(1, Double(requests) / Double(requests_limit)) : 0
    }
    public var artifactsRatio: Double {
        artifacts_limit > 0 ? min(1, Double(artifacts) / Double(artifacts_limit)) : 0
    }
}

public struct PrunedCounts: Codable, Hashable, Sendable {
    public var artifacts: Int
    public var versions: Int
}

public struct AccountSettings: Codable, Hashable, Sendable {
    public var retention: RetentionSettings
    /// Free plan: `retention` is a fixed preset that only Folio Pro can change.
    public var retention_locked: Bool?
    public var usage: UsageSummary
    public var pruned: PrunedCounts?
}

public struct VersionHead: Codable, Hashable, Sendable {
    public var number: Int
    public var message: String
    public var agent: String
    public var model: String?
    public var kind: String?
    public var created_at: Date
}

public struct FileView: Codable, Hashable, Sendable, Identifiable {
    public var path: String
    public var type: String
    public var size: Int
    public var text: Bool?
    public var id: String { path }
}

public struct ArtifactDetail: Codable, Hashable, Sendable {
    public var artifact: Artifact
    public var role: Role?
    public var head: VersionHead
    public var files: [FileView]
    public var open_suggestions: Int
    public var unresolved_comments: Int
    public var mcp_url: String?
}

public struct Version: Codable, Hashable, Identifiable, Sendable {
    public var number: Int
    public var parent: Int?
    public var message: String
    public var agent: String
    public var model: String?
    public var via: String?
    public var kind: String?
    public var restored_from: Int?
    public var created_at: Date
    public var files: Int?
    public var id: Int { number }
}

public enum SuggestionStatus: String, Codable, Sendable {
    case open, accepted, rejected, withdrawn
}

public struct Suggestion: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var number: Int
    public var base_version: Int
    public var title: String
    public var rationale: String
    public var status: SuggestionStatus
    public var agent: String
    public var model: String?
    public var resolved_agent: String?
    public var resolution_note: String?
    public var result_version: Int?
    public var created_at: Date
    public var resolved_at: Date?
}

public struct DiffLine: Codable, Hashable, Sendable {
    public enum Kind: String, Codable, Sendable { case same, add, del }
    public var kind: Kind
    public var text: String
    public var a: Int?
    public var b: Int?
}

public struct Hunk: Codable, Hashable, Sendable {
    public var aStart: Int
    public var aLines: Int
    public var bStart: Int
    public var bLines: Int
    public var lines: [DiffLine]
}

public struct FileDiff: Codable, Hashable, Sendable, Identifiable {
    public enum Status: String, Codable, Sendable { case added, deleted, modified, renamed, binary }
    public var path: String
    public var status: Status
    public var from: String?
    public var hunks: [Hunk]
    public var added: Int
    public var removed: Int
    public var truncated: Bool?
    public var id: String { path }
}

public struct SuggestionDetail: Codable, Hashable, Sendable {
    public var suggestion: Suggestion
    public var files: [FileDiff]
    public var applies_to_head: Bool
    public var head_version: Int
}

public struct VersionDiff: Codable, Hashable, Sendable {
    public var from: Int
    public var to: Int
    public var files: [FileDiff]
}

public struct CommentAnchor: Codable, Hashable, Sendable {
    public var selector: String?
    public var text: String?
    public var line: Int?
    public var end_line: Int?

    public init(selector: String? = nil, text: String? = nil, line: Int? = nil, end_line: Int? = nil) {
        self.selector = selector
        self.text = text
        self.line = line
        self.end_line = end_line
    }

    /// The request body's `anchor`, or nil when there's nothing to point at.
    public var json: [String: Any]? {
        var d: [String: Any] = [:]
        if let selector, !selector.isEmpty { d["selector"] = selector }
        if let text, !text.isEmpty { d["text"] = text }
        if let line { d["line"] = line }
        if let end_line { d["end_line"] = end_line }
        return d.isEmpty ? nil : d
    }
}

public struct Comment: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var body: String
    public var agent: String
    public var model: String?
    public var version: Int?
    public var path: String?
    public var anchor: CommentAnchor?
    public var reply_to: String?
    public var resolved: Bool
    public var created_at: Date
    public var suggestion: Int?
}

public struct ArtifactRef: Codable, Hashable, Sendable {
    public var slug: String
    public var title: String
}

public struct ActivityEvent: Codable, Hashable, Identifiable, Sendable {
    public var id: Int
    public var kind: String
    public var version: Int?
    public var suggestion_number: Int?
    public var agent: String
    public var via: String?
    public var summary: String
    public var created_at: Date
    public var artifact: ArtifactRef?
}

public struct EventPage: Codable, Hashable, Sendable {
    public var head_version: Int
    public var events: [ActivityEvent]
}

public struct Member: Codable, Hashable, Identifiable, Sendable {
    public var user_id: String
    public var role: Role
    public var email: String?
    public var id: String { user_id }
}

public struct Invite: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var role: Role
    public var uses: Int?
    public var expires_at: Date?
    public var created_at: Date
}

public struct Owner: Codable, Hashable, Sendable {
    public var id: String
    public var email: String?
}

public struct Sharing: Codable, Hashable, Sendable {
    public var owner: Owner
    public var members: [Member]
    public var invites: [Invite]
    public var visibility: Visibility
}

public struct NewInvite: Codable, Hashable, Sendable {
    public var url: String
    public var role: Role
    public var expires_at: Date?
}

public struct AgentToken: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var name: String
    public var created_at: Date
    public var last_used_at: Date?
}

public struct NewToken: Codable, Hashable, Sendable {
    public var id: String
    public var token: String
}

public struct Created: Codable, Hashable, Sendable {
    public var slug: String
    public var version: Int
}

public struct PushPrefs: Codable, Hashable, Sendable {
    public var suggestions: Bool
    public var comments: Bool
    public var edits: Bool

    public init(suggestions: Bool = true, comments: Bool = true, edits: Bool = true) {
        self.suggestions = suggestions
        self.comments = comments
        self.edits = edits
    }
}

/// A file to create an artifact with: text, or bytes sent as base64.
public struct NewFile: Hashable, Sendable {
    public var path: String
    public var content: String?
    public var data: Data?

    public init(path: String, content: String) {
        self.path = path
        self.content = content
    }

    public init(path: String, data: Data) {
        self.path = path
        self.data = data
    }

    var json: [String: String] {
        if let content { return ["path": path, "content": content] }
        return ["path": path, "base64": (data ?? Data()).base64EncodedString()]
    }
}

extension JSONDecoder {
    /// Postgres timestamps (`2026-11-18T05:51:45.123456+00:00`) and plain ISO 8601.
    public static let folio: JSONDecoder = {
        let d = JSONDecoder()
        d.dateDecodingStrategy = .custom { decoder in
            let s = try decoder.singleValueContainer().decode(String.self)
            if let date = FolioDate.parse(s) { return date }
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "bad date \(s)"))
        }
        return d
    }()
}

public enum FolioDate {
    nonisolated(unsafe) private static let fractional: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()
    nonisolated(unsafe) private static let plain = ISO8601DateFormatter()

    public static func parse(_ raw: String) -> Date? {
        var s = raw.replacingOccurrences(of: " ", with: "T")
        // Keep at most milliseconds: the formatter doesn't take microseconds.
        if let dot = s.firstIndex(of: ".") {
            let rest = s[s.index(after: dot)...]
            let digits = rest.prefix { $0.isNumber }
            let zone = rest.dropFirst(digits.count)
            s = String(s[..<dot]) + "." + String(digits.prefix(3)).padding(toLength: 3, withPad: "0", startingAt: 0) + zone
        }
        if s.hasSuffix("+00") { s += ":00" }
        return fractional.date(from: s) ?? plain.date(from: s)
    }
}

/// Which of an artifact's files a preview page is showing: its URL under the render base
/// (`…/r/<slug>/<version>/<key>/`), decoded. Nil for the base itself (the entry file) or a page
/// outside it.
public enum RenderPath {
    public static func file(of url: URL, base: URL) -> String? {
        let b = base.absoluteString, u = url.absoluteString
        guard u.hasPrefix(b) else { return nil }
        var rest = String(u.dropFirst(b.count))
        if let cut = rest.firstIndex(where: { $0 == "?" || $0 == "#" }) { rest = String(rest[..<cut]) }
        rest = rest.removingPercentEncoding ?? rest
        return rest.isEmpty ? nil : rest
    }
}
