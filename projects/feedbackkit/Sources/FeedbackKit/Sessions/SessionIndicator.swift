#if os(iOS)
import UIKit

/// Always on screen while a session is being recorded: a small dot for the trace, a red REC timer
/// for a video the tester started, a solid red dot when every session is recorded. In its own window above the app's (sheets included), it only takes touches on itself.
@MainActor
final class SessionIndicator {
    enum Mode: Equatable { case trace, video(since: Date), always }

    struct Actions {
        var mark: () -> Void
        var markWithNote: () -> Void
        /// `nil` hides the item (video isn't turned on).
        var startVideo: (() -> Void)?
        var stop: () -> Void
    }

    private var window: SessionIndicatorWindow?
    private let pill = SessionPill()

    func show(_ mode: Mode, actions: Actions) {
        guard let scene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first(where: { $0.activationState != .background && $0.activationState != .unattached }) else { return }
        if window?.windowScene !== scene {
            let window = SessionIndicatorWindow(windowScene: scene)
            window.windowLevel = .alert + 1
            window.backgroundColor = .clear
            let root = SessionIndicatorViewController(pill: pill)
            window.rootViewController = root
            // Never made key: the app's window keeps the keyboard and the status bar.
            window.isHidden = false
            self.window = window
        }
        pill.configure(mode, actions: actions)
    }

    func hide() {
        pill.stopTimer()
        window?.isHidden = true
        window = nil
    }

    func flash() { pill.flash() }
}

final class SessionIndicatorWindow: UIWindow {
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        let view = super.hitTest(point, with: event)
        return view === self || view === rootViewController?.view ? nil : view
    }
}

private final class SessionIndicatorViewController: UIViewController {
    private let pill: SessionPill
    private static let positionKey = "com.feedbackkit.session-indicator.position"

