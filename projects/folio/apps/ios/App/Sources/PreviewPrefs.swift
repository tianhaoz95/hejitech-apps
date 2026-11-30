import SwiftUI

/// Reading preferences for rendered artifacts: Safari-style `pageZoom` and optional mobile reflow
/// ("Fit to screen"), with global defaults in Settings and per-artifact overrides by slug.
enum PreviewPrefs {
    static let defaultZoomKey = "previewDefaultZoom"
    static let defaultFitKey = "previewDefaultFit"
    static let zoomSteps: [Double] = [0.75, 0.85, 1.0, 1.15, 1.25, 1.4, 1.6]

    static var defaultZoom: Double {
        let v = UserDefaults.standard.double(forKey: defaultZoomKey)
        return v > 0 ? v : 1.0
    }

    static var defaultFit: Bool {
        UserDefaults.standard.bool(forKey: defaultFitKey)
    }

    static func label(for zoom: Double) -> String {
        "\(Int((zoom * 100).rounded()))%"
    }

    static func stepUp(from zoom: Double) -> Double {
        zoomSteps.first(where: { $0 > zoom + 0.01 }) ?? zoomSteps.last!
    }

    static func stepDown(from zoom: Double) -> Double {
        zoomSteps.last(where: { $0 < zoom - 0.01 }) ?? zoomSteps.first!
    }

    static func canStepUp(from zoom: Double) -> Bool {
        zoom < (zoomSteps.last ?? 1.6) - 0.01
    }

    static func canStepDown(from zoom: Double) -> Bool {
        zoom > (zoomSteps.first ?? 0.75) + 0.01
    }

    static func zoom(for slug: String) -> Double {
        let key = "previewZoom.\(slug)"
        let v = UserDefaults.standard.double(forKey: key)
        return v > 0 ? v : defaultZoom
    }

    static func setZoom(_ zoom: Double, for slug: String) {
        let key = "previewZoom.\(slug)"
        if abs(zoom - defaultZoom) < 0.01 {
            UserDefaults.standard.removeObject(forKey: key)
        } else {
            UserDefaults.standard.set(zoom, forKey: key)
        }
    }

    static func fitToWidth(for slug: String) -> Bool {
        let key = "previewFit.\(slug)"
        if UserDefaults.standard.object(forKey: key) != nil {
            return UserDefaults.standard.bool(forKey: key)
        }
        return defaultFit
    }

    static func setFitToWidth(_ fit: Bool, for slug: String) {
        let key = "previewFit.\(slug)"
        if fit == defaultFit {
            UserDefaults.standard.removeObject(forKey: key)
        } else {
            UserDefaults.standard.set(fit, forKey: key)
        }
    }
}

/// Safari-style `aA` menu for zooming an artifact (`WKWebView.pageZoom`) and toggling mobile reflow.
struct PreviewDisplayMenu<LabelContent: View>: View {
    @Binding var zoom: Double
    @Binding var fitToWidth: Bool
    var isOverflowing: Bool = false
    @ViewBuilder var label: () -> LabelContent

    var body: some View {
        Menu {
            ControlGroup {
                Button {
                    zoom = PreviewPrefs.stepDown(from: zoom)
                } label: {
                    Label("Smaller", systemImage: "minus.magnifyingglass")
                }
                .disabled(!PreviewPrefs.canStepDown(from: zoom))

                Button {
                    zoom = PreviewPrefs.defaultZoom
                } label: {
                    Text(PreviewPrefs.label(for: zoom))
                }

                Button {
                    zoom = PreviewPrefs.stepUp(from: zoom)
                } label: {
                    Label("Larger", systemImage: "plus.magnifyingglass")
                }
                .disabled(!PreviewPrefs.canStepUp(from: zoom))
            }

            Divider()

            Toggle(isOn: $fitToWidth) {
                Label("Fit to screen", systemImage: "iphone")
            }

            if isOverflowing && !fitToWidth {
                Text("Page is wider than screen")
            }
        } label: {
            label()
        }
        .accessibilityLabel("Page display options")
    }
}
