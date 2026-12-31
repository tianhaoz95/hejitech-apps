import FeedbackKit
import AuthenticationServices
import BackgroundTasks
import Foundation
import LayaRuntime
import LogCore
import SwiftUI
import WatchConnectivity

/// App state and the actions every screen uses. All writes go through `LogService`.
@MainActor
final class AppModel: ObservableObject {
    enum Phase { case loading, signedOut, needsHousehold, ready }

    struct Toast: Identifiable, Equatable {
        let id = UUID()
        let text: String
        let undo: UUID?
        /// Undo takes back every entry logged together (one per child).
        var together = false
        /// A sentence kept as a note ("Log it") or a quick-capture guess ("Change"): reopens it.
        var reopen: Reopen? = nil
        struct Reopen: Equatable { let capture: UUID, events: [UUID], action: String }
    }

    @Published var phase: Phase = .loading
    @Published var household = Household() {
        didSet { normalizeTarget() }
    }
    /// The household's log (every child): Timeline, duplicates, duty.
    @Published var log = DerivedLog(events: [])
    /// Each shown child's log and status line.
    @Published var logs: [UUID: DerivedLog] = [:]
    @Published var statuses: [UUID: StatusSnapshot] = [:]
    /// The first shown child's status (single-child surfaces: watch, Live Activity fallback).
    @Published var status: StatusSnapshot?
    /// Who Now's quick actions log for (the Log-for bar); always shown children.
    @Published var target: [UUID] = [] {
        didSet { SharedStore.setLogFor(target) }
    }
    /// Children hidden on this phone (Settings → Children).
    @Published var hidden = SharedStore.hiddenChildren {
        didSet { SharedStore.hiddenChildren = hidden; normalizeTarget(); Task { await refresh() } }
    }
    /// The Log-for panel folded to one line, for a long stretch with one child.
    @AppStorage("logForCollapsed") var collapsed = false
    @Published var reviews: [Capture] = []
    @Published var entitlement: Entitlement?
    @Published var toast: Toast?
    /// The entry the "add photos" sheet is for (opened from the toast after logging).
    @Published var photoTarget: LogEvent?
    @Published var reviewing: Capture?
    @Published var error: String?
    @Published var recording = false
    @Published var thinking = false
    @Published var liveTranscript = ""
    @Published var showingShiftDigest = false
    /// The night screen put away until the app next goes to the background.
    @Published var nightDismissed = false
    /// The night screen opened from the moon on Now, also outside its scheduled hours.
    @Published var nightOpened = false

    /// The moon on Now: the night screen now, whatever the time.
    func openNightScreen() {
        nightDismissed = false
        nightOpened = true
    }

    /// Swipe down on the night screen: the full app until the app next goes to the background.
    func closeNightScreen() {
        nightDismissed = true
        nightOpened = false
    }
    @Published var snoozedUntil: [PlannedReminder.Kind: Date] = [:]
    @Published var lastSync: Date?
    @Published var syncError: String?
    /// Set when the server ended this phone's session: the sign-in screen explains that the
    /// household and the entries waiting to upload are kept for the same account.
    @Published var sessionExpiredNotice: String? = SharedStore.defaults.string(forKey: "sessionExpiredNotice")
    @Published var tokens: [AccessToken] = []
    @Published var grants: [OAuthGrant] = []
    /// Entries saved on this phone that haven't reached the server yet (the outbox).
    @Published var pending: [LogEvent] = []
    /// Heads-ups from other caregivers' phones (Realtime broadcast), until they expire.
    @Published var partnerActivity: [PartnerActivity] = []
    /// Shift notes this phone has read and put away.
    @AppStorage("dismissedShiftNotes") private var dismissedShiftNotesRaw = ""

    @AppStorage("backendURL") var backendURL = BackendConfig.standard.url.absoluteString
    @AppStorage("anonKey") var anonKey = BackendConfig.standard.anonKey
    @AppStorage("decisionBackend") var decisionBackendRaw = DecisionBackend.onDevice.rawValue
    @AppStorage("devServer") var devServer = "http://127.0.0.1:8089"

    let models = ModelManagerHolder.shared
    let speechModels = SpeechModelHolder.shared
    private let recorder = Recorder()
    private let transcriber = WhisperTranscriber()
    /// Writes down what a beta tester says over a screen video, on this phone.
    var transcribeSession: @Sendable (URL) async throws -> [SpokenLine] {
        { [transcriber] url in try await transcriber.commentary(fileURL: url).map { SpokenLine(time: $0.time, text: $0.text) } }
    }
    private(set) var backend: SupabaseClient
    private(set) var service: LogService?
    private var watch: WatchBridge?
    private var notifications: NotificationHandler?
    private var livePreviewTask: Task<Void, Never>?
    private var lastPreviewedSpeechSamples: Int = 0
    private var completedPreviewTranscript: String = ""
    private let presence = PresenceChannel()
    private var changedSync: Task<Void, Never>?
    private var settingsSyncTask: Task<Void, Never>?
    private var settingsSyncGen: UInt64 = 0
    var photoSyncTask: Task<Void, Never>?
    var inFlightPhotoDownloads: [UUID: Task<URL?, Never>] = [:]
    private struct PendingWatchAudio {
        let url: URL
        let capturedAt: Date
        let baby: UUID?
    }
    private var pendingWatchAudio: [PendingWatchAudio] = []

    /// Local-only mode: the household lives on this phone with no account. Everything that only
    /// needs the phone works; signing in later uploads the log (`attachAccount`).
    @Published var localOnly = SharedStore.defaults.bool(forKey: "localOnly") {
        didSet { SharedStore.defaults.set(localOnly, forKey: "localOnly") }
    }

    /// A stable caregiver id for this phone while there is no account.
    var localUserId: UUID {
        if let s = SharedStore.defaults.string(forKey: "localUserId"), let id = UUID(uuidString: s) { return id }
        let id = UUID()
        SharedStore.defaults.set(id.uuidString, forKey: "localUserId")
        return id
    }

    var me: UUID? { localOnly ? localUserId : backend.session?.userId }
    var decisionBackend: DecisionBackend {
        get { DecisionBackend(rawValue: decisionBackendRaw) ?? .keywords }
        set { decisionBackendRaw = newValue.rawValue; Task { await rebuildInterpreter() } }
    }
    var email: String? { backend.session?.email }

    init() {
        Self.forgetSessionAfterReinstall()
        backend = SupabaseClient(config: BackendConfig.standard)
        backend = makeBackend()
    }

    /// The Keychain outlives the app, so a fresh install would otherwise pick up the previous
    /// install's session and land on household setup for an account the user never chose here.
    /// A fresh install has no launch marker and no cached household; updates keep their session.
    private static func forgetSessionAfterReinstall() {
        let marker = "launchedBefore"
        guard !UserDefaults.standard.bool(forKey: marker) else { return }
        UserDefaults.standard.set(true, forKey: marker)
        if SharedStore.household == nil, !SharedStore.defaults.bool(forKey: "localOnly") { Keychain.set(nil, for: "session") }
    }

    private func makeBackend() -> SupabaseClient {
        let config = BackendConfig(url: URL(string: backendURL) ?? BackendConfig.standard.url, anonKey: anonKey)
        let session = Keychain.get("session").flatMap { try? LogCoding.decoder.decode(AuthSession.self, from: $0) }
        let client = SupabaseClient(config: config, session: session)
        client.onSessionChange = { s in Keychain.set(s.flatMap { try? LogCoding.encoder.encode($0) }, for: "session") }
        client.onSessionExpired = { [weak self] in Task { @MainActor in self?.sessionExpired() } }
        return client
    }

    // MARK: lifecycle

    /// Launch arguments for simulator automation and screenshots (ignored when absent):
    /// `-autoSignIn parent1@example.com -demoText "finished, drank half" -screen timeline`
    @Published var screen = UserDefaults.standard.string(forKey: "screen") ?? "home"

    private var started = false

    /// Runs once per launch. It's called from a `.task`, which SwiftUI runs again whenever the root
    /// view reappears (for example after a full-screen modal like FeedbackKit's editor is dismissed).
    func start() async {
        guard !started else { return }
        started = true
        watch = WatchBridge(model: self)
        notifications = NotificationHandler(model: self)
        if backend.session == nil, let email = UserDefaults.standard.string(forKey: "autoSignIn") {
            _ = try? await backend.signIn(email: email, password: UserDefaults.standard.string(forKey: "autoPassword") ?? "newborn-dev")
        }
        if let names = UserDefaults.standard.string(forKey: "localSetup"), SharedStore.household == nil {
            localOnly = true   // automation: `-localSetup Mia` (or "Mia,Leo" for twins) sets up a local-only household
            let born = Date().addingTimeInterval(-21 * 86400)
            let babies = names.split(separator: ",").enumerated().map { Baby(name: String($1).trimmingCharacters(in: .whitespaces), birthDate: born, position: $0) }
            var h = Household(babies: babies)
            if let c = UserDefaults.standard.string(forKey: "categories") {   // `-categories all` or "bath,potty"
                h.categories = c == "all" ? EventRegistry.shared.categories.map(\.id) : c.split(separator: ",").map(String.init)
            }
            let along = UserDefaults.standard.integer(forKey: "expecting")   // `-expecting 28`: the first child is 28 weeks along
            if along > 0, !h.babies.isEmpty {
                h.babies[0].birthDate = nil
                h.babies[0].dueDate = Calendar.current.date(byAdding: .day, value: (40 - along) * 7, to: Date())
                h.trackMovementsIfExpecting()
            }
            await createHousehold(h, displayName: "Alex")
            return
        }
        await route()
        if localOnly, let email = UserDefaults.standard.string(forKey: "attachAccount") {   // automation
            await attachAccount(email: email, password: "newborn-dev", create: true, inviteCode: nil)
        }
    }

