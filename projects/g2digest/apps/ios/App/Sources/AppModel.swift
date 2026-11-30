import AuthenticationServices
import Foundation
import Security
import SwiftUI
import G2DigestKit

public enum ReaderViewMode: String, CaseIterable, Identifiable {
    case native = "Native"
    case article = "Edition"
    case hud = "G2 Glasses HUD"

    public var id: String { rawValue }
    /// The picker's label (raw values stay as stored preferences).
    public var label: String {
        switch self {
        case .native: "Cards"
        case .article: "Edition"
        case .hud: "Glasses"
        }
    }
}

@MainActor
public final class AppModel: ObservableObject {
    public static let defaultServerURL = URL(string: "https://g2digest.hejitech.workers.dev")!
    /// Where Supabase sends the browser back after Google sign-in (allow-listed in the shared project).
    public static let authRedirect = "g2digest://login-callback"

    @Published public var currentBundle: BundleData?
    @Published public var signedAudioMap: [String: String] = [:]
    @Published public var currentCardIndex: Int = 0
    @Published public var viewMode: ReaderViewMode = .native {
        didSet {
            UserDefaults.standard.set(viewMode.rawValue, forKey: "g2digest_view_mode")
        }
    }
    @Published public var editions: [EditionSummary] = []
    /// Signed in with Apple or Google: the web app's account, on the phone.
    @Published public private(set) var account: AuthSession?
    /// Paired with a code instead (reads editions only).
    @Published public var isPaired: Bool = false
    @Published public var isOffline: Bool = false
    @Published public var isLoading: Bool = false
    @Published public var errorMessage: String?
    @Published public var toastMessage: String?
    private var toastTask: Task<Void, Never>?
    @Published public var showPairingSheet: Bool = false
    @Published public var showHistorySheet: Bool = false
    @Published public var showBriefSheet: Bool = false
    @Published public var showSettingsSheet: Bool = false
    @Published public var showWhatsNewSheet: Bool = false
    @Published public var userBrief: Brief?
    /// The brief's version on the server (a save sends it, so a newer web edit isn't overwritten).
    @Published public var briefVersion: Int = 0
    @Published public var tokens: [AgentToken] = []
    @Published public var assistants: [ConnectedAssistant] = []
    @Published public var bookmarks: [BookmarkItem] = []
    @Published public var buildRuns: [BuildRunItem] = []
    @Published public var onboardingStatus: OnboardingStatus?
    @Published public var searchHits: [SearchHitItem] = []
    @Published public var lastShareURL: String?
    /// New-edition notifications on this iPhone (asks iOS the first time it's turned on).
    @Published public var notificationsOn: Bool = UserDefaults.standard.bool(forKey: "g2digest_notifications") {
        didSet { UserDefaults.standard.set(notificationsOn, forKey: "g2digest_notifications") }
    }
    /// The APNs device token iOS gave this install (hex), once it registered.
    private var pushToken: String?
    @Published public var devices: [PairedDevice] = []

    public var isSignedIn: Bool { account != nil }
    /// Signed in or paired: there is an account to read editions from.
    public var hasAccess: Bool { isSignedIn || isPaired }

    private var api: G2DigestAPI
    private var auth: SupabaseAuth
    private let tokenKey = "g2digest_device_token"
    private let serverURLKey = "g2digest_server_url"

