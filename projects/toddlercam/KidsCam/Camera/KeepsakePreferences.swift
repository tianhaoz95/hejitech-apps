import Foundation
import Combine

public enum DualCameraLayout: String, CaseIterable, Identifiable {
    case pip = "pip"
    case splitScreen = "splitScreen"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .pip:
            return "Picture-in-Picture (PiP)"
        case .splitScreen:
            return "Split Screen (50/50)"
        }
    }

    public var shortName: String {
        switch self {
        case .pip:
            return "PiP"
        case .splitScreen:
            return "Split"
        }
    }
}

public final class KeepsakePreferences: ObservableObject {
    public static let shared = KeepsakePreferences()

    private enum Keys {
        static let layout = "toddlercam.keepsake.layout"
        static let showWatermark = "toddlercam.keepsake.showWatermark"
        static let saveSeparateOriginals = "toddlercam.keepsake.saveSeparateOriginals"
    }

    private let defaults: UserDefaults

    @Published public var layout: DualCameraLayout {
        didSet {
            defaults.set(layout.rawValue, forKey: Keys.layout)
        }
    }

    @Published public var showWatermark: Bool {
        didSet {
            defaults.set(showWatermark, forKey: Keys.showWatermark)
        }
    }

    @Published public var saveSeparateOriginals: Bool {
        didSet {
            defaults.set(saveSeparateOriginals, forKey: Keys.saveSeparateOriginals)
        }
    }

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let raw = defaults.string(forKey: Keys.layout), let saved = DualCameraLayout(rawValue: raw) {
            self.layout = saved
        } else {
            self.layout = .pip
        }
        if defaults.object(forKey: Keys.showWatermark) != nil {
            self.showWatermark = defaults.bool(forKey: Keys.showWatermark)
        } else {
            self.showWatermark = true
        }
        self.saveSeparateOriginals = defaults.bool(forKey: Keys.saveSeparateOriginals)
    }
}
