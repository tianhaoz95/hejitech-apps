import FeedbackKit
import LogCore
import SwiftUI

struct MainView: View {
    @EnvironmentObject var model: AppModel
    @AppStorage(TabOrder.key) private var tabOrder = ""
    @AppStorage(TabOrder.hideSpeakKey) private var hideSpeak = false
    @AppStorage(SimpleMode.key) private var simpleMode = false
    /// The order the tab bar is drawn in. SwiftUI keeps stale icons when tabs are reordered in place,
    /// so a new order rebuilds the bar (.id) once you leave Settings → Tab bar, not while you drag.
    @State private var shownOrder: String?
    @AppStorage(NightMode.key) private var nightMode = NightMode.off
    @AppStorage(NightMode.fromKey) private var nightFrom = NightMode.defaultFrom
    @AppStorage(NightMode.toKey) private var nightTo = NightMode.defaultTo
    @AppStorage(NightMode.tintKey) private var nightTint = NightTint.amber
    @Environment(\.scenePhase) private var scenePhase
    @State private var showingWhatsNew = WhatsNewView.shouldShowAutomatically
    @State private var clock = Date()
    private let minute = Timer.publish(every: 60, on: .main, in: .common).autoconnect()

    private var nightOn: Bool { NightMode.isActive(nightMode, from: nightFrom, to: nightTo, now: clock) }
    private var showingHUD: Bool { nightMode != .off && (model.nightOpened || (nightOn && !model.nightDismissed)) }

    static let speak = BarItem.speak.rawValue

    /// What each item of the tab bar shows. Speak never shows anything: picking it starts listening
    /// and leaves you where you were (tabSelection).
    @ViewBuilder private func tabContent(_ item: BarItem) -> some View {
        switch item {
        case .home: HomeView()
        case .timeline: TimelineView()
        case .speak: Color.clear
        case .settings: SettingsView()
        }
    }

    /// The tab bar's selection, except that the mic item starts listening instead of being selected.
    private var tabSelection: Binding<String> {
        Binding(get: { model.screen }, set: { new in
            if new == Self.speak { if !model.thinking { model.startVoice() } } else { model.screen = new }
        })
    }

    var body: some View {
        if simpleMode {
            // nothing else to open: no tabs, sheets, voice or night screen until the parent PIN
            SimpleModeView().tint(Theme.accent).transition(.opacity)
        } else {
            full
        }
    }

    private var full: some View {
        TabView(selection: tabSelection) {
            // in the order chosen under Settings → Tab bar (this iPhone only)
            ForEach(TabOrder.shown(shownOrder ?? tabOrder, hideSpeak: hideSpeak)) { item in
                Tab(item.title, systemImage: item.icon, value: item.rawValue) { tabContent(item) }
            }
            if ["paywall", "agents", "watch", "glasses", "acknowledgements"].contains(model.screen) {
                Tab("More", systemImage: "ellipsis", value: model.screen) {
                    NavigationStack {
                        switch model.screen {
                        case "paywall": PaywallView()
                        case "watch": WatchSettingsView()
                        case "glasses": GlassesSettingsView()
                        case "acknowledgements": AcknowledgementsView()
                        default: AgentsView()
                        }
                    }
                }
            }
        }
        .id("\(shownOrder ?? tabOrder)|\(hideSpeak)")
        .tint(Theme.accent)
        .onAppear { shownOrder = tabOrder }
        .onReceive(NotificationCenter.default.publisher(for: TabOrder.changed)) { _ in shownOrder = tabOrder }
        .onChange(of: model.screen) { if shownOrder != tabOrder { shownOrder = tabOrder } }
        .sheet(item: $model.reviewing) { capture in
            ReviewSheet(capture: capture).presentationDetents([.medium, .large])
        }
        .sheet(isPresented: $showingWhatsNew) { WhatsNewView() }
        .sheet(item: $model.photoTarget) { AddPhotosSheet(entry: $0) }
        .overlay { if showingHUD { NightHUD(tint: nightTint) { withAnimation(.snappy) { model.closeNightScreen() } }.transition(.opacity) } }
        .overlay(alignment: .bottom) { ToastView().padding(.bottom, 64) }
        .overlay { if model.recording { ListeningView().transition(.opacity) } }
        .animation(.easeInOut(duration: 0.25), value: model.recording)
        .preferredColorScheme(nightOn || showingHUD ? .dark : nil)
        .onReceive(minute) { clock = $0 }
        .onChange(of: scenePhase) { _, phase in
            clock = Date()
            if phase == .background { model.nightDismissed = false; model.nightOpened = false }   // night screen again next time
        }
        .onChange(of: nightOn) { _, on in if !on { model.nightDismissed = false } }
        .onChange(of: model.screen, initial: true) { _, screen in FeedbackKit.currentScreen = screen }
        .task { if model.screen == "listening" { model.screen = "home"; model.startVoice() } }
        .onChange(of: model.reviews) { _, reviews in
            if model.screen == "review", model.reviewing == nil, let first = reviews.first {
                model.reviewing = first
                model.screen = "home"
            }
        }
    }
}

struct HomeView: View {
    @EnvironmentObject var model: AppModel
    @AppStorage(NightMode.key) private var nightMode = NightMode.off
    @AppStorage(NowRhythm.key) private var showRhythm = true
    @AppStorage(NowLayout.key) private var layout = ""
    @State private var arranging = false
    @State private var editing: LogEvent?
    @State private var showingSync = false
    @State private var now = Date()
    /// The sync badge, the one toolbar item that comes and goes. A pull to refresh syncs, and the
    /// badge appearing or leaving while the refresh control settles left the large title stuck
    /// low with a blank band above it, so it changes only once the refresh is over.
    @State private var badge = false
    @State private var refreshing = false
    private let tick = Timer.publish(every: 30, on: .main, in: .common).autoconnect()

