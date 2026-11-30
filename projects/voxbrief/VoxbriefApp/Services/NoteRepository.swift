import Foundation
import Combine

@MainActor
public final class NoteRepository: ObservableObject {
    public static let shared = NoteRepository()

    @Published public private(set) var notes: [VoiceNote] = []

    /// Fired after any local note creation or mutation (used by `AutoExportService` and
    /// `CloudSyncService`). Not invoked by `applyRemoteNote` so remote sync never loops.
    public var onNoteSaved: ((VoiceNote) -> Void)?
    /// Fired after a local note deletion. Not invoked by `removeRemoteNote`.
    public var onNoteDeleted: ((UUID) -> Void)?
    /// Optional auto-export hook fired for both local and remote note updates/deletions.
    public var autoExportService: AutoExportService?

    private let storageURL: URL
    private let audioFileManager: AudioFileManager
    private let persistenceWriter = NotePersistenceWriter()
    private var persistenceGeneration: UInt64 = 0
    
    public init(audioFileManager: AudioFileManager = .shared, customStorageURL: URL? = nil) {
        self.audioFileManager = audioFileManager
        if let customURL = customStorageURL {
            self.storageURL = customURL
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            if !FileManager.default.fileExists(atPath: appSupport.path) {
                try? FileManager.default.createDirectory(at: appSupport, withIntermediateDirectories: true)
            }
            self.storageURL = appSupport.appendingPathComponent("notes_store.json")
        }
        
        let hadStoreFile = loadNotes()
        
        if !hadStoreFile && notes.isEmpty {
            seedSampleNotesIfEmpty()
        }
    }
    
    // MARK: - CRUD Operations
    
    public func save(_ note: VoiceNote) {
        var stamped = note
        stamped.modifiedAt = Date()
        if let index = notes.firstIndex(where: { $0.id == stamped.id }) {
            notes[index] = stamped
        } else {
            notes.insert(stamped, at: 0)
        }
        persistNotes()
        notifyLocalSave(stamped)
    }

    /// Applies a note fetched from iCloud without re-stamping `modifiedAt` or triggering
    /// `onNoteSaved` (which would echo it back to iCloud).
    public func applyRemoteNote(_ note: VoiceNote) {
        if let index = notes.firstIndex(where: { $0.id == note.id }) {
            notes[index] = note
        } else {
            notes.append(note)
            notes.sort(by: { $0.createdAt > $1.createdAt })
        }
        persistNotes()
        autoExportService?.syncNote(note)
    }

    /// Deletes audio files belonging to `removed` that are not still referenced by any other
    /// remaining note (for example, after `duplicate(id:)`).
    private func deleteUnreferencedAudioFiles(for removed: VoiceNote) {
        var stillReferenced = Set<String>()
        for other in notes where other.id != removed.id {
            if let file = other.audioFileName, !file.isEmpty {
                stillReferenced.insert(file)
            }
            for segment in other.segments where !segment.audioFileName.isEmpty {
                stillReferenced.insert(segment.audioFileName)
            }
        }
        var candidates = Set(removed.segments.map(\.audioFileName))
        if let audioFileName = removed.audioFileName {
            candidates.insert(audioFileName)
        }
        for fileName in candidates where !fileName.isEmpty && !stillReferenced.contains(fileName) {
            audioFileManager.deleteAudioFile(fileName: fileName)
        }
    }

