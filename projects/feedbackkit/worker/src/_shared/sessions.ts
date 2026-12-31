// Tester sessions: cleaning up an uploaded event trace, and working out where the tester struggled.
// Pure, so it's unit-tested without a database (sessions.test.ts).

export interface SessionEvent {
  /** Milliseconds since the session started. */
  t: number;
  type: string;
  screen?: string;
  /** Position in the window, 0…1. */
  x?: number;
  y?: number;
  /** The control's developer-set identifier. Never its visible text. */
  id?: string;
  role?: string;
  /** Duration (long press, scroll, hang), in ms. */
  ms?: number;
  /** "up", "down", "left" or "right". */
  dir?: string;
  name?: string;
  /** Only on `mark` (the tester typed it) and `voice` (they said it, recording with voice on). */
  text?: string;
}

export const MAX_EVENTS = 5000;
const TYPES = new Set(["tap", "long_press", "scroll", "swipe", "screen", "app", "hang", "event", "mark", "voice", "keyboard"]);
const DIRECTIONS = new Set(["up", "down", "left", "right"]);

function label(value: unknown, max = 80): string | undefined {
  return typeof value === "string" && value.trim() ? value.trim().slice(0, max) : undefined;
}

function number(value: unknown, min: number, max: number): number | undefined {
  return typeof value === "number" && Number.isFinite(value) ? Math.min(max, Math.max(min, value)) : undefined;
}

/** Keeps only known fields, so an app can't (by accident) send on-screen text along with a tap. */
export function sanitizeEvents(raw: unknown): SessionEvent[] {
  if (!Array.isArray(raw)) return [];
  const out: SessionEvent[] = [];
  for (const entry of raw.slice(0, MAX_EVENTS)) {
    if (!entry || typeof entry !== "object") continue;
    const e = entry as Record<string, unknown>;
    const t = number(e.t, 0, 86_400_000);
    if (t === undefined || typeof e.type !== "string" || !TYPES.has(e.type)) continue;
    const event: SessionEvent = { t: Math.round(t), type: e.type };
    const x = number(e.x, 0, 1);
    const y = number(e.y, 0, 1);
    if (x !== undefined && y !== undefined) {
      event.x = Math.round(x * 1000) / 1000;
      event.y = Math.round(y * 1000) / 1000;
    }
    const ms = number(e.ms, 0, 86_400_000);
    if (ms !== undefined) event.ms = Math.round(ms);
    const screen = label(e.screen);
    if (screen) event.screen = screen;
    const id = label(e.id);
    if (id) event.id = id;
    const role = label(e.role, 24);
    if (role) event.role = role;
    const name = label(e.name);
    if (name) event.name = name;
    if (typeof e.dir === "string" && DIRECTIONS.has(e.dir)) event.dir = e.dir;
    if (e.type === "mark" || e.type === "voice") {
      const text = label(e.text, 1000);
      if (text) event.text = text;
    }
    out.push(event);
  }
  return out.sort((a, b) => a.t - b.t);
}

export interface Friction {
  kind: "repeated_taps" | "quick_return" | "hang" | "mark";
  t: number;
  screen?: string;
  detail: string;
}

export interface SessionSummary {
  taps: number;
  screens: { screen: string; visits: number; ms: number; taps: number }[];
  targets: { id: string; screen?: string; taps: number }[];
  friction: Friction[];
}

const REPEAT_GAP_MS = 900;
const REPEAT_DISTANCE = 0.06;
const QUICK_RETURN_MS = 4000;

/** Facts and hints for a reviewer. A hint is where to look, not proof of a problem. */
export function summarize(events: SessionEvent[], durationMs: number): SessionSummary {
  const friction: Friction[] = [];
  const taps = events.filter((e) => e.type === "tap");

  // Three or more quick taps on the same spot.
  let run: SessionEvent[] = [];
  const flush = () => {
    if (run.length >= 3) {
      const first = run[0];
      friction.push({
        kind: "repeated_taps",
        t: first.t,
        ...(first.screen ? { screen: first.screen } : {}),
        detail: `${run.length} quick taps on ${first.id ?? "the same spot"}`,
      });
    }
    run = [];
  };
  for (const tap of taps) {
    const last = run[run.length - 1];
    const near =
      last !== undefined &&
      tap.t - last.t <= REPEAT_GAP_MS &&
      tap.screen === last.screen &&
      tap.x !== undefined && last.x !== undefined &&
      Math.hypot(tap.x - last.x, (tap.y ?? 0) - (last.y ?? 0)) <= REPEAT_DISTANCE;
    if (!near) flush();
    run.push(tap);
  }
  flush();

  // Time per screen, and screens left again almost at once for the one before.
  const visits = events.filter((e) => e.type === "screen" && e.screen);
  const screens = new Map<string, { screen: string; visits: number; ms: number; taps: number }>();
  const entry = (screen: string) => {
    let value = screens.get(screen);
    if (!value) screens.set(screen, (value = { screen, visits: 0, ms: 0, taps: 0 }));
    return value;
  };
  visits.forEach((visit, i) => {
    const next = visits[i + 1];
    const ms = Math.max(0, (next?.t ?? durationMs) - visit.t);
    const stats = entry(visit.screen!);
    stats.visits += 1;
    stats.ms += ms;
    const previous = visits[i - 1];
    if (previous && next && previous.screen === next.screen && previous.screen !== visit.screen && ms < QUICK_RETURN_MS) {
      friction.push({
        kind: "quick_return",
        t: visit.t,
        screen: visit.screen,
        detail: `Opened ${visit.screen} from ${previous.screen} and went back after ${(ms / 1000).toFixed(1)} s`,
      });
    }
  });
  const targets = new Map<string, { id: string; screen?: string; taps: number }>();
  for (const tap of taps) {
    if (tap.screen) entry(tap.screen).taps += 1;
    if (!tap.id) continue;
    const key = `${tap.screen ?? ""}\n${tap.id}`;
    const target = targets.get(key) ?? { id: tap.id, ...(tap.screen ? { screen: tap.screen } : {}), taps: 0 };
    target.taps += 1;
    targets.set(key, target);
  }

  for (const e of events) {
    if (e.type === "hang") {
      friction.push({ kind: "hang", t: e.t, ...(e.screen ? { screen: e.screen } : {}), detail: `The app froze for ${e.ms ?? 0} ms` });
    } else if (e.type === "mark") {
      friction.push({ kind: "mark", t: e.t, ...(e.screen ? { screen: e.screen } : {}), detail: e.text ? `Tester's note: ${e.text}` : "The tester marked this moment" });
    }
  }

  return {
    taps: taps.length,
    screens: [...screens.values()].sort((a, b) => b.ms - a.ms),
    targets: [...targets.values()].sort((a, b) => b.taps - a.taps).slice(0, 30),
    friction: friction.sort((a, b) => a.t - b.t).slice(0, 200),
  };
}

/** Invite codes are typed by hand: ignore case, spaces and dashes. */
export function normalizeCode(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const code = raw.toUpperCase().replace(/[^A-Z0-9]/g, "");
  return code.length === 12 ? code : null;
}

export async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