    var body: some View {
        NavigationStack {
            let tiles = QuickTiles.available(model.household)
            let inTitle = model.shown.count > 1 && !arranging
            NowCards(order: NowLayout.order(layout, tiles: tiles), shown: items(tiles), arranging: arranging,
                     save: { layout = NowLayout.encode($0, tiles: tiles) },
                     header: inTitle ? AnyView(TitleWithSwitcher(title: title)) : nil) { card($0) }
            .navigationTitle(arranging ? "Arrange Now" : title)
            .switcherInTitle(inTitle)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    if !arranging {
                        SyncBadge(visible: badge) { showingSync = true }
                    } else if !layout.isEmpty {
                        Button("Reset") { withAnimation(.snappy) { layout = "" } }
                            .accessibilityLabel("Reset to default order")
                            .accessibilityIdentifier("arrangeReset")
                    }
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if !arranging { DutyButtons() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    if arranging {
                        Button("Done") { withAnimation(.snappy) { arranging = false } }
                            .fontWeight(.semibold)
                            .accessibilityIdentifier("arrangeDone")
                    } else {
                        moreMenu
                    }
                }
            }
            .sheet(isPresented: $showingSync) { SyncSheet().presentationDetents([.medium, .large]) }
            .sheet(item: $editing) { e in EditEventView(event: e) }
            .refreshable {
                refreshing = true
                await model.syncNow()
                Task {   // the list springs back once this returns; change the badge after that
                    try? await Task.sleep(for: .milliseconds(600))
                    refreshing = false
                }
            }
            .onChange(of: SyncBadge.wanted(model, now: now), initial: true) { _, wanted in if !refreshing { badge = wanted } }
            .onChange(of: refreshing) { _, r in if !r { badge = SyncBadge.wanted(model, now: now) } }
            .onReceive(tick) { now = $0 }
            .onAppear {   // automation: `-screen arrange` opens Now arranging (screenshots)
                if model.screen == "arrange" { model.screen = "home"; arranging = true }
            }
        }
    }

    /// Now's cards and buttons in this phone's order, leaving out the ones this household can't have.
    private func items(_ tiles: [String]) -> [NowItem] {
        NowLayout.order(layout, tiles: tiles).filter {
            NowLayout.available($0, tiles: tiles, household: model.household, localOnly: model.localOnly, rhythm: showRhythm)
        }
    }

    @ViewBuilder private func card(_ item: NowItem) -> some View {
        switch item {
        case .section(let s): card(s)
        case .tile(let key): QuickTileView(key: key, single: arranging)
        }
    }

    @ViewBuilder private func card(_ section: NowSection) -> some View {
        switch section {
        case .rhythm:
            RhythmCompare(log: model.log, child: model.shown.count == 1 ? model.shown.first?.id : nil, household: model.household) { editing = $0 }
                .padding()
                .background(Theme.card, in: RoundedRectangle(cornerRadius: 18))
        case .shiftNote:
            if let note = model.shiftNote { ShiftNoteCard(note: note, now: now) }
        case .status:
            // the status of the child(ren) picked in the title's switcher: no second switcher here
            StatusCard(now: now)
        case .photos:
            OngoingPhotosCard(now: now)
        case .partner:
            PartnerPulse(now: now)
        case .shiftDigest:
            if model.showingShiftDigest, let shift = model.shiftSummary(now: now) {
                ShiftDigestCard(shift: shift, now: now)
            }
        case .milkStash:
            MilkStashCard(now: now)
        case .review:
            if !model.reviews.isEmpty || !model.log.duplicates.isEmpty { ReviewBanner() }
        case .needsDetails:
            let shownIds = Set(model.shown.map(\.id))
            let blind = model.log.effective.filter { $0.needsDetails && shownIds.contains($0.babyId) }
            if !blind.isEmpty { NeedsDetailsCard(entries: blind.sorted { $0.occurredAt > $1.occurredAt }) }
        }
    }

    /// Arrange and the night screen, behind ⋯ so the top row keeps room for duty and the note.
    private var moreMenu: some View {
        Menu {
            Button { withAnimation(.snappy) { arranging = true } } label: { Label("Arrange Now", systemImage: "arrow.up.arrow.down") }
                .accessibilityIdentifier("arrangeNow")
            // whenever the night screen is on in Settings, here to open it, at any hour
            if nightMode != .off {
                Button { withAnimation(.snappy) { model.openNightScreen() } } label: { Label("Night screen", systemImage: "moon.fill") }
                    .accessibilityIdentifier("openNightScreen")
            }
        } label: { Image(systemName: "ellipsis") }
        .accessibilityLabel("More")
        .accessibilityIdentifier("nowMore")
    }

    /// The shown children's names; folded, the ones being logged for. Four or more: the household.
    private var title: String {
        let babies = model.shown.count > 1 ? model.targetBabies : model.shown
        return babies.count > 3 ? model.household.name : Household.names(babies)
    }

    static func age(_ birth: Date) -> String {
        let days = Calendar.current.dateComponents([.day], from: birth, to: Date()).day ?? 0
        return days == 1 ? "1 day" : days < 14 ? "\(days) days" : days < 120 ? "\(days / 7) weeks" : "\(days / 30) months"
    }
}

struct StatusCard: View {
    @EnvironmentObject var model: AppModel
    let now: Date

    var body: some View {
        let picked = model.shown.count > 1 ? model.targetBabies : []
        VStack(alignment: .leading, spacing: 10) {
            if picked.count > 1 {
                ForEach(picked) { b in
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Circle().fill(Theme.color(for: b, in: model.household)).frame(width: 9, height: 9)
                        Text(b.name).font(.subheadline.weight(.semibold))
                        Text(model.statuses[b.id]?.line(now: now, expecting: b.isExpected) ?? "…")
                            .font(.subheadline).foregroundStyle(.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            } else {
                let one = picked.first ?? model.shown.first
                let status = one.flatMap { model.statuses[$0.id] } ?? model.status
                if let one, !one.isExpected, let status {
                    StatusStrip(status: status, now: now,
                                feedEvery: ReminderPlanner.expectedFeedInterval(log: model.logs[one.id] ?? model.log,
                                                                               reminders: model.household.reminders, now: now))
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(status.line(now: now))
                        .accessibilityIdentifier("statusLine")
                } else {
                    Text(status?.line(now: now, expecting: one?.isExpected ?? false) ?? "…")
                        .font(.title3.weight(.semibold))
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("statusLine")
                }
            }
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 18))
    }
}

/// One child's status as four glanceable tiles (the same facts as `StatusSnapshot.line`, which stays
/// the VoiceOver text): last feed with a bar filling toward the next one, the breast side to start
/// on, the last diaper, and asleep or awake. A feed or sleep under way shows live.
struct StatusStrip: View {
    let status: StatusSnapshot
    let now: Date
    /// Minutes between feeds (`ReminderPlanner.expectedFeedInterval`): nil, no "next" shown.
    let feedEvery: Int?

