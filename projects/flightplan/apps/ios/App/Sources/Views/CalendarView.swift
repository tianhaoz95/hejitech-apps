import SwiftUI

/// Calendar tab: Day / Week / Month, like Apple Calendar. Solid = yours, dashed = placed by
/// agents, the thin rail on the right = agent runs (striped orange when one is waiting on you).
struct CalendarTab: View {
  @Environment(AppModel.self) private var model
  @Binding var showSpaces: Bool
  enum Mode: String, CaseIterable { case day = "Day", week = "Week", month = "Month" }
  @State private var mode: Mode = Mode(rawValue: (LaunchArgs.calMode ?? "").capitalized) ?? .day
  @State private var date = Date().startOfDay
  @State private var selected: CalItem?
  @State private var newEntryAt: NewEntry?

  var body: some View {
    NavigationStack {
      VStack(spacing: 0) {
        Picker("View", selection: $mode) { ForEach(Mode.allCases, id: \.self) { Text($0.rawValue) } }
          .pickerStyle(.segmented).padding(.horizontal).padding(.bottom, 8)
        switch mode {
        case .day:
          DayPage(date: $date, onSelect: { selected = $0 }, onNew: { newEntryAt = NewEntry(start: $0) })
        case .week:
          WeekPage(date: $date, onPick: { date = $0; withAnimation { mode = .day } })
        case .month:
          MonthPage(date: $date, onPick: { date = $0; withAnimation { mode = .day } })
        }
      }
      .navigationTitle(date.formatted(.dateTime.month(.wide)))
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .topBarLeading) {
          Button("Today") { withAnimation { date = Date().startOfDay } }.disabled(date.isSameDay(Date()) && mode == .day)
        }
        ToolbarItem(placement: .topBarTrailing) { SpaceButton(show: $showSpaces) }
        ToolbarItem(placement: .topBarTrailing) {
          Button { newEntryAt = NewEntry(start: nextQuarter(on: date)) } label: { Image(systemName: "plus") }.accessibilityLabel("New entry")
        }
      }
      .sheet(item: $selected) { ItemSheet(item: $0) }
      .sheet(item: $newEntryAt) { n in EntryEditor(spaceID: nil, entry: nil, start: n.start) }
      .task(id: date) { await model.moveAnchor(to: date) }
      .refreshable { await model.refresh() }
    }
  }

  func nextQuarter(on day: Date) -> Date {
    let now = Date()
    let base = day.isSameDay(now) ? now : day.startOfDay.adding(minutes: 9 * 60)
    let m = Int(base.minutesIntoDay)
    return base.startOfDay.adding(minutes: ((m + 14) / 15) * 15)
  }
}

struct NewEntry: Identifiable { var start: Date; var id: Date { start } }

// MARK: Day

struct DayPage: View {
  @Environment(AppModel.self) private var model
  @Binding var date: Date
  var onSelect: (CalItem) -> Void
  var onNew: (Date) -> Void

  var body: some View {
    let items = model.calItems(from: date, to: date.adding(days: 1))
    VStack(spacing: 0) {
      WeekStrip(date: $date)
      HStack {
        Text(Fmt.dayTitle(date)).font(.headline)
        Spacer()
        let b = model.booked(on: date)
        if b.booked > 0 { Text("agents booked \(Fmt.mins(b.booked)) of \(Fmt.mins(b.cap))").font(.caption).foregroundStyle(Theme.agent) }
      }
      .padding(.horizontal).padding(.vertical, 8)
      AllDayRow(date: date, items: items.filter(\.allDay), onSelect: onSelect)
      Divider()
      ScrollViewReader { proxy in
        ScrollView {
          DayGrid(day: date, items: items.filter { !$0.allDay }, runs: model.runs.map(\.item), windows: windows, onSelect: onSelect, onNew: onNew)
            .padding(.bottom, 24)
        }
        .onAppear { scroll(proxy) }
        .onChange(of: date) { scroll(proxy) }
      }
    }
    .gesture(DragGesture(minimumDistance: 30).onEnded { v in
      guard abs(v.translation.width) > abs(v.translation.height) * 1.5 else { return }
      withAnimation { date = date.adding(days: v.translation.width < 0 ? 1 : -1) }
    })
  }

