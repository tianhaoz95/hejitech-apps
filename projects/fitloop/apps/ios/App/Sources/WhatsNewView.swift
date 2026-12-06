import SwiftUI

/// The in-app release notes, shown once after an update and from Settings → What's New. Every
/// release adds an entry at the top of `releases` and sets `currentVersion` to it (release.env's
/// release_check refuses to cut a version What's New doesn't describe).
struct WhatsNewItem: Identifiable {
    let id = UUID()
    let icon: String
    let title: String
    let description: String
}

struct ReleaseNotes: Identifiable {
    let version: String
    let date: String
    let items: [WhatsNewItem]
    var id: String { version }
}

struct WhatsNewView: View {
    @Environment(\.dismiss) private var dismiss

    static let currentVersion = "1.5.0"
    static let lastSeenVersionKey = "last_seen_whats_new_version"

    static let releases: [ReleaseNotes] = [
        ReleaseNotes(version: "1.5.0", date: "December 2026", items: [
            WhatsNewItem(icon: "eyeglasses", title: "Today on your glasses Dashboard", description: "Add FitLoop to your Even G2 Dashboard: today's progress, your next exercise and meal, and food against your targets, without opening the glasses app. Open FitLoop on your glasses once after updating, then add the widget in the Even app."),
        ]),
        ReleaseNotes(version: "1.4.0", date: "November 2026", items: [
            WhatsNewItem(icon: "square.grid.2x2", title: "Today on your Home Screen", description: "Add the FitLoop widget to see today's workout and meals at a glance, and what's up next."),
            WhatsNewItem(icon: "scalemass", title: "Pounds or kilograms", description: "Pick metric or imperial in Settings and your weight, waist and daily targets show in the units you use, here and on the web."),
            WhatsNewItem(icon: "arrow.triangle.swap", title: "Swap an exercise", description: "When your plan offers an alternative, switch to it from the workout without changing the rest of the day."),
            WhatsNewItem(icon: "timer", title: "Rest timer alerts", description: "When a rest ends while FitLoop is in the background, a notification tells you it's time for the next set."),
        ]),
        ReleaseNotes(version: "1.3.0", date: "November 2026", items: [
            WhatsNewItem(icon: "lock.iphone", title: "Your workout on the Lock Screen", description: "While a workout is open, the exercise, your set, the rest timer and your heart rate stay on the Lock Screen and in the Dynamic Island. Tap Set done there without opening FitLoop."),
            WhatsNewItem(icon: "waveform", title: "Siri and Shortcuts", description: "Say \"Start my FitLoop workout\", \"Log a meal in FitLoop\", \"Tell my FitLoop coach\" or \"What's left today in FitLoop\". They're in Shortcuts and Spotlight too, and you can put one on the Action button."),
            WhatsNewItem(icon: "heart.text.square", title: "Workouts in Health, as what they were", description: "Workouts your watch runs are saved to Health as strength, cardio, mobility or intervals, with heart rate, energy, the plan's title and a marker for every set. Without a watch, your iPhone saves them. Turn it off in Settings."),
            WhatsNewItem(icon: "chart.line.uptrend.xyaxis", title: "A coach that sees your trend", description: "Your agent can now see your weeks side by side (completion, volume, effort, heart rate and top loads) and change one day of your plan without rewriting the rest. Every change still comes with a note."),
            WhatsNewItem(icon: "checkmark.seal", title: "One Pro, everywhere", description: "FitLoop Pro now belongs to your account: buy it once, here or on the web, and it works on the web, this iPhone and your glasses wherever you sign in. Already have it? Sign in and it's there."),
        ]),
        ReleaseNotes(version: "1.2.1", date: "November 2026", items: [
            WhatsNewItem(icon: "sparkles", title: "A new Pro screen", description: "The FitLoop Pro screen is redesigned: it opens over a glimpse of the app, your plans in one list and one clear button for the one you pick."),
        ]),
        ReleaseNotes(version: "1.2.0", date: "November 2026", items: [
            WhatsNewItem(icon: "checkmark.seal", title: "FitLoop Pro", description: "FitLoop is now free to download: try everything for a week, then keep it with FitLoop Pro, yearly or once for life. Manage it, or restore a purchase, in Settings."),
        ]),
        ReleaseNotes(version: "1.1.0", date: "November 2026", items: [
            WhatsNewItem(icon: "ipad", title: "FitLoop on iPad", description: "FitLoop now runs on iPad, in any orientation, with your day, plan and progress kept to a comfortable reading width."),
            WhatsNewItem(icon: "rectangle.portrait.on.rectangle.portrait", title: "Made for iPhone Duo", description: "Unfold iPhone Duo and FitLoop uses the whole inner display, with the tabs down the side."),
        ]),
        ReleaseNotes(version: "1.0.0", date: "October 2026", items: [
            WhatsNewItem(icon: "party.popper.fill", title: "FitLoop 1.0", description: "The first App Store release. Your own AI agent writes your workouts and meals; follow them set by set on your iPhone, your watch and Even G2 glasses, check in as you go and leave notes your agent reads."),
            WhatsNewItem(icon: "scalemass.fill", title: "Clearer vitals entry", description: "Progress → Vitals shows the full name of the measure you're adding, such as Weight (kg)."),
        ]),
        ReleaseNotes(version: "0.1.8", date: "October 2026", items: [
            WhatsNewItem(icon: "arrow.clockwise", title: "Sign in with email for issued accounts", description: "Accounts FitLoop hands out can now sign in with email, and loading right after you sign in is more reliable."),
        ]),
        ReleaseNotes(version: "0.1.7", date: "October 2026", items: [
            WhatsNewItem(icon: "applewatch.watchface", title: "Today's progress on your watch face", description: "Add the FitLoop complication to see how much of today's plan you've done, with workouts and meals checked off. Tap it to open FitLoop on your watch."),
        ]),
        ReleaseNotes(version: "0.1.6", date: "October 2026", items: [
            WhatsNewItem(icon: "arrow.up.doc.fill", title: "FitLoop-hosted exercise GIFs", description: "Coaching agents can now upload and host exercise demonstration GIFs directly on FitLoop with permanent edge caching and CORS."),
            WhatsNewItem(icon: "list.bullet", title: "Resilient workout steps", description: "Movement steps and cues display gracefully even without an animated demonstration GIF, and with clean step numbering."),
        ]),
        ReleaseNotes(version: "0.1.5", date: "October 2026", items: [
            WhatsNewItem(icon: "eyeglasses", title: "Even G2 on-glasses GIFs", description: "Watch exercise animation GIFs directly on your Even G2 glasses waveguide display alongside step cues."),
            WhatsNewItem(icon: "globe", title: "Web workout GIFs", description: "Animated workout exercise demonstration GIFs now display seamlessly in the FitLoop web app."),
        ]),
        ReleaseNotes(version: "0.1.4", date: "October 2026", items: [
            WhatsNewItem(icon: "play.rectangle.fill", title: "High-resolution animated GIF demos", description: "Follow exercises with smooth, high-resolution demonstration GIFs directly in the workout player, with step-by-step cues and manual or auto-stepping."),
            WhatsNewItem(icon: "eyeglasses", title: "Paced Even G2 instructions", description: "Step through comfortable, paced form cues on your Even G2 glasses at a relaxed rhythm so instructions never flash through too fast."),
        ]),
        ReleaseNotes(version: "0.1.3", date: "October 2026", items: [
            WhatsNewItem(icon: "figure.walk.motion", title: "Animated workout instructions", description: "Follow exercises with animated ASCII form keyframes designed by your agent for both your phone and Even G2 glasses."),
            WhatsNewItem(icon: "eyeglasses", title: "Even G2 How-to & Demo", description: "Step through exercise motion frames on your Even G2 glasses or let them cycle at a steady pace to learn the form."),
        ]),
        ReleaseNotes(version: "0.1.2", date: "October 2026", items: [
            WhatsNewItem(icon: "doc.on.doc", title: "One-tap MCP & token copy", description: "Copy your FitLoop MCP server URL and personal agent tokens with one click in Settings."),
        ]),
        ReleaseNotes(version: "0.1.1", date: "October 2026", items: [
            WhatsNewItem(icon: "person.wave.2", title: "Your agent interviews you", description: "No intake forms to fill out first: connect your agent over MCP and it interviews you for your goals, limits, equipment, schedule and diet, saving them to your profile."),
            WhatsNewItem(icon: "heart.text.square", title: "Clearer health & safety notes", description: "Explicit Apple Health sharing disclosures, Terms and Privacy links, and immediate safety reminders when logging pain."),
        ]),
        ReleaseNotes(version: "0.1.0", date: "October 2026", items: [
            WhatsNewItem(icon: "sparkles", title: "Your agent writes the plan", description: "Connect Claude or any MCP agent: it builds your workouts and meals around your goals, time and limits, and publishes them here."),
            WhatsNewItem(icon: "figure.strengthtraining.traditional", title: "Follow it set by set", description: "A workout player with rest timers and how-to cues, heart rate from your Apple Watch, and the same on your Even G2."),
            WhatsNewItem(icon: "bubble.left.and.text.bubble.right", title: "Tell your agent, right then", description: "Too hard, knee hurt, still hungry: leave a note on any workout or meal. Your agent reads it and replies."),
            WhatsNewItem(icon: "switch.2", title: "Your data, your switches", description: "Live heart rate, Apple Health, manual entries and progress photos are each optional, and so is what your agent sees."),
        ]),
    ]

    /// After an update, not on a fresh install's first sign-in.
    static var shouldShowAutomatically: Bool {
        let seen = UserDefaults.standard.string(forKey: lastSeenVersionKey)
        if seen == nil { markSeen(); return false }
        return seen != currentVersion
    }

    static func markSeen() {
        UserDefaults.standard.set(currentVersion, forKey: lastSeenVersionKey)
    }

    var body: some View {
        NavigationStack {
            List {
                ForEach(Self.releases) { r in
                    Section("\(r.version) · \(r.date)") {
                        ForEach(r.items) { item in
                            HStack(alignment: .top, spacing: 14) {
                                Image(systemName: item.icon).font(.title2).foregroundStyle(Color.accentColor).frame(width: 34)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(item.title).font(.headline)
                                    Text(item.description).font(.subheadline).foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
            }
            .navigationTitle("What's New")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
    }
}