    var body: some View {
        let cols = [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)]
        LazyVGrid(columns: cols, spacing: 8) {
            feedTile
            if let side = status.nextSide {
                StatTile(color: Theme.feed, icon: "heart.fill", label: "Next side") {
                    HStack(spacing: 8) {
                        Text(side == "left" ? "L" : "R")
                            .font(.system(size: 17, weight: .heavy, design: .rounded)).foregroundStyle(.white)
                            .frame(width: 30, height: 30).background(Theme.feed, in: Circle())
                        Text(side.capitalized)
                    }
                } sub: { Text("breast") }
            } else {
                StatTile(color: Theme.feed, icon: "heart.fill", label: "Next side") { Text("–") } sub: { Text("No nursing yet") }
            }
            StatTile(color: Theme.diaper, icon: "drop.fill", label: "Last diaper") {
                Ago(at: status.lastDiaperAt, now: now)
            } sub: { Text(status.lastDiaperAt.map { $0.formatted(date: .omitted, time: .shortened) } ?? "None yet") }
            if let since = status.sleepingSince {
                StatTile(color: Theme.sleep, icon: "moon.zzz.fill", label: "Asleep", live: true) {
                    Figures(text: StatusSnapshot.duration(now.timeIntervalSince(since)))
                } sub: { Text("since \(since.formatted(date: .omitted, time: .shortened))") }
            } else {
                StatTile(color: Theme.sleep, icon: "sun.max.fill", label: status.lastWakeAt == nil ? "Sleep" : "Awake") {
                    if let w = status.lastWakeAt { Figures(text: StatusSnapshot.duration(now.timeIntervalSince(w))) } else { Text("–") }
                } sub: { Text(status.lastWakeAt.map { "since \($0.formatted(date: .omitted, time: .shortened))" } ?? "None yet") }
            }
        }
    }

    @ViewBuilder private var feedTile: some View {
        if let since = status.openFeedSince {
            StatTile(color: Theme.feed, icon: "timer", label: "Feeding", live: true) {
                Figures(text: StatusSnapshot.duration(now.timeIntervalSince(since)))
            } sub: { Text("since \(since.formatted(date: .omitted, time: .shortened))") }
        } else if let last = status.lastFeedAt {
            let due = feedEvery.map { last.addingTimeInterval(Double($0) * 60) }
            let progress = feedEvery.map { min(1, now.timeIntervalSince(last) / (Double($0) * 60)) }
            StatTile(color: Theme.feed, icon: "waterbottle.fill", label: "Last feed", progress: progress) {
                Ago(at: last, now: now)
            } sub: {
                if let due {
                    if now >= due {
                        Text(now.timeIntervalSince(due) < 600 ? "Next feed due" : "Due \(StatusSnapshot.duration(now.timeIntervalSince(due))) ago")
                            .fontWeight(.semibold).foregroundStyle(Theme.accent)
                    } else {
                        Text("Next ~\(due.formatted(date: .omitted, time: .shortened))")
                    }
                } else {
                    Text(last.formatted(date: .omitted, time: .shortened))
                }
            }
        } else {
            StatTile(color: Theme.feed, icon: "waterbottle.fill", label: "Last feed") { Text("–") } sub: { Text("None yet") }
        }
    }
}

/// A tile: tinted icon and label, the big value, a small line under it, and optionally a bar.
private struct StatTile<Value: View, Sub: View>: View {
    let color: Color
    let icon: String
    let label: LocalizedStringKey
    var live = false
    var progress: Double? = nil
    @ViewBuilder let value: () -> Value
    @ViewBuilder let sub: () -> Sub

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 7) {
                Image(systemName: icon).font(.system(size: 12, weight: .bold)).foregroundStyle(color)
                    .frame(width: 24, height: 24).background(color.opacity(0.2), in: RoundedRectangle(cornerRadius: 8))
                Text(label).font(.footnote.weight(.semibold)).foregroundStyle(.secondary).lineLimit(1)
            }
            value().font(.system(size: 26, weight: .bold, design: .rounded)).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.6)
            HStack(spacing: 5) {
                if live { Circle().fill(color).frame(width: 7, height: 7) }
                sub().font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
            }
            if let progress {
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(color.opacity(0.2))
                        Capsule().fill(progress >= 1 ? Theme.accent : color).frame(width: max(5, g.size.width * progress))
                    }
                }.frame(height: 5)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, minHeight: 112, alignment: .topLeading)
        .background(color.opacity(0.1), in: RoundedRectangle(cornerRadius: 16))
    }
}

/// "2h40m" with the digits big and the units small, so the number is what the eye finds first.
private struct Figures: View {
    let text: String
    var body: some View {
        parts
    }
    private var parts: Text {
        var out = Text("")
        var run = ""
        var digits: Bool?
        func flush() {
            guard !run.isEmpty else { return }
            out = out + (digits == true ? Text(run) : Text(run).font(.system(size: 15, weight: .semibold, design: .rounded)).foregroundColor(.secondary))
            run = ""
        }
        for ch in text {
            let d = ch.isNumber
            if digits != nil && d != digits { flush() }
            digits = d; run.append(ch)
        }
        flush()
        return out
    }
}

/// Time since `at` as figures plus a small "ago"; "just now" under a minute.
private struct Ago: View {
    let at: Date?
    let now: Date
    var body: some View {
        if let at {
            if now.timeIntervalSince(at) < 60 { Text("just now") }
            else { Figures(text: StatusSnapshot.duration(now.timeIntervalSince(at)) + " ago") }
        } else { Text("–") }
    }
}

/// Now's top buttons: a note for the next shift, the shift summary when there is one, and duty
/// (household-wide, for every child): "I've got it" in one tap, "Hand off" when it's you.
struct DutyButtons: View {
    @EnvironmentObject var model: AppModel
    @State private var showingNote = false
    @State private var showingSummary = false

