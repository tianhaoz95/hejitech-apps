// Time helpers. Instants are epoch milliseconds (stored) or ISO strings (on the wire); days and
// clock times are always in the user's IANA time zone. No dependencies, so this runs on Node,
// Cloudflare Workers and Deno alike.

const MIN = 60_000;
export const DAY_MS = 86_400_000;

const fmtCache = new Map<string, Intl.DateTimeFormat>();
function fmt(tz: string): Intl.DateTimeFormat {
  let f = fmtCache.get(tz);
  if (!f) {
    f = new Intl.DateTimeFormat("en-US", {
      timeZone: tz, hourCycle: "h23", year: "numeric", month: "2-digit", day: "2-digit",
      hour: "2-digit", minute: "2-digit", second: "2-digit", weekday: "short",
    });
    fmtCache.set(tz, f);
  }
  return f;
}

export function isValidTimeZone(tz: string): boolean {
  try { fmt(tz); return true; } catch { return false; }
}

const WD: Record<string, number> = { Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6, Sun: 7 };

/** The wall-clock parts of an instant in a time zone. */
export function localParts(ms: number, tz: string) {
  const p: Record<string, string> = {};
  for (const x of fmt(tz).formatToParts(new Date(ms))) p[x.type] = x.value;
  const y = +p.year!, mo = +p.month!, d = +p.day!, h = +p.hour!, mi = +p.minute!, s = +p.second!;
  return {
    date: `${p.year}-${p.month}-${p.day}`,
    minutes: h * 60 + mi,
    dow: WD[p.weekday!] ?? 1, // 1 = Monday … 7 = Sunday
    offsetMin: Math.round((Date.UTC(y, mo - 1, d, h, mi, s) - Math.floor(ms / 1000) * 1000) / MIN),
  };
}

/** The instant of a wall-clock time ("09:30" or minutes since midnight) on a local date. */
export function zoned(date: string, time: string | number, tz: string): number {
  const [y, mo, d] = date.split("-").map(Number) as [number, number, number];
  const min = typeof time === "number" ? time : hhmm(time);
  const guess = Date.UTC(y, mo - 1, d) + min * MIN;
  let t = guess - localParts(guess, tz).offsetMin * MIN;
  const off2 = localParts(t, tz).offsetMin;
  t = guess - off2 * MIN;
  return t;
}

export function hhmm(s: string): number {
  const m = /^(\d{1,2}):(\d{2})$/.exec(s);
  if (!m) throw new Error(`not a HH:MM time: ${s}`);
  const v = +m[1]! * 60 + +m[2]!;
  if (+m[1]! > 24 || +m[2]! > 59 || v > 1440) throw new Error(`not a HH:MM time: ${s}`);
  return v;
}

export function fmtHHMM(min: number): string {
  return `${String(Math.floor(min / 60)).padStart(2, "0")}:${String(min % 60).padStart(2, "0")}`;
}

export function addDays(date: string, n: number): string {
  const [y, mo, d] = date.split("-").map(Number) as [number, number, number];
  return new Date(Date.UTC(y, mo - 1, d + n)).toISOString().slice(0, 10);
}

/** ISO weekday (1 = Monday) of a local date. */
export function dowOf(date: string): number {
  const [y, mo, d] = date.split("-").map(Number) as [number, number, number];
  const w = new Date(Date.UTC(y, mo - 1, d)).getUTCDay();
  return w === 0 ? 7 : w;
}

export function isDate(s: unknown): s is string {
  return typeof s === "string" && /^\d{4}-\d{2}-\d{2}$/.test(s) && !Number.isNaN(Date.parse(s + "T00:00:00Z"));
}

/** Local dates from the day containing `from` up to the day containing `to - 1ms`. */
export function datesIn(from: number, to: number, tz: string): string[] {
  const out: string[] = [];
  let d = localParts(from, tz).date;
  const last = localParts(Math.max(from, to - 1), tz).date;
  while (d <= last && out.length < 400) { out.push(d); d = addDays(d, 1); }
  return out;
}

export const iso = (ms: number) => new Date(ms).toISOString();
export const minutes = (a: number, b: number) => Math.round((b - a) / MIN);
export { MIN };

/** Subtract busy intervals from [start, end); returns the free gaps, sorted. */
export function subtract(start: number, end: number, busy: Array<[number, number]>): Array<[number, number]> {
  const out: Array<[number, number]> = [];
  let cur = start;
  for (const [a, b] of [...busy].sort((x, y) => x[0] - y[0])) {
    if (b <= cur) continue;
    if (a >= end) break;
    if (a > cur) out.push([cur, Math.min(a, end)]);
    cur = Math.max(cur, b);
    if (cur >= end) break;
  }
  if (cur < end) out.push([cur, end]);
  return out;
}

export const overlaps = (a0: number, a1: number, b0: number, b1: number) => a0 < b1 && b0 < a1;
