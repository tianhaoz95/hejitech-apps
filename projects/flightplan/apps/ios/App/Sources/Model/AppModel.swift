import Foundation
import LocalAuthentication
import Observation
import SwiftUI

enum Selection: Hashable { case all, space(String) }

@MainActor @Observable
final class AppModel {
  var spaces: [Space] = []
  var states: [String: SpaceState] = [:]
  var errors: [String: String] = [:]
  var selection: Selection = .all
  var unlocked: Set<String> = []
  var loading = false
  var lastRefresh: Date?
  /// The loaded calendar range is centred on this date (Calendar tab moves it).
  var anchor = Date()
  var toast: String?

  private let spacesKey = "spaces.v1"
  private let installKey = "installMarker"
  private var lastSync: [String: Date] = [:]

  init() {
    // The Keychain survives deleting the app; a fresh install starts with no spaces.
    if !UserDefaults.standard.bool(forKey: installKey) {
      Keychain.wipeAll()
      UserDefaults.standard.set(true, forKey: installKey)
    }
    if let d = UserDefaults.standard.data(forKey: spacesKey), let s = try? JSONDecoder().decode([Space].self, from: d) {
      spaces = s.filter { Keychain.get($0.id) != nil }
    }
  }

  private func save() {
    if let d = try? JSONEncoder().encode(spaces) { UserDefaults.standard.set(d, forKey: spacesKey) }
  }

  func api(_ space: String) -> API? {
    guard let s = spaces.first(where: { $0.id == space }), let t = Keychain.get(space) else { return nil }
    return API(baseURL: s.baseURL, token: t)
  }

  func space(_ id: String) -> Space? { spaces.first { $0.id == id } }

  func update(_ space: Space) {
    guard let i = spaces.firstIndex(where: { $0.id == space.id }) else { return }
    spaces[i] = space
    save()
  }

  // ── spaces ──
  func pair(server raw: String, code: String) async throws {
    guard let url = API.normalize(raw) else { throw APIError(status: 0, code: "bad_url", message: "That doesn't look like a server address.") }
    let res = try await API(baseURL: url, token: nil).send("POST", "/api/pair", ["code": code, "device_name": UIDevice.current.name], as: PairResponse.self)
    var s = Space(url: url.absoluteString, name: res.space.space_name, userName: res.user.name, policy: res.space.display_policy)
    s.colorIndex = (spaces.map(\.colorIndex).max() ?? -1) + 1
    Keychain.set(res.token, for: s.id)
    spaces.append(s)
    save()
    await refresh()
  }

  /// Adds the built-in demo space (DemoServer): every screen works with sample data, no server needed.
  func addDemo() async {
    if let s = spaces.first(where: Demo.isDemo) { selection = .space(s.id); return }
    var s = Space(url: Demo.url, name: "Demo", userName: "You")
    s.colorIndex = (spaces.map(\.colorIndex).max() ?? -1) + 1
    Keychain.set(Demo.token, for: s.id)
    spaces.append(s)
    save()
    await refresh()
  }

  var hasDemo: Bool { spaces.contains(where: Demo.isDemo) }

  func remove(_ id: String) async {
    if let api = api(id) { _ = try? await api.send("POST", "/api/devices/self/revoke") }
    Keychain.delete(id)
    spaces.removeAll { $0.id == id }
    states[id] = nil
    errors[id] = nil
    if selection == .space(id) { selection = .all }
    save()
    Notifier.shared.reschedule(self)
  }

  func isLocked(_ id: String) -> Bool { (space(id)?.locked ?? false) && !unlocked.contains(id) }

