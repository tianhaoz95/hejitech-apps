#if os(iOS)
import AVFoundation
import Combine
import SwiftUI
import UIKit

/// Tester sessions: invited testers let the developer (and their coding agent) see how they use a
/// beta build, without writing a report. Two levels, each turned on separately by the tester:
///
/// - **Activity trace**: taps, screens and timing while the app is open. No pictures, no text.
/// - **Screen video**: recordings the tester starts, reviews and sends one by one, up to five
///   minutes, optionally with their voice. Taps are recorded along with a video, so an agent can
///   find the moments that matter. "Always record" instead films the app's own windows whenever
///   it's open, without sound, and sends each video when the tester leaves the app.
///
/// Nothing is recorded until all of these are true: the build is a beta (`isBetaBuild`), the tester
/// entered an invite code from the dashboard, and they turned a level on. While anything is
/// recorded, an indicator with a way to stop is on screen. App Store builds never record.
///
/// ```swift
/// FeedbackKit.configure(…)
/// TesterSessions.shared.activate()
/// // In settings:
/// if TesterSessions.isBetaBuild { NavigationLink("Beta testing") { TesterSessionsView() } }
/// ```
@MainActor
public final class TesterSessions: ObservableObject {
    public static let shared = TesterSessions()

    enum Activity: Equatable {
        case idle, trace, startingVideo, video(since: Date), finishingVideo
    }

    @Published public private(set) var testerName: String?
    @Published public private(set) var isTraceEnabled: Bool
    @Published public private(set) var isVideoEnabled: Bool
    @Published public private(set) var isVoiceEnabled: Bool
    @Published public private(set) var isAlwaysRecording: Bool
    @Published private(set) var activity: Activity = .idle
    @Published private(set) var pending: [SessionRecord] = []
    @Published private(set) var isUploading = false
    @Published private(set) var transcribing: Set<UUID> = []
    @Published var message: String?

    /// Turns a video's audio file into text, on the device, so an agent can read what the tester
    /// said. Optional: without it, a video keeps its sound and has no transcript.
    public var transcriber: (@Sendable (URL) async throws -> [SpokenLine])?

    /// TestFlight, development and simulator builds. App Store builds have a different receipt.
    public nonisolated static let isBetaBuild: Bool = {
        #if targetEnvironment(simulator) || DEBUG
        return true
        #else
        return Bundle.main.appStoreReceiptURL?.lastPathComponent == "sandboxReceipt"
        #endif
    }()

    private enum Key {
        static let code = "com.feedbackkit.tester.code"
        static let name = "com.feedbackkit.tester.name"
        static let trace = "com.feedbackkit.tester.trace"
        static let video = "com.feedbackkit.tester.video"
        static let voice = "com.feedbackkit.tester.voice"
        static let always = "com.feedbackkit.tester.always"
    }

    private let defaults: UserDefaults
    let store: SessionStore
    private let network: URLSession
    private let indicator = SessionIndicator()
    private var isActivated = false
    private var observers: [NSObjectProtocol] = []
    private var watchers: [(window: Weak<UIWindow>, observer: TouchObserver)] = []
    private var hangs: HangDetector?
    private var current: SessionRecord?
    private var startUptime: TimeInterval = 0
    private var screens: [(id: UUID, name: String)] = []
    private var recorder: VideoRecording?
    private var videoLimit: Task<Void, Never>?
    private var transcriptions: [UUID: Task<Void, Never>] = [:]
    private var uploadTask: Task<Void, Never>?

    /// Long sessions are sent in parts, below the server's 5,000-event limit.
    private static let maxEvents = 4000

    init(defaults: UserDefaults = .standard, store: SessionStore = SessionStore(), network: URLSession = .shared) {
        self.defaults = defaults
        self.store = store
        self.network = network
        testerName = defaults.string(forKey: Key.code) == nil ? nil : defaults.string(forKey: Key.name)
        isTraceEnabled = defaults.bool(forKey: Key.trace)
        isVideoEnabled = defaults.bool(forKey: Key.video)
        isVoiceEnabled = defaults.bool(forKey: Key.voice)
        isAlwaysRecording = defaults.bool(forKey: Key.always)
    }

