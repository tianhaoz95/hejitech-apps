import Foundation

/// Sessions on disk: one folder each, `session.json` plus `session.mp4` for a video. In Application
/// Support (not Caches, which iOS may empty before a recording is sent), left out of backups.
struct SessionStore: @unchecked Sendable {
    /// Kept while they can't be sent. Videos the tester made themselves only leave by being sent or deleted.
    static let maxQueuedTraces = 50
    static let maxAutomaticVideos = 20

    let directory: URL

    init(directory: URL? = nil) {
        self.directory = directory ?? FileManager.default
            .urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("FeedbackKit/Sessions", isDirectory: true)
    }

    func folder(_ id: UUID) -> URL { directory.appendingPathComponent(id.uuidString.lowercased(), isDirectory: true) }
    func videoURL(_ id: UUID) -> URL { folder(id).appendingPathComponent("session.mp4") }

    func videoSize(_ id: UUID) -> Int {
        (try? FileManager.default.attributesOfItem(atPath: videoURL(id).path)[.size] as? Int) ?? 0
    }

    func save(_ record: SessionRecord) throws {
        var folder = folder(record.id)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? folder.setResourceValues(values)
        try Self.encoder.encode(record).write(to: folder.appendingPathComponent("session.json"), options: .atomic)
    }

    func delete(_ id: UUID) { try? FileManager.default.removeItem(at: folder(id)) }
    func deleteAll() { try? FileManager.default.removeItem(at: directory) }

    /// Oldest first.
    func all() -> [SessionRecord] {
        let folders = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? []
        return folders
            .compactMap { try? Data(contentsOf: $0.appendingPathComponent("session.json")) }
            .compactMap { try? Self.decoder.decode(SessionRecord.self, from: $0) }
            .sorted { $0.startedAt < $1.startedAt }
    }

    /// At launch: a trace the app died in is still worth sending. A video it died in has no usable
    /// file: an automatic one is sent as its trace, one the tester would have reviewed is deleted.
    func recoverAfterLaunch() {
        for var record in all() where record.state == .recording {
            if record.isEmpty || (record.mode == .video && record.isAutomatic != true) {
                delete(record.id)
            } else {
                record.mode = .trace
                try? FileManager.default.removeItem(at: videoURL(record.id))
                record.state = .queued
                record.durationMs = max(record.durationMs, record.events.last?.t ?? 0)
                try? save(record)
            }
        }
        trim()
    }

    /// Drops the oldest unsent sessions, so a phone that's never on Wi-Fi doesn't fill up.
    func trim() {
        let queued = all().filter { $0.state == .queued }
        for record in queued.filter({ $0.mode == .trace }).dropLast(Self.maxQueuedTraces) { delete(record.id) }
        for record in queued.filter({ $0.mode == .video && $0.isAutomatic == true }).dropLast(Self.maxAutomaticVideos) { delete(record.id) }
    }

    static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .millisecondsSince1970
        return encoder
    }()

    static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .millisecondsSince1970
        return decoder
    }()
}
