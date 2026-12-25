// "Today vs yesterday" on Now (the iPhone's RhythmCompare.swift): today and yesterday as two 24-hour
// ribbons aligned by clock time (sleep as bars, feeds as ticks, diapers as dots) and how today compares
// with yesterday up to the same time of day. Pure: the view is in log.ts.
import type { Derived, Session } from "@weehours/core";

const KEY = "weehours.web.rhythm";
/** Settings → Now: per browser, on by default like the iPhone's. */
export const rhythmOn = () => localStorage.getItem(KEY) !== "0";
export const setRhythmOn = (on: boolean) => localStorage.setItem(KEY, on ? "1" : "0");

export type MarkKind = "sleep" | "feed" | "diaper" | "cluster";
/** `icon`: the logicons name drawn on the mark (bottle, nursing, solids, diaper; a moon on sleep). */
export interface Mark { kind: MarkKind; from: number; to: number; event?: string; icon?: string }
export interface Totals { sleep: number; feeds: number; ml: number; diapers: number }
export interface Rhythm {
  /** The newer day's start (today, or `back` days ago) and the day before it. */
  day: number;
  prev: number;
  /** Today: compared up to now, with a now line. An earlier day: two whole days. */
  live: boolean;
  today: Mark[];
  yesterday: Mark[];
  /** Where now is on today's ribbon, and the same clock time on yesterday's (0–1). */
  now: number;
  cutoff: number;
  t: Totals;
  y: Totals;
  /** Four or more feeds starting within three hours today: the stretch they cover. */
  cluster: [number, number] | null;
}

const startOfDay = (at: number) => { const d = new Date(at); d.setHours(0, 0, 0, 0); return d.getTime(); };
const addDays = (dayStart: number, n: number) => { const d = new Date(dayStart); d.setDate(d.getDate() + n); return d.getTime(); };
const anchor = (s: Session) => s.start ?? s.end;
const isOpen = (s: Session) => s.start !== undefined && s.end === undefined && !s.abandoned;

/** Position in the day by clock time, so both ribbons line up even across a daylight-saving change. */
export function frac(at: number, dayStart: number): number {
  if (at <= dayStart) return 0;
  if (at >= addDays(dayStart, 1)) return 1;
  const d = new Date(at);
  return (d.getHours() * 60 + d.getMinutes()) / 1440;
}

/** One day's marks on a 24-hour ribbon: sleep bars (an open one up to now), feed ticks, diaper dots. */
export function dayMarks(d: Derived, dayStart: number, now: number): Mark[] {
  const events = d.effective.filter((e) => d.status.get(e.id) === "active");
  const next = addDays(dayStart, 1);
  const out: Mark[] = [];
  for (const s of d.sessions) {
    if (s.kind !== "sleep" || s.start === undefined) continue;
    const end = s.end ?? (isOpen(s) ? now : s.start);
    if (end <= dayStart || s.start >= next) continue;
    out.push({ kind: "sleep", from: frac(Math.max(s.start, dayStart), dayStart), to: frac(Math.min(end, next), dayStart), event: s.startEvent, icon: "moon" });
  }
  for (const s of d.sessions) {
    const a = anchor(s);
    if (s.kind === "sleep" || a === undefined || a < dayStart || a >= next) continue;
    const f = frac(a, dayStart);
    out.push({ kind: "feed", from: f, to: f, event: s.startEvent ?? s.endEvent, icon: s.kind === "breast" ? "heart" : "bottle" });
  }
  for (const e of events) {
    if (e.type !== "diaper" && e.type !== "feed.solids") continue;
    const at = Date.parse(e.occurred_at);
    if (at < dayStart || at >= next) continue;
    const f = frac(at, dayStart);
    out.push({ kind: e.type === "diaper" ? "diaper" : "feed", from: f, to: f, event: e.id, icon: e.type === "diaper" ? "drop" : "spoon" });
  }
  return out;
}

/** The last `count` days, newest first, as rows for the Timeline's Days view (`back` days skipped first). */
export function dayRows(d: Derived, now: number, count: number): { day: number; marks: Mark[] }[] {
  const today = startOfDay(now);
  return Array.from({ length: count }, (_, i) => { const day = addDays(today, -i); return { day, marks: dayMarks(d, day, now) }; });
}

/**
 * `bottleMl` gives the usual bottle size for a child, for bottles logged as a fraction. `back` days ago
 * (swiping the card) compares that whole day with the one before it; 0 is today up to now.
 */
export function rhythm(d: Derived, now: number, bottleMl: (baby?: string) => number, back = 0): Rhythm {
  const live = back <= 0;
  const today = addDays(startOfDay(now), -Math.max(0, back));
  const yesterday = addDays(today, -1);
  const end = live ? now : addDays(today, 1);
  const cutoff = live ? yesterday + (now - today) : today;
  const events = d.effective.filter((e) => d.status.get(e.id) === "active");

  const marks = (dayStart: number) => dayMarks(d, dayStart, now);

  const totals = (from: number, to: number): Totals => {
    let sleep = 0, feeds = 0, ml = 0;
    for (const s of d.sessions) {
      if (s.kind === "sleep") {
        if (s.start === undefined) continue;
        const end = s.end ?? (isOpen(s) ? now : s.start);
        sleep += Math.max(0, Math.min(end, to) - Math.max(s.start, from));
      } else {
        const a = anchor(s);
        if (a === undefined || a < from || a >= to) continue;
        feeds += 1;
        if (s.kind === "bottle") ml += s.consumedMl ?? (s.consumedFraction !== undefined ? s.consumedFraction * bottleMl(s.baby_id) : 0);
      }
    }
    const diapers = events.filter((e) => e.type === "diaper" && Date.parse(e.occurred_at) >= from && Date.parse(e.occurred_at) < to).length;
    return { sleep, feeds, ml: Math.round(ml), diapers };
  };

  const starts = d.sessions.filter((s) => s.kind !== "sleep").map(anchor).filter((a): a is number => a !== undefined && a >= today && a < end).sort((a, b) => a - b);
  let cluster: [number, number] | null = null;
  for (let i = 0; i + 3 < starts.length; i++) {
    let j = i + 3;
    if (starts[j] - starts[i] > 3 * 3_600_000) continue;
    while (j + 1 < starts.length && starts[j + 1] - starts[i] <= 3 * 3_600_000) j++;
    if (!cluster || starts[j] > cluster[1]) cluster = [starts[i], starts[j]];
  }
  const todayMarks = marks(today);
  if (cluster) todayMarks.unshift({ kind: "cluster", from: frac(cluster[0], today), to: frac(cluster[1], today) });

  return {
    day: today, prev: yesterday, live,
    today: todayMarks, yesterday: marks(yesterday), now: live ? frac(now, today) : 1, cutoff: live ? frac(cutoff, yesterday) : 1,
    t: totals(today, end), y: totals(yesterday, cutoff), cluster,
  };
}

/** "same", or "+2" / "−1" ("+40 ml"); sleep within a minute of yesterday is "same". */
export function delta(d: number, fmt: (abs: number) => string = (x) => String(Math.round(x)), threshold = 0.5): string {
  if (Math.abs(d) < threshold) return "same";
  return (d > 0 ? "+" : "−") + fmt(Math.abs(d));
}

