import FolioKit
import SwiftUI

@main
struct FolioApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var model = AppModel.shared
    @AppStorage(AppTheme.storageKey) private var appTheme: AppTheme = .device

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .preferredColorScheme(appTheme.colorScheme)
                .onAppear { appTheme.apply() }
                .onChange(of: appTheme) { _, next in next.apply() }
                .onOpenURL { model.handle(url: $0) }
                .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { a in
                    if let u = a.webpageURL { model.handle(url: u) }
                }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model
    @AppStorage("whatsNewSeen") private var whatsNewSeen = ""
    @State private var showWhatsNew = false
    @State private var showPro = false

    var body: some View {
        Group {
            if model.signedIn {
                HomeView()
                    .task {
                        if model.pushEnabled { await PushRelay.shared.refreshRegistration() }
                        #if DEBUG
                        // `-open <slug>`: straight to an artifact (screenshots, UI checks).
                        let args = ProcessInfo.processInfo.arguments
                        // `-suggestion <n>` with it: that suggestion (diff + preview).
                        if let i = args.firstIndex(of: "-open"), args.indices.contains(i + 1) {
                            if let j = args.firstIndex(of: "-suggestion"), args.indices.contains(j + 1), let n = Int(args[j + 1]) {
                                model.open(.suggestion(args[i + 1], n))
                            } else {
                                model.open(.artifact(args[i + 1]))
                            }
                        }
                        // `-showPro`: the Folio Pro screen (App Review's purchase screenshot).
                        if args.contains("-showPro") { showPro = true; whatsNewSeen = WhatsNew.currentVersion; return }
                        // `-search <words>`: the home screen searching for them.
                        if let i = args.firstIndex(of: "-search"), args.indices.contains(i + 1) { model.debugSearch = args[i + 1]; whatsNewSeen = WhatsNew.currentVersion; return }
                        #endif
                        if whatsNewSeen.isEmpty { whatsNewSeen = WhatsNew.currentVersion } else if WhatsNew.shouldShow(seen: whatsNewSeen) { showWhatsNew = true }
                    }
                    .sheet(isPresented: $showWhatsNew, onDismiss: { whatsNewSeen = WhatsNew.currentVersion }) {
                        WhatsNewView()
                    }
                    .sheet(isPresented: $showPro) { NavigationStack { ProView() } }
            } else {
                SignInView()
            }
        }
        .overlay(alignment: .top) {
            if let t = model.toast {
                Text(t)
                    .font(.subheadline.weight(.medium))
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(.regularMaterial, in: Capsule())
                    .padding(.top, 8)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.snappy, value: model.toast)
        .animation(.default, value: model.signedIn)
    }
}
