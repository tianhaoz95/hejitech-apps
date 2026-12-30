import SwiftUI

/// The in-app release notes for TinyTouch, shown once after an update and from the Parent Dashboard.
/// Every release adds an entry at the top of `releases` and sets `currentVersion` to it
/// (`release.env`'s `release_check` refuses to cut a version What's New doesn't describe).
struct WhatsNewItem: Identifiable {
    let id = UUID()
    let icon: String
    let tint: Color
    let title: String
    let description: String
}

struct WhatsNewRelease: Identifiable {
    let version: String
    let date: String
    let items: [WhatsNewItem]
    var id: String { version }
}

struct WhatsNewView: View {
    @Environment(\.dismiss) private var dismiss

    static let currentVersion = "1.5.12"
    static let lastSeenVersionKey = "last_seen_whats_new_version"

    static let releases: [WhatsNewRelease] = [
        WhatsNewRelease(version: "1.5.12", date: "December 2026", items: [
            WhatsNewItem(
                icon: "sparkles",
                tint: .purple,
                title: "Watch Menu Polish",
                description: "The Android watch's parent menu now shows a scrollbar while you scroll it. Nothing changes on iPhone."
            ),
        ]),
        WhatsNewRelease(version: "1.5.11", date: "December 2026", items: [
            WhatsNewItem(
                icon: "paperplane.fill",
                tint: .purple,
                title: "Parent Feedback Delivery",
                description: "Feedback sent from Parent Settings now goes to our new feedback service, so your notes keep reaching us."
            ),
        ]),
        WhatsNewRelease(version: "1.5.10", date: "November 2026", items: [
            WhatsNewItem(
                icon: "sparkles",
                tint: .purple,
                title: "What's New in TinyTouch",
                description: "See newly added features and improvements right after an update, and revisit release history anytime from TinyTouch Remote."
            ),
        ]),
        WhatsNewRelease(version: "1.5.9", date: "November 2026", items: [
            WhatsNewItem(
                icon: "star.bubble.fill",
                tint: .pink,
                title: "Fresh Soft Star Bubble Icon",
                description: "A warmer, brighter new app icon across iPhone, Apple Watch, Android, and Wear OS."
            ),
        ]),
        WhatsNewRelease(version: "1.5.8", date: "November 2026", items: [
            WhatsNewItem(
                icon: "leaf.fill",
                tint: .teal,
                title: "Low-Stimulation Polish",
                description: "Softer colors, calmer animations, and gentler pacing across Bubble Pop, Animal Friends, Sound Garden, Magic Sparkles, and Sleepy Moon."
            ),
            WhatsNewItem(
                icon: "speaker.wave.2.fill",
                tint: .cyan,
                title: "Synced Watch Volume",
                description: "Pick Quiet, Normal, or Loud right from your iPhone to adjust watch loudness without touching the Digital Crown."
            ),
            WhatsNewItem(
                icon: "timer",
                tint: .blue,
                title: "Live Play Timer & Stronger Lockdown",
                description: "Track remaining play time live on your phone and keep toddlers safely inside the game with improved edge-touch lockdown."
            ),
        ]),
        WhatsNewRelease(version: "1.5.7", date: "November 2026", items: [
            WhatsNewItem(
                icon: "applewatch.radiowaves.left.and.right",
                tint: .indigo,
                title: "Android & Wear OS Companion",
                description: "TinyTouch now also runs on Android phones and Wear OS watches with all 5 sensory games, the 3-second Parent Shield, and live wrist sync."
            ),
        ]),
        WhatsNewRelease(version: "1.5.6", date: "October 2026", items: [
            WhatsNewItem(
                icon: "waveform",
                tint: .orange,
                title: "Siri, Shortcuts & Action Button",
                description: "Launch TinyTouch or start Sleepy Moon hands-free with Siri (\"Play TinyTouch\"), Shortcuts, Smart Stack widgets, or the watch Action Button."
            ),
        ]),
        WhatsNewRelease(version: "1.5.5", date: "October 2026", items: [
            WhatsNewItem(
                icon: "checkmark.shield.fill",
                tint: .green,
                title: "Watch Settings Stay Synced",
                description: "Changes made on your watch's Parent Menu now stick reliably and stay in sync with your iPhone."
            ),
        ]),
    ]

    /// Shown automatically once after an update, not on a fresh install.
    static var shouldShowAutomatically: Bool {
        let seen = UserDefaults.standard.string(forKey: lastSeenVersionKey)
        if seen == nil {
            markSeen()
            return false
        }
        return seen != currentVersion
    }

    static func markSeen() {
        UserDefaults.standard.set(currentVersion, forKey: lastSeenVersionKey)
    }

    var body: some View {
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
                                        .font(.headline)
                                    Text(item.description)
                                        .font(.subheadline)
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
                }
            }
            .onAppear { Self.markSeen() }
        }
    }
}
