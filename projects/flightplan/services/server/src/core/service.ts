// Flightplan's rules, shared by the MCP server (agents) and the app API (the owner's phones).
// Runtime-agnostic: it only needs a Store, Web Crypto and Intl.
import type { Store } from "./store.ts";
import type {
  Agent, Block, BlockKind, Ctx, DisplayPolicy, Entry, Estimate, Landing, Lane, Option, Pairing, Plan,
  ProposedBlock, Routine, RoutineWindow, Run, Settings, Task, TaskKind, Token, User,
} from "./types.ts";
import {
  DAY_MS, MIN, addDays, datesIn, dowOf, fmtHHMM, hhmm, isDate, isValidTimeZone, iso, localParts, minutes, overlaps, subtract, zoned,
} from "./time.ts";

export class ApiError extends Error {
  status: number;
  code: string;
  constructor(code: string, message: string, status = 400) { super(message); this.code = code; this.status = status; }
}

export interface ServiceOptions {
  now?: () => number;
  spaceName?: string;
  displayPolicy?: DisplayPolicy;
  version?: string;
  /** The URL phones and agents reach this server at (for setup snippets); default: the request's origin. */
  publicUrl?: string;
}

const TASK_KINDS: TaskKind[] = ["focus", "supervise", "delegate"];
const BLOCK_KINDS: BlockKind[] = ["focus", "review", "launch"];
const LANES: Lane[] = ["local", "ci", "cloud", "cluster"];
const WINDOW_KINDS = ["focus", "review", "launch", "life", "no_agents"] as const;
const LATEST_LAUNCH = "23:00";
const CLAIM_MIN = 30;

// ── input validation ────────────────────────────────────────────────────────────────────────────
type Obj = Record<string, unknown>;
const bad = (m: string) => new ApiError("invalid_input", m);
function obj(x: unknown, name = "input"): Obj {
  if (x == null) return {};
  if (typeof x !== "object" || Array.isArray(x)) throw bad(`${name} must be an object`);
  return x as Obj;
}
function str(o: Obj, k: string, opt: { req?: boolean; max?: number } = {}): string | undefined {
  const v = o[k];
  if (v == null || v === "") { if (opt.req) throw bad(`${k} is required`); return undefined; }
  if (typeof v !== "string") throw bad(`${k} must be a string`);
  const t = v.trim();
  if (opt.max && t.length > opt.max) throw bad(`${k} is longer than ${opt.max} characters`);
  return t;
}
function num(o: Obj, k: string, opt: { req?: boolean; min?: number; max?: number; int?: boolean } = {}): number | undefined {
  const v = o[k];
  if (v == null) { if (opt.req) throw bad(`${k} is required`); return undefined; }
  if (typeof v !== "number" || !Number.isFinite(v)) throw bad(`${k} must be a number`);
  if (opt.min != null && v < opt.min) throw bad(`${k} must be at least ${opt.min}`);
  if (opt.max != null && v > opt.max) throw bad(`${k} must be at most ${opt.max}`);
  return opt.int ? Math.round(v) : v;
}
function bool(o: Obj, k: string): boolean | undefined {
  const v = o[k];
  if (v == null) return undefined;
  if (typeof v !== "boolean") throw bad(`${k} must be true or false`);
  return v;
}
function strs(o: Obj, k: string, max = 50): string[] {
  const v = o[k];
  if (v == null) return [];
  if (!Array.isArray(v) || v.some((x) => typeof x !== "string")) throw bad(`${k} must be an array of strings`);
  return (v as string[]).slice(0, max).map((s) => s.trim().slice(0, 500)).filter(Boolean);
}
function oneOf<T extends string>(o: Obj, k: string, allowed: readonly T[], opt: { req?: boolean } = {}): T | undefined {
  const v = str(o, k, opt);
  if (v == null) return undefined;
  if (!allowed.includes(v as T)) throw bad(`${k} must be one of ${allowed.join(", ")}`);
  return v as T;
}
function instant(o: Obj, k: string, opt: { req?: boolean } = {}): number | undefined {
  const v = str(o, k, opt);
  if (v == null) return undefined;
  const t = Date.parse(v);
  if (Number.isNaN(t)) throw bad(`${k} must be an ISO 8601 date-time`);
  return t;
}
function clockTime(o: Obj, k: string): string | undefined {
  const v = str(o, k);
  if (v == null) return undefined;
  try { return fmtHHMM(hhmm(v)); } catch { throw bad(`${k} must be a HH:MM time`); }
}

