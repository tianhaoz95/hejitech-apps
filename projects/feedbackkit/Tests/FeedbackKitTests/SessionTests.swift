import AVFoundation
import XCTest
@testable import FeedbackKit

final class SessionTests: XCTestCase {
    private var directory: URL!
    private var store: SessionStore!

    override func setUp() {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        store = SessionStore(directory: directory)
    }

    override func tearDown() { try? FileManager.default.removeItem(at: directory) }

    private func record(_ mode: SessionRecord.Mode, _ state: SessionRecord.State, _ events: [SessionEvent], at time: TimeInterval = 0) -> SessionRecord {
        SessionRecord(
            id: UUID(), mode: mode, state: state, startedAt: Date(timeIntervalSince1970: time), durationMs: 0,
            environment: FeedbackEnvironment(
                osName: "iOS", osVersion: "26", deviceModel: "iPhone", appVersion: "1", appBuild: "1", bundleIdentifier: "x",
                screenName: nil, locale: "en", screenWidthPoints: 1, screenHeightPoints: 1, screenScale: 1
            ),
            events: events
        )
    }

    func testGestures() {
        XCTAssertEqual(TouchGesture.classify(dx: 3, dy: 4, seconds: 0.1), .tap)
        XCTAssertEqual(TouchGesture.classify(dx: 0, dy: 0, seconds: 0.8), .longPress(ms: 800))
        XCTAssertEqual(TouchGesture.classify(dx: 10, dy: -200, seconds: 0.3), .drag(dir: "up", vertical: true, ms: 300))
        XCTAssertEqual(TouchGesture.classify(dx: 120, dy: 20, seconds: 0.2), .drag(dir: "right", vertical: false, ms: 200))
    }

    func testCodesAreForgiving() {
        XCTAssertEqual("abcd-efgh 2345".normalizedTesterCode, "ABCDEFGH2345")
        XCTAssertNil("abcd".normalizedTesterCode)
    }

    func testATraceTheAppDiedInIsSentAndAnUnreviewedVideoIsDeleted() throws {
        let trace = record(.trace, .recording, [SessionEvent(t: 1200, type: .tap)])
        let empty = record(.trace, .recording, [SessionEvent(t: 0, type: .app)])
        let video = record(.video, .recording, [SessionEvent(t: 1200, type: .tap)])
        let review = record(.video, .review, [])
        for r in [trace, empty, video, review] { try store.save(r) }
        store.recoverAfterLaunch()
        let left = store.all()
        XCTAssertEqual(Set(left.map(\.id)), [trace.id, review.id])
        XCTAssertEqual(left.first { $0.id == trace.id }?.state, .queued)
        XCTAssertEqual(left.first { $0.id == trace.id }?.durationMs, 1200)
        XCTAssertEqual(left.first { $0.id == review.id }?.state, .review)
    }

    func testOldTracesMakeRoomButVideosStay() throws {
        let video = record(.video, .queued, [], at: 0)
        try store.save(video)
        for i in 1...(SessionStore.maxQueuedTraces + 3) {
            try store.save(record(.trace, .queued, [SessionEvent(t: 0, type: .tap)], at: TimeInterval(i)))
        }
        store.recoverAfterLaunch()
        let left = store.all()
        XCTAssertEqual(left.count, SessionStore.maxQueuedTraces + 1)
        XCTAssertEqual(left.first?.id, video.id)
        XCTAssertEqual(left[1].startedAt, Date(timeIntervalSince1970: 4))
    }
}

#if os(iOS)
final class AlwaysRecordTests: XCTestCase {
    func testFramesWaitForTheScreenToSettle() {
        var pace = WindowRecorder.Pace(lastFrame: 100)
        XCTAssertFalse(pace.isDue(at: 102))   // nothing happened: rarely
        XCTAssertTrue(pace.isDue(at: 103))

        pace.isTouching = true
        XCTAssertFalse(pace.isDue(at: 110))
        pace.isTouching = false
        pace.activity(at: 110, settle: 1.2)
        pace.activity(at: 110.1, settle: 0.5)   // the glide still counts
        XCTAssertFalse(pace.isDue(at: 111))
        XCTAssertTrue(pace.isDue(at: 111.25))

        pace.tookFrame(at: 111.3)
        XCTAssertFalse(pace.isDue(at: 112))
        XCTAssertTrue(pace.isDue(at: 112.35))   // soon after a touch: every second
    }

    func testQuickTapsDontHoldFramesBackForever() {
        var pace = WindowRecorder.Pace(lastFrame: 100)
        for tap in 0..<8 { pace.activity(at: 100.2 + Double(tap) * 0.3, settle: 0.5) }
        XCTAssertFalse(pace.isDue(at: 102.1))
        XCTAssertTrue(pace.isDue(at: 102.42))
    }

