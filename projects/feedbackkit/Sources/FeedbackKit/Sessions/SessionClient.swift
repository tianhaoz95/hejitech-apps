import Foundation

enum SessionClientError: Error, Equatable {
    /// The code is wrong or the tester was removed: stop recording.
    case notInvited
    case offline
    /// The server refused this session for good; retrying can't help.
    case rejected(Int)
    case unavailable
}

/// Talks to the `test-sessions` endpoint, next to the configured ingestion endpoint.
struct SessionClient: Sendable {
    let endpoint: URL
    let projectKey: String
    let code: String
    var session: URLSession = .shared

    init(configuration: FeedbackKitConfiguration, code: String, session: URLSession = .shared) {
        endpoint = configuration.endpointURL.deletingLastPathComponent().appendingPathComponent("test-sessions")
        projectKey = configuration.projectKey
        self.code = code
        self.session = session
    }

    struct Response: Decodable {
        struct Tester: Decodable { var name: String }
        var tester: Tester?
        var videoUploadURL: URL?

        enum CodingKeys: String, CodingKey {
            case tester
            case videoUploadURL = "video_upload_url"
        }
    }

    private struct Body: Encodable {
        var action: String
        var projectKey: String
        var code: String
        var record: SessionRecord?
        var videoBytes: Int?

        enum CodingKeys: String, CodingKey {
            case action, code, id, mode, environment, events, note
            case projectKey = "project_key"
            case startedAt = "started_at"
            case durationMs = "duration_ms"
            case videoBytes = "video_bytes"
        }

        func encode(to encoder: Encoder) throws {
            var c = encoder.container(keyedBy: CodingKeys.self)
            try c.encode(action, forKey: .action)
            try c.encode(projectKey, forKey: .projectKey)
            try c.encode(code, forKey: .code)
            guard let record else { return }
            try c.encode(record.id.uuidString.lowercased(), forKey: .id)
            guard action == "upload" else { return }
            try c.encode(record.mode, forKey: .mode)
            let formatter = ISO8601DateFormatter()
            formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            try c.encode(formatter.string(from: record.startedAt), forKey: .startedAt)
            try c.encode(record.durationMs, forKey: .durationMs)
            try c.encode(record.environment, forKey: .environment)
            try c.encode(record.events, forKey: .events)
            try c.encodeIfPresent(record.note, forKey: .note)
            try c.encodeIfPresent(videoBytes, forKey: .videoBytes)
        }
    }

    /// The tester's name, if the code is good.
    func join() async throws -> String {
        try await post(Body(action: "join", projectKey: projectKey, code: code)).tester?.name ?? ""
    }

    /// Sends the trace, then the video file if there is one.
    func upload(_ record: SessionRecord, video: URL?, videoBytes: Int) async throws {
        let hasVideo = video != nil && videoBytes > 0
        let response = try await post(Body(
            action: "upload", projectKey: projectKey, code: code, record: record, videoBytes: hasVideo ? videoBytes : nil
        ))
        // No URL: the server has the video already, or has no room for it.
        guard hasVideo, let video, let url = response.videoUploadURL else { return }
        var request = URLRequest(url: url)
        request.httpMethod = "PUT"
        request.timeoutInterval = 300
        request.setValue("video/mp4", forHTTPHeaderField: "Content-Type")
        // Frequent and nobody asked for each one: not on the tester's mobile data.
        if record.isAutomatic == true {
            request.allowsExpensiveNetworkAccess = false
            request.allowsConstrainedNetworkAccess = false
        }
        let answer: URLResponse
        do {
            (_, answer) = try await session.upload(for: request, fromFile: video)
        } catch let error as URLError where error.networkUnavailableReason != nil {
            throw SessionClientError.unavailable   // kept for Wi-Fi; other sessions can still go
        } catch {
            throw SessionClientError.offline
        }
        try Self.check(answer)
        _ = try await post(Body(action: "uploaded", projectKey: projectKey, code: code, record: record))
    }

    private func post(_ body: Body) async throws -> Response {
        var request = URLRequest(url: endpoint)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(body)
        let (data, answer) = try await transfer { [request] in try await session.data(for: request) }
        // Only the endpoint's own refusal means "not invited": a proxy's 403 must not end a tester's access.
        if (answer as? HTTPURLResponse)?.statusCode == 403 {
            let refusal = try? JSONDecoder().decode([String: String].self, from: data)
            throw refusal?["error"] == "invalid_code" ? SessionClientError.notInvited : .unavailable
        }
        try Self.check(answer)
        do {
            return try JSONDecoder().decode(Response.self, from: data)
        } catch {
            throw SessionClientError.unavailable
        }
    }

    private func transfer(_ work: () async throws -> (Data, URLResponse)) async throws -> (Data, URLResponse) {
        do { return try await work() } catch { throw SessionClientError.offline }
    }

    private static func check(_ response: URLResponse) throws {
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if (200..<300).contains(status) { return }
        if [400, 413].contains(status) { throw SessionClientError.rejected(status) }
        throw SessionClientError.unavailable
    }
}