    // MARK: Setup

    /// Call once at launch, after `FeedbackKit.configure(_:)`. Does nothing in App Store builds, and
    /// records nothing until a tester has joined and turned a level on.
    public func activate() {
        guard Self.isBetaBuild, !isActivated else { return }
        isActivated = true
        store.recoverAfterLaunch()
        refreshPending()
        let center = NotificationCenter.default
        let on = { [weak self] (name: Notification.Name, work: @escaping @MainActor (TesterSessions) -> Void) in
            guard let self else { return }
            self.observers.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { if let self { work(self) } }
            })
        }
        on(UIApplication.didBecomeActiveNotification) { $0.enteredForeground() }
        on(UIApplication.didEnterBackgroundNotification) { $0.enteredBackground() }
        on(UIWindow.didBecomeVisibleNotification) { $0.watchWindows() }
        on(UIResponder.keyboardDidShowNotification) { $0.record(.keyboard, name: "shown") }
        on(UIResponder.keyboardDidHideNotification) { $0.record(.keyboard, name: "hidden") }
        if UIApplication.shared.applicationState == .active { enteredForeground() }
    }

    var isJoined: Bool { defaults.string(forKey: Key.code) != nil }

    /// Checks an invite code with the server. Joining turns nothing on by itself.
    func join(code raw: String) async {
        guard let code = raw.normalizedTesterCode else {
            message = "That doesn't look like an invite code. It has 12 letters and numbers."
            return
        }
        guard let client = client(code: code) else {
            message = "This app isn't connected to FeedbackKit."
            return
        }
        do {
            let name = try await client.join()
            defaults.set(code, forKey: Key.code)
            defaults.set(name, forKey: Key.name)
            testerName = name
            message = nil
        } catch SessionClientError.notInvited {
            message = "That code isn't valid. Check it, or ask for a new one."
        } catch {
            message = "Couldn't check the code. Make sure you're online and try again."
        }
    }

    /// Turns everything off and deletes what hasn't been sent.
    func leave() async {
        await stopVideo(keep: false)
        endTrace(keep: false)
        uploadTask?.cancel()
        for key in [Key.code, Key.name, Key.trace, Key.video, Key.voice, Key.always] { defaults.removeObject(forKey: key) }
        testerName = nil
        isTraceEnabled = false
        isVideoEnabled = false
        isVoiceEnabled = false
        isAlwaysRecording = false
        store.deleteAll()
        refreshPending()
    }

    func setTraceEnabled(_ on: Bool) {
        guard isJoined || !on else { return }
        defaults.set(on, forKey: Key.trace)
        isTraceEnabled = on
        if on { startIfNeeded() } else { endTrace(keep: true); upload() }
    }

    func setVideoEnabled(_ on: Bool) {
        guard isJoined || !on else { return }
        defaults.set(on, forKey: Key.video)
        isVideoEnabled = on
        if !on, case .video = activity { Task { await stopVideo(keep: true) } } else { showIndicator() }
        if on { startIfNeeded() }
    }

    /// Turning it off ends the running video, which the tester then reviews like one of their own.
    func setAlwaysRecording(_ on: Bool) {
        guard isJoined || !on else { return }
        defaults.set(on, forKey: Key.always)
        isAlwaysRecording = on
        if on { startIfNeeded() } else if current?.isAutomatic == true { Task { await stopVideo(keep: true) } }
    }

    func setVoiceEnabled(_ on: Bool) {
        defaults.set(on, forKey: Key.voice)
        isVoiceEnabled = on
    }

    // MARK: Events from the app

    /// Something the app did that a tap alone doesn't show, e.g. "entry_saved". Use fixed names:
    /// never put anything the person typed in one. Free to call when nothing is being recorded.
    public nonisolated static func track(_ name: String) {
        onMain { shared.record(.event, name: name) }
    }

    nonisolated static func screenChanged() {
        onMain { shared.recordScreen() }
    }

    func pushScreen(_ name: String, id: UUID) {
        screens.removeAll { $0.id == id }
        screens.append((id, name))
        recordScreen()
    }

    func popScreen(id: UUID) {
        screens.removeAll { $0.id == id }
        recordScreen()
    }

    private nonisolated static func onMain(_ work: @escaping @MainActor () -> Void) {
        if Thread.isMainThread { MainActor.assumeIsolated(work) } else { DispatchQueue.main.async { MainActor.assumeIsolated(work) } }
    }

    private var screenName: String? { screens.last?.name ?? FeedbackKit.currentScreen }

    private func recordScreen() {
        guard current != nil, let screen = screenName,
              current?.events.last(where: { $0.type == .screen })?.screen != screen else { return }
        record(.screen)
        (recorder as? WindowRecorder)?.activity(settle: 0.5)
    }

    private func record(
        _ kind: SessionEvent.Kind, at uptime: TimeInterval = CACurrentMediaTime(), x: Double? = nil, y: Double? = nil,
        target: TouchTarget? = nil, ms: Int? = nil, dir: String? = nil, name: String? = nil, text: String? = nil
    ) {
        guard var session = current else { return }
        session.events.append(SessionEvent(
            t: max(0, Int(((uptime - startUptime) * 1000).rounded())), type: kind, screen: screenName, x: x, y: y,
            id: target?.id, role: target?.role, ms: ms, dir: dir, name: name, text: text
        ))
        session.durationMs = elapsedMs
        current = session
        // So a crash loses little: what came just before one is the part worth reading.
        if session.events.count % 20 == 0 { try? store.save(session) }
        if session.events.count >= Self.maxEvents, session.mode == .trace {
            endTrace(keep: true)
            startIfNeeded()
            upload()
        }
    }

    private var elapsedMs: Int { max(0, Int(((CACurrentMediaTime() - startUptime) * 1000).rounded())) }

    private func touched(_ touch: TouchObserver.Touch) {
        let kind: SessionEvent.Kind
        var ms: Int?
        var direction: String?
        switch touch.gesture {
        case .tap: kind = .tap
        case .longPress(let held): (kind, ms) = (.longPress, held)
        case .drag(let dir, let vertical, let held): (kind, direction, ms) = (vertical ? .scroll : .swipe, dir, held)
        }
        record(kind, at: touch.began, x: touch.x, y: touch.y, target: touch.target, ms: ms, dir: direction)
        // A scroll glides on after the finger lifts; a tap usually starts a shorter transition.
        (recorder as? WindowRecorder)?.activity(settle: kind == .scroll || kind == .swipe ? 1.2 : 0.5)
    }

    private func watchWindows() {
        guard current != nil else { return }
        watchers.removeAll { $0.window.value == nil }
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        for window in windows where !(window is SessionIndicatorWindow) && !(window is CaptureIndicatorWindow)
            && window.windowLevel < .statusBar && !watchers.contains(where: { $0.window.value === window }) {
            let observer = TouchObserver(
                onContact: { [weak self] down in (self?.recorder as? WindowRecorder)?.contact(down) },
                onTouch: { [weak self] touch in self?.touched(touch) }
            )
            window.addGestureRecognizer(observer)
            watchers.append((Weak(window), observer))
        }
    }

    private func unwatchWindows() {
        for (window, observer) in watchers { window.value?.removeGestureRecognizer(observer) }
        watchers = []
    }

    // MARK: Sessions

    private func begin(_ mode: SessionRecord.Mode) {
        startUptime = CACurrentMediaTime()
        current = SessionRecord(
            id: UUID(), mode: mode, state: .recording, startedAt: Date(), durationMs: 0,
            environment: EnvironmentInfo.current(screenName: screenName), events: []
        )
        record(.app, name: "start")
        recordScreen()
        watchWindows()
        hangs = HangDetector { [weak self] ms in self?.record(.hang, ms: ms) }
    }

    private func end() -> SessionRecord? {
        guard var session = current else { return nil }
        session.durationMs = elapsedMs
        current = nil
        hangs = nil
        unwatchWindows()
        return session
    }

    /// The video if the tester wants every session filmed, else the trace.
    private func startIfNeeded() {
        guard isActivated, isJoined, UIApplication.shared.applicationState != .background else { return }
        if isVideoEnabled, isAlwaysRecording {
            guard activity == .idle || activity == .trace else { return }
            Task { await startVideo(automatic: true) }
        } else {
            startTraceIfNeeded()
        }
    }

    private func startTraceIfNeeded() {
        guard isActivated, isJoined, isTraceEnabled, activity == .idle,
              UIApplication.shared.applicationState != .background else { return }
        activity = .trace
        begin(.trace)
        showIndicator()
    }

    private func endTrace(keep: Bool) {
        guard activity == .trace, var session = end() else { return }
        activity = .idle
        indicator.hide()
        if keep, !session.isEmpty {
            session.state = .queued
            try? store.save(session)
        } else {
            store.delete(session.id)
        }
        refreshPending()
    }

    private func showIndicator() {
        let actions = SessionIndicator.Actions(
            mark: { [weak self] in self?.mark() },
            markWithNote: { [weak self] in self?.markWithNote() },
            startVideo: isVideoEnabled ? { [weak self] in Task { await self?.startVideo() } } : nil,
            stop: { [weak self] in
                guard let self else { return }
                if self.current?.isAutomatic == true {
                    self.setAlwaysRecording(false)
                } else if case .video = self.activity { Task { await self.stopVideo(keep: true) } } else { self.setTraceEnabled(false) }
            }
        )
        switch activity {
        case .trace: indicator.show(.trace, actions: actions)
        case .video(let since): indicator.show(current?.isAutomatic == true ? .always : .video(since: since), actions: actions)
        default: break
        }
    }

    func mark(text: String? = nil) {
        record(.mark, text: text)
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        indicator.flash()
    }

    private func markWithNote() {
        // The moment is when they asked, not when they finish typing.
        let moment = CACurrentMediaTime()
        guard let presenter = Self.topViewController() else { return mark() }
        let alert = UIAlertController(title: "What did you notice?", message: "Your note is sent with this session.", preferredStyle: .alert)
        alert.addTextField { $0.autocapitalizationType = .sentences }
        alert.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        alert.addAction(UIAlertAction(title: "Add", style: .default) { [weak self, weak alert] _ in
            let text = alert?.textFields?.first?.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            self?.record(.mark, at: moment, text: text.isEmpty ? nil : text)
            self?.indicator.flash()
        })
        presenter.present(alert, animated: true)
    }

    // MARK: Video

    /// iOS asks the tester to allow each recording. The trace pauses and its events go with the video.
    /// An automatic one films the app's own windows, so there's nothing to ask.
    func startVideo(automatic: Bool = false) async {
        guard isActivated, isJoined, isVideoEnabled, activity == .idle || activity == .trace else { return }
        guard automatic || SessionVideoRecorder.isAvailable else {
            message = "Screen recording isn't available right now. Stop any other recording or screen mirroring, then try again."
            return
        }
        endTrace(keep: true)
        activity = .startingVideo
        message = nil
        begin(.video)
        current?.isAutomatic = automatic ? true : nil
        guard let id = current?.id, let session = current else { return }
        do {
            try store.save(session)   // makes the folder the video is written to
            let recorder: VideoRecording = automatic
                ? WindowRecorder(url: store.videoURL(id))
                : SessionVideoRecorder(url: store.videoURL(id), voice: isVoiceEnabled)
            self.recorder = recorder
            try await recorder.start { [weak self] hostTime in
                Task { @MainActor in self?.alignToVideo(id, hostTime) }
            }
        } catch {
            _ = end()
            recorder = nil
            store.delete(id)
            activity = .idle
            switch error as? SessionVideoRecorder.Failure {
            case .declined: message = nil   // they said no; nothing to explain
            default: message = "The recording couldn't start. Try again."
            }
            startTraceIfNeeded()   // not the video again: it would fail in a loop
            return
        }
        activity = .video(since: Date())
        showIndicator()
        videoLimit = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(SessionVideoRecorder.maxSeconds * 1_000_000_000))
            if !Task.isCancelled { await self?.stopVideo(keep: true, sendNow: automatic) }
        }
        // Left the app while iOS was asking.
        if UIApplication.shared.applicationState == .background { await stopVideo(keep: true, sendNow: automatic) }
    }

    /// Makes the video's first frame time zero. Earlier events (the consent dialog) become 0.
    private func alignToVideo(_ id: UUID, _ hostTime: TimeInterval) {
        guard var session = current, session.id == id else { return }
        let shift = Int(((hostTime - startUptime) * 1000).rounded())
        session.events = session.events.map { event in
            var event = event
            event.t = max(0, event.t - shift)
            return event
        }
        session.startedAt = session.startedAt.addingTimeInterval(hostTime - startUptime)
        startUptime = hostTime
        current = session
    }

    /// `sendNow` is for automatic videos the tester didn't stop themselves; the rest are reviewed.
    func stopVideo(keep: Bool, sendNow: Bool = false) async {
        guard case .video = activity, let recorder else { return }
        activity = .finishingVideo
        videoLimit?.cancel()
        videoLimit = nil
        indicator.hide()
        let session = end()
        let background = UIApplication.shared.beginBackgroundTask(withName: "FeedbackKit video")
        defer { UIApplication.shared.endBackgroundTask(background) }
        let seconds = try? await recorder.stop()
        self.recorder = nil
        activity = .idle
        let isAutomatic = session?.isAutomatic == true
        if var session {
            if keep, let seconds, !(sendNow && session.isEmpty) {
                session.durationMs = Int(seconds * 1000)
                session.state = sendNow ? .queued : .review
                try? store.save(session)
                if sendNow { store.trim() }
                if isVoiceEnabled, !isAutomatic { transcribe(session.id) }
            } else {
                store.delete(session.id)
                if keep, !isAutomatic { message = "The recording couldn't be saved. Try again." }
            }
        }
        refreshPending()
        if sendNow { upload() }
        if keep, !sendNow, seconds != nil, let session, UIApplication.shared.applicationState == .active { presentReview(session.id) }
        startIfNeeded()
    }

    private func transcribe(_ id: UUID) {
        guard let transcriber else { return }
        transcribing.insert(id)
        let video = store.videoURL(id)
        transcriptions[id] = Task { [weak self] in
            let audio = FileManager.default.temporaryDirectory.appendingPathComponent("\(id.uuidString).m4a")
            defer { try? FileManager.default.removeItem(at: audio) }
            var lines: [SpokenLine] = []
            if let export = AVAssetExportSession(asset: AVURLAsset(url: video), presetName: AVAssetExportPresetAppleM4A) {
                export.outputURL = audio
                export.outputFileType = .m4a
                await export.export()
                if export.status == .completed { lines = (try? await transcriber(audio)) ?? [] }
            }
            guard let self else { return }
            self.transcribing.remove(id)
            self.transcriptions[id] = nil
            guard !lines.isEmpty, var record = self.store.all().first(where: { $0.id == id }) else { return }
            record.events += lines.map { SessionEvent(t: max(0, Int($0.time * 1000)), type: .voice, text: $0.text) }
            record.events.sort { $0.t < $1.t }
            try? self.store.save(record)
            self.refreshPending()
        }
    }

    private func presentReview(_ id: UUID) {
        guard let presenter = Self.topViewController() else { return }
        let host = UIHostingController(rootView: SessionReviewView(id: id, sessions: self))
        presenter.present(host, animated: true)
    }

    // MARK: Sending

    func send(_ id: UUID, note: String) {
        guard var record = store.all().first(where: { $0.id == id }) else { return }
        let note = note.trimmingCharacters(in: .whitespacesAndNewlines)
        record.note = note.isEmpty ? nil : note
        record.state = .queued
        try? store.save(record)
        refreshPending()
        upload()
    }

    func delete(_ id: UUID) {
        transcriptions[id]?.cancel()
        store.delete(id)
        refreshPending()
    }

    private func refreshPending() { pending = store.all().filter { $0.state != .recording } }

    private func client(code: String) -> SessionClient? {
        FeedbackKit.currentConfiguration.map { SessionClient(configuration: $0, code: code, session: network) }
    }

    /// Sends everything queued, oldest first. What fails stays for the next time the app opens.
    func upload() {
        guard uploadTask == nil, pending.contains(where: { $0.state == .queued }),
              let code = defaults.string(forKey: Key.code), let client = client(code: code) else { return }
        isUploading = true
        let background = UIApplication.shared.beginBackgroundTask(withName: "FeedbackKit sessions")
        uploadTask = Task { [weak self] in
            await self?.sendQueued(client)
            self?.isUploading = false
            self?.uploadTask = nil
            UIApplication.shared.endBackgroundTask(background)
        }
    }

    private func sendQueued(_ client: SessionClient) async {
        var tried: Set<UUID> = []
        while !Task.isCancelled, let next = pending.first(where: { $0.state == .queued && !tried.contains($0.id) }) {
            tried.insert(next.id)
            await transcriptions[next.id]?.value
            guard let record = store.all().first(where: { $0.id == next.id }) else { continue }
            let size = record.mode == .video ? store.videoSize(record.id) : 0
            do {
                try await client.upload(record, video: record.mode == .video ? store.videoURL(record.id) : nil, videoBytes: size)
                store.delete(record.id)
            } catch SessionClientError.notInvited {
                await leave()
                message = "You're no longer a tester for this app. Recording is off, and unsent sessions were deleted."
                return
            } catch SessionClientError.rejected {
                store.delete(record.id)
            } catch SessionClientError.offline {
                refreshPending()
                return
            } catch {
                // Server trouble: keep it, try the others.
            }
            refreshPending()
        }
    }

    // MARK: App lifecycle

    private func enteredForeground() {
        startIfNeeded()
        upload()
        guard isJoined, let code = defaults.string(forKey: Key.code), let client = client(code: code) else { return }
        // A tester removed in the dashboard stops being recorded the next time the app opens.
        Task {
            do { _ = try await client.join() } catch SessionClientError.notInvited {
                guard isJoined else { return }
                await leave()
                message = "You're no longer a tester for this app. Recording is off, and unsent sessions were deleted."
            } catch {}
        }
    }

    private func enteredBackground() {
        if case .video = activity {
            let automatic = current?.isAutomatic == true
            Task { await stopVideo(keep: true, sendNow: automatic) }
        }
        endTrace(keep: true)
        upload()
    }

    static func topViewController() -> UIViewController? {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
            .filter { !($0 is SessionIndicatorWindow) && !($0 is CaptureIndicatorWindow) }
        var top = (windows.first(where: \.isKeyWindow) ?? windows.first)?.rootViewController
        while let next = top?.presentedViewController, !next.isBeingDismissed { top = next }
        return top
    }
}

