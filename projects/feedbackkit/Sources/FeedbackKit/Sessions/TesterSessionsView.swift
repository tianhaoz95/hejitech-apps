#if os(iOS)
import AVKit
import SwiftUI

/// The tester's settings: join with a code, turn each level on or off, record, and handle what
/// hasn't been sent. Push it from the app's own settings, only when `TesterSessions.isBetaBuild`.
public struct TesterSessionsView: View {
    @ObservedObject private var sessions = TesterSessions.shared
    @State private var code = ""
    @State private var isJoining = false
    @State private var confirmLeave = false
    @State private var reviewing: Reviewing?

    private struct Reviewing: Identifiable { let id: UUID }

    public init() {}

    public var body: some View {
        Form {
            if sessions.testerName == nil { join } else { joined }
        }
        .navigationTitle("Beta testing")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $reviewing) { SessionReviewView(id: $0.id, sessions: sessions) }
    }

    @ViewBuilder private var join: some View {
        Section {
            TextField("Invite code", text: $code)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .font(.body.monospaced())
                .accessibilityIdentifier("tester-code")
            Button {
                isJoining = true
                Task {
                    await sessions.join(code: code)
                    isJoining = false
                }
            } label: {
                if isJoining { ProgressView() } else { Text("Join") }
            }
            .disabled(isJoining || code.normalizedTesterCode == nil)
            .accessibilityIdentifier("tester-join")
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                Text("Invited testers can share how they use the app, so the developer can find what's awkward or slow. Joining turns nothing on: you choose what to share next.")
                problem
            }
        }
    }

    @ViewBuilder private var joined: some View {
        Section {
            Toggle("Activity trace", isOn: Binding(get: { sessions.isTraceEnabled }, set: { sessions.setTraceEnabled($0) }))
                .accessibilityIdentifier("tester-trace")
        } header: {
            Text("Level 1")
        } footer: {
            Text("Records your taps, scrolls, screens and timing while the app is open, and sends them when you leave it. No pictures, and nothing you type or read. A small red dot shows while it's on.")
        }

        Section {
            Toggle("Screen video", isOn: Binding(get: { sessions.isVideoEnabled }, set: { sessions.setVideoEnabled($0) }))
                .accessibilityIdentifier("tester-video")
            if sessions.isVideoEnabled {
                Toggle("Always record", isOn: Binding(get: { sessions.isAlwaysRecording }, set: { sessions.setAlwaysRecording($0) }))
                    .accessibilityIdentifier("tester-always")
            }
            if sessions.isVideoEnabled, !sessions.isAlwaysRecording {
                Toggle("Include my voice", isOn: Binding(get: { sessions.isVoiceEnabled }, set: { sessions.setVoiceEnabled($0) }))
                    .disabled(isRecording)
                    .accessibilityIdentifier("tester-voice")
                Button {
                    Task { isRecording ? await sessions.stopVideo(keep: true) : await sessions.startVideo() }
                } label: {
                    Label(isRecording ? "Stop recording" : "Start recording", systemImage: isRecording ? "stop.circle.fill" : "record.circle")
                }
                .disabled(sessions.activity == .startingVideo || sessions.activity == .finishingVideo)
                .accessibilityIdentifier("tester-record")
            }
        } header: {
            Text("Level 2")
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                if sessions.isVideoEnabled, sessions.isAlwaysRecording {
                    Text("Records everything the app shows, plus your taps, whenever it's open. Each video is sent when you leave the app, over Wi-Fi, without asking you first. No sound. A solid red dot shows while recording. To keep something private, tap the dot and choose Stop: you can then delete that video, and Always record turns off.")
                } else {
                    Text("You start each recording, up to 5 minutes, and watch it before deciding to send or delete it. It shows everything in the app, plus your taps. A red timer shows while recording.")
                }
                if sessions.isVideoEnabled, sessions.isVoiceEnabled, !sessions.isAlwaysRecording {
                    Text("Say what you're trying to do and what bothers you. It's the most useful part.")
                }
                problem
            }
        }

        if !sessions.pending.isEmpty {
            Section {
                ForEach(sessions.pending) { record in
                    if record.state == .review {
                        Button { reviewing = Reviewing(id: record.id) } label: { row(record, "Review") }
                    } else {
                        row(record, sessions.isUploading ? "Sending…" : "Waiting to send")
                            .swipeActions { Button("Delete", role: .destructive) { sessions.delete(record.id) } }
                    }
                }
                if !sessions.isUploading, sessions.pending.contains(where: { $0.state == .queued }) {
                    Button("Send now") { sessions.upload() }
                }
            } header: {
                Text("Not sent yet")
            }
        }

        Section {
            Button("Leave beta testing", role: .destructive) { confirmLeave = true }
                .confirmationDialog("Leave beta testing?", isPresented: $confirmLeave, titleVisibility: .visible) {
                    Button("Leave", role: .destructive) { Task { await sessions.leave() } }
                } message: {
                    Text("Both levels turn off and unsent recordings are deleted.")
                }
        } footer: {
            Text("Joined as \(sessions.testerName ?? ""). Videos are deleted from the server after 14 days, traces after 90.")
        }
    }

    @ViewBuilder private var problem: some View {
        if let message = sessions.message {
            Text(message).foregroundColor(.red).accessibilityIdentifier("tester-message")
        }
    }

    private var isRecording: Bool {
        if case .video = sessions.activity { return true }
        return false
    }

    private func row(_ record: SessionRecord, _ status: String) -> some View {
        HStack {
            Image(systemName: record.mode == .video ? "video" : "hand.tap")
            VStack(alignment: .leading) {
                Text(record.startedAt, style: .date) + Text(" ") + Text(record.startedAt, style: .time)
                Text(Self.length(record.durationMs)).font(.footnote).foregroundColor(.secondary)
            }
            Spacer()
            Text(status).foregroundColor(.secondary)
        }
        .foregroundColor(.primary)
    }

    static func length(_ ms: Int) -> String { String(format: "%d:%02d", ms / 60_000, ms / 1000 % 60) }
}

