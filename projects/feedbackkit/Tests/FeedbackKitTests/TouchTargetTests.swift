#if os(iOS)
import SwiftUI
import XCTest
@testable import FeedbackKit

/// What a tap is called in a trace, in a real window.
@MainActor
final class TouchTargetTests: XCTestCase {
    private func show(_ view: some View) -> UIWindow {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 300, height: 600))
        window.rootViewController = UIHostingController(rootView: view)
        window.isHidden = false
        window.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.3))
        return window
    }

    func testATesterTargetNamesTheTouchedView() {
        let window = show(VStack(spacing: 0) {
            Button("Mia's bottle") {}.frame(width: 300, height: 100).testerTarget("finish-bottle")
            Color.red.frame(width: 300, height: 100)
        }.testerTarget("card"))
        let y = (window.bounds.height - 200) / 2
        XCTAssertEqual(TouchTarget.find(at: CGPoint(x: 150, y: y + 50), in: window)?.id, "finish-bottle")
        XCTAssertEqual(TouchTarget.find(at: CGPoint(x: 150, y: y + 150), in: window)?.id, "card")
    }

    func testAUIKitControlIsNamedByIdentifierNeverByLabel() {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 300, height: 600))
        window.rootViewController = UIViewController()
        window.isHidden = false
        let button = UIButton(frame: CGRect(x: 0, y: 200, width: 300, height: 100))
        button.accessibilityLabel = "Mia"
        window.rootViewController!.view.addSubview(button)
        XCTAssertEqual(TouchTarget.find(at: CGPoint(x: 150, y: 250), in: window), TouchTarget(id: nil, role: "button"))
        button.accessibilityIdentifier = "pick-child"
        XCTAssertEqual(TouchTarget.find(at: CGPoint(x: 150, y: 250), in: window)?.id, "pick-child")
    }
}
#endif