    var body: some View {
        let onDuty = model.log.duty?.caregiver
        let mine = onDuty != nil && onDuty == model.me
        Button { showingNote = true } label: { Image(systemName: "square.and.pencil") }
            .accessibilityLabel("Leave a note for the next shift")
            .accessibilityIdentifier("shiftNoteButton")
            .sheet(isPresented: $showingNote) { ShiftNoteSheet().presentationDetents([.medium]) }
        // its own sheet: the card on Now can sit anywhere the household arranged it, or off screen
        if model.shiftSummary() != nil {
            Button { showingSummary = true } label: { Image(systemName: "list.clipboard") }
                .accessibilityLabel("Shift summary")
                .accessibilityIdentifier("shiftSummaryButton")
                .sheet(isPresented: $showingSummary) {
                    SwiftUI.TimelineView(.periodic(from: .now, by: 60)) { ctx in
                        if let shift = model.shiftSummary(now: ctx.date) {
                            ScrollView {
                                ShiftDigestCard(shift: shift, now: ctx.date, onClose: { showingSummary = false }).padding()
                            }
                        }
                    }
                    .presentationDetents([.medium, .large])
                }
        }
        Button { model.setOnDuty(!mine) } label: {
            Image(systemName: mine ? "person.fill.checkmark" : onDuty == nil ? "person.badge.plus" : "person.2.fill")
                .foregroundStyle(mine ? Theme.accent : .primary)
        }
        .accessibilityLabel(mine ? "You're on duty. Hand off"
            : onDuty == nil ? "Nobody on duty. I've got it" : "\(model.household.caregiverName(onDuty)) is on duty. I've got it")
        .accessibilityIdentifier("dutyButton")
    }
}

/// Factual summary of the previous (or current) duty shift on hand-off.
struct ShiftDigestCard: View {
    @EnvironmentObject var model: AppModel
    let shift: ShiftSummary
    let now: Date
    /// In the summary sheet, the close button closes it; on Now it hides the card.
    var onClose: (() -> Void)? = nil

    var body: some View {
        let name = model.household.caregiverName(shift.caregiver)
        let dur = StatusSnapshot.duration(shift.endedAt.timeIntervalSince(shift.startedAt))
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("\(name)'s shift · \(dur)", systemImage: "arrow.triangle.2.circlepath.circle.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.accent)
                Spacer()
                Text("\(shift.startedAt.formatted(date: .omitted, time: .shortened))–\(shift.endedAt.formatted(date: .omitted, time: .shortened))")
                    .font(.caption).foregroundStyle(.secondary)
                Button {
                    if let onClose { onClose() } else { withAnimation(.snappy) { model.showingShiftDigest = false } }
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
                }
                .buttonStyle(.plain)
            }
            HStack(spacing: 12) {
                statChip(icon: "waterbottle.fill", color: Theme.feed,
                         label: shift.bottleMl > 0 ? "\(shift.feedCount) feed\(shift.feedCount == 1 ? "" : "s") · \(Int(shift.bottleMl)) ml" : "\(shift.feedCount) feed\(shift.feedCount == 1 ? "" : "s")")
                statChip(icon: "humidity.fill", color: Theme.diaper,
                         label: "\(shift.wetDiapers) wet · \(shift.dirtyDiapers) dirty")
                statChip(icon: "moon.zzz.fill", color: Theme.sleep,
                         label: shift.sleepSeconds > 0 ? StatusSnapshot.duration(shift.sleepSeconds) : "0m sleep")
            }
            if !shift.medications.isEmpty {
                let medLabels = shift.medications.map { m in m.dose.map { "\(m.medicine) \($0)" } ?? m.medicine }
                Label("Meds: " + medLabels.joined(separator: " · "), systemImage: "pills.fill")
                    .font(.caption).foregroundStyle(.secondary)
            }
            if !shift.notes.isEmpty {
                ForEach(shift.notes.prefix(2)) { n in
                    Label("“\(n.text)”", systemImage: "note.text")
                        .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.accent.opacity(0.10), in: RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).strokeBorder(Theme.accent.opacity(0.25), lineWidth: 1))
        .accessibilityIdentifier("shiftDigestCard")
    }

    private func statChip(icon: String, color: Color, label: String) -> some View {
        HStack(spacing: 5) {
            Image(systemName: icon).font(.caption2).foregroundStyle(color)
            Text(label).font(.caption.weight(.medium)).lineLimit(1)
        }
        .padding(.horizontal, 8).padding(.vertical, 5)
        .background(Color(.systemBackground).opacity(0.7), in: Capsule())
    }
}

/// Optional Milk Stash card (Settings → Tracking → Track milk stash): FIFO fridge & freezer inventory.
struct MilkStashCard: View {
    @EnvironmentObject var model: AppModel
    let now: Date
    @State private var showingPumpSheet = false

    var body: some View {
        let stash = model.log.milkStash(household: model.household, now: now)
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("Milk stash", systemImage: "drop.triangle.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.other)
                Spacer()
                Button { showingPumpSheet = true } label: {
                    Label("Log pump", systemImage: "plus.circle.fill").font(.caption.weight(.semibold))
                }
                .buttonStyle(.bordered).controlSize(.small)
            }
            if stash.expiringSoonCount > 0 || stash.expiredCount > 0 {
                HStack(spacing: 6) {
                    Image(systemName: stash.expiredCount > 0 ? "exclamationmark.octagon.fill" : "exclamationmark.triangle.fill")
                        .font(.caption)
                    Text(stash.expiredCount > 0
                         ? "\(stash.expiredCount) batch expired (CDC 4d fridge limit)"
                         : "\(stash.expiringSoonCount) batch expiring soon — use next (FIFO)")
                        .font(.caption.weight(.semibold))
                }
                .foregroundStyle(stash.expiredCount > 0 ? Color.red : Color.orange)
                .padding(.horizontal, 10).padding(.vertical, 6)
                .background((stash.expiredCount > 0 ? Color.red : Color.orange).opacity(0.12), in: RoundedRectangle(cornerRadius: 8))
            }
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("FRIDGE").font(.system(size: 10, weight: .bold)).foregroundStyle(.secondary)
                    Text("\(Int(stash.fridgeMl)) ml").font(.headline)
                    Text(stash.oldestFridgeAt.map { "Oldest · \(StatusSnapshot.duration(now.timeIntervalSince($0))) ago" } ?? "Empty")
                        .font(.caption2).foregroundStyle(.secondary)
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color(.systemBackground).opacity(0.6), in: RoundedRectangle(cornerRadius: 12))

