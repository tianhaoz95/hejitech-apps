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

    static let currentVersion = "1.11.2"
    static let lastSeenVersionKey = "last_seen_whats_new_version"

    static let releases: [ReleaseNotes] = [
        ReleaseNotes(version: "1.11.2", date: "December 2026", items: [
            WhatsNewItem(icon: "eyeglasses", title: "Clearer glasses pairing", description: "The Headway plugin's page in the Even app now points to Settings › Even G2 Glasses for your pairing code, and tells friends where to find this app on the App Store."),
        ]),
        ReleaseNotes(version: "1.11.1", date: "December 2026", items: [
            WhatsNewItem(icon: "arrow.triangle.2.circlepath", title: "A fresh build", description: "Nothing new to try on iPhone in this one: it's a new build, in step with the Android app's watch fix."),
        ]),
        ReleaseNotes(version: "1.11.0", date: "December 2026", items: [
            WhatsNewItem(icon: "eyeglasses", title: "Your next train on the glasses Dashboard", description: "Add Headway to your Even G2 Dashboard: when to leave for your next train, the ones after it and any delay or alert, without opening the glasses app. Open Headway on your glasses once after updating, then add the widget in the Even app."),
        ]),
        ReleaseNotes(version: "1.10.6", date: "December 2026", items: [
            WhatsNewItem(icon: "calendar.badge.clock", title: "Cleaner trip planner", description: "Fixed alignment and clipping in the Plan a Trip controls for stations, service day and time."),
        ]),
        ReleaseNotes(version: "1.10.5", date: "December 2026", items: [
            WhatsNewItem(icon: "arrow.triangle.2.circlepath", title: "A fresh build", description: "A fresh build of 1.10.4, with the full timetable planner and everything else as before."),
        ]),
        ReleaseNotes(version: "1.10.4", date: "December 2026", items: [
            WhatsNewItem(icon: "calendar.badge.clock", title: "Full timetable planner", description: "Plan a later trip with the full weekday and weekend Caltrain timetable, showing travel time, stops between stations and when a later train gets there sooner."),
        ]),
        ReleaseNotes(version: "1.10.3", date: "November 2026", items: [
            WhatsNewItem(icon: "checkmark.seal", title: "One Pro, everywhere", description: "Headway Pro now belongs to your account: buy it once, here or on the web, and it works on the web, this iPhone and your glasses wherever you sign in. Already have it? Sign in and it's there."),
        ]),
        ReleaseNotes(version: "1.10.2", date: "November 2026", items: [
            WhatsNewItem(icon: "sparkles", title: "A new Pro screen", description: "The Headway Pro screen is redesigned: it opens over a glimpse of the app, your plans in one list and one clear button for the one you pick."),
        ]),
        ReleaseNotes(version: "1.10.1", date: "November 2026", items: [
            WhatsNewItem(icon: "arrow.triangle.2.circlepath", title: "A fresh build", description: "Nothing new to try in this one: it's a new build of 1.10.0, with Siri, Shortcuts and everything else as before."),
        ]),
        ReleaseNotes(version: "1.10.0", date: "November 2026", items: [
            WhatsNewItem(icon: "mic.fill", title: "Ask Siri", description: "Say \"When's my next train in Headway\", \"Track my train with Headway\", \"Where's my train in Headway\" or \"Stop tracking in Headway\". Siri answers with live times, delays and when to leave. It works on your watch too."),
            WhatsNewItem(icon: "square.stack.3d.up.fill", title: "In the Shortcuts app", description: "Next Train, Track My Next Train, Where's My Train and Stop Tracking are actions you can build your own shortcuts and automations with."),
        ]),
        ReleaseNotes(version: "1.9.0", date: "November 2026", items: [
            WhatsNewItem(icon: "sparkles", title: "Let your assistant set up your commute", description: "Turn on Settings › Assistants › \"Let assistants change my commute\" and an assistant you've connected, like Claude, can change your stations, usual trains, how you get to the station, commute days and alerts. It's off unless you turn it on."),
            WhatsNewItem(icon: "arrow.uturn.backward", title: "Every change, and Undo", description: "Your iPhone tells you each time an assistant changes something, and Settings › Assistants lists every change in plain words with Undo."),
        ]),
        ReleaseNotes(version: "1.8.0", date: "November 2026", items: [
            WhatsNewItem(icon: "cloud.sun.rain.fill", title: "Your trains, in the weather", description: "The Trains tab now moves with the weather you're heading into: sun, clouds, fog, rain, storms or snow, by day or night. It follows whichever end of your ride has more going on."),
            WhatsNewItem(icon: "thermometer.medium", title: "Weather at a glance", description: "Beside your commute, a small badge shows the weather where you leave now and where you get off when your train gets there. The Weather tab is gone: everything you need is on the Trains tab."),
        ]),
        ReleaseNotes(version: "1.7.0", date: "November 2026", items: [
            WhatsNewItem(icon: "cloud.sun.fill", title: "Weather at your stations", description: "The Trains tab shows the weather where you leave now and where you get off when your train gets there, and tells you when to bring an umbrella or a layer. The new Weather tab has every Caltrain station, your stations first, with the next hours and any weather alerts."),
            WhatsNewItem(icon: "building.columns", title: "From the National Weather Service", description: "Forecasts come from the National Weather Service and are refreshed every two hours."),
        ]),
        ReleaseNotes(version: "1.6.0", date: "November 2026", items: [
            WhatsNewItem(icon: "checkmark.seal", title: "Headway Pro", description: "Headway is now free to download: try everything for a week, then keep it with Headway Pro, yearly or once for life. Manage it, or restore a purchase, in Settings."),
        ]),
        ReleaseNotes(version: "1.5.1", date: "November 2026", items: [
            WhatsNewItem(icon: "mappin.and.ellipse", title: "Already at the station", description: "Standing on the platform counts as being at the station now, so leave-by times no longer add a walk or drive (or parking minutes) you don't need. The card says \"At\" your station instead."),
        ]),
        ReleaseNotes(version: "1.5.0", date: "November 2026", items: [
            WhatsNewItem(icon: "ipad", title: "Headway on iPad", description: "Headway now runs on iPad, in any orientation: your trains, commute, family and settings, kept to a comfortable reading width."),
            WhatsNewItem(icon: "rectangle.portrait.on.rectangle.portrait", title: "Made for iPhone Duo", description: "Unfold iPhone Duo and Headway uses the whole inner display, with the tabs down the side."),
        ]),
        ReleaseNotes(version: "1.4.3", date: "November 2026", items: [
            WhatsNewItem(icon: "figure.walk", title: "Leave now", description: "When it's time to go, the card says \"Leave now\" instead of \"Leave in now\"."),
        ]),
        ReleaseNotes(version: "1.4.2", date: "November 2026", items: [
            WhatsNewItem(icon: "arrow.triangle.2.circlepath", title: "A fresh build", description: "Nothing new to try in this one: it's a new build of 1.4.1, with Glasses still in Settings under Devices."),
        ]),
        ReleaseNotes(version: "1.4.1", date: "November 2026", items: [
            WhatsNewItem(icon: "gearshape", title: "Glasses moved into Settings", description: "Even G2 smart glasses pairing and R1 ring controls now live in Settings under Devices, keeping the main tab bar focused on your trains, commute and family."),
        ]),
        ReleaseNotes(version: "1.4.0", date: "November 2026", items: [
            WhatsNewItem(icon: "iphone.and.arrow.forward", title: "Headway on Android, in full", description: "The Android app now signs in with Google to the same account and does what this one does: when to leave, every commute and alert choice, family follows, live ETA sharing and alerts on the phone. Family members on Android are told about your train the same way."),
        ]),
        ReleaseNotes(version: "1.3.0", date: "November 2026", items: [
            WhatsNewItem(icon: "checkmark.circle.fill", title: "Quiet once your commute is done", description: "When your location shows you got off at your commute's stop, Headway stops that leg's delay, cancellation and leave-now alerts for the rest of the day. The Trains tab tells you, with a button to keep them coming that day. Switch it off in Settings under iPhone alerts."),
            WhatsNewItem(icon: "mappin.and.ellipse", title: "Your stop, already picked", description: "On a train, the card's button now shows where you get off, set to your commute's stop wherever you boarded. Tap it only when you're getting off somewhere else this once."),
        ]),
        ReleaseNotes(version: "1.2.2", date: "November 2026", items: [
            WhatsNewItem(icon: "tram.fill", title: "No leave-by card on the train", description: "Once the train you're tracking has left your station, the Trains tab and your glasses stop telling you when to leave and how long the trip to the station takes."),
        ]),
        ReleaseNotes(version: "1.2.1", date: "November 2026", items: [
            WhatsNewItem(icon: "clock.badge.checkmark", title: "No more \"+1,440 min\" trains", description: "A train Headway found you riding could show as a whole day late, because yesterday's run of the same train picked up today's live update. Live times now only ever apply to today's run."),
        ]),
        ReleaseNotes(version: "1.2.0", date: "November 2026", items: [
            WhatsNewItem(icon: "person.2.fill", title: "Family groups", description: "Create a family group in the new Family tab and invite up to 7 people by email. Each person sees the others' trains, when someone's usual train is late, and statuses like Running late, but only what each of them chooses to share."),
            WhatsNewItem(icon: "hand.raised.fill", title: "You choose what you share, and with whom", description: "Nothing is shared until you turn it on: the trains you track, rides Headway detects, your usual train running late, or your status. Pick who sees each one, and see who follows it. Your location is never shared."),
            WhatsNewItem(icon: "bell.badge.fill", title: "Follow the people you care about", description: "Choose what you're told about each person: when they get on a train, it's late or arrives, or they set a status. Turn on Lock Screen to see their train on your Lock Screen and in the Dynamic Island until it arrives."),
        ]),
        ReleaseNotes(version: "1.1.3", date: "November 2026", items: [
            WhatsNewItem(icon: "clock.badge", title: "Two numbers on the small round complication", description: "The small round watch face complication now shows minutes until your train leaves on top, and minutes for you to get to the station below, green while you have time to spare and orange when you need to hurry."),
        ]),
        ReleaseNotes(version: "1.1.2", date: "November 2026", items: [
            WhatsNewItem(icon: "applewatch.watchface", title: "Dual Train & Station ETAs on Watch Face", description: "Watch face complications now show both the train departure time and your personal arrival ETA at the station, with walk minutes and spare buffer."),
        ]),
        ReleaseNotes(version: "1.1.1", date: "November 2026", items: [
            WhatsNewItem(icon: "calendar", title: "Clearer alert days", description: "The days on the Commute tab now sit with your alerts, because that's all they set: which days commute alerts come. The switch to your evening trains happens every day."),
            WhatsNewItem(icon: "square.and.arrow.up", title: "Sharing your ETA keeps tracking", description: "Tapping Share live ETA no longer also stops tracking your train, and the link you send opens your live ETA again."),
            WhatsNewItem(icon: "iphone.radiowaves.left.and.right", title: "Live Activity comes back", description: "Tracking a train again after you stopped now brings its Live Activity back to your Lock Screen and Dynamic Island."),
            WhatsNewItem(icon: "textformat.size", title: "Times on one line", description: "Departure and arrival times on the board and your watch no longer break across two lines; a later time only shows the old one crossed out when the minute really changed."),
        ]),
        ReleaseNotes(version: "1.1.0", date: "November 2026", items: [
            WhatsNewItem(icon: "bicycle", title: "Bike, e-bike or e-scooter to the station", description: "Choose how you get to the station for each commute leg: walk, bike, e-bike, e-scooter or drive. With Location on, leave-by times and spare minutes use that speed, on your glasses too."),
            WhatsNewItem(icon: "arrow.up.arrow.down", title: "Your watch follows your commute", description: "The watch app and watch face now switch to the trip home in the afternoon and back in the morning on their own. A flip lasts two hours, then your commute direction is back, on your iPhone too."),
        ]),
        ReleaseNotes(version: "1.0.0", date: "November 2026", items: [
            WhatsNewItem(icon: "tram.fill", title: "A card for when you're on the train", description: "Once your location shows you riding, Headway shows your next stop, when you arrive and how many stops are left. Choose in Settings whether it just shows the card, also starts tracking, or also works with the app closed. On your watch and glasses too."),
            WhatsNewItem(icon: "clock.badge.exclamationmark", title: "Late trains stay on the board", description: "A train stays listed until 5 minutes after its time at your station, marked Due or May have left, because real trains are often a few minutes behind."),
            WhatsNewItem(icon: "bell.badge", title: "Priority alerts", description: "Alerts now go by whether they affect you: your direction, inside your watch window. A 2 pm delay or one the other way stays quiet. Choose Priority and quiet in Settings to get those too, without a sound."),
            WhatsNewItem(icon: "party.popper.fill", title: "Headway 1.0", description: "The first App Store release. Live Caltrain departures with leave-by times, delay and cancellation alerts, Lock Screen and Home Screen widgets, your watch and Even G2 glasses, all from one commute you set once."),
            WhatsNewItem(icon: "tram.fill", title: "Tidier train rows", description: "A train's status, stops and the Faster mark stay on one line instead of wrapping."),
        ]),
        ReleaseNotes(version: "0.2.9", date: "October 2026", items: [
            WhatsNewItem(icon: "arrow.clockwise", title: "Sign in with email for issued accounts", description: "Accounts Headway hands out can now sign in with email, and loading right after you sign in is more reliable."),
        ]),
        ReleaseNotes(version: "0.2.8", date: "October 2026", items: [
            WhatsNewItem(icon: "location.fill", title: "Leave-by times from where you are", description: "Turn on Location in Settings and Headway estimates your walk or drive to the station from where you are, then shows when to leave and how many minutes you'll have to spare. Choose walk or drive for each commute leg. Your location is never stored."),
            WhatsNewItem(icon: "eyeglasses", title: "Trip estimate on your glasses", description: "Allow location for the glasses app and its leave hint uses the same walk or drive estimate."),
        ]),
        ReleaseNotes(version: "0.2.7", date: "October 2026", items: [
            WhatsNewItem(icon: "square.grid.2x2.fill", title: "Home Screen & Lock Screen widgets", description: "Add the Next trains widget to see live departures and countdowns at a glance. Pick your stations, and it flips to the trip back in the afternoon."),
            WhatsNewItem(icon: "pin.fill", title: "Pin trains to your Lock Screen", description: "On the Trains tab, choose Pin to Lock Screen to keep the next three trains, with live countdowns and delays, on your Lock Screen and in the Dynamic Island."),
            WhatsNewItem(icon: "figure.walk", title: "Leave-in minutes on your watch face", description: "Watch face complications now count down whole minutes until you need to leave for the nearest train you can still catch, sized to fit without icons or seconds."),
        ]),
        ReleaseNotes(version: "0.2.6", date: "October 2026", items: [
            WhatsNewItem(icon: "figure.walk", title: "Live leave countdown on watch face", description: "Fixed live departure tracking on Apple Watch complications so your watch face always shows live countdown minutes to walk out the door."),
        ]),
        ReleaseNotes(version: "0.2.4", date: "October 2026", items: [
            WhatsNewItem(icon: "tag.fill", title: "Clean departure badges", description: "First-to-arrive and shortest-ride badges now display on separate rows without cramped multi-line text breaking."),
        ]),
        ReleaseNotes(version: "0.2.3", date: "October 2026", items: [
            WhatsNewItem(icon: "applewatch.watchface", title: "Apple Watch face complications", description: "Glance at your watch face for a live 'Leave in X' countdown to your next Caltrain, departure times, and destination arrival status on Modular, Infograph, and Ultra watch faces."),
        ]),
        ReleaseNotes(version: "0.2.2", date: "October 2026", items: [
            WhatsNewItem(icon: "slider.horizontal.3", title: "Trains tab polish", description: "Aligned filter controls, edge-to-edge status cards matching schedule width, and fully rounded departures card corners."),
        ]),
        ReleaseNotes(version: "0.2.1", date: "October 2026", items: [
            WhatsNewItem(icon: "eyeglasses", title: "Even G2 glasses HUD labels & ETA", description: "Clear column headers (TRN, TYPE, DEP, ETA, STAT, IN), explicit Express (EXP) / Limited (LTD) / Local (LOC) service types, and destination arrival ETAs on your Even G2 glasses."),
        ]),
        ReleaseNotes(version: "0.2.0", date: "October 2026", items: [
            WhatsNewItem(icon: "square.and.arrow.up", title: "Share my live ETA", description: "Send friends or family an ephemeral link to follow your train live on the web with arrival countdowns, stop timeline, and delay updates. Link revokes automatically when you arrive or untrack."),
            WhatsNewItem(icon: "bolt.badge.clock.fill", title: "Wait for the express", description: "Spot when a later-departing express train arrives at your stop sooner. See arrival insights directly on the board and get a heads-up push before taking a delayed local."),
            WhatsNewItem(icon: "figure.walk", title: "Catch it: leave-by times", description: "Know exactly when to walk out the door. Headway subtracts your walk from live delays, highlights the best train to leave for, and warns when a train needs a run."),
            WhatsNewItem(icon: "dot.radiowaves.left.and.right", title: "Lock Screen Live Activity", description: "Follow your tracked train right on your Lock Screen and in the Dynamic Island with live arrival times, countdowns, and upcoming stops."),
        ]),
        ReleaseNotes(version: "0.1.2", date: "October 2026", items: [
            WhatsNewItem(icon: "applewatch", title: "Watch companion app", description: "Glance at Caltrain departures, live countdowns, and delays from your wrist. Tap to track your train, flip direction, or filter for express trips."),
            WhatsNewItem(icon: "bolt.fill", title: "Express train preferences", description: "Choose to only take express trains or prefer faster express departures in your commute settings and directly on the departures board."),
            WhatsNewItem(icon: "tag.fill", title: "Prominent express train badges", description: "Caltrain Express trains now stand out with high-visibility badges and faster trip indicators across the iPhone app, web board, and glasses HUD."),
        ]),
        ReleaseNotes(version: "0.1.1", date: "October 2026", items: [
            WhatsNewItem(icon: "globe", title: "Refined web commute & board UI", description: "Redesigned web settings with morning/evening toggles, quick route mirroring, interactive weekday pills, structured alert controls, and an upgraded departure board and G2 waveguide preview."),
        ]),
        ReleaseNotes(version: "0.1.0", date: "October 2026", items: [
            WhatsNewItem(icon: "tram.fill", title: "Your commute, live", description: "Save a morning and an evening pair of stations. Headway opens on the right one for the time of day, with live delays from Caltrain's feed."),
            WhatsNewItem(icon: "eyeglasses", title: "On your Even G2", description: "Pair the Headway plugin with a code. Swipe the R1 ring through the next trains, tap to flip direction, hold to track a train."),
            WhatsNewItem(icon: "bell.badge.fill", title: "Alerts that matter", description: "Delays, cancellations, Caltrain service alerts, a leave-now reminder for your usual train, and a heads-up minutes before your stop."),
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