    public init() {
        // The Keychain outlives the app: a fresh install must not pick up a previous install's session.
        if !UserDefaults.standard.bool(forKey: "g2digest_installed") {
            KeychainStore.set(nil, for: "session")
            UserDefaults.standard.set(true, forKey: "g2digest_installed")
        }
        let savedURL = UserDefaults.standard.string(forKey: serverURLKey)
            .flatMap { URL(string: $0) } ?? Self.defaultServerURL
        let savedToken = UserDefaults.standard.string(forKey: tokenKey)
        let savedSession = KeychainStore.get("session").flatMap { try? JSONDecoder().decode(AuthSession.self, from: $0) }

        self.api = G2DigestAPI(baseURL: savedURL, token: savedToken)
        self.auth = SupabaseAuth(config: .forServer(savedURL), session: savedSession)
        self.account = savedSession
        self.isPaired = (savedToken?.isEmpty == false)

        if let savedMode = UserDefaults.standard.string(forKey: "g2digest_view_mode"),
           let mode = ReaderViewMode(rawValue: savedMode) {
            self.viewMode = mode
        }

        wireAuth()
        PushRelay.shared.onToken = { [weak self] token in Task { await self?.didRegisterForPush(token: token) } }
        PushRelay.shared.onOpenEdition = { [weak self] date, autoPlay in
            Task {
                guard let self else { return }
                await self.refreshAll()
                if let date { await self.loadEdition(date: date) }
                if autoPlay { self.playAll(mode: .glance) }
            }
        }
        AudioPlayerService.shared.onTrackChanged = { [weak self] card, mode in
            guard let self, let bundle = self.currentBundle else { return }
            if let idx = bundle.cards.firstIndex(where: { $0.slug == card.slug }) {
                self.currentCardIndex = idx
            }
            WatchSync.shared.pushEdition(bundle, isPlaying: AudioPlayerService.shared.isPlaying, playingTitle: card.title)
            if !TourBuilder.isTour(bundle) {
                Task {
                    try? await self.api.sendSignal(
                        date: bundle.date,
                        slug: card.slug,
                        sectionId: card.sectionId,
                        signal: mode == .deepDive ? "deep_dive_played" : "glance_played"
                    )
                }
            }
        }
        WatchSync.shared.onCommand = { [weak self] cmd in
            guard let self else { return }
            switch cmd {
            case "playGlances": self.playAll(mode: .glance)
            case "playDeepDives": self.playAll(mode: .deepDive)
            case "togglePlayPause": AudioPlayerService.shared.togglePlayPause()
            case "nextCard": AudioPlayerService.shared.nextTrack()
            case "prevCard": AudioPlayerService.shared.previousTrack()
            default: break
            }
        }
        // The built-in tour until the first refresh brings an edition.
        self.currentBundle = TourBuilder.makeTour(reason: hasAccess ? .waiting : .pair)
        // Pro on the account (any store, or given by email), checked by the purchase gate after sign-in.
        ReaderAccess.shared.accountQuery = { [weak self] in
            guard let self, self.isSignedIn else { throw CancellationError() }
            let a = try JSONDecoder().decode(ReaderAccessAnswer.self, from: try await self.api.fetchProGrant())
            return (a.pro, a.untilDate, a.email)
        }
        // Purchases made on this iPhone go to the account, so Pro works on the web and glasses too.
        ReaderAccess.shared.receiptPoster = { [weak self] signed in
            guard let self, self.isSignedIn else { return }
            try await self.api.uploadPurchases(signed)
        }
    }

    /// Persists session changes (sign-in, refresh, a refused refresh) and gives the API the token.
    private func wireAuth() {
        let config = auth.config
        let current = account
        auth = SupabaseAuth(config: config, session: current, onChange: { [weak self] s in
            KeychainStore.set(s.flatMap { try? JSONEncoder().encode($0) }, for: "session")
            Task { @MainActor in self?.account = s }
        })
        let auth = self.auth
        let api = self.api
        Task { await api.setAccessTokenProvider { try await auth.accessToken() } }
    }

    public var currentCard: CardInput? {
        guard let bundle = currentBundle,
              currentCardIndex >= 0 && currentCardIndex < bundle.cards.count else {
            return nil
        }
        return bundle.cards[currentCardIndex]
    }

    public func updateServerURL(_ newURL: URL) {
        UserDefaults.standard.set(newURL.absoluteString, forKey: serverURLKey)
        let token = UserDefaults.standard.string(forKey: tokenKey)
        self.api = G2DigestAPI(baseURL: newURL, token: token)
        if AuthConfig.forServer(newURL) != auth.config {
            // Another stack's session is no good here.
            account = nil
            KeychainStore.set(nil, for: "session")
            auth = SupabaseAuth(config: .forServer(newURL))
        }
        wireAuth()
        Task { await refreshAll() }
    }

    // MARK: sign-in

    public func signInWithApple(_ result: Result<ASAuthorization, Error>) async {
        errorMessage = nil
        do {
            guard case .success(let authorization) = result,
                  let cred = authorization.credential as? ASAuthorizationAppleIDCredential,
                  let token = cred.identityToken.flatMap({ String(data: $0, encoding: .utf8) }) else {
                if case .failure(let e) = result, (e as? ASAuthorizationError)?.code == .canceled { return }
                if case .failure(let e) = result { throw e }
                return
            }
            try await auth.signIn(provider: "apple", idToken: token)
            await didSignIn()
        } catch {
            errorMessage = "Apple sign-in failed: \(error.localizedDescription)"
        }
    }