                VStack(alignment: .leading, spacing: 2) {
                    Text("FREEZER").font(.system(size: 10, weight: .bold)).foregroundStyle(.secondary)
                    Text("\(Int(stash.freezerMl)) ml").font(.headline)
                    Text("\(stash.freezerBags) bag\(stash.freezerBags == 1 ? "" : "s")")
                        .font(.caption2).foregroundStyle(.secondary)
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color(.systemBackground).opacity(0.6), in: RoundedRectangle(cornerRadius: 12))
            }
            let fridgeBatches = stash.batches.filter { $0.location == "fridge" }
            if !fridgeBatches.isEmpty {
                VStack(alignment: .leading, spacing: 4) {
                    Text("FIFO FRIDGE BATCHES").font(.system(size: 9, weight: .bold)).foregroundStyle(.secondary)
                    ForEach(fridgeBatches.prefix(3)) { batch in
                        HStack {
                            Text("\(Int(batch.ml)) ml")
                                .font(.caption.weight(.medium))
                            Spacer()
                            Text(expiryLabel(batch))
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(batch.isExpired ? .red : batch.isExpiringSoon ? .orange : .secondary)
                        }
                    }
                }
                .padding(8)
                .background(Color(.systemBackground).opacity(0.4), in: RoundedRectangle(cornerRadius: 8))
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: 18))
        .sheet(isPresented: $showingPumpSheet) {
            PumpSheet().presentationDetents([.medium])
        }
        .accessibilityIdentifier("milkStashCard")
    }

    private func expiryLabel(_ batch: MilkStash.Batch) -> String {
        if batch.isExpired { return "Expired (CDC 4d)" }
        let diff = batch.expiresAt.timeIntervalSince(now)
        if diff <= 86400 {
            let hours = max(1, Int(diff / 3600))
            return "Expires in \(hours)h"
        } else {
            let days = Int(ceil(diff / 86400))
            return "Expires in \(days)d"
        }
    }
}

struct PumpSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var ml: Double = 120
    @State private var side = "both"
    @State private var storage = "fridge"
    @State private var at = Date()

    var body: some View {
        NavigationStack {
            Form {
                Section("Amount") {
                    Stepper("\(Int(ml)) ml", value: $ml, in: 10...500, step: 10)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach([60, 90, 120, 150, 180, 240], id: \.self) { preset in
                                Button("\(preset) ml") { ml = Double(preset) }
                                    .buttonStyle(.bordered).controlSize(.small)
                                    .tint(Int(ml) == preset ? Theme.other : .secondary)
                            }
                        }
                    }
                }
                Section("Details") {
                    Picker("Side", selection: $side) {
                        Text("Both").tag("both")
                        Text("Left").tag("left")
                        Text("Right").tag("right")
                    }
                    .pickerStyle(.segmented)
                    if model.household.trackMilkStash {
                        Picker("Storage", selection: $storage) {
                            Text("Fridge").tag("fridge")
                            Text("Freezer").tag("freezer")
                            Text("Fed right away").tag("fed")
                        }
                        .pickerStyle(.segmented)
                    }
                    DatePicker("When", selection: $at, in: ...Date())
                }
            }
            .navigationTitle("Log pumping")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Log") {
                        var fields: [String: FieldValue] = ["side": .string(side), "amount_ml": .number(ml)]
                        if model.household.trackMilkStash { fields["storage"] = .string(storage) }
                        model.log("pump", fields, at: at, for: Array(model.target.prefix(1)))
                        dismiss()
                    }
                }
            }
        }
    }
}

// MARK: - Several children: status per child and the Log-for bar

/// Every shown child's status side by side, and "Log for" choosing who the buttons below log
/// for. Folds to one line for a long stretch with one child.
/// "Log for  Mia | Leo | Both": any number of children, plus everyone at once.
struct LogForBar: View {
    @EnvironmentObject var model: AppModel
    /// In the title row: no "Log for" label, and the chips don't scroll.
    var inTitle = false

    var body: some View {
        let all = model.shown.map(\.id)
        HStack(spacing: inTitle ? 2 : 8) {
            if !inTitle {
                Text("Log for").font(.footnote.weight(.semibold)).foregroundStyle(.secondary).padding(.leading, 6)
            }
            let chips = HStack(spacing: inTitle ? 0 : 4) {
                ForEach(model.shown) { b in
                    chip(b.name, color: Theme.color(for: b, in: model.household), on: model.target == [b.id]) { model.setTarget([b.id]) }
                }
                chip(all.count == 2 ? "Both" : "All", color: Theme.accent, on: Set(model.target) == Set(all) && all.count > 1) { model.setTarget(all) }
            }
            if inTitle {
                chips
            } else {
                ScrollView(.horizontal, showsIndicators: false) { chips }
            }
        }
        .padding(4)
        .background(Theme.card, in: Capsule())
    }