    /// Picks the screen from the current session and household: at launch and after every sign-in.
    func route() async {
        if localOnly {
            if let h = SharedStore.household { await enter(h) } else { phase = .needsHousehold }
            return
        }
        if backend.session == nil { phase = .signedOut; return }
        clearSessionExpiredNotice()
        if let h = SharedStore.household, SharedStore.me == backend.session?.userId {
            await enter(h)
            Task { await syncNow() }
            return
        }
        do {
            if let h = try await backend.myHousehold() {
                await enter(h)
                await syncNow()
            } else { phase = .needsHousehold }
        } catch {
            self.error = error.localizedDescription
            phase = .signedOut
        }
    }

    /// The children this phone shows on Now, in order.
    var shown: [Baby] {
        let list = household.active.filter { !hidden.contains($0.id) }
        return list.isEmpty ? household.active : list
    }

    var targetBabies: [Baby] { target.compactMap { household.baby($0) } }

    private func normalizeTarget() {
        let ids = shown.map(\.id)
        let kept = target.filter(ids.contains)
        let next = kept.isEmpty ? (SharedStore.logFor(household).filter(ids.contains).nilIfEmpty ?? Array(ids.prefix(1))) : kept
        if next != target { target = next }
    }

    /// Log for one child, or for every shown child.
    func setTarget(_ ids: [UUID]) { target = ids.isEmpty ? Array(shown.prefix(1).map(\.id)) : ids }

    private func enter(_ h: Household) async {
        household = h
        SharedStore.household = h
        SharedStore.me = me
        guard let me else { return }
        do {
            let s = LogService(store: try SharedStore.store(), household: h, me: me,
                               interpreter: VoiceInterpreter(model: models.model(for: decisionBackend, devServer: devServer), calibration: .bundled),
                               transcriber: transcriber, backend: localOnly ? nil : backend)
            service = s
            phase = .ready
            prewarmModels()
            await refresh()
            drainPendingWatchAudio()
            setForeground(UIApplication.shared.applicationState != .background)
            if let demo = UserDefaults.standard.string(forKey: "demoText") {
                try? await Task.sleep(for: .seconds(1))
                await handle(transcript: demo)
            }
            if !UserDefaults.standard.bool(forKey: "skipPermissions") { await ReminderScheduler.requestPermission() }
            await setUpPro()
            // `-demoPhotos <n>`: n generated pictures on the newest entry (screenshots and checks)
            let demoPhotos = UserDefaults.standard.integer(forKey: "demoPhotos")
            if demoPhotos > 0, let newest = log.effective.last {
                attachPhotos((0..<demoPhotos).compactMap { PhotoFiles.sample($0) }, to: newest)
            }
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// Load Whisper and Laya in the background at launch, so the first voice entry doesn't pay
    /// for the one-time Core ML compile and model load. Laya is freed on a memory warning and
    /// reloads the next time the mic is tapped.
    private func prewarmModels() {
        Task(priority: .utility) { [transcriber, service] in
            await transcriber.warmUp()
            await service?.interpreter.model.warmUp()
        }
        guard memoryObserver == nil else { return }
        memoryObserver = NotificationCenter.default.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in
                if let laya = await self?.service?.interpreter.model as? LayaDecisionModel { await laya.unload() }
            }
        }
    }

    private var memoryObserver: NSObjectProtocol?

    func rebuildInterpreter() async {
        await service?.setInterpreter(VoiceInterpreter(model: models.model(for: decisionBackend, devServer: devServer), calibration: .bundled))
    }

    // MARK: auth & household

    func signIn(email: String, password: String, create: Bool) async {
        do {
            backend = makeBackend()
            _ = create ? try await backend.signUp(email: email, password: password) : try await backend.signIn(email: email, password: password)
            await route()
        } catch { self.error = error.localizedDescription }
    }

    /// Where Supabase sends the browser back after Google sign-in (allow-listed in the shared project).
    static let authRedirect = "weehours://login-callback"

    /// Google through Supabase in the system browser sheet (PKCE), with the shared HEJI Google client.
    func signInWithGoogle(using session: WebAuthenticationSession) async {
        do {
            backend = makeBackend()
            let (url, verifier) = backend.oauthStart(provider: "google", redirect: Self.authRedirect)
            let callback = try await session.authenticate(using: url, callbackURLScheme: "weehours")
            let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
            guard let code = items.first(where: { $0.name == "code" })?.value else {
                let reason = items.first(where: { $0.name == "error_description" })?.value ?? "no code in the callback"
                throw BackendError.decode(reason.replacingOccurrences(of: "+", with: " "))
            }
            _ = try await backend.exchangeCode(code, verifier: verifier)
            await route()
        } catch let e as ASWebAuthenticationSessionError where e.code == .canceledLogin {
            return
        } catch { self.error = "Google sign-in failed: \(error.localizedDescription)" }
    }

    func signInWithApple(_ result: Result<ASAuthorization, Error>) async {
        do {
            guard case .success(let auth) = result, let cred = auth.credential as? ASAuthorizationAppleIDCredential,
                  let token = cred.identityToken.flatMap({ String(data: $0, encoding: .utf8) }) else {
                if case .failure(let e) = result { throw e }
                return
            }
            _ = try await backend.signIn(provider: "apple", idToken: token)
            await route()
        } catch { self.error = "Apple sign-in needs the hosted project configured: \(error.localizedDescription)" }
    }

    func signOut() {
        clearSessionExpiredNotice()
        presence.disconnect()
        changedSync?.cancel()
        changedSync = nil
        settingsSyncGen &+= 1
        settingsSyncTask?.cancel()
        settingsSyncTask = nil
        photoSyncTask?.cancel()
        photoSyncTask = nil
        for (_, task) in inFlightPhotoDownloads { task.cancel() }
        inFlightPhotoDownloads.removeAll()
        for item in pendingWatchAudio { try? FileManager.default.removeItem(at: item.url) }
        pendingWatchAudio.removeAll()
        // this phone's photo copies belong to the household being left
        try? FileManager.default.removeItem(at: PhotoFiles.directory)
        PhotoFiles.pendingUploads = []
        PhotoFiles.pendingDeletes = []
        if let store = service?.store {
            try? store.deleteAll()
        } else {
            try? SharedStore.store().deleteAll()
        }
        setCachedServerEntitlement(nil, for: household.id)
        if let storedHouseholdId = SharedStore.household?.id {
            setCachedServerEntitlement(nil, for: storedHouseholdId)
        }
        backend.signOut()
        service = nil
        entitlement = nil
        SharedStore.household = nil
        SharedStore.me = nil
        SharedStore.snapshot = nil
        SharedStore.snapshots = [:]
        hidden = []
        SharedStore.hiddenChildren = []
        SharedStore.setLogFor([])
        SharedStore.reloadWidgets()
        localOnly = false
        phase = .signedOut
    }

    /// The server refused this phone's session for good (signed out on another device or the
    /// website, a reused refresh token). Unlike `signOut()` this keeps the household, its photos and
    /// the outbox: signing in again with the same account goes straight back and uploads them.
    func sessionExpired() {
        guard !localOnly, phase != .signedOut else { return }
        let waiting = (try? service?.store.unsyncedEvents().count) ?? pending.count
        let notice = waiting > 0
            ? "You were signed out. Sign in again with the same account: the \(waiting) \(waiting == 1 ? "entry" : "entries") waiting on this phone will upload then."
            : "You were signed out. Sign in again with the same account to keep syncing."
        sessionExpiredNotice = notice
        SharedStore.defaults.set(notice, forKey: "sessionExpiredNotice")
        syncError = nil
        service = nil
        phase = .signedOut
    }

    private func clearSessionExpiredNotice() {
        sessionExpiredNotice = nil
        SharedStore.defaults.removeObject(forKey: "sessionExpiredNotice")
    }

    /// "Use without an account": set up the household on this phone only.
    func useWithoutAccount() {
        localOnly = true
        phase = .needsHousehold
    }