const rid = (p: string) => `${p}_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`;
async function sha256(s: string) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
function randomToken(prefix: string) {
  const b = crypto.getRandomValues(new Uint8Array(24));
  return prefix + btoa(String.fromCharCode(...b)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
function pairingCode() {
  const A = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const b = crypto.getRandomValues(new Uint8Array(8));
  return [...b].map((x) => A[x % A.length]).join("");
}

export const defaultRoutine = (now: string): Routine => ({
  id: "rt_default",
  status: "active",
  windows: [
    { kind: "focus", days: [1, 2, 3, 4, 5], start: "09:00", end: "11:30", label: "Morning focus" },
    { kind: "review", days: [1, 2, 3, 4, 5], start: "13:30", end: "14:30", label: "Review" },
    { kind: "launch", days: [1, 2, 3, 4, 5], start: "17:30", end: "18:00", label: "Launch before you log off" },
  ],
  daily_cap_min: 180,
  day_start: "08:00",
  quiet_start: "18:00",
  notes: "The starting routine. Talk it through with an agent (propose_routine) to make it yours.",
  proposed_by: "me",
  proposed_by_name: "Flightplan",
  created_at: now,
});

// ── the service ─────────────────────────────────────────────────────────────────────────────────
export class Flightplan {
  readonly store: Store;
  readonly now: () => number;
  readonly spaceName: string;
  readonly displayPolicy: DisplayPolicy;
  readonly version: string;
  readonly publicUrl?: string;

  constructor(store: Store, opts: ServiceOptions = {}) {
    this.store = store;
    this.now = opts.now ?? (() => Date.now());
    this.spaceName = opts.spaceName ?? "Personal";
    this.displayPolicy = opts.displayPolicy ?? "side_by_side";
    this.version = opts.version ?? "0.1.0";
    this.publicUrl = opts.publicUrl?.replace(/\/$/, "");
  }

  private nowIso() { return iso(this.now()); }
  private tx<R>(fn: () => Promise<R>) { return this.store.transaction(fn); }

  // ── users, pairing, tokens ──
  async listUsers() { return this.store.list<User>("", "user"); }

  async createUser(name: string): Promise<User> {
    const n = name.trim();
    if (!n || n.length > 80) throw bad("A user needs a name (up to 80 characters)");
    return this.tx(async () => {
      const id = n.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || rid("u");
      if (await this.store.get("", "user", id)) throw new ApiError("exists", `User ${id} already exists`, 409);
      const u: User = { id, name: n, created_at: this.nowIso() };
      await this.store.put("", "user", u);
      await this.store.put<Settings & { id: string }>(id, "settings", { id: "settings", timezone: "UTC", auto_accept_first_plan: false });
      const r = defaultRoutine(this.nowIso());
      await this.store.put(id, "routine", r, { status: r.status });
      return u;
    });
  }

  async createPairing(user: string, ttlMin = 15): Promise<Pairing & { code: string }> {
    if (!(await this.store.get("", "user", user))) throw new ApiError("not_found", `No user ${user}`, 404);
    const code = pairingCode();
    const p: Pairing = { id: code, user, expires_at: iso(this.now() + ttlMin * MIN) };
    await this.store.put("", "pairing", p, { t1: Date.parse(p.expires_at) });
    return { ...p, code };
  }

  /** Trades a one-time pairing code for a device token (the phone keeps it in the Keychain). */
  async pair(input: unknown) {
    const o = obj(input);
    const code = (str(o, "code", { req: true, max: 20 }) ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");
    const device = str(o, "device_name", { max: 80 }) ?? "Phone";
    const p = await this.store.get<Pairing>("", "pairing", code);
    if (!p || Date.parse(p.expires_at) < this.now()) throw new ApiError("bad_code", "That pairing code is wrong or has expired. Make a new one with `flightplan pair`.", 401);
    const token = randomToken("fpd_");
    const t: Token = { id: await sha256(token), user: p.user, role: "device", name: device, created_at: this.nowIso() };
    await this.tx(async () => {
      await this.store.delete("", "pairing", code);
      await this.store.put("", "token", t);
    });
    const u = await this.store.get<User>("", "user", p.user);
    return { token, user: { id: p.user, name: u?.name ?? p.user }, space: this.info() };
  }

  info() {
    return { name: "Flightplan", space_name: this.spaceName, display_policy: this.displayPolicy, version: this.version, schema: "v1" };
  }

  async createAgent(user: string, input: unknown) {
    const o = obj(input);
    const name = str(o, "name", { req: true, max: 60 })!;
    const agent: Agent = { id: rid("ag"), name, created_at: this.nowIso(), calibration: { factor: 1, samples: 0 } };
    const token = randomToken("fpa_");
    const t: Token = { id: await sha256(token), user, role: "agent", agent_id: agent.id, name, created_at: this.nowIso() };
    await this.tx(async () => {
      await this.store.put(user, "agent", agent);
      await this.store.put("", "token", t);
    });
    return { agent, token };
  }

  async revokeAgent(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => {
      const a = await this.store.get<Agent>(ctx.user, "agent", id);
      if (!a) throw new ApiError("not_found", "No such agent", 404);
      a.revoked_at = this.nowIso();
      await this.store.put(ctx.user, "agent", a);
      return { ok: true };
    });
  }

  async revokeDevice(ctx: Ctx) {
    await this.store.delete("", "token", ctx.tokenId);
    return { ok: true };
  }

  /** Resolves a bearer token to who is calling. */
  async auth(bearer: string | null | undefined): Promise<Ctx | null> {
    if (!bearer) return null;
    const id = await sha256(bearer.trim());
    const t = await this.store.get<Token>("", "token", id);
    if (!t) return null;
    const ctx: Ctx = { user: t.user, role: t.role, tokenId: id };
    if (t.role === "agent") {
      const a = await this.store.get<Agent>(t.user, "agent", t.agent_id!);
      if (!a || a.revoked_at) return null;
      ctx.agent = a;
      if (!a.last_seen_at || this.now() - Date.parse(a.last_seen_at) > 60_000) {
        a.last_seen_at = this.nowIso();
        await this.store.put(t.user, "agent", a);
      }
    }
    return ctx;
  }

  private device(ctx: Ctx) { if (ctx.role !== "device") throw new ApiError("forbidden", "Only the owner's app can do this", 403); }
  private agentOf(ctx: Ctx) { if (!ctx.agent) throw new ApiError("forbidden", "Only agents can do this", 403); return ctx.agent; }
  private who(ctx: Ctx) { return ctx.agent ? { id: ctx.agent.id, name: ctx.agent.name } : { id: "me", name: "You" }; }

  // ── settings, version, routine ──
  async settings(user: string): Promise<Settings> {
    const s = await this.store.get<Settings & { id: string }>(user, "settings", "settings");
    return { timezone: s?.timezone ?? "UTC", auto_accept_first_plan: s?.auto_accept_first_plan ?? false };
  }

  async updateSettings(ctx: Ctx, input: unknown) {
    this.device(ctx);
    const o = obj(input);
    return this.tx(async () => {
      const s = await this.settings(ctx.user);
      const tz = str(o, "timezone", { max: 64 });
      if (tz != null) { if (!isValidTimeZone(tz)) throw bad(`Unknown time zone ${tz}`); s.timezone = tz; }
      const aa = bool(o, "auto_accept_first_plan");
      if (aa != null) s.auto_accept_first_plan = aa;
      await this.store.put(ctx.user, "settings", { id: "settings", ...s });
      return s;
    });
  }

  /** Calendar version: bumps on every change to your entries or agent blocks (optimistic concurrency). */
  async calVersion(user: string) {
    return (await this.store.get<{ id: string; n: number }>(user, "meta", "version"))?.n ?? 1;
  }
  private async bump(user: string) {
    const n = (await this.calVersion(user)) + 1;
    await this.store.put(user, "meta", { id: "version", n });
    return n;
  }

  async routine(user: string): Promise<Routine> {
    const [r] = await this.store.list<Routine>(user, "routine", { status: ["active"] });
    return r ?? defaultRoutine(this.nowIso());
  }

  async getRoutine(ctx: Ctx) {
    const [active, drafts] = await Promise.all([this.routine(ctx.user), this.store.list<Routine>(ctx.user, "routine", { status: ["draft"] })]);
    const s = await this.settings(ctx.user);
    return { timezone: s.timezone, active, draft: drafts[0] ?? null };
  }

  private parseRoutine(o: Obj, base: Routine): Pick<Routine, "windows" | "daily_cap_min" | "day_start" | "quiet_start" | "notes"> {
    const ws = o.windows == null ? base.windows : o.windows;
    if (!Array.isArray(ws) || ws.length > 60) throw bad("windows must be an array (up to 60)");
    const windows: RoutineWindow[] = ws.map((w, i) => {
      const x = obj(w, `windows[${i}]`);
      const kind = oneOf(x, "kind", WINDOW_KINDS, { req: true })!;
      const days = x.days;
      if (!Array.isArray(days) || !days.length || days.some((d) => !Number.isInteger(d) || d < 1 || d > 7)) throw bad(`windows[${i}].days must list weekdays 1 (Monday) to 7 (Sunday)`);
      const start = clockTime(x, "start"), end = clockTime(x, "end");
      if (!start || !end || hhmm(end) <= hhmm(start)) throw bad(`windows[${i}] needs start < end (HH:MM)`);
      return { kind, days: [...new Set(days as number[])].sort(), start, end, label: str(x, "label", { max: 60 }) };
    });
    const day_start = clockTime(o, "day_start") ?? base.day_start;
    const quiet_start = clockTime(o, "quiet_start") ?? base.quiet_start;
    if (hhmm(quiet_start) <= hhmm(day_start)) throw bad("quiet_start must be after day_start");
    return {
      windows,
      daily_cap_min: num(o, "daily_cap_min", { min: 0, max: 720, int: true }) ?? base.daily_cap_min,
      day_start, quiet_start,
      notes: str(o, "notes", { max: 2000 }) ?? base.notes,
    };
  }

  async proposeRoutine(ctx: Ctx, input: unknown) {
    const o = obj(input);
    const who = this.who(ctx);
    return this.tx(async () => {
      const active = await this.routine(ctx.user);
      const r: Routine = {
        id: rid("rt"), status: "draft", ...this.parseRoutine(o, active),
        why: str(o, "why", { req: true, max: 2000 }), proposed_by: who.id, proposed_by_name: who.name,
        based_on: active.id, created_at: this.nowIso(),
      };
      for (const d of await this.store.list<Routine>(ctx.user, "routine", { status: ["draft"] })) {
        d.status = "superseded";
        await this.store.put(ctx.user, "routine", d, { status: d.status });
      }
      await this.store.put(ctx.user, "routine", r, { status: r.status });
      return { routine_id: r.id, status: r.status, message: "Waiting for the owner to accept it in the Flightplan app (Plan tab)." };
    });
  }

  /** The owner edits the routine directly in the app: it becomes active at once. */
  async setRoutine(ctx: Ctx, input: unknown) {
    this.device(ctx);
    const o = obj(input);
    return this.tx(async () => {
      const active = await this.routine(ctx.user);
      const r: Routine = { ...active, ...this.parseRoutine(o, active), id: rid("rt"), status: "active", proposed_by: "me", proposed_by_name: "You", why: undefined, based_on: active.id, created_at: this.nowIso(), decided_at: this.nowIso() };
      await this.retire(ctx.user, active);
      await this.store.put(ctx.user, "routine", r, { status: "active" });
      return r;
    });
  }

  private async retire(user: string, r: Routine) {
    if (r.id === "rt_default" && !(await this.store.get(user, "routine", r.id))) return;
    r.status = "superseded";
    await this.store.put(user, "routine", r, { status: r.status });
  }

  async decideRoutine(ctx: Ctx, id: string, accept: boolean) {
    this.device(ctx);
    return this.tx(async () => {
      const r = await this.store.get<Routine>(ctx.user, "routine", id);
      if (!r || r.status !== "draft") throw new ApiError("not_found", "No such routine draft", 404);
      if (accept) await this.retire(ctx.user, await this.routine(ctx.user));
      r.status = accept ? "active" : "rejected";
      r.decided_at = this.nowIso();
      await this.store.put(ctx.user, "routine", r, { status: r.status });
      return r;
    });
  }

  // ── entries (yours) ──
  private parseEntry(o: Obj, base?: Entry): Omit<Entry, "id" | "created_at" | "updated_at"> {
    const title = str(o, "title", { req: !base, max: 200 }) ?? base!.title;
    const start = instant(o, "start", { req: !base }) ?? Date.parse(base!.start);
    const end = instant(o, "end", { req: !base }) ?? Date.parse(base!.end);
    if (end <= start) throw bad("end must be after start");
    if (end - start > 31 * DAY_MS) throw bad("An entry can't be longer than 31 days");
    const all_day = bool(o, "all_day") ?? base?.all_day ?? false;
    return {
      title, start: iso(start), end: iso(end), all_day,
      busy: bool(o, "busy") ?? base?.busy ?? !all_day,
      category: oneOf(o, "category", ["work", "life"] as const) ?? base?.category ?? "work",
      notes: str(o, "notes", { max: 4000 }) ?? base?.notes,
      source: base?.source,
    };
  }
  private async putEntry(user: string, e: Entry) {
    await this.store.put(user, "entry", e, { t0: Date.parse(e.start), t1: Date.parse(e.end) });
  }

  async createEntry(ctx: Ctx, input: unknown) {
    this.device(ctx);
    const e: Entry = { id: rid("en"), ...this.parseEntry(obj(input)), created_at: this.nowIso(), updated_at: this.nowIso() };
    return this.tx(async () => { await this.putEntry(ctx.user, e); await this.bump(ctx.user); return e; });
  }

  async updateEntry(ctx: Ctx, id: string, input: unknown) {
    this.device(ctx);
    return this.tx(async () => {
      const base = await this.store.get<Entry>(ctx.user, "entry", id);
      if (!base) throw new ApiError("not_found", "No such entry", 404);
      const e: Entry = { ...base, ...this.parseEntry(obj(input), base), id, updated_at: this.nowIso() };
      await this.putEntry(ctx.user, e);
      await this.bump(ctx.user);
      return e;
    });
  }

  async deleteEntry(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => { await this.store.delete(ctx.user, "entry", id); await this.bump(ctx.user); return { ok: true }; });
  }

  /** Mirrors the phone's calendars into entries for [from, to): upserts by external id, removes the rest. */
  async importEntries(ctx: Ctx, input: unknown) {
    this.device(ctx);
    const o = obj(input);
    const kind = oneOf(o, "source", ["ios-calendar", "android-calendar"] as const, { req: true })!;
    const from = instant(o, "from", { req: true })!, to = instant(o, "to", { req: true })!;
    if (to <= from || to - from > 62 * DAY_MS) throw bad("from/to must cover 1–62 days");
    const items = o.items;
    if (!Array.isArray(items) || items.length > 2000) throw bad("items must be an array (up to 2000)");
    return this.tx(async () => {
      const existing = (await this.store.list<Entry>(ctx.user, "entry", { from, to })).filter((e) => e.source?.kind === kind);
      const byExt = new Map(existing.map((e) => [e.source!.external_id, e]));
      const seen = new Set<string>();
      let upserted = 0, removed = 0;
      for (const [i, it] of items.entries()) {
        const x = obj(it, `items[${i}]`);
        const ext = str(x, "external_id", { req: true, max: 300 })!;
        seen.add(ext);
        const prev = byExt.get(ext);
        const parsed = this.parseEntry(x);
        const e: Entry = { ...parsed, id: prev?.id ?? rid("en"), source: { kind, external_id: ext, calendar: str(x, "calendar", { max: 120 }) }, created_at: prev?.created_at ?? this.nowIso(), updated_at: this.nowIso() };
        if (prev && prev.title === e.title && prev.start === e.start && prev.end === e.end && prev.all_day === e.all_day && prev.busy === e.busy && prev.category === e.category) continue;
        await this.putEntry(ctx.user, e);
        upserted++;
      }
      for (const e of existing) if (!seen.has(e.source!.external_id)) { await this.store.delete(ctx.user, "entry", e.id); removed++; }
      if (upserted || removed) await this.bump(ctx.user);
      return { upserted, removed, version: await this.calVersion(ctx.user) };
    });
  }

  // ── tasks ──
  private parseEst(x: unknown): Estimate {
    const o = obj(x, "est");
    return {
      launch_min: num(o, "launch_min", { min: 0, max: 600, int: true }) ?? 5,
      run_min: num(o, "run_min", { min: 0, max: 10080, int: true }) ?? 0,
      land_min: num(o, "land_min", { min: 0, max: 600, int: true }) ?? 10,
      likely_interruptions: num(o, "likely_interruptions", { min: 0, max: 50, int: true }) ?? 0,
    };
  }
  private async putTask(user: string, t: Task) { await this.store.put(user, "task", t, { status: t.status }); }

  async createTask(ctx: Ctx, input: unknown) {
    const o = obj(input);
    const who = this.who(ctx);
    const mine = ctx.role === "device";
    const t: Task = {
      id: rid("tk"),
      title: str(o, "title", { req: true, max: 200 })!,
      kind: oneOf(o, "kind", TASK_KINDS) ?? "focus",
      est: this.parseEst(o.est),
      blocks: strs(o, "blocks"), blocked_by: strs(o, "blocked_by"),
      spec_ref: str(o, "spec_ref", { max: 1000 }),
      open_questions: strs(o, "open_questions", 20),
      needs: strs(o, "needs", 20),
      status: mine ? "todo" : "proposed",
      agent_may_start: mine ? (bool(o, "agent_may_start") ?? false) : false,
      priority: num(o, "priority", { min: 0, max: 100, int: true }) ?? 50,
      due: str(o, "due", { max: 40 }),
      created_by: who.id, created_by_name: who.name,
      created_at: this.nowIso(), updated_at: this.nowIso(),
    };
    await this.tx(() => this.putTask(ctx.user, t));
    return mine ? t : { task_id: t.id, status: t.status, message: "Proposed. The owner accepts or drops it in the app; only accepted tasks marked 'agent may start' can be pulled." };
  }

  async updateTask(ctx: Ctx, id: string, input: unknown) {
    this.device(ctx);
    const o = obj(input);
    return this.tx(async () => {
      const t = await this.store.get<Task>(ctx.user, "task", id);
      if (!t) throw new ApiError("not_found", "No such task", 404);
      t.title = str(o, "title", { max: 200 }) ?? t.title;
      t.kind = oneOf(o, "kind", TASK_KINDS) ?? t.kind;
      t.status = oneOf(o, "status", ["proposed", "todo", "running", "review", "done", "dropped"] as const) ?? t.status;
      t.agent_may_start = bool(o, "agent_may_start") ?? t.agent_may_start;
      t.priority = num(o, "priority", { min: 0, max: 100, int: true }) ?? t.priority;
      if (o.est != null) t.est = this.parseEst(o.est);
      t.updated_at = this.nowIso();
      await this.putTask(ctx.user, t);
      return t;
    });
  }

  async pullTask(ctx: Ctx, input: unknown) {
    const agent = this.agentOf(ctx);
    const o = obj(input);
    const caps = new Set(strs(o, "capabilities"));
    const maxRun = num(o, "max_run_min", { min: 0 });
    return this.tx(async () => {
      const all = await this.store.list<Task>(ctx.user, "task");
      const status = new Map(all.map((t) => [t.id, t.status]));
      const now = this.now();
      const ready = all.filter((t) =>
        t.status === "todo" && t.agent_may_start && t.kind !== "focus" &&
        (!t.claimed_until || Date.parse(t.claimed_until) < now || t.claimed_by === agent.id) &&
        t.blocked_by.every((b) => { const s = status.get(b); return s == null || s === "done" || s === "dropped"; }) &&
        (maxRun == null || t.est.run_min <= maxRun) &&
        t.needs.every((n) => caps.has(n)))
        .sort((a, b) => a.priority - b.priority || a.created_at.localeCompare(b.created_at));
      const t = ready[0];
      if (!t) return { none: true, message: "Nothing you can start right now." };
      t.claimed_by = agent.id;
      t.claimed_until = iso(now + CLAIM_MIN * MIN);
      t.updated_at = this.nowIso();
      await this.putTask(ctx.user, t);
      return { task: t, spec_ref: t.spec_ref ?? null, message: `Claimed for ${CLAIM_MIN} minutes. Call register_run with this task_id when you start.` };
    });
  }

  // ── runs ──
  private async putRun(user: string, r: Run) { await this.store.put(user, "run", r, { status: r.status, t0: Date.parse(r.started_at), t1: Date.parse(r.ended_at ?? r.expected_end) }); }

  async registerRun(ctx: Ctx, input: unknown) {
    const agent = this.agentOf(ctx);
    const o = obj(input);
    const key = str(o, "idempotency_key", { max: 200 });
    const title = str(o, "title", { req: true, max: 200 })!;
    const lane = oneOf(o, "lane", LANES) ?? "local";
    const expected = instant(o, "expected_end", { req: true })!;
    const taskId = str(o, "task_id", { max: 64 });
    return this.tx(async () => {
      if (key) {
        const dup = (await this.store.list<Run>(ctx.user, "run")).find((r) => r.agent === agent.id && r.idempotency_key === key);
        if (dup) return { run_id: dup.id, deduplicated: true };
      }
      const r: Run = {
        id: rid("rn"), task_id: taskId, title, lane, agent: agent.id, agent_name: agent.name,
        started_at: this.nowIso(), expected_end: iso(Math.max(expected, this.now() + MIN)),
        progress: 0, health: "ok", status: "running", cancel_requested: false,
        session_ref: str(o, "session_ref", { max: 200 }), idempotency_key: key, last_heartbeat_at: this.nowIso(),
      };
      if (taskId) {
        const t = await this.store.get<Task>(ctx.user, "task", taskId);
        if (!t) throw new ApiError("not_found", `No task ${taskId}`, 404);
        t.status = "running"; t.run_id = r.id; t.claimed_by = agent.id; t.updated_at = this.nowIso();
        await this.putTask(ctx.user, t);
      }
      await this.putRun(ctx.user, r);
      return { run_id: r.id };
    });
  }

  private async ownRun(ctx: Ctx, id: string | undefined) {
    if (!id) throw bad("run_id is required");
    const r = await this.store.get<Run>(ctx.user, "run", id);
    if (!r || (ctx.agent && r.agent !== ctx.agent.id)) throw new ApiError("not_found", `No run ${id} of yours`, 404);
    return r;
  }

  async heartbeat(ctx: Ctx, input: unknown) {
    this.agentOf(ctx);
    const o = obj(input);
    return this.tx(async () => {
      const r = await this.ownRun(ctx, str(o, "run_id", { req: true }));
      if (r.status !== "running") return { ok: false, status: r.status, cancel_requested: r.cancel_requested };
      r.progress = num(o, "progress", { min: 0, max: 1 }) ?? r.progress;
      const eta = instant(o, "eta");
      if (eta != null) r.eta = iso(eta);
      const health = oneOf(o, "health", ["ok", "waiting", "failed"] as const);
      if (health) r.health = health;
      r.note = str(o, "note", { max: 200 }) ?? (health === "ok" ? undefined : r.note);
      r.last_heartbeat_at = this.nowIso();
      if (r.health === "failed") { r.status = "failed"; r.ended_at = this.nowIso(); }
      await this.putRun(ctx.user, r);
      return { ok: true, cancel_requested: r.cancel_requested };
    });
  }

  /** Claude Code hooks (Notification / Stop / UserPromptSubmit) mark a run waiting or ok, without agent tokens. */
  async hookEvent(ctx: Ctx, input: unknown) {
    const agent = this.agentOf(ctx);
    const o = obj(input);
    const session = str(o, "session_id", { max: 200 });
    const event = str(o, "hook_event_name", { max: 60 }) ?? "";
    const health = ({ Notification: "waiting", Stop: "waiting", UserPromptSubmit: "ok", PreToolUse: "ok", PostToolUse: "ok" } as Record<string, "ok" | "waiting">)[event];
    if (!session || !health) return { ok: true, matched: 0 };
    return this.tx(async () => {
      const runs = (await this.store.list<Run>(ctx.user, "run", { status: ["running"] })).filter((r) => r.agent === agent.id && r.session_ref === session);
      for (const r of runs) {
        r.health = health;
        r.note = health === "waiting" ? (str(o, "message", { max: 200 }) ?? "Waiting for you") : undefined;
        r.last_heartbeat_at = this.nowIso();
        await this.putRun(ctx.user, r);
      }
      return { ok: true, matched: runs.length };
    });
  }

  async cancelRun(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => {
      const r = await this.ownRun(ctx, id);
      r.cancel_requested = true;
      await this.putRun(ctx.user, r);
      return r;
    });
  }

  async dismissRun(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => {
      const r = await this.ownRun(ctx, id);
      if (r.status === "running") throw bad("A running run can't be dismissed; ask it to stop first");
      r.dismissed = true;
      await this.putRun(ctx.user, r);
      return r;
    });
  }

  // ── landings ──
  private async putLanding(user: string, l: Landing) {
    await this.store.put(user, "landing", l, { status: l.status, t0: Date.parse(l.created_at), t1: Date.parse(l.decided_at ?? "9999-12-31T00:00:00Z") });
  }

  async land(ctx: Ctx, input: unknown) {
    const agent = this.agentOf(ctx);
    const o = obj(input);
    const key = str(o, "idempotency_key", { max: 200 });
    const runId = str(o, "run_id", { max: 64 });
    const rawOpts = o.options ?? [];
    if (!Array.isArray(rawOpts) || rawOpts.length > 8) throw bad("options must be an array (up to 8)");
    const options: Option[] = rawOpts.map((x, i) => {
      const id = String.fromCharCode(97 + i);
      if (typeof x === "string") return { id, label: x.slice(0, 200) };
      const ox = obj(x, `options[${i}]`);
      return { id: str(ox, "id", { max: 40 }) ?? id, label: str(ox, "label", { req: true, max: 200 })! };
    });
    const recRaw = str(o, "recommendation", { max: 200 });
    const recommendation = recRaw == null ? undefined : (options.find((x) => x.id === recRaw || x.label === recRaw)?.id ?? recRaw);
    const skim = obj(o.skim, "skim"), deep = obj(o.deep, "deep");
    return this.tx(async () => {
      if (key) {
        const dup = (await this.store.list<Landing>(ctx.user, "landing")).find((l) => l.agent === agent.id && l.idempotency_key === key);
        if (dup) return { landing_id: dup.id, calibrated_min: dup.calibrated_min, deduplicated: true };
      }
      const a = (await this.store.get<Agent>(ctx.user, "agent", agent.id)) ?? agent;
      const deepMin = num(deep, "min", { min: 0, max: 600, int: true }) ?? 15;
      const l: Landing = {
        id: rid("ln"), run_id: runId,
        title: str(o, "title", { req: true, max: 200 })!,
        decision: str(o, "decision", { req: true, max: 1000 })!,
        options, recommendation,
        skim: { min: num(skim, "min", { min: 0, max: 60, int: true }) ?? 2, summary: str(skim, "summary", { max: 2000 }) ?? "" },
        deep: { min: deepMin, artifact_ref: str(deep, "artifact_ref", { max: 2000 }) },
        blocks: strs(o, "blocks"),
        expires_at: (() => { const e = instant(o, "expires_at"); return e == null ? undefined : iso(e); })(),
        calibrated_min: Math.max(1, Math.round(deepMin * a.calibration.factor)),
        agent: agent.id, agent_name: agent.name, status: "pending", idempotency_key: key, created_at: this.nowIso(),
      };
      if (runId) {
        const r = await this.ownRun(ctx, runId);
        r.status = "landed"; r.ended_at = this.nowIso(); r.progress = 1; r.health = "ok"; r.note = undefined;
        await this.putRun(ctx.user, r);
        if (r.task_id) {
          const t = await this.store.get<Task>(ctx.user, "task", r.task_id);
          if (t) { t.status = "review"; t.updated_at = this.nowIso(); await this.putTask(ctx.user, t); }
        }
      }
      await this.putLanding(ctx.user, l);
      return { landing_id: l.id, calibrated_min: l.calibrated_min, message: "In the owner's review queue. Plan a review block for it with propose_plan, then poll get_decision." };
    });
  }

  async getDecision(ctx: Ctx, input: unknown) {
    const o = obj(input);
    const id = str(o, "landing_id", { req: true })!;
    const l = await this.store.get<Landing>(ctx.user, "landing", id);
    if (!l || (ctx.agent && l.agent !== ctx.agent.id)) throw new ApiError("not_found", `No landing ${id} of yours`, 404);
    if (l.status === "pending") {
      const expired = l.expires_at && Date.parse(l.expires_at) < this.now();
      return { status: expired ? "expired" : "pending" };
    }
    return { status: l.status, chosen_option: l.chosen_option ?? null, chosen_label: l.options.find((x) => x.id === l.chosen_option)?.label ?? null, note: l.note ?? null, decided_at: l.decided_at ?? null };
  }

  async startReview(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => {
      const l = await this.store.get<Landing>(ctx.user, "landing", id);
      if (!l || l.status !== "pending") throw new ApiError("not_found", "No pending landing", 404);
      l.review_started_at ??= this.nowIso();
      await this.putLanding(ctx.user, l);
      return l;
    });
  }

  async decide(ctx: Ctx, id: string, input: unknown) {
    this.device(ctx);
    const o = obj(input);
    return this.tx(async () => {
      const l = await this.store.get<Landing>(ctx.user, "landing", id);
      if (!l || l.status !== "pending") throw new ApiError("not_found", "No pending landing", 404);
      const option = str(o, "option", { max: 40 });
      if (l.options.length && !l.options.some((x) => x.id === option)) throw bad(`option must be one of ${l.options.map((x) => x.id).join(", ")}`);
      l.status = "decided";
      l.chosen_option = option;
      l.note = str(o, "note", { max: 4000 });
      l.decided_at = this.nowIso();
      // Calibrate the agent's deep-review estimates from how long a timed review really took.
      if (l.review_started_at && l.deep.min > 0) {
        const actual = Math.min(180, minutes(Date.parse(l.review_started_at), this.now()));
        if (actual >= 2) {
          const a = await this.store.get<Agent>(ctx.user, "agent", l.agent);
          if (a) {
            const ratio = Math.min(3, Math.max(0.33, actual / l.deep.min));
            a.calibration = { factor: +(a.calibration.factor * 0.7 + ratio * 0.3).toFixed(3), samples: a.calibration.samples + 1 };
            await this.store.put(ctx.user, "agent", a);
          }
        }
      }
      await this.putLanding(ctx.user, l);
      return l;
    });
  }

  // ── blocks and plans ──
  private async putBlock(user: string, b: Block) { await this.store.put(user, "block", b, { t0: Date.parse(b.start), t1: Date.parse(b.end) }); }
  private async putPlan(user: string, p: Plan, tz: string) { await this.store.put(user, "plan", p, { status: p.status, t0: zoned(p.day, 0, tz), t1: zoned(addDays(p.day, 1), 0, tz) }); }

  private dayBounds(day: string, tz: string) { return [zoned(day, 0, tz), zoned(addDays(day, 1), 0, tz)] as const; }

  /** Checks a day's full set of agent blocks against your entries, the routine and the cap. */
  private async check(user: string, day: string, blocks: Array<ProposedBlock & { keep?: boolean }>, ignoreIds: Set<string> = new Set()) {
    const s = await this.settings(user);
    const r = await this.routine(user);
    const tz = s.timezone;
    const [d0, d1] = this.dayBounds(day, tz);
    const reasons: string[] = [], warnings: string[] = [];
    const entries = (await this.store.list<Entry>(user, "entry", { from: d0, to: d1 })).filter((e) => e.busy);
    const others = (await this.store.list<Block>(user, "block", { from: d0, to: d1 })).filter((b) => !ignoreIds.has(b.id));
    const dayStart = zoned(day, r.day_start, tz), quiet = zoned(day, r.quiet_start, tz), latest = zoned(day, LATEST_LAUNCH, tz);
    const now = this.now();
    let total = 0;
    const sorted = [...blocks].sort((a, b) => Date.parse(a.start) - Date.parse(b.start));
    const dow = dowOf(day);
    const windows = r.windows.filter((w) => w.days.includes(dow));
    sorted.forEach((b, i) => {
      const a0 = Date.parse(b.start), a1 = Date.parse(b.end);
      const label = `${b.kind} "${b.title}" ${fmtHHMM(localParts(a0, tz).minutes)}–${fmtHHMM(localParts(a1, tz).minutes)}`;
      const len = minutes(a0, a1);
      total += len;
      if (a0 < d0 || a1 > d1) reasons.push(`${label} isn't on ${day}`);
      if (len < 5 || len > 240) reasons.push(`${label} must be 5–240 minutes`);
      if (a0 < dayStart) reasons.push(`${label} starts before your day starts (${r.day_start})`);
      if (b.kind === "launch") { if (a1 > latest) reasons.push(`${label} ends after ${LATEST_LAUNCH}`); if (a1 > quiet && len > 15) reasons.push(`${label}: launch blocks in quiet hours (after ${r.quiet_start}) are 15 minutes at most`); }
      else if (a1 > quiet) reasons.push(`${label} runs into quiet hours (after ${r.quiet_start})`);
      if (!b.keep && a0 < now - 5 * MIN) reasons.push(`${label} is in the past`);
      for (const e of entries) if (overlaps(a0, a1, Date.parse(e.start), Date.parse(e.end))) reasons.push(`${label} overlaps a busy entry (${fmtHHMM(localParts(Date.parse(e.start), tz).minutes)}–${fmtHHMM(localParts(Date.parse(e.end), tz).minutes)})`);
      for (const o of others) if (overlaps(a0, a1, Date.parse(o.start), Date.parse(o.end))) reasons.push(`${label} overlaps block ${o.id}`);
      const next = sorted[i + 1];
      if (next && Date.parse(next.start) < a1) reasons.push(`${label} overlaps another block in this plan`);
      for (const w of windows) if (w.kind === "no_agents" || w.kind === "life") {
        if (overlaps(a0, a1, zoned(day, w.start, tz), zoned(day, w.end, tz))) reasons.push(`${label} is inside protected time (${w.label ?? w.kind} ${w.start}–${w.end})`);
      }
      const fits = windows.some((w) => w.kind === b.kind && a0 >= zoned(day, w.start, tz) && a1 <= zoned(day, w.end, tz));
      if (!fits && windows.some((w) => w.kind === b.kind)) warnings.push(`${label} is outside your ${b.kind} windows; its "why" should say why`);
    });
    const otherMin = others.reduce((m, o) => m + minutes(Date.parse(o.start), Date.parse(o.end)), 0);
    if (total + otherMin > r.daily_cap_min) reasons.push(`Booking ${total + otherMin} minutes is over the daily cap of ${r.daily_cap_min}`);
    return { reasons: [...new Set(reasons)], warnings: [...new Set(warnings)], tz };
  }

  private parseBlocks(raw: unknown): ProposedBlock[] {
    if (!Array.isArray(raw) || raw.length > 40) throw bad("blocks must be an array (up to 40)");
    return raw.map((x, i) => {
      const o = obj(x, `blocks[${i}]`);
      const start = instant(o, "start", { req: true })!, end = instant(o, "end", { req: true })!;
      if (end <= start) throw bad(`blocks[${i}]: end must be after start`);
      const kind = oneOf(o, "kind", BLOCK_KINDS, { req: true })!;
      return {
        id: str(o, "id", { max: 64 }), kind,
        title: str(o, "title", { max: 200 }) ?? ({ focus: "Focus", review: "Review", launch: "Launch" } as const)[kind],
        start: iso(start), end: iso(end), refs: strs(o, "refs", 20),
        why: str(o, "why", { req: true, max: 500 })!,
      };
    });
  }

  async proposePlan(ctx: Ctx, input: unknown) {
    const o = obj(input);
    const who = this.who(ctx);
    const basedOn = num(o, "based_on", { req: true, int: true })!;
    const blocks = this.parseBlocks(o.blocks ?? []);
    const note = str(o, "note", { max: 1000 });
    return this.tx(async () => {
      const s = await this.settings(ctx.user);
      const tz = s.timezone;
      const version = await this.calVersion(ctx.user);
      const days = new Set(blocks.map((b) => localParts(Date.parse(b.start), tz).date));
      const dayArg = str(o, "day");
      if (dayArg != null && !isDate(dayArg)) throw bad("day must be YYYY-MM-DD");
      if (dayArg) days.add(dayArg);
      if (days.size !== 1) throw bad(days.size ? "A plan covers one day; send one propose_plan per day" : "Give blocks, or day with an empty blocks list to clear the day");
      const day = [...days][0]!;
      if (basedOn !== version) {
        return { status: "conflict", version, reasons: [`The calendar changed since version ${basedOn}. Call get_free_time again and re-plan.`] };
      }
      const [d0, d1] = this.dayBounds(day, tz);
      const current = await this.store.list<Block>(ctx.user, "block", { from: d0, to: d1 });
      const currentIds = new Map(current.map((b) => [b.id, b]));
      for (const b of blocks) if (b.id && !currentIds.has(b.id)) throw bad(`Block ${b.id} isn't on ${day}; omit id for new blocks`);
      // Kept blocks (same id, same time) may be in the past; the plan replaces all of the day's blocks.
      const marked = blocks.map((b) => ({ ...b, keep: !!b.id && currentIds.get(b.id)!.start === b.start }));
      const { reasons, warnings } = await this.check(ctx.user, day, marked, new Set(currentIds.keys()));
      const refsKnown = await this.knownRefs(ctx.user);
      for (const b of blocks) for (const r of b.refs) if (!refsKnown.has(r)) warnings.push(`ref ${r} isn't a known landing or task`);
      const plans = await this.store.list<Plan>(ctx.user, "plan", { from: d0, to: d1 });
      const sameDay = plans.filter((p) => p.day === day);
      const hasAccepted = sameDay.some((p) => p.status === "accepted");
      const p: Plan = {
        id: rid("pl"), day, status: "draft", blocks, note, warnings, based_on: basedOn,
        placed_by: who.id, placed_by_name: who.name, created_at: this.nowIso(),
      };
      if (reasons.length) {
        return { status: "rejected", version, reasons, warnings };
      }
      for (const d of sameDay.filter((x) => x.status === "draft")) { d.status = "superseded"; await this.putPlan(ctx.user, d, tz); }
      if (hasAccepted || s.auto_accept_first_plan || ctx.role === "device") {
        await this.apply(ctx.user, p, current, tz);
      } else {
        await this.putPlan(ctx.user, p, tz);
      }
      return {
        plan_id: p.id, status: p.status, version: await this.calVersion(ctx.user), warnings,
        message: p.status === "draft" ? "First plan of the day: a draft until the owner accepts it in the app." : "Accepted and on the calendar (the owner can undo).",
      };
    });
  }

  private async knownRefs(user: string) {
    const [ls, ts] = await Promise.all([this.store.list<Landing>(user, "landing"), this.store.list<Task>(user, "task")]);
    return new Set([...ls.map((l) => l.id), ...ts.map((t) => t.id)]);
  }

  /** Makes a plan the day's blocks: replaces what was there, keeping the ids it reused. */
  private async apply(user: string, p: Plan, current: Block[], tz: string) {
    for (const old of await this.store.list<Plan>(user, "plan", { status: ["accepted"] })) {
      if (old.day === p.day && old.id !== p.id) { old.status = "superseded"; p.replaces_plan = old.id; await this.putPlan(user, old, tz); }
    }
    p.replaced = current;
    for (const b of current) await this.store.delete(user, "block", b.id);
    for (const pb of p.blocks) {
      const prev = current.find((c) => c.id === pb.id);
      const b: Block = {
        id: pb.id ?? rid("bk"), kind: pb.kind, title: pb.title, start: pb.start, end: pb.end, refs: pb.refs, why: pb.why,
        placed_by: p.placed_by, placed_by_name: p.placed_by_name, plan_id: p.id,
        created_at: prev?.created_at ?? this.nowIso(), updated_at: this.nowIso(),
      };
      pb.id = b.id;
      await this.putBlock(user, b);
    }
    p.status = "accepted";
    p.decided_at = this.nowIso();
    await this.putPlan(user, p, tz);
    await this.bump(user);
  }

  async decidePlan(ctx: Ctx, id: string, accept: boolean) {
    this.device(ctx);
    return this.tx(async () => {
      const s = await this.settings(ctx.user);
      const p = await this.store.get<Plan>(ctx.user, "plan", id);
      if (!p || p.status !== "draft") throw new ApiError("not_found", "No such draft plan", 404);
      if (!accept) { p.status = "rejected"; p.decided_at = this.nowIso(); await this.putPlan(ctx.user, p, s.timezone); return p; }
      const [d0, d1] = this.dayBounds(p.day, s.timezone);
      const current = await this.store.list<Block>(ctx.user, "block", { from: d0, to: d1 });
      // Your calendar may have changed since the draft: re-check, keeping what still fits.
      const ids = new Set(current.map((b) => b.id));
      const { reasons } = await this.check(ctx.user, p.day, p.blocks.map((b) => ({ ...b, keep: true })), ids);
      const entries = (await this.store.list<Entry>(ctx.user, "entry", { from: d0, to: d1 })).filter((e) => e.busy);
      if (reasons.length) {
        p.blocks = p.blocks.filter((b) => !entries.some((e) => overlaps(Date.parse(b.start), Date.parse(b.end), Date.parse(e.start), Date.parse(e.end))));
        p.warnings = [...p.warnings, "Dropped blocks that now clash with your calendar."];
      }
      await this.apply(ctx.user, p, current, s.timezone);
      return p;
    });
  }

  async undoPlan(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => {
      const s = await this.settings(ctx.user);
      const p = await this.store.get<Plan>(ctx.user, "plan", id);
      if (!p || p.status !== "accepted") throw new ApiError("not_found", "Only the day's accepted plan can be undone", 404);
      const [d0, d1] = this.dayBounds(p.day, s.timezone);
      for (const b of await this.store.list<Block>(ctx.user, "block", { from: d0, to: d1 })) await this.store.delete(ctx.user, "block", b.id);
      for (const b of p.replaced ?? []) await this.putBlock(ctx.user, b);
      p.status = "undone";
      p.decided_at = this.nowIso();
      await this.putPlan(ctx.user, p, s.timezone);
      const prev = p.replaces_plan ? await this.store.get<Plan>(ctx.user, "plan", p.replaces_plan) : undefined;
      if (prev && prev.status === "superseded") { prev.status = "accepted"; await this.putPlan(ctx.user, prev, s.timezone); }
      await this.bump(ctx.user);
      return p;
    });
  }

  async moveBlock(ctx: Ctx, input: unknown) {
    const o = obj(input);
    const who = this.who(ctx);
    const id = str(o, "block_id", { req: true })!;
    const start = instant(o, "start", { req: true })!, end = instant(o, "end", { req: true })!;
    const basedOn = num(o, "based_on", { int: true });
    return this.tx(async () => {
      const b = await this.store.get<Block>(ctx.user, "block", id);
      if (!b) throw new ApiError("not_found", `No block ${id}. Your own entries can't be moved by agents.`, 404);
      const version = await this.calVersion(ctx.user);
      if (basedOn != null && basedOn !== version) return { status: "conflict", version };
      const s = await this.settings(ctx.user);
      const day = localParts(start, s.timezone).date;
      const moved = { ...b, start: iso(start), end: iso(end) };
      if (ctx.role === "agent") {
        const { reasons } = await this.check(ctx.user, day, [moved], new Set([b.id]));
        if (reasons.length) return { status: "rejected", reasons, version };
        moved.why = str(o, "why", { req: true, max: 500 })!;
      } else if (end <= start) throw bad("end must be after start");
      moved.placed_by = who.id; moved.placed_by_name = who.name; moved.updated_at = this.nowIso();
      await this.putBlock(ctx.user, moved);
      return { status: "ok", block: moved, version: await this.bump(ctx.user) };
    });
  }

  async deleteBlock(ctx: Ctx, id: string) {
    this.device(ctx);
    return this.tx(async () => { await this.store.delete(ctx.user, "block", id); await this.bump(ctx.user); return { ok: true }; });
  }

  async withdraw(ctx: Ctx, input: unknown) {
    const agent = this.agentOf(ctx);
    const o = obj(input);
    const reason = str(o, "reason", { max: 500 }) ?? "";
    const runId = str(o, "run_id"), landingId = str(o, "landing_id"), blockId = str(o, "block_id"), taskId = str(o, "task_id");
    if ([runId, landingId, blockId, taskId].filter(Boolean).length !== 1) throw bad("Give exactly one of run_id, landing_id, block_id, task_id");
    return this.tx(async () => {
      if (runId) {
        const r = await this.ownRun(ctx, runId);
        if (r.status === "running") { r.status = "withdrawn"; r.ended_at = this.nowIso(); r.note = reason || undefined; await this.putRun(ctx.user, r); }
        if (r.task_id) {
          const t = await this.store.get<Task>(ctx.user, "task", r.task_id);
          if (t && t.status === "running") { t.status = "todo"; t.claimed_by = undefined; t.claimed_until = undefined; t.run_id = undefined; await this.putTask(ctx.user, t); }
        }
      } else if (landingId) {
        const l = await this.store.get<Landing>(ctx.user, "landing", landingId);
        if (!l || l.agent !== agent.id) throw new ApiError("not_found", `No landing ${landingId} of yours`, 404);
        if (l.status === "pending") { l.status = "withdrawn"; l.note = reason || undefined; l.decided_at = this.nowIso(); await this.putLanding(ctx.user, l); }
        // Give back review time booked only for it.
        let changed = false;
        for (const b of await this.store.list<Block>(ctx.user, "block", { from: this.now() - DAY_MS })) {
          if (!b.refs.includes(landingId)) continue;
          b.refs = b.refs.filter((r) => r !== landingId);
          if (!b.refs.length && b.kind === "review") await this.store.delete(ctx.user, "block", b.id); else await this.putBlock(ctx.user, b);
          changed = true;
        }
        if (changed) await this.bump(ctx.user);
      } else if (blockId) {
        if (!(await this.store.get(ctx.user, "block", blockId))) throw new ApiError("not_found", `No block ${blockId}`, 404);
        await this.store.delete(ctx.user, "block", blockId);
        await this.bump(ctx.user);
      } else {
        const t = await this.store.get<Task>(ctx.user, "task", taskId!);
        if (!t || t.created_by !== agent.id) throw new ApiError("not_found", `No task ${taskId} you created`, 404);
        if (t.status === "proposed" || t.status === "todo") { t.status = "dropped"; t.updated_at = this.nowIso(); await this.putTask(ctx.user, t); }
      }
      return { ok: true };
    });
  }

  // ── reads ──
  private rangeOf(o: Obj, tz: string, defDays = 1) {
    let from: number, to: number;
    const f = o.from, t = o.to;
    if (isDate(f)) from = zoned(f, 0, tz); else from = instant(o, "from") ?? zoned(localParts(this.now(), tz).date, 0, tz);
    if (isDate(t)) to = zoned(addDays(t, 1), 0, tz); else to = instant(o, "to") ?? zoned(addDays(localParts(from, tz).date, defDays), 0, tz);
    if (to <= from) throw bad("to must be after from");
    if (to - from > 42 * DAY_MS) throw bad("Ask for at most 42 days at a time");
    return { from, to };
  }

  /** What an agent may know before planning: your time as busy blocks only, never what it is. */
  async getFreeTime(ctx: Ctx, input: unknown) {
    const o = obj(input);
    const s = await this.settings(ctx.user);
    const tz = s.timezone;
    const { from, to } = this.rangeOf(o, tz, 1);
    const r = await this.routine(ctx.user);
    const [entries, blocks, plans, landings, tasks, runs, version] = await Promise.all([
      this.store.list<Entry>(ctx.user, "entry", { from, to }),
      this.store.list<Block>(ctx.user, "block", { from, to }),
      this.store.list<Plan>(ctx.user, "plan", { from, to, status: ["draft", "accepted"] }),
      this.store.list<Landing>(ctx.user, "landing", { status: ["pending"] }),
      this.store.list<Task>(ctx.user, "task", { status: ["proposed", "todo", "review"] }),
      this.store.list<Run>(ctx.user, "run", { status: ["running"] }),
      this.calVersion(ctx.user),
    ]);
    const now = this.now();
    const booked = new Set(blocks.flatMap((b) => b.refs));
    const days = datesIn(from, to, tz).map((day) => {
      const [d0, d1] = this.dayBounds(day, tz);
      const busy = entries.filter((e) => e.busy && overlaps(d0, d1, Date.parse(e.start), Date.parse(e.end)))
        .map((e) => ({ start: iso(Math.max(d0, Date.parse(e.start))), end: iso(Math.min(d1, Date.parse(e.end))) }));
      const own = blocks.filter((b) => overlaps(d0, d1, Date.parse(b.start), Date.parse(b.end)));
      const bookedMin = own.reduce((m, b) => m + minutes(Date.parse(b.start), Date.parse(b.end)), 0);
      const dow = dowOf(day);
      const ws = r.windows.filter((w) => w.days.includes(dow));
      const protectedTime = ws.filter((w) => w.kind === "life" || w.kind === "no_agents").map((w) => [zoned(day, w.start, tz), zoned(day, w.end, tz)] as [number, number]);
      const open = Math.max(zoned(day, r.day_start, tz), now);
      const free = subtract(open, zoned(day, r.quiet_start, tz), [
        ...busy.map((b) => [Date.parse(b.start), Date.parse(b.end)] as [number, number]),
        ...own.map((b) => [Date.parse(b.start), Date.parse(b.end)] as [number, number]),
        ...protectedTime,
      ]).filter(([a, b]) => b - a >= 10 * MIN).map(([a, b]) => ({ start: iso(a), end: iso(b), min: minutes(a, b) }));
      const plan = plans.filter((p) => p.day === day);
      return {
        date: day, weekday: ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"][dow],
        cap_min: r.daily_cap_min, booked_min: bookedMin, remaining_min: Math.max(0, r.daily_cap_min - bookedMin),
        plan_status: plan.find((p) => p.status === "accepted") ? "accepted" : plan.find((p) => p.status === "draft") ? "draft" : "none",
        busy,
        agent_blocks: own.map((b) => ({ id: b.id, kind: b.kind, title: b.title, start: b.start, end: b.end, refs: b.refs, why: b.why, placed_by: b.placed_by_name })),
        routine_windows: ws.map((w) => ({ kind: w.kind, label: w.label, start: iso(zoned(day, w.start, tz)), end: iso(zoned(day, w.end, tz)) })),
        free,
      };
    });
    return {
      version, timezone: tz, now: iso(now),
      rules: {
        daily_cap_min: r.daily_cap_min, day_start: r.day_start, quiet_start: r.quiet_start, latest_launch: LATEST_LAUNCH,
        first_plan_of_day: s.auto_accept_first_plan ? "auto-accepted (undo available)" : "draft until the owner accepts",
        notes: r.notes ?? null,
      },
      days,
      queue: {
        landings: landings.filter((l) => !l.expires_at || Date.parse(l.expires_at) > now).map((l) => ({
          id: l.id, title: l.title, agent: l.agent_name, skim_min: l.skim.min, deep_min: l.deep.min, calibrated_min: l.calibrated_min,
          blocks: l.blocks.length, expires_at: l.expires_at ?? null, has_review_block: booked.has(l.id),
        })),
        tasks_needing_you: tasks.filter((t) => t.kind === "focus" || t.status === "review").map((t) => ({ id: t.id, title: t.title, kind: t.kind, status: t.status, est: t.est, due: t.due ?? null, has_block: booked.has(t.id) })),
        proposed_tasks: tasks.filter((t) => t.status === "proposed").length,
        running: runs.map((x) => ({ id: x.id, title: x.title, agent: x.agent_name, lane: x.lane, expected_end: x.expected_end, health: x.health })),
      },
    };
  }

  /** Everything the phone shows for a range, in one call. */
  async state(ctx: Ctx, input: unknown) {
    this.device(ctx);
    const o = obj(input);
    const s = await this.settings(ctx.user);
    const tz = s.timezone;
    const { from, to } = this.rangeOf(o, tz, 7);
    const now = this.now();
    const [entries, blocks, plans, landings, tasks, runs, agents, routine, version, user] = await Promise.all([
      this.store.list<Entry>(ctx.user, "entry", { from, to }),
      this.store.list<Block>(ctx.user, "block", { from, to }),
      this.store.list<Plan>(ctx.user, "plan", { from, to }),
      this.store.list<Landing>(ctx.user, "landing", { from: now - 7 * DAY_MS }),
      this.store.list<Task>(ctx.user, "task", { status: ["proposed", "todo", "running", "review"] }),
      this.store.list<Run>(ctx.user, "run", { from: now - 2 * DAY_MS }),
      this.store.list<Agent>(ctx.user, "agent"),
      this.getRoutine(ctx),
      this.calVersion(ctx.user),
      this.store.get<User>("", "user", ctx.user),
    ]);
    return {
      server: this.info(),
      user: { id: ctx.user, name: user?.name ?? ctx.user },
      now: iso(now), from: iso(from), to: iso(to), version, settings: s,
      routine: routine.active, routine_draft: routine.draft,
      entries, blocks,
      plans: plans.filter((p) => p.status === "draft" || p.status === "accepted"),
      landings: landings.filter((l) => l.status !== "withdrawn").sort((a, b) => b.created_at.localeCompare(a.created_at)),
      tasks: tasks.sort((a, b) => a.priority - b.priority || a.created_at.localeCompare(b.created_at)),
      runs: runs.filter((r) => !r.dismissed).sort((a, b) => b.started_at.localeCompare(a.started_at)),
      agents: agents.filter((a) => !a.revoked_at),
    };
  }
}
