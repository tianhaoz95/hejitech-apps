import SwiftUI

/// Settings tab: persistent choice between Reader Mode and Full Page for Page 2,
/// plus synced account status from iPhone.
struct WatchSettingsView: View {
    @Environment(WatchModel.self) private var model
    @AppStorage(WatchDisplayMode.storageKey) private var displayMode: WatchDisplayMode = .reader

    var body: some View {
        List {
            Section("Artifact View") {
                ForEach(WatchDisplayMode.allCases) { mode in
                    Button {
                        displayMode = mode
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(mode.title)
                                    .font(.footnote.weight(.semibold))
                                    .foregroundStyle(.white)
                                Text(mode.subtitle)
                                    .font(.system(size: 10))
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            if displayMode == mode {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundStyle(WatchPalette.accent)
                            } else {
                                Image(systemName: "circle")
                                    .foregroundStyle(.secondary.opacity(0.5))
                            }
                        }
                    }
                    .listRowBackground(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(displayMode == mode ? WatchPalette.cardHighlight : WatchPalette.card)
                    )
                }
            }

            Section("Account") {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 5) {
                        Circle()
                            .fill(WatchPalette.green)
                            .frame(width: 6, height: 6)
                        Text("Synced from iPhone")
                            .font(.caption2.weight(.semibold))
                    }
                    if let email = model.email, !email.isEmpty {
                        Text(email)
                            .font(.system(size: 10))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
                .listRowBackground(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(WatchPalette.card)
                )

                Button {
                    model.requestSessionFromPhone()
                } label: {
                    if model.syncingPhone {
                        ProgressView()
                    } else {
                        Label("Sync Now", systemImage: "arrow.triangle.2.circlepath")
                            .font(.footnote)
                    }
                }
            }
        }
        .navigationTitle("Settings")
    }
}