    func testACrashKeepsAnAutomaticVideosTraceButNotAManualVideo() throws {
        let store = SessionStore(directory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString))
        defer { store.deleteAll() }
        func record(_ automatic: Bool?) -> SessionRecord {
            SessionRecord(id: UUID(), mode: .video, state: .recording, startedAt: Date(), durationMs: 10,
                          environment: EnvironmentInfo.current(screenName: nil), events: [SessionEvent(t: 5, type: .tap)], isAutomatic: automatic)
        }
        let kept = record(true)
        try store.save(kept)
        try store.save(record(nil))
        store.recoverAfterLaunch()
        XCTAssertEqual(store.all().map(\.id), [kept.id])
        XCTAssertEqual(store.all().first?.mode, .trace)
        XCTAssertEqual(store.all().first?.state, .queued)
    }

    /// ReplayKit can't run in a test (iOS asks the person), so its buffers are made here: an iPhone's
    /// screen at 60 frames a second and the microphone, for two seconds.
    func testScreenAndVoiceBuffersBecomeASmallMP4WithBothTracks() async throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("\(UUID().uuidString).mp4")
        defer { try? FileManager.default.removeItem(at: url) }
        let recorder = SessionVideoRecorder(url: url, voice: true)
        let start = CMTime(seconds: 1000, preferredTimescale: 600)
        for frame in 0..<120 {
            let time = start + CMTime(value: CMTimeValue(frame), timescale: 60)
            recorder.append(try Self.screen(at: time, shade: UInt8(frame * 2)), .video)
            if frame % 6 == 0 { recorder.append(try Self.voice(at: time, seconds: 0.1), .audioMic) }
            try await Task.sleep(nanoseconds: 4_000_000)
        }
        let seconds = try await recorder.finish()
        XCTAssertEqual(seconds, 2, accuracy: 0.2)
        let asset = AVURLAsset(url: url)
        let video = try await asset.loadTracks(withMediaType: .video)
        let size = try await video[0].load(.naturalSize)
        XCTAssertEqual(size.width, 720)
        XCTAssertEqual(size.height, 1558, accuracy: 2)
        let audio = try await asset.loadTracks(withMediaType: .audio)
        XCTAssertEqual(audio.count, 1)
        let audioSeconds = try await audio[0].load(.timeRange).duration.seconds
        XCTAssertEqual(audioSeconds, 2, accuracy: 0.3)
    }

    private static func screen(at time: CMTime, shade: UInt8) throws -> CMSampleBuffer {
        var pixels: CVPixelBuffer?
        CVPixelBufferCreate(nil, 1170, 2532, kCVPixelFormatType_420YpCbCr8BiPlanarFullRange,
                            [kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary, &pixels)
        let buffer = try XCTUnwrap(pixels)
        CVPixelBufferLockBaseAddress(buffer, [])
        for plane in 0..<2 {
            memset(CVPixelBufferGetBaseAddressOfPlane(buffer, plane), Int32(plane == 0 ? shade : 128),
                   CVPixelBufferGetBytesPerRowOfPlane(buffer, plane) * CVPixelBufferGetHeightOfPlane(buffer, plane))
        }
        CVPixelBufferUnlockBaseAddress(buffer, [])
        var format: CMVideoFormatDescription?
        CMVideoFormatDescriptionCreateForImageBuffer(allocator: nil, imageBuffer: buffer, formatDescriptionOut: &format)
        var timing = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: time, decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        CMSampleBufferCreateReadyWithImageBuffer(allocator: nil, imageBuffer: buffer, formatDescription: try XCTUnwrap(format),
                                                 sampleTiming: &timing, sampleBufferOut: &sample)
        return try XCTUnwrap(sample)
    }

    private static func voice(at time: CMTime, seconds: Double) throws -> CMSampleBuffer {
        let count = Int(48_000 * seconds)
        var description = AudioStreamBasicDescription(
            mSampleRate: 48_000, mFormatID: kAudioFormatLinearPCM,
            mFormatFlags: kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked, mBytesPerPacket: 2, mFramesPerPacket: 1,
            mBytesPerFrame: 2, mChannelsPerFrame: 1, mBitsPerChannel: 16, mReserved: 0)
        var format: CMAudioFormatDescription?
        CMAudioFormatDescriptionCreate(allocator: nil, asbd: &description, layoutSize: 0, layout: nil, magicCookieSize: 0,
                                       magicCookie: nil, extensions: nil, formatDescriptionOut: &format)
        var block: CMBlockBuffer?
        CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: count * 2, blockAllocator: nil,
                                           customBlockSource: nil, offsetToData: 0, dataLength: count * 2,
                                           flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block)
        let data = try XCTUnwrap(block)
        CMBlockBufferFillDataBytes(with: 7, blockBuffer: data, offsetIntoDestination: 0, dataLength: count * 2)
        var sample: CMSampleBuffer?
        CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: data, formatDescription: try XCTUnwrap(format),
                                                             sampleCount: count, presentationTimeStamp: time, packetDescriptions: nil,
                                                             sampleBufferOut: &sample)
        return try XCTUnwrap(sample)
    }
}
#endif
