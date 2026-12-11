// POST /api/review-sign-in (src/worker/review.ts) with stubbed Supabase, and the demo household.
import { afterEach, describe, expect, it, vi } from "vitest";
import { derive, status, validate, type LogEvent } from "@weehours/core";
import { demoRows, resetReviewAccount, reviewSignIn, type ReviewEnv } from "../src/worker/review.ts";
import { sha256 } from "../src/worker/glasses.ts";

// Workers' crypto.subtle.timingSafeEqual isn't in Node: an equal-length byte compare for the tests.
const subtle = crypto.subtle as SubtleCrypto & { timingSafeEqual?: (a: ArrayBufferView, b: ArrayBufferView) => boolean };
subtle.timingSafeEqual ??= (a, b) => Buffer.compare(Buffer.from(a.buffer, a.byteOffset, a.byteLength), Buffer.from(b.buffer, b.byteOffset, b.byteLength)) === 0;

function kv() {
  const m = new Map<string, string>();
  return { get: async (k: string) => m.get(k) ?? null, put: async (k: string, v: string) => void m.set(k, v) } as unknown as KVNamespace;
}

async function env(over: Partial<ReviewEnv> = {}): Promise<ReviewEnv> {
  return {
    OAUTH_KV: kv(), SUPABASE_URL: "https://sb.test", SUPABASE_ANON_KEY: "anon", SUPABASE_SERVICE_ROLE_KEY: "service",
    REVIEW_EMAIL: "appreview+weehours@hejitech.com", REVIEW_PASSWORD_SHA256: await sha256("right-password"), ...over,
  };
}

const post = (body: unknown) => new Request("https://x/api/review-sign-in", { method: "POST", body: JSON.stringify(body) });

afterEach(() => vi.unstubAllGlobals());

describe("review sign-in", () => {
  it("doesn't exist without the secrets", async () => {
    const r = await reviewSignIn(await env({ REVIEW_EMAIL: undefined }), post({}), async () => {});
    expect(r.status).toBe(404);
  });

  it("refuses a wrong password and throttles", async () => {
    const e = await env();
    let resets = 0;
    for (let i = 0; i < 10; i++) {
      expect((await reviewSignIn(e, post({ email: e.REVIEW_EMAIL, password: "nope" }), async () => void resets++)).status).toBe(401);
    }
    expect((await reviewSignIn(e, post({ email: e.REVIEW_EMAIL, password: "right-password" }), async () => void resets++)).status).toBe(429);
    expect(resets).toBe(0);
  });

  it("resets the account and returns a Supabase session", async () => {
    const calls: string[] = [];
    vi.stubGlobal("fetch", async (url: string) => {
      calls.push(url);
      if (url.endsWith("/auth/v1/admin/generate_link")) return Response.json({ id: "u1", hashed_token: "h", verification_type: "magiclink" });
      if (url.endsWith("/auth/v1/verify")) return Response.json({ access_token: "a", refresh_token: "r", expires_in: 3600, user: { id: "u1" } });
      return new Response("", { status: 500 });
    });
    const reset: string[] = [];
    const r = await reviewSignIn(await env(), post({ email: " AppReview+WeeHours@hejitech.com ", password: "right-password" }), async (id) => void reset.push(id));
    expect(r.status).toBe(200);
    expect((r.body as { access_token: string }).access_token).toBe("a");
    expect(reset).toEqual(["u1"]);
    expect(calls.map((c) => c.replace("https://sb.test", ""))).toEqual(["/auth/v1/admin/generate_link", "/auth/v1/verify"]);
  });
});

describe("demo household", () => {
  const now = Date.parse("2026-12-11T20:00:00Z");
  const rows = demoRows("u1", now);

  it("holds only valid entries for the demo child", () => {
    for (const e of rows.events) {
      expect(validate(e.type, e.fields, rows.household.settings.categories as string[])).toBeNull();
      expect(e.baby_id).toBe(rows.baby.id);
      expect(e.household_id).toBe(rows.household.id);
    }
  });

  it("shows something on every Now card", () => {
    const events = rows.events.map((e, i) => ({ ...e, seq: i + 1 })) as unknown as LogEvent[];
    const s = status(derive(events, rows.baby.id));
    expect(s).toBeTruthy();
    expect(rows.events.filter((e) => e.type === "diaper").length).toBeGreaterThan(0);
    expect(rows.events.some((e) => e.type.startsWith("feed."))).toBe(true);
    expect(rows.events.some((e) => e.type === "sleep.start")).toBe(true);
  });

  it("deletes the old household and seeds a new one", async () => {
    const ops: string[] = [];
    const db = {
      from: (table: string) => ({
        select: () => ({ eq: () => ({ maybeSingle: async () => ({ data: table === "members" ? { household_id: "old" } : null }) }) }),
        delete: () => ({ eq: async (col: string, v: string) => (ops.push(`delete ${table} ${col}=${v}`), { error: null }) }),
        insert: async () => (ops.push(`insert ${table}`), { error: null }),
      }),
    };
    const removed: string[] = [];
    await resetReviewAccount(db as never, "u1", async (p) => void removed.push(p), now);
    expect(removed).toEqual(["old/photos", "old"]);
    expect(ops).toEqual([
      "delete households id=old", "delete members user_id=u1", "delete invites created_by=u1", "delete access_tokens user_id=u1",
      "insert households", "insert babies", "insert members", "insert entitlements", "insert events",
    ]);
  });
});