  var windows: [RoutineWindow] {
    guard let id = model.detailSpaces.first, let r = model.states[id]?.routine else { return [] }
    return r.windows.filter { $0.days.contains(date.isoWeekday) }
  }

  func scroll(_ proxy: ScrollViewProxy) {
    let h = date.isSameDay(Date()) ? max(0, Calendar.current.component(.hour, from: Date()) - 4) : 8 // now sits in the upper half, the morning still in view
    proxy.scrollTo("h\(h)", anchor: .top)
  }
}

struct WeekStrip: View {
  @Binding var date: Date
  var body: some View {
    let start = date.startOfWeek
    HStack(spacing: 0) {
      ForEach(0..<7, id: \.self) { i in
        let d = start.adding(days: i)
        let on = d.isSameDay(date), today = d.isSameDay(Date())
        Button { withAnimation { date = d } } label: {
          VStack(spacing: 4) {
            Text(d.formatted(.dateTime.weekday(.narrow))).font(.caption2).foregroundStyle(.secondary)
            Text("\(Calendar.current.component(.day, from: d))")
              .font(.callout.weight(on || today ? .semibold : .regular))
              .foregroundStyle(on ? Color.white : (today ? Theme.now : .primary))
              .frame(width: 32, height: 32)
              .background(Circle().fill(on ? (today ? Theme.now : Color.primary) : .clear))
          }
          .frame(maxWidth: .infinity)
        }
        .buttonStyle(.plain)
      }
    }
    .padding(.horizontal, 8)
  }
}

struct AllDayRow: View {
  @Environment(AppModel.self) private var model
  var date: Date
  var items: [CalItem]
  var onSelect: (CalItem) -> Void
  var body: some View {
    // Overnight landings: what agents finished since yesterday evening, waiting for you.
    let landed = model.pendingLandings.filter { $0.item.created_at >= date.adding(minutes: -6 * 60) && $0.item.created_at < date.adding(minutes: 9 * 60) }
    if !items.isEmpty || !landed.isEmpty {
      ScrollView(.horizontal, showsIndicators: false) {
        HStack(spacing: 6) {
          Text("all-day").font(.caption2).foregroundStyle(.secondary).frame(width: 44, alignment: .leading)
          ForEach(items) { i in
            Button { onSelect(i) } label: {
              Text(i.title).font(.caption.weight(.medium)).lineLimit(1)
                .padding(.horizontal, 8).padding(.vertical, 4)
                .background(i.color.opacity(0.18), in: RoundedRectangle(cornerRadius: 5))
            }.buttonStyle(.plain)
          }
          ForEach(landed) { l in
            Label("Landed: \(l.item.title)", systemImage: "airplane.arrival")
              .font(.caption.weight(.medium)).lineLimit(1).foregroundStyle(Theme.agent)
              .padding(.horizontal, 8).padding(.vertical, 4)
              .overlay(RoundedRectangle(cornerRadius: 5).strokeBorder(Theme.agent, style: StrokeStyle(lineWidth: 1, dash: [3, 2])))
          }
        }
        .padding(.horizontal).padding(.bottom, 6)
      }
    }
  }
}

/// The hour grid. Items in a cluster of overlaps share the width.
struct DayGrid: View {
  var day: Date
  var items: [CalItem]
  var runs: [Run]
  var windows: [RoutineWindow]
  var hourHeight: CGFloat = 54
  var fromHour = 0
  var toHour = 24
  var compact = false
  var onSelect: (CalItem) -> Void = { _ in }
  var onNew: ((Date) -> Void)? = nil

  private let gutter: CGFloat = 50
  private let rail: CGFloat = 20