    /// Trial and purchases while local-only (no server to record them).
    var localEntitlement: Entitlement {
        get {
            if let d = SharedStore.defaults.data(forKey: "entitlement"), let e = try? LogCoding.decoder.decode(Entitlement.self, from: d) { return e }
            let e = Entitlement(trialStartedAt: Date())   // the 14-day trial starts on this phone
            SharedStore.defaults.set(try? LogCoding.encoder.encode(e), forKey: "entitlement")
            return e
        }
        set { SharedStore.defaults.set(try? LogCoding.encoder.encode(newValue), forKey: "entitlement") }
    }

    func createHousehold(_ h: Household, displayName: String) async {
        if localOnly {
            var h = h
            h.caregivers = [Caregiver(id: localUserId, name: displayName)]
            SharedStore.defaults.set(displayName, forKey: "displayName")
            _ = localEntitlement   // starts the trial
            await enter(h)
            return
        }
        do {
            guard let userId = backend.session?.userId else {
                self.error = BackendError.notSignedIn.localizedDescription
                return
            }
            var h = h
            h.caregivers = [Caregiver(id: userId, name: displayName)]
            try await backend.createHousehold(h, displayName: displayName)
            if let saved = try await backend.myHousehold() { await enter(saved) }
        } catch { self.error = error.localizedDescription }
    }

    func join(code: String, displayName: String) async {
        do {
            try await backend.joinHousehold(code: code, displayName: displayName)
            if let saved = try await backend.myHousehold() { await enter(saved) }
        } catch { self.error = error.localizedDescription }
    }

    /// Your own name, role and quiet hours, as the household sees them. The role and quiet hours
    /// travel with the household's settings; the name is your membership's (`set_display_name`).
    func saveProfile(name: String, role: String?, quietStart: Int? = nil, quietEnd: Int? = nil) async {
        guard let me, let i = household.caregivers.firstIndex(where: { $0.id == me }) else { return }
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedRole = role?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let role = trimmedRole.isEmpty ? nil : trimmedRole
        var h = household
        if !name.isEmpty { h.caregivers[i].name = name }
        h.caregivers[i].role = role
        h.caregivers[i].quietStart = quietStart
        h.caregivers[i].quietEnd = quietEnd
        guard h != household else { return }
        SharedStore.defaults.set(h.caregivers[i].name, forKey: "displayName")
        await save(h)
        guard !localOnly, !name.isEmpty else { return }
        do { try await backend.setDisplayName(name) } catch {
            syncError = "Your name is saved on this phone; it will reach the household when you're online."
        }
    }

    var activeSnoozeUntil: Date? { snoozedUntil.values.max() }

    func snoozeReminder(_ kind: PlannedReminder.Kind, minutes: Int) {
        snoozedUntil[kind] = Date().addingTimeInterval(TimeInterval(minutes * 60))
        toast = Toast(text: "Snoozed \(minutes)m", undo: nil)
        Task { await refresh() }
    }

    func snoozeReminders(minutes: Int) {
        if minutes <= 0 {
            snoozedUntil.removeAll()
            toast = Toast(text: "Reminders resumed", undo: nil)
        } else {
            let until = Date().addingTimeInterval(TimeInterval(minutes * 60))
            snoozedUntil[.feed] = until
            snoozedUntil[.diaper] = until
            toast = Toast(text: "Snoozed \(minutes)m", undo: nil)
        }
        Task { await refresh() }
    }

    var passBaseURL: String {
        backendURL.contains("127.0.0.1") || backendURL.contains("localhost") ? "http://127.0.0.1:8788" : "https://weehours.hejitech.workers.dev"
    }

