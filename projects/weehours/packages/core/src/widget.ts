// The Even Hub Dashboard Widget: the household's state at a glance on the glasses' Dashboard,
// without the plugin open. The Worker's GET /api/glasses/widget answers with these strings and
// apps/glasses/public/widget/ binds each to a text container (the widget can't compute anything).
// Only durations ("2h40m ago"), never clock times: the Worker doesn't know the household's time zone.
// Card (352x288): title, main, note. Expanded (576x288): title, wide, note.
import { derive, duration, status, statusLine, type Session } from "./core.ts";
import type { LogEvent } from "./core.ts";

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
}

const DAY = 86_400_000;
const MAX_BYTES = 500;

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

interface Day {
  feeds: number;
  wet: number;
  dirty: number;
  sleepMs: number;
}

/** The last 24 hours for one child's derived log. */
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

function sleepText(sleepMs: number): string {
  const hours = sleepMs / 3_600_000;
  return hours >= 1 ? `${hours.toFixed(hours < 10 ? 1 : 0).replace(/\.0$/, "")}h sleep` : `${Math.round(sleepMs / 60_000)}m sleep`;
}

/** `8 feeds · 6 wet · 3 dirty` */
const countsText = (d: Day) => `${plural(d.feeds, "feed")} · ${d.wet} wet · ${d.dirty} dirty`;
const dayLine = (d: Day) => `24h: ${countsText(d)} · ${sleepText(d.sleepMs)}`;

/** The headline for a child: sleeping, feeding, or when they last ate (statusLine's first part). */
function nowLine(line: string): string {
  return line.split(" · ")[0] ?? line;
}

/**
 * The widget for a household: `events` are its recent events (at least 24 hours), `children` the
 * born, unarchived children in order, `pending` the voice captures waiting for a phone.
 */
export function widgetView(events: LogEvent[], children: WidgetChild[], now: number, pending = 0): WidgetView {
  if (!children.length) return widgetMessage("Add your baby in\nthe Wee Hours app");
  const household = derive(events);
  const rows = children.map((c) => {
    const d = derive(events, c.id);
    const s = status(d);
    const line = statusLine(s, now);
    const active = d.effective.filter((e) => d.status.get(e.id) === "active");
    return { name: c.name, s, line, day: lastDay(d.sessions, active, now) };
  });
  const title = clip(`WEE HOURS · ${children.map((c) => c.name).join(" & ")}`, 120);
  let main: string, wide: string;
  if (rows.length === 1) {
    const r = rows[0]!;
    const parts = [nowLine(r.line)];
    if (r.s.next_side) parts.push(`${r.s.next_side[0]!.toUpperCase()}${r.s.next_side.slice(1)} side next`);
    parts.push(r.s.last_diaper_at !== undefined ? `Diaper ${ago(now - r.s.last_diaper_at)}${r.s.last_diaper_kind ? ` (${r.s.last_diaper_kind})` : ""}` : "No diapers yet");
    main = [...parts, "", `24h: ${countsText(r.day)}`, sleepText(r.day.sleepMs)].join("\n");
    wide = [parts.join(" · "), "", dayLine(r.day)].join("\n");
  } else {
    main = rows.map((r) => `${r.name}: ${nowLine(r.line)}`).join("\n");
    wide = rows.map((r) => `${r.name}: ${r.line}\n  ${dayLine(r.day)}`).join("\n");
  }
  return { title, main: clip(main), wide: clip(wide), note: clip(noteLine(household, now, pending)) };
}

function noteLine(d: ReturnType<typeof derive>, now: number, pending: number): string {
  const lines: string[] = [];
  const note = d.effective
    .filter((e) => e.type === "note" && e.fields.shift_note === true && d.status.get(e.id) === "active" && now - ms(e.occurred_at) < DAY)
    .sort((a, b) => ms(b.occurred_at) - ms(a.occurred_at))[0];
  const text = note ? String(note.fields.transcript ?? note.provenance.raw_transcript ?? "").trim() : "";
  if (d.duty?.caregiver) lines.push(`${d.duty.caregiver} on duty ${duration(now - d.duty.since)}`);
  if (text) lines.push(`Note (${ago(now - ms(note!.occurred_at))}): ${text}`);
  if (pending > 0) lines.push(`${plural(pending, "voice note")} waiting for a phone`);
  return lines.join("\n");
}
