// FitLoop admin access checks, multi-store revenue/metric enrichment, and query bounds (worker/admin.ts).
import { describe, expect, it } from "vitest";
import {
  AdminError,
  enrichOverview,
  getAdminOverview,
  getAdminUserDetail,
  getAdminUsers,
  isAdmin,
  LIST_PRICES_USD,
  parseDays,
  parseLimit,
  requireAdmin,
  type AdminOverviewRaw,
} from "../src/worker/admin.ts";
import type { Db } from "../src/worker/store.ts";

const ADMIN_ID = "11111111-1111-4111-8111-111111111111";
const USER_ID = "22222222-2222-4222-8222-222222222222";

function fakeDb(opts: { admins?: string[]; rpcData?: Record<string, unknown>; tableError?: boolean } = {}) {
  const admins = new Set(opts.admins ?? []);
  const calls: Array<{ fn: string; args: object }> = [];
  const db = {
    from(table: string) {
      let filterVal: unknown;
      return {
        select() { return this; },
        eq(_k: string, v: unknown) { filterVal = v; return this; },
        async maybeSingle() {
          if (opts.tableError) return { data: null, error: { message: "relation admins does not exist" } };
          if (table === "admins" && admins.has(String(filterVal))) return { data: { user_id: filterVal }, error: null };
          return { data: null, error: null };
        },
      };
    },
    async rpc(fn: string, args: object) {
      calls.push({ fn, args });
      return { data: opts.rpcData?.[fn] ?? null, error: null };
    },
  };
  return { db: db as unknown as Db, calls };
}

function sampleRawOverview(overrides: Partial<AdminOverviewRaw> = {}): AdminOverviewRaw {
  return {
    generated_at: "2026-12-30T23:30:00Z",
    window_days: 30,
    users: { total: 40, new_7d: 6, new_30d: 16, dau: 8, wau: 16, mau: 32, returning_30d: 14, admins: 1 },
    monetization: {
      paying_users: 6,
      pro_users: 8,
      stripe: { active_annual: 2, active_lifetime: 1, customers: 4 },
      app_store: { active_annual: 1, active_lifetime: 1, sandbox_active: 3, revoked: 1 },
      play: { active_annual: 1, active_lifetime: 0, revoked: 0 },
      grants: { active: 2, total: 3 },
      billing_events_30d: 9,
      recent_billing_events: [],
    },
    plans: { total_versions: 75, versions_30d: 20, users_with_plan: 30 },
    checkins: {
      total: 1200,
      last_7d: 210,
      last_30d: 640,
      users_30d: 20,
      by_kind_30d: [{ kind: "set", count: 400 }, { kind: "meal", count: 240 }],
      by_status_30d: [{ status: "done", count: 580 }, { status: "skipped", count: 60 }],
      by_source_30d: [{ source: "phone", count: 440 }, { source: "glasses", count: 200 }],
    },
    feedback: { total: 50, open: 10, addressed: 40, created_30d: 15, addressed_30d: 12 },
    vitals: { total: 300, last_30d: 120, users_with_vitals: 18, by_source: [], top_metrics: [] },
    photos: { total: 24, last_30d: 8, users_with_photos: 6 },
    devices: {
      glasses_total: 10,
      glasses_active_30d: 6,
      users_with_glasses: 9,
      agent_tokens_total: 15,
      agent_tokens_active_30d: 11,
      users_with_agent_tokens: 12,
      pairings_30d: 4,
      live_hr_users_30d: 5,
    },
    funnel: {
      total_users: 40,
      with_profile: 36,
      with_plan: 30,
      with_checkin: 24,
      with_feedback_or_vitals: 20,
      with_glasses_or_token: 16,
      pro_users: 8,
    },
    daily: [],
    ...overrides,
  };
}

