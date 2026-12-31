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
