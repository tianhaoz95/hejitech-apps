// The Even Hub Dashboard Widget: the household's state at a glance on the glasses' Dashboard,
// without the plugin open. The Worker's GET /api/glasses/widget answers with these strings and
// apps/glasses/public/widget/ binds each to a text container (the widget can't compute anything).
// Only durations ("2h40m ago"), never clock times: the Worker doesn't know the household's time zone.
// Card (352x288): title, main, note. Expanded (576x288): title, wide, note.
import { derive, duration, registry, status, typeSpec, type LogEvent, type Session, type Status } from "./core.ts";

export interface WidgetView {
  /** "WEE HOURS · Mia" */
  title: string;
  /** Card: what's happening now and the last 24 hours, a few short lines. */
  main: string;
  /** Expanded: the same with more room (every child, totals on one line each). */
  wide: string;
  /** Who's on duty, the latest shift note, captures waiting for a phone. */
  note: string;
}

export interface WidgetChild {
  id: string;
  name: string;
  /** Before birth: show movements and kick counts instead of feeds and diapers. */
  expected?: boolean;
  /** Default bottle size in ml, used when a bottle entry recorded consumed_fraction. */
  bottle_ml?: number;
}

export interface WidgetReminders {
  feed_every_minutes?: number | null;
  diaper_every_minutes?: number | null;
  overdue_margin_minutes?: number;
  adaptive?: boolean;
}

export interface WidgetOptions {
  /** Household reminder settings (`households.settings.reminders`). */
  reminders?: WidgetReminders | null;
  /** The glasses wearer's user ID (suppresses due nudges when someone else is on duty). */
  me?: string | null;
  /** Caregiver user ID → display name (`members`). */
  caregivers?: Record<string, string>;
}

const DAY = 86_400_000;
const WAKE_WINDOW_MAX = 12 * 3_600_000;
const STALE_NUDGE = 6 * 3_600_000;
const MAX_BYTES = 500;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function clip(text: string, maxBytes = MAX_BYTES): string {
  const enc = new TextEncoder();
  if (enc.encode(text).length <= maxBytes) return text;
  let out = text;
  while (out.length && enc.encode(out + "…").length > maxBytes) out = out.slice(0, -1);
  return out.trimEnd() + "…";
}

export function widgetMessage(main: string, note = ""): WidgetView {
  return { title: "WEE HOURS", main, wide: main, note };
}

const ms = (iso: string) => Date.parse(iso);
const ago = (d: number) => (d < 60_000 ? "just now" : `${duration(d)} ago`);
const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
const cap = (s: string) => (s ? `${s[0]!.toUpperCase()}${s.slice(1)}` : s);
const anchor = (s: Session) => s.start ?? s.end ?? 0;
const isOpen = (s: Session) => s.start !== undefined && s.end === undefined && !s.abandoned;

interface Day {
  feeds: number;
  wet: number;
  dirty: number;
  sleepMs: number;
}

interface ExpectedDay {
  movements: number;
  kickCounts: number;
}

/** The last 24 hours for one born child's derived log. */
function lastDay(sessions: Session[], events: LogEvent[], now: number): Day {
  const from = now - DAY;
  const inDay = (t: number | undefined) => t !== undefined && t >= from && t <= now;
  const feeds = sessions.filter((s) => s.kind !== "sleep" && !s.abandoned && inDay(s.start ?? s.end)).length
    + events.filter((e) => e.type === "feed.solids" && inDay(ms(e.occurred_at))).length;
  let wet = 0, dirty = 0;
  for (const e of events) {
    if (e.type !== "diaper" || !inDay(ms(e.occurred_at))) continue;
    const kind = e.fields.kind;
    if (kind === "wet" || kind === "both") wet++;
    if (kind === "dirty" || kind === "both") dirty++;
  }
  let sleepMs = 0;
  for (const s of sessions) {
    if (s.kind !== "sleep" || s.start === undefined || s.abandoned) continue;
    const end = s.end ?? now;
    sleepMs += Math.max(0, Math.min(end, now) - Math.max(s.start, from));
  }
  return { feeds, wet, dirty, sleepMs };
}

/** The last 24 hours for one expected child's movements and kick counts. */
function lastExpectedDay(events: LogEvent[], now: number): ExpectedDay {
  const from = now - DAY;
  let movements = 0, kickCounts = 0;
  for (const e of events) {
    const at = ms(e.occurred_at);
    if (at < from || at > now) continue;
    if (e.type === "movement") movements++;
    else if (e.type === "kick_count") kickCounts++;
  }
  return { movements, kickCounts };
}

function sleepText(sleepMs: number): string {
  const hours = sleepMs / 3_600_000;
  return hours >= 1 ? `${hours.toFixed(hours < 10 ? 1 : 0).replace(/\.0$/, "")}h sleep` : `${Math.round(sleepMs / 60_000)}m sleep`;
}