    func createCaregiverPass(name: String, hours: Int, note: String) async -> String? {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "|", with: " ")
        let cleanNote = note.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "|", with: " ")
        let expires = Int(Date().addingTimeInterval(Double(hours * 3600)).timeIntervalSince1970)
        let meta = "pass:\(cleanName.isEmpty ? "Caregiver" : cleanName)|\(expires)|\(cleanNote)"
        if localOnly {
            return "\(passBaseURL)/pass/wh_local_\(UUID().uuidString.prefix(8))"
        }
        defer { Task { await loadTokens() } }
        do {
            let token = try await backend.createAccessToken(name: meta, scope: "write")
            return "\(passBaseURL)/pass/\(token)"
        } catch {
            self.error = error.localizedDescription
            return nil
        }
    }

    // MARK: Even G2 glasses

    struct GlassesPairing: Equatable {
        let code: String
        let createdAt: Date
        let expiresAt: Date
    }

    /// Paired glasses: `glasses:<label>` access tokens the Worker created when a code was redeemed.
    var glasses: [AccessToken] { tokens.filter { $0.name.hasPrefix("glasses:") } }

    /// A 6-digit code the glasses' page in the Even app trades for a device token
    /// (`services/web/src/worker/glasses.ts`). Asking again replaces the previous code.
    func glassesPairingCode() async -> GlassesPairing? {
        do {
            let jwt = try await backend.sessionToken()
            var req = URLRequest(url: URL(string: "\(passBaseURL)/api/glasses/pairing-code")!)
            req.httpMethod = "POST"
            req.timeoutInterval = 15
            req.setValue("Bearer \(jwt)", forHTTPHeaderField: "Authorization")
            let (data, resp) = try await URLSession.shared.data(for: req)
            let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
            guard (resp as? HTTPURLResponse)?.statusCode == 200, let code = obj["code"] as? String else {
                self.error = obj["error"] as? String ?? "Couldn't get a pairing code. Check your connection and try again."
                return nil
            }
            let iso = ISO8601DateFormatter()
            iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            let expires = (obj["expires_at"] as? String).flatMap(iso.date(from:)) ?? Date().addingTimeInterval(600)
            return GlassesPairing(code: code, createdAt: Date(), expiresAt: expires)
        } catch {
            self.error = error.localizedDescription
            return nil
        }
    }

    func invite(as role: Caregiver.Access = .parent) async -> String? {
        do { return try await backend.createInvite(role: role.rawValue) } catch { self.error = error.localizedDescription; return nil }
    }

    // MARK: roles and avatars (Settings → Household → a person)

    /// What this phone's member may do beyond logging (a phone without an account: everything).
    func can(_ p: Permission) -> Bool { localOnly || household.can(p, me: me) }
    var myAccess: Caregiver.Access { localOnly ? .owner : household.member(me)?.level ?? .parent }

    /// Whether you may change (edit) or undo an entry; the server skips what you may not.
    func mayChange(_ e: LogEvent, edit: Bool = false) -> Bool {
        localOnly || household.mayChange(e, in: log.all, me: me, edit: edit)
    }

    /// Runs a household change on the server, then reads the household back.
    private func member(_ work: @escaping () async throws -> Void) async -> Bool {
        do {
            try await work()
            if let remote = try await backend.myHousehold() {
                household = remote
                SharedStore.household = remote
                await service?.setHousehold(remote)
            }
            announceChange()
            return true
        } catch {
            self.error = error.localizedDescription
            return false
        }
    }

    @discardableResult func setMember(_ id: UUID, access: Caregiver.Access, perms: [String: Bool]) async -> Bool {
        await member { try await self.backend.setMember(id, access: access, perms: perms) }
    }
    @discardableResult func transferOwnership(to id: UUID) async -> Bool { await member { try await self.backend.transferOwnership(to: id) } }
    @discardableResult func removeMember(_ id: UUID) async -> Bool { await member { try await self.backend.removeMember(id) } }
    @discardableResult func setAvatar(_ id: UUID, _ key: String?) async -> Bool { await member { try await self.backend.setAvatar(id, key) } }

    /// Saved on the phone first; the server copy is coalesced so rapid toggles never race, and
    /// retried on the next sync when offline.
    func save(_ h: Household) async {
        var h = h
        h.trackMovementsIfExpecting()
        household = h
        SharedStore.household = h
        await service?.setHousehold(h)
        await refresh()
        guard !localOnly else { return }
        SharedStore.defaults.set(true, forKey: "settingsPending")
        settingsSyncGen &+= 1
        let gen = settingsSyncGen
        settingsSyncTask?.cancel()
        settingsSyncTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled, let self, self.settingsSyncGen == gen else { return }
            defer { if self.settingsSyncGen == gen { self.settingsSyncTask = nil } }
            let latest = self.household
            do {
                try await self.backend.saveSettings(latest)
                if self.settingsSyncGen == gen, self.household == latest {
                    SharedStore.defaults.set(false, forKey: "settingsPending")
                }
                self.announceChange()
            } catch {
                if self.settingsSyncGen == gen {
                    SharedStore.defaults.set(true, forKey: "settingsPending")
                    self.syncError = "Settings saved on this phone; they'll sync when you're online."
                }
            }
        }
    }

    /// Permanently deletes a child profile and all of their entries, captures and photos.
    /// Returns true on success so Settings can dismiss the editor without re-saving.
    func deleteBaby(_ id: UUID) async -> Bool {
        guard household.canDeleteBaby(id),
              let fallback = household.active.first(where: { $0.id != id })?.id else {
            self.error = "At least one active child must remain in the household."
            return false
        }
        let deletedName = household.baby(id)?.name ?? "Child"
        let photoEvents = (try? service?.store.events().filter { $0.babyId == id && $0.type == SystemType.photo }) ?? []
        let householdPrefix = household.id.uuidString.lowercased()
        let storageKeys: [String] = photoEvents.compactMap { e in
            guard let path = e.string("path") else { return nil }
            return "\(householdPrefix)/\(path)"
        }
        if !localOnly {
            do {
                try await backend.deleteBaby(id)
            } catch {
                self.error = error.localizedDescription
                return false
            }
            for key in storageKeys {
                try? await backend.deletePhoto(key: key)
            }
        }
        purgeLocalBabyData(id, reassignHouseholdEventsTo: fallback, photoIds: photoEvents.map(\.id), storageKeys: storageKeys)
        var next = household
        next.babies.removeAll { $0.id == id }
        household = next
        SharedStore.household = next
        hidden.remove(id)
        await service?.setHousehold(next)
        await refresh()
        if !localOnly { announceChange() }
        toast = Toast(text: "Deleted \(deletedName)", undo: nil)
        return true
    }

    private func purgeLocalBabyData(_ id: UUID, reassignHouseholdEventsTo fallback: UUID?, photoIds: [UUID]? = nil, storageKeys: [String] = []) {
        let ids = photoIds ?? ((try? service?.store.events().filter { $0.babyId == id && $0.type == SystemType.photo }.map(\.id)) ?? [])
        for pid in ids {
            try? FileManager.default.removeItem(at: PhotoFiles.url(pid))
            inFlightPhotoDownloads[pid]?.cancel()
            inFlightPhotoDownloads[pid] = nil
        }
        if !ids.isEmpty {
            let removed = Set(ids)
            PhotoFiles.pendingUploads.removeAll { removed.contains($0) }
        }
        if !storageKeys.isEmpty {
            let removedKeys = Set(storageKeys)
            PhotoFiles.pendingDeletes.removeAll { removedKeys.contains($0) }
        }
        try? service?.store.deleteBaby(id, reassignHouseholdEventsTo: fallback)
    }

    /// Re-homes the local log into an authenticated household session.
    private func attachSession(_ session: AuthSession, inviteCode: String?) async throws {
        guard localOnly, let service else { return }
        var attached = false
        defer { if !attached { backend.signOut() } }
        let name = SharedStore.defaults.string(forKey: "displayName") ?? "Parent"
        var target: Household
        if let code = inviteCode, !code.isEmpty {
            try await backend.joinHousehold(code: code, displayName: name)
            guard let joined = try await backend.myHousehold() else { throw SupabaseClientError.noHousehold }
            target = joined
        } else if let existing = try await backend.myHousehold() {
            target = existing      // this account already has a household: merge into it
        } else {
            var h = household
            h.caregivers = [Caregiver(id: session.userId, name: name)]
            try await backend.createHousehold(h, displayName: name)
            target = try await backend.myHousehold() ?? h
        }
        // children keep their ids in a household made from this one; joining another, they're matched by name
        let local = household.babies
        try service.store.rehome(household: target.id, baby: { id in
            if target.baby(id) != nil { return id }
            let name = local.first { $0.id == id }?.name.lowercased()
            return target.active.first { $0.name.lowercased() == name }?.id ?? target.babyId
        }, caregiver: (localUserId, session.userId))
        localOnly = false
        attached = true
        self.service = nil
        await enter(target)
        await syncNow()
        toast = Toast(text: "Signed in · your log is syncing", undo: nil)
    }

    func attachAccountWithApple(_ result: Result<ASAuthorization, Error>, inviteCode: String?) async {
        do {
            guard case .success(let auth) = result, let cred = auth.credential as? ASAuthorizationAppleIDCredential,
                  let token = cred.identityToken.flatMap({ String(data: $0, encoding: .utf8) }) else {
                if case .failure(let e) = result { throw e }
                return
            }
            backend = makeBackend()
            let session = try await backend.signIn(provider: "apple", idToken: token)
            try await attachSession(session, inviteCode: inviteCode)
        } catch { self.error = "Apple sign-in failed: \(error.localizedDescription)" }
    }

    func attachAccountWithGoogle(using session: WebAuthenticationSession, inviteCode: String?) async {
        do {
            backend = makeBackend()
            let (url, verifier) = backend.oauthStart(provider: "google", redirect: Self.authRedirect)
            let callback = try await session.authenticate(using: url, callbackURLScheme: "weehours")
            let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
            guard let code = items.first(where: { $0.name == "code" })?.value else {
                let reason = items.first(where: { $0.name == "error_description" })?.value ?? "no code in the callback"
                throw BackendError.decode(reason.replacingOccurrences(of: "+", with: " "))
            }
            let authSession = try await backend.exchangeCode(code, verifier: verifier)
            try await attachSession(authSession, inviteCode: inviteCode)
        } catch let e as ASWebAuthenticationSessionError where e.code == .canceledLogin {
            return
        } catch { self.error = "Google sign-in failed: \(error.localizedDescription)" }
    }

    /// Sign in (or create an account) and move the local log into a household on the server:
    /// either a new household made from this one, or your partner's (with an invite code).
    /// Entries never left the phone, so they are re-homed before their first upload.
    func attachAccount(email: String, password: String, create: Bool, inviteCode: String?) async {
        guard localOnly else { return }
        do {
            backend = makeBackend()
            let session = create ? try await backend.signUp(email: email, password: password) : try await backend.signIn(email: email, password: password)
            try await attachSession(session, inviteCode: inviteCode)
        } catch { self.error = error.localizedDescription }
    }

    enum SupabaseClientError: Error, LocalizedError {
        case noHousehold
        var errorDescription: String? { "That invite didn't lead to a household." }
    }

    /// Settings → Delete account & data: the household (files, then rows) and then the rest of the
    /// user's Wee Hours rows, which the Worker deletes (`services/web/src/worker/account.ts`); the
    /// shared HEJI login stays for other apps. An Apple account
    /// first confirms with Apple, so the Worker can revoke the app's Sign in with Apple token.
    func deleteAllData() async {
        if localOnly {
            try? FileManager.default.removeItem(at: PhotoFiles.directory)
            PhotoFiles.pendingUploads = []
            try? service?.store.deleteAll()
            SharedStore.household = nil
            service = nil
            localOnly = false
            phase = .signedOut
            return
        }
        do {
            let appleCode = signedInWithApple ? await AppleReauthorization().authorizationCode() : nil
            try await backend.deleteHouseholdData()
            try await deleteLogin(appleCode: appleCode)
            try service?.store.deleteAll()
            signOut()
        } catch { self.error = error.localizedDescription }
    }

    /// The session's provider is in the access token's `app_metadata` (a Supabase JWT).
    var signedInWithApple: Bool {
        guard let token = backend.session?.accessToken else { return false }
        let parts = token.split(separator: ".")
        guard parts.count == 3 else { return false }
        var b64 = parts[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        b64 += String(repeating: "=", count: (4 - b64.count % 4) % 4)
        guard let data = Data(base64Encoded: b64),
              let claims = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let meta = claims["app_metadata"] as? [String: Any] else { return false }
        return meta["provider"] as? String == "apple" || (meta["providers"] as? [String])?.contains("apple") == true
    }

    private func deleteLogin(appleCode: String?) async throws {
        let jwt = try await backend.sessionToken()
        var req = URLRequest(url: URL(string: "\(passBaseURL)/api/account/delete")!)
        req.httpMethod = "POST"
        req.timeoutInterval = 30
        req.setValue("Bearer \(jwt)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: appleCode.map { ["apple_authorization_code": $0] } ?? [:])
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard (resp as? HTTPURLResponse)?.statusCode == 200 else {
            let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
            throw DeleteLoginError(message: obj?["error"] as? String ?? "Your data was deleted, but your sign-in wasn't. Try again.")
        }
    }

    struct DeleteLoginError: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    // MARK: reading

    func refresh() async {
        guard let service else { return }
        do {
            log = try await service.derived()
            let children = try await service.derivedByChild(shown)
            logs = Dictionary(uniqueKeysWithValues: children.map { ($0.0.id, $0.1) })
            var all: [UUID: StatusSnapshot] = [:]
            for b in shown { all[b.id] = try await service.status(baby: b.id) }
            statuses = all
            status = shown.first.flatMap { all[$0.id] }
            reviews = try service.store.captures().filter { $0.status == .needsReview }.sorted { $0.capturedAt > $1.capturedAt }
            pending = localOnly ? [] : try service.store.unsyncedEvents().sorted { $0.loggedAt < $1.loggedAt }
            partnerActivity.removeAll { $0.until < Date() }
            await SharedStore.publish(from: service)
            // Reminders are Pro after the trial: with none allowed, the scheduled ones are cleared.
            if let me { ReminderScheduler.apply(allows(.reminders) ? ReminderPlanner.plan(logs: children, household: household, me: me, now: Date(), snoozedUntil: snoozedUntil) : []) }
            let named = shown.count > 1
            if !UserDefaults.standard.bool(forKey: "skipPermissions") {
                SessionActivities.sync(shown.compactMap { b in all[b.id].map { (b, $0) } }, named: named)
            }
            watch?.push(children: shown.compactMap { b in all[b.id].map { (b, $0) } }, target: target)
        } catch { self.error = error.localizedDescription }
    }

    func syncNow() async {
        guard let service, !localOnly else { await refresh(); return }
        if SharedStore.defaults.bool(forKey: "settingsPending") {
            let latest = household
            if (try? await backend.saveSettings(latest)) != nil, household == latest {
                SharedStore.defaults.set(false, forKey: "settingsPending")
            }
        } else if settingsSyncTask == nil, let remote = try? await backend.myHousehold(), remote != household {
            let old = household
            let remoteIds = Set(remote.babies.map(\.id))
            let fallback = remote.active.first?.id
            for removed in old.babies where !remoteIds.contains(removed.id) {
                purgeLocalBabyData(removed.id, reassignHouseholdEventsTo: fallback)
                hidden.remove(removed.id)
            }
            household = remote
            SharedStore.household = remote
            await service.setHousehold(remote)
        }
        do {
            try await service.sync()
            lastSync = Date()
            syncError = nil
        } catch {
            // offline is normal: the outbox keeps everything until the next sync
            syncError = error.localizedDescription
            print("[sync] \(error)")
        }
        await refresh()
        await syncPhotos()
    }

    // MARK: writing

    /// "Diaper · wet", naming the children when the household has several ("… · Mia + Leo").
    func label(_ events: [LogEvent]) -> String {
        guard let e = events.first else { return "" }
        var text = VoiceInterpreter.label(type: e.type, fields: e.fields)
        if household.active.count > 1 {
            text += " · " + events.map { household.babyName($0.babyId) }.joined(separator: " + ")
        }
        return text
    }

    private func did(_ events: [LogEvent], undoable: Bool = true) async {
        guard let e = events.first else { return }
        toast = Toast(text: label(events), undo: undoable ? e.id : nil, together: events.count > 1)
        await refresh()
        Task { await syncNow(); announceChange() }
    }

    private func did(_ e: LogEvent?, undoable: Bool = true) async {
        await did(e.map { [$0] } ?? [], undoable: undoable)
    }

    func perform(_ body: @escaping (LogService) async throws -> LogEvent?) {
        guard let service else { return }
        Task {
            do { await did(try await body(service)) } catch { self.error = error.localizedDescription }
        }
    }

    /// Runs a quick action for each child in `babies` (default: the Log-for target), written
    /// together so one Undo takes them all back. Children it doesn't apply to return nil.
    func performEach(_ babies: [UUID]? = nil, _ body: @escaping @Sendable (isolated LogService, UUID, [String: FieldValue]) throws -> LogEvent?) {
        guard let service else { return }
        let ids = babies ?? target
        Task {
            do { await did(try await service.forEach(ids, body)) } catch { self.error = error.localizedDescription }
        }
    }

    /// The children among `ids` an entry of `type` is for: movements only for children not born
    /// yet, everything else only for born ones (a "Both" target can mix the two).
    func babies(_ ids: [UUID], for type: String) -> [UUID] {
        guard let category = EventRegistry.shared.type(type)?.category else { return ids }
        return ids.filter { household.baby($0)?.canLog(category: category) ?? true }
    }

    /// Logs one entry for each child in `babies` (default: the Log-for target) the type is for.
    func log(_ type: String, _ fields: [String: FieldValue] = [:], at: Date = Date(), for babies: [UUID]? = nil) {
        let ids = self.babies(babies ?? target, for: type)
        guard !ids.isEmpty else { return }
        performEach(ids) { s, baby, group in
            try s.log(type: type, fields: fields.merging(group) { $1 }, occurredAt: at, provenance: Provenance(surface: .phone, input: .tap), baby: baby)
        }
    }

    /// Simple mode's one-tap bottle: a finished feed ending now, started the usual bottle length
    /// ago, the usual amount. The finish needs details, so a parent's phone asks how much went down
    /// (and the times can be fixed on the Timeline). One Undo takes back both entries.
    func logEstimatedBottle(for babies: [UUID]? = nil) {
        let ids = self.babies(babies ?? target, for: "feed.bottle.start")
        guard let service, !ids.isEmpty else { return }
        let now = Date()
        let lengths = Dictionary(uniqueKeysWithValues: ids.map { ($0, usualBottleLength(for: $0, now: now)) })
        let group: [String: FieldValue] = ["group": .string(UUID().uuidString)]
        Task {
            do {
                let events = try await service.forEach(ids) { s, baby, _ in
                    let p = Provenance(surface: .phone, input: .tap)
                    try s.log(type: "feed.bottle.start", fields: group, occurredAt: now.addingTimeInterval(-(lengths[baby] ?? 900)), provenance: p, baby: baby)
                    return try s.log(type: "feed.bottle.finish", fields: group.merging(["consumed_fraction": .number(1), LogEvent.needsDetails: .bool(true)]) { $1 },
                                     occurredAt: now, provenance: p, baby: baby)
                }
                await did(events)
                if let e = events.first { toast = Toast(text: "Bottle logged", undo: e.id, together: true) }
            } catch { self.error = error.localizedDescription }
        }
    }

    /// How long this child's bottles usually take: the median of the last 10 finished ones in two
    /// weeks (3–60 min), else 15 min; never reaching back before the last feed ended.
    func usualBottleLength(for baby: UUID, now: Date = Date()) -> TimeInterval {
        let sessions = (logs[baby] ?? log).sessions.filter { ($0.babyId == nil || $0.babyId == baby) && $0.kind == .bottle && !$0.abandoned }
        let recent = sessions.compactMap { s -> TimeInterval? in
            guard let a = s.start, let b = s.end, b > a, b > now.addingTimeInterval(-14 * 86_400) else { return nil }
            let d = b.timeIntervalSince(a)
            return (180...3600).contains(d) ? d : nil
        }
        let last10 = Array(recent.suffix(10)).sorted()
        var d = last10.isEmpty ? 900 : last10[last10.count / 2]
        let feeds = (logs[baby] ?? log).sessions.filter { $0.kind == .bottle || $0.kind == .breast }
        if let lastEnd = feeds.compactMap(\.end).filter({ $0 <= now }).max() { d = min(d, max(60, now.timeIntervalSince(lastEnd) - 60)) }
        return d
    }

    func undo(_ id: UUID, together: Bool = false) {
        guard let service else { return }
        if let e = log.all.first(where: { $0.id == id }), !mayChange(e) {
            self.error = "The household's owner hasn't allowed you to undo other people's entries."
            return
        }
        toast = nil
        Task {
            do {
                if together { try await service.undoGroup(of: id) } else { try await service.undo(id) }
                await refresh()
                Task { await syncNow(); announceChange() }
            } catch { self.error = error.localizedDescription }
        }
    }

    /// "Log it" (saved as a note) or "Change" (a quick-capture guess): back to the choices.
    func reopen(_ reopen: Toast.Reopen) {
        guard let service else { return }
        toast = nil
        Task {
            do {
                try await service.reopenCapture(reopen.capture, undoing: reopen.events)
                await refresh()
                reviewing = reviews.first { $0.id == reopen.capture }
            } catch { self.error = error.localizedDescription }
        }
    }

    /// A timed activity (tummy time, play, a walk) starts for each child in the Log-for target.
    func startTimed(_ type: String) {
        performEach(babies(target, for: type)) { s, baby, group in try s.startTimed(type, baby: baby, fields: group) }
    }

    /// Stops running timed activities (one per child): each entry gets the minutes it ran.
    func stopTimed(_ events: [LogEvent]) {
        guard let service else { return }
        Task {
            do {
                var done: [LogEvent] = []
                for e in events { done.append(try await service.stopTimed(e.id)) }
                await did(done)
            } catch { self.error = error.localizedDescription }
        }
    }

    /// Saves a nursing feed's edited sides: its start and switches (LogService.reviseNursing).
    func reviseNursing(_ steps: [NursingStep], switches: [UUID], finish: NursingStep? = nil, baby: UUID) {
        guard let service else { return }
        Task {
            do {
                guard !(try await service.reviseNursing(steps, switches: switches, finish: finish, baby: baby)).isEmpty else { return }
                toast = Toast(text: "Updated feed", undo: nil, together: false)
                await refresh()
                Task { await syncNow(); announceChange() }
            }
            catch { self.error = error.localizedDescription }
        }
    }

    func edit(_ e: LogEvent, fields: [String: FieldValue], at: Date, baby: UUID? = nil) {
        perform { try await $0.edit(e.id, fields: fields, occurredAt: at, baby: baby) }
    }

    func resolveDuplicate(_ flag: DuplicateFlag, merge: Bool) {
        perform { try await $0.resolveDuplicate(original: flag.original, duplicate: flag.duplicate, merge: merge) }
    }

    /// The shift summary Now shows: the shift going on, or when nobody is on duty, the last one
    /// that ended (not the stretch since the hand-off, which belongs to nobody).
    func shiftSummary(now: Date = Date()) -> ShiftSummary? {
        log.shiftSummary(household: household, now: now, includeCurrent: log.duty?.caregiver != nil)
    }

    func setOnDuty(_ on: Bool) {
        showingShiftDigest = true
        perform { [me] in try await $0.setOnDuty(on ? me : nil) }
    }

    // MARK: household presence (Realtime broadcast) and shift notes

    /// Joins the household's broadcast channel while the app is in front (never local-only).
    func setForeground(_ active: Bool) {
        guard active, phase == .ready, !localOnly, let session = backend.session else { presence.disconnect(); return }
        presence.onChanged = { [weak self] who in
            guard let self else { return }
            if let who { self.partnerActivity.removeAll { $0.caregiver == who } }
            self.changedSync?.cancel()
            self.changedSync = Task { [weak self] in
                try? await Task.sleep(for: .milliseconds(400))   // one sync for a burst of writes
                guard !Task.isCancelled else { return }
                await self?.syncNow()
            }
        }
        presence.onActivity = { [weak self] a in
            guard let self, a.caregiver != self.me, a.until > Date() else { return }
            self.partnerActivity.removeAll { $0.id == a.id }
            self.partnerActivity.append(a)
        }
        presence.connect(household: household.id, url: backend.config.url, anonKey: backend.config.anonKey,
                         token: session.expiresAt > Date() ? session.accessToken : nil)
    }

    func announceChange() {
        presence.send("changed", ["caregiver": me?.uuidString ?? ""])
    }

    /// "I'm making a bottle": the other phones show it for 15 minutes, or until this phone logs.
    func announcePreppingBottle(for babies: [UUID]) {
        guard let me else { return }
        let now = Date()
        presence.send("activity", ["caregiver": me.uuidString, "kind": "prepping_bottle", "babies": babies.map(\.uuidString),
                                   "at": now.timeIntervalSince1970, "until": now.addingTimeInterval(15 * 60).timeIntervalSince1970])
        toast = Toast(text: localOnly ? "Sign in to tell your household" : "Told the household you're making a bottle", undo: nil)
    }

    /// Another caregiver said they're making a bottle for one of these children.
    func partnerPrepping(for babies: [UUID]) -> PartnerActivity? {
        partnerActivity.first { $0.kind == "prepping_bottle" && $0.until > Date() && ($0.babies.isEmpty || !Set($0.babies).isDisjoint(with: babies)) }
    }

    /// The shift note on Now: the newest one, for the shift after it was written. It goes away
    /// on the next hand-off after that, after 12 hours, or when this phone puts it away.
    var shiftNote: LogEvent? {
        let dismissed = Set(dismissedShiftNotesRaw.split(separator: ",").map(String.init))
        guard let note = log.counted.last(where: { $0.type == SystemType.note && $0.fields["shift_note"] == .bool(true) }),
              Date().timeIntervalSince(note.loggedAt) < 12 * 3600, !dismissed.contains(note.id.uuidString) else { return nil }
        let handOffs = log.counted.filter { $0.type == SystemType.duty && $0.loggedAt > note.loggedAt }.count
        return handOffs >= 2 ? nil : note
    }

    func dismissShiftNote(_ note: LogEvent) {
        let kept = dismissedShiftNotesRaw.split(separator: ",").suffix(20).map(String.init)
        dismissedShiftNotesRaw = (kept + [note.id.uuidString]).joined(separator: ",")
        objectWillChange.send()
    }

    /// A note for whoever takes over next, pinned on Now (optional; nothing asks for one).
    func leaveShiftNote(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        log(SystemType.note, ["transcript": .string(text), "shift_note": .bool(true)], for: Array(target.prefix(1)))
    }

    /// Dictating a note: the audio is transcribed here and deleted, as with voice entries.
    func startDictation() throws {
        guard requirePro(.voice) else { return }
        try recorder.start()
        Task { await transcriber.warmUp() }
    }

    func finishDictation() async -> String? {
        let samples = recorder.samples()
        guard let url = recorder.stop() else { return nil }
        defer { try? FileManager.default.removeItem(at: url) }
        return try? await transcriber.transcribeVerbatim(samples: samples, fileURL: url)
    }

    /// Settings → Voice → Language: fetch the multilingual model the first time a language other
    /// than English is picked, then load it (which also fetches its tokenizer while online).
    func prepareVoiceLanguage() async {
        guard VoiceLanguage.current.translates else { await transcriber.warmUp(); return }
        await speechModels.download()
        await transcriber.warmUp()
    }

    // MARK: voice

    func startVoice() {
        guard !recording else { return }
        guard requirePro(.voice) else { return }
        let language = VoiceLanguage.current
        if language.translates && !SpeechModelManager.isReady {
            error = SpeechModelMissing(language: language).errorDescription
            return
        }
        do {
            liveTranscript = ""
            lastPreviewedSpeechSamples = 0
            completedPreviewTranscript = ""
            transcriber.resetPreviewCancellation()
            try recorder.start()
            recording = true
            // load both models while the parent is still talking
            Task { await transcriber.warmUp() }
            Task { await service?.interpreter.model.warmUp() }
            livePreviewTask?.cancel()
            livePreviewTask = Task { [weak self, recorder, transcriber] in
                await transcriber.warmUp()
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(750))
                    guard !Task.isCancelled, let self, self.recording else { break }
                    let snap = recorder.snapshot()
                    guard snap.samples.count >= 8_000 else { continue }
                    if snap.lastSpeechSampleCount > 0 && self.lastPreviewedSpeechSamples >= snap.lastSpeechSampleCount {
                        continue
                    }
                    if let partial = try? await transcriber.transcribe(samples: snap.samples), !partial.isEmpty, !Task.isCancelled, self.recording {
                        self.liveTranscript = partial
                        self.completedPreviewTranscript = partial
                        self.lastPreviewedSpeechSamples = snap.samples.count
                    }
                }
            }
        } catch { self.error = "Microphone unavailable: \(error.localizedDescription)" }
    }

    func stopVoice() {
        guard recording else { return }
        recording = false
        let snap = recorder.snapshot()
        let reusablePreview: String? = (snap.lastSpeechSampleCount > 0 && lastPreviewedSpeechSamples >= snap.lastSpeechSampleCount && !completedPreviewTranscript.isEmpty)
            ? completedPreviewTranscript
            : nil
        if reusablePreview == nil {
            transcriber.cancelPreview()
        }
        livePreviewTask?.cancel()
        livePreviewTask = nil
        let capturedAt = Date()
        guard let url = recorder.stop() else { return }
        thinking = true
        Task {
            defer {
                thinking = false
                liveTranscript = ""
                completedPreviewTranscript = ""
                lastPreviewedSpeechSamples = 0
            }
            do {
                let text = try await transcriber.transcribeSpoken(samples: snap.samples, fileURL: url, completedPreview: reusablePreview)
                try? FileManager.default.removeItem(at: url)   // audio never leaves the phone
                await handle(transcript: text.english, spoken: text.spoken, capturedAt: capturedAt, surface: .phone)
            } catch { self.error = "Could not transcribe: \(error.localizedDescription)" }
        }
    }

    /// Stops listening without logging anything (Cancel on the listening screen).
    func cancelVoice() {
        guard recording else { return }
        recording = false
        transcriber.cancelPreview()
        livePreviewTask?.cancel()
        livePreviewTask = nil
        liveTranscript = ""
        completedPreviewTranscript = ""
        lastPreviewedSpeechSamples = 0
        if let url = recorder.stop() { try? FileManager.default.removeItem(at: url) }
    }

    func voiceLevel() -> Float { recorder.level() }

    /// The voice pipeline from a transcript (phone and watch speech, or the `demoText` launch argument).
    func handle(transcript: String, spoken: String? = nil, capturedAt: Date = Date(), surface: Surface = .phone, attachTo: UUID? = nil, babies: [UUID]? = nil) async {
        guard let service, !transcript.isEmpty else { return }
        do {
            thinking = true
            defer { thinking = false }
            let quick = UserDefaults.standard.bool(forKey: QuickCapture.key)
            let r = try await service.processVoice(transcript: transcript, spoken: spoken, surface: surface, capturedAt: capturedAt, attachTo: attachTo,
                                                   babies: babies ?? target, quickCapture: quick)
            if r.capture.status == .dismissed, let note = r.events.first {
                toast = Toast(text: "Not a log entry: saved as a note", undo: nil, reopen: .init(capture: r.capture.id, events: [note.id], action: "Log it"))
                await refresh()
            } else if !r.events.isEmpty, r.interpretation.tier != .auto {
                // quick capture logged a guess: "Change" takes it back and shows the choices
                toast = Toast(text: label(r.events) + " · best guess", undo: nil,
                              reopen: .init(capture: r.capture.id, events: r.events.map(\.id), action: "Change"))
                await refresh()
                Task { await syncNow() }
            } else if !r.events.isEmpty {
                await did(r.events)
            } else {
                await refresh()
                reviewing = r.capture
            }
        } catch { self.error = error.localizedDescription }
    }

    func choose(_ capture: Capture, candidate: Int) {
        reviewing = nil
        guard let service else { return }
        Task {
            do { await did(try await service.resolveCapture(capture.id, candidate: candidate)) } catch { self.error = error.localizedDescription }
        }
    }

    func dismiss(_ capture: Capture) {
        reviewing = nil
        perform { try await $0.dismissCapture(capture.id) }
    }

    /// Throws the voice entry away (nothing logged, not even a note); the toast's Undo asks again.
    func discard(_ capture: Capture) {
        reviewing = nil
        guard let service else { return }
        Task {
            do {
                try await service.discardCapture(capture.id)
                toast = Toast(text: "Recording discarded", undo: nil, reopen: .init(capture: capture.id, events: [], action: "Undo"))
                await refresh()
                Task { await syncNow() }
            } catch { self.error = error.localizedDescription }
        }
    }

    func transcribe(_ url: URL) async throws -> (english: String, spoken: String?) {
        try await transcriber.transcribeSpoken(fileURL: url)
    }

    // MARK: agents (MCP)

    /// The website's Worker serves MCP (`services/web/src/worker`), not Supabase; locally `dev:worker`.
    var mcpURL: String {
        backendURL.contains("127.0.0.1") || backendURL.contains("localhost") ? "http://127.0.0.1:8788/mcp" : "https://weehours.hejitech.workers.dev/mcp"
    }

    func loadTokens() async {
        tokens = (try? await backend.accessTokens()) ?? []
    }

    func loadGrants() async {
        grants = (try? await backend.grants(siteURL: passBaseURL)) ?? []
    }

    func createToken(name: String, write: Bool) async -> String? {
        guard requirePro(.mcp) else { return nil }
        defer { Task { await loadTokens() } }
        do { return try await backend.createAccessToken(name: name, scope: write ? "write" : "read") } catch {
            self.error = error.localizedDescription
            return nil
        }
    }

    func rename(_ t: AccessToken, to name: String) async {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        do { try await backend.renameAccessToken(t.id, name: trimmed) } catch { self.error = error.localizedDescription }
        await loadTokens()
    }

    func revoke(_ t: AccessToken) async {
        try? await backend.revokeAccessToken(t.id)
        await loadTokens()
    }

    /// Removes a revoked token from the list.
    func delete(_ t: AccessToken) async {
        do { try await backend.deleteAccessToken(t.id) } catch { self.error = error.localizedDescription }
        await loadTokens()
    }

    func renameGrant(_ g: OAuthGrant, to name: String) async {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        do { try await backend.renameGrant(g.id, name: trimmed, siteURL: passBaseURL) } catch { self.error = error.localizedDescription }
        await loadGrants()
    }

    func revokeGrant(_ g: OAuthGrant) async {
        do { try await backend.revokeGrant(g.id, siteURL: passBaseURL) } catch { self.error = error.localizedDescription }
        await loadGrants()
    }

    /// Wee Hours Pro (Pro.swift): logging by tap and the Watch always; the rest during the trial or with Pro.
    func allows(_ feature: Entitlement.Feature) -> Bool {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "proUnlocked") { return true }   // `-proUnlocked YES`: screenshots
        #endif
        guard let entitlement else { return true }
        return entitlement.allows(feature, now: Date())
    }

    /// For a Pro feature's entry point: true when allowed; otherwise opens Wee Hours Pro.
    func requirePro(_ feature: Entitlement.Feature) -> Bool {
        if allows(feature) { return true }
        screen = "paywall"
        return false
    }

    /// Connects StoreKit to the household: who buys (appAccountToken) and where purchases go.
    private func setUpPro() async {
        let pro = ProPurchases.shared
        pro.userId = { [weak self] in self.flatMap { $0.localOnly ? nil : $0.backend.session?.userId } }
        pro.sendToServer = { [weak self] signed in
            guard let self, !self.localOnly else { return }
            try await self.postTransactions(signed)
        }
        pro.onChange = { [weak self] in await self?.refreshEntitlement() }
        pro.startListening()
        await pro.refreshOwned()
        if !localOnly { await pro.syncToServer() }
        await refreshEntitlement()
    }

    private func cachedServerEntitlementKey(for householdId: UUID) -> String {
        "serverEntitlement.\(householdId.uuidString)"
    }

    private func cachedServerEntitlement(for householdId: UUID) -> Entitlement? {
        SharedStore.defaults.data(forKey: cachedServerEntitlementKey(for: householdId))
            .flatMap { try? LogCoding.decoder.decode(Entitlement.self, from: $0) }
    }

    private func setCachedServerEntitlement(_ e: Entitlement?, for householdId: UUID) {
        let key = cachedServerEntitlementKey(for: householdId)
        if let e, let data = try? LogCoding.encoder.encode(e) {
            SharedStore.defaults.set(data, forKey: key)
        } else {
            SharedStore.defaults.removeObject(forKey: key)
        }
    }

    /// The household's entitlement: the server's for an account household (shared by every parent),
    /// the phone's for a local-only one, plus anything this Apple Account owns that hasn't reached
    /// the server yet.
    func refreshEntitlement() async {
        var e: Entitlement
        if localOnly {
            e = localEntitlement
        } else if let server = try? await backend.fetchEntitlement() {
            setCachedServerEntitlement(server, for: household.id)
            e = server
        } else if let cached = entitlement ?? cachedServerEntitlement(for: household.id) {
            e = cached
        } else {
            if let owned = ProPurchases.shared.owned {
                entitlement = Entitlement(trialStartedAt: Date(), plan: owned.plan, expiresAt: owned.plan == .lifetime ? nil : owned.expires)
            }
            return
        }
        if let owned = ProPurchases.shared.owned, e.access(now: Date()) != .lifetime {
            if owned.plan == .lifetime || (owned.expires ?? .distantPast) > (e.expiresAt ?? .distantPast) {
                e.plan = owned.plan
                e.expiresAt = owned.plan == .lifetime ? nil : owned.expires
            }
        }
        if localOnly { localEntitlement = e }
        entitlement = e
    }

    private func postTransactions(_ signed: [String]) async throws {
        let jwt = try await backend.sessionToken()
        var req = URLRequest(url: URL(string: "\(passBaseURL)/api/appstore/transactions")!)
        req.httpMethod = "POST"
        req.timeoutInterval = 30
        req.setValue("Bearer \(jwt)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: ["transactions": signed])
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard (resp as? HTTPURLResponse)?.statusCode == 200 else {
            let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
            throw PurchaseShareError(message: obj?["error"] as? String ?? "the server didn't accept it")
        }
    }

    struct PurchaseShareError: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    /// The log as a CSV file to share. Doesn't check Pro: callers gate with `allows(.export)`
    /// (never `requirePro` while building a view, which opens the paywall and redraws forever).
    func exportCSV() -> URL? {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("\(household.active.count > 1 ? household.name : household.babyName)-log.csv")
        do {
            try CSVExport.csv(log: log, household: household).write(to: url, atomically: true, encoding: .utf8)
            return url
        } catch { return nil }
    }

    func enqueueWatchAudio(url: URL, capturedAt: Date, baby: UUID?) {
        let item = PendingWatchAudio(url: url, capturedAt: capturedAt, baby: baby)
        if service != nil {
            Task { await processWatchAudio(item) }
        } else {
            pendingWatchAudio.append(item)
        }
    }

    private func drainPendingWatchAudio() {
        guard service != nil, !pendingWatchAudio.isEmpty else { return }
        let queued = pendingWatchAudio
        pendingWatchAudio.removeAll()
        Task {
            for item in queued {
                await processWatchAudio(item)
            }
        }
    }

    private func processWatchAudio(_ item: PendingWatchAudio) async {
        defer { try? FileManager.default.removeItem(at: item.url) }
        do {
            let text = try await transcribe(item.url)
            await handle(transcript: text.english, spoken: text.spoken, capturedAt: item.capturedAt, surface: .watch, babies: item.baby.map { [$0] })
        } catch {
            self.error = "Watch audio: \(error.localizedDescription)"
        }
    }

    // MARK: background

    static let syncTask = "com.hejitech.weehours.sync"

    static func registerBackgroundTasks(_ model: AppModel) {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: syncTask, using: nil) { task in
            scheduleBackgroundSync()
            let lock = NSLock()
            var finished = false
            let complete: @Sendable (Bool) -> Void = { success in
                lock.lock()
                let shouldComplete = !finished
                finished = true
                lock.unlock()
                if shouldComplete { task.setTaskCompleted(success: success) }
            }
            let work = Task { @MainActor in
                await model.syncNow()   // includes processing captures from the glasses
                complete(!Task.isCancelled)
            }
            task.expirationHandler = {
                work.cancel()
                complete(false)
            }
        }
    }

    static func scheduleBackgroundSync() {
        let r = BGAppRefreshTaskRequest(identifier: syncTask)
        r.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(r)
    }
}

