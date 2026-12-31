import FolioKit
import SwiftUI

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var confirmSignOut = false
    @State private var confirmDelete = false
    @State private var showWhatsNew = false
    @State private var inviteLink = ""
    @State private var limitArtifacts = false
    @State private var maxArtifacts = 20
    @State private var limitVersions = false
    @State private var maxVersions = 10
    @State private var savingRetention = false
    @State private var retentionLoaded = false
    @AppStorage(AppTheme.storageKey) private var appTheme: AppTheme = .device
    @AppStorage(HomeSpacing.storageKey) private var homeSpacing: HomeSpacing = .compact
    @AppStorage(PreviewPrefs.defaultZoomKey) private var defaultZoom: Double = 1.0
    @AppStorage(PreviewPrefs.defaultFitKey) private var defaultFit: Bool = false

    var body: some View {
        @Bindable var model = model
        NavigationStack {
            Form {
                Section {
                    LabeledContent("Signed in as", value: model.email ?? "Apple ID (email hidden)")
                }

                Section {
                    Toggle("Notifications", isOn: Binding(get: { model.pushEnabled }, set: { on in Task { await model.setPushEnabled(on) } }))
                    if model.pushEnabled {
                        Toggle("Suggestions", isOn: $model.pushPrefs.suggestions)
                        Toggle("Comments", isOn: $model.pushPrefs.comments)
                        Toggle("New versions from agents", isOn: $model.pushPrefs.edits)
                    }
                } header: {
                    Text("Notifications")
                } footer: {
                    Text("Folio tells you when your agents or the people you share with suggest a change, comment or save a version. What you do yourself in Folio doesn't notify you. Accept, reject or reply right from the notification.")
                }
                .onChange(of: model.pushPrefs) { _, _ in Task { await model.savePushPrefs() } }

                Section {
                    NavigationLink { ProView() } label: {
                        LabeledContent {
                            Text(model.pro.map { $0.pro ? "Pro" : "Free" } ?? "")
                        } label: {
                            Label("Folio Pro", systemImage: "seal")
                        }
                    }
                } header: {
                    Text("Plan")
                } footer: {
                    Text("Webhooks (Pro) are set up on Folio's site, in Settings.")
                }

                if let usage = model.accountSettings?.usage {
                    Section {
                        UsageMeterRow(
                            title: "Storage",
                            value: "\(Self.formatBytes(usage.storage_bytes)) / \(Self.formatBytes(usage.storage_limit_bytes))",
                            detail: "\(usage.versions.formatted()) stored \(usage.versions == 1 ? "version" : "versions")",
                            ratio: usage.storageRatio
                        )
                        UsageMeterRow(
                            title: "Requests (this month)",
                            value: "\(usage.requests.formatted()) / \(usage.requests_limit.formatted())",
                            detail: "\(usage.api_requests.formatted()) web & app · \(usage.mcp_requests.formatted()) MCP agents",
                            ratio: usage.requestsRatio
                        )
                        UsageMeterRow(
                            title: "Artifacts",
                            value: "\(usage.artifacts.formatted()) / \(usage.artifacts_limit.formatted())",
                            detail: usage.favorite_artifacts > 0 ? "\(usage.favorite_artifacts) favorited (protected)" : "Owned artifacts",
                            ratio: usage.artifactsRatio
                        )
                        if let saves = usage.saves {
                            UsageMeterRow(
                                title: "Saves",
                                value: usage.saves_limit.map { "\(saves.formatted()) / \($0.formatted())" } ?? saves.formatted(),
                                detail: "New versions this month. Live data doesn't count.",
                                ratio: usage.savesRatio
                            )
                        }
                        if let start = usage.limits_start {
                            Text("The free plan's limits start \(start.formatted(.dateTime.month(.wide).day().year())). Nothing you have will be deleted.")
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    } header: {
                        Text("Usage · Monthly (\(Self.formatPeriod(usage)))")
                    }
                }

                if model.accountSettings?.retention_locked == true, let r = model.accountSettings?.retention {
                    Section {
                        LabeledContent("Keep most recent artifacts", value: r.max_artifacts.map { "\($0)" } ?? "All")
                        LabeledContent("Keep versions per artifact", value: r.max_versions.map { "\($0)" } ?? "All")
                        NavigationLink { ProView() } label: {
                            Label("Change with Folio Pro", systemImage: "lock.open")
                        }
                    } header: {
                        Text("Storage & retention")
                    } footer: {
                        Text("The free plan keeps the latest versions of each artifact and removes older ones automatically. Your artifacts are never deleted to make room.")
                    }
                } else {
                Section {
                    Toggle("Limit kept artifacts", isOn: $limitArtifacts)
                    if limitArtifacts {
                        Stepper("Keep most recent \(maxArtifacts)", value: $maxArtifacts, in: 1...1000)
                    }
                    Toggle("Limit versions per artifact", isOn: $limitVersions)
                    if limitVersions {
                        Stepper("Keep most recent \(maxVersions)", value: $maxVersions, in: 1...1000)
                    }
                    if retentionDirty {
                        Button {
                            Task { await saveRetention() }
                        } label: {
                            if savingRetention {
                                ProgressView()
                            } else {
                                Text("Save retention")
                            }
                        }
                        .disabled(savingRetention)
                    }
                } header: {
                    Text("Storage & retention")
                } footer: {
                    Text("Automatically removes older artifacts and versions to save space. Favorites count toward the artifact limit but are never deleted; their old versions are trimmed.")
                }
                }

                Section {
                    Picker("Theme", selection: $appTheme) {
                        ForEach(AppTheme.allCases) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)
                } header: {
                    Text("Appearance")
                } footer: {
                    Text("Device follows your iPhone's Light or Dark setting.")
                }

                Section {
                    Picker("Spacing", selection: $homeSpacing) {
                        ForEach(HomeSpacing.allCases) { Text($0.label).tag($0) }
                    }
                } header: {
                    Text("Home screen")
                } footer: {
                    Text("Compact fits the most on screen. Comfortable and Spacious give each artifact more room.")
                }

                Section {
                    Picker("Default zoom", selection: $defaultZoom) {
                        ForEach(PreviewPrefs.zoomSteps, id: \.self) { step in
                            Text(PreviewPrefs.label(for: step)).tag(step)
                        }
                    }
                    Toggle("Fit desktop pages to screen", isOn: $defaultFit)
                } header: {
                    Text("Artifact preview")
                } footer: {
                    Text("You can also adjust zoom and Fit to screen for any individual artifact from the aA button while viewing it.")
                }

                Section("Agents") {
                    NavigationLink { ConnectView() } label: { Label("Connect an agent", systemImage: "point.3.connected.trianglepath.dotted") }
                    NavigationLink { TokensView() } label: { Label("Agent tokens", systemImage: "key") }
                }

                Section {
                    HStack {
                        TextField("Paste an invite link", text: $inviteLink)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        Button("Open") {
                            if let u = URL(string: inviteLink.trimmingCharacters(in: .whitespaces)), AppModel.inviteToken(u) != nil {
                                dismiss()
                                model.handle(url: u)
                            } else {
                                model.flash("That isn't a Folio invite link.")
                            }
                        }
                        .disabled(inviteLink.isEmpty)
                    }
                } header: {
                    Text("Invites")
                } footer: {
                    Text("Invite links open in Folio when you tap them, or paste one here.")
                }

                Section {
                    Button { showWhatsNew = true } label: { Label("What's new", systemImage: "sparkles") }
                    Link(destination: model.config.site.appendingPathComponent("support/")) { Label("Help", systemImage: "questionmark.circle") }
                    Link(destination: model.config.site.appendingPathComponent("privacy/")) { Label("Privacy", systemImage: "hand.raised") }
                    Link(destination: model.config.site.appendingPathComponent("terms/")) { Label("Terms", systemImage: "doc.text") }
                } footer: {
                    Text("Folio \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "") (\(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""))\(model.config.isLocal ? " · local" : "")")
                }

                Section {
                    Button("Sign out") { confirmSignOut = true }
                    Button("Delete my Folio data", role: .destructive) { confirmDelete = true }
                } footer: {
                    Text("Deleting removes everything Folio keeps for you: your artifacts and their history, your access to artifacts shared with you, agent connections and this device. Your comments and versions on other people's artifacts stay, without your name. Your sign-in is shared with other HEJI apps and isn't affected.")
                }
            }
            .paperBackground()
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .sheet(isPresented: $showWhatsNew) { WhatsNewView() }
            .task {
                async let p: Void = model.refreshPro()
                async let s: Void = model.refreshSettings()
                _ = await (p, s)
                syncRetentionFromModel()
            }
            .alert("Sign out of Folio?", isPresented: $confirmSignOut) {
                Button("Sign out", role: .destructive) {
                    Task {
                        await model.signOut()
                        dismiss()
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .alert("Delete your Folio data?", isPresented: $confirmDelete) {
                Button("Delete", role: .destructive) {
                    Task {
                        do {
                            try await model.deleteAllData()
                            dismiss()
                        } catch { model.flash(error.localizedDescription) }
                    }
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("Your artifacts and their history are deleted for everyone they're shared with. This can't be undone.")
            }
        }
    }

    private var desiredMaxArtifacts: Int? { limitArtifacts ? maxArtifacts : nil }
    private var desiredMaxVersions: Int? { limitVersions ? maxVersions : nil }

    private var retentionDirty: Bool {
        guard retentionLoaded, let r = model.accountSettings?.retention else { return false }
        return r.max_artifacts != desiredMaxArtifacts || r.max_versions != desiredMaxVersions
    }

    private func syncRetentionFromModel() {
        guard let r = model.accountSettings?.retention else { return }
        if let ma = r.max_artifacts {
            limitArtifacts = true
            maxArtifacts = ma
        } else {
            limitArtifacts = false
        }
        if let mv = r.max_versions {
            limitVersions = true
            maxVersions = mv
        } else {
            limitVersions = false
        }
        retentionLoaded = true
    }

    private func saveRetention() async {
        savingRetention = true
        defer { savingRetention = false }
        do {
            let res = try await model.saveRetention(maxArtifacts: desiredMaxArtifacts, maxVersions: desiredMaxVersions)
            syncRetentionFromModel()
            var parts: [String] = []
            if let a = res.pruned?.artifacts, a > 0 { parts.append("\(a) old \(a == 1 ? "artifact" : "artifacts")") }
            if let v = res.pruned?.versions, v > 0 { parts.append("\(v) old \(v == 1 ? "version" : "versions")") }
            model.flash(parts.isEmpty ? "Retention settings saved" : "Saved · pruned \(parts.joined(separator: " and "))")
        } catch {
            model.flash(error.localizedDescription)
        }
    }

    private static func formatBytes(_ bytes: Int64) -> String {
        ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
    }

    private static func formatPeriod(_ usage: UsageSummary) -> String {
        let fmt = DateFormatter()
        fmt.timeZone = TimeZone(secondsFromGMT: 0)
        fmt.dateFormat = "MMM d"
        let endInclusive = usage.period_end.addingTimeInterval(-1)
        return "\(fmt.string(from: usage.period_start)) – \(fmt.string(from: endInclusive))"
    }
}

private struct UsageMeterRow: View {
    let title: String
    let value: String
    let detail: String
    let ratio: Double

    private var tint: Color {
        if ratio >= 0.95 { return .red }
        if ratio >= 0.8 { return .orange }
        return .accentColor
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(title).font(.subheadline.weight(.medium))
                Spacer()
                Text(value).font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
            ProgressView(value: ratio)
                .tint(tint)
            Text(detail).font(.caption).foregroundStyle(.secondary)
        }
        .padding(.vertical, 2)
    }
}

/// How to connect each agent: the MCP address and the one step each client needs.
struct ConnectView: View {
    /// Opened as a sheet (the empty home screen) rather than pushed from Settings.
    var showsDone = false
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    private var mcp: String { model.config.mcpURL.absoluteString }

    var body: some View {
        List {
            Section {
                CopyRow(label: "Folio's MCP address", value: mcp)
            } footer: {
                Text("Add Folio to an agent with this address. It signs in to your Folio account the first time, so everything it makes shows up here.")
            }
            Section("Claude (app, web, desktop)") {
                Text("Settings → Connectors → Add custom connector. Name it Folio and paste the address above. A connector added on claude.ai also works in the Claude app on this iPhone.")
                    .font(.subheadline)
            }
            Section("Claude Code") {
                CopyRow(label: "Run", value: "claude mcp add --transport http folio \(mcp)", mono: true)
                Text("Then /mcp → folio → Authenticate.").font(.subheadline).foregroundStyle(.secondary)
            }
            Section("Gemini CLI") {
                CopyRow(label: "~/.gemini/settings.json", value: "{ \"mcpServers\": { \"folio\": { \"httpUrl\": \"\(mcp)\" } } }", mono: true)
                Text("Then /mcp auth folio.").font(.subheadline).foregroundStyle(.secondary)
            }
            Section("ChatGPT") {
                Text("Settings → Apps & Connectors → Advanced settings → Developer mode, then create a connector with the address above and OAuth.").font(.subheadline)
            }
            Section("Codex") {
                CopyRow(label: "~/.codex/config.toml", value: "[mcp_servers.folio]\nurl = \"\(mcp)\"", mono: true)
                Text("Then codex mcp login folio.").font(.subheadline).foregroundStyle(.secondary)
            }
            Section("Other agents") {
                Text("Any MCP client with remote (Streamable HTTP) servers works. One that can't sign in can use an agent token instead.").font(.subheadline)
                NavigationLink("Agent tokens") { TokensView() }
            }
            Section {
                Link(destination: model.config.site.appendingPathComponent("connect/")) { Label("Full guide on the web", systemImage: "safari") }
            }
        }
        .paperBackground()
        .navigationTitle("Connect an agent")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if showsDone {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
        }
    }
}

struct CopyRow: View {
    @Environment(AppModel.self) private var model
    let label: String
    let value: String
    var mono = false

    var body: some View {
        Button {
            UIPasteboard.general.string = value
            model.flash("Copied")
        } label: {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(label).font(.caption).foregroundStyle(.secondary)
                    Text(value).font(mono ? .footnote.monospaced() : .body).foregroundStyle(.primary).textSelection(.enabled)
                }
                Spacer()
                Image(systemName: "doc.on.doc").foregroundStyle(Color.accentColor)
            }
        }
        .accessibilityHint("Copies it")
    }
}

/// Personal tokens for agents that can't sign in (sent as `Authorization: Bearer fol_…`).
struct TokensView: View {
    @Environment(AppModel.self) private var model
    @State private var tokens: [AgentToken] = []
    @State private var name = ""
    @State private var made: NewToken?

    var body: some View {
        List {
            Section {
                HStack {
                    TextField("Name, e.g. My script", text: $name)
                    Button("Make") {
                        Task {
                            do {
                                made = try await model.api.makeToken(name: name.isEmpty ? "Agent" : name)
                                name = ""
                                await load()
                            } catch { model.flash(error.localizedDescription) }
                        }
                    }
                }
                if let made {
                    CopyRow(label: "Copy it now: it isn't shown again", value: made.token, mono: true)
                }
            } footer: {
                Text("Agents that sign in themselves don't need one. A token can do anything you can in Folio except delete artifacts.")
            }
            if !tokens.isEmpty {
                Section("Tokens") {
                    ForEach(tokens) { t in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(t.name)
                            Text(t.last_used_at.map { "Used \($0.formatted(.relative(presentation: .named)))" } ?? "Never used").font(.caption).foregroundStyle(.secondary)
                        }
                        .swipeActions {
                            Button("Revoke", role: .destructive) {
                                Task {
                                    try? await model.api.revokeToken(t.id)
                                    await load()
                                }
                            }
                        }
                    }
                }
            }
        }
        .paperBackground()
        .navigationTitle("Agent tokens")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func load() async {
        tokens = (try? await model.api.tokens()) ?? tokens
    }
}
