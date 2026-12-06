// The glasses' client for the Wee Hours Worker (services/web/src/worker/glasses.ts) with an offline
// outbox. The glasses hold one device token from pairing, never a Supabase session: gestures are
// sent as typed events, and voice is uploaded as a capture for a household phone to process.
import type { LogEvent } from "@weehours/core";
import { widgetKey } from "./widgetkey.ts";

export interface KV {
  get(key: string): Promise<string | null>;
  set(key: string, value: string): Promise<void>;
}

export interface Child {
  id: string;
  name: string;
  default_feed: "bottle" | "breast" | null;
  /** Not born yet: the glasses don't log for them (only movements, which the phone records). */
  expected: boolean;
}

export interface State {
  me: { id: string; name: string | null };
  household: { id: string; name: string; default_feed: "bottle" | "breast" };
  children: Child[];
  events: LogEvent[];
  pending_captures: number;
}

/** The token was revoked (or the person left the household): the glasses must be paired again. */
export class Unpaired extends Error {}

/** Non-2xx HTTP response from the Worker, preserving the status code for retry decisions. */
export class HttpError extends Error {
  constructor(public readonly status: number, message: string) {
    super(message);
  }
}

type Pending =
  | { kind: "event"; row: LogEvent }
  | { kind: "capture"; row: { id: string; household_id: string; surface: string; captured_at: string; attach_to: string | null; baby_id?: string }; audio: string /* base64 wav */ };

const TOKEN = "device_token";
/** Read by the Dashboard Widget (public/widget/manifest.json): the SHA-256 of TOKEN (widgetkey.ts). */
export const WIDGET_KEY = "widget_key";
const OUTBOX = "outbox";
const BATCH = 100;
const JSON_TIMEOUT_MS = 15_000;
const UPLOAD_TIMEOUT_MS = 30_000;

function isPermanentCaptureError(e: unknown): boolean {
  return e instanceof HttpError && e.status >= 400 && e.status < 500 && e.status !== 401 && e.status !== 408 && e.status !== 429;
}

export class Api {
  token: string | null = null;
  state: State | null = null;
  private outboxLock: Promise<void> = Promise.resolve();
  private flushLock: Promise<void> = Promise.resolve();

  constructor(public base: string, private kv: KV, private fetchImpl: typeof fetch = fetch.bind(globalThis)) {
    this.base = base.replace(/\/$/, "");
  }

  private withOutboxLock<T>(fn: () => Promise<T>): Promise<T> {
    const run = this.outboxLock.then(fn, fn);
    this.outboxLock = run.then(
      () => undefined,
      () => undefined,
    );
    return run;
  }

  private withFlushLock<T>(fn: () => Promise<T>): Promise<T> {
    const run = this.flushLock.then(fn, fn);
    this.flushLock = run.then(
      () => undefined,
      () => undefined,
    );
    return run;
  }

  private async fetchWithTimeout(url: string, init: RequestInit, timeoutMs: number): Promise<Response> {
    const ac = new AbortController();
    const timer = setTimeout(() => ac.abort(new Error(`request timed out after ${timeoutMs}ms`)), timeoutMs);
    try {
      return await this.fetchImpl(url, { ...init, signal: ac.signal });
    } finally {
      clearTimeout(timer);
    }
  }

  get paired() {
    return this.token !== null;
  }

  async restore() {
    this.token = (await this.kv.get(TOKEN)) || null;
    // Glasses paired before the widget existed get their key here.
    await this.kv.set(WIDGET_KEY, widgetKey(this.token)).catch(() => {});
  }

