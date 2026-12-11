// Sign-in for store review only (skill heji-review-account). Wee Hours offers no email sign-in to
// people (Apple and Google only, and the shared Supabase project has its Email provider off), but
// Google Play's and App Review's reviewers need a demo account. POST /api/review-sign-in
// { email, password } checks them against this Worker's own secrets (REVIEW_EMAIL,
// REVIEW_PASSWORD_SHA256), resets that one account to the demo household and mints it a normal
// Supabase session (admin magic link → verify; nothing is emailed). Without the secrets the
// endpoint doesn't exist. Set up and rotate: scripts/review_account.sh weehours (repo root).
import { sha256 } from "./glasses.ts";
import type { Db } from "./mcp.ts";

export interface ReviewEnv {
  /** Throttles wrong passwords per IP. */
  OAUTH_KV?: KVNamespace;
  SUPABASE_URL: string;
  SUPABASE_ANON_KEY: string;
  SUPABASE_SERVICE_ROLE_KEY: string;
  /** The store reviewers' demo account's email (Worker secret). */
  REVIEW_EMAIL?: string;
  /** SHA-256 (hex) of its password (Worker secret; the password itself is only in ~/Credentials and the stores). */
  REVIEW_PASSWORD_SHA256?: string;
}

const FAILURES_PER_WINDOW = 10;
const WINDOW_SEC = 600;

export type ReviewResult = { status: number; body: unknown };

/**
 * Checks the demo credentials, runs `reset(userId)` (the demo state) and returns a Supabase
 * session: `{ access_token, refresh_token, expires_in, user, … }`, as `/auth/v1/token` does.
 */
export async function reviewSignIn(env: ReviewEnv, req: Request, reset: (userId: string) => Promise<void>): Promise<ReviewResult> {
  if (!env.REVIEW_EMAIL || !env.REVIEW_PASSWORD_SHA256) return { status: 404, body: { error: "not found" } };
  const ip = req.headers.get("CF-Connecting-IP") ?? "local";
  const key = `reviewfail:${ip}`;
  const failures = Number((await env.OAUTH_KV?.get(key)) ?? 0);
  if (failures >= FAILURES_PER_WINDOW) return { status: 429, body: { error: "too many attempts: wait ten minutes" } };

  const body = (await req.json().catch(() => ({}))) as { email?: unknown; password?: unknown };
  const email = String(body.email ?? "").trim().toLowerCase();
  const given = new TextEncoder().encode(await sha256(String(body.password ?? "")));
  const want = new TextEncoder().encode(env.REVIEW_PASSWORD_SHA256.toLowerCase());
  const ok = email === env.REVIEW_EMAIL.toLowerCase() && given.byteLength === want.byteLength && crypto.subtle.timingSafeEqual(given, want);
  if (!ok) {
    await env.OAUTH_KV?.put(key, String(failures + 1), { expirationTtl: WINDOW_SEC });
    return { status: 401, body: { error: "wrong email or password" } };
  }

  const admin = { apikey: env.SUPABASE_SERVICE_ROLE_KEY, Authorization: `Bearer ${env.SUPABASE_SERVICE_ROLE_KEY}`, "Content-Type": "application/json" };
  const auth = (path: string, init: RequestInit) => fetch(`${env.SUPABASE_URL}/auth/v1/${path}`, init);
  const link = () => auth("admin/generate_link", { method: "POST", headers: admin, body: JSON.stringify({ type: "magiclink", email }) });

  // The account is created on first use: no setup in Supabase, and deleting it is harmless.
  let res = await link();
  if (!res.ok) {
    const created = await auth("admin/users", { method: "POST", headers: admin, body: JSON.stringify({ email, email_confirm: true }) });
    if (!created.ok) return { status: 502, body: { error: `couldn't create the review account: ${await created.text()}` } };
    res = await link();
  }
  if (!res.ok) return { status: 502, body: { error: `couldn't sign in the review account: ${await res.text()}` } };
  const generated = (await res.json()) as {
    id?: string; hashed_token?: string; verification_type?: string;
    properties?: { hashed_token?: string; verification_type?: string };
  };
  const tokenHash = generated.hashed_token ?? generated.properties?.hashed_token;
  // A user made by this link gets a "signup" token, an existing one "magiclink".
  const type = generated.verification_type ?? generated.properties?.verification_type ?? "magiclink";
  if (!generated.id || !tokenHash) return { status: 502, body: { error: "unexpected generate_link response" } };

  await reset(generated.id);

  const session = await auth("verify", {
    method: "POST",
    headers: { apikey: env.SUPABASE_ANON_KEY, "Content-Type": "application/json" },
    body: JSON.stringify({ type, token_hash: tokenHash }),
  });
  if (!session.ok) return { status: 502, body: { error: `couldn't sign in the review account: ${await session.text()}` } };
  return { status: 200, body: await session.json() };
}

export interface DemoRows {
  household: { id: string; name: string; settings: Record<string, unknown> };
  baby: { id: string; household_id: string; name: string; birth_date: string };
  member: { household_id: string; user_id: string; display_name: string };
  entitlement: { household_id: string; trial_started_at: string };
  events: {
    id: string; household_id: string; baby_id: string; type: string; fields: Record<string, string | number | boolean>;
    occurred_at: string; logged_at: string; logged_by: string; provenance: Record<string, string>;
  }[];
}