  var body: some View {
    GeometryReader { g in
      let width = g.size.width - gutter - rail - 10
      ZStack(alignment: .topLeading) {
        // Routine windows: a faint band where agents should place focus / review / launch.
        ForEach(Array(windows.enumerated()), id: \.offset) { _, w in
          if let a = minutesOf(w.start), let b = minutesOf(w.end) {
            let tint: Color = (w.kind == "life" || w.kind == "no_agents") ? .gray : Theme.agent
            Rectangle().fill(tint.opacity(w.kind == "life" || w.kind == "no_agents" ? 0.08 : 0.04))
              .frame(width: width + rail, height: y(b) - y(a))
              .offset(x: gutter, y: y(a))
          }
        }
        // Hour lines, laid out (not offset) so ScrollViewReader can scroll to an hour.
        VStack(spacing: 0) {
          ForEach(fromHour..<toHour, id: \.self) { h in
            HStack(alignment: .top, spacing: 6) {
              Text(hourLabel(h)).font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
                .frame(width: gutter - 8, alignment: .trailing)
                .offset(y: -6)
              Rectangle().fill(Color.secondary.opacity(0.2)).frame(height: 0.5)
            }
            .frame(height: hourHeight, alignment: .top)
            .id("h\(h)")
          }
        }
        // Tap empty time to add an entry there.
        if let onNew {
          Color.clear.contentShape(Rectangle())
            .frame(width: width, height: y(Double(toHour * 60)))
            .offset(x: gutter)
            .onTapGesture { p in
              let m = Double(fromHour * 60) + Double(p.y / hourHeight * 60)
              onNew(day.startOfDay.adding(minutes: Int(m / 15) * 15))
            }
        }
        ForEach(layout(width: width)) { p in
          Button { onSelect(p.item) } label: { GridBlock(item: p.item, compact: compact || p.height < 34) }
            .buttonStyle(.plain)
            .frame(width: p.width - 2, height: max(p.height - 2, 14))
            .offset(x: gutter + p.x, y: p.y + 1)
        }
        // Agent runs rail.
        let dayRuns = runs.filter { $0.started_at < dayEnd && $0.end > day.startOfDay && $0.status != "withdrawn" }.sorted { $0.started_at < $1.started_at }
        ForEach(Array(dayRuns.enumerated()), id: \.element.id) { i, r in
          let a = max(day.startOfDay, r.started_at), b = min(dayEnd, max(r.end, r.started_at.adding(minutes: 15)))
          RunBar(run: r).frame(width: 4, height: max(8, y(b.minutesIntoDayOr24(day)) - y(a.minutesIntoDay)))
            .offset(x: gutter + width + 4 + CGFloat(i % 3) * 6, y: y(a.minutesIntoDay))
        }
        if day.isSameDay(Date()) {
          TimelineView(.periodic(from: .now, by: 60)) { ctx in
            HStack(spacing: 0) {
              Circle().fill(Theme.now).frame(width: 8, height: 8)
              Rectangle().fill(Theme.now).frame(height: 1.5)
            }
            .frame(width: width + rail + 4)
            .offset(x: gutter - 4, y: y(ctx.date.minutesIntoDay) - 4)
          }
        }
      }
    }
    .frame(height: y(Double(toHour * 60)) + 6)
  }

  var dayEnd: Date { day.startOfDay.adding(days: 1) }
  func y(_ minutes: Double) -> CGFloat { CGFloat(minutes - Double(fromHour * 60)) / 60 * hourHeight }
  func minutesOf(_ hhmm: String) -> Double? {
    let p = hhmm.split(separator: ":").compactMap { Double($0) }
    return p.count == 2 ? p[0] * 60 + p[1] : nil
  }
  func hourLabel(_ h: Int) -> String {
    Calendar.current.date(bySettingHour: h, minute: 0, second: 0, of: day)!.formatted(.dateTime.hour())
  }

  struct Placed: Identifiable { var item: CalItem; var x: CGFloat; var y: CGFloat; var width: CGFloat; var height: CGFloat; var id: String { item.id } }

  func layout(width: CGFloat) -> [Placed] {
    let lo = day.startOfDay.adding(minutes: fromHour * 60), hi = day.startOfDay.adding(minutes: toHour * 60)
    return overlapColumns(items.filter { $0.end > lo && $0.start < hi }).map { it, c, cols in
      let a = max(it.start, lo), b = min(it.end, hi)
      return Placed(item: it, x: CGFloat(c) * width / CGFloat(cols), y: y(a.minutesIntoDay), width: width / CGFloat(cols), height: y(b.minutesIntoDayOr24(day)) - y(a.minutesIntoDay))
    }
  }
}