  /** Trades the 6-digit code from the phone for this device's token. */
  async pair(code: string, label = "Even G2"): Promise<{ name: string }> {
    const res = await this.fetchWithTimeout(
      `${this.base}/api/glasses/pair`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ code: code.replace(/\D/g, ""), label }),
      },
      JSON_TIMEOUT_MS,
    );
    const j = (await res.json().catch(() => ({}))) as { token?: string; household?: { name: string }; error?: string };
    if (!res.ok || !j.token) throw new Error(j.error ?? `pairing failed (${res.status})`);
    this.token = j.token;
    this.state = null;
    await this.kv.set(TOKEN, j.token);
    await this.kv.set(WIDGET_KEY, widgetKey(j.token)).catch(() => {});
    return { name: j.household?.name ?? "" };
  }

  /** Forgets the token and anything still queued (the phone's token list keeps the revoke). */
  async forget() {
    this.token = null;
    this.state = null;
    await this.kv.set(TOKEN, "");
    await this.kv.set(WIDGET_KEY, "").catch(() => {});
    await this.withOutboxLock(() => this.saveOutbox([]));
  }

  private async request(
    method: string,
    path: string,
    body?: BodyInit,
    contentType = "application/json",
    timeoutMs = contentType === "audio/wav" ? UPLOAD_TIMEOUT_MS : JSON_TIMEOUT_MS,
  ) {
    if (!this.token) throw new Unpaired("not paired");
    const res = await this.fetchWithTimeout(
      `${this.base}${path}`,
      {
        method,
        headers: { Authorization: `Bearer ${this.token}`, "Content-Type": contentType },
        body,
      },
      timeoutMs,
    );
    if (res.status === 401) {
      this.token = null;
      this.state = null;
      await this.kv.set(TOKEN, "").catch(() => {});
      await this.kv.set(WIDGET_KEY, "").catch(() => {});
      throw new Unpaired((await res.json().catch(() => ({ error: "" }))).error || "not paired");
    }
    if (!res.ok) throw new HttpError(res.status, `${method} ${path.split("?")[0]} → ${res.status} ${await res.text()}`);
    return res;
  }

  async loadState(): Promise<State> {
    const res = await this.request("GET", "/api/glasses/state");
    this.state = (await res.json()) as State;
    return this.state;
  }

  /** The children gestures can log for: active and born. */
  get loggable(): Child[] {
    return (this.state?.children ?? []).filter((c) => !c.expected);
  }

  newEvent(type: string, fields: Record<string, string | number>, surface: "glasses" | "ring", baby: string, supersedes?: string): LogEvent {
    const now = new Date().toISOString();
    return {
      id: crypto.randomUUID(), household_id: this.state!.household.id, baby_id: baby, type, fields,
      occurred_at: now, logged_at: now, logged_by: this.state!.me.id,
      provenance: { surface, input: "gesture" }, supersedes: supersedes ?? null,
    };
  }

  // ---- outbox: everything is queued first, so a lost connection never loses an entry

  private async outbox(): Promise<Pending[]> {
    try {
      return JSON.parse((await this.kv.get(OUTBOX)) || "[]");
    } catch {
      return [];
    }
  }

  private async saveOutbox(items: Pending[]) {
    await this.kv.set(OUTBOX, JSON.stringify(items));
  }

  async enqueueEvent(row: LogEvent) {
    await this.withOutboxLock(async () => {
      await this.saveOutbox([...(await this.outbox()), { kind: "event", row }]);
    });
  }

  /** `baby`: the focused child (several children only); a name in the speech wins on the phone. */
  async enqueueCapture(wavBytes: Uint8Array, attachTo: string | null, surface: "glasses" | "ring", baby?: string | null) {
    const id = crypto.randomUUID();
    const row: Extract<Pending, { kind: "capture" }>["row"] = {
      id, household_id: this.state!.household.id, surface, captured_at: new Date().toISOString(), attach_to: attachTo,
    };
    if (baby && this.state!.children.length > 1) row.baby_id = baby;
    let bin = "";
    for (let i = 0; i < wavBytes.length; i += 0x8000) bin += String.fromCharCode(...wavBytes.subarray(i, i + 0x8000));
    const audio = btoa(bin);
    await this.withOutboxLock(async () => {
      await this.saveOutbox([...(await this.outbox()), { kind: "capture", row, audio }]);
    });
    return id;
  }

  /**
   * Sends what it can and keeps the rest. Events the server refuses (a malformed or stale entry)
   * are dropped, not retried forever; entries queued for another household (before re-pairing)
   * too. Returns the number still queued.
   */
  async flush(): Promise<number> {
    return this.withFlushLock(async () => {
      const household = this.state?.household.id;
      if (!household) return (await this.withOutboxLock(() => this.outbox())).length;
      const snapshot = await this.withOutboxLock(() => this.outbox());
      const removeIds = new Set<string>();
      const items: Pending[] = [];
      for (const p of snapshot) {
        if (p.row.household_id === household) items.push(p);
        else removeIds.add(p.row.id);
      }

      const commitRemovals = () =>
        this.withOutboxLock(async () => {
          const current = await this.outbox();
          if (removeIds.size === 0) return current.length;
          const next = current.filter((p) => !removeIds.has(p.row.id));
          await this.saveOutbox(next);
          return next.length;
        });

      const events = items.filter((p): p is Extract<Pending, { kind: "event" }> => p.kind === "event");
      for (let i = 0; i < events.length; i += BATCH) {
        const batch = events.slice(i, i + BATCH);
        try {
          const res = await this.request("POST", "/api/glasses/events", JSON.stringify({ events: batch.map((p) => p.row) }));
          const j = (await res.json()) as { rejected: { id: string; error: string }[] };
          for (const r of j.rejected) console.warn(`[outbox] dropped ${r.id}: ${r.error}`);
          for (const p of batch) removeIds.add(p.row.id);
        } catch (e) {
          if (e instanceof Unpaired) {
            await commitRemovals();
            throw e;
          }
          console.warn("[outbox] kept for retry:", (e as Error).message);
        }
      }
      for (const item of items) {
        if (item.kind !== "capture") continue;
        const r = item.row;
        const q = new URLSearchParams({ id: r.id, surface: r.surface, captured_at: r.captured_at });
        if (r.attach_to) q.set("attach_to", r.attach_to);
        if (r.baby_id) q.set("baby_id", r.baby_id);
        try {
          const bytes = Uint8Array.from(atob(item.audio), (c) => c.charCodeAt(0));
          await this.request("POST", `/api/glasses/captures?${q}`, bytes, "audio/wav");
          removeIds.add(r.id);
        } catch (e) {
          if (e instanceof Unpaired) {
            await commitRemovals();
            throw e;
          }
          if (isPermanentCaptureError(e)) {
            console.warn(`[outbox] dropped capture ${r.id}:`, (e as Error).message);
            removeIds.add(r.id);
          } else {
            console.warn("[outbox] kept for retry:", (e as Error).message);
          }
        }
      }
      return commitRemovals();
    });
  }

  /** Queued events, shown on the HUD before they reach the server. */
  async queued(): Promise<LogEvent[]> {
    return (await this.outbox()).filter((p): p is Extract<Pending, { kind: "event" }> => p.kind === "event").map((p) => p.row);
  }
}