private struct Weak<T: AnyObject> {
    weak var value: T?
    init(_ value: T) { self.value = value }
}

/// Notices when the main thread stops for a quarter of a second or more, from a ten-a-second tick.
@MainActor
private final class HangDetector {
    private var timer: Timer?
    private var last = CACurrentMediaTime()

    init(onHang: @escaping @MainActor (Int) -> Void) {
        let timer = Timer(timeInterval: 0.1, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let now = CACurrentMediaTime()
                let late = now - self.last - 0.1
                self.last = now
                // Longer than 10 s is the app having been suspended, not a hang.
                if late >= 0.25, late < 10 { onHang(Int(late * 1000)) }
            }
        }
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    deinit { timer?.invalidate() }
}

extension View {
    /// Names a screen or sheet in tester sessions while it's showing. `FeedbackKit.currentScreen`
    /// covers the main screens; use this for what opens on top of them.
    public func testerScreen(_ name: String) -> some View { modifier(TesterScreenModifier(name: name)) }
}

private struct TesterScreenModifier: ViewModifier {
    let name: String
    @State private var id = UUID()

    func body(content: Content) -> some View {
        content
            .onAppear { TesterSessions.shared.pushScreen(name, id: id) }
            .onDisappear { TesterSessions.shared.popScreen(id: id) }
    }
}
#endif
