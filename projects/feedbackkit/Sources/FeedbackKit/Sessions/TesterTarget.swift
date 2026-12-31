#if os(iOS)
import SwiftUI
import UIKit

extension View {
    /// Names this view in tester sessions, so a trace says "tapped `finish-bottle`" instead of only
    /// where the finger was. Use a fixed name, never anything the person typed. Costs one empty
    /// background view in beta builds, and nothing in App Store builds.
    @ViewBuilder
    public func testerTarget(_ id: String) -> some View {
        if TesterSessions.isBetaBuild {
            background(TesterTargetRepresentable(id: id).accessibilityHidden(true))
        } else {
            self
        }
    }
}

private struct TesterTargetRepresentable: UIViewRepresentable {
    let id: String
    func makeUIView(context: Context) -> TesterTargetView { TesterTargetView(id: id) }
    func updateUIView(_ view: TesterTargetView, context: Context) { view.targetID = id }
}

final class TesterTargetView: UIView {
    var targetID: String
    private static let all = NSHashTable<TesterTargetView>.weakObjects()

    init(id: String) {
        targetID = id
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        backgroundColor = .clear
        Self.all.add(self)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    static func smallest(at point: CGPoint, in window: UIWindow) -> String? {
        // A sheet covers the markers under it but leaves them in the window: only count markers in
        // the same presented screen as the view that was actually touched.
        let touched = window.hitTest(point, with: nil).flatMap(presentationRoot)
        return all.allObjects
            .filter { $0.window === window && !$0.isHidden && $0.convert($0.bounds, to: window).contains(point) }
            .filter { touched == nil || presentationRoot($0) === touched }
            .min { $0.bounds.width * $0.bounds.height < $1.bounds.width * $1.bounds.height }?
            .targetID
    }

    /// The window's direct child holding the view: the app's own screen, or one presented screen.
    private static func presentationRoot(_ view: UIView) -> UIView? {
        var current = view
        while let next = current.superview, !(next is UIWindow) { current = next }
        return current.superview is UIWindow ? current : nil
    }
}
#endif