/** `8 feeds · 6 wet · 3 dirty` */
const countsText = (d: Day) => `${plural(d.feeds, "feed")} · ${d.wet} wet · ${d.dirty} dirty`;
const dayLine = (d: Day) => `24h: ${countsText(d)} · ${sleepText(d.sleepMs)}`;

function expectedDayLine(d: ExpectedDay): string {
  const parts = [plural(d.movements, "movement")];
  if (d.kickCounts > 0) parts.push(plural(d.kickCounts, "kick count"));
  return `24h: ${parts.join(" · ")}`;
}

/** Median gap between feed starts over the last 3 days, rounded to 15 min (matches ReminderPlanner). */
function suggestedFeedInterval(sessions: Session[], now: number): number | null {
  const recent = sessions
    .filter((s) => (s.kind === "bottle" || s.kind === "breast") && !s.abandoned && s.start !== undefined && now - s.start <= 3 * DAY)
    .map((s) => s.start!)
    .sort((a, b) => a - b);
  if (recent.length < 4) return null;
  const gaps = recent.slice(1).map((t, i) => (t - recent[i]!) / 60_000).filter((g) => g > 20).sort((a, b) => a - b);
  if (!gaps.length) return null;
  return Math.round(gaps[Math.floor(gaps.length / 2)]! / 15) * 15;
}

function lastBottleMl(sessions: Session[], lastFeedAt: number | undefined, bottleMl: number): number | null {
  if (lastFeedAt === undefined) return null;
  const feeds = sessions.filter((s) => s.kind !== "sleep" && !s.abandoned);
  const last = feeds.reduce<Session | undefined>((m, s) => (!m || anchor(s) > anchor(m) ? s : m), undefined);
  if (!last || last.kind !== "bottle" || anchor(last) !== lastFeedAt) return null;
  if (last.consumedMl !== undefined && Number.isFinite(last.consumedMl) && last.consumedMl > 0) return Math.round(last.consumedMl);
  if (last.consumedFraction !== undefined && Number.isFinite(last.consumedFraction) && last.consumedFraction > 0 && bottleMl > 0) {
    return Math.round(last.consumedFraction * bottleMl);
  }
  return null;
}

interface OngoingTimed {
  type: string;
  label: string;
  since: number;
  remindAfterMinutes?: number;
}

function ongoingTimed(active: LogEvent[]): OngoingTimed[] {
  const byType = new Map<string, LogEvent>();
  for (const e of active) {
    if (e.fields.ongoing === true) byType.set(e.type, e);
  }
  return [...byType.values()]
    .map((e) => {
      const spec = typeSpec(e.type) as { label?: string; remindAfterMinutes?: number } | undefined;
      return {
        type: e.type,
        label: spec?.label ?? e.type,
        since: ms(e.occurred_at),
        remindAfterMinutes: spec?.remindAfterMinutes,
      };
    })
    .sort((a, b) => b.since - a.since);
}

/**
 * Quiet inline nudge when a feed/diaper reminder is due or an open feed/timed activity ran past
 * its norm. Never flags sleep (overnight sleep easily exceeds nap norms and the Worker has no time
 * zone), and stays quiet when another caregiver is on duty.
 */
function dueNudge(
  s: Status,
  openFeed: Session | undefined,
  timed: OngoingTimed[],
  sessions: Session[],
  reminders: WidgetReminders | null | undefined,
  otherOnDuty: boolean,
  now: number,
): string | null {
  if (otherOnDuty) return null;
  const limits = (registry as unknown as { sessionReminders?: Record<string, number> }).sessionReminders ?? {};

  if (openFeed?.start !== undefined) {
    const limit = limits[openFeed.kind];
    if (limit) {
      const due = openFeed.start + limit * 60_000;
      if (now >= due && due > now - STALE_NUDGE) {
        const label = openFeed.kind === "breast" ? "Still nursing?" : "Still feeding?";
        return `${label} ${duration(now - openFeed.start)}`;
      }
    }
  }

  for (const t of timed) {
    if (!t.remindAfterMinutes) continue;
    const due = t.since + t.remindAfterMinutes * 60_000;
    if (now >= due && due > now - STALE_NUDGE) {
      return `${t.label} still going? ${duration(now - t.since)}`;
    }
  }

  if (!reminders) return null;
  const overdueMargin = reminders.overdue_margin_minutes ?? 20;
  const feedEvery = (reminders.adaptive ? suggestedFeedInterval(sessions, now) : null) ?? reminders.feed_every_minutes ?? null;
  if (feedEvery && openFeed === undefined && s.last_feed_at !== undefined) {
    const due = s.last_feed_at + feedEvery * 60_000;
    const late = due + overdueMargin * 60_000;
    if (now >= late) return `Feed overdue (${duration(now - due)})`;
    if (now >= due) return "Feed due";
  }

  if (reminders.diaper_every_minutes && s.last_diaper_at !== undefined) {
    const due = s.last_diaper_at + reminders.diaper_every_minutes * 60_000;
    const late = due + overdueMargin * 60_000;
    if (now >= late) return `Diaper overdue (${duration(now - due)})`;
    if (now >= due) return "Diaper due";
  }

  return null;
}

