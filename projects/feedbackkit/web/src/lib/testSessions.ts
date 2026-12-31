// Tester sessions, mirroring `test_sessions`, `testers` and `session_improvements`
// (supabase/schemas/feedbackkit) and `SessionEvent` in worker/src/_shared/sessions.ts.

export interface SessionEvent {
  t: number;
  type: string;
  screen?: string;
  x?: number;
  y?: number;
  id?: string;
  role?: string;
  ms?: number;
  dir?: string;
  name?: string;
  text?: string;
}

export interface TestSession {
  id: string;
  mode: "trace" | "video";
  started_at: string;
  duration_ms: number;
  event_count: number;
  environment: { appVersion?: string; appBuild?: string; deviceModel?: string; osVersion?: string };
  summary: {
    taps?: number;
    screens?: { screen: string; visits: number; ms: number; taps: number }[];
    friction?: { kind: string; t: number; screen?: string; detail: string }[];
  };
  note: string | null;
  video_state: "none" | "pending" | "ready" | "expired";
  video_path: string | null;
  reviewed_at: string | null;
  testers: { name: string } | null;
}

export interface Tester {
  id: string;
  name: string;
  created_at: string;
  last_seen_at: string | null;
  revoked_at: string | null;
}

export interface Improvement {
  id: string;
  title: string;
  detail: string;
  category: string;
  impact: "high" | "medium" | "low";
  evidence: { session_id: string; t_ms: number; note: string }[];
  status: "proposed" | "accepted" | "rejected" | "done";
  proposed_by: string | null;
  decision_note: string | null;
  result: string | null;
  created_at: string;
}

export function clock(ms: number): string {
  const seconds = Math.max(0, Math.floor(ms / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

export function describeEvent(e: SessionEvent): string {
  const target = e.id ? ` ${e.id}` : e.role ? ` a ${e.role.replace("_", " ")}` : "";
  switch (e.type) {
    case "tap": return `Tapped${target || " the screen"}`;
    case "long_press": return `Held${target || " the screen"} for ${((e.ms ?? 0) / 1000).toFixed(1)} s`;
    case "scroll": return `Scrolled ${e.dir ?? ""}`.trim();
    case "swipe": return `Swiped ${e.dir ?? ""}`.trim();
    case "screen": return `Opened ${e.screen ?? "a screen"}`;
    case "hang": return `The app froze for ${((e.ms ?? 0) / 1000).toFixed(1)} s`;
    case "mark": return e.text ? `Marked: ${e.text}` : "Marked this moment";
    case "voice": return `“${e.text ?? ""}”`;
    case "keyboard": return e.name === "shown" ? "Keyboard opened" : "Keyboard closed";
    case "app": return "Session started";
    default: return e.name ?? e.type;
  }
}

const IMPACT_ORDER = { high: 0, medium: 1, low: 2 } as const;

/** What needs a decision first, then by impact, newest first. */
export function sortImprovements(items: Improvement[]): Improvement[] {
  const status = { proposed: 0, accepted: 1, done: 2, rejected: 3 } as const;
  return [...items].sort(
    (a, b) =>
      status[a.status] - status[b.status] || IMPACT_ORDER[a.impact] - IMPACT_ORDER[b.impact] || b.created_at.localeCompare(a.created_at),
  );
}

/** The last event at or before `ms`, for following a video. -1 before the first. */
export function eventIndexAt(events: SessionEvent[], ms: number): number {
  let index = -1;
  for (let i = 0; i < events.length && events[i].t <= ms; i++) index = i;
  return index;
}
