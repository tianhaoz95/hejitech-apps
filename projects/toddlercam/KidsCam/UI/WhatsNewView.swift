import SwiftUI

/// The in-app release notes for ToddlerCam, shown once in Parent Settings after an update
/// and anytime from Parent Settings → About ToddlerCam → What's New.
/// Every release adds an entry at the top of `releases` and sets `currentVersion` to it
/// (`release.env`'s `release_check` refuses to cut a version What's New doesn't describe).
public struct WhatsNewItem: Identifiable {
    public let id = UUID()
    public let icon: String
    public let tint: Color
    public let title: String
    public let description: String
}

public struct WhatsNewRelease: Identifiable {
    public let version: String
    public let date: String
    public let items: [WhatsNewItem]
    public var id: String { version }
}

public struct WhatsNewView: View {
    @Environment(\.dismiss) private var dismiss

    public static let currentVersion = "1.2.15"
    public static let lastSeenVersionKey = "last_seen_whats_new_version"

    public static let releases: [WhatsNewRelease] = [
        WhatsNewRelease(version: "1.2.15", date: "December 2026", items: [
            WhatsNewItem(
                icon: "sparkles",
                tint: .orange,
                title: "Watch Remote Polish",
                description: "The Android watch remote now shows a scrollbar while you scroll its lists. Nothing changes on iPhone."
            ),
        ]),
        WhatsNewRelease(version: "1.2.14", date: "December 2026", items: [
            WhatsNewItem(
                icon: "paperplane.fill",
                tint: .orange,
                title: "Parent Feedback Delivery",
                description: "Feedback sent from Parent Settings now goes to our new feedback service, so your notes keep reaching us."
            ),
        ]),
        WhatsNewRelease(version: "1.2.13", date: "November 2026", items: [
            WhatsNewItem(
                icon: "sparkles",
                tint: .orange,
                title: "What's New in ToddlerCam",
                description: "See newly added camera features and updates right in Parent Settings, and revisit past releases anytime."
            ),
        ]),
        WhatsNewRelease(version: "1.2.12", date: "November 2026", items: [
            WhatsNewItem(
                icon: "sun.max.fill",
                tint: .yellow,
                title: "Fresh Sunny Cam Icon",
                description: "A cheerful, sunny new app icon across iPhone, Apple Watch, Android, and Wear OS."
            ),
        ]),
        WhatsNewRelease(version: "1.2.11", date: "November 2026", items: [
            WhatsNewItem(
                icon: "rectangle.split.2x1.fill",
                tint: .blue,
                title: "Split-Screen Keepsake Layout",
                description: "Switch between Picture-in-Picture and Side-by-Side Split Screen in Parent Settings, with an optional Date & Watermark Ribbon and separate originals."
            ),
            WhatsNewItem(
                icon: "photo.on.rectangle.angled",
                tint: .green,
                title: "Dedicated ToddlerCam Album",
                description: "Photos and videos now save directly into a dedicated \"ToddlerCam\" album in Photos so every keepsake is easy to find."
            ),
            WhatsNewItem(
                icon: "video.fill",
                tint: .pink,
                title: "Dual Video with Audio",
                description: "Record dual-camera video clips with audio and smooth hardware-accelerated compositing."
            ),
        ]),
        WhatsNewRelease(version: "1.2.10", date: "November 2026", items: [
            WhatsNewItem(
                icon: "applewatch.radiowaves.left.and.right",
                tint: .indigo,
                title: "Android & Wear OS Support",
                description: "ToddlerCam is now available on Android phones and Wear OS watches with a wrist shutter, silly soundboard, face masks, and photo review."
            ),
        ]),
        WhatsNewRelease(version: "1.2.9", date: "October 2026", items: [
            WhatsNewItem(
                icon: "waveform",
                tint: .purple,
                title: "Siri, Shortcuts & Action Button",
                description: "Trigger the shutter, start recording, or play attention sounds from your watch via Siri, Shortcuts, or the Action Button."
            ),
        ]),
    ]

    /// Shown automatically once in Parent Settings after an update, not on a fresh install.
    public static var shouldShowAutomatically: Bool {
        let seen = UserDefaults.standard.string(forKey: lastSeenVersionKey)
        if seen == nil {
            markSeen()
            return false
        }
        return seen != currentVersion
    }

    public static func markSeen() {
        UserDefaults.standard.set(currentVersion, forKey: lastSeenVersionKey)
    }

    public init() {}

    public var body: some View {
        NavigationStack {
            List {
                ForEach(Self.releases) { release in
                    Section("\(release.version) · \(release.date)") {
                        ForEach(release.items) { item in
                            HStack(alignment: .top, spacing: 14) {
                                Image(systemName: item.icon)
                                    .font(.title2)
                                    .foregroundStyle(item.tint)
                                    .frame(width: 34)
                                    .accessibilityHidden(true)

                                VStack(alignment: .leading, spacing: 4) {
                                    Text(item.title)
                                        .font(.system(size: 16, weight: .bold, design: .rounded))
                                    Text(item.description)
                                        .font(.system(size: 14, weight: .regular, design: .rounded))
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
            }
            .navigationTitle("What's New")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                        .font(.system(size: 16, weight: .bold))
                }
            }
            .onAppear { Self.markSeen() }
        }
    }
}