    private func chip(_ title: String, color: Color, on: Bool, action: @escaping () -> Void) -> some View {
        Button { withAnimation(.snappy) { action() } } label: {
            HStack(spacing: 5) {
                if title != "Both" && title != "All" { Circle().fill(on ? .white : color).frame(width: 7, height: 7) }
                Text(title).font(.subheadline.weight(.semibold))
            }
            .padding(.horizontal, inTitle ? 10 : 12).padding(.vertical, 7)
            .foregroundStyle(on ? .white : .primary)
            .background(on ? color : .clear, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("logFor-\(title)")
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

struct ReviewBanner: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(model.reviews.prefix(3)) { c in
                HStack {
                    Button { model.reviewing = c } label: {
                        HStack {
                            Image(systemName: "questionmark.bubble.fill").foregroundStyle(Theme.accent)
                            VStack(alignment: .leading) {
                                Text("“\(c.transcript ?? "")”").lineLimit(1)
                                Text("\(c.surface.rawValue) · \(c.capturedAt.formatted(date: .omitted, time: .shortened)) · tap to choose")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .contextMenu {
                        Button("Keep as a note", systemImage: "note.text") { model.dismiss(c) }
                        Button("Discard", systemImage: "trash", role: .destructive) { model.discard(c) }
                    }
                    Button { model.discard(c) } label: {
                        Image(systemName: "xmark.circle.fill")
                            .font(.title3)
                            .foregroundStyle(.secondary)
                            .frame(minWidth: 44, minHeight: 44)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Discard “\(c.transcript ?? "")”")
                    .accessibilityIdentifier("discardReview")
                }
            }
            ForEach(model.log.duplicates, id: \.duplicate) { flag in
                DuplicateRow(flag: flag)
            }
        }
        .padding()
        .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 18))
    }
}

struct DuplicateRow: View {
    @EnvironmentObject var model: AppModel
    let flag: DuplicateFlag

    var body: some View {
        let a = model.log.all.first { $0.id == flag.original }
        let b = model.log.all.first { $0.id == flag.duplicate }
        VStack(alignment: .leading, spacing: 6) {
            Label(model.household.active.count > 1 ? a.map { "Possible duplicate · \(model.household.babyName($0.babyId))" } ?? "Possible duplicate" : "Possible duplicate",
                  systemImage: "square.on.square").font(.subheadline.weight(.semibold))
            ForEach([a, b].compactMap { $0 }, id: \.id) { e in
                Text("\(VoiceInterpreter.label(type: e.type, fields: e.fields)) · \(e.occurredAt.formatted(date: .omitted, time: .shortened)) · \(model.household.caregiverName(e.loggedBy)) on \(e.provenance.surface.rawValue)")
                    .font(.caption).foregroundStyle(.secondary)
            }
            HStack {
                Button("Merge") { model.resolveDuplicate(flag, merge: true) }.buttonStyle(.borderedProminent)
                Button("Keep both") { model.resolveDuplicate(flag, merge: false) }.buttonStyle(.bordered)
            }
            .controlSize(.small)
        }
    }
}

struct Tile: View {
    let title: String
    let subtitle: String
    let icon: String
    let color: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Image(systemName: icon).font(.title2).foregroundStyle(color)
            Text(title).font(.headline).foregroundStyle(.primary)
            Text(subtitle).font(.caption).foregroundStyle(.secondary)
        }
        .padding()
        .frame(maxWidth: .infinity, minHeight: 96, alignment: .leading)
        .background(color.opacity(0.14), in: RoundedRectangle(cornerRadius: 18))
    }
}

struct ActionTile: View {
    let title: String
    let subtitle: String
    let icon: String
    let color: Color
    let action: () -> Void
    var backdate: ((Date) -> Void)? = nil
    /// "Making it now": tells the other caregivers' phones (Start bottle).
    var announce: (() -> Void)? = nil
    /// Finishing something under way: a tap asks when it ended (now, a few minutes ago or a picked
    /// time), never before `since`, the time it started.
    var since: Date? = nil
    @State private var pickingTime = false
    @State private var customTime = Date()

    var body: some View {
        if let since, let backdate {
            Menu {
                Button { action() } label: { Label("Now", systemImage: "clock") }
                ForEach([5, 10, 15, 30].filter { Date().addingTimeInterval(-Double($0 * 60)) > since.addingTimeInterval(60) }, id: \.self) { mins in
                    Button { backdate(Date().addingTimeInterval(-Double(mins * 60))) } label: {
                        Label("\(mins) min ago", systemImage: "clock.arrow.circlepath")
                    }
                }
                Button {
                    customTime = Date()
                    pickingTime = true
                } label: { Label("Pick a time…", systemImage: "calendar.badge.clock") }
            } label: { Tile(title: title, subtitle: subtitle, icon: icon, color: color) }
            .sensoryFeedback(.success, trigger: title)
            .sheet(isPresented: $pickingTime) { timeSheet(from: since) }
        } else {
            plain
        }
    }

    private func timeSheet(from: Date?) -> some View {
        NavigationStack {
            Form {
                if let from {
                    DatePicker("Ended", selection: $customTime, in: from...max(from, Date()))
                } else {
                    DatePicker("When", selection: $customTime, in: ...Date())
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { pickingTime = false } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Log") {
                        backdate?(customTime)
                        pickingTime = false
                    }
                    .accessibilityIdentifier("pickTimeLog")
                }
            }
        }
        .presentationDetents([.height(240)])
    }

    private var plain: some View {
        Button(action: action) { Tile(title: title, subtitle: subtitle, icon: icon, color: color) }
            .buttonStyle(.plain)
            .sensoryFeedback(.success, trigger: title)
            .contextMenu {
                if let announce {
                    Button { announce() } label: { Label("I'm making it · tell the household", systemImage: "person.wave.2") }
                    Divider()
                }
                if let backdate {
                    Button { action() } label: { Label("Just now", systemImage: "clock") }
                    ForEach([5, 10, 15, 30], id: \.self) { mins in
                        Button {
                            backdate(Date().addingTimeInterval(-Double(mins * 60)))
                        } label: {
                            Label("\(mins) min ago", systemImage: "clock.arrow.circlepath")
                        }
                    }
                    Button {
                        customTime = Date().addingTimeInterval(-15 * 60)
                        pickingTime = true
                    } label: {
                        Label("Pick a time…", systemImage: "calendar.badge.clock")
                    }
                }
            }
            .sheet(isPresented: $pickingTime) { timeSheet(from: nil) }
    }
}