    public func signInWithGoogle(using webAuth: WebAuthenticationSession) async {
        errorMessage = nil
        do {
            let (url, verifier) = auth.oauthStart(provider: "google", redirect: Self.authRedirect)
            let callback = try await webAuth.authenticate(using: url, callbackURLScheme: "g2digest")
            let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
            guard let code = items.first(where: { $0.name == "code" })?.value else {
                let reason = items.first(where: { $0.name == "error_description" })?.value ?? "no code in the callback"
                throw AuthError.decode(reason.replacingOccurrences(of: "+", with: " "))
            }
            try await auth.exchangeCode(code, verifier: verifier)
            await didSignIn()
        } catch let e as ASWebAuthenticationSessionError where e.code == .canceledLogin {
            return
        } catch {
            errorMessage = "Google sign-in failed: \(error.localizedDescription)"
        }
    }

    #if DEBUG
    /// The local seed account (reader@example.com / g2digest-dev) against the local stack.
    public func signInWithSeed(email: String, password: String) async {
        do {
            try await auth.signIn(email: email, password: password)
            await didSignIn()
        } catch { errorMessage = error.localizedDescription }
    }
    #endif

    private func didSignIn() async {
        account = await auth.current
        showPairingSheet = false
        await refreshAll()
    }

    public func signOut() async {
        if let token = pushToken { try? await api.unregisterPush(token: token) }
        await auth.signOut()
        account = nil
        devices = []
        if !isPaired { resetToTour() } else { await refreshAll() }
    }

