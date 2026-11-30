import Foundation
import AVFoundation
import Combine

@MainActor
public final class AudioRecordingService: NSObject, ObservableObject {
    public static let shared = AudioRecordingService()
    
    @Published public private(set) var isRecording: Bool = false
    @Published public private(set) var isPaused: Bool = false
    @Published public private(set) var recordingDuration: TimeInterval = 0
    @Published public private(set) var audioLevel: Float = 0.0
    
    private var audioRecorder: AVAudioRecorder?
    private var timer: Timer?
    private var currentNoteId: UUID?
    private var currentAudioURL: URL?
    
    private let audioFileManager: AudioFileManager
    private var interruptionObserver: NSObjectProtocol?
    private var routeChangeObserver: NSObjectProtocol?

    /// Invoked when an OS audio interruption, route disconnect, or encode error stops an active
    /// recording so `RecordingCoordinator` can save the audio and clean up Live Activity/LiveTranscriber.
    public var onUnexpectedStop: (((noteId: UUID, fileURL: URL, duration: TimeInterval)) -> Void)?
    
    public init(audioFileManager: AudioFileManager = .shared) {
        self.audioFileManager = audioFileManager
        super.init()
        setupAudioSessionObservers()
    }

    private func setupAudioSessionObservers() {
        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard let self = self,
                  let userInfo = notification.userInfo,
                  let typeValue = userInfo[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: typeValue) else { return }
            
            if type == .began && self.isRecording {
                print("[AudioRecordingService] Audio interruption began, stopping active recording")
                if let result = self.stopRecording() {
                    self.onUnexpectedStop?(result)
                }
            }
        }

        routeChangeObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard let self = self,
                  let userInfo = notification.userInfo,
                  let reasonValue = userInfo[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  let reason = AVAudioSession.RouteChangeReason(rawValue: reasonValue) else { return }

            if reason == .oldDeviceUnavailable && self.isRecording {
                print("[AudioRecordingService] Audio route old device unavailable, stopping active recording")
                if let result = self.stopRecording() {
                    self.onUnexpectedStop?(result)
                }
            }
        }
    }

    deinit {
        if let interruptionObserver { NotificationCenter.default.removeObserver(interruptionObserver) }
        if let routeChangeObserver { NotificationCenter.default.removeObserver(routeChangeObserver) }
    }
    
    public func requestPermission() async -> Bool {
        if #available(iOS 17.0, *) {
            return await AVAudioApplication.requestRecordPermission()
        } else {
            return await withCheckedContinuation { continuation in
                AVAudioSession.sharedInstance().requestRecordPermission { granted in
                    continuation.resume(returning: granted)
                }
            }
        }
    }
    
    public func startRecording(for noteId: UUID = UUID()) throws {
        guard !isRecording else {
            throw NSError(domain: "AudioRecordingService", code: 2, userInfo: [NSLocalizedDescriptionKey: "A recording is already in progress."])
        }
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playAndRecord, mode: .spokenAudio, options: [.defaultToSpeaker, .allowBluetooth])
        try session.setActive(true)
        
        let fileURL = audioFileManager.newAudioFileURL(for: noteId)
        do {
            let settings = AudioConstants.voiceRecordingSettings
            let recorder = try AVAudioRecorder(url: fileURL, settings: settings)
            recorder.isMeteringEnabled = true
            recorder.delegate = self
            
            guard recorder.record() else {
                throw NSError(domain: "AudioRecordingService", code: 1, userInfo: [NSLocalizedDescriptionKey: "Failed to begin recording."])
            }
            
            self.currentNoteId = noteId
            self.currentAudioURL = fileURL
            self.audioRecorder = recorder
            self.isRecording = true
            self.isPaused = false
            self.recordingDuration = 0
        } catch {
            try? FileManager.default.removeItem(at: fileURL)
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
            throw error
        }
        
        // Start duration & meter timer
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.05, repeats: true) { [weak self] _ in
            guard let self = self, let recorder = self.audioRecorder, recorder.isRecording else { return }
            guard !self.isPaused else { return }
            self.recordingDuration = recorder.currentTime
            recorder.updateMeters()
            let power = recorder.averagePower(forChannel: 0)
            // Normalize power from (-60dB ... 0dB) to (0.0 ... 1.0)
            let normalized = max(0.0, min(1.0, (power + 60.0) / 60.0))
            self.audioLevel = normalized
        }
    }

    public func pauseRecording() {
        guard isRecording, !isPaused, let recorder = audioRecorder else { return }
        recorder.pause()
        self.isPaused = true
        self.audioLevel = 0
    }

    public func resumeRecording() {
        guard isRecording, isPaused, let recorder = audioRecorder else { return }
        guard recorder.record() else { return }
        self.isPaused = false
    }
    
    public func setSimulatedRecording(active: Bool, duration: TimeInterval = 12.4, level: Float = 0.68, isPaused: Bool = false) {
        self.isRecording = active
        self.isPaused = isPaused
        self.recordingDuration = duration
        self.audioLevel = level
    }

    public func stopRecording() -> (noteId: UUID, fileURL: URL, duration: TimeInterval)? {
        guard isRecording, let recorder = audioRecorder, let noteId = currentNoteId, let url = currentAudioURL else {
            return nil
        }
        
        let liveDuration = recorder.currentTime
        recorder.stop()
        let fileDuration = (try? AVAudioPlayer(contentsOf: url))?.duration ?? 0
        let duration = max(liveDuration, max(fileDuration, recordingDuration))
        timer?.invalidate()
        timer = nil
        
        self.isRecording = false
        self.isPaused = false
        self.audioRecorder = nil
        self.currentNoteId = nil
        self.currentAudioURL = nil
        self.audioLevel = 0
        
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        
        return (noteId, url, duration)
    }
    
    public func cancelRecording() {
        let hadSession = isRecording || audioRecorder != nil
        timer?.invalidate()
        timer = nil
        audioRecorder?.stop()
        if let url = currentAudioURL {
            try? FileManager.default.removeItem(at: url)
        }
        self.isRecording = false
        self.isPaused = false
        self.audioRecorder = nil
        self.currentNoteId = nil
        self.currentAudioURL = nil
        self.audioLevel = 0
        if hadSession {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }
}

extension AudioRecordingService: AVAudioRecorderDelegate {
    public nonisolated func audioRecorderDidFinishRecording(_ recorder: AVAudioRecorder, successfully flag: Bool) {
        Task { @MainActor in
            guard self.isRecording, self.audioRecorder === recorder else { return }
            if let result = self.stopRecording() {
                self.onUnexpectedStop?(result)
            }
        }
    }

    public nonisolated func audioRecorderEncodeErrorDidOccur(_ recorder: AVAudioRecorder, error: Error?) {
        print("[AudioRecordingService] Encode error: \(error?.localizedDescription ?? "unknown")")
        Task { @MainActor in
            guard self.isRecording, self.audioRecorder === recorder else { return }
            if let result = self.stopRecording() {
                self.onUnexpectedStop?(result)
            }
        }
    }
}