// MARK: - Watch bridge (phone side)

/// The watch sends typed actions, or a recorded audio file; the phone runs the pipeline and
/// pushes the status line back as application context.
final class WatchBridge: NSObject, WCSessionDelegate, @unchecked Sendable {
    weak var model: AppModel?

    init(model: AppModel) {
        self.model = model
        super.init()
        guard WCSession.isSupported() else { return }
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    /// Each shown child's line and state; `line`/`openFeed`/`sleeping` are the first child's, for
    /// watch builds from before several children. Also pushes running timed activities and top care trackers.
    @MainActor
    func push(children: [(Baby, StatusSnapshot)], target: [UUID]) {
        guard WCSession.isSupported(), WCSession.default.activationState == .activated, let first = children.first else { return }
        let now = Date()
        let list: [[String: Any]] = children.map { b, s in
            ["id": b.id.uuidString, "name": b.name, "line": s.line(now: now), "openFeed": s.openFeedKind ?? "", "sleeping": s.sleepingSince != nil]
        }
        var pinned: [[String: String]] = []
        var compass: [[String: String]] = []
        if let model {
            let enabled = model.household.enabled
            // expecting: "Baby moved" first, one tap from the watch
            if enabled.contains(Baby.movementCategory), model.shown.contains(where: \.isExpected), let t = EventRegistry.shared.type("movement") {
                pinned.append(["id": t.id, "label": t.label, "icon": t.icon ?? "circle.fill", "runningId": ""])
            }
            for t in EventRegistry.shared.types where enabled.contains(t.category) && (t.isTimed || ["bath", "tummy_time", "teething"].contains(t.id)) {
                let running = model.log.effective.last { $0.type == t.id && $0.fields["ongoing"] == .bool(true) }
                pinned.append([
                    "id": t.id,
                    "label": running != nil ? "Stop \(t.label.lowercased())" : t.label,
                    "icon": t.icon ?? "circle.fill",
                    "runningId": running?.id.uuidString ?? "",
                ])
                if pinned.count >= 2 { break }
            }
            compass = WatchCompassSettings.slots(enabled: enabled, log: model.log).map(\.context)
        }
        try? WCSession.default.updateApplicationContext([
            "line": first.1.line(now: now), "openFeed": first.1.openFeedKind ?? "", "sleeping": first.1.sleepingSince != nil,
            "children": list, "target": target.count > 1 ? "all" : (target.first?.uuidString ?? ""),
            "pinned": pinned, "at": now.timeIntervalSince1970,
            // only children not born yet: the watch shows movements, not feeds, sleep and diapers
            "expecting": !(model?.shown.isEmpty ?? true) && (model?.shown.allSatisfy(\.isExpected) ?? false),
            "compass": compass, "startMode": UserDefaults.standard.string(forKey: WatchStartMode.key) ?? WatchStartMode.buttons.rawValue,
        ])
    }

    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {}
    func sessionDidBecomeInactive(_ session: WCSession) {}
    func sessionDidDeactivate(_ session: WCSession) { WCSession.default.activate() }

    func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        Task { @MainActor in
            guard let model, let service = model.service else { replyHandler(["error": "Open the iPhone app"]); return }
            do {
                let rawBaby = message["baby"] as? String
                let isAll = rawBaby == "all" && model.shown.count > 1
                let babies: [UUID]
                if isAll {
                    babies = model.shown.map(\.id)
                } else if let id = rawBaby.flatMap(UUID.init(uuidString:)).flatMap({ id in model.shown.first { $0.id == id }?.id }) ?? model.shown.first?.id {
                    babies = [id]
                } else {
                    replyHandler(["error": "No child set up"])
                    return
                }
                // feeds, sleep and diapers are for born children; movements for ones not born yet
                let born = babies.filter { model.household.baby($0)?.isExpected != true }
                var events: [LogEvent] = []
                let extra: [String: FieldValue] = (message["fraction"] as? Double).map { ["consumed_fraction": .number($0)] } ?? [:]
                // tilt mode logs without asking: what it skips (a diaper's kind, a bottle's amount)
                // is flagged `needs_details` and asked on Now
                let input: InputKind = message["input"] as? String == "gesture" ? .gesture : .tap
                let blind: [String: FieldValue] = input == .gesture ? [LogEvent.needsDetails: .bool(true)] : [:]
                switch message["action"] as? String {
                case "toggleFeed":
                    events = try await service.forEach(born) { s, b, g in
                        let finishingBottle = try s.derived(baby: b).openFeedSession()?.kind == .bottle
                        let ask = finishingBottle && extra["consumed_fraction"] == nil ? blind : [:]
                        return try s.toggleFeed(baby: b, surface: .watch, input: input, fields: extra.merging(g) { $1 }.merging(ask) { $1 })
                    }
                case "toggleSleep":
                    events = try await service.forEach(born) { s, b, g in
                        try s.toggleSleep(baby: b, surface: .watch, input: input, fields: g)
                    }
                case "switchSide":
                    events = try await service.forEach(born) { s, b, g in
                        try s.switchSide(baby: b, surface: .watch, input: input, fields: g)
                    }
                case "diaper":
                    let kind: [String: FieldValue] = (message["kind"] as? String).map { ["kind": .string($0)] } ?? (blind.isEmpty ? ["kind": .string("wet")] : blind)
                    events = try await service.forEach(born) { s, b, g in
                        try s.log(type: "diaper", fields: kind.merging(g) { $1 }, provenance: Provenance(surface: .watch, input: input), baby: b)
                    }
                case "care":
                    if let runId = (message["runningId"] as? String).flatMap(UUID.init(uuidString:)) {
                        events = [try await service.stopTimed(runId, surface: .watch)]
                    } else if let type = message["type"] as? String {
                        let isTimed = EventRegistry.shared.type(type)?.isTimed ?? false
                        // a movement from the watch is the expected child's, whoever it's set to
                        let forType = model.babies(babies, for: type).nilIfEmpty ?? model.babies(model.shown.map(\.id), for: type)
                        events = try await service.forEach(forType) { s, b, g in
                            isTimed ? try s.startTimed(type, baby: b, fields: g, surface: .watch, input: input)
                                    : try s.log(type: type, fields: g, provenance: Provenance(surface: .watch, input: input), baby: b)
                        }
                    }
                case "undo":
                    if let id = (message["id"] as? String).flatMap(UUID.init) {
                        events = try await service.undoGroup(of: id, surface: .watch)
                    }
                default: break
                }
                await model.refresh()
                Task { await model.syncNow() }
                let firstBaby = babies.first
                let line = isAll
                    ? model.shown.map { "\($0.name): \(model.statuses[$0.id]?.line(now: Date()).components(separatedBy: " · ").first ?? "")" }.joined(separator: " · ")
                    : (firstBaby.flatMap { model.statuses[$0] }?.line(now: Date()) ?? model.status?.line(now: Date()) ?? "")
                replyHandler(["label": events.isEmpty ? "" : model.label(events), "id": events.first?.id.uuidString ?? "", "line": line])
            } catch {
                replyHandler(["error": error.localizedDescription])
            }
        }
    }

    func session(_ session: WCSession, didReceive file: WCSessionFile) {
        let capturedAt = (file.metadata?["capturedAt"] as? Double).map(Date.init(timeIntervalSince1970:)) ?? Date()
        let baby = (file.metadata?["baby"] as? String).flatMap(UUID.init(uuidString:))
        let dest = FileManager.default.temporaryDirectory.appendingPathComponent("watch-\(UUID().uuidString).wav")
        do {
            try FileManager.default.moveItem(at: file.fileURL, to: dest)
        } catch {
            return
        }
        Task { @MainActor in
            guard let model else {
                try? FileManager.default.removeItem(at: dest)
                return
            }
            model.enqueueWatchAudio(url: dest, capturedAt: capturedAt, baby: baby)
        }
    }
}

extension Array {
    var nilIfEmpty: Self? { isEmpty ? nil : self }
}

extension BackendConfig {
    /// Debug builds talk to the local stack; TestFlight and App Store builds to the hosted project.
    /// Settings → Server can still point either at another backend.
    static var standard: BackendConfig {
        #if DEBUG
        .local
        #else
        .production
        #endif
    }
}
