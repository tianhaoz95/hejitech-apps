// The Even Hub Dashboard Widget: what the Even app shows on the glasses' Dashboard without the plugin
// open. The Worker's GET /api/widget answers with these strings, and apps/glasses/public/widget/
// (manifest.json + layout.json) binds each field to one text container. The widget can't format or
// compute anything itself, so every line arrives finished here. Card (352x288) shows title, lead,
// next and note; Expanded (576x288) shows title, lead, more and note.
import { clock, minutesUntil } from "./time.ts";
import type { Board, BoardTrain, TrainProgress } from "./types.ts";

export interface WidgetView {
  /** "MTN VIEW > SF   7:44 live" */
  title: string;
  /** Two lines: when to go, then the train. */
  lead: string;
  /** Card: the two trains after the lead, one per line. */
  next: string;
  /** Expanded: the four trains after the lead, one per line. */
  more: string;
  /** Up to two lines: the tracked train, the faster-train tip or a service alert. */
  note: string;
}

/** The Even app refuses refreshed text above 512 UTF-8 bytes per container. */
const MAX_BYTES = 500;

export function clip(text: string, maxBytes = MAX_BYTES): string {
  const enc = new TextEncoder();
  if (enc.encode(text).length <= maxBytes) return text;
  let out = text;
  while (out.length && enc.encode(out + "…").length > maxBytes) out = out.slice(0, -1);
  return out.trimEnd() + "…";
}

export function message(title: string, lead: string, note = ""): WidgetView {
  return { title, lead, next: "", more: "", note };
}

function statusWords(t: BoardTrain): string {
  switch (t.status) {
    case "cancelled": return "cancelled";
    case "late": return `+${t.delay_min} late`;
    case "early": return `${Math.abs(t.delay_min ?? 0)} early`;
    case "on_time": return "on time";
    default: return "";
  }
}

function inText(ms: number, now: number): string {
  const m = minutesUntil(ms, now);
  if (m <= 0) return "now";
  if (m < 60) return `${m} min`;
  return `${Math.floor(m / 60)}h ${String(m % 60).padStart(2, "0")}m`;
}

/** `8:12  #156 LOC  on time  in 28 min` */
function row(t: BoardTrain, now: number): string {
  const status = statusWords(t);
  const when = t.status === "cancelled" ? "" : `in ${inText(t.pred_dep, now)}`;
  return [`${clock(t.pred_dep)}  #${t.train} ${t.kind}`, status, when].filter(Boolean).join("  ");
}

/** The lead's first line: when to walk out of the door, or when the train goes. */
function goLine(t: BoardTrain, walk: number | null | undefined, now: number): string {
  if (t.status === "cancelled") return `#${t.train} is cancelled`;
  if (walk != null && t.leave_by != null) {
    if (t.catch === "run") return `RUN: train in ${inText(t.pred_dep, now)}`;
    const m = minutesUntil(t.leave_by, now);
    return m <= 0 ? "LEAVE NOW" : `Leave in ${inText(t.leave_by, now)}`;
  }
  return `Departs in ${inText(t.pred_dep, now)}`;
}

/**
 * The widget for a rider's commute board at `now`. `tracked` is the train they follow, if any. With
 * no board (no commute saved yet) it says where to set one.
 */
export function widgetView(board: Board | null, now: number, tracked: TrainProgress | null = null): WidgetView {
  if (!board) return message("HEADWAY", "Save your commute\nin the Headway app", "Your next train shows here.");
  const live = board.live ? "live" : "timetable";
  const title = `${board.from.short} > ${board.to.short}   ${clock(now)} ${live}`;
  const upcoming = board.trains.filter((t) => t.pred_dep >= now - 30_000 && t.catch !== "missed" && !t.past_due);
  const first = upcoming.find((t) => t.status !== "cancelled") ?? upcoming[0];
  if (!first) return { title, lead: "No more trains today", next: "", more: "", note: alertNote(board) };
  const rest = upcoming.filter((t) => t !== first);
  const status = statusWords(first);
  const lead = `${goLine(first, board.walk_minutes, now)}\n${clock(first.pred_dep)} #${first.train} ${first.kind} > ${clock(first.pred_arr)}${status ? `  ${status}` : ""}`;
  const note = trackedNote(tracked, now) || tipNote(board) || alertNote(board);
  return {
    title: clip(title),
    lead: clip(lead),
    next: clip(rest.slice(0, 2).map((t) => row(t, now)).join("\n")),
    more: clip(rest.slice(0, 4).map((t) => row(t, now)).join("\n")),
    note: clip(note),
  };
}

function trackedNote(p: TrainProgress | null, now: number): string {
  if (!p || p.arrived) return "";
  if (p.cancelled) return `Tracking #${p.train}: cancelled`;
  const stops = p.stops_left === 1 ? "1 stop" : `${p.stops_left} stops`;
  return `Tracking #${p.train}: ${stops} to ${p.to.short}, arrives ${clock(p.pred_arr)} (${inText(p.pred_arr, now)})`;
}

function tipNote(b: Board): string {
  const t = b.tip;
  return t ? `Tip: wait for #${t.wait_for} ${t.wait_for_kind}, arrives ${clock(t.wait_for_arr)}, ${t.saves_min} min sooner` : "";
}

function alertNote(b: Board): string {
  const a = b.alerts[0];
  if (!a) return "";
  return b.alerts.length > 1 ? `${a.header} (+${b.alerts.length - 1} more)` : a.header;
}
