import Foundation
import AVFoundation
import UIKit
import Photos
import CoreImage

public final class DualVideoRecorder: NSObject {
    public static let shared = DualVideoRecorder()

    public private(set) var isRecording = false
    public private(set) var recordingDuration: TimeInterval = 0
    public private(set) var isRecordingAudio = false

    private var assetWriter: AVAssetWriter?
    private var videoWriterInput: AVAssetWriterInput?
    private var audioWriterInput: AVAssetWriterInput?
    private var pixelBufferAdaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var currentVideoURL: URL?

    private var recordingTimer: Timer?
    private var sessionStarted = false
    private var sessionStartTime: CMTime = .invalid
    private var lastVideoPTS: CMTime = .invalid
    private let frameRate: Int32 = 30
    private let recordingQueue = DispatchQueue(label: "com.hejitech.kidscam.videoRecorderQueue")
    private let ciContext = CIContext(options: [.useSoftwareRenderer: false])

    public var onDurationUpdate: ((TimeInterval) -> Void)?
    public var onRecordingFinished: ((Result<URL, Error>) -> Void)?

    private override init() {
        super.init()
    }

    public func startRecording(
        videoSize: CGSize = CGSize(width: 720, height: 960),
        includeAudio: Bool = false,
        onDurationUpdate: @escaping (TimeInterval) -> Void,
        completion: @escaping (Result<URL, Error>) -> Void
    ) {
        guard !isRecording else { return }

        let tempFilename = "DualVideo_\(Int(Date().timeIntervalSince1970))_\(UUID().uuidString.prefix(8)).mp4"
        let outputURL = FileManager.default.temporaryDirectory.appendingPathComponent(tempFilename)

        // Remove old file if it exists
        try? FileManager.default.removeItem(at: outputURL)

        do {
            let writer = try AVAssetWriter(outputURL: outputURL, fileType: .mp4)

            let videoSettings: [String: Any] = [
                AVVideoCodecKey: AVVideoCodecType.h264,
                AVVideoWidthKey: Int(videoSize.width),
                AVVideoHeightKey: Int(videoSize.height),
                AVVideoCompressionPropertiesKey: [
                    AVVideoAverageBitRateKey: 2_500_000,
                    AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel
                ]
            ]

            let videoInput = AVAssetWriterInput(mediaType: .video, outputSettings: videoSettings)
            videoInput.expectsMediaDataInRealTime = true

            let sourceAttrs: [String: Any] = [
                kCVPixelBufferPixelFormatTypeKey as String: Int(kCVPixelFormatType_32BGRA),
                kCVPixelBufferWidthKey as String: Int(videoSize.width),
                kCVPixelBufferHeightKey as String: Int(videoSize.height),
                kCVPixelBufferCGImageCompatibilityKey as String: true,
                kCVPixelBufferCGBitmapContextCompatibilityKey as String: true
            ]
            let adaptor = AVAssetWriterInputPixelBufferAdaptor(
                assetWriterInput: videoInput,
                sourcePixelBufferAttributes: sourceAttrs
            )

            guard writer.canAdd(videoInput) else {
                completion(.failure(NSError(domain: "DualVideoRecorder", code: -1, userInfo: [NSLocalizedDescriptionKey: "Cannot add video input to asset writer."])))
                return
            }
            writer.add(videoInput)

            var audioInput: AVAssetWriterInput?
            if includeAudio {
                let audioSettings: [String: Any] = [
                    AVFormatIDKey: kAudioFormatMPEG4AAC,
                    AVNumberOfChannelsKey: 1,
                    AVSampleRateKey: 44_100,
                    AVEncoderBitRateKey: 96_000
                ]
                let candidate = AVAssetWriterInput(mediaType: .audio, outputSettings: audioSettings)
                candidate.expectsMediaDataInRealTime = true
                if writer.canAdd(candidate) {
                    writer.add(candidate)
                    audioInput = candidate
                }
            }

            guard writer.startWriting() else {
                completion(.failure(writer.error ?? NSError(domain: "DualVideoRecorder", code: -2, userInfo: [NSLocalizedDescriptionKey: "Failed to start writing."])))
                return
            }

            self.assetWriter = writer
            self.videoWriterInput = videoInput
            self.audioWriterInput = audioInput
            self.pixelBufferAdaptor = adaptor
            self.currentVideoURL = outputURL
            self.sessionStarted = false
            self.sessionStartTime = .invalid
            self.lastVideoPTS = .invalid
            self.recordingDuration = 0
            self.isRecordingAudio = (audioInput != nil)
            self.isRecording = true
            self.onDurationUpdate = onDurationUpdate
            self.onRecordingFinished = completion

            // Append initial frame immediately
            self.appendCompositeFrame(videoSize: videoSize)

            // Start 30fps compositing timer on main run loop
            DispatchQueue.main.async { [weak self] in
                guard let self = self else { return }
                self.recordingTimer = Timer.scheduledTimer(withTimeInterval: 1.0 / Double(self.frameRate), repeats: true) { [weak self] _ in
                    self?.recordFrame(videoSize: videoSize)
                }
            }
        } catch {
            completion(.failure(error))
        }
    }

