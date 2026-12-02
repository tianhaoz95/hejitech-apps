import FolioKit
import SwiftUI

/// Page 1: Scrollable list of the user's Folio artifacts.
/// Tapping any row pushes Candidate B's horizontal 2-page pager (Full Artifact ⇄ Comments).
struct ArtifactsListView: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        Group {
            if model.loading && !model.loaded {
                ProgressView("Loading…")
            } else if let err = model.error, model.artifacts.isEmpty {
                VStack(spacing: 8) {
                    Text(err)
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                    Button("Try Again") {
                        Task { await model.refresh() }
                    }
                    .buttonStyle(.bordered)
                }
                .padding()
            } else if model.artifacts.isEmpty {
                VStack(spacing: 6) {
                    FolioWatchMark(size: 30)
                    Text("No artifacts yet")
                        .font(.headline)
                    Text("Create one on web, iPhone, or with an AI agent.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                .padding()
            } else {
                List {
                    ForEach(model.artifacts) { artifact in
                        NavigationLink(value: artifact) {
                            ArtifactRow(artifact: artifact)
                        }
                        .listRowBackground(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .fill(WatchPalette.card)
                        )
                    }
                }
                .refreshable {
                    await model.refresh()
                }
            }
        }
        .navigationTitle("Folio")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await model.refresh() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        // The toolbar button fills with the tint; an accent glyph vanished on it.
                        .foregroundStyle(.black)
                }
                .accessibilityLabel("Refresh artifacts")
            }
        }
    }
}

private struct ArtifactRow: View {
    let artifact: ArtifactSummary

    private var openComments: Int { artifact.unresolved_comments ?? 0 }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 6) {
                Text("v\(artifact.head_version)")
                    .font(.system(size: 10, weight: .bold, design: .rounded))
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(WatchPalette.accent.opacity(0.22), in: Capsule())
                    .foregroundStyle(WatchPalette.accent)

                Spacer(minLength: 2)

                if openComments > 0 {
                    Label("\(openComments)", systemImage: "bubble.left.fill")
                        .font(.system(size: 10, weight: .bold, design: .rounded))
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(WatchPalette.coral.opacity(0.24), in: Capsule())
                        .foregroundStyle(WatchPalette.coral)
                } else if artifact.needsReview {
                    Text("\(artifact.open_suggestions) sug")
                        .font(.system(size: 10, weight: .bold, design: .rounded))
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(WatchPalette.mustard.opacity(0.22), in: Capsule())
                        .foregroundStyle(WatchPalette.mustard)
                }
            }

            HStack(spacing: 4) {
                if artifact.isFavorite {
                    Image(systemName: "star.fill")
                        .font(.system(size: 9))
                        .foregroundStyle(WatchPalette.mustard)
                }
                Text(artifact.title)
                    .font(.headline)
                    .lineLimit(2)
            }

            HStack(spacing: 4) {
                if let agent = artifact.review_agent, !agent.isEmpty {
                    Text(agent)
                        .lineLimit(1)
                    Text("·")
                }
                Text(WatchDate.shortRelative(artifact.updated_at))
            }
            .font(.caption2)
            .foregroundStyle(.secondary)
        }
        .padding(.vertical, 3)
    }
}
