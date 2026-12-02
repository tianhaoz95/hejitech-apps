import FolioKit
import SwiftUI

/// Page 3: Comments for the selected artifact.
/// Uses standard watchOS `TextFieldLink` so the system handles keyboard, Scribble, or dictation.
struct ArtifactCommentsView: View {
    @Environment(WatchModel.self) private var model

    let artifact: ArtifactSummary

    @State private var comments: [Comment] = []
    @State private var showResolved = false
    @State private var loading = false
    @State private var posting = false
    @State private var error: String?

    var body: some View {
        // A ZStack, not a Group: a Group hands `.task` to whichever branch shows, so switching to
        // the spinner cancelled the load and started it again, forever.
        ZStack {
            if loading && comments.isEmpty {
                ProgressView("Loading…")
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        TextFieldLink(prompt: Text("Comment")) {
                            Label("Add Comment…", systemImage: "plus.bubble")
                                .font(.footnote.weight(.semibold))
                                .frame(maxWidth: .infinity)
                        } onSubmit: { text in
                            Task { await post(text, replyTo: nil) }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(WatchPalette.accent)
                        .disabled(posting)

                        if let error {
                            Text(error)
                                .font(.caption2)
                                .foregroundStyle(WatchPalette.coral)
                        }

                        if comments.isEmpty {
                            VStack(spacing: 4) {
                                Text("No open comments")
                                    .font(.footnote.weight(.semibold))
                                Text("Start a thread above.")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 14)
                        } else {
                            ForEach(comments) { comment in
                                CommentCard(
                                    comment: comment,
                                    busy: posting,
                                    onReply: { text in
                                        Task { await post(text, replyTo: comment.id) }
                                    },
                                    onToggleResolve: {
                                        Task { await toggleResolve(comment) }
                                    }
                                )
                            }
                        }

                        Button {
                            showResolved.toggle()
                            Task { await load() }
                        } label: {
                            Text(showResolved ? "Hide Resolved" : "Show Resolved")
                                .font(.caption2)
                        }
                        .buttonStyle(.plain)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 4)
                    }
                    .padding(.horizontal, 2)
                    .padding(.bottom, 12)
                }
            }
        }
        .task(id: artifact.slug) {
            await load()
        }
    }

    private func load() async {
        loading = true
        defer { loading = false }
        do {
            comments = try await model.api.comments(artifact.slug, resolved: showResolved)
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func post(_ raw: String, replyTo: String?) async {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        posting = true
        defer { posting = false }
        do {
            _ = try await model.api.comment(artifact.slug, body: text, version: artifact.head_version, replyTo: replyTo)
            await load()
            await model.refresh()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func toggleResolve(_ comment: Comment) async {
        posting = true
        defer { posting = false }
        do {
            try await model.api.resolve(artifact.slug, comment: comment.id, resolved: !comment.resolved)
            await load()
            await model.refresh()
        } catch {
            self.error = error.localizedDescription
        }
    }
}

private struct CommentCard: View {
    let comment: Comment
    let busy: Bool
    let onReply: (String) -> Void
    let onToggleResolve: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 4) {
                Text(comment.agent)
                    .font(.system(size: 10, weight: .bold, design: .rounded))
                    .foregroundStyle(comment.resolved ? .secondary : WatchPalette.coral)
                    .lineLimit(1)
                Spacer(minLength: 2)
                Text(comment.resolved ? "Resolved" : WatchDate.shortRelative(comment.created_at))
                    .font(.system(size: 9.5))
                    .foregroundStyle(.secondary)
            }

            if let quote = comment.anchor?.text, !quote.isEmpty {
                Text("“\(quote)”")
                    .font(.system(size: 10).italic())
                    .foregroundStyle(Color(white: 0.78))
                    .lineLimit(2)
                    .padding(.leading, 6)
                    .overlay(alignment: .leading) {
                        RoundedRectangle(cornerRadius: 1)
                            .fill(WatchPalette.mustard)
                            .frame(width: 2)
                    }
            }

            Text(comment.body)
                .font(.footnote)
                .foregroundStyle(comment.resolved ? Color.secondary : Color.white)

            HStack(spacing: 6) {
                TextFieldLink(prompt: Text("Reply")) {
                    Text("Reply…")
                        .font(.system(size: 10, weight: .semibold))
                        .frame(maxWidth: .infinity)
                } onSubmit: { text in
                    onReply(text)
                }
                .buttonStyle(.bordered)
                .disabled(busy)

                Button(comment.resolved ? "Reopen" : "Resolve") {
                    onToggleResolve()
                }
                .font(.system(size: 10, weight: .semibold))
                .buttonStyle(.bordered)
                .tint(comment.resolved ? .secondary : WatchPalette.green)
                .disabled(busy)
            }
            .padding(.top, 2)
        }
        .padding(8)
        .background(WatchPalette.card, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .opacity(comment.resolved ? 0.65 : 1)
    }
}