    /// Delete all my G2 Digest data, then sign out (the HEJI sign-in itself stays, as on the web).
    public func deleteAllData() async -> Bool {
        do {
            try await api.deleteAllData()
            unpair()
            await signOut()
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    // MARK: pairing (this phone with a code, or glasses from a signed-in phone)

    public func saveToken(_ token: String) {
        UserDefaults.standard.set(token, forKey: tokenKey)
        self.isPaired = true
        Task {
            await api.setToken(token)
            await refreshAll()
        }
    }

    public func unpair() {
        UserDefaults.standard.removeObject(forKey: tokenKey)
        self.isPaired = false
        Task { await api.setToken(nil) }
        if !isSignedIn { resetToTour() }
    }

    public func redeemCode(_ code: String) async -> Bool {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            let result = try await api.redeemPairingCode(code: code)
            saveToken(result.deviceToken)
            return true
        } catch {
            self.errorMessage = error.localizedDescription
            return false
        }
    }

    public func newPairingCode() async -> PairingCode? {
        do { return try await api.createPairingCode() } catch {
            errorMessage = error.localizedDescription
            return nil
        }
    }

    public func loadDevices() async {
        guard isSignedIn else { return }
        do { devices = try await api.fetchDevices() } catch { errorMessage = error.localizedDescription }
    }

    public func revokeDevice(_ d: PairedDevice) async {
        do {
            try await api.revokeDevice(id: d.id)
            devices.removeAll { $0.id == d.id }
        } catch { errorMessage = error.localizedDescription }
    }

    // MARK: brief

    /// Saves an edited brief. Returns the problems the Worker found (empty on success); throws on a
    /// conflict or a network failure.
    public func saveBrief(_ brief: Brief) async throws -> Bool {
        let r = try await api.saveBrief(brief, expectedVersion: briefVersion)
        userBrief = brief
        briefVersion = r.briefVersion
        return r.changed
    }

    public func reloadBrief() async {
        if let r = try? await api.fetchBrief() {
            userBrief = r.brief
            briefVersion = r.briefVersion
        }
    }

    // MARK: agents (the web app's Pair page)

    public func loadAgents() async {
        guard isSignedIn else { return }
        do {
            async let t = api.fetchTokens()
            async let g = api.fetchGrants()
            async let r = api.fetchBuildRuns()
            async let o = api.fetchOnboardingStatus()
            (tokens, assistants) = try await (t, g)
            buildRuns = (try? await r) ?? []
            onboardingStatus = try? await o
        } catch { errorMessage = error.localizedDescription }
    }

    // MARK: playlists, bookmarks, search, sharing

    public func playAll(mode: AudioTrackMode) {
        guard let bundle = currentBundle, !TourBuilder.isTour(bundle) else { return }
        AudioPlayerService.shared.playQueue(
            cards: bundle.cards,
            mode: mode,
            editionTitle: bundle.edition.title,
            editionDate: bundle.date
        )
    }

    public func loadBookmarks() async {
        guard isSignedIn else { return }
        bookmarks = (try? await api.fetchBookmarks()) ?? []
    }

    public func showToast(_ message: String) {
        toastTask?.cancel()
        withAnimation(.easeInOut(duration: 0.2)) {
            toastMessage = message
        }
        toastTask = Task {
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            guard !Task.isCancelled else { return }
            withAnimation(.easeInOut(duration: 0.25)) {
                if toastMessage == message { toastMessage = nil }
            }
        }
    }

    public func isCardBookmarked(_ card: CardInput) -> Bool {
        guard let date = currentBundle?.date else { return false }
        return bookmarks.contains { $0.editionDate == date && $0.cardSlug == card.slug }
    }

    public var isCurrentCardBookmarked: Bool {
        guard let card = currentCard else { return false }
        return isCardBookmarked(card)
    }

    public func toggleBookmarkForCurrentCard() async {
        guard let bundle = currentBundle, !TourBuilder.isTour(bundle), let card = currentCard else { return }
        if let existing = bookmarks.first(where: { $0.editionDate == bundle.date && $0.cardSlug == card.slug }) {
            await removeBookmark(existing)
            showToast("Bookmark removed")
        } else {
            let ok = await bookmarkCurrentCard()
            if ok { showToast("Bookmarked") }
        }
    }

    public func bookmarkCurrentCard() async -> Bool {
        guard let bundle = currentBundle, !TourBuilder.isTour(bundle), let card = currentCard else { return false }
        let sec = card.sectionId.flatMap { id in bundle.edition.sections.first(where: { $0.sectionId == id })?.title }
        let item = BookmarkItem(
            editionDate: bundle.date,
            cardSlug: card.slug,
            cardTitle: card.title,
            sectionTitle: sec,
            body: card.body,
            sourceUrl: card.sourceURL
        )
        do {
            try await api.addBookmark(item)
            if isSignedIn { await loadBookmarks() }
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    public func removeBookmark(_ item: BookmarkItem) async {
        do {
            try await api.removeBookmark(date: item.editionDate, slug: item.cardSlug)
            bookmarks.removeAll { $0.id == item.id }
        } catch { errorMessage = error.localizedDescription }
    }

    public func searchEditions(query: String) async {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard isSignedIn, !q.isEmpty else { searchHits = []; return }
        searchHits = (try? await api.searchEditions(query: q)) ?? []
    }

    public func createShareLinkForCurrentEdition() async -> String? {
        guard isSignedIn, let bundle = currentBundle, !TourBuilder.isTour(bundle) else { return nil }
        do {
            let res = try await api.createShareLink(date: bundle.date, label: bundle.edition.title)
            lastShareURL = res.url
            return res.url
        } catch {
            errorMessage = error.localizedDescription
            return nil
        }
    }

    public func createToken(name: String) async -> String? {
        do {
            let token = try await api.createToken(name: name)
            await loadAgents()
            return token
        } catch { errorMessage = error.localizedDescription; return nil }
    }

    public func revokeToken(_ t: AgentToken) async {
        do { try await api.revokeToken(id: t.id); tokens.removeAll { $0.id == t.id } } catch { errorMessage = error.localizedDescription }
    }

    public func disconnect(_ a: ConnectedAssistant) async {
        do { try await api.revokeGrant(id: a.id); assistants.removeAll { $0.id == a.id } } catch { errorMessage = error.localizedDescription }
    }

    public func createFeed() async -> String? {
        do {
            let url = try await api.createFeed()
            await loadDevices()
            return url
        } catch { errorMessage = error.localizedDescription; return nil }
    }

    /// The Worker's MCP address for build agents.
    public var mcpURL: String { (UserDefaults.standard.string(forKey: serverURLKey) ?? Self.defaultServerURL.absoluteString) + "/mcp" }

    // MARK: notifications

    /// iOS handed over this install's APNs token: register it while notifications are on.
    public func didRegisterForPush(token: String) async {
        pushToken = token
        await syncPushRegistration()
    }

    /// Keeps the Worker's list in step with the switch: registered when on and signed in, removed when off.
    public func syncPushRegistration() async {
        guard isSignedIn, let token = pushToken else { return }
        #if DEBUG
        let sandbox = true
        #else
        let sandbox = false
        #endif
        if notificationsOn { try? await api.registerPush(token: token, sandbox: sandbox) }
        else { try? await api.unregisterPush(token: token) }
    }

    private func resetToTour() {
        editions = []
        signedAudioMap = [:]
        userBrief = nil
        devices = []
        currentBundle = TourBuilder.makeTour(reason: .pair)
        currentCardIndex = 0
    }

    // MARK: cards

    public func nextCard() {
        guard let bundle = currentBundle else { return }
        if currentCardIndex + 1 < bundle.cards.count {
            currentCardIndex += 1
        }
    }

    public func prevCard() {
        if currentCardIndex > 0 {
            currentCardIndex -= 1
        }
    }

    public func goToCard(index: Int) {
        guard let bundle = currentBundle else { return }
        if index >= 0 && index < bundle.cards.count {
            currentCardIndex = index
        }
    }

    public func goToCard(slug: String) {
        guard let bundle = currentBundle,
              let idx = bundle.cards.firstIndex(where: { $0.slug == slug }) else { return }
        currentCardIndex = idx
    }

    // MARK: sync

    /// Fetches the editions list, the edition on screen (or the latest) and, signed in, the brief.
    /// Each part stands on its own: a missing latest edition or a refused brief never hides the list.
    public func refreshAll() async {
        guard hasAccess else {
            resetToTour()
            return
        }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        // Stay on the edition being read; otherwise open the newest.
        let showing = TourBuilder.isTour(currentBundle) ? nil : currentBundle?.date

        do {
            let list = try await api.fetchEditions()
            editions = list
            isOffline = false

            let target = showing.flatMap { d in list.contains { $0.date == d } ? d : nil } ?? list.first?.date
            if let target {
                let res = try await api.fetchEdition(date: target)
                if target != showing { currentCardIndex = 0 }
                apply(res)
            } else {
                currentBundle = TourBuilder.makeTour(reason: .waiting)
                currentCardIndex = 0
            }
        } catch APIError.unauthenticated {
            // The device token was revoked, or the session ended.
            if isPaired && !isSignedIn { unpair() }
            errorMessage = APIError.unauthenticated.errorDescription
        } catch let e as APIError {
            if case .networkError = e {
                isOffline = true
                if let cached = await OfflineStore.shared.loadLatestEdition() {
                    currentBundle = cached
                    errorMessage = nil
                    return
                }
            }
            errorMessage = e.localizedDescription
            if currentBundle == nil {
                currentBundle = TourBuilder.makeTour(reason: .offline)
                currentCardIndex = 0
            }
        } catch {
            errorMessage = error.localizedDescription
        }

        if isSignedIn {
            if let r = try? await api.fetchBrief() {
                userBrief = r.brief
                briefVersion = r.briefVersion
            }
            await loadDevices()
            await loadBookmarks()
            await syncPushRegistration()
        } else {
            userBrief = nil
        }
    }

    public func loadEdition(date: String, cardSlug: String? = nil) async {
        if let slug = cardSlug,
           let bundle = currentBundle,
           bundle.date == date,
           !TourBuilder.isTour(bundle) {
            goToCard(slug: slug)
            return
        }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            apply(try await api.fetchEdition(date: date))
            if let slug = cardSlug,
               let idx = currentBundle?.cards.firstIndex(where: { $0.slug == slug }) {
                currentCardIndex = idx
            } else {
                currentCardIndex = 0
            }
        } catch {
            if let cached = await OfflineStore.shared.loadEdition(date: date) {
                isOffline = true
                currentBundle = cached
                if let slug = cardSlug,
                   let idx = cached.cards.firstIndex(where: { $0.slug == slug }) {
                    currentCardIndex = idx
                } else {
                    currentCardIndex = 0
                }
                return
            }
            self.errorMessage = "Couldn't open the \(date) edition: \(error.localizedDescription)"
        }
    }

    private func apply(_ res: EditionResponse) {
        currentBundle = res.bundle
        signedAudioMap = res.audio ?? [:]
        AudioPlayerService.shared.updateSignedAudioMap(signedAudioMap)
        if currentCardIndex >= res.bundle.cards.count { currentCardIndex = 0 }
        let audio = signedAudioMap
        WatchSync.shared.pushEdition(res.bundle, isPlaying: AudioPlayerService.shared.isPlaying, playingTitle: AudioPlayerService.shared.currentCard?.title)
        Task { await OfflineStore.shared.save(bundle: res.bundle, audioURLs: audio) }
    }
}

/// The signed-in session, in the Keychain (this device only).
enum KeychainStore {
    private static let service = "com.hejitech.g2digest"

    static func get(_ key: String) -> Data? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: key, kSecReturnData as String: true]
        var out: AnyObject?
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }

    static func set(_ data: Data?, for key: String) {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: key]
        SecItemDelete(q as CFDictionary)
        guard let data else { return }
        var add = q
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }
}
