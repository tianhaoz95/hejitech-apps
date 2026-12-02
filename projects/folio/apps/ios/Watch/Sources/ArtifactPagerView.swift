import FolioKit
import SwiftUI
import WatchKit

/// Candidate B's horizontal 2-page pager for a selected artifact:
/// Swipe left/right between Page 2 (Full Artifact) and Page 3 (Comments).
struct ArtifactPagerView: View {
    let artifact: ArtifactSummary
    // `-watchPage 1` (launch argument) opens on Comments (screenshots).
    @State private var page = UserDefaults.standard.integer(forKey: "watchPage")

    var body: some View {
        TabView(selection: $page) {
            FullArtifactView(artifact: artifact)
                .tag(0)
            ArtifactCommentsView(artifact: artifact)
                .tag(1)
        }
        .tabViewStyle(.page)
        .navigationTitle(page == 0 ? artifact.title : "Comments")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Page 2: Clean, uncluttered full artifact view strictly obeying the user's persistent
/// `WatchDisplayMode` preference from Settings (Reader Mode vs Full Page).
struct FullArtifactView: View {
    @Environment(WatchModel.self) private var model
    @AppStorage(WatchDisplayMode.storageKey) private var displayMode: WatchDisplayMode = .reader

    let artifact: ArtifactSummary

    @State private var detail: ArtifactDetail?
    @State private var readerDoc: ReaderDocument?
    @State private var snapshotImage: UIImage?
    @State private var renderURL: URL?
    @State private var zoomed = false
    @State private var loading = false
    @State private var error: String?
    @State private var snapshotUnavailable = false

    var body: some View {
        // A ZStack, not a Group: a Group hands `.task` to whichever branch shows, so switching to
        // the spinner cancelled the load and started it again, forever.
        ZStack {
            if loading {
                ProgressView(displayMode == .fullPage ? "Rendering…" : "Loading…")
            } else if displayMode == .fullPage {
                fullPageContent
            } else {
                readerContent
            }
        }
        .task(id: "\(artifact.slug)-\(artifact.head_version)-\(displayMode.rawValue)") {
            await load()
        }
    }

    // MARK: - Full Page Mode

    @ViewBuilder
    private var fullPageContent: some View {
        if let image = snapshotImage {
            ScrollView([.vertical, .horizontal]) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
                    .frame(width: zoomed ? WKInterfaceDevice.current().screenBounds.width * 1.75 : WKInterfaceDevice.current().screenBounds.width - 6)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    .onTapGesture {
                        withAnimation(.snappy(duration: 0.2)) {
                            zoomed.toggle()
                        }
                    }
            }
            .scrollIndicators(.visible)
        } else if snapshotUnavailable {
            ScrollView {
                VStack(spacing: 8) {
                    Text("Full Page preview isn't available from this server.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                    if let renderURL {
                        Button("Open in Web Viewer") {
                            WKApplication.shared().openSystemURL(renderURL)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(WatchPalette.accent)
                    }
                }
                .padding(.vertical, 12)
            }
        } else if let error {
            errorState(error)
        } else {
            ProgressView()
        }
    }

    // MARK: - Reader Mode

    @ViewBuilder
    private var readerContent: some View {
        if let doc = readerDoc {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    if let detail {
                        HStack(spacing: 4) {
                            Text("v\(detail.head.number)")
                                .font(.system(size: 10, weight: .bold, design: .rounded))
                                .foregroundStyle(WatchPalette.accent)
                            Text("·")
                                .foregroundStyle(.secondary)
                            Text(detail.head.agent)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                    }

                    if doc.blocks.isEmpty {
                        Text(artifact.description.isEmpty ? "This artifact has no readable text content." : artifact.description)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(doc.blocks) { block in
                            readerBlockView(block)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 4)
                .padding(.bottom, 12)
            }
        } else if let error {
            errorState(error)
        } else {
            ProgressView()
        }
    }

    @ViewBuilder
    private func readerBlockView(_ block: ReaderBlock) -> some View {
        switch block {
        case .heading(_, let level, let text):
            Text(text)
                .font(level <= 1 ? .headline : .subheadline.weight(.semibold))
                .foregroundStyle(.white)
                .padding(.top, level <= 1 ? 4 : 2)

        case .paragraph(_, let text):
            Text(text)
                .font(.footnote)
                .foregroundStyle(Color(white: 0.88))

        case .listItem(_, let text):
            HStack(alignment: .top, spacing: 5) {
                Text("•")
                    .font(.footnote.bold())
                    .foregroundStyle(WatchPalette.accent)
                Text(text)
                    .font(.footnote)
                    .foregroundStyle(Color(white: 0.88))
            }

        case .quote(_, let text):
            Text(text)
                .font(.caption2.italic())
                .foregroundStyle(Color(white: 0.82))
                .padding(.leading, 8)
                .overlay(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 1.5)
                        .fill(WatchPalette.mustard)
                        .frame(width: 2.5)
                }

        case .code(_, let text):
            Text(text)
                .font(.system(size: 10, design: .monospaced))
                .foregroundStyle(Color(white: 0.85))
                .padding(6)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(WatchPalette.card, in: RoundedRectangle(cornerRadius: 8))

        case .row(_, let cells):
            HStack(spacing: 6) {
                ForEach(Array(cells.enumerated()), id: \.offset) { idx, cell in
                    Text(cell)
                        .font(.caption2.weight(idx == 0 ? .semibold : .regular))
                        .foregroundStyle(idx == 0 ? .white : Color(white: 0.82))
                        .frame(maxWidth: .infinity, alignment: idx == 0 ? .leading : .trailing)
                }
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 4)
            .background(WatchPalette.card, in: RoundedRectangle(cornerRadius: 7))
        }
    }

    private func errorState(_ message: String) -> some View {
        VStack(spacing: 8) {
            Text(message)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button("Retry") {
                Task { await load() }
            }
            .buttonStyle(.bordered)
        }
        .padding()
    }

    // MARK: - Loading

    private func load() async {
        loading = true
        error = nil
        snapshotUnavailable = false
        defer { loading = false }

        do {
            if displayMode == .fullPage {
                do {
                    let data = try await model.api.snapshot(artifact.slug, version: artifact.head_version)
                    if let img = UIImage(data: data) {
                        snapshotImage = img
                        return
                    }
                } catch let e as APIError where e.code == "snapshot_unavailable" || e.status == 404 || e.status == 503 {
                    snapshotUnavailable = true
                    renderURL = try? await model.api.renderURL(artifact.slug, version: artifact.head_version)
                    return
                }
                snapshotUnavailable = true
                renderURL = try? await model.api.renderURL(artifact.slug, version: artifact.head_version)
            } else {
                let d = try await model.api.artifact(artifact.slug)
                detail = d
                if let entry = ArtifactReader.entryFile(from: d.files) {
                    let text = try await model.api.file(artifact.slug, path: entry.path, version: d.head.number)
                    readerDoc = ArtifactReader.parse(content: text, path: entry.path)
                } else {
                    readerDoc = ReaderDocument(title: d.artifact.title, blocks: [])
                }
            }
        } catch {
            self.error = error.localizedDescription
        }
    }
}