    /// Applies a remote iCloud deletion without echoing back to `onNoteDeleted`.
    public func removeRemoteNote(id: UUID) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        let note = notes[index]
        notes.remove(at: index)
        deleteUnreferencedAudioFiles(for: note)
        persistNotes()
        autoExportService?.removeExportedFile(forNoteId: id)
    }

    private func notifyLocalSave(_ note: VoiceNote) {
        onNoteSaved?(note)
        autoExportService?.syncNote(note)
    }

    private func mutateNote(at index: Int, _ transform: (inout VoiceNote) -> Void) {
        transform(&notes[index])
        notes[index].modifiedAt = Date()
        let updated = notes[index]
        persistNotes()
        notifyLocalSave(updated)
    }
    
    public func updateStatus(for noteId: UUID, status: NoteProcessingStatus, errorMessage: String? = nil) {
        guard let index = notes.firstIndex(where: { $0.id == noteId }) else { return }
        notes[index].status = status
        if let errorMessage = errorMessage {
            notes[index].errorMessage = errorMessage
        }
        notes[index].modifiedAt = Date()
        persistNotes()
    }
    
    public func delete(id: UUID) {
        if let index = notes.firstIndex(where: { $0.id == id }) {
            let note = notes[index]
            notes.remove(at: index)
            deleteUnreferencedAudioFiles(for: note)
            persistNotes()
            onNoteDeleted?(id)
            autoExportService?.removeExportedFile(forNoteId: id)
        }
    }

    /// Removes a note's record without touching its audio files on disk -- used when merging one
    /// note's recording(s) into another (`NoteProcessingPipeline.mergeNote`), where the target
    /// note's `segments` now reference those same files.
    public func removeRecordOnly(id: UUID) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        notes.remove(at: index)
        persistNotes()
        onNoteDeleted?(id)
        autoExportService?.removeExportedFile(forNoteId: id)
    }
    
    public func toggleFavorite(id: UUID) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.isFavorite.toggle() }
    }

    public func togglePinned(id: UUID) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.isPinned.toggle() }
    }

    public func toggleArchived(id: UUID) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.isArchived.toggle() }
    }

    public func setColorTag(id: UUID, colorTag: String?) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.colorTag = colorTag }
    }

    public func toggleLocked(id: UUID) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.isLocked.toggle() }
    }

    public func updateTitle(id: UUID, title: String) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        mutateNote(at: index) { $0.title = trimmed.isEmpty ? "Untitled Note" : trimmed }
    }

    public func updateCleanedNote(id: UUID, cleanedNote: String) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.cleanedNote = cleanedNote }
    }

    public func addTag(id: UUID, tag: String) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        let cleanTag = tag.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanTag.isEmpty else { return }
        let formattedTag = cleanTag.hasPrefix("#") ? cleanTag : "#\(cleanTag)"
        if !notes[index].tags.contains(formattedTag) {
            mutateNote(at: index) { $0.tags.append(formattedTag) }
        }
    }

    public func removeTag(id: UUID, tag: String) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { $0.tags.removeAll(where: { $0 == tag }) }
    }

    @discardableResult
    public func duplicate(id: UUID) -> VoiceNote? {
        guard let original = note(withId: id) else { return nil }
        var copy = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: original.duration,
            audioFileName: original.audioFileName,
            segments: original.segments,
            title: "\(original.title) (Copy)",
            summary: original.summary,
            rawTranscript: original.rawTranscript,
            cleanedNote: original.cleanedNote,
            requirements: original.requirements,
            conditions: original.conditions,
            actionItems: original.actionItems,
            completedActionItems: original.completedActionItems,
            tags: original.tags,
            status: original.status,
            source: original.source,
            isFavorite: false,
            isPinned: false,
            isArchived: false,
            colorTag: original.colorTag,
            isLocked: false,
            errorMessage: original.errorMessage,
            cleanupEngine: original.cleanupEngine,
            lightCleanedNote: original.lightCleanedNote,
            lightCleanupEngine: original.lightCleanupEngine,
            templateSections: original.templateSections,
            templateId: original.templateId,
            templateName: original.templateName,
            transcriptSegments: original.transcriptSegments
        )
        copy.actionItemPriorities = original.actionItemPriorities
        copy.templateChoice = original.templateChoice
        copy.longMemoParts = original.longMemoParts
        copy.processingTimings = original.processingTimings
        copy.speakerCount = original.speakerCount
        copy.speakerTurns = original.speakerTurns
        copy.speakerNames = original.speakerNames
        copy.topics = original.topics
        save(copy)
        return copy
    }

    public func bulkDelete(ids: Set<UUID>) {
        for id in ids {
            delete(id: id)
        }
    }

    public func bulkArchive(ids: Set<UUID>, archive: Bool = true) {
        var modifiedNotes: [VoiceNote] = []
        let now = Date()
        for id in ids {
            if let index = notes.firstIndex(where: { $0.id == id }) {
                notes[index].isArchived = archive
                notes[index].modifiedAt = now
                modifiedNotes.append(notes[index])
            }
        }
        if !modifiedNotes.isEmpty {
            persistNotes()
            for note in modifiedNotes { notifyLocalSave(note) }
        }
    }

    public func bulkSetFavorite(ids: Set<UUID>, isFavorite: Bool) {
        var modifiedNotes: [VoiceNote] = []
        let now = Date()
        for id in ids {
            if let index = notes.firstIndex(where: { $0.id == id }) {
                notes[index].isFavorite = isFavorite
                notes[index].modifiedAt = now
                modifiedNotes.append(notes[index])
            }
        }
        if !modifiedNotes.isEmpty {
            persistNotes()
            for note in modifiedNotes { notifyLocalSave(note) }
        }
    }

    public func bulkSetPinned(ids: Set<UUID>, isPinned: Bool) {
        var modifiedNotes: [VoiceNote] = []
        let now = Date()
        for id in ids {
            if let index = notes.firstIndex(where: { $0.id == id }) {
                notes[index].isPinned = isPinned
                notes[index].modifiedAt = now
                modifiedNotes.append(notes[index])
            }
        }
        if !modifiedNotes.isEmpty {
            persistNotes()
            for note in modifiedNotes { notifyLocalSave(note) }
        }
    }

    public func bulkAddTag(ids: Set<UUID>, tag: String) {
        let cleanTag = tag.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanTag.isEmpty else { return }
        let formattedTag = cleanTag.hasPrefix("#") ? cleanTag : "#\(cleanTag)"
        var modifiedNotes: [VoiceNote] = []
        let now = Date()
        for id in ids {
            if let index = notes.firstIndex(where: { $0.id == id }) {
                if !notes[index].tags.contains(formattedTag) {
                    notes[index].tags.append(formattedTag)
                    notes[index].modifiedAt = now
                    modifiedNotes.append(notes[index])
                }
            }
        }
        if !modifiedNotes.isEmpty {
            persistNotes()
            for note in modifiedNotes { notifyLocalSave(note) }
        }
    }

    /// Replaces a Markdown checklist line matching `item` exactly (by full line, not substring
    /// prefix) so toggling `"Ship"` does not corrupt `"- [ ] Ship v2"`.
    public nonisolated static func replaceChecklistLine(in markdown: String, item: String, checked: Bool) -> String {
        let fromPrefix = checked ? "- [ ] " : "- [x] "
        let toPrefix = checked ? "- [x] " : "- [ ] "
        let lines = markdown.components(separatedBy: "\n")
        let updated = lines.map { line -> String in
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if trimmed == "\(fromPrefix)\(item)" {
                let leading = String(line.prefix(while: { $0 == " " || $0 == "\t" }))
                return "\(leading)\(toPrefix)\(item)"
            }
            return line
        }
        return updated.joined(separator: "\n")
    }

    /// Ticks an action item off (or back on), keeping the note's Markdown checklist in step --
    /// the same change `NoteDetailViewModel.toggleActionItem` makes, for callers outside a note
    /// (the Daily Brief).
    public func toggleActionItem(id: UUID, item: String) {
        guard var note = note(withId: id) else { return }
        if let index = note.completedActionItems.firstIndex(of: item) {
            note.completedActionItems.remove(at: index)
            note.cleanedNote = Self.replaceChecklistLine(in: note.cleanedNote, item: item, checked: false)
        } else {
            note.completedActionItems.append(item)
            note.cleanedNote = Self.replaceChecklistLine(in: note.cleanedNote, item: item, checked: true)
        }
        save(note)
    }

    public func setActionItemPriority(id: UUID, actionItem: String, priority: String?) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        mutateNote(at: index) { note in
            if let priority = priority {
                note.actionItemPriorities[actionItem] = priority
            } else {
                note.actionItemPriorities.removeValue(forKey: actionItem)
            }
        }
    }

    public func appendContent(id: UUID, text: String, title: String? = nil) {
        guard let index = notes.firstIndex(where: { $0.id == id }) else { return }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }

        let dateStr = DateFormatter.localizedString(from: Date(), dateStyle: .short, timeStyle: .short)
        let header = title.flatMap { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? $0 : nil } ?? "Addendum (\(dateStr))"
        let addition = "\n\n### 📝 \(header)\n\(trimmed)"

        mutateNote(at: index) { $0.cleanedNote += addition }
    }

    /// Cleans up orphaned audio files on disk not referenced by any note or segment.
    @discardableResult
    public func cleanupOrphanedAudioFiles() -> Int {
        var referenced = Set<String>()
        for note in notes {
            if let file = note.audioFileName, !file.isEmpty {
                referenced.insert(file)
            }
            for segment in note.segments where !segment.audioFileName.isEmpty {
                referenced.insert(segment.audioFileName)
            }
        }
        return audioFileManager.cleanupOrphanedFiles(referencedFileNames: referenced)
    }

    public func restoreAllNotes(importedNotes: [VoiceNote]) {
        // Merge without losing notes, deduping by id
        var restored: [VoiceNote] = []
        for imported in importedNotes {
            if let index = notes.firstIndex(where: { $0.id == imported.id }) {
                notes[index] = imported
            } else {
                notes.append(imported)
            }
            restored.append(imported)
        }
        notes.sort(by: { $0.createdAt > $1.createdAt })
        persistNotes()
        for note in restored {
            notifyLocalSave(note)
        }
    }

    // MARK: - Library Analytics & Metrics

    public var totalAudioDuration: TimeInterval {
        notes.reduce(0) { $0 + $1.duration }
    }

    public var totalWordCount: Int {
        notes.reduce(0) { $0 + $1.wordCount }
    }

    public var totalActionItemsStats: (completed: Int, total: Int) {
        var completed = 0
        var total = 0
        for note in notes {
            total += note.actionItems.count
            completed += note.completedActionItems.filter { note.actionItems.contains($0) }.count
        }
        return (completed, total)
    }

    public func note(withId id: UUID) -> VoiceNote? {
        return notes.first(where: { $0.id == id })
    }

    // MARK: - Persistence

    @discardableResult
    private func loadNotes() -> Bool {
        guard FileManager.default.fileExists(atPath: storageURL.path) else { return false }
        let start = ContinuousClock.now
        defer { print("[NoteRepository] Loaded \(notes.count) notes in \(ContinuousClock.now - start)") }
        do {
            let data = try Data(contentsOf: storageURL)
            let decoder = JSONDecoder()
            decoder.dateDecodingStrategy = .iso8601
            let loaded = try decoder.decode([VoiceNote].self, from: data)
            self.notes = loaded.sorted(by: { $0.createdAt > $1.createdAt })
        } catch {
            print("[NoteRepository] Failed to load notes: \(error)")
            // Quarantine the unreadable file so it is never silently overwritten.
            let backupURL = storageURL.deletingLastPathComponent()
                .appendingPathComponent("notes_store.corrupt-\(Int(Date().timeIntervalSince1970)).json")
            try? FileManager.default.copyItem(at: storageURL, to: backupURL)
            // Attempt per-element recovery so one bad entry does not drop the rest of the library.
            if let data = try? Data(contentsOf: storageURL) {
                let decoder = JSONDecoder()
                decoder.dateDecodingStrategy = .iso8601
                if let wrappers = try? decoder.decode([LossyVoiceNote].self, from: data) {
                    let recovered = wrappers.compactMap(\.value)
                    if !recovered.isEmpty {
                        self.notes = recovered.sorted(by: { $0.createdAt > $1.createdAt })
                        print("[NoteRepository] Recovered \(recovered.count) notes after partial decode failure")
                    }
                }
            }
        }
        return true
    }

    private func persistNotes() {
        persistenceGeneration &+= 1
        let generation = persistenceGeneration
        let snapshot = notes
        Task { await persistenceWriter.schedule(snapshot, generation: generation, to: storageURL) }
    }

    /// Waits for any in-flight/coalesced background write to finish. Not needed by normal app
    /// code (the in-memory `notes`/`@Published` state is always current synchronously) -- exposed
    /// for tests that need on-disk content to be deterministic rather than polled/slept for.
    public func waitForPendingPersistence() async {
        let target = persistenceGeneration
        await persistenceWriter.waitUntil(generation: target)
    }
    
    // MARK: - Sample Data
    
    private func seedSampleNotesIfEmpty() {
        let sample1 = VoiceNote(
            id: UUID(),
            createdAt: Date().addingTimeInterval(-3600 * 3),
            duration: 42.0,
            audioFileName: nil,
            title: "Voice Note Architecture & Live Activity",
            summary: "Capture voice ideas instantly from Apple Watch complications and Live Activity, then sync to iOS for ASR and on-device LLM cleanup.",
            rawTranscript: "um so basically we need to build an apple watch app with live activity and complication. first the user taps to record audio. second audio is saved locally. then background fetch syncs it to iphone. requirement is to run speech recognition stage one and then stage two on-device llm to format requirements as bullets and conditions as numbered list. make sure to handle offline mode.",
            cleanedNote: """
            # Voice Note Architecture & Live Activity
            
            > Capture voice ideas instantly from Apple Watch complications and Live Activity, then sync to iOS for ASR and on-device LLM cleanup.
            
            ### 🎯 Requirements
            - Build an Apple Watch app with Live Activity and Watch complication support
            - Stage 1: Run on-device ASR speech recognition to transcribe voice memos
            - Stage 2: Run on-device LLM cleanup to format requirements into bullet points and enumerated conditions into numbered formatting
            - Handle offline mode gracefully with persistent local caching
            
            ### 🔢 Sequential Conditions & Workflow
            1. User initiates one-tap recording via Watch complication or Smart Stack Live Activity
            2. Audio file is captured and stored locally on watchOS without blocking transcription
            3. When background activity runs or periodic sync occurs, audio is transferred to iOS companion app
            4. iOS companion app processes Stage 1 (ASR) followed by Stage 2 (LLM Copywriting)
            
            ### ✅ Action Items
            - [ ] Test WatchConnectivity file transfer during background wakeups
            - [ ] Verify on-device Whisper transcription accuracy
            - [ ] Implement smart prompt templates for notes
            """,
            requirements: [
                "Build an Apple Watch app with Live Activity and Watch complication support",
                "Stage 1: Run on-device ASR speech recognition to transcribe voice memos",
                "Stage 2: Run on-device LLM cleanup to format requirements into bullet points and enumerated conditions into numbered formatting",
                "Handle offline mode gracefully with persistent local caching"
            ],
            conditions: [
                "User initiates one-tap recording via Watch complication or Smart Stack Live Activity",
                "Audio file is captured and stored locally on watchOS without blocking transcription",
                "When background activity runs or periodic sync occurs, audio is transferred to iOS companion app",
                "iOS companion app processes Stage 1 (ASR) followed by Stage 2 (LLM Copywriting)"
            ],
            actionItems: [
                "Test WatchConnectivity file transfer during background wakeups",
                "Verify on-device Whisper transcription accuracy",
                "Implement smart prompt templates for notes"
            ],
            tags: ["#watchOS", "#iOS", "#architecture", "#LLM"],
            status: .ready,
            source: .watchComplication,
            isFavorite: true
        )
        
        let sample2 = VoiceNote(
            id: UUID(),
            createdAt: Date().addingTimeInterval(-86400),
            duration: 28.5,
            audioFileName: nil,
            title: "Sprint Planning & Release Checklist",
            summary: "Sprint roadmap items including push notifications and audio waveform visualizations.",
            rawTranscript: "okay for sprint planning we need to test audio waveform rendering. also requirement is push notifications for when sync finishes. condition 1 if watch battery is under twenty percent delay sync. condition 2 if wifi is connected sync immediately. remember to review unit tests with team.",
            cleanedNote: """
            # Sprint Planning & Release Checklist
            
            > Sprint roadmap items including push notifications and audio waveform visualizations.
            
            ### 🎯 Requirements
            - Test audio waveform rendering across varied memo lengths
            - Send completion notification when background sync finishes processing
            
            ### 🔢 Conditions & Execution Logic
            1. If Watch battery is under 20%, delay heavy background sync
            2. If Wi-Fi is connected, trigger immediate high-speed sync
            
            ### ✅ Action Items
            - [ ] Review unit test coverage with the engineering team
            - [ ] Validate battery consumption metrics during audio recording
            """,
            requirements: [
                "Test audio waveform rendering across varied memo lengths",
                "Send completion notification when background sync finishes processing"
            ],
            conditions: [
                "If Watch battery is under 20%, delay heavy background sync",
                "If Wi-Fi is connected, trigger immediate high-speed sync"
            ],
            actionItems: [
                "Review unit test coverage with the engineering team",
                "Validate battery consumption metrics during audio recording"
            ],
            tags: ["#planning", "#sprint", "#release"],
            status: .ready,
            source: .watchLiveActivity,
            isFavorite: false
        )

        let sample3 = VoiceNote(
            id: UUID(),
            createdAt: Date().addingTimeInterval(-86400 * 2),
            duration: 54.2,
            audioFileName: nil,
            title: "On-Device AI Engine & Privacy Architecture",
            summary: "Zero cloud transmission architecture running local speech recognition and an on-device language model.",
            rawTranscript: "hey team so for the AI engine we need complete privacy. requirement one is speech recognition must run locally with whisperkit and coreml so no audio ever leaves the device. requirement two is stage two structured copywriting runs on-device using the local language model. condition 1 if the device supports metal gpu acceleration execute directly on neural engine. condition 2 if user configures a local ollama endpoint route there instead. make sure to encrypt local storage with aes 256.",
            cleanedNote: """
            # On-Device AI Engine & Privacy Architecture

            > Zero cloud transmission architecture running local speech recognition and an on-device language model.

            ### 🎯 Requirements
            - Run speech recognition locally via WhisperKit CoreML (no audio leaves device)
            - Execute Stage 2 copywriting using the on-device language model with GPU acceleration
            - Encrypt local audio recordings and notes database on disk with AES-256
            - Zero cloud accounts, telemetry, or external API requirements

            ### 🔢 Execution Logic & Fallback Chain
            1. If device supports Metal GPU, execute the on-device language model
            2. If user explicitly opts into local LLM endpoint in Settings, route to private Ollama host
            3. If on-device inference is unavailable, fall back to deterministic transformer

            ### ✅ Action Items
            - [ ] Benchmark CoreML neural engine inference latency on A17/A18 Pro
            - [ ] Validate model memory allocation and cache purge on backgrounding
            - [ ] Confirm zero network requests during full note processing
            """,
            requirements: [
                "Run speech recognition locally via WhisperKit CoreML (no audio leaves device)",
                "Execute Stage 2 copywriting using the on-device language model with GPU acceleration",
                "Encrypt local audio recordings and notes database on disk with AES-256",
                "Zero cloud accounts, telemetry, or external API requirements"
            ],
            conditions: [
                "If device supports Metal GPU, execute the on-device language model",
                "If user explicitly opts into local LLM endpoint in Settings, route to private Ollama host",
                "If on-device inference is unavailable, fall back to deterministic transformer"
            ],
            actionItems: [
                "Benchmark CoreML neural engine inference latency on A17/A18 Pro",
                "Validate model memory allocation and cache purge on backgrounding",
                "Confirm zero network requests during full note processing"
            ],
            tags: ["#AI", "#privacy", "#CoreML", "#architecture"],
            status: .ready,
            source: .phoneApp,
            isFavorite: true,
            cleanupEngine: CleanupEngineLabel.onDeviceLLM(model: OnDeviceLLMService.smallModelDisplayName)
        )

        let sample4 = VoiceNote(
            id: UUID(),
            createdAt: Date().addingTimeInterval(-86400 * 3),
            duration: 19.8,
            audioFileName: nil,
            title: "Apple Watch Complications & Offline Sync",
            summary: "Instant 1-tap recording from watch face complications with background queue sync.",
            rawTranscript: "make sure the watch app supports all watch face complication families circular corner rectangular and inline. condition 1 tapping complication starts capture immediately without launching full app UI. condition 2 background fetch sweeps un-synced memos every fifteen minutes.",
            cleanedNote: """
            # Apple Watch Complications & Offline Sync

            > Instant 1-tap recording from watch face complications with background queue sync.

            ### 🎯 Requirements
            - Support all WidgetKit complication families: circular, corner, rectangular, inline
            - Maintain offline queue on Apple Watch with zero phone dependency
            - Background sync transfers AAC memos automatically when iPhone is nearby

            ### 🔢 Workflow Conditions
            1. Tapping complication immediately starts audio capture without UI delay
            2. Background fetch sweeps un-synced memos every 15-30 minutes

            ### ✅ Action Items
            - [ ] Test complications across 42mm, 46mm, and 49mm Ultra displays
            - [ ] Verify Smart Stack Live Activity timer accuracy
            """,
            requirements: [
                "Support all WidgetKit complication families: circular, corner, rectangular, inline",
                "Maintain offline queue on Apple Watch with zero phone dependency",
                "Background sync transfers AAC memos automatically when iPhone is nearby"
            ],
            conditions: [
                "Tapping complication immediately starts audio capture without UI delay",
                "Background fetch sweeps un-synced memos every 15-30 minutes"
            ],
            actionItems: [
                "Test complications across 42mm, 46mm, and 49mm Ultra displays",
                "Verify Smart Stack Live Activity timer accuracy"
            ],
            tags: ["#watchOS", "#widgets", "#design"],
            status: .ready,
            source: .watchComplication,
            isFavorite: false,
            cleanupEngine: CleanupEngineLabel.onDeviceLLM(model: OnDeviceLLMService.smallModelDisplayName)
        )
        
        self.notes = [sample1, sample2, sample3, sample4]
        persistNotes()
    }
}

