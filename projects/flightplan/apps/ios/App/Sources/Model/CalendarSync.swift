import EventKit
import Foundation

/// Mirrors the calendars you pick into a space as your entries (agents see them as busy only).
enum CalendarSync {
  static let store = EKEventStore()

  static var authorized: Bool { EKEventStore.authorizationStatus(for: .event) == .fullAccess }

  static func requestAccess() async -> Bool {
    (try? await store.requestFullAccessToEvents()) ?? false
  }

  static func calendars() -> [EKCalendar] {
    guard authorized else { return [] }
    return store.calendars(for: .event).sorted { ($0.source.title, $0.title) < ($1.source.title, $1.title) }
  }

  /// Sends the next two weeks (and yesterday) of the chosen calendars; returns whether anything changed.
  static func push(space: Space, api: API) async throws -> Bool {
    guard authorized else { return false }
    let from = Date().startOfDay.adding(days: -1), to = Date().startOfDay.adding(days: 15)
    let cals = store.calendars(for: .event).filter { space.calendarIDs.contains($0.calendarIdentifier) }
    guard !cals.isEmpty else { return false }
    let events = store.events(matching: store.predicateForEvents(withStart: from, end: to, calendars: cals))
    let life = Set(space.lifeCalendarIDs)
    let items: [[String: Any]] = events.prefix(2000).compactMap { e in
      guard let s = e.startDate, var en = e.endDate else { return nil }
      if en <= s { en = s.adding(minutes: 15) }
      // Recurring events share an identifier; the start makes each occurrence unique.
      let ext = "\(e.calendarItemIdentifier)@\(Int(s.timeIntervalSince1970))"
      return [
        "external_id": ext, "title": e.title?.isEmpty == false ? e.title! : "Busy",
        "start": s, "end": en, "all_day": e.isAllDay, "busy": !e.isAllDay && e.availability != .free,
        "category": life.contains(e.calendar.calendarIdentifier) ? "life" : "work", "calendar": e.calendar.title,
      ]
    }
    let data = try await api.send("PUT", "/api/entries/import", ["source": "ios-calendar", "from": from, "to": to, "items": items])
    let r = try JSONSerialization.jsonObject(with: data) as? [String: Any]
    return ((r?["upserted"] as? Int) ?? 0) + ((r?["removed"] as? Int) ?? 0) > 0
  }
}
