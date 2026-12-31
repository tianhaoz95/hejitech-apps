#if os(iOS)
import AVFoundation
import ReplayKit

/// Records the app's own screen with ReplayKit (iOS asks the person before every recording) into a
/// small H.264 file: at most 720 points wide, ~15 frames a second, ~800 kbit/s, so five minutes is
/// about 30 MB. App sound is never recorded; the microphone only when the tester turned it on.
final class SessionVideoRecorder: VideoRecording, @unchecked Sendable {
    enum Failure: Error { case unavailable, declined, noFrames, writing }

    static let maxSeconds: TimeInterval = 300
    private static let frameInterval = 1.0 / 16

    private let url: URL
    private let voice: Bool
    /// Every property below is only touched on this queue.
    private let queue = DispatchQueue(label: "com.feedbackkit.session-video")
    private var writer: AVAssetWriter?
    private var video: AVAssetWriterInput?
    private var audio: AVAssetWriterInput?
    private var lastFrame: CMTime = .invalid
    private var failed = false
    private var onFirstFrame: (@Sendable (TimeInterval) -> Void)?

    init(url: URL, voice: Bool) {
        self.url = url
        self.voice = voice
    }

    /// ReplayKit doesn't work in the simulator, or while another recording runs.
    static var isAvailable: Bool { RPScreenRecorder.shared().isAvailable }

    /// Returns once iOS lets the recording start. `onFirstFrame` gets the first frame's host time,
    /// which is the video's zero: trace events are timed from it.
    func start(onFirstFrame: @escaping @Sendable (TimeInterval) -> Void) async throws {
        let recorder = RPScreenRecorder.shared()
        guard recorder.isAvailable, !recorder.isRecording else { throw Failure.unavailable }
        try? FileManager.default.removeItem(at: url)
        queue.sync { self.onFirstFrame = onFirstFrame }
        recorder.isMicrophoneEnabled = voice
        recorder.isCameraEnabled = false
        do {
            try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
                recorder.startCapture(handler: { [weak self] buffer, type, error in
                    guard error == nil, let self else { return }
                    self.queue.sync { self.append(buffer, type) }
                }, completionHandler: { error in
                    if let error { done.resume(throwing: error) } else { done.resume() }
                })
            }
        } catch {
            throw (error as NSError).code == RPRecordingErrorCode.userDeclined.rawValue ? Failure.declined : Failure.unavailable
        }
    }

    /// Stops and closes the file. Returns its length in seconds.
    func stop() async throws -> TimeInterval {
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            RPScreenRecorder.shared().stopCapture { _ in done.resume() }
        }
        RPScreenRecorder.shared().isMicrophoneEnabled = false
        return try await finish()
    }

    func finish() async throws -> TimeInterval {
        let writer: AVAssetWriter? = queue.sync {
            guard let writer = self.writer, !self.failed, writer.status == .writing else { return nil }
            self.video?.markAsFinished()
            self.audio?.markAsFinished()
            return writer
        }
        guard let writer else { throw queue.sync { self.failed } ? Failure.writing : Failure.noFrames }
        await writer.finishWriting()
        guard writer.status == .completed else { throw Failure.writing }
        let duration = try await AVURLAsset(url: url).load(.duration)
        return duration.seconds
    }

    /// Called on `queue` while recording.
    func append(_ buffer: CMSampleBuffer, _ type: RPSampleBufferType) {
        guard !failed, CMSampleBufferDataIsReady(buffer) else { return }
        let time = CMSampleBufferGetPresentationTimeStamp(buffer)
        switch type {
        case .video:
            if writer == nil {
                guard let pixels = CMSampleBufferGetImageBuffer(buffer) else { return }
                do {
                    try open(width: CVPixelBufferGetWidth(pixels), height: CVPixelBufferGetHeight(pixels), at: time)
                } catch {
                    failed = true
                    return
                }
            }
            if lastFrame.isValid, (time - lastFrame).seconds < Self.frameInterval { return }
            guard let video, video.isReadyForMoreMediaData else { return }
            if video.append(buffer) { lastFrame = time } else { failed = true }
        case .audioMic:
            guard let audio, audio.isReadyForMoreMediaData else { return }
            _ = audio.append(buffer)
        default:
            break
        }
    }

    private func open(width: Int, height: Int, at time: CMTime) throws {
        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        writer.shouldOptimizeForNetworkUse = true
        let scale = min(1, 720 / Double(min(width, height)))
        let even = { (value: Int) in Int((Double(value) * scale / 2).rounded()) * 2 }
        let video = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: even(width),
            AVVideoHeightKey: even(height),
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: 800_000,
                AVVideoExpectedSourceFrameRateKey: 16,
                AVVideoMaxKeyFrameIntervalDurationKey: 2,
            ],
        ])
        video.expectsMediaDataInRealTime = true
        writer.add(video)
        if voice {
            let audio = AVAssetWriterInput(mediaType: .audio, outputSettings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC,
                AVSampleRateKey: 44_100,
                AVNumberOfChannelsKey: 1,
                AVEncoderBitRateKey: 48_000,
            ])
            audio.expectsMediaDataInRealTime = true
            writer.add(audio)
            self.audio = audio
        }
        guard writer.startWriting() else { throw writer.error ?? Failure.writing }
        writer.startSession(atSourceTime: time)
        self.writer = writer
        self.video = video
        onFirstFrame?(time.seconds)
        onFirstFrame = nil
    }
}
#endif