/// Shown right after a recording: watch it, add a note, then send or delete it. Closing it any
/// other way keeps the recording on the phone, unsent.
struct SessionReviewView: View {
    let id: UUID
    @ObservedObject var sessions: TesterSessions
    @Environment(\.dismiss) private var dismiss
    @State private var note = ""
    @State private var player: AVPlayer?
    @State private var confirmDelete = false

    private var record: SessionRecord? { sessions.pending.first { $0.id == id } }
    private var spoken: String {
        (record?.events ?? []).filter { $0.type == .voice }.compactMap(\.text).joined(separator: " ")
    }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    if let player {
                        VideoPlayer(player: player)
                            .frame(height: 380)
                            .listRowInsets(EdgeInsets())
                    }
                } footer: {
                    Text("Only you can see this until you send it.")
                }
                if sessions.transcribing.contains(id) {
                    Section { HStack { ProgressView(); Text("Writing down what you said…").foregroundColor(.secondary) } }
                } else if !spoken.isEmpty {
                    Section("What you said") { Text(spoken) }
                }
                Section("Note (optional)") {
                    TextField("What were you trying to do?", text: $note)
                }
                Section {
                    Button("Send to the developer") {
                        sessions.send(id, note: note)
                        dismiss()
                    }
                    .font(.headline)
                    .accessibilityIdentifier("tester-send")
                    Button("Delete recording", role: .destructive) { confirmDelete = true }
                        .confirmationDialog("Delete this recording?", isPresented: $confirmDelete, titleVisibility: .visible) {
                            Button("Delete", role: .destructive) {
                                sessions.delete(id)
                                dismiss()
                            }
                        }
                }
            }
            .navigationTitle("Your recording")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Later") { dismiss() } } }
        }
        .navigationViewStyle(.stack)
        .onAppear { if player == nil { player = AVPlayer(url: sessions.store.videoURL(id)) } }
        .onDisappear { player?.pause() }
    }
}
#endif