/** Minutes before now, type, fields: half a day of a three-week-old's log (like the local seed). */
const DEMO_LOG: [number, string, Record<string, string | number | boolean>][] = [
  [720, "feed.bottle.start", { contents: "formula" }],
  [700, "feed.bottle.finish", { consumed_fraction: 0.75 }],
  [650, "diaper", { kind: "wet" }],
  [600, "sleep.start", {}],
  [480, "sleep.end", {}],
  [470, "feed.breast.start", { side: "left" }],
  [455, "feed.breast.switch", { side: "right" }],
  [440, "feed.breast.finish", {}],
  [420, "diaper", { kind: "dirty" }],
  [300, "feed.bottle.start", { contents: "breast_milk" }],
  [285, "feed.bottle.finish", { consumed_fraction: 0.5 }],
  [250, "sleep.start", {}],
  [160, "sleep.end", {}],
  [150, "feed.bottle.single", { consumed_fraction: 1, contents: "formula" }],
  [70, "diaper", { kind: "wet" }],
  [40, "diaper", { kind: "both" }],
];

/** The demo household a review sign-in starts with, timed relative to `now` (fresh ids each time). */
export function demoRows(userId: string, now = Date.now()): DemoRows {
  const householdId = crypto.randomUUID();
  const babyId = crypto.randomUUID();
  const iso = (minutesAgo: number) => new Date(now - minutesAgo * 60_000).toISOString();
  return {
    household: {
      id: householdId,
      name: "Demo household",
      settings: {
        bottle_ml: 120, default_feed: "bottle", categories: ["bottle", "breast", "diaper", "sleep", "growth", "pumping"],
        reminders: { feed_every_minutes: 180, diaper_every_minutes: 240, overdue_margin_minutes: 20, snooze_minutes: 10, adaptive: false },
        night_start: 1260, night_end: 420, caregivers: [],
      },
    },
    baby: { id: babyId, household_id: householdId, name: "Mia", birth_date: new Date(now - 21 * 86_400_000).toISOString().slice(0, 10) },
    member: { household_id: householdId, user_id: userId, display_name: "Alex" },
    // A fresh household trial, so every Pro feature is open to the reviewer.
    entitlement: { household_id: householdId, trial_started_at: iso(0) },
    events: DEMO_LOG.map(([minutesAgo, type, fields]) => ({
      id: crypto.randomUUID(), household_id: householdId, baby_id: babyId, type, fields,
      occurred_at: iso(minutesAgo), logged_at: iso(minutesAgo), logged_by: userId,
      provenance: { surface: "phone", input: "tap" },
    })),
  };
}

/**
 * Deletes everything Wee Hours keeps for the review account (its household with files and rows,
 * its other rows) and seeds the demo household again. Only weehours tables and the weehours bucket.
 */
export async function resetReviewAccount(db: Db, userId: string, removeFolder: (prefix: string) => Promise<void>, now = Date.now()): Promise<void> {
  const { data: member } = await db.from("members").select("household_id").eq("user_id", userId).maybeSingle();
  const old = member?.household_id as string | undefined;
  if (old) {
    await removeFolder(`${old}/photos`).catch(() => {});
    await removeFolder(old).catch(() => {});
    const { error } = await db.from("households").delete().eq("id", old);
    if (error) throw new Error(`reset: ${error.message}`);
  }
  for (const [table, column] of [["members", "user_id"], ["invites", "created_by"], ["access_tokens", "user_id"]] as const) {
    const { error } = await db.from(table).delete().eq(column, userId);
    if (error) throw new Error(`reset: ${error.message}`);
  }
  const rows = demoRows(userId, now);
  for (const [table, value] of [
    ["households", rows.household], ["babies", rows.baby], ["members", rows.member],
    ["entitlements", rows.entitlement], ["events", rows.events],
  ] as const) {
    const { error } = await db.from(table).insert(value as never);
    if (error) throw new Error(`seed ${table}: ${error.message}`);
  }
}

/** Removes the files directly under `prefix` in the weehours bucket (Storage API, service key). */
export function storageFolderRemover(supabaseUrl: string, serviceKey: string, bucket = "weehours") {
  const headers = { apikey: serviceKey, Authorization: `Bearer ${serviceKey}`, "Content-Type": "application/json" };
  return async (prefix: string): Promise<void> => {
    for (let round = 0; round < 20; round++) {
      const res = await fetch(`${supabaseUrl}/storage/v1/object/list/${bucket}`, { method: "POST", headers, body: JSON.stringify({ prefix, limit: 1000 }) });
      if (!res.ok) return;
      const files = ((await res.json()) as { id: string | null; name: string }[]).filter((f) => f.id);
      if (!files.length) return;
      await fetch(`${supabaseUrl}/storage/v1/object/${bucket}`, { method: "DELETE", headers, body: JSON.stringify({ prefixes: files.map((f) => `${prefix}/${f.name}`) }) });
      if (files.length < 1000) return;
    }
  };
}