/// Packs overlapping items into side-by-side columns: (item, its column, columns in its cluster).
func overlapColumns(_ items: [CalItem]) -> [(CalItem, Int, Int)] {
  let sorted = items.sorted { ($0.start, $0.end) < ($1.start, $1.end) }
  var out: [(CalItem, Int, Int)] = []
  var cluster: [(CalItem, Int)] = []
  var clusterEnd = Date.distantPast
  var colEnds: [Date] = []
  func flush() {
    for (it, c) in cluster { out.append((it, c, max(1, colEnds.count))) }
    cluster = []; colEnds = []
  }
  for it in sorted {
    if it.start >= clusterEnd { flush() }
    if let c = colEnds.firstIndex(where: { $0 <= it.start }) { colEnds[c] = it.end; cluster.append((it, c)) }
    else { colEnds.append(it.end); cluster.append((it, colEnds.count - 1)) }
    clusterEnd = max(clusterEnd, it.end)
  }
  flush()
  return out
}

extension Date {
  /// Minutes into `day`, or 1440 if this is the next midnight.
  func minutesIntoDayOr24(_ day: Date) -> Double {
    isSameDay(day) ? minutesIntoDay : (self > day ? 1440 : 0)
  }
}

struct GridBlock: View {
  var item: CalItem
  var compact: Bool
  var body: some View {
    let agent = item.isAgent, busy = item.kind == .busy
    ZStack(alignment: .topLeading) {
      RoundedRectangle(cornerRadius: 5)
        .fill(agent ? Theme.agent.opacity(0.08) : item.color.opacity(busy ? 0.12 : 0.2))
      if agent {
        RoundedRectangle(cornerRadius: 5).strokeBorder(Theme.agent.opacity(0.8), style: StrokeStyle(lineWidth: 1.2, dash: [4, 3]))
      } else {
        HStack { RoundedRectangle(cornerRadius: 1.5).fill(item.color).frame(width: 3); Spacer() }
      }
      VStack(alignment: .leading, spacing: 1) {
        HStack(spacing: 3) {
          if agent { Image(systemName: Theme.blockIcon(item.blockKind)).font(.system(size: 9, weight: .semibold)) }
          Text(item.title).font(.system(size: compact ? 10 : 12, weight: .semibold)).lineLimit(compact ? 1 : 2)
        }
        if !compact {
          Text(agent ? (item.why ?? "") : Fmt.range(item.start, item.end)).font(.system(size: 10)).lineLimit(1).opacity(0.8)
        }
      }
      .foregroundStyle(agent ? Theme.agent : (busy ? .secondary : item.color))
      .padding(.leading, agent ? 5 : 7).padding(.trailing, 3).padding(.top, compact ? 1 : 3)
    }
    .opacity(item.draftPlan != nil ? 0.5 : 1)
  }
}

struct RunBar: View {
  var run: Run
  var body: some View {
    if run.isWaiting {
      Capsule().fill(Theme.waiting.opacity(0.35))
        .overlay(Stripes().stroke(Theme.waiting, lineWidth: 1.5).clipShape(Capsule()))
    } else {
      Capsule().fill(run.status == "failed" ? Color.red.opacity(0.6) : Theme.agent.opacity(run.status == "running" ? 0.7 : 0.3))
    }
  }
}

struct Stripes: Shape {
  func path(in r: CGRect) -> Path {
    var p = Path()
    var y: CGFloat = -r.width
    while y < r.height { p.move(to: CGPoint(x: 0, y: y + r.width)); p.addLine(to: CGPoint(x: r.width, y: y)); y += 5 }
    return p
  }
}

// MARK: Week

struct WeekPage: View {
  @Environment(AppModel.self) private var model
  @Binding var date: Date
  var onPick: (Date) -> Void
  private let hourH: CGFloat = 30
  private let from = 7, to = 23

