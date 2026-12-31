#if os(iOS)
import UIKit

/// Watches touches in the app's windows without taking part in them: it never recognizes, never
/// prevents another gesture and can't be prevented by one, so the app behaves the same.
/// The keyboard lives in its own window, which is never watched.
final class TouchObserver: UIGestureRecognizer, UIGestureRecognizerDelegate {
    struct Touch {
        var gesture: TouchGesture
        /// Where it started, 0…1 in the window.
        var x: Double
        var y: Double
        var target: TouchTarget?
        var began: TimeInterval
    }

    private let onTouch: (Touch) -> Void
    /// A finger went down or up.
    private let onContact: (Bool) -> Void
    private var start: (point: CGPoint, time: TimeInterval, target: TouchTarget?)?
    private weak var tracked: UITouch?

    init(onContact: @escaping (Bool) -> Void = { _ in }, onTouch: @escaping (Touch) -> Void) {
        self.onContact = onContact
        self.onTouch = onTouch
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
        delegate = self
    }

    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard tracked == nil, let touch = touches.first, let window = view as? UIWindow else { return }
        tracked = touch
        onContact(true)
        let point = touch.location(in: window)
        // Looked up now: by the time the finger lifts, the tap may have replaced the screen.
        start = (point, touch.timestamp, TouchTarget.find(at: point, in: window))
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { finish(touches) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { finish(touches) }

    override func reset() {
        if tracked != nil { onContact(false) }
        start = nil
        tracked = nil
    }

    private func finish(_ touches: Set<UITouch>) {
        guard let touch = tracked, touches.contains(touch) else { return }
        defer { state = .failed }
        guard let start, let window = view as? UIWindow, window.bounds.width > 0, window.bounds.height > 0 else { return }
        let end = touch.location(in: window)
        onTouch(Touch(
            gesture: .classify(dx: end.x - start.point.x, dy: end.y - start.point.y, seconds: touch.timestamp - start.time),
            x: start.point.x / window.bounds.width,
            y: start.point.y / window.bounds.height,
            target: start.target,
            began: start.time
        ))
    }
}

/// The control under a touch, by its developer-set identifier. Labels are never read.
struct TouchTarget: Equatable {
    var id: String?
    var role: String?

    static func find(at point: CGPoint, in window: UIWindow) -> TouchTarget? {
        // 1. A SwiftUI view marked with `.testerTarget(_:)`: the smallest one under the finger.
        if let marker = TesterTargetView.smallest(at: point, in: window) { return TouchTarget(id: marker, role: nil) }

        // 2. The touched view or an ancestor with an identifier (UIKit).
        var view = window.hitTest(point, with: nil)
        var role: String?
        while let current = view, !(current is UIWindow) {
            if role == nil { role = roleName(current) }
            if let id = current.accessibilityIdentifier, !id.isEmpty { return TouchTarget(id: id, role: role) }
            view = current.superview
        }

        // SwiftUI's own `.accessibilityIdentifier(_:)` can't be read here: iOS only builds those
        // elements while an accessibility tool is running. That's what `.testerTarget(_:)` is for.
        return role.map { TouchTarget(id: nil, role: $0) }
    }

    private static func roleName(_ element: NSObject) -> String? {
        switch element {
        case is UISwitch: return "switch"
        case is UITextField, is UITextView: return "text_field"
        case is UISlider: return "slider"
        case is UISegmentedControl: return "segmented"
        case is UIButton: return "button"
        case is UITabBar: return "tab_bar"
        case is UINavigationBar: return "nav_bar"
        default: return element.accessibilityTraits.contains(.button) ? "button" : nil
        }
    }
}
#endif