describe("fitloop admin", () => {
  it("checks admin table and fails closed on errors", async () => {
    const { db } = fakeDb({ admins: [ADMIN_ID] });
    expect(await isAdmin(db, ADMIN_ID)).toBe(true);
    expect(await isAdmin(db, USER_ID)).toBe(false);

    const broken = fakeDb({ tableError: true });
    expect(await isAdmin(broken.db, ADMIN_ID)).toBe(false);
  });

  it("enforces requireAdmin: allows session admins, rejects device tokens (401) and non-admins (403)", async () => {
    const { db } = fakeDb({ admins: [ADMIN_ID] });
    await expect(requireAdmin(db, { userId: ADMIN_ID, via: "session" })).resolves.toBeUndefined();
    await expect(requireAdmin(db, { userId: ADMIN_ID, via: "device" })).rejects.toMatchObject({ status: 401 });
    await expect(requireAdmin(db, { userId: USER_ID, via: "session" })).rejects.toMatchObject({ status: 403 });
  });

  it("computes multi-store revenue, conversion, stickiness, and training ratios accurately", () => {
    const ov = enrichOverview(sampleRawOverview());
    // Annual paid: 2 Stripe + 1 App Store + 1 Play = 4 * 19.99 = 79.96
    expect(ov.derived.est_arr_usd).toBe(79.96);
    expect(ov.derived.est_mrr_usd).toBe(6.66);
    // Lifetime paid: 1 Stripe + 1 App Store + 0 Play = 2 * 39.99 = 79.98
    expect(ov.derived.est_lifetime_gross_usd).toBe(79.98);
    expect(ov.derived.conversion_pct).toBe(15);
    expect(ov.derived.pro_share_pct).toBe(20);
    expect(ov.derived.stickiness_pct).toBe(25);
    expect(ov.derived.wau_mau_pct).toBe(50);
    expect(ov.derived.feedback_response_rate_pct).toBe(80);
    expect(ov.derived.avg_versions_per_user).toBe(2.5);
    expect(ov.derived.avg_checkins_per_active_user_30d).toBe(32);
    expect(ov.derived.list_prices_usd).toEqual(LIST_PRICES_USD);
  });

  it("handles zero activity without NaN", () => {
    const zero = sampleRawOverview({
      users: { total: 0, new_7d: 0, new_30d: 0, dau: 0, wau: 0, mau: 0, returning_30d: 0, admins: 0 },
      monetization: {
        paying_users: 0,
        pro_users: 0,
        stripe: { active_annual: 0, active_lifetime: 0, customers: 0 },
        app_store: { active_annual: 0, active_lifetime: 0, sandbox_active: 0, revoked: 0 },
        play: { active_annual: 0, active_lifetime: 0, revoked: 0 },
        grants: { active: 0, total: 0 },
        billing_events_30d: 0,
        recent_billing_events: [],
      },
      plans: { total_versions: 0, versions_30d: 0, users_with_plan: 0 },
      checkins: { total: 0, last_7d: 0, last_30d: 0, users_30d: 0, by_kind_30d: [], by_status_30d: [], by_source_30d: [] },
      feedback: { total: 0, open: 0, addressed: 0, created_30d: 0, addressed_30d: 0 },
    });
    const d = enrichOverview(zero).derived;
    expect(d.conversion_pct).toBe(0);
    expect(d.stickiness_pct).toBe(0);
    expect(d.feedback_response_rate_pct).toBe(0);
    expect(d.avg_versions_per_user).toBe(0);
    expect(d.avg_checkins_per_active_user_30d).toBe(0);
  });

  it("clamps query parameters safely", () => {
    expect(parseDays(null)).toBe(30);
    expect(parseDays("2")).toBe(7);
    expect(parseDays("999")).toBe(365);
    expect(parseLimit(null)).toBe(500);
    expect(parseLimit("0")).toBe(1);
    expect(parseLimit("9000")).toBe(2000);
  });

  it("validates UUIDs and maps RPC calls properly", async () => {
    const raw = sampleRawOverview();
    const { db, calls } = fakeDb({
      rpcData: {
        admin_overview: raw,
        admin_users: [{ user_id: ADMIN_ID }],
        admin_user_detail: null,
      },
    });
    const ov = await getAdminOverview(db, 14);
    expect(ov.derived.est_arr_usd).toBe(79.96);
    expect(calls[0]).toEqual({ fn: "admin_overview", args: { p_days: 14 } });

    const users = await getAdminUsers(db, 100);
    expect(users).toHaveLength(1);
    expect(calls[1]).toEqual({ fn: "admin_users", args: { p_limit: 100 } });

    await expect(getAdminUserDetail(db, "bad-id")).rejects.toThrow(AdminError);
    await expect(getAdminUserDetail(db, "bad-id")).rejects.toMatchObject({ status: 400 });
    await expect(getAdminUserDetail(db, USER_ID)).rejects.toMatchObject({ status: 404 });
  });
});
