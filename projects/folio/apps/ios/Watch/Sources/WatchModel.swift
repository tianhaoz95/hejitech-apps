import FolioKit
import Foundation
import Observation
import WatchConnectivity

/// The watchOS app's state: synced session from iPhone, artifact list, and WatchConnectivity relay.
@MainActor
@Observable
final class WatchModel: NSObject {
    static let shared = WatchModel()

    private(set) var config: ServerConfig
    private(set) var auth: SupabaseAuth
    private(set) var api: FolioAPI
    private(set) var session: AuthSession?

    var artifacts: [ArtifactSummary] = []
    var accountSettings: AccountSettings?
    var loading = false
    var loaded = false
    var error: String?
    var syncingPhone = false

    private let vault = SessionVault(service: "com.hejitech.folio.watch.session", group: nil)

    private override init() {
        var cfg = ServerConfig.production
        #if DEBUG
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-local") {
            let host = args.indices.contains(i + 1) && !args[i + 1].hasPrefix("-") ? args[i + 1] : "127.0.0.1"
            cfg = .local(host: host)
        }
        #endif
        config = cfg
        let a = SupabaseAuth(config: cfg, vault: vault)
        auth = a
        api = FolioAPI(auth: a, clientName: "Apple Watch")
        let saved = vault.load()
        session = saved?.site == cfg.site.absoluteString ? saved : nil
        super.init()
        activateConnectivity()
    }

    var signedIn: Bool { session != nil }
    var email: String? { session?.email }

    func refresh() async {
        guard signedIn else {
            requestSessionFromPhone()
            return
        }
        loading = true
        defer { loading = false }
        do {
            let list = try await api.artifacts()
            artifacts = list.sorted { lhs, rhs in
                if lhs.isFavorite != rhs.isFavorite { return lhs.isFavorite }
                return lhs.updated_at > rhs.updated_at
            }
            error = nil
            loaded = true
        } catch let e as APIError {
            if e.isSignedOut {
                session = nil
            } else {
                error = e.message
            }
        } catch AuthError.notSignedIn {
            session = nil
        } catch {
            self.error = error.localizedDescription
        }
    }

    func refreshSettings() async {
        guard signedIn, let s = try? await api.settings() else { return }
        accountSettings = s
    }

    /// Asks the paired iPhone for the latest signed-in Folio session.
    func requestSessionFromPhone() {
        guard WCSession.isSupported() else { return }
        let wc = WCSession.default
        guard wc.activationState == .activated else {
            wc.activate()
            return
        }
        if let ctxData = wc.receivedApplicationContext[WatchMessage.payloadData] as? Data,
           let payload = WatchSyncPayload.decode(from: ctxData) {
            Task { await apply(payload: payload) }
        }
        guard wc.isReachable else { return }
        syncingPhone = true
        wc.sendMessage([WatchMessage.kind: WatchMessage.kindRequestSession]) { [weak self] reply in
            Task { @MainActor in
                self?.syncingPhone = false
                if let data = reply[WatchMessage.payloadData] as? Data,
                   let payload = WatchSyncPayload.decode(from: data) {
                    await self?.apply(payload: payload)
                }
            }
        } errorHandler: { [weak self] _ in
            Task { @MainActor in
                self?.syncingPhone = false
            }
        }
    }

    #if DEBUG
    func debugReviewSignInIfRequested() async {
        let args = ProcessInfo.processInfo.arguments
        guard args.contains("-reviewSignIn"), !signedIn else { return }
        if let s = try? await auth.reviewSignIn(email: "review@example.com", password: "folio-review-dev") {
            session = s
            await refresh()
        }
    }
    #endif

    private func activateConnectivity() {
        guard WCSession.isSupported() else { return }
        let wc = WCSession.default
        wc.delegate = self
        wc.activate()
    }

    func apply(payload: WatchSyncPayload) async {
        if let incomingConfig = payload.serverConfig, incomingConfig != config {
            config = incomingConfig
            let a = SupabaseAuth(config: incomingConfig, vault: vault)
            auth = a
            api = FolioAPI(auth: a, clientName: "Apple Watch")
        }
        await auth.restoreExternalSession(payload.session)
        let wasSignedIn = signedIn
        session = await auth.current
        if signedIn {
            if !wasSignedIn || artifacts.isEmpty {
                await refresh()
            }
        } else {
            artifacts = []
            loaded = false
            error = nil
        }
    }
}

extension WatchModel: WCSessionDelegate {
    nonisolated func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        guard activationState == .activated else { return }
        let ctxData = session.receivedApplicationContext[WatchMessage.payloadData] as? Data
        Task { @MainActor in
            if let ctxData, let payload = WatchSyncPayload.decode(from: ctxData) {
                await self.apply(payload: payload)
            }
            if !self.signedIn {
                self.requestSessionFromPhone()
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        guard let data = applicationContext[WatchMessage.payloadData] as? Data,
              let payload = WatchSyncPayload.decode(from: data) else { return }
        Task { @MainActor in
            await self.apply(payload: payload)
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        guard let data = message[WatchMessage.payloadData] as? Data,
              let payload = WatchSyncPayload.decode(from: data) else { return }
        Task { @MainActor in
            await self.apply(payload: payload)
        }
    }
}
