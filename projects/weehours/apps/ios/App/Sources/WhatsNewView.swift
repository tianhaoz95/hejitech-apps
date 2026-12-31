import SwiftUI

/// The in-app release notes, shown once after an update and from Settings → About. Every release
/// adds an entry at the top of `releases` and sets `currentVersion` to it (release.env's
/// release_check refuses to cut a version What's New doesn't describe). See CLAUDE.md.
enum WhatsNewItemKind: String {
    case feature = "Feature"
    case improvement = "Improvement"
    case fix = "Bug Fix"
}

struct WhatsNewItem: Identifiable {
    let id = UUID()
    let icon: String
    let tint: Color
    let title: String
    let description: String
    var kind: WhatsNewItemKind = .feature
    var detailedDescription: String? = nil
    var highlights: [String]? = nil
}

struct ReleaseHistoryItem: Identifiable {
    let version: String
    let date: String
    let tagline: String
    let features: [WhatsNewItem]
    var improvementsAndFixes: [WhatsNewItem] = []
    var id: String { version }
}

struct WhatsNewView: View {
    @Environment(\.dismiss) private var dismiss

    static let currentVersion = "1.2.36"
    static let lastSeenVersionKey = "last_seen_whats_new_version"

    /// After an update, not on a fresh install: `markSeen()` runs during sign-in and setup.
    static var shouldShowAutomatically: Bool {
        UserDefaults.standard.string(forKey: lastSeenVersionKey) != currentVersion
    }

    static func markSeen() {
        UserDefaults.standard.set(currentVersion, forKey: lastSeenVersionKey)
    }

