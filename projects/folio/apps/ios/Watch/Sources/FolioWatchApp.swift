import FolioKit
import SwiftUI

@main
struct FolioWatchApp: App {
    @State private var model = WatchModel.shared

    var body: some Scene {
        WindowGroup {
            RootWatchView()
                .environment(model)
        }
    }
}

/// Candidate B root: Artifacts List tab + persistent Settings tab.
/// Tapping an artifact in Page 1 pushes the horizontal 2-page pager (Full Artifact ⇄ Comments).
struct RootWatchView: View {
    @Environment(WatchModel.self) private var model
    @State private var path: [ArtifactSummary] = []

    var body: some View {
        Group {
            if model.signedIn {
                // One NavigationStack around the vertical pager (Apple's watchOS layout): a
                // NavigationStack inside each page rendered blank pages on watchOS 27.
                // Destinations live here, on the stack's root, not inside a (lazy) page: there the
                // pushed pager was rebuilt on every list update and never finished loading.
                NavigationStack(path: $path) {
                    TabView {
                        ArtifactsListView()
                        WatchSettingsView()
                    }
                    .tabViewStyle(.verticalPage)
                    .navigationDestination(for: ArtifactSummary.self) { artifact in
                        ArtifactPagerView(artifact: artifact)
                    }
                }
                #if DEBUG
                // `-open <slug or title>`: straight to that artifact once the list loads (screenshots,
                // UI checks; the review account's slugs change on every demo reset, its titles don't).
                .onChange(of: model.artifacts) { _, list in
                    let args = ProcessInfo.processInfo.arguments
                    guard path.isEmpty, let i = args.firstIndex(of: "-open"), args.indices.contains(i + 1),
                          let a = list.first(where: { $0.slug == args[i + 1] || $0.title == args[i + 1] }) else { return }
                    path = [a]
                }
                #endif
            } else {
                SignedOutWatchView()
            }
        }
        .tint(WatchPalette.accent)
        .task {
            #if DEBUG
            await model.debugReviewSignInIfRequested()
            #endif
            if model.signedIn, !model.loaded {
                await model.refresh()
            } else if !model.signedIn {
                model.requestSessionFromPhone()
            }
        }
    }
}

private struct SignedOutWatchView: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        VStack(spacing: 10) {
            FolioWatchMark(size: 38)
            Text("Sign in on iPhone")
                .font(.headline)
                .multilineTextAlignment(.center)
            Text("Open Folio on iPhone to sync.")
                .font(.caption2)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            Button {
                model.requestSessionFromPhone()
            } label: {
                if model.syncingPhone {
                    ProgressView()
                } else {
                    Text("Check iPhone")
                }
            }
            .buttonStyle(.borderedProminent)
            .tint(WatchPalette.accent)
        }
        .padding(.horizontal, 8)
    }
}
