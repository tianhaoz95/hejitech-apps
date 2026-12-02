import FolioKit
import Foundation
import WatchConnectivity

/// Keeps the paired Apple Watch signed in with the iPhone app's current Folio session and server
/// configuration via WatchConnectivity. No separate sign-in flow is needed on the Watch.
final class WatchSessionBridge: NSObject, WCSessionDelegate, @unchecked Sendable {
    static let shared = WatchSessionBridge()

    private let lock = NSLock()
    private var latestPayload: WatchSyncPayload?

    private override init() {
        super.init()
    }

    func activate(session: AuthSession?, config: ServerConfig) {
        guard WCSession.isSupported() else { return }
        store(WatchSyncPayload(session: session, config: config))
        let wc = WCSession.default
        if wc.delegate == nil {
            wc.delegate = self
            wc.activate()
        } else if wc.activationState == .activated {
            pushLatest()
        }
    }

    func push(session: AuthSession?, config: ServerConfig) {
        guard WCSession.isSupported() else { return }
        store(WatchSyncPayload(session: session, config: config))
        let wc = WCSession.default
        if wc.delegate == nil {
            wc.delegate = self
            wc.activate()
            return
        }
        if wc.activationState == .activated {
            pushLatest()
        }
    }

    private func store(_ payload: WatchSyncPayload) {
        lock.lock()
        latestPayload = payload
        lock.unlock()
    }

    private func currentPayload() -> WatchSyncPayload? {
        lock.lock()
        defer { lock.unlock() }
        return latestPayload
    }

    private func pushLatest() {
        let wc = WCSession.default
        guard wc.activationState == .activated,
              wc.isPaired,
              wc.isWatchAppInstalled,
              let data = currentPayload()?.encode() else { return }
        try? wc.updateApplicationContext([WatchMessage.payloadData: data])
        if wc.isReachable {
            wc.sendMessage([WatchMessage.payloadData: data], replyHandler: nil, errorHandler: nil)
        }
    }

    // MARK: WCSessionDelegate

    func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        if activationState == .activated {
            pushLatest()
        }
    }

    func sessionDidBecomeInactive(_ session: WCSession) {}

    func sessionDidDeactivate(_ session: WCSession) {
        session.activate()
    }

    func sessionWatchStateDidChange(_ session: WCSession) {
        if session.activationState == .activated {
            pushLatest()
        }
    }

    func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        if (message[WatchMessage.kind] as? String) == WatchMessage.kindRequestSession,
           let data = currentPayload()?.encode() {
            replyHandler([WatchMessage.payloadData: data])
        } else {
            replyHandler([:])
        }
    }
}
