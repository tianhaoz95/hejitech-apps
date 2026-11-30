import Foundation
import SwiftUI

/// One thing on the calendar, from any space: your entry, an agent-placed block, or another
/// space's time shown only as busy.
struct CalItem: Identifiable, Hashable {
  enum Kind: Hashable { case entry, block, busy }
  var id: String
  var space: String
  var kind: Kind
  var title: String
  var start: Date
  var end: Date
  var allDay: Bool
  var category: String // work | life (entries)
  var blockKind: String? // focus | review | launch (blocks)
  var why: String?
  var placedBy: String?
  var color: Color
  /// A block from a plan you haven't accepted yet (shown faint).
  var draftPlan: String? = nil

  var isAgent: Bool { kind == .block }
  var minutes: Int { Int(end.timeIntervalSince(start) / 60) }
}

extension Date {
  var startOfDay: Date { Calendar.current.startOfDay(for: self) }
  func adding(days: Int) -> Date { Calendar.current.date(byAdding: .day, value: days, to: self)! }
  func adding(minutes: Int) -> Date { addingTimeInterval(Double(minutes) * 60) }
  var minutesIntoDay: Double { timeIntervalSince(startOfDay) / 60 }
  func isSameDay(_ o: Date) -> Bool { Calendar.current.isDate(self, inSameDayAs: o) }
  /// ISO weekday: 1 = Monday … 7 = Sunday.
  var isoWeekday: Int { let w = Calendar.current.component(.weekday, from: self); return w == 1 ? 7 : w - 1 }
  var startOfWeek: Date { startOfDay.adding(days: 1 - isoWeekday) }
  var startOfMonth: Date { Calendar.current.date(from: Calendar.current.dateComponents([.year, .month], from: self))! }
  var dayKey: String {
    let c = Calendar.current.dateComponents([.year, .month, .day], from: self)
    return String(format: "%04d-%02d-%02d", c.year!, c.month!, c.day!)
  }
}

enum Fmt {
  static func time(_ d: Date) -> String { d.formatted(date: .omitted, time: .shortened) }
  static func range(_ a: Date, _ b: Date) -> String { "\(time(a))–\(time(b))" }
  static func dayTitle(_ d: Date) -> String { d.formatted(.dateTime.weekday(.wide).month(.wide).day()) }
  static func shortDay(_ d: Date) -> String { d.formatted(.dateTime.weekday(.abbreviated).month(.abbreviated).day()) }
  static func mins(_ m: Int) -> String {
    if m < 60 { return "\(m) min" }
    return m % 60 == 0 ? "\(m / 60)h" : "\(m / 60)h \(m % 60)m"
  }
  static func relative(_ d: Date) -> String { d.formatted(.relative(presentation: .named)) }
  static func dayFromKey(_ k: String) -> Date? {
    let p = k.split(separator: "-").compactMap { Int($0) }
    guard p.count == 3 else { return nil }
    return Calendar.current.date(from: DateComponents(year: p[0], month: p[1], day: p[2]))
  }
  static let weekdayNames = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
  static func days(_ ds: [Int]) -> String {
    let s = Set(ds)
    if s == [1, 2, 3, 4, 5] { return "Weekdays" }
    if s == [6, 7] { return "Weekends" }
    if s.count == 7 { return "Every day" }
    return ds.sorted().map { weekdayNames[$0] }.joined(separator: ", ")
  }
}

enum Theme {
  static let agent = Color.purple
  static let waiting = Color.orange
  static let work = Color.blue
  static let life = Color.orange
  static let now = Color.red

  static func blockIcon(_ kind: String?) -> String {
    switch kind {
    case "review": return "checkmark.bubble"
    case "launch": return "paperplane"
    default: return "brain.head.profile"
    }
  }
  static func taskIcon(_ kind: String) -> String {
    switch kind {
    case "delegate": return "paperplane"
    case "supervise": return "eye"
    default: return "person"
    }
  }
}