private struct LossyVoiceNote: Decodable {
    let value: VoiceNote?
    init(from decoder: Decoder) throws {
        self.value = try? VoiceNote(from: decoder)
    }
}

/// Serializes `NoteRepository`'s disk writes onto their own actor (so the JSON encode + atomic
/// write never run on the main thread) and coalesces bursts of rapid saves into a single write of
/// whichever snapshot has the highest monotonic generation -- out-of-order tasks from `@MainActor`
/// can never overwrite a newer snapshot with an older one.
private actor NotePersistenceWriter {
    private var pendingSnapshot: [VoiceNote]?
    private var latestScheduledGeneration: UInt64 = 0
    private var lastWrittenGeneration: UInt64 = 0
    private var drainTask: Task<Void, Never>?
    private var waiters: [(UInt64, CheckedContinuation<Void, Never>)] = []

    func schedule(_ snapshot: [VoiceNote], generation: UInt64, to url: URL) {
        guard generation >= latestScheduledGeneration else { return }
        latestScheduledGeneration = generation
        pendingSnapshot = snapshot
        guard drainTask == nil else { return }
        drainTask = Task { await self.drain(to: url) }
    }

    /// Exposed only for `NoteRepository.waitForPendingPersistence()` (tests, mainly).
    func waitUntil(generation: UInt64) async {
        if lastWrittenGeneration >= generation { return }
        await withCheckedContinuation { continuation in
            if lastWrittenGeneration >= generation {
                continuation.resume()
            } else {
                waiters.append((generation, continuation))
            }
        }
    }

    private func drain(to url: URL) async {
        while let snapshot = pendingSnapshot {
            let gen = latestScheduledGeneration
            pendingSnapshot = nil
            Self.write(snapshot, to: url)
            lastWrittenGeneration = max(lastWrittenGeneration, gen)
            resumeSatisfiedWaiters()
        }
        drainTask = nil
    }

    private func resumeSatisfiedWaiters() {
        var remaining: [(UInt64, CheckedContinuation<Void, Never>)] = []
        for waiter in waiters {
            if lastWrittenGeneration >= waiter.0 {
                waiter.1.resume()
            } else {
                remaining.append(waiter)
            }
        }
        waiters = remaining
    }

    private static func write(_ notes: [VoiceNote], to url: URL) {
        do {
            // Compact: the store is read by the app only (backups have their own export), and
            // pretty-printing a library of long transcripts made every save and every launch
            // slower for indentation nobody reads. Older pretty-printed stores still decode.
            let encoder = JSONEncoder()
            encoder.dateEncodingStrategy = .iso8601
            let data = try encoder.encode(notes)
            try data.write(to: url, options: .atomic)
        } catch {
            print("[NoteRepository] Failed to persist notes: \(error)")
        }
    }
}