/// First-foods & reactions sheet for `feed.solids`: food chips, Top-9 allergens, amount and reaction.
struct SolidsSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var selectedFoods: Set<String> = []
    @State private var customFood = ""
    @State private var amount = "some"
    @State private var reaction = "none"
    @State private var at = Date()

    static let commonFoods = [
        "avocado", "banana", "sweet potato", "oatmeal", "apple", "pear", "carrot", "peas",
        "egg", "peanut", "yogurt", "salmon", "wheat", "tofu", "strawberries", "blueberries", "chicken"
    ]
    static let reactions: [(key: String, label: String)] = [
        ("none", "No reaction"),
        ("rash", "Rash"),
        ("hives", "Hives"),
        ("spit_up", "Spit-up"),
        ("gas", "Gas"),
        ("vomiting", "Vomiting"),
        ("diarrhea", "Diarrhea"),
    ]

    var body: some View {
        let log = model.target.first.flatMap { model.logs[$0] } ?? model.log
        let summary = log.solidsSummary()
        NavigationStack {
            Form {
                Section("Foods") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            ForEach(Self.commonFoods, id: \.self) { food in
                                let on = selectedFoods.contains(food)
                                let isAllergen = SolidsSummary.topAllergens.contains { $0.keywords.contains(where: { food.contains($0) }) }
                                Button {
                                    if on { selectedFoods.remove(food) } else { selectedFoods.insert(food) }
                                } label: {
                                    HStack(spacing: 4) {
                                        if isAllergen { Image(systemName: "allergens").font(.caption2) }
                                        Text(food.capitalized)
                                    }
                                    .font(.subheadline.weight(.medium))
                                    .padding(.horizontal, 10).padding(.vertical, 6)
                                    .foregroundStyle(on ? .white : .primary)
                                    .background(on ? Theme.feed : Color(.tertiarySystemFill), in: Capsule())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    HStack {
                        TextField("Add another food…", text: $customFood)
                        if !customFood.trimmingCharacters(in: .whitespaces).isEmpty {
                            Button("Add") {
                                let clean = customFood.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                                if !clean.isEmpty { selectedFoods.insert(clean); customFood = "" }
                            }
                        }
                    }
                }
                Section("How much & reaction") {
                    Picker("Amount", selection: $amount) {
                        Text("Taste").tag("taste")
                        Text("Some").tag("some")
                        Text("Most").tag("most")
                        Text("All").tag("all")
                    }
                    .pickerStyle(.segmented)
                    Picker("Reaction", selection: $reaction) {
                        ForEach(Self.reactions, id: \.key) { r in Text(r.label).tag(r.key) }
                    }
                    DatePicker("When", selection: $at, in: ...Date())
                }
                Section("Top-9 allergens & foods tried (\(summary.triedFoods.count))") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            ForEach(SolidsSummary.topAllergens, id: \.key) { allergen in
                                let count = summary.allergenCounts[allergen.key] ?? 0
                                HStack(spacing: 4) {
                                    Image(systemName: count > 0 ? "checkmark.circle.fill" : "circle.dashed")
                                        .foregroundStyle(count > 0 ? .green : .secondary)
                                    Text("\(allergen.label) (\(count)×)")
                                }
                                .font(.caption)
                                .padding(.horizontal, 8).padding(.vertical, 4)
                                .background(Color(.tertiarySystemFill), in: Capsule())
                            }
                        }
                    }
                    if !summary.reactions.isEmpty {
                        ForEach(summary.reactions.prefix(3)) { r in
                            Label("\(r.foods.capitalized): \(r.reaction.replacingOccurrences(of: "_", with: " ")) (\(r.occurredAt.formatted(date: .abbreviated, time: .omitted)))",
                                  systemImage: "exclamationmark.triangle.fill")
                                .font(.caption).foregroundStyle(.orange)
                        }
                    }
                }
            }
            .navigationTitle("Solids")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Log") {
                        var fields: [String: FieldValue] = ["amount": .string(amount)]
                        var allFoods = Array(selectedFoods).sorted()
                        let extra = customFood.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                        if !extra.isEmpty, !allFoods.contains(extra) { allFoods.append(extra) }
                        if !allFoods.isEmpty { fields["foods"] = .string(allFoods.joined(separator: ",")) }
                        if reaction != "none" { fields["reaction"] = .string(reaction) }
                        model.log("feed.solids", fields, at: at)
                        dismiss()
                    }
                    .accessibilityIdentifier("solidsLog")
                }
            }
        }
    }
}

/// Settings → Voice → Quick capture (this phone only, off by default): log the top guess instead
/// of asking (LogService.processVoice `quickCapture`).
enum QuickCapture {
    static let key = "quickCapture"
}

struct ToastView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        if let toast = model.toast {
            HStack {
                if toast.reopen?.action == "Log it" {
                    Image(systemName: "note.text").foregroundStyle(.secondary)
                } else if toast.reopen?.action == "Undo" {
                    Image(systemName: "trash").foregroundStyle(.secondary)
                } else {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                }
                Text(toast.text).lineLimit(2)
                Spacer()
                if let id = toast.undo, !toast.together, let e = model.log.all.first(where: { $0.id == id }),
                   !SystemType.all.contains(e.type) || e.type == SystemType.note, model.can(.photos) {
                    Button { model.photoTarget = e } label: { Image(systemName: "camera.fill") }
                        .accessibilityLabel("Add photos")
                        .accessibilityIdentifier("toastAddPhotos")
                }
                if let id = toast.undo { Button(toast.together ? "Undo all" : "Undo") { model.undo(id, together: toast.together) }.bold() }
                if let reopen = toast.reopen { Button(reopen.action) { model.reopen(reopen) }.bold() }
            }
            .padding()
            .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 16))
            .padding(.horizontal)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .task(id: toast.id) {
                try? await Task.sleep(for: .seconds(10))     // undo window
                if model.toast?.id == toast.id { withAnimation { model.toast = nil } }
            }
            .accessibilityIdentifier("toast")
        }
    }
}

/// Pick mode (top two) or the full list for an uncertain voice entry.
struct ReviewSheet: View {
    @EnvironmentObject var model: AppModel
    let capture: Capture

