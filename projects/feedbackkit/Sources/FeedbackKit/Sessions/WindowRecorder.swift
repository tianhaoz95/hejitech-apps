#if os(iOS)
import AVFoundation
import UIKit

/// What `TesterSessions` needs from a recorder. Both write H.264 to a file and report the first
/// frame's host time, which is the video's zero.
protocol VideoRecording: AnyObject {
    func start(onFirstFrame: @escaping @Sendable (TimeInterval) -> Void) async throws
    /// Closes the file. Returns its length in seconds.
    func stop() async throws -> TimeInterval
}

/// Records the app's own windows, for "Always record". iOS asks for permission each time ReplayKit
/// starts, which nobody would put up with on every launch; an app may draw its own windows freely.
/// It sees less: no sound, no keyboard, and camera or system screens are blank.
///
/// Drawing a window blocks the main thread for 50–80 ms on an iPhone 13 whatever the size, so a
/// steady frame rate would make scrolling stutter. Instead it takes a frame when the stall can't be
/// seen: no finger down, and the screen settled after the last touch. That's what a reviewer needs,
/// the screen before and after each action, in a video that's a few still frames long.
@MainActor
final class WindowRecorder: VideoRecording {
    /// Decides when the next frame is due. Times are host times.
    struct Pace {
        var lastFrame: TimeInterval = -.infinity
        var lastActivity: TimeInterval = -.infinity
        /// The first activity no frame shows yet.
        var waitingSince: TimeInterval?
        var settle: TimeInterval = 0
        var isTouching = false

        /// Something is about to move: `settle` is how long it usually takes.
        mutating func activity(at time: TimeInterval, settle: TimeInterval) {
            self.settle = max(settle, lastActivity + self.settle - time)
            lastActivity = time
            waitingSince = waitingSince ?? time
        }

        mutating func tookFrame(at time: TimeInterval) {
            lastFrame = time
            waitingSince = nil
        }

        func isDue(at time: TimeInterval) -> Bool {
            if isTouching { return false }
            // Quick taps in a row keep pushing it back, but not forever.
            if let waitingSince { return time - lastActivity >= settle || (time - waitingSince >= 2 && time - lastActivity >= 0.1) }
            // Things also change by themselves: soon after a touch (loading), rarely otherwise.
            return time - lastFrame >= (time - lastActivity < 5 ? 1 : 3)
        }
    }

    private(set) var pace = Pace()

    func contact(_ down: Bool) { pace.isTouching = down }
    func activity(settle: TimeInterval) { pace.activity(at: CACurrentMediaTime(), settle: settle) }

    private let url: URL
    private let queue = DispatchQueue(label: "com.feedbackkit.window-video")
    private var writer: AVAssetWriter?
    private var input: AVAssetWriterInput?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var size = CGSize.zero
    private var firstFrame: TimeInterval?
    private var timer: Timer?
    private var onFirstFrame: (@Sendable (TimeInterval) -> Void)?

    init(url: URL) { self.url = url }

    func start(onFirstFrame: @escaping @Sendable (TimeInterval) -> Void) async throws {
        guard let window = Self.windows().first, window.bounds.width > 0 else { throw SessionVideoRecorder.Failure.unavailable }
        try? FileManager.default.removeItem(at: url)
        let scale = 540 / min(window.bounds.width, window.bounds.height)
        size = CGSize(width: (window.bounds.width * scale / 2).rounded() * 2, height: (window.bounds.height * scale / 2).rounded() * 2)
        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        writer.shouldOptimizeForNetworkUse = true
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: Int(size.width),
            AVVideoHeightKey: Int(size.height),
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: 400_000,
                AVVideoExpectedSourceFrameRateKey: 2,
                AVVideoMaxKeyFrameIntervalDurationKey: 4,
            ],
        ])
        input.expectsMediaDataInRealTime = true
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: Int(size.width),
            kCVPixelBufferHeightKey as String: Int(size.height),
            kCVPixelBufferCGBitmapContextCompatibilityKey as String: true,
        ])
        writer.add(input)
        guard writer.startWriting() else { throw SessionVideoRecorder.Failure.writing }
        (self.writer, self.input, self.adaptor, self.onFirstFrame) = (writer, input, adaptor, onFirstFrame)
        capture()
        let timer = Timer(timeInterval: 0.1, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, self.pace.isDue(at: CACurrentMediaTime()) else { return }
                self.capture()
            }
        }
        timer.tolerance = 0.03
        RunLoop.main.add(timer, forMode: .default)   // not while a scroll is being tracked
        self.timer = timer
    }

    func stop() async throws -> TimeInterval {
        timer?.invalidate()
        timer = nil
        guard let writer, let input, let firstFrame else {
            writer?.cancelWriting()
            throw SessionVideoRecorder.Failure.noFrames
        }
        let end = CACurrentMediaTime()
        self.writer = nil
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            queue.async {
                guard writer.status == .writing else { return done.resume() }
                input.markAsFinished()
                writer.endSession(atSourceTime: CMTime(seconds: end, preferredTimescale: 600))
                writer.finishWriting { done.resume() }
            }
        }
        guard writer.status == .completed else { throw SessionVideoRecorder.Failure.writing }
        return end - firstFrame
    }

    private func capture() {
        guard writer != nil else { return }
        let began = CACurrentMediaTime()
        if let buffer = draw() { append(buffer, at: began) }
        pace.tookFrame(at: CACurrentMediaTime())
    }

    private func append(_ buffer: CVPixelBuffer, at time: TimeInterval) {
        guard let writer, let input, let adaptor else { return }
        let stamp = CMTime(seconds: time, preferredTimescale: 600)
        let isFirst = firstFrame == nil
        if isFirst {
            firstFrame = time
            onFirstFrame?(time)
            onFirstFrame = nil
        }
        queue.async {
            if isFirst { writer.startSession(atSourceTime: stamp) }
            if writer.status == .writing, input.isReadyForMoreMediaData { adaptor.append(buffer, withPresentationTime: stamp) }
        }
    }

    private func draw() -> CVPixelBuffer? {
        guard let pool = adaptor?.pixelBufferPool, let first = Self.windows().first else { return nil }
        var made: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(nil, pool, &made)
        guard let buffer = made else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let context = CGContext(
            data: CVPixelBufferGetBaseAddress(buffer), width: Int(size.width), height: Int(size.height), bitsPerComponent: 8,
            bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) else { return nil }
        context.setFillColor(gray: 0, alpha: 1)
        context.fill(CGRect(origin: .zero, size: size))
        // UIKit draws from the top left. A rotated screen is fitted into the frame it started with.
        let bounds = first.bounds
        let scale = min(size.width / bounds.width, size.height / bounds.height)
        context.translateBy(x: (size.width - bounds.width * scale) / 2, y: size.height - (size.height - bounds.height * scale) / 2)
        context.scaleBy(x: scale, y: -scale)
        UIGraphicsPushContext(context)
        defer { UIGraphicsPopContext() }
        var drew = false
        for window in Self.windows() where window.drawHierarchy(in: window.frame, afterScreenUpdates: false) { drew = true }
        return drew ? buffer : nil
    }

    /// The app's visible windows, back to front, without FeedbackKit's own.
    private static func windows() -> [UIWindow] {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState != .background && $0.activationState != .unattached }?
            .windows
            .filter { !$0.isHidden && $0.alpha > 0 && !($0 is SessionIndicatorWindow) && !($0 is CaptureIndicatorWindow) }
            .sorted { $0.windowLevel < $1.windowLevel } ?? []
    }
}
#endif