    public func appendAudioSampleBuffer(_ sampleBuffer: CMSampleBuffer) {
        guard isRecording, isRecordingAudio else { return }
        recordingQueue.async { [weak self] in
            guard let self = self,
                  self.isRecording,
                  self.sessionStarted,
                  let writer = self.assetWriter,
                  writer.status == .writing,
                  let audioInput = self.audioWriterInput,
                  audioInput.isReadyForMoreMediaData else {
                return
            }
            let pts = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
            guard pts.isValid, self.sessionStartTime.isValid, pts >= self.sessionStartTime else {
                return
            }
            audioInput.append(sampleBuffer)
        }
    }

    private func recordFrame(videoSize: CGSize) {
        guard isRecording else { return }
        appendCompositeFrame(videoSize: videoSize)
    }

    private func appendCompositeFrame(videoSize: CGSize) {
        recordingQueue.async { [weak self] in
            guard let self = self,
                  self.isRecording,
                  let writer = self.assetWriter,
                  writer.status == .writing,
                  let input = self.videoWriterInput,
                  let adaptor = self.pixelBufferAdaptor,
                  input.isReadyForMoreMediaData else {
                return
            }

            let now = CMClockGetTime(CMClockGetHostTimeClock())
            if !self.sessionStarted {
                writer.startSession(atSourceTime: now)
                self.sessionStartTime = now
                self.sessionStarted = true
            }

            // Ensure strictly increasing presentation timestamps.
            let minStep = CMTime(value: 1, timescale: 600)
            let pts: CMTime
            if self.lastVideoPTS.isValid && now <= self.lastVideoPTS {
                pts = CMTimeAdd(self.lastVideoPTS, minStep)
            } else {
                pts = now
            }
            self.lastVideoPTS = pts

            let elapsed = max(0, CMTimeGetSeconds(CMTimeSubtract(pts, self.sessionStartTime)))
            self.recordingDuration = elapsed
            DispatchQueue.main.async {
                self.onDurationUpdate?(elapsed)
            }

            let frames = DualCameraManager.shared.getCurrentFrames()
            let primaryPos = DualCameraManager.shared.isDemoMode
                ? (DualCameraManager.shared.demoBabyIsPrimary ? .front : .back)
                : DualCameraManager.shared.primaryPosition

            if let pixelBuffer = DualPhotoRenderer.renderVideoPixelBuffer(
                backImage: frames.back,
                frontImage: frames.front,
                primaryPosition: primaryPos,
                layout: KeepsakePreferences.shared.layout,
                showWatermark: KeepsakePreferences.shared.showWatermark,
                filter: FaceTrackingManager.shared.activeFilter,
                isDemo: DualCameraManager.shared.isDemoMode,
                size: videoSize,
                pool: adaptor.pixelBufferPool,
                ciContext: self.ciContext
            ) {
                _ = adaptor.append(pixelBuffer, withPresentationTime: pts)
            }
        }
    }

    public func stopRecording() {
        guard isRecording else { return }
        isRecording = false
        isRecordingAudio = false

        recordingTimer?.invalidate()
        recordingTimer = nil

        recordingQueue.async { [weak self] in
            guard let self = self, let writer = self.assetWriter, let input = self.videoWriterInput else { return }

            if !self.sessionStarted {
                writer.cancelWriting()
                let err = NSError(domain: "DualVideoRecorder", code: -4, userInfo: [NSLocalizedDescriptionKey: "Recording stopped before any frames were captured."])
                DispatchQueue.main.async {
                    self.onRecordingFinished?(.failure(err))
                }
                return
            }

            input.markAsFinished()
            self.audioWriterInput?.markAsFinished()

            writer.finishWriting { [weak self] in
                guard let self = self, let url = self.currentVideoURL else { return }

                if writer.status == .failed {
                    DispatchQueue.main.async {
                        self.onRecordingFinished?(.failure(writer.error ?? NSError(domain: "DualVideoRecorder", code: -3, userInfo: nil)))
                    }
                    return
                }

                ToddlerCamAlbumManager.shared.recordSessionVideo(url: url)
                ToddlerCamAlbumManager.shared.saveVideo(at: url)

                DispatchQueue.main.async {
                    self.onRecordingFinished?(.success(url))
                }
            }
        }
    }
}
