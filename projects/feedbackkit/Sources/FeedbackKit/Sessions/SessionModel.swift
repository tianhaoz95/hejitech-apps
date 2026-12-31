import Foundation

/// One thing that happened in a tester session. The wire format is `SessionEvent` in
/// `worker/src/_shared/sessions.ts`; the server drops any other field.
///
/// `id` is the control's developer-set accessibility identifier. Visible text and typed text are
/// never recorded: they can hold anything the person has in the app. `text` exists only for notes
/// the tester writes about the app and, in a video with voice on, what they said.
struct SessionEvent: Codable, Equatable, Sendable {
    enum Kind: String, Codable, Sendable {
        case tap, scroll, swipe, screen, app, hang, event, mark, voice, keyboard
        case longPress = "long_press"
    }

    /// Milliseconds since the session started (for a video: into the video).
    var t: Int
    var type: Kind
    var screen: String?
    var x: Double?
    var y: Double?
    var id: String?
    var role: String?
    var ms: Int?
    var dir: String?
    var name: String?
    var text: String?

    init(
        t: Int, type: Kind, screen: String? = nil, x: Double? = nil, y: Double? = nil, id: String? = nil,
        role: String? = nil, ms: Int? = nil, dir: String? = nil, name: String? = nil, text: String? = nil
    ) {
        self.t = t
        self.type = type
        self.screen = screen
        self.x = x
        self.y = y
        self.id = id
        self.role = role
        self.ms = ms
        self.dir = dir
        self.name = name
        self.text = text
    }
}

/// A session as kept on the device until it's sent (and as uploaded, minus `state`).
struct SessionRecord: Codable, Equatable, Identifiable, Sendable {
    enum Mode: String, Codable, Sendable { case trace, video }
    enum State: String, Codable, Sendable {
        /// Being recorded now, or left behind by a crash.
        case recording
        /// A finished video waiting for the tester to send or delete it.
        case review
        /// Ready to upload.
        case queued
    }

    var id: UUID
    var mode: Mode
    var state: State
    var startedAt: Date
    var durationMs: Int
    var environment: FeedbackEnvironment
    var events: [SessionEvent]
    var note: String?
    /// Made by "Always record": sent without a review, its video on Wi-Fi only.
    var isAutomatic: Bool?

    /// Nothing worth a reviewer's time: the app was opened and closed again.
    var isEmpty: Bool {
        (mode == .trace || isAutomatic == true) && !events.contains { [.tap, .longPress, .scroll, .swipe, .mark, .event].contains($0.type) }
    }
}

/// A line the tester said during a video, from the host app's transcriber.
public struct SpokenLine: Equatable, Sendable {
    /// Seconds into the recording.
    public var time: TimeInterval
    public var text: String

    public init(time: TimeInterval, text: String) {
        self.time = time
        self.text = text
    }
}

/// What a finished touch was. Pure, so the thresholds are unit-tested.
enum TouchGesture: Equatable {
    case tap
    case longPress(ms: Int)
    case drag(dir: String, vertical: Bool, ms: Int)

    static let slop: Double = 12
    static let longPressSeconds: Double = 0.5

    static func classify(dx: Double, dy: Double, seconds: Double) -> TouchGesture {
        let ms = Int((seconds * 1000).rounded())
        if (dx * dx + dy * dy).squareRoot() <= slop {
            return seconds >= longPressSeconds ? .longPress(ms: ms) : .tap
        }
        if abs(dy) >= abs(dx) { return .drag(dir: dy < 0 ? "up" : "down", vertical: true, ms: ms) }
        return .drag(dir: dx < 0 ? "left" : "right", vertical: false, ms: ms)
    }
}

extension String {
    /// Invite codes are typed by hand: ignore case, spaces and dashes.
    var normalizedTesterCode: String? {
        let code = uppercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }
        return code.count == 12 ? code : nil
    }
}
