import XCTest
import CloudKit
@testable import Voxbrief

@MainActor
final class StabilityRobustnessTests: XCTestCase {

    func testCorruptNotesStoreIsQuarantinedAndNotOverwrittenWithSamples() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("voxbrief-corrupt-test-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let storeURL = tempDir.appendingPathComponent("notes_store.json")
        try Data("{ invalid json".utf8).write(to: storeURL)

        let audioManager = AudioFileManager(baseDirectoryOverride: tempDir)
        let repo = NoteRepository(audioFileManager: audioManager, customStorageURL: storeURL)

        // Must NOT overwrite the existing corrupt file with sample notes.
        XCTAssertTrue(repo.notes.isEmpty)
        let files = try FileManager.default.contentsOfDirectory(atPath: tempDir.path)
        XCTAssertTrue(files.contains { $0.hasPrefix("notes_store.corrupt-") }, "Corrupt store should be quarantined")
    }

    func testUnknownNoteProcessingStatusDecodesGracefully() throws {
        let json = "\"future_pipeline_stage\"".data(using: .utf8)!
        let decoded = try JSONDecoder().decode(NoteProcessingStatus.self, from: json)
        XCTAssertEqual(decoded, .ready)
    }

    func testAudioFileManagerBlocksPathTraversal() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("voxbrief-traversal-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let sentinel = tempDir.appendingPathComponent("sentinel.txt")
        try Data("keep".utf8).write(to: sentinel)

        let audioDirBase = tempDir.appendingPathComponent("nested", isDirectory: true)
        let manager = AudioFileManager(baseDirectoryOverride: audioDirBase)
        manager.deleteAudioFile(fileName: "../../sentinel.txt")

        XCTAssertTrue(FileManager.default.fileExists(atPath: sentinel.path), "Path traversal must not delete files outside audio dir")
        XCTAssertFalse(manager.fileExists(fileName: "../../sentinel.txt"))
    }

    func testDuplicateNoteDeletionPreservesSharedAudio() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("voxbrief-dup-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let audioManager = AudioFileManager(baseDirectoryOverride: tempDir)
        let storeURL = tempDir.appendingPathComponent("notes_store.json")
        let repo = NoteRepository(audioFileManager: audioManager, customStorageURL: storeURL)

        let noteId = UUID()
        let audioURL = audioManager.newAudioFileURL(for: noteId)
        try Data("audio".utf8).write(to: audioURL)
        let fileName = audioURL.lastPathComponent

        let original = VoiceNote(
            id: noteId,
            createdAt: Date(),
            duration: 10,
            audioFileName: fileName,
            title: "Original",
            status: .ready,
            source: .phoneApp
        )
        repo.save(original)
        let copy = try XCTUnwrap(repo.duplicate(id: noteId))

        repo.delete(id: copy.id)
        XCTAssertTrue(audioManager.fileExists(fileName: fileName), "Deleting duplicate must preserve audio still referenced by original")

        repo.delete(id: original.id)
        XCTAssertFalse(audioManager.fileExists(fileName: fileName), "Deleting last referencing note should remove audio")
    }

    func testReplaceChecklistLineDoesNotCorruptPrefixItems() {
        let markdown = """
        ### Action Items
        - [ ] Ship
        - [ ] Ship v2 release notes
        """
        let checked = NoteRepository.replaceChecklistLine(in: markdown, item: "Ship", checked: true)
        XCTAssertTrue(checked.contains("- [x] Ship\n"))
        XCTAssertTrue(checked.contains("- [ ] Ship v2 release notes"))
    }

    func testCloudSyncCodecPreservesRecordSystemFields() throws {
        let note = VoiceNote(
            id: UUID(),
            createdAt: Date(),
            duration: 5,
            title: "Sync Test",
            status: .ready,
            source: .phoneApp
        )
        let firstRecord = try CloudSyncCodec.makeRecord(for: note)
        let archived = CloudSyncCodec.encodeSystemFields(of: firstRecord)

        let secondRecord = try CloudSyncCodec.makeRecord(for: note, systemFields: archived)
        XCTAssertEqual(secondRecord.recordID, firstRecord.recordID)
        XCTAssertEqual(secondRecord.recordType, firstRecord.recordType)
    }

    func testWatchSyncPayloadUnknownSourceFallsBackInsteadOfDroppingSession() {
        let sessionId = UUID()
        let noteId = UUID()
        let dict: [String: Any] = [
            SyncConstants.keyNoteId: noteId.uuidString,
            SyncConstants.keyCreatedAt: Date().timeIntervalSince1970,
            SyncConstants.keyDuration: 15.0,
            SyncConstants.keySource: "future_watch_source",
            SyncConstants.keyAudioFileName: "\(noteId.uuidString).m4a",
            SyncConstants.keySessionId: sessionId.uuidString,
            SyncConstants.keySegmentIndex: 2
        ]
        let payload = WatchSyncPayload.from(dictionary: dict)
        XCTAssertEqual(payload?.sessionId, sessionId)
        XCTAssertEqual(payload?.segmentIndex, 2)
        XCTAssertEqual(payload?.source, .watchApp)
    }

    func testWatchSyncStepEventuallyAssemblesManifestWithLostPiece() {
        let waiting = WatchSyncService.step(
            hasPieces: true, isComplete: false, hasManifest: true,
            alreadyAssembled: false, noteExists: false, noteHasTranscript: false,
            waited: 100_000
        )
        XCTAssertEqual(waiting, .wait)

        let assembled = WatchSyncService.step(
            hasPieces: true, isComplete: false, hasManifest: true,
            alreadyAssembled: false, noteExists: false, noteHasTranscript: false,
            waited: WatchSyncService.missingPieceWait + 1
        )
        XCTAssertEqual(assembled, .assemble)
    }
}