    static let releases: [ReleaseHistoryItem] = [
        ReleaseHistoryItem(
            version: "1.2.36",
            date: "December 2026",
            tagline: "Help shape Wee Hours",
            features: [
                WhatsNewItem(
                    icon: "testtube.2",
                    tint: Theme.accent,
                    title: "Share how you use the app",
                    description: "For invited testers of the beta. In Settings → Beta testing, enter your code and turn on either level: an activity trace (what you tap and how long things take, without pictures or text), or screen videos, which you start and check yourself or leave on Always record. Both are off until you turn them on, and a red dot shows whenever something is being recorded.",
                    kind: .feature
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.35",
            date: "December 2026",
            tagline: "Timeline summary fix",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "bolt.heart.fill",
                    tint: .red,
                    title: "Cluster feeding no longer covers the totals",
                    description: "In the Timeline's day summary, the cluster feeding line could be drawn on top of the diaper count when the totals wrapped onto a third row. It now sits below them.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.34",
            date: "December 2026",
            tagline: "Finish a bottle in one tap",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "waterbottle.fill",
                    tint: Theme.feed,
                    title: "Finish a bottle in one tap",
                    description: "Finish bottle opens straight to when it ended and how much went down, already set to now and the whole bottle. Tap Log, or change the time or amount first; ¼, ½ and ¾ fill in the amount for you.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.33",
            date: "December 2026",
            tagline: "A slimmer status row",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "rectangle.split.3x1.fill",
                    tint: Theme.feed,
                    title: "A slimmer status row",
                    description: "Now's status is one compact row: how long since the last feed (with a bar toward the next one), the side to start on, and the last diaper. It takes less room than the old line, so the buttons sit higher.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.32",
            date: "December 2026",
            tagline: "Status at a glance",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "square.grid.2x2.fill",
                    tint: Theme.feed,
                    title: "Status at a glance",
                    description: "Now shows the last feed, the side to start on, the last diaper and sleep as big tiles instead of one line. The feed tile fills toward the next feed and says when it's due, turning orange once it's time.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.31",
            date: "December 2026",
            tagline: "Simple mode, easier to see",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "textformat.size",
                    tint: Theme.accent,
                    title: "Bigger simple mode",
                    description: "Simple mode's buttons now show a large icon over a large word, with a blue drop for wet and a brown dot for dirty. The child's name, the last feed and diaper times, and the confirmation are all much bigger.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.30",
            date: "December 2026",
            tagline: "Simple mode for grandparents",
            features: [
                WhatsNewItem(
                    icon: "square.grid.2x2.fill",
                    tint: Theme.accent,
                    title: "Simple mode",
                    description: "Settings → Simple mode turns this phone into four huge buttons: Bottle, Wet, Dirty and Wet + dirty, with nothing else to tap into by mistake. Leaving it takes a PIN you choose: hold Parent at the bottom for 2 seconds. On iPhone, Android and the web.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "waterbottle.fill",
                    tint: Theme.feed,
                    title: "One-tap bottles, fixed later",
                    description: "In simple mode a bottle is one tap: a finished feed ending now, as long as your recent bottles. It waits under Needs details on Now so you can say how much went down, and you can change its times on the Timeline.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.29",
            date: "December 2026",
            tagline: "The shift summary button works",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "list.clipboard",
                    tint: Theme.accent,
                    title: "Shift summary opens every time",
                    description: "The clipboard button on Now opens the shift summary in its own sheet, wherever the card sits on Now. With nobody on duty it shows the last shift that ended.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.28",
            date: "December 2026",
            tagline: "Finish when it really ended",
            features: [
                WhatsNewItem(
                    icon: "clock.badge.checkmark",
                    tint: Theme.accent,
                    title: "Choose when a feed ended",
                    description: "Tap Finish nursing and pick Now, a few minutes ago or an exact time; it can't be before the feed started. Finish bottle can take a time too. On iPhone, Android and the web.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "drop.fill",
                    tint: Theme.feed,
                    title: "Finish a bottle in exact ml",
                    description: "Finish bottle → Exact amount (ml) logs exactly how much they drank instead of a fraction, at now or the time you choose.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.27",
            date: "December 2026",
            tagline: "Richer Even G2 Dashboard Widget",
            features: [
                WhatsNewItem(
                    icon: "eyeglasses",
                    tint: Theme.accent,
                    title: "Upgraded Even G2 Dashboard Widget",
                    description: "See the last feed while sleeping, wake windows when awake, bottle volumes, active nursing side, ongoing timers, quiet feed and diaper due nudges, twin-friendly cards, and expecting-parent movement status right on your G2 Dashboard — refreshing every minute."
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "person.badge.clock",
                    tint: Theme.accent,
                    title: "Caregiver names on the G2 Dashboard",
                    description: "Fixed duty status on the glasses Dashboard Widget to show the on-duty caregiver's name instead of an internal ID.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.26",
            date: "December 2026",
            tagline: "Easier AI agent setup and renaming",
            features: [
                WhatsNewItem(
                    icon: "doc.on.doc",
                    tint: Theme.accent,
                    title: "Copy the MCP server address in one tap",
                    description: "In Settings → AI agents (and on your web account page), tap Copy next to the MCP Server URL to paste it straight into Claude, ChatGPT or another MCP client."
                ),
                WhatsNewItem(
                    icon: "pencil",
                    tint: Theme.accent,
                    title: "Rename connected AI agents",
                    description: "Give each connected OAuth agent or personal access token a clear name across iPhone, Android and the web, and view or disconnect OAuth agents right from the app."
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.25",
            date: "December 2026",
            tagline: "Zoom into the day",
            features: [
                WhatsNewItem(
                    icon: "plus.magnifyingglass",
                    tint: Theme.accent,
                    title: "Pinch to zoom Today vs yesterday",
                    description: "Spread two fingers on the day ribbons to zoom in, down to minutes; slide one finger to move along the day. Both days zoom together so they stay lined up, the times underneath follow, and Reset zoom goes back to the whole day. On iPhone and Android.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.24",
            date: "December 2026",
            tagline: "Left and right at a glance",
            features: [
                WhatsNewItem(
                    icon: "chart.bar.xaxis",
                    tint: Theme.accent,
                    title: "See each feed's left and right",
                    description: "Every nursing feed on the Timeline has a line under it in the sides' colors, left orange and right rose, each stretch in order and as long as it lasted. On iPhone, Android and the web.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.23",
            date: "December 2026",
            tagline: "Every part of a feed",
            features: [
                WhatsNewItem(
                    icon: "clock.arrow.circlepath",
                    tint: Theme.accent,
                    title: "Change when a nursing feed started and finished",
                    description: "Open any part of a nursing feed on the Timeline and change everything about it: when it started and on which side, each switch, and when it finished. Switches stay between the start and the finish. On iPhone, Android and the web.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.22",
            date: "December 2026",
            tagline: "Fix the sides later",
            features: [
                WhatsNewItem(
                    icon: "arrow.left.arrow.right",
                    tint: Theme.accent,
                    title: "Change a nursing feed's sides",
                    description: "Open any nursing feed on the Timeline to change which side it started on, switch sides at a different time, add a switch you forgot or remove one you didn't mean. On iPhone and Android.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.21",
            date: "December 2026",
            tagline: "Each side's time",
            features: [
                WhatsNewItem(
                    icon: "timer",
                    tint: Theme.accent,
                    title: "Minutes on each side",
                    description: "A nursing entry on the Timeline now shows how long on the left and on the right, next to the whole feed's time, in the same colors as its strip. On iPhone and Android.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.20",
            date: "December 2026",
            tagline: "See every side",
            features: [
                WhatsNewItem(
                    icon: "heart.text.square",
                    tint: Theme.accent,
                    title: "Nursing shows how long, and which side",
                    description: "On the Timeline, Days and Today vs yesterday, each nursing feed is its heart plus a strip to when it finished: orange for the left side, rose for the right, changing color where you switched. The Timeline also adds up minutes on each side for the day. On iPhone and Android.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.19",
            date: "December 2026",
            tagline: "Your side, your call",
            features: [
                WhatsNewItem(
                    icon: "arrow.left.arrow.right",
                    tint: Theme.accent,
                    title: "Pick the side when you start nursing",
                    description: "Tap Start nursing and choose left or right; the side Wee Hours suggests is first. Started a while ago? Started earlier… backdates it.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "checkmark.circle",
                    tint: Theme.accent,
                    title: "The suggested side alternates properly",
                    description: "If you switch sides during a feed, the next feed now starts on the side you didn't start on last time, instead of always suggesting left. On iPhone, Android, the web and the glasses.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.18",
            date: "December 2026",
            tagline: "No more accidental Speak",
            features: [
                WhatsNewItem(
                    icon: "mic.slash",
                    tint: Theme.accent,
                    title: "Hide the Speak button",
                    description: "Keep tapping the mic by mistake? Turn on Settings → Hide the Speak button and it's gone from the tab bar and the night screen. Siri, widgets, the Action Button and your watch still log by voice. On iPhone and Android.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "paperplane",
                    tint: Theme.accent,
                    title: "Feedback reaches us again",
                    description: "Shake to report a problem now sends to our new feedback service.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.17",
            date: "December 2026",
            tagline: "Who can do what",
            features: [
                WhatsNewItem(
                    icon: "person.2.badge.gearshape",
                    tint: Theme.accent,
                    title: "Roles for everyone in your household",
                    description: "Whoever created the household is its owner. In Settings → Household, tap a person to make them a parent or a caregiver. A caregiver logs, finishes what someone started and fills in details; you choose whether they may also change others' entries, add photos, invite people or change children and settings. Invite codes now say whether you're inviting a parent or a caregiver.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "face.smiling",
                    tint: Theme.accent,
                    title: "Avatars",
                    description: "Pick one of 12 animal avatars for yourself (the owner can pick for anyone), and see at a glance on the timeline who logged each entry. On iPhone, Android and the web.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "checkmark.circle",
                    tint: Theme.accent,
                    title: "Android entries show who logged them",
                    description: "Entries logged on Android now carry the signed-in person's name on every device.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.16",
            date: "December 2026",
            tagline: "One mic, in the tab bar",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "mic.fill",
                    tint: Theme.accent,
                    title: "No more floating mic",
                    description: "Speak in the tab bar does what the one-handed dock's floating mic did, so the dock is gone and Now's buttons are never covered. To keep the mic under your thumb, move Speak to either end in Settings → Tab bar order.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "photo.on.rectangle",
                    tint: Theme.accent,
                    title: "Lighter photos",
                    description: "New photos are saved and shared at 1280 pixels, about half the size, so your household's photos sync faster and take less space. The originals stay in your Photos library.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.15",
            date: "December 2026",
            tagline: "A tooth chart for teething",
            features: [
                WhatsNewItem(
                    icon: "mouth",
                    tint: Theme.accent,
                    title: "Track each tooth",
                    description: "Tap Teething on Now for a chart of all 20 baby teeth. Tap a tooth to mark it coming in or came through, on the day it happened, with a note. The teeth that came through are listed with your child's age then, like 7m 12d (week 32). On iPhone, Android and the web.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.14",
            date: "December 2026",
            tagline: "The mic moves into the tab bar",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "mic.fill",
                    tint: Theme.accent,
                    title: "Speak, in the tab bar",
                    description: "The mic no longer floats over Now's buttons: tap Speak in the tab bar, on any screen, and say what happened. You stay on the screen you were on. With the one-handed dock on, its mic is still on Now.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "arrow.up.arrow.down",
                    tint: Theme.accent,
                    title: "Your own tab bar order",
                    description: "Settings → Tab bar order on iPhone (Bottom bar order on Android) puts Now, Timeline, Speak and Settings in the order you want, for example Speak first, under your thumb.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.13",
            date: "December 2026",
            tagline: "A calmer top of Now",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "ellipsis.circle",
                    tint: Theme.accent,
                    title: "Arrange and Night screen under ⋯",
                    description: "On iPhone and Android, Arrange Now and the night screen moved into the ⋯ menu at the top of Now, so the note and duty buttons have room.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "birthday.cake",
                    tint: Theme.accent,
                    title: "Ages in Settings",
                    description: "Each child's age is now beside their name under Settings → Children, instead of at the top of Now.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.12",
            date: "December 2026",
            tagline: "Duty and the shift note move to the top of Now",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "person.badge.plus",
                    tint: Theme.accent,
                    title: "I've got it, one tap at the top",
                    description: "Duty and the note for the next shift are icons beside Arrange at the top of Now, on iPhone, Android and the web. Tap the person icon to go on duty; tap it again to hand off.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "person.2",
                    tint: Theme.accent,
                    title: "One child switcher",
                    description: "With more than one child, Now shows one status card for the children you picked beside the title, instead of a second row of cards that also switched children.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.11",
            date: "December 2026",
            tagline: "Android fixes for families with more than one child",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "person.2",
                    tint: Theme.accent,
                    title: "One child switcher on Android",
                    description: "On Android, Now shows the status of the child you picked next to the title, instead of a second row of cards that also switched children.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "heart.text.square",
                    tint: Theme.accent,
                    title: "The kick counter only for a baby on the way",
                    description: "On Android, Pregnancy & Kick Counter shows only while a child not born yet is picked, and logs kicks for that child.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "arrow.triangle.2.circlepath",
                    tint: Theme.accent,
                    title: "Picking a child updates everything at once",
                    description: "On Android, the log buttons, Today vs yesterday and the timeline now switch to the child you picked right away.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.10",
            date: "December 2026",
            tagline: "One look on every device",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "person.2.crop.square.stack",
                    tint: Theme.accent,
                    title: "The child switcher next to every title",
                    description: "With more than one child, the switcher sits at the right of the title on Now and on Timeline, also when the children are folded away.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "square.grid.2x2",
                    tint: Theme.accent,
                    title: "Android looks like the iPhone and web apps",
                    description: "On Android, Now has the same names, status card and big log buttons, and Timeline the same search, menus and switcher.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.9",
            date: "December 2026",
            tagline: "More room on Now and Timeline",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "rectangle.compress.vertical",
                    tint: Theme.accent,
                    title: "The child switcher sits next to the names",
                    description: "With more than one child, the switcher for who you're logging for is on the same row as their names at the top of Now, so the cards start higher.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "line.3.horizontal.decrease",
                    tint: Theme.accent,
                    title: "Tidier timeline controls on Android",
                    description: "On Android, the child switcher sits beside the Timeline title, and the view and category pickers are small menus on one row.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.8",
            date: "December 2026",
            tagline: "A clearer Android welcome",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "person.badge.key",
                    tint: Theme.accent,
                    title: "Google sign-in on Android comes back to Wee Hours",
                    description: "Signing in with Google in the Android app now returns to Wee Hours instead of ending on another web page.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "hand.wave",
                    tint: Theme.accent,
                    title: "A clearer welcome on Android",
                    description: "The Android app's first screen puts Continue with Google up front, with Start without an account and Have an invite code? below it, and reads well in dark mode.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.7",
            date: "December 2026",
            tagline: "Days that keep scrolling, with icons",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "calendar.day.timeline.left",
                    tint: Theme.accent,
                    title: "Days scrolls all the way back",
                    description: "Timeline → Days keeps loading earlier days as you scroll, back to the day your baby was born, with the first of each month marked. No more Show more days.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "waterbottle.fill",
                    tint: Theme.accent,
                    title: "Icons on the day ribbons",
                    description: "In Timeline → Days and Today vs yesterday, each feed and diaper is a small icon (a bottle, nursing, solids or a diaper) and each sleep starts with a moon, so you can tell them apart at a glance.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "rectangle.compress.vertical",
                    tint: Theme.accent,
                    title: "A roomier web version",
                    description: "In the web version, the child switcher sits next to the name on Now and next to the title on the Timeline, the timeline's range is a dropdown beside List and Days, and Days scrolls in its own box with the hours pinned on top.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.6",
            date: "December 2026",
            tagline: "Days on the Timeline, and reminders on the web",
            features: [
                WhatsNewItem(
                    icon: "calendar.day.timeline.left",
                    tint: Theme.accent,
                    title: "Days on the Timeline",
                    description: "Choose Days in the Timeline's view menu for one 24-hour row per day, newest on top, with night hours shaded. Sleep, feeds and diapers line up by time of day, so you can watch a rhythm settle in over weeks. Tap a mark to open the entry. It's on Android and the web version too.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "hand.draw",
                    tint: Theme.accent,
                    title: "Swipe through earlier days",
                    description: "Swipe the Today vs yesterday card on Now to the right to compare earlier days, two whole days at a time, and to the left to come back. Today takes you straight back.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "bell.badge",
                    tint: Theme.accent,
                    title: "Reminders in the web version",
                    description: "In the web version's Settings, turn on Show reminders here to get the same feed and diaper reminders as this app, plus a nudge when a feed, nap or timer runs long, while the website is open. Feed and diaper intervals can now be set there too, and they're shared with this app. On iPhone, add the website to your Home Screen first; reminders show while it's on screen.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "chart.bar.xaxis",
                    tint: Theme.accent,
                    title: "Today vs yesterday on the web",
                    description: "The web version's Now screen shows today and yesterday as two 24-hour ribbons, with sleep, feeds and diapers so far compared with the same time yesterday, like this app's. Click a mark to open the entry.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "square.grid.2x2",
                    tint: Theme.accent,
                    title: "A clearer web version",
                    description: "The web version's Now screen shows times at a glance, with the clock time underneath; the timeline has a time rail and a summary for each day; settings use switches that save as you go; and the tab bar and cards are tidier.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.5",
            date: "December 2026",
            tagline: "Wee Hours on the web",
            features: [
                WhatsNewItem(
                    icon: "globe",
                    tint: Theme.accent,
                    title: "Log from any browser",
                    description: "Sign in on the Wee Hours website with the same account and it opens your household's log: tap to log feeds, diapers and sleep, edit entries, add photos, hand over duty, invite a partner and change settings. Everything syncs with this app at once. Add it to a computer's or tablet's home screen to use it like an app. The web version speaks English, Spanish and Chinese.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.4",
            date: "December 2026",
            tagline: "Wear OS polish",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "applewatch",
                    tint: Theme.accent,
                    title: "Scrollbar on the Wear OS watch",
                    description: "On a Wear OS watch, the Wee Hours screen now shows a scrollbar while you scroll, so you can see when there are more buttons below.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.3",
            date: "December 2026",
            tagline: "A camera on what's happening now",
            features: [
                WhatsNewItem(
                    icon: "camera.fill",
                    tint: Theme.accent,
                    title: "Take a photo from the live card",
                    description: "While a bottle, nursing, nap or activity like tummy time is going, its card on Now has a camera button in the corner. Tap it to take a picture that goes straight onto that feed, nap or activity, for each child it's for."
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.2",
            date: "December 2026",
            tagline: "Delete a child's profile",
            features: [
                WhatsNewItem(
                    icon: "person.crop.circle.badge.minus",
                    tint: Theme.accent,
                    title: "Delete a child",
                    description: "In Settings, open a child and tap Delete child to permanently remove their profile, logged entries and photos for everyone in your household. Shared things like who's on duty and shift notes stay with your other child. To hide a child but keep their log, use Archive instead."
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.2.1",
            date: "December 2026",
            tagline: "Trackers show up right away on Now",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "square.grid.2x2.fill",
                    tint: Theme.accent,
                    title: "Enabled trackers appear on Now right away",
                    description: "Turning on a tracker in Settings — like Tummy time, Play time, Walk outside, Bath or Medication — now saves automatically and puts its card on Now right away so you can log by tap without voice, with no Save button to hunt for. Changes also sync across your household's phones.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.2.0",
            date: "December 2026",
            tagline: "Your baby at a glance on your glasses",
            features: [
                WhatsNewItem(
                    icon: "eyeglasses",
                    tint: Theme.accent,
                    title: "Wee Hours on your glasses Dashboard",
                    description: "Add Wee Hours to your Even G2 Dashboard: when your baby last ate, which side is next, the last diaper and the last 24 hours, plus who's on duty and the latest shift note, without opening the glasses app. Open Wee Hours on your glasses once after updating, then add the widget in the Even app."
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.1.4",
            date: "November 2026",
            tagline: "Stability & reliability hardening",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "arrow.triangle.2.circlepath",
                    tint: Theme.accent,
                    title: "More reliable sync, sign-out, and offline Pro access",
                    description: "Hardened session refresh and database writes so concurrent syncs never race, signing out cleanly clears local household data and widgets, and your household's Pro access stays recognized when offline.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "applewatch",
                    tint: Theme.accent,
                    title: "Watch voice notes wait for startup",
                    description: "Voice recordings arriving from your watch before the phone app finishes opening are now queued and processed as soon as your household loads instead of being dropped.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "eyeglasses",
                    tint: Theme.accent,
                    title: "Steadier glasses & companion reliability",
                    description: "Improved recording timers, audio cleanup, and outbox error handling on Even G2 glasses so a failed upload never blocks later entries, alongside matching sync and widget hardening on Android and Wear OS.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.1.3",
            date: "November 2026",
            tagline: "Sync recovers after a sign-out",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "arrow.triangle.2.circlepath",
                    tint: Theme.accent,
                    title: "Entries upload again after you're signed out",
                    description: "If your sign-in ended (for example after signing out on the website), Sync kept failing with a server error. Wee Hours now asks you to sign in again and keeps everything waiting on this phone, which uploads as soon as you're back.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "rectangle.portrait.and.arrow.right",
                    tint: Theme.accent,
                    title: "Signing out on the website stays on the website",
                    description: "Sign out on your account page no longer signs your phones out too.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.1.2",
            date: "November 2026",
            tagline: "Settings opens again",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "gearshape.fill",
                    tint: Theme.accent,
                    title: "Settings no longer closes the app",
                    description: "After the free trial ended, opening Settings could freeze Wee Hours until iOS closed it. Settings opens normally now, and Export CSV takes you to Wee Hours Pro when you tap it.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.1.1",
            date: "November 2026",
            tagline: "A clearer Pro screen",
            features: [
                WhatsNewItem(
                    icon: "sparkles",
                    tint: Theme.accent,
                    title: "A new Pro screen",
                    description: "Wee Hours Pro now opens over a glimpse of your log, with monthly, yearly and lifetime in one list and one clear button for the plan you pick. Logging by tap, your watch and your whole log stay free."
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "1.1.0",
            date: "November 2026",
            tagline: "Free to log, Pro when you want more",
            features: [
                WhatsNewItem(
                    icon: "checkmark.seal.fill",
                    tint: Theme.accent,
                    title: "Wee Hours Pro",
                    description: "Wee Hours is free to download, with 14 days of everything for each new household. After that, voice logging, reminders, glasses, AI assistants, photos and export come with Wee Hours Pro: monthly, yearly or once for life, in Settings → Wee Hours Pro. One purchase covers everyone in your household."
                ),
                WhatsNewItem(
                    icon: "hand.tap.fill",
                    tint: Theme.feed,
                    title: "Logging stays free",
                    description: "Logging by tap, your watch and your whole log never stop working, with or without Pro."
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "1.0.0",
            date: "October 2026",
            tagline: "Welcome to Wee Hours on the App Store",
            features: [
                WhatsNewItem(
                    icon: "party.popper.fill",
                    tint: Theme.accent,
                    title: "Wee Hours 1.0",
                    description: "The first App Store release. Log feeds, diapers and sleep by voice, a tap, your watch or Even G2 glasses, and share one log with everyone in your household."
                ),
                WhatsNewItem(
                    icon: "person.crop.circle.badge.xmark",
                    tint: Theme.diaper,
                    title: "Delete your account in the app",
                    description: "Settings → Delete account & data now deletes your whole Wee Hours account, not only your household's log. Other HEJI apps you use aren't affected."
                ),
                WhatsNewItem(
                    icon: "doc.text.fill",
                    tint: Theme.sleep,
                    title: "Acknowledgements",
                    description: "Settings → About lists the open-source software and models Wee Hours is built on."
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "bolt.fill",
                    tint: Theme.accent,
                    title: "Faster voice logging and on-device model run",
                    description: "Voice entries reuse the live preview after you finish speaking and evaluate Laya's decision questions together in one batched pass.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "waveform",
                    tint: Theme.feed,
                    title: "\"Ninety mils\" keeps its amount",
                    description: "Saying a bottle's amount in mils (\"bottle, 90 mils\") now records the ml instead of leaving it out.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.13.3",
            date: "October 2026",
            tagline: "Lifetime Access & App Store Readiness",
            features: [
                WhatsNewItem(
                    icon: "checkmark.seal.fill",
                    tint: Theme.accent,
                    title: "One-time lifetime access",
                    description: "All features — voice logging, Apple Watch, Even G2 glasses, reminders and AI assistants — are now fully included for your household with no in-app purchases."
                ),
                WhatsNewItem(
                    icon: "person.badge.key.fill",
                    tint: Theme.accent,
                    title: "Sign in with Apple & Google",
                    description: "Moving from an on-device local log to cloud sync now supports Sign in with Apple and Google."
                ),
                WhatsNewItem(
                    icon: "archivebox.fill",
                    tint: Theme.feed,
                    title: "Inactive data archival notice",
                    description: "Baby data inactive for more than a year may be archived in the future, with options to download your complete archive and re-import anytime."
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "hand.raised.fill",
                    tint: Theme.diaper,
                    title: "Privacy and account deletion",
                    description: "Direct in-app account deletion under Settings, plus immediate access to Privacy Policy and Terms of Use.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "battery.100.bolt",
                    tint: Theme.sleep,
                    title: "Efficient background sync",
                    description: "Optimized background execution to standard background refresh.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.13.2",
            date: "October 2026",
            tagline: "Smoother Arranging",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "hand.draw",
                    tint: Theme.sleep,
                    title: "Scroll while arranging",
                    description: "While the cards wiggle, a swipe scrolls Now again, so you can reach the spot you want before holding a card.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "rectangle.grid.1x2",
                    tint: Theme.sleep,
                    title: "No more gaps on Now",
                    description: "After arranging, Now no longer leaves empty space where hidden cards would go.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.13.1",
            date: "October 2026",
            tagline: "Arrange Right on Now",
            features: [
                WhatsNewItem(
                    icon: "hand.draw",
                    tint: Theme.sleep,
                    title: "Drag the cards themselves",
                    description: "Tap the arrows at the top of Now and the cards wiggle, like apps on your Home Screen. Hold one for a moment and drag it into place; the others slide out of the way.",
                    detailedDescription: "Dragging near the top or bottom scrolls the list. Cards that only show up some of the time appear as outlines while you arrange, so you can place them too. Reset at the top puts everything back in the default order, and with VoiceOver each card has Move up and Move down.",
                    highlights: ["Hold and drag", "Scrolls at the edges", "Reset to default"]
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.13.0",
            date: "October 2026",
            tagline: "Log From Your Glasses",
            features: [
                WhatsNewItem(
                    icon: "eyeglasses",
                    tint: Theme.feed,
                    title: "Even G2 glasses",
                    description: "Install Wee Hours from the Even Hub, then pair it in Settings → Even G2 glasses with a six-digit code. Press the ring or temple to start and finish a feed, double press for a diaper, hold to speak.",
                    detailedDescription: "The glasses show the same one-line status as Now and work for every child in the household. Entries are logged under your name, wait on the glasses while there's no connection, and what you say is turned into an entry on your phone, never on a server. Unpair a lost pair from the same screen.",
                    highlights: ["Six-digit pairing", "Ring or temple", "Voice handled on your phone"]
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.12.0",
            date: "October 2026",
            tagline: "Now, Your Way",
            features: [
                WhatsNewItem(
                    icon: "arrow.up.arrow.down",
                    tint: Theme.sleep,
                    title: "Arrange Now",
                    description: "Tap the arrows at the top of Now and drag its cards into the order you want: the log buttons first, today vs yesterday last, whatever suits you.",
                    detailedDescription: "Cards that come and go, like a shift note or photos of what's going on, appear in the place you gave them. Each phone keeps its own order, and Reset puts the default back.",
                    highlights: ["Drag right on Now", "Kept on this phone", "Reset any time"]
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.11.1",
            date: "October 2026",
            tagline: "Today vs Yesterday, Up Front",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "chart.bar.xaxis",
                    tint: Theme.sleep,
                    title: "Today vs Yesterday on Now",
                    description: "Now opens with today's and yesterday's feeds, diapers and sleep side by side. Turn it off in Settings → Timeline if you'd rather not see it.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.11.0",
            date: "October 2026",
            tagline: "Photos on Every Entry",
            features: [
                WhatsNewItem(
                    icon: "photo.on.rectangle.angled",
                    tint: Theme.accent,
                    title: "Photos on Entries",
                    description: "Attach as many photos as you like to any entry: tummy time, a bottle, a rash to show the pediatrician. Open an entry and tap Take photo or Choose photos, or tap the camera in the toast right after logging. Both parents see them, and Timeline → View → Photos has them all, day by day.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "camera.fill",
                    tint: Theme.feed,
                    title: "Catch the Moment",
                    description: "While a feed, nap, tummy time or play is going, Now shows a camera button that attaches the picture straight to it. Pictures you take in Wee Hours are saved to your Photos library too.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "0.10.2",
            date: "October 2026",
            tagline: "Your Day at a Glance",
            features: [
                WhatsNewItem(
                    icon: "calendar.day.timeline.left",
                    tint: Theme.accent,
                    title: "A Day at a Time",
                    description: "The Timeline now shows one day: step back and forth or pick a date, see the whole day as a strip of feeds, diapers and sleep with night hours shaded, and the day's counts at a glance. Tap the counts to compare with the day before. Search still looks across every day.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "chart.bar.xaxis",
                    tint: Theme.sleep,
                    title: "Today vs Yesterday on Now",
                    description: "Turn on Settings → Timeline → Today vs yesterday on Now to see today's and yesterday's feeds, diapers and sleep side by side at the top of Now, with how today compares so far.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "list.bullet",
                    tint: Theme.accent,
                    title: "Cleaner Entries",
                    description: "Each entry leads with its time, shows who logged it, and a feed or sleep shows its start and end times. Press and hold one to edit its start or end on its own. The child, category and view choices moved into the two buttons at the top.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.10.1",
            date: "October 2026",
            tagline: "A Tidier Timeline",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "rectangle.compress.vertical",
                    tint: Theme.accent,
                    title: "Grouping Moved to Settings",
                    description: "The Timeline button that groups a feed's or sleep's start and finish into one entry is now Settings → Timeline → Group feeds and sleeps. It's still on unless you turn it off.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.10.0",
            date: "October 2026",
            tagline: "Quick Controls, Safe Storage & AI Daily Summary",
            features: [
                WhatsNewItem(
                    icon: "slider.horizontal.3",
                    tint: Theme.accent,
                    title: "Control Center Diaper & Sleep Controls",
                    description: "Add dedicated one-tap controls to your Lock Screen and Control Center for quick logging with one hand: Log Wet Diaper, Log Dirty Diaper, and Baby Sleep / Wake (iOS 18).",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "clock.badge.exclamationmark",
                    tint: Theme.other,
                    title: "Milk Stash Expiration Tracking",
                    description: "Track pumped milk against CDC safe storage guidelines (fridge 4 days, freezer 6 months). The milk stash card now highlights batches expiring soon and displays First-In, First-Out (FIFO) order so you always know which batch to use first.",
                    kind: .feature
                ),
                WhatsNewItem(
                    icon: "sparkles",
                    tint: Theme.accent,
                    title: "MCP Daily Pediatric Summary",
                    description: "AI assistants connected to Wee Hours via Model Context Protocol (MCP) can now query authoritative daily summaries (get_daily_summary) with pre-computed milk volumes, nursing duration, diaper counts, sleep totals, and wake windows in a single tool call.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "0.9.0",
            date: "October 2026",
            tagline: "Before Baby Arrives",
            features: [
                WhatsNewItem(
                    icon: "hand.point.up.left.fill",
                    tint: Theme.bump,
                    title: "Track Movements Before Birth",
                    description: "Add a child who isn't born yet with their due date (Settings → Children, Not born yet). Now shows how far along you are, a Baby moved button and Count kicks, which times how long ten movements take and keeps your recent counts. Baby moved is on your watch too. When baby arrives, tap Baby has arrived and the newborn log takes over.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "0.8.9",
            date: "October 2026",
            tagline: "Tilt From Anywhere",
            features: [
                WhatsNewItem(
                    icon: "gyroscope",
                    tint: Theme.accent,
                    title: "Start Tilt Mode in One Move",
                    description: "On your watch, add the Log by tilting complication or Smart Stack widget, or the Log by tilting control to Control Center or the Action Button (watchOS 26). In the watch app, Double Tap switches to tilt mode.",
                    kind: .feature
                ),
            ],
            improvementsAndFixes: []
        ),
        ReleaseHistoryItem(
            version: "0.8.8",
            date: "October 2026",
            tagline: "Your Phone, Your Choice",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "lock.rectangle.on.rectangle",
                    tint: Theme.accent,
                    title: "Lock Screen Timer On or Off",
                    description: "Settings → Lock Screen & Dynamic Island turns the running feed or sleep timer off on this phone only. Each caregiver decides for their own phone.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "clock.badge",
                    tint: Theme.accent,
                    title: "Next Feed Time in Settings",
                    description: "With feed reminders on, Settings shows when the next feed is due, from the last feed and the interval you set (or the one adapted to the last 3 days).",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.7",
            date: "October 2026",
            tagline: "A Tidier Timeline",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "line.3.horizontal.decrease",
                    tint: Theme.accent,
                    title: "Timeline Filters Sit Together",
                    description: "The child, category and Day grid / Cards / Audit controls at the top of Timeline no longer float apart with big empty gaps between them, so your entries start higher on the screen.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.6",
            date: "October 2026",
            tagline: "Discard a Recording",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "trash",
                    tint: Theme.accent,
                    title: "Throw Away a Voice Entry",
                    description: "A recording waiting under \"tap to choose\" can now be discarded: tap the ✕ next to it, or Discard this recording when checking it. Nothing is logged, not even a note, and Undo brings it back.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.5",
            date: "October 2026",
            tagline: "Watch Shortcuts, Sync Fix and More",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "shippingbox.fill",
                    tint: Theme.accent,
                    title: "Everything From 0.8.2 to 0.8.4",
                    description: "Those updates never reached your iPhone; this one brings all of them: the voice and tilt shortcuts on Apple Watch, the sync fix, your own words in Spanish and Chinese entries, the press-and-hold dock and the night screen from the moon on Now.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.4",
            date: "October 2026",
            tagline: "Night Screen Any Time",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "moon.fill",
                    tint: Theme.accent,
                    title: "Open the Night Screen Any Time",
                    description: "With the night screen turned on in Settings, the moon at the top of Now opens it whenever you want, including outside its scheduled hours. Swipe down on it for the full app.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.3",
            date: "October 2026",
            tagline: "Sync Fix, Your Own Words in the Log",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "character.bubble",
                    tint: Color(red: 0.45, green: 0.72, blue: 0.95),
                    title: "Spanish and Chinese Entries Keep What You Said",
                    description: "An entry spoken in Español or 中文 now keeps your own words next to the English translation, like “Pañal mojado. (Diaper, wet.)”, in the timeline, notes and exports.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "icloud.and.arrow.up",
                    tint: Theme.accent,
                    title: "Sync No Longer Gets Stuck",
                    description: "When an undo or an edit waited to upload together with other entries, cloud sync failed with “All object keys must match” and nothing uploaded. They upload now, and so does everything that was waiting.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "hand.point.up.left.fill",
                    tint: Theme.accent,
                    title: "One-Handed Dock Behind the Mic",
                    description: "Feed, diaper and sleep no longer sit over Now all the time: press and hold the mic, slide onto one and let go. A tap still listens.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "list.bullet.rectangle",
                    tint: Theme.accent,
                    title: "Layout Fixes",
                    description: "“Nothing logged yet” on Timeline no longer covers the filters, pull to refresh on Now no longer leaves a blank space above the name, and Settings no longer shows a separate translation download.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.2",
            date: "October 2026",
            tagline: "Watch Shortcuts",
            features: [
                WhatsNewItem(
                    icon: "gyroscope",
                    tint: Color(red: 0.98, green: 0.70, blue: 0.45),
                    title: "Tilt Mode Shortcut on Apple Watch",
                    description: "“Log by tilting” opens Wee Hours on your watch straight into tilt mode. Run it from Shortcuts, ask Siri, or put it on the Action Button of Apple Watch Ultra."
                ),
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "applewatch",
                    tint: Theme.accent,
                    title: "Voice Shortcut Works on Apple Watch",
                    description: "Running “Speak a log entry” from Shortcuts, Siri or the Action Button on Apple Watch now opens Wee Hours already listening, instead of failing to launch.",
                    kind: .fix
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.1",
            date: "October 2026",
            tagline: "Spanish and Chinese, Ready Offline",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "globe",
                    tint: Color(red: 0.45, green: 0.72, blue: 0.95),
                    title: "No Download for Spanish and Chinese",
                    description: "The speech model for Español and 中文 now comes with the app, so switching the language in Settings → Voice works right away, even offline.",
                    kind: .improvement
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.8.0",
            date: "October 2026",
            tagline: "Speak in Spanish or Chinese",
            features: [
                WhatsNewItem(
                    icon: "globe",
                    tint: Color(red: 0.45, green: 0.72, blue: 0.95),
                    title: "Speak in Spanish or Chinese",
                    description: "Log by voice in Español or 中文. Your iPhone translates what you say into English before logging it, so entries work the same as in English.",
                    detailedDescription: "Choose the language in Settings → Voice. The first time, Wee Hours downloads a 216 MB speech model, and on iOS 26 offers Apple’s on-device translation for the language; English needs nothing extra and works exactly as before. Each iPhone has its own setting, so every caregiver can speak their own language. Notes you dictate stay in the language you spoke.",
                    highlights: ["Settings → Voice → Language", "Translated on this iPhone", "Dictated notes keep your words"]
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.7.0",
            date: "October 2026",
            tagline: "Tilt Mode on Apple Watch",
            features: [
                WhatsNewItem(
                    icon: "gyroscope",
                    tint: Color(red: 0.98, green: 0.70, blue: 0.45),
                    title: "Tilt Mode on Apple Watch",
                    description: "Log with only the arm wearing the watch while the other holds the baby: tilt your wrist so the ball rolls into feed, diaper, sleep or a care action, hold it for a second, then double pinch. Nothing is asked on the watch.",
                    detailedDescription: "Turn it on in Settings → Apple Watch, where you also choose what sits forward, right, back and left. Either screen on the watch has a button to switch to the other. Double pinch needs Apple Watch Series 9, Ultra 2 or later; on other watches, tap Log.",
                    highlights: ["Hold a direction for a second to lock it", "Double pinch to log, or tilt away to cancel", "Double pinch again right after to undo"]
                ),
                WhatsNewItem(
                    icon: "applewatch",
                    tint: Color(red: 0.45, green: 0.75, blue: 0.95),
                    title: "Needs Details",
                    description: "A diaper or a bottle logged with a tilt waits on Now with one-tap answers for its kind or how much went down, for when your hands are free."
                ),
            ]
        ),
        ReleaseHistoryItem(
            version: "0.6.0",
            date: "October 2026",
            tagline: "Night Screen, Lock Screen Bottles & Shift Notes",
            features: [
                WhatsNewItem(
                    icon: "moon.fill",
                    tint: Color(red: 1.0, green: 0.62, blue: 0.17),
                    title: "Night Screen",
                    description: "A true-black screen with four big amber or red buttons (feed, nursing, diaper, sleep) that won't light up the nursery. Turn it on, or schedule it (11 PM to 6 AM by default), in Settings → Night & one-handed. Swipe down for the full app."
                ),
                WhatsNewItem(
                    icon: "lock.iphone",
                    tint: Theme.feed,
                    title: "Finish a Bottle from the Lock Screen",
                    description: "The Lock Screen and Dynamic Island now finish a bottle with how much was drunk (½, ¾, All) and switch nursing to the named side, without unlocking."
                ),
                WhatsNewItem(
                    icon: "hand.point.up.left.fill",
                    tint: Theme.accent,
                    title: "One-Handed Dock",
                    description: "Feed, diaper and sleep on an arc around the mic, within reach of your thumb while the other arm holds the baby. Right or left hand, in Settings → Night & one-handed."
                ),
                WhatsNewItem(
                    icon: "note.text",
                    tint: Color(red: 0.90, green: 0.72, blue: 0.20),
                    title: "Notes for the Next Shift",
                    description: "Leave a short typed or dictated note from the pencil next to Hand off. It's pinned at the top of Now on everyone's phone until the next hand-off. Entirely optional."
                ),
                WhatsNewItem(
                    icon: "person.wave.2.fill",
                    tint: .teal,
                    title: "See What Your Partner Is Doing",
                    description: "Now shows when another caregiver started a feed or put the baby down, and long-pressing Start bottle tells everyone \"I'm making it\", so nobody makes a second bottle. Other phones also update within a second of each entry."
                ),
                WhatsNewItem(
                    icon: "chart.bar.xaxis",
                    tint: Theme.sleep,
                    title: "Today vs Yesterday",
                    description: "The Timeline compares today with yesterday on two 24-hour ribbons: sleep, feeds and diapers, totals against the same time yesterday, and cluster feeding marked. Tap a mark to open the entry."
                )
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "square.grid.3x3",
                    tint: Theme.accent,
                    title: "Timeline Detail Levels",
                    description: "Pinch the Timeline, or use the new switch, for a whole-day hour grid, the usual cards, or Audit, with each entry's id, where it came from and whether it has uploaded.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "icloud.slash",
                    tint: .orange,
                    title: "Offline Badge",
                    description: "When entries can't upload, Now shows how many are saved on this iPhone. Tap it to see them and sync again.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "humidity.fill",
                    tint: Theme.diaper,
                    title: "Diaper Colour in the Details",
                    description: "Open a diaper entry to change its kind with big buttons and, for a dirty one, note the colour. Logging a diaper still takes one tap.",
                    kind: .improvement
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.5.0",
            date: "October 2026",
            tagline: "Shift Hand-offs, Milk Stash, Solids & Doctor Visits",
            features: [
                WhatsNewItem(
                    icon: "arrow.triangle.2.circlepath.circle.fill",
                    tint: Theme.accent,
                    title: "Duty Hand-off Digest",
                    description: "Tap I've got it or Hand off to see a factual summary of the last shift: feeds, bottle ml, wet and dirty diapers, sleep time, medicines and notes."
                ),
                WhatsNewItem(
                    icon: "drop.triangle.fill",
                    tint: Theme.other,
                    title: "Optional Milk Stash & Bottle Ledger",
                    description: "Turn on Settings → Tracking → Track milk stash to track pumped milk in the fridge and freezer, with oldest-bag age and automatic deduction when a breast-milk bottle is finished."
                ),
                WhatsNewItem(
                    icon: "qrcode.viewfinder",
                    tint: .teal,
                    title: "Temporary Caregiver Pass",
                    description: "Share an expiring QR or web link from Settings → Household → Temporary caregiver pass so a grandparent, nanny or sitter can see live status and log with one tap in their browser."
                ),
                WhatsNewItem(
                    icon: "fork.knife",
                    tint: Theme.feed,
                    title: "Solids First-Foods & Reactions",
                    description: "Log specific foods, track Top-9 allergen exposures, and record any reaction from the Solids sheet or by voice."
                ),
                WhatsNewItem(
                    icon: "stethoscope",
                    tint: .red,
                    title: "Doctor Visit Fact Sheet & Question Queue",
                    description: "Doctor Visit builds a 7-day fact sheet (feeds, diapers, sleep, growth deltas and health entries since the last visit) alongside questions you've saved for the pediatrician."
                )
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "pills.fill",
                    tint: .pink,
                    title: "Medication Last-Dose & 1-Tap Repeat",
                    description: "The Medication tile shows the last medicine, time elapsed and 24-hour count, and its sheet repeats recent medicine + dose pairs in one tap.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "clock.arrow.circlepath",
                    tint: .orange,
                    title: "Long-Press to Backdate Any Tile",
                    description: "Hold any Now tile to log it 5, 10, 15 or 30 minutes ago, or pick an exact time.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "calendar.day.timeline.left",
                    tint: .blue,
                    title: "Timeline Search, Category Chips & 24h Rhythm Strip",
                    description: "Filter the timeline by category, search medicines, notes or foods, paired sessions, and compare Today vs Yesterday on a 24-hour rhythm strip.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "waveform",
                    tint: Theme.accent,
                    title: "Live Transcript Preview & Optional Auto-Log",
                    description: "Watch your words and parsed fields appear live while speaking, and optionally turn on Settings → Voice → Auto-log when you stop speaking.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "applewatch",
                    tint: .green,
                    title: "Apple Watch Bottle Amounts, Both Target & Care Tiles",
                    description: "Pick bottle fractions (¼, ½, ¾, All), log for Both/All children, and tap enabled care trackers right from your wrist.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "moon.zzz.fill",
                    tint: .indigo,
                    title: "Quiet Hours, Adaptive Reminders & Notification Snooze",
                    description: "Set personal quiet hours in Settings → Household → You, adapt feed intervals to your last 3 days, and snooze or start a feed directly from reminder notifications.",
                    kind: .improvement
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.4.5",
            date: "October 2026",
            tagline: "Clearer Icons",
            features: [],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "bubbles.and.sparkles.fill",
                    tint: .teal,
                    title: "New Tooth Brushing and Teething Icons",
                    description: "Tooth brushing and teething have clearer icons on Now and in Settings.",
                    kind: .improvement
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.4.4",
            date: "October 2026",
            tagline: "At a Glance",
            features: [
                WhatsNewItem(
                    icon: "square.grid.2x2.fill",
                    tint: Theme.accent,
                    title: "Icons in Tracking Settings",
                    description: "Every feed, diaper, sleep, care, health and activity type in Settings now has the icon and colour of its Now button, so the list is easier to scan."
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.4.3",
            date: "October 2026",
            tagline: "Who's Who",
            features: [
                WhatsNewItem(
                    icon: "person.crop.circle",
                    tint: Theme.accent,
                    title: "Your Name and Role",
                    description: "Settings → Household → You: change the name your household sees, and add a role like Mom, Dad or Nanny. It shows next to your name for everyone."
                )
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "person.text.rectangle",
                    tint: .orange,
                    title: "Child Details Save Right Away",
                    description: "Changing a child's name, birthday, colour or feeding settings now saves as soon as you go back, instead of waiting for a Save button further down.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "key",
                    tint: .purple,
                    title: "Tidy Up Old Agent Tokens",
                    description: "Revoked tokens in Settings → AI agents (and on your account page) can now be deleted, and the MCP server address shown there is the right one.",
                    kind: .fix
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.4.2",
            date: "October 2026",
            tagline: "From Your Wrist",
            features: [
                WhatsNewItem(
                    icon: "applewatch.watchface",
                    tint: .orange,
                    title: "Speak From the Watch Face",
                    description: "Add the Wee Hours complication to your watch face. One tap opens Wee Hours already listening; tap Stop and your iPhone logs it.",
                    highlights: ["Circular, corner, rectangular and inline styles", "Starts recording straight away"]
                ),
                WhatsNewItem(
                    icon: "mic.circle.fill",
                    tint: Theme.accent,
                    title: "Speak From Your Home Screen",
                    description: "Add the Speak widget to your Home Screen or Lock Screen, or the Speak control to Control Center: one tap opens Wee Hours already listening."
                ),
                WhatsNewItem(
                    icon: "waveform",
                    tint: .green,
                    title: "Say It for Any Tracker",
                    description: "Baths, medicine, temperatures, tummy time and every other tracker you've turned on can now be logged by voice too: \"just gave her a bath\", \"tummy time for ten minutes\".",
                    highlights: ["Only the trackers you turned on are listened for", "Asks when it isn't sure, and every entry can be undone"]
                )
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "bell.badge",
                    tint: .orange,
                    title: "Forgot to Stop? We'll Ask",
                    description: "If a feed, a nap or a timed activity runs well past the usual, Wee Hours sends one gentle \"still going?\" so a forgotten timer doesn't stretch all day.",
                    kind: .improvement,
                    highlights: ["Bottle after 45 min, nursing after an hour", "Daytime naps after 3 hours (never at night)",
                                 "Tummy time after 30 min, play after an hour, walks after 2 hours"]
                ),
                WhatsNewItem(
                    icon: "stopwatch",
                    tint: .green,
                    title: "Time Tummy Time, Play and Walks",
                    description: "Start them from their button on Now and tap again to stop: the minutes are logged for you, and your partner sees the timer too.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "timer",
                    tint: .purple,
                    title: "Clearer Live Activity",
                    description: "The Dynamic Island and Lock Screen show what's being timed (bottle, nursing with the next side, or sleep), for which child, and for how long, with Finish, Switch side or Woke up a tap away.",
                    kind: .improvement
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.4.1",
            date: "October 2026",
            tagline: "Fewer Questions, More to Track",
            features: [
                WhatsNewItem(
                    icon: "list.bullet.clipboard",
                    tint: .pink,
                    title: "Track More Than Feeds and Sleep",
                    description: "Bath, lotion, tooth brushing, potty, teething, medication, symptoms, temperature, doctor visits, vaccinations, tummy time, play time and walks. Turn on what you need in Settings → Tracking and each gets a button on Now.",
                    detailedDescription: "Everything here is logged with a tap for now: one tap for a bath, a quick menu for a symptom or how long tummy time lasted, and a short form for a medicine, a vaccine or a temperature (in °C or °F). Medicines you've logged before are one tap away. Saying them out loud comes in a later update.",
                    highlights: [
                        "All off until you turn them on",
                        "Shared with everyone in the household",
                        "Shows in your timeline and to your AI assistant"
                    ]
                ),
                WhatsNewItem(
                    icon: "note.text",
                    tint: .teal,
                    title: "Not Everything Is a Log Entry",
                    description: "Say \"grandma is coming at noon\" or \"we're out of wipes\" and Wee Hours keeps it as a note instead of asking you to pick an entry. Tap Log it if it was one after all.",
                    highlights: [
                        "No list to dismiss for plans, errands, questions or milestones",
                        "Kept in your timeline as a note, never lost",
                        "Better at telling \"we need more nappies\" from a diaper change"
                    ]
                ),
                WhatsNewItem(
                    icon: "bolt.fill",
                    tint: .yellow,
                    title: "Quick Capture",
                    description: "Turn on Settings → Voice → Quick capture and Wee Hours logs its best guess instead of asking when it isn't sure. Tap Change on the confirmation to fix it.",
                    highlights: [
                        "Off by default, set per phone",
                        "Guesses are marked so you can spot them",
                        "Change takes the guess back and shows the choices"
                    ]
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.4.0",
            date: "October 2026",
            tagline: "Voice That Speaks Baby",
            features: [
                WhatsNewItem(
                    icon: "waveform.badge.mic",
                    tint: Theme.accent,
                    title: "Voice Understands You Better",
                    description: "The on-device model behind voice logging was trained on thousands of the things parents actually say, so most entries now log straight away instead of asking you to pick.",
                    detailedDescription: "Wee Hours still understands speech entirely on your iPhone: nothing you say leaves the phone. The model that turns a sentence into a log entry was fine-tuned for baby logging, which takes it from guessing at about four in five entries to getting nearly all of them right in our tests. When it isn't sure, it still asks with one tap.",
                    highlights: [
                        "Feeds, sides, diapers, sleep, pumping and solids, in your own words",
                        "Logs right away far more often, and asks when it's unsure",
                        "Still fully on-device and offline"
                    ]
                ),
                WhatsNewItem(
                    icon: "waveform",
                    tint: .orange,
                    title: "Tap Once to Speak",
                    description: "No more holding the mic button. Tap it once, say what happened while a waveform follows your voice, then tap Done to log it, or Cancel.",
                    highlights: [
                        "Hands free while you hold the baby",
                        "Done logs it, Cancel throws the audio away",
                        "Finishes by itself after 30 seconds",
                        "The Action Button and Siri open the same screen"
                    ]
                ),
                WhatsNewItem(
                    icon: "sparkles",
                    tint: .purple,
                    title: "What's New",
                    description: "See what changed after each update, and browse earlier versions any time from Settings → About."
                )
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "waterbottle",
                    tint: .blue,
                    title: "Past Bottles Log as One Entry",
                    description: "\"She had a bottle an hour ago, drank half\" logs a finished bottle feed with its amount, instead of starting or ending a timer.",
                    kind: .fix
                ),
                WhatsNewItem(
                    icon: "text.bubble",
                    tint: .orange,
                    title: "Chores Aren't Logged",
                    description: "Sentences that aren't a log entry, like \"need to wash the bottles\" or \"remember to buy more formula\", are recognised as such far more reliably.",
                    kind: .improvement
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.3.2",
            date: "October 2026",
            tagline: "Your Mic, Your Side",
            features: [
                WhatsNewItem(
                    icon: "mic.circle",
                    tint: Theme.accent,
                    title: "Choose Where the Mic Sits",
                    description: "Put the mic button on the left, in the middle or on the right: Settings → Voice → Mic button."
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.3.1",
            date: "October 2026",
            tagline: "Adding a Child, Simpler",
            features: [
                WhatsNewItem(
                    icon: "person.badge.plus",
                    tint: .pink,
                    title: "Add a Child From a Sheet",
                    description: "Adding a child opens a sheet with Cancel and Add. Add stays off until the child has a name, and saves right away."
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.3.0",
            date: "October 2026",
            tagline: "More Than One Little One",
            features: [
                WhatsNewItem(
                    icon: "person.2.fill",
                    tint: .pink,
                    title: "Several Children",
                    description: "Every child's status on Now, with a Log-for bar to log for one child, both or all.",
                    highlights: [
                        "Settings → Children: add, colour, bottle size, show on this iPhone, archive",
                        "Say the child's name when logging by voice",
                        "Per-child widgets, reminders, Live Activities, watch and glasses",
                        "AI agents (MCP) know which child an entry is for"
                    ]
                ),
                WhatsNewItem(
                    icon: "ruler",
                    tint: .green,
                    title: "A Tile per Measurement",
                    description: "Growth shows weight, height and head size as their own tiles."
                )
            ]
        ),
        ReleaseHistoryItem(
            version: "0.2.0",
            date: "October 2026",
            tagline: "Growing Up",
            features: [
                WhatsNewItem(
                    icon: "chart.line.uptrend.xyaxis",
                    tint: .green,
                    title: "Growth Tracking",
                    description: "Log weight, height and head size from the Growth tile or by voice."
                )
            ],
            improvementsAndFixes: [
                WhatsNewItem(
                    icon: "mic.fill",
                    tint: Theme.accent,
                    title: "Liquid Glass Mic Button",
                    description: "The mic button uses Liquid Glass on iOS 26.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "list.bullet.rectangle",
                    tint: .blue,
                    title: "Friendlier Empty Timeline",
                    description: "An empty timeline explains how to log your first entry.",
                    kind: .improvement
                ),
                WhatsNewItem(
                    icon: "person.crop.circle",
                    tint: .gray,
                    title: "Sign-in First",
                    description: "A fresh install starts at sign-in, with a way to switch accounts during setup.",
                    kind: .improvement
                )
            ]
        )
    ]

    @State private var selectedVersion = WhatsNewView.currentVersion
    @State private var showingImprovements = false
    @State private var selectedItem: WhatsNewItem?

    private var release: ReleaseHistoryItem {
        Self.releases.first { $0.version == selectedVersion } ?? Self.releases[0]
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 20) {
                        VStack(spacing: 8) {
                            Image(systemName: "sparkles").font(.system(size: 40, weight: .bold)).foregroundStyle(Theme.accent)
                            Text("What's New in Wee Hours").font(.title2.bold()).multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity)
                        versionSelector
                        HStack {
                            Text(release.tagline).font(.headline)
                            Spacer()
                            Text(release.date).font(.caption).foregroundStyle(.secondary)
                        }
                        if !release.features.isEmpty {
                            VStack(alignment: .leading, spacing: 14) {
                                Label("NEW FEATURES", systemImage: "sparkles")
                                    .font(.subheadline.weight(.bold)).foregroundStyle(.secondary)
                                ForEach(release.features) { item in
                                    WhatsNewRow(item: item) { selectedItem = item }
                                }
                            }
                        }
                        if !release.improvementsAndFixes.isEmpty { improvementsCard }
                    }
                    .padding(24)
                }
                Divider()
                Button {
                    Self.markSeen()
                    dismiss()
                } label: {
                    Text("Continue").font(.headline).frame(maxWidth: .infinity).padding(.vertical, 6)
                }
                .buttonStyle(.borderedProminent)
                .padding(20)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { Self.markSeen(); dismiss() }
                }
            }
            .sheet(isPresented: $showingImprovements) { WhatsNewImprovementsView(release: release) }
            .sheet(item: $selectedItem) { WhatsNewDetailView(item: $0, version: release.version) }
        }
    }

    private var versionSelector: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Self.releases) { r in
                    let on = r.version == selectedVersion
                    Button {
                        withAnimation(.easeInOut(duration: 0.2)) { selectedVersion = r.version }
                    } label: {
                        HStack(spacing: 5) {
                            Text("v\(r.version)").font(.subheadline.weight(.semibold))
                            if r.version == Self.currentVersion {
                                Text("LATEST").font(.system(size: 9, weight: .bold))
                                    .padding(.horizontal, 5).padding(.vertical, 2)
                                    .background(on ? Color.white.opacity(0.25) : Theme.accent.opacity(0.15), in: Capsule())
                            }
                        }
                        .padding(.horizontal, 14).padding(.vertical, 7)
                        .background(on ? Theme.accent : Color(.tertiarySystemFill), in: Capsule())
                        .foregroundStyle(on ? .white : .primary)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.vertical, 4)
        }
    }

    private var improvementsCard: some View {
        Button { showingImprovements = true } label: {
            HStack(spacing: 12) {
                Image(systemName: "wrench.and.screwdriver.fill").font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(Theme.accent)
                    .frame(width: 38, height: 38)
                    .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                VStack(alignment: .leading, spacing: 3) {
                    Text("Bug Fixes & Improvements").font(.headline)
                    Text("\(release.improvementsAndFixes.count) more in v\(release.version)").font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .bold)).foregroundStyle(.tertiary)
            }
            .padding(12)
            .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}

/// One feature or fix: icon, title, description; tapping opens its detail sheet.
private struct WhatsNewRow: View {
    let item: WhatsNewItem
    var showsKind = false
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            HStack(alignment: .top, spacing: 14) {
                Image(systemName: item.icon).font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(item.tint)
                    .frame(width: 36, height: 36)
                    .background(item.tint.opacity(0.15), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Text(item.title).font(.headline)
                        if showsKind { KindBadge(item: item) }
                    }
                    Text(item.description).font(.subheadline).foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(.tertiary).padding(.top, 10)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct KindBadge: View {
    let item: WhatsNewItem

    var body: some View {
        let color: Color = switch item.kind {
        case .feature: item.tint
        case .improvement: .blue
        case .fix: .red
        }
        Text(item.kind.rawValue.uppercased()).font(.system(size: 10, weight: .bold))
            .padding(.horizontal, 6).padding(.vertical, 2)
            .background(color.opacity(0.15), in: Capsule())
            .foregroundStyle(color)
    }
}

/// The secondary list: a release's bug fixes and improvements.
struct WhatsNewImprovementsView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var selectedItem: WhatsNewItem?
    let release: ReleaseHistoryItem

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    VStack(alignment: .leading, spacing: 6) {
                        Label("Bug Fixes & Improvements", systemImage: "wrench.and.screwdriver.fill").font(.title2.bold())
                        Text("Wee Hours v\(release.version) · \(release.date)").font(.subheadline).foregroundStyle(.secondary)
                    }
                    ForEach(release.improvementsAndFixes) { item in
                        WhatsNewRow(item: item, showsKind: true) { selectedItem = item }
                    }
                }
                .padding(24)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .sheet(item: $selectedItem) { WhatsNewDetailView(item: $0, version: release.version) }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}

/// One item in full: its description, the optional deep dive and highlights.
struct WhatsNewDetailView: View {
    @Environment(\.dismiss) private var dismiss
    let item: WhatsNewItem
    let version: String

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    HStack(alignment: .top, spacing: 16) {
                        Image(systemName: item.icon).font(.system(size: 24, weight: .semibold))
                            .foregroundStyle(item.tint)
                            .frame(width: 52, height: 52)
                            .background(item.tint.opacity(0.15), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        VStack(alignment: .leading, spacing: 6) {
                            Text(item.title).font(.title3.bold())
                            HStack(spacing: 6) {
                                KindBadge(item: item)
                                Text("v\(version)").font(.system(size: 10, weight: .semibold))
                                    .padding(.horizontal, 7).padding(.vertical, 3)
                                    .background(Color(.tertiarySystemFill), in: Capsule())
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                    card { Text(item.description).font(.body).fixedSize(horizontal: false, vertical: true) }
                    if let detailed = item.detailedDescription {
                        card {
                            Label("Deep Dive", systemImage: "text.alignleft").font(.subheadline.bold()).foregroundStyle(.secondary)
                            Text(detailed).font(.body).lineSpacing(3).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    if let highlights = item.highlights, !highlights.isEmpty {
                        card {
                            Label("Key Highlights", systemImage: "checkmark.circle.fill").font(.subheadline.bold()).foregroundStyle(.secondary)
                            ForEach(highlights, id: \.self) { h in
                                HStack(alignment: .top, spacing: 10) {
                                    Image(systemName: "checkmark").font(.system(size: 11, weight: .bold))
                                        .foregroundStyle(item.tint).padding(.top, 4)
                                    Text(h).font(.subheadline).fixedSize(horizontal: false, vertical: true)
                                }
                            }
                        }
                    }
                }
                .padding(24)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 10, content: content)
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}