interface ChildRow {
  name: string;
  expected: boolean;
  headline: string;
  headlineWide: string;
  context: string | null;
  diaper: string | null;
  diaperShort: string | null;
  nextSideShort: string | null;
  nudge: string | null;
  day: Day | null;
  expectedDay: ExpectedDay | null;
}

function buildRow(
  c: WidgetChild,
  events: LogEvent[],
  reminders: WidgetReminders | null | undefined,
  otherOnDuty: boolean,
  now: number,
): ChildRow {
  const d = derive(events, c.id);
  const s = status(d);
  const active = d.effective.filter((e) => d.status.get(e.id) === "active");

  if (c.expected) {
    const moved = s.last_movement_at !== undefined ? `Moved ${ago(now - s.last_movement_at)}` : "No movements yet";
    const kick = s.last_kick_count !== undefined
      ? (s.last_kick_minutes !== undefined ? `Last count: ${s.last_kick_count} in ${s.last_kick_minutes}m` : `Last count: ${s.last_kick_count}`)
      : null;
    return {
      name: c.name,
      expected: true,
      headline: moved,
      headlineWide: kick ? `${moved} · ${kick}` : moved,
      context: kick,
      diaper: null,
      diaperShort: null,
      nextSideShort: null,
      nudge: null,
      day: null,
      expectedDay: lastExpectedDay(active, now),
    };
  }

  const openFeed = [...d.sessions].reverse().find((x) => isOpen(x) && x.kind !== "sleep");
  const timed = ongoingTimed(active);
  const ml = openFeed ? null : lastBottleMl(d.sessions, s.last_feed_at, c.bottle_ml ?? 120);

  let feedText: string;
  let feedShort: string;
  if (openFeed?.start !== undefined) {
    const dur = duration(now - openFeed.start);
    if (openFeed.kind === "breast") {
      const side = openFeed.sides.at(-1);
      feedText = `Nursing ${dur}${side ? ` (${side})` : ""}`;
      feedShort = feedText;
    } else {
      feedText = `Bottle ${dur}`;
      feedShort = feedText;
    }
  } else if (s.last_feed_at !== undefined) {
    feedShort = `Fed ${ago(now - s.last_feed_at)}`;
    feedText = ml ? `${feedShort} (${ml} ml)` : feedShort;
  } else {
    feedText = "No feeds yet";
    feedShort = "No feeds yet";
  }

  let headline: string;
  let headlineWide: string;
  if (s.sleeping_since !== undefined) {
    const sleep = `Sleeping ${duration(now - s.sleeping_since)}`;
    const hasFeed = openFeed !== undefined || s.last_feed_at !== undefined;
    headline = hasFeed ? `${sleep} · ${feedShort}` : sleep;
    headlineWide = hasFeed ? `${sleep} · ${feedText}` : sleep;
  } else {
    headline = feedText;
    headlineWide = feedText;
  }

  const awakeMs = s.sleeping_since === undefined && s.last_wake_at !== undefined ? now - s.last_wake_at : undefined;
  const awakeText = awakeMs !== undefined && awakeMs >= 0 && awakeMs < WAKE_WINDOW_MAX ? `Awake ${duration(awakeMs)}` : null;
  const activeTimed = timed[0] ? `${timed[0].label} ${duration(now - timed[0].since)}` : null;
  const showNextSide = Boolean(s.next_side) && openFeed?.kind !== "breast";
  const nextSideText = showNextSide ? `${cap(s.next_side!)} side next` : null;
  const nextSideShort = showNextSide ? `${cap(s.next_side!)} next` : null;

  const ctxParts = [activeTimed, awakeText, nextSideText].filter((x): x is string => Boolean(x));
  // On the 352px card keep context to 2 items so it stays one clean line.
  const context = ctxParts.length ? ctxParts.slice(0, 2).join(" · ") : null;

  const diaper = s.last_diaper_at !== undefined
    ? `Diaper ${ago(now - s.last_diaper_at)}${s.last_diaper_kind ? ` (${s.last_diaper_kind})` : ""}`
    : "No diapers yet";
  const diaperShort = s.last_diaper_at !== undefined
    ? `Diaper ${duration(now - s.last_diaper_at)}${s.last_diaper_kind ? ` (${s.last_diaper_kind})` : ""}`
    : null;

  const nudge = dueNudge(s, openFeed, timed, d.sessions, reminders, otherOnDuty, now);

  return {
    name: c.name,
    expected: false,
    headline,
    headlineWide: [headlineWide, ...ctxParts].join(" · "),
    context,
    diaper,
    diaperShort,
    nextSideShort,
    nudge,
    day: lastDay(d.sessions, active, now),
    expectedDay: null,
  };
}

