import SwiftUI

enum Tab: String { case today, calendar, review, plan }

struct RootView: View {
  @Environment(AppModel.self) private var model
  @State private var tab: Tab = Tab(rawValue: LaunchArgs.tab ?? "") ?? .today
  @State private var showSpaces = false
  @State private var showSettings = false
  @State private var pairLink: (server: String, code: String)?
  @State private var showWhatsNew = WhatsNewView.shouldShowAutomatically

  var body: some View {
    Group {
      if model.spaces.isEmpty {
        WelcomeView(prefill: pairLink ?? LaunchArgs.pairPrefill)
      } else {
        TabView(selection: $tab) {
          TodayView(tab: $tab, showSpaces: $showSpaces, showSettings: $showSettings)
            .tabItem { Label("Today", systemImage: "bolt.fill") }.tag(Tab.today)
          CalendarTab(showSpaces: $showSpaces)
            .tabItem { Label("Calendar", systemImage: "calendar") }.tag(Tab.calendar)
          ReviewView(showSpaces: $showSpaces)
            .tabItem { Label("Review", systemImage: "tray.full") }.tag(Tab.review)
            .badge(model.pendingLandings.count)
          PlanView(showSpaces: $showSpaces)
            .tabItem { Label("Plan", systemImage: "square.stack.3d.up") }.tag(Tab.plan)
            .badge(model.draftPlans.count + model.routineDrafts.count)
        }
        .sheet(isPresented: $showSpaces) { SpacesSheet() }
        .sheet(isPresented: $showSettings) { SettingsView() }
        .sheet(isPresented: $showWhatsNew) { WhatsNewView() }
        .sheet(item: Binding(get: { pairLink.map { PairPrefill(server: $0.server, code: $0.code) } }, set: { if $0 == nil { pairLink = nil } })) { p in
          NavigationStack { AddSpaceView(server: p.server, code: p.code, isSheet: true) }
        }
      }
    }
    .overlay(alignment: .bottom) { ToastView() }
    .onOpenURL { url in
      guard url.scheme == "flightplan", url.host == "pair",
            let c = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return }
      let q = Dictionary(uniqueKeysWithValues: (c.queryItems ?? []).map { ($0.name, $0.value ?? "") })
      pairLink = (q["server"] ?? "", q["code"] ?? "")
    }
    .task {
      #if DEBUG
      if model.spaces.isEmpty, let s = LaunchArgs.server, let c = LaunchArgs.code {
        try? await model.pair(server: s, code: c)
      }
      #endif
      if model.spaces.isEmpty && UserDefaults.standard.bool(forKey: "fpDemo") { await model.addDemo() }
      if LaunchArgs.open == "spaces" { showSpaces = true }
      if LaunchArgs.open == "settings" { showSettings = true }
    }
  }
}

struct PairPrefill: Identifiable { var server: String; var code: String; var id: String { server + code } }

struct ToastView: View {
  @Environment(AppModel.self) private var model
  var body: some View {
    if let t = model.toast {
      Text(t)
        .font(.subheadline.weight(.medium))
        .padding(.horizontal, 16).padding(.vertical, 10)
        .background(.regularMaterial, in: Capsule())
        .padding(.bottom, 70)
        .transition(.move(edge: .bottom).combined(with: .opacity))
        .task(id: t) {
          try? await Task.sleep(for: .seconds(2.5))
          withAnimation { model.toast = nil }
        }
    }
  }
}

/// The space switcher in every tab's toolbar: "All" or one space.
struct SpaceButton: View {
  @Environment(AppModel.self) private var model
  @Binding var show: Bool
  var body: some View {
    Button { show = true } label: {
      HStack(spacing: 4) {
        Image(systemName: "square.3.layers.3d")
        Text(model.spaces.count > 1 ? (model.selection == .all ? "All" : model.selectionTitle) : model.selectionTitle)
          .lineLimit(1)
      }
      .font(.subheadline.weight(.semibold))
    }
    .accessibilityLabel("Spaces")
  }
}

/// A space that failed to load, shown at the top of lists.
struct SpaceErrors: View {
  @Environment(AppModel.self) private var model
  var body: some View {
    ForEach(model.spaces.filter { model.errors[$0.id] != nil }) { s in
      Label {
        VStack(alignment: .leading, spacing: 2) {
          Text("Can't reach \(s.name)").font(.subheadline.weight(.semibold))
          Text(model.errors[s.id] ?? "").font(.caption).foregroundStyle(.secondary)
        }
      } icon: { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange) }
    }
  }
}
