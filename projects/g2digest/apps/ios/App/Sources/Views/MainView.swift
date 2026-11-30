import SwiftUI
import G2DigestKit

public struct MainView: View {
    @ObservedObject var appModel: AppModel
    @Environment(\.scenePhase) private var scenePhase

    public init(appModel: AppModel) { self.appModel = appModel }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                // Mode Picker Header
                Picker("Reader Mode", selection: $appModel.viewMode) {
                    ForEach(ReaderViewMode.allCases) { mode in
                        Text(mode.label).tag(mode)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal)
                .padding(.vertical, 8)

                // Content View based on selected mode
                switch appModel.viewMode {
                case .native: NativeReaderView(appModel: appModel)
                case .article: ArticleReaderView(appModel: appModel)
                case .hud: G2HUDView(appModel: appModel)
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                AudioPlayerBarView { card in
                    withAnimation(.easeInOut(duration: 0.2)) {
                        appModel.goToCard(slug: card.slug)
                        if appModel.viewMode == .article {
                            appModel.viewMode = .native
                        }
                    }
                }
            }
            .overlay(alignment: .top) {
                if let toast = appModel.toastMessage {
                    Text(toast)
                        .font(.footnote.weight(.semibold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(.ultraThinMaterial, in: Capsule())
                        .overlay(Capsule().stroke(Color.accentColor.opacity(0.4), lineWidth: 1))
                        .shadow(color: Color.black.opacity(0.12), radius: 8, y: 3)
                        .padding(.top, 52)
                        .transition(.move(edge: .top).combined(with: .opacity))
                }
            }
            .navigationTitle(appModel.currentBundle?.edition.title ?? "G2 Digest")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        appModel.showHistorySheet = true
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "calendar")
                            Text(appModel.currentBundle?.date ?? "Today")
                                .font(.footnote.bold())
                        }
                    }
                }

                ToolbarItem(placement: .topBarTrailing) {
                    HStack(spacing: 10) {
                        if appModel.hasAccess, let bundle = appModel.currentBundle, !TourBuilder.isTour(bundle) {
                            Menu {
                                Button { appModel.playAll(mode: .glance) } label: {
                                    Label("Play All Glances", systemImage: "play.circle")
                                }
                                Button { appModel.playAll(mode: .deepDive) } label: {
                                    Label("Play All Deep Dives", systemImage: "headphones")
                                }
                                Divider()
                                Button {
                                    Task { await appModel.toggleBookmarkForCurrentCard() }
                                } label: {
                                    Label(
                                        appModel.isCurrentCardBookmarked ? "Remove Bookmark" : "Bookmark Card",
                                        systemImage: appModel.isCurrentCardBookmarked ? "bookmark.fill" : "bookmark"
                                    )
                                }
                                if appModel.isSignedIn {
                                    Button {
                                        Task {
                                            if let url = await appModel.createShareLinkForCurrentEdition() {
                                                UIPasteboard.general.string = url
                                                appModel.showToast("Share link copied")
                                            }
                                        }
                                    } label: {
                                        Label("Copy Share Link", systemImage: "square.and.arrow.up")
                                    }
                                }
                            } label: {
                                Image(systemName: "ellipsis.circle")
                            }
                        }

                        if appModel.isSignedIn {
                            Button {
                                appModel.showBriefSheet = true
                            } label: {
                                Image(systemName: "doc.text")
                            }
                        }

                        Button {
                            if appModel.hasAccess {
                                appModel.showSettingsSheet = true
                            } else {
                                appModel.showPairingSheet = true
                            }
                        } label: {
                            if appModel.hasAccess {
                                Image(systemName: "gearshape")
                            } else {
                                Text("Sign In").fontWeight(.semibold)
                            }
                        }
                    }
                }
            }
            .sheet(isPresented: $appModel.showPairingSheet) {
                PairingSheet(appModel: appModel)
            }
            .sheet(isPresented: $appModel.showHistorySheet) {
                EditionsHistorySheet(appModel: appModel)
            }
            .sheet(isPresented: $appModel.showBriefSheet) {
                BriefSheet(appModel: appModel)
            }
            .sheet(isPresented: $appModel.showSettingsSheet) {
                SettingsSheet(appModel: appModel)
            }
            .sheet(isPresented: $appModel.showWhatsNewSheet) {
                WhatsNewView()
            }
            .onChange(of: scenePhase) { phase in
                // Back from the background: pick up editions published meanwhile.
                if phase == .active { Task { await appModel.refreshAll() } }
            }
            .onReceive(NotificationCenter.default.publisher(for: .g2DigestOpenLatest)) { _ in
                Task { await appModel.refreshAll() }
            }
            .onReceive(NotificationCenter.default.publisher(for: .g2DigestPlayAllGlances)) { _ in
                Task {
                    await appModel.refreshAll()
                    appModel.playAll(mode: .glance)
                }
            }
            .onOpenURL { url in
                if url.scheme == "g2digest" {
                    Task { await appModel.refreshAll() }
                }
            }
            .task {
                if appModel.notificationsOn { await PushRelay.shared.refreshRegistration() }
                await appModel.refreshAll()
                checkWhatsNew()
                #if DEBUG
                // Screenshots without taps: `-card N` opens card N (0-based); `-showHistory`,
                // `-showBrief`, `-showSettings` open those sheets once the edition has loaded.
                let args = ProcessInfo.processInfo.arguments
                // `-seedSignIn` signs in as the local seed account (reader@example.com) first.
                if args.contains("-seedSignIn") && !appModel.isSignedIn {
                    await appModel.signInWithSeed(email: "reader@example.com", password: "g2digest-dev")
                }
                if let i = args.firstIndex(of: "-card"), i + 1 < args.count, let n = Int(args[i + 1]),
                   n < (appModel.currentBundle?.cards.count ?? 0) { appModel.currentCardIndex = n }
                if args.contains("-showHistory") { appModel.showHistorySheet = true }
                if args.contains("-showBrief") { appModel.showBriefSheet = true }
                if args.contains("-showSettings") { appModel.showSettingsSheet = true }
                if args.contains("-showSignIn") { appModel.showPairingSheet = true }
                #endif
            }
        }
    }

    private func checkWhatsNew() {
        let lastSeen = UserDefaults.standard.string(forKey: WhatsNewView.lastSeenVersionKey)
        if lastSeen != WhatsNewView.currentVersion {
            appModel.showWhatsNewSheet = true
        }
    }
}