    init(pill: SessionPill) {
        self.pill = pill
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override func viewDidLoad() {
        super.viewDidLoad()
        pill.onSizeChange = { [weak self] in self?.view.setNeedsLayout() }
        view.addSubview(pill)
        pill.addGestureRecognizer(UIPanGestureRecognizer(target: self, action: #selector(drag)))
    }

    // The app's own choice, not this window's.
    private var appRoot: UIViewController? {
        view.window?.windowScene?.windows.first { !($0 is SessionIndicatorWindow) && !($0 is CaptureIndicatorWindow) }?.rootViewController
    }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { appRoot?.supportedInterfaceOrientations ?? .all }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let size = pill.systemLayoutSizeFitting(UIView.layoutFittingCompressedSize)
        pill.bounds.size = size
        let saved = UserDefaults.standard.array(forKey: Self.positionKey) as? [Double]
        place(CGPoint(x: (saved?.first ?? 0) * view.bounds.width, y: (saved?.last ?? 0.62) * view.bounds.height))
    }

    /// Along the left or right edge, clear of the bars.
    private func place(_ point: CGPoint) {
        let area = view.bounds.inset(by: view.safeAreaInsets).insetBy(dx: 4, dy: 60)
        guard area.width > 0, area.height > 0 else { return }
        let half = CGSize(width: pill.bounds.width / 2, height: pill.bounds.height / 2)
        let left = point.x < view.bounds.midX
        pill.center = CGPoint(
            x: left ? area.minX + half.width : area.maxX - half.width,
            y: min(max(point.y, area.minY + half.height), area.maxY - half.height)
        )
    }

    @objc private func drag(_ pan: UIPanGestureRecognizer) {
        let move = pan.translation(in: view)
        pan.setTranslation(.zero, in: view)
        pill.center = CGPoint(x: pill.center.x + move.x, y: pill.center.y + move.y)
        guard pan.state == .ended || pan.state == .cancelled else { return }
        UserDefaults.standard.set(
            [Double(pill.center.x / view.bounds.width), Double(pill.center.y / view.bounds.height)],
            forKey: Self.positionKey
        )
        UIView.animate(withDuration: 0.2) { self.place(self.pill.center) }
    }
}

private final class SessionPill: UIView {
    var onSizeChange: (() -> Void)?
    private let stack = UIStackView()
    private let menuButton = UIButton(type: .system)
    private let time = UILabel()
    private let markButton = UIButton(type: .system)
    private let stopButton = UIButton(type: .system)
    private var timer: Timer?
    private var actions: SessionIndicator.Actions?

    init() {
        super.init(frame: .zero)
        layer.cornerCurve = .continuous
        layer.borderWidth = 1
        layer.shadowOpacity = 0.2
        layer.shadowRadius = 4
        layer.shadowOffset = CGSize(width: 0, height: 1)

        stack.alignment = .center
        stack.spacing = 2
        stack.translatesAutoresizingMaskIntoConstraints = false
        addSubview(stack)

        time.font = .monospacedDigitSystemFont(ofSize: 14, weight: .semibold)
        time.textColor = .white
        let small = UIImage.SymbolConfiguration(pointSize: 14, weight: .semibold)
        menuButton.setImage(UIImage(systemName: "record.circle", withConfiguration: small), for: .normal)
        menuButton.showsMenuAsPrimaryAction = true
        markButton.setImage(UIImage(systemName: "flag.fill", withConfiguration: small), for: .normal)
        markButton.accessibilityLabel = "Mark this moment"
        markButton.tintColor = .white
        markButton.addAction(UIAction { [weak self] _ in self?.actions?.mark() }, for: .touchUpInside)
        stopButton.setImage(UIImage(systemName: "stop.fill", withConfiguration: small), for: .normal)
        stopButton.accessibilityLabel = "Stop recording"
        stopButton.tintColor = .white
        stopButton.addAction(UIAction { [weak self] _ in self?.actions?.stop() }, for: .touchUpInside)

        for view in [menuButton, time, markButton, stopButton] { stack.addArrangedSubview(view) }
        for button in [menuButton, markButton, stopButton] {
            button.widthAnchor.constraint(equalToConstant: 34).isActive = true
            button.heightAnchor.constraint(equalToConstant: 34).isActive = true
        }
        NSLayoutConstraint.activate([
            stack.topAnchor.constraint(equalTo: topAnchor),
            stack.bottomAnchor.constraint(equalTo: bottomAnchor),
            stack.leadingAnchor.constraint(equalTo: leadingAnchor),
            stack.trailingAnchor.constraint(equalTo: trailingAnchor),
        ])
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override func layoutSubviews() {
        super.layoutSubviews()
        layer.cornerRadius = bounds.height / 2
    }

    func configure(_ mode: SessionIndicator.Mode, actions: SessionIndicator.Actions) {
        self.actions = actions
        stopTimer()
        switch mode {
        case .trace:
            backgroundColor = .systemBackground.withAlphaComponent(0.9)
            layer.borderColor = UIColor.systemRed.withAlphaComponent(0.5).cgColor
            menuButton.tintColor = .systemRed
            menuButton.isHidden = false
            [time, markButton, stopButton].forEach { $0.isHidden = true }
            stack.isLayoutMarginsRelativeArrangement = false
            var items = [
                UIAction(title: "Mark this moment", image: UIImage(systemName: "flag")) { _ in actions.mark() },
                UIAction(title: "Mark with a note…", image: UIImage(systemName: "square.and.pencil")) { _ in actions.markWithNote() },
            ]
            if let startVideo = actions.startVideo {
                items.append(UIAction(title: "Record a video…", image: UIImage(systemName: "video")) { _ in startVideo() })
            }
            items.append(UIAction(title: "Turn off the activity trace", image: UIImage(systemName: "stop.circle"), attributes: .destructive) { _ in
                actions.stop()
            })
            menuButton.menu = UIMenu(title: "Test session: your taps are being recorded", children: items)
            menuButton.accessibilityLabel = "Test session is recording your taps. Options"
        case .always:
            // Compact: it's there all the time, and a timer would cover what's being tested.
            backgroundColor = .systemRed
            layer.borderColor = UIColor.white.withAlphaComponent(0.6).cgColor
            menuButton.tintColor = .white
            menuButton.isHidden = false
            [time, markButton, stopButton].forEach { $0.isHidden = true }
            stack.isLayoutMarginsRelativeArrangement = false
            menuButton.menu = UIMenu(title: "The screen is being recorded, and sent when you leave the app", children: [
                UIAction(title: "Mark this moment", image: UIImage(systemName: "flag")) { _ in actions.mark() },
                UIAction(title: "Mark with a note…", image: UIImage(systemName: "square.and.pencil")) { _ in actions.markWithNote() },
                UIAction(title: "Stop and review this one", image: UIImage(systemName: "stop.circle"), attributes: .destructive) { _ in
                    actions.stop()
                },
            ])
            menuButton.accessibilityLabel = "The screen is being recorded. Options"
        case .video(let since):
            backgroundColor = .systemRed
            layer.borderColor = UIColor.white.withAlphaComponent(0.6).cgColor
            menuButton.isHidden = true
            [time, markButton, stopButton].forEach { $0.isHidden = false }
            stack.isLayoutMarginsRelativeArrangement = true
            stack.layoutMargins = UIEdgeInsets(top: 0, left: 12, bottom: 0, right: 2)
            tick(since)
            let timer = Timer(timeInterval: 1, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated { self?.tick(since) }
            }
            RunLoop.main.add(timer, forMode: .common)
            self.timer = timer
        }
        onSizeChange?()
    }

    func stopTimer() {
        timer?.invalidate()
        timer = nil
    }

    private func tick(_ since: Date) {
        let seconds = max(0, Int(Date().timeIntervalSince(since)))
        time.text = String(format: "REC %d:%02d", seconds / 60, seconds % 60)
        time.accessibilityLabel = "Recording video, \(seconds) seconds"
    }

    func flash() {
        UIView.animate(withDuration: 0.12, animations: { self.transform = CGAffineTransform(scaleX: 1.25, y: 1.25) }) { _ in
            UIView.animate(withDuration: 0.2) { self.transform = .identity }
        }
    }
}
#endif