    var body: some View {
        let interp = capture.interpretation
        NavigationStack {
            List {
                Section {
                    Text("“\(capture.transcript ?? "")”").font(.title3)
                    Text("\(capture.surface.rawValue) · \(capture.capturedAt.formatted(date: .omitted, time: .shortened))" + (interp.map { " · \($0.modelVersion)" } ?? ""))
                        .font(.caption).foregroundStyle(.secondary)
                }
                Section(interp?.tier == .pick ? "Did you mean" : "Choose what to log") {
                    ForEach(Array((interp?.candidates ?? []).enumerated()), id: \.offset) { i, c in
                        Button { model.choose(capture, candidate: i) } label: {
                            HStack {
                                Image(systemName: Theme.icon(for: c.type)).foregroundStyle(Theme.color(for: c.type)).frame(width: 28)
                                VStack(alignment: .leading) {
                                    Text(c.label).foregroundStyle(.primary)
                                    Text(c.occurredAt.formatted(date: .omitted, time: .shortened)).font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                Text("\(Int(c.probability * 100))%").font(.caption.monospacedDigit()).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
                Section {
                    Button("None of these · keep as a note") { model.dismiss(capture) }
                    Button("Discard this recording", role: .destructive) { model.discard(capture) }
                        .accessibilityIdentifier("discardRecording")
                } footer: {
                    Text("Discard logs nothing, not even a note.")
                }
            }
            .navigationTitle("Check this entry")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

/// Several children: the names and the Log-for switcher share one row, as the web app's header
/// does, instead of the switcher taking a row of its own below the cards. It is the first row of
/// Now's scroll view, standing in for the large title (switcherInTitle hides that one), because
/// a control in the navigation bar's large title area can't be tapped.
struct TitleWithSwitcher: View {
    let title: String

    var body: some View {
        HStack(spacing: 8) {
            Text(title)
                .font(.largeTitle.bold())
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 4)
            LogForBar(inTitle: true).fixedSize()
        }
        .padding(.top, -6)
    }
}

/// A large title with a control at its right, as the first row of a screen's content (the web
/// app's header): Now's and Timeline's child switchers. Pair with `switcherInTitle`.
struct TitleRow<Trailing: View>: View {
    let title: String
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 8) {
            Text(title)
                .font(.largeTitle.bold())
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 4)
            trailing().fixedSize()
        }
    }
}

/// Pills in a capsule, LogForBar's look: one per choice, the chosen one filled with its color.
struct SwitchPills: View {
    struct Choice: Identifiable {
        let id: String
        let label: String
        let color: Color
        let dot: Bool
        let on: Bool
        let pick: () -> Void
    }
    let choices: [Choice]

    var body: some View {
        HStack(spacing: 0) {
            ForEach(choices) { c in
                Button { withAnimation(.snappy) { c.pick() } } label: {
                    HStack(spacing: 5) {
                        if c.dot { Circle().fill(c.on ? .white : c.color).frame(width: 7, height: 7) }
                        Text(c.label).font(.subheadline.weight(.semibold))
                    }
                    .padding(.horizontal, 10).padding(.vertical, 7)
                    .foregroundStyle(c.on ? .white : .primary)
                    .background(c.on ? c.color : .clear, in: Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("switch-\(c.label)")
                .accessibilityAddTraits(c.on ? .isSelected : [])
            }
        }
        .padding(4)
        .background(Theme.card, in: Capsule())
    }
}

extension View {
    /// With TitleWithSwitcher in the content, the bar keeps its buttons and shows no title of its own.
    @ViewBuilder
    func switcherInTitle(_ on: Bool) -> some View {
        if on {
            toolbarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .principal) { Color.clear.frame(width: 1, height: 1) } }
        } else {
            self
        }
    }
}

/// The tab bar's items. Speak is an action, not a screen: it starts listening.
enum BarItem: String, CaseIterable, Identifiable {
    case home, timeline, speak, settings
    var id: String { rawValue }
    var title: String { [.home: "Now", .timeline: "Timeline", .speak: "Speak", .settings: "Settings"][self]! }
    var icon: String { [.home: "moon.stars.fill", .timeline: "list.bullet.rectangle", .speak: "mic.fill", .settings: "gearshape.fill"][self]! }
}

/// The tab bar's order, chosen per phone under Settings → Tab bar: "home,timeline,speak,settings".
enum TabOrder {
    static let key = "tabOrder"
    /// Posted when Settings → Tab bar closes, so the bar is redrawn in the new order.
    static let changed = Notification.Name("weehours.tabOrderChanged")
    static let standard: [BarItem] = [.home, .timeline, .settings, .speak]
    /// Settings → Hide the Speak button: no mic in the tab bar or on the night screen, so it can't be
    /// tapped by mistake. Siri, widgets, the Action Button and the watch still start listening.
    static let hideSpeakKey = "hideSpeakButton"

    /// The items the tab bar shows: the saved order, without Speak when it's hidden.
    static func shown(_ saved: String, hideSpeak: Bool) -> [BarItem] {
        decode(saved).filter { !(hideSpeak && $0 == .speak) }
    }

    /// The saved order, keeping every item once: unknown names are dropped and missing ones added at the end.
    static func decode(_ saved: String) -> [BarItem] {
        var items: [BarItem] = []
        for name in saved.split(separator: ",") {
            if let item = BarItem(rawValue: String(name)), !items.contains(item) { items.append(item) }
        }
        return items.isEmpty ? standard : items + standard.filter { !items.contains($0) }
    }

    static func encode(_ items: [BarItem]) -> String { items == standard ? "" : items.map(\.rawValue).joined(separator: ",") }
}

/// Settings → Tab bar: drag the items into the order you want.
struct TabOrderView: View {
    @AppStorage(TabOrder.key) private var tabOrder = ""

    var body: some View {
        List {
            Section {
                ForEach(TabOrder.decode(tabOrder)) { item in
                    Label(item.title, systemImage: item.icon)
                        .accessibilityIdentifier("tabOrder-\(item.rawValue)")
                }
                .onMove { from, to in
                    var items = TabOrder.decode(tabOrder)
                    items.move(fromOffsets: from, toOffset: to)
                    tabOrder = TabOrder.encode(items)
                }
            } footer: {
                Text("Drag to put the buttons at the bottom of the screen in the order you want, Speak included. This iPhone only.")
            }
            if !tabOrder.isEmpty {
                Section { Button("Reset to the standard order") { tabOrder = "" } }
            }
        }
        .environment(\.editMode, .constant(.active))
        .onDisappear { NotificationCenter.default.post(name: TabOrder.changed, object: nil) }
        .navigationTitle("Tab bar")
        .navigationBarTitleDisplayMode(.inline)
    }
}