  var body: some View {
    let start = date.startOfWeek
    let items = model.calItems(from: start, to: start.adding(days: 7))
    VStack(spacing: 0) {
      HStack(spacing: 0) {
        Button { withAnimation { date = date.adding(days: -7) } } label: { Image(systemName: "chevron.left") }.frame(width: 34)
        ForEach(0..<7, id: \.self) { i in
          let d = start.adding(days: i)
          Button { onPick(d) } label: {
            VStack(spacing: 2) {
              Text(d.formatted(.dateTime.weekday(.narrow))).font(.caption2).foregroundStyle(.secondary)
              Text("\(Calendar.current.component(.day, from: d))").font(.subheadline.weight(.semibold))
                .foregroundStyle(d.isSameDay(Date()) ? Theme.now : .primary)
            }.frame(maxWidth: .infinity)
          }.buttonStyle(.plain)
        }
        Button { withAnimation { date = date.adding(days: 7) } } label: { Image(systemName: "chevron.right") }.frame(width: 26)
      }
      .padding(.bottom, 6)
      HStack(spacing: 12) {
        Label("Yours", systemImage: "rectangle.fill").foregroundStyle(Theme.work)
        Label("Placed by agents", systemImage: "rectangle.dashed").foregroundStyle(Theme.agent)
        Label("Runs", systemImage: "moon.fill").foregroundStyle(Theme.agent.opacity(0.7))
      }
      .font(.caption2).padding(.bottom, 6)
      Divider()
      ScrollView {
        HStack(alignment: .top, spacing: 0) {
          VStack(spacing: 0) {
            ForEach(from..<to, id: \.self) { h in
              Text(Calendar.current.date(bySettingHour: h, minute: 0, second: 0, of: date)!.formatted(.dateTime.hour()))
                .font(.system(size: 9).monospacedDigit()).foregroundStyle(.secondary)
                .frame(width: 34, height: hourH, alignment: .topTrailing).padding(.trailing, 2)
            }
          }
          ForEach(0..<7, id: \.self) { i in
            let d = start.adding(days: i)
            WeekColumn(day: d, items: items.filter { !$0.allDay && $0.start < d.adding(days: 1) && $0.end > d }, runs: model.runs.map(\.item), hourH: hourH, from: from, to: to)
              .contentShape(Rectangle())
              .onTapGesture { onPick(d) }
          }
        }
        .padding(.trailing, 26)
        weekSummary(items: items).padding()
      }
    }
    .gesture(DragGesture(minimumDistance: 30).onEnded { v in
      guard abs(v.translation.width) > abs(v.translation.height) * 1.5 else { return }
      withAnimation { date = date.adding(days: v.translation.width < 0 ? 7 : -7) }
    })
  }

  func weekSummary(items: [CalItem]) -> some View {
    let booked = items.filter { $0.isAgent && $0.draftPlan == nil }.reduce(0) { $0 + $1.minutes }
    let start = date.startOfWeek
    let overnight = model.runs.filter { r in
      r.item.started_at >= start && r.item.started_at < start.adding(days: 7) && Calendar.current.component(.hour, from: r.item.started_at) >= 17
    }.count
    return Text("This week agents booked **\(Fmt.mins(booked))** of you · \(overnight) overnight run\(overnight == 1 ? "" : "s")")
      .font(.footnote).foregroundStyle(.secondary).frame(maxWidth: .infinity)
  }
}

struct WeekColumn: View {
  var day: Date
  var items: [CalItem]
  var runs: [Run]
  var hourH: CGFloat
  var from: Int
  var to: Int
  var body: some View {
    let h = CGFloat(to - from) * hourH
    ZStack(alignment: .top) {
      VStack(spacing: 0) {
        ForEach(from..<to, id: \.self) { _ in
          Rectangle().fill(Color.clear).frame(height: hourH).overlay(alignment: .top) { Rectangle().fill(Color.secondary.opacity(0.15)).frame(height: 0.5) }
        }
      }
      .background(day.isSameDay(Date()) ? Theme.now.opacity(0.04) : .clear)
      .overlay(alignment: .leading) { Rectangle().fill(Color.secondary.opacity(0.15)).frame(width: 0.5) }
      GeometryReader { g in
        ForEach(overlapColumns(items), id: \.0.id) { it, c, cols in
          let a = max(Double(from * 60), it.start.minutesIntoDayOr24(day)), b = min(Double(to * 60), it.end.minutesIntoDayOr24(day))
          if b > a {
            let w = g.size.width / CGFloat(cols)
            GridBlock(item: it, compact: true)
              .frame(width: max(4, w - 2), height: max(8, CGFloat(b - a) / 60 * hourH - 1))
              .offset(x: CGFloat(c) * w + 1, y: CGFloat(a - Double(from * 60)) / 60 * hourH)
          }
        }
      }
      // Overnight runs started this evening: a moon at the bottom of the column.
      if runs.contains(where: { $0.started_at.isSameDay(day) && Calendar.current.component(.hour, from: $0.started_at) >= 17 }) {
        Image(systemName: "moon.fill").font(.system(size: 10)).foregroundStyle(Theme.agent.opacity(0.8))
          .frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 4)
      }
    }
    .frame(maxWidth: .infinity)
    .frame(height: h)
  }
}