/**
 * The widget for a household: `events` are its recent events (up to 3 days for adaptive reminders),
 * `children` the active children in order, `pending` the voice captures waiting for a phone.
 */
export function widgetView(
  events: LogEvent[],
  children: WidgetChild[],
  now: number,
  pending = 0,
  opts: WidgetOptions = {},
): WidgetView {
  if (!children.length) return widgetMessage("Add your baby in\nthe Wee Hours app");
  const household = derive(events);
  const otherOnDuty = Boolean(household.duty?.caregiver && opts.me && household.duty.caregiver !== opts.me);
  const rows = children.map((c) => buildRow(c, events, opts.reminders, otherOnDuty, now));
  const title = clip(`WEE HOURS · ${children.map((c) => c.name).join(" & ")}`, 120);

  let main: string, wide: string;
  if (rows.length === 1) {
    const r = rows[0]!;
    if (r.expected) {
      const cardTop = [r.headline, ...(r.context ? [r.context] : [])];
      const day = expectedDayLine(r.expectedDay!);
      main = [...cardTop, "", day].join("\n");
      wide = [r.headlineWide, "", day].join("\n");
    } else {
      const cardTop = [r.headline, ...(r.context ? [r.context] : []), r.diaper!];
      if (r.nudge) cardTop.push(r.nudge);
      const dayLines = [`24h: ${countsText(r.day!)}`, sleepText(r.day!.sleepMs)];
      // Keep the card <= 6 lines so it always fits inside the 168px main container.
      main = (cardTop.length <= 3 ? [...cardTop, "", ...dayLines] : [...cardTop, ...dayLines]).join("\n");
      const wideLine2 = [r.diaper!, ...(r.nudge ? [r.nudge] : [])].join(" · ");
      wide = [r.headlineWide, wideLine2, "", dayLine(r.day!)].join("\n");
    }
  } else if (rows.length === 2) {
    main = rows.map((r) => {
      if (r.expected) {
        const sub = r.context ?? expectedDayLine(r.expectedDay!);
        return `${r.name}: ${r.headline}\n  ${sub}`;
      }
      const subParts = [r.nudge, r.nextSideShort, r.diaperShort].filter((x): x is string => Boolean(x)).slice(0, 2);
      return subParts.length ? `${r.name}: ${r.headline}\n  ${subParts.join(" · ")}` : `${r.name}: ${r.headline}`;
    }).join("\n\n");
    wide = rows.map((r) => {
      if (r.expected) return `${r.name}: ${r.headlineWide}\n  ${expectedDayLine(r.expectedDay!)}`;
      const extra = [r.nudge, r.diaperShort].filter((x): x is string => Boolean(x)).join(" · ");
      const top = extra ? `${r.name}: ${r.headlineWide} · ${extra}` : `${r.name}: ${r.headlineWide}`;
      return `${top}\n  ${dayLine(r.day!)}`;
    }).join("\n");
  } else {
    main = rows.map((r) => `${r.name}: ${r.headline}`).join("\n");
    wide = rows.map((r) => {
      const day = r.expected ? expectedDayLine(r.expectedDay!) : dayLine(r.day!);
      return `${r.name}: ${r.headlineWide}\n  ${day}`;
    }).join("\n");
  }
  return { title, main: clip(main), wide: clip(wide), note: clip(noteLine(household, now, pending, opts.caregivers)) };
}

function caregiverName(id: string, caregivers?: Record<string, string>): string {
  const mapped = caregivers?.[id]?.trim();
  if (mapped) return mapped;
  return UUID.test(id) ? "Someone" : id;
}

function noteLine(d: ReturnType<typeof derive>, now: number, pending: number, caregivers?: Record<string, string>): string {
  const lines: string[] = [];
  const note = d.effective
    .filter((e) => e.type === "note" && e.fields.shift_note === true && d.status.get(e.id) === "active" && now - ms(e.occurred_at) < DAY)
    .sort((a, b) => ms(b.occurred_at) - ms(a.occurred_at))[0];
  const text = note ? String(note.fields.transcript ?? note.provenance.raw_transcript ?? "").trim() : "";
  if (d.duty?.caregiver) lines.push(`${caregiverName(d.duty.caregiver, caregivers)} on duty ${duration(now - d.duty.since)}`);
  if (text) lines.push(`Note (${ago(now - ms(note!.occurred_at))}): ${text}`);
  if (pending > 0) lines.push(`${plural(pending, "voice note")} waiting for a phone`);
  return lines.join("\n");
}
