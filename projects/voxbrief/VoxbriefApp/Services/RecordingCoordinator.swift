import Foundation
import UIKit

/// Single entry point for starting, finishing, and cancelling an iPhone-direct recording.
/// Both the record sheet's UI actions and the Live Activity's "Stop & Save" deep link route
/// through here so a recording is always finalized (saved + pipelined) exactly one way.
@MainActor
public final class RecordingCoordinator: ObservableObject {
    public static let shared = RecordingCoordinator()

    private let recordingService: AudioRecordingService
    private let repository: NoteRepository
    private let pipeline: NoteProcessingPipeline
    private let liveActivity: LiveActivityManager

    @Published public private(set) var activeNoteId: UUID?

    /// The format picked for the recording in progress (the record sheet's menu), so every way of
    /// finishing it -- the sheet or the Live Activity's Stop & Save -- applies it. Cleared when a
    /// recording begins; `nil` means the Settings default.
    @Published public var templateChoice: TemplateChoice?

    /// Set by `beginRecording(appendingTo:)`; consumed and cleared by `finishRecording()`, which
    /// branches into `NoteProcessingPipeline.appendRecording` instead of creating a standalone note.
    private var appendTargetNoteId: UUID?

    public init(
        recordingService: AudioRecordingService = .shared,
        repository: NoteRepository = .shared,
        pipeline: NoteProcessingPipeline = .shared,
        liveActivity: LiveActivityManager = .shared
    ) {
        self.recordingService = recordingService
        self.repository = repository
        self.pipeline = pipeline
        self.liveActivity = liveActivity
        self.recordingService.onUnexpectedStop = { [weak self] result in
            _ = self?.finalizeRecording(result: result, templateChoice: nil)
        }
    }

    /// `appendingTo`, when set, means the recording being started will be folded into that
    /// existing note (via `appendRecording`) instead of becoming a standalone note once finished.
    public func beginRecording(appendingTo targetNoteId: UUID? = nil) async throws {
        let noteId = UUID()
        try recordingService.startRecording(for: noteId)
        LiveTranscriber.shared.start(vocabulary: PersonalDictionaryStore.shared.entries.map(\.term))
        activeNoteId = noteId
        appendTargetNoteId = targetNoteId
        templateChoice = nil
        liveActivity.start(noteId: noteId, source: "iPhone")
        pipeline.warmUp()
    }

    public func pauseRecording() {
        recordingService.pauseRecording()
        LiveTranscriber.shared.pause()
    }

    public func resumeRecording() {
        recordingService.resumeRecording()
        LiveTranscriber.shared.resume()
    }

    /// Stops the active recording and either kicks off the two-stage pipeline as a new note, or --
    /// if `beginRecording(appendingTo:)` set a target -- appends it onto that existing note instead.
    @discardableResult
    public func finishRecording(templateChoice: TemplateChoice? = nil) -> VoiceNote? {
        guard let result = recordingService.stopRecording() else { return nil }
        return finalizeRecording(result: result, templateChoice: templateChoice)
    }

    @discardableResult
    private func finalizeRecording(
        result: (noteId: UUID, fileURL: URL, duration: TimeInterval),
        templateChoice: TemplateChoice?
    ) -> VoiceNote? {
        let audioFileName = "\(result.noteId.uuidString).\(AudioConstants.fileExtension)"

        liveActivity.updateToProcessing(duration: result.duration)
        activeNoteId = nil

        let noteToProcessId = appendTargetNoteId ?? result.noteId
        // Per-operation background task assertion so back-to-back recordings cannot clobber each
        // other's IDs, and the expiration handler ends the task synchronously before returning.
        var taskId: UIBackgroundTaskIdentifier = .invalid
        let endTask: () -> Void = {
            guard taskId != .invalid else { return }
            let id = taskId
            taskId = .invalid
            UIApplication.shared.endBackgroundTask(id)
        }
        taskId = UIApplication.shared.beginBackgroundTask(withName: "FinishVoiceNoteRecording") { [weak self] in
            if let self, let currentNote = self.repository.note(withId: noteToProcessId), currentNote.status.isProcessing {
                self.repository.updateStatus(for: noteToProcessId, status: .failed, errorMessage: "Processing timed out while backgrounded. Tap Retry to process.")
                self.liveActivity.finish(success: false)
            }
            endTask()
        }

        if let targetNoteId = appendTargetNoteId {
            appendTargetNoteId = nil
            // Appending re-transcribes the new audio in the pipeline; the live text was preview only.
            LiveTranscriber.shared.cancel()
            Task {
                defer { endTask() }
                await pipeline.appendRecording(
                    segmentId: result.noteId,
                    audioFileName: audioFileName,
                    duration: result.duration,
                    source: .phoneApp,
                    toNoteId: targetNoteId
                )
                let finished = repository.note(withId: targetNoteId)
                liveActivity.finish(success: finished?.status == .ready)
            }
            return repository.note(withId: targetNoteId)
        }

        var note = VoiceNote(
            id: result.noteId,
            createdAt: Date(),
            duration: result.duration,
            audioFileName: audioFileName,
            title: "Processing Voice Note...",
            summary: "Transcribing and cleaning up...",
            rawTranscript: "",
            cleanedNote: "",
            requirements: [],
            conditions: [],
            actionItems: [],
            tags: [],
            status: .transcribingASR,
            source: .phoneApp
        )
        note.templateChoice = templateChoice ?? self.templateChoice ?? NoteProcessingPipeline.defaultTemplateChoice
        self.templateChoice = nil
        repository.save(note)
        Task {
            defer { endTask() }
            // The live transcript, when it kept up, replaces Stage 1 for this note.
            let live = await LiveTranscriber.shared.finish()
            await pipeline.process(note: note, liveTranscript: live)
            let finished = repository.note(withId: note.id)
            liveActivity.finish(success: finished?.status == .ready)
        }
        return note
    }

    public func cancelRecording() {
        recordingService.cancelRecording()
        LiveTranscriber.shared.cancel()
        liveActivity.cancel()
        activeNoteId = nil
        appendTargetNoteId = nil
    }

    /// Handles `voxbrief://record?action=stop` from the Live Activity / Dynamic Island link.
    public func handleStopDeepLink() {
        guard recordingService.isRecording else { return }
        finishRecording()
    }
}