// MARK: Month

struct MonthPage: View {
  @Environment(AppModel.self) private var model
  @Binding var date: Date
  var onPick: (Date) -> Void

  var body: some View {
    let first = date.startOfMonth
    let gridStart = first.startOfWeek
    let items = model.calItems(from: gridStart, to: gridStart.adding(days: 42))
    ScrollView {
      VStack(spacing: 10) {
        HStack {
          Button { withAnimation { date = Calendar.current.date(byAdding: .month, value: -1, to: first)! } } label: { Image(systemName: "chevron.left") }
          Spacer()
          Text(first.formatted(.dateTime.month(.wide).year())).font(.title3.weight(.semibold))
          Spacer()
          Button { withAnimation { date = Calendar.current.date(byAdding: .month, value: 1, to: first)! } } label: { Image(systemName: "chevron.right") }
        }
        .padding(.horizontal)
        HStack(spacing: 0) {
          ForEach(1...7, id: \.self) { w in Text(Fmt.weekdayNames[w].prefix(1)).font(.caption2).foregroundStyle(.secondary).frame(maxWidth: .infinity) }
        }
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 7), spacing: 4) {
          ForEach(0..<42, id: \.self) { i in
            let d = gridStart.adding(days: i)
            let dayItems = items.filter { $0.start < d.adding(days: 1) && $0.end > d }
            Button { onPick(d) } label: {
              MonthCell(day: d, inMonth: Calendar.current.isDate(d, equalTo: first, toGranularity: .month), mine: dayItems.filter { !$0.isAgent }.count, agent: dayItems.filter(\.isAgent).count, booked: dayItems.filter(\.isAgent).reduce(0) { $0 + $1.minutes })
            }.buttonStyle(.plain)
          }
        }
        .padding(.horizontal, 8)
        HStack(spacing: 14) {
          Label("Yours", systemImage: "circle.fill").foregroundStyle(Theme.work)
          Label("Placed by agents", systemImage: "circle").foregroundStyle(Theme.agent)
        }
        .font(.caption).padding(.top, 6)
      }
      .padding(.vertical)
    }
    .gesture(DragGesture(minimumDistance: 30).onEnded { v in
      guard abs(v.translation.width) > abs(v.translation.height) * 1.5 else { return }
      withAnimation { date = Calendar.current.date(byAdding: .month, value: v.translation.width < 0 ? 1 : -1, to: date.startOfMonth)! }
    })
  }
}

struct MonthCell: View {
  var day: Date
  var inMonth: Bool
  var mine: Int
  var agent: Int
  var booked: Int
  var body: some View {
    let today = day.isSameDay(Date())
    VStack(spacing: 4) {
      Text("\(Calendar.current.component(.day, from: day))")
        .font(.callout.weight(today ? .bold : .regular))
        .foregroundStyle(today ? .white : (inMonth ? .primary : .secondary.opacity(0.5)))
        .frame(width: 30, height: 30)
        .background(Circle().fill(today ? Theme.now : .clear))
      HStack(spacing: 2) {
        ForEach(0..<min(mine, 3), id: \.self) { _ in Circle().fill(Theme.work).frame(width: 5, height: 5) }
        ForEach(0..<min(agent, 3), id: \.self) { _ in Circle().strokeBorder(Theme.agent, lineWidth: 1.2).frame(width: 5, height: 5) }
      }
      .frame(height: 6)
      Text(booked > 0 ? Fmt.mins(booked) : " ").font(.system(size: 8)).foregroundStyle(Theme.agent.opacity(0.8))
    }
    .frame(maxWidth: .infinity, minHeight: 58)
    .opacity(inMonth ? 1 : 0.6)
  }
}