  func unlock(_ id: String) async -> Bool {
    if !isLocked(id) { return true }
    let ctx = LAContext()
    let ok = (try? await ctx.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Show \(space(id)?.name ?? "this space")")) ?? false
    if ok { unlocked.insert(id) }
    return ok
  }

  func select(_ s: Selection) async {
    if case .space(let id) = s, !(await unlock(id)) { return }
    selection = s
  }

  /// Locked spaces lock again when the app goes to the background.
  func relock() { unlocked.removeAll() }

  // ── what's visible ──
  /// Spaces whose details show in the current selection.
  var detailSpaces: [String] {
    switch selection {
    case .space(let id): return isLocked(id) ? [] : [id]
    case .all: return spaces.filter { !isLocked($0.id) && ($0.policy == "side_by_side" || spaces.count == 1) }.map(\.id)
    }
  }

  /// Spaces that appear only as busy blocks (company policy "busy", or locked) in All.
  var busySpaces: [String] {
    guard selection == .all, spaces.count > 1 else { return [] }
    return spaces.filter { $0.policy == "busy" || ($0.policy == "side_by_side" && isLocked($0.id)) }.map(\.id)
  }

  var selectionTitle: String {
    switch selection {
    case .all: return spaces.count > 1 ? "All spaces" : (spaces.first?.name ?? "Flightplan")
    case .space(let id): return space(id)?.name ?? "Space"
    }
  }

  func calItems(from: Date, to: Date) -> [CalItem] {
    var out: [CalItem] = []
    for id in detailSpaces {
      guard let st = states[id], let sp = space(id) else { continue }
      let multi = detailSpaces.count > 1
      for e in st.entries where e.end > from && e.start < to {
        let base: Color = e.category == "life" ? Theme.life : Theme.work
        out.append(CalItem(id: "\(id)/\(e.id)", space: id, kind: .entry, title: e.title, start: e.start, end: e.end, allDay: e.all_day, category: e.category, color: multi ? sp.color : base))
      }
      for b in st.blocks where b.end > from && b.start < to {
        out.append(CalItem(id: "\(id)/\(b.id)", space: id, kind: .block, title: b.title, start: b.start, end: b.end, allDay: false, category: "work", blockKind: b.kind, why: b.why, placedBy: b.placed_by_name, color: Theme.agent))
      }
      for p in st.plans where p.status == "draft" {
        for (i, b) in p.blocks.enumerated() where b.end > from && b.start < to {
          out.append(CalItem(id: "\(id)/\(p.id)/\(i)", space: id, kind: .block, title: b.title, start: b.start, end: b.end, allDay: false, category: "work", blockKind: b.kind, why: "Proposed · \(b.why)", placedBy: p.placed_by_name, color: Theme.agent, draftPlan: p.id))
        }
      }
    }
    for id in busySpaces {
      guard let st = states[id], let sp = space(id) else { continue }
      let spans = st.entries.filter { $0.busy && !$0.all_day }.map { ($0.start, $0.end) } + st.blocks.map { ($0.start, $0.end) }
      for (i, s) in spans.enumerated() where s.1 > from && s.0 < to {
        out.append(CalItem(id: "\(id)/busy\(i)", space: id, kind: .busy, title: "Busy · \(sp.name)", start: s.0, end: s.1, allDay: false, category: "work", color: .gray))
      }
    }
    return out.sorted { ($0.start, $0.end) < ($1.start, $1.end) }
  }

  private func gather<T: Identifiable & Hashable>(_ f: (SpaceState) -> [T]) -> [InSpace<T>] where T.ID == String {
    detailSpaces.flatMap { id in (states[id].map(f) ?? []).map { InSpace(space: id, item: $0) } }
  }

  var runs: [InSpace<Run>] { gather(\.runs) }
  var activeRuns: [InSpace<Run>] {
    runs.filter { $0.item.status == "running" }.sorted { ($0.item.isWaiting ? 0 : 1, $0.item.end) < ($1.item.isWaiting ? 0 : 1, $1.item.end) }
  }
  var pendingLandings: [InSpace<Landing>] {
    gather(\.landings).filter { $0.item.status == "pending" && !$0.item.isExpired }
      .sorted { a, b in
        let ea = a.item.expires_at ?? .distantFuture, eb = b.item.expires_at ?? .distantFuture
        if ea != eb { return ea < eb }
        return a.item.blocks.count > b.item.blocks.count
      }
  }
  var decidedLandings: [InSpace<Landing>] { gather(\.landings).filter { $0.item.status != "pending" || $0.item.isExpired } }
  var tasks: [InSpace<TaskItem>] { gather(\.tasks) }
  var draftPlans: [InSpace<Plan>] { gather(\.plans).filter { $0.item.status == "draft" }.sorted { $0.item.day < $1.item.day } }
  var acceptedPlans: [InSpace<Plan>] { gather(\.plans).filter { $0.item.status == "accepted" } }
  var routineDrafts: [(space: String, draft: Routine)] { detailSpaces.compactMap { id in states[id]?.routine_draft.map { (id, $0) } } }

  func block(_ item: CalItem) -> Block? {
    states[item.space]?.blocks.first { "\(item.space)/\($0.id)" == item.id }
  }
  func entry(_ item: CalItem) -> Entry? {
    states[item.space]?.entries.first { "\(item.space)/\($0.id)" == item.id }
  }
  func landing(_ space: String, _ id: String) -> Landing? { states[space]?.landings.first { $0.id == id } }
  func task(_ space: String, _ id: String) -> TaskItem? { states[space]?.tasks.first { $0.id == id } }

  /// Minutes agents booked of you on a day, and the cap, across the visible spaces.
  func booked(on day: Date) -> (booked: Int, cap: Int) {
    let items = calItems(from: day.startOfDay, to: day.startOfDay.adding(days: 1)).filter { $0.kind == .block && $0.draftPlan == nil }
    let cap = detailSpaces.compactMap { states[$0]?.routine.daily_cap_min }.max() ?? 180
    return (items.reduce(0) { $0 + $1.minutes }, cap)
  }

  // ── loading ──
  func refresh(syncCalendars: Bool = true) async {
    guard !spaces.isEmpty else { return }
    loading = true
    defer { loading = false }
    let from = anchor.startOfDay.adding(days: -10), to = anchor.startOfDay.adding(days: 31)
    await withTaskGroup(of: (String, Result<SpaceState, Error>).self) { g in
      for s in spaces {
        guard let api = api(s.id) else { continue }
        g.addTask {
          do {
            let st: SpaceState = try await api.get("/api/state", query: ["from": JSONCoding.iso(from), "to": JSONCoding.iso(to)])
            return (s.id, .success(st))
          } catch { return (s.id, .failure(error)) }
        }
      }
      for await (id, r) in g {
        switch r {
        case .success(let st):
          states[id] = st
          errors[id] = nil
          if var sp = space(id), sp.name != st.server.space_name || sp.policy != st.server.display_policy {
            sp.name = st.server.space_name
            sp.policy = st.server.display_policy
            update(sp)
          }
        case .failure(let e):
          errors[id] = (e as? APIError)?.message ?? e.localizedDescription
        }
      }
    }
    lastRefresh = Date()
    // Keep each server on this phone's time zone (it decides what "today" means for agents).
    let tz = TimeZone.current.identifier
    for (id, st) in states where st.settings.timezone != tz {
      _ = try? await api(id)?.send("PATCH", "/api/settings", ["timezone": tz])
    }
    if syncCalendars { await syncCalendarsIfNeeded() }
    Notifier.shared.reschedule(self)
  }

  func syncCalendarsIfNeeded(force: Bool = false) async {
    for s in spaces where s.importCalendars && !s.calendarIDs.isEmpty {
      if !force, let t = lastSync[s.id], Date().timeIntervalSince(t) < 600 { continue }
      guard let api = api(s.id) else { continue }
      do {
        let changed = try await CalendarSync.push(space: s, api: api)
        lastSync[s.id] = Date()
        if changed, let st: SpaceState = try? await api.get("/api/state", query: ["from": JSONCoding.iso(anchor.startOfDay.adding(days: -10)), "to": JSONCoding.iso(anchor.startOfDay.adding(days: 31))]) {
          states[s.id] = st
        }
      } catch {
        errors[s.id] = "Calendar import: \(error.localizedDescription)"
      }
    }
  }

  func moveAnchor(to date: Date) async {
    let from = anchor.startOfDay.adding(days: -10), to = anchor.startOfDay.adding(days: 31)
    if date >= from.adding(days: 3) && date < to.adding(days: -7) { return }
    anchor = date
    await refresh(syncCalendars: false)
  }

  // ── actions ──
  /// Runs an action against a space, then reloads it; shows the server's message on failure.
  func act(_ space: String, _ method: String, _ path: String, _ body: [String: Any]? = nil, done: String? = nil) async {
    guard let api = api(space) else { return }
    do {
      try await api.send(method, path, body)
      if let done { toast = done }
      await refresh(syncCalendars: false)
    } catch {
      toast = (error as? APIError)?.message ?? error.localizedDescription
    }
  }

  func createAgent(_ space: String, name: String) async throws -> NewAgentResponse {
    guard let api = api(space) else { throw APIError(status: 0, code: "no_space", message: "No such space") }
    let r = try await api.send("POST", "/api/agents", ["name": name], as: NewAgentResponse.self)
    await refresh(syncCalendars: false)
    return r
  }
}
