// Waypack admin access checks, revenue/metric enrichment, and parameter parsing (lib/admin.ts).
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
} from "../src/lib/admin.js";
import type { Db } from "../src/lib/db.js";

const ADMIN_ID = "11111111-1111-4111-8111-111111111111";
const USER_ID = "22222222-2222-4222-8222-222222222222";

function fakeDb(opts: { admins?: string[]; rpcResult?: Record<string, unknown>; throwOnAdmins?: boolean } = {}) {
  const admins = new Set(opts.admins ?? []);
  const calls: Array<{ fn: string; args: object }> = [];
  const db = {
    async one<T>(table: string, query: string): Promise<T | null> {
      if (table === "admins") {
        if (opts.throwOnAdmins) throw new Error("relation admins does not exist");
        const m = query.match(/user_id=eq\.([^&]+)/);
        const id = m ? decodeURIComponent(m[1]) : "";
        return (admins.has(id) ? { user_id: id } : null) as T | null;
      }
      return null;
    },
    async rpc<T>(fn: string, args: object): Promise<T> {
      calls.push({ fn, args });
      return (opts.rpcResult?.[fn] ?? null) as T;
    },
  };
  return { db: db as unknown as Db, calls };
}

function sampleRawOverview(overrides: Partial<AdminOverviewRaw> = {}): AdminOverviewRaw {
  return {
    generated_at: "2026-12-30T22:00:00Z",
    window_days: 30,
    users: { total: 20, new_7d: 3, new_30d: 8, dau: 4, wau: 10, mau: 16, returning_30d: 8, admins: 1 },
    monetization: {
      paying_users: 5,
      pro_users: 7,
      stripe: { active_annual: 2, active_lifetime: 1, customers: 4, active_subscriptions: 2, expired_or_inactive: 1 },
      app_store: { active_annual: 1, active_lifetime: 1, sandbox_active: 2, revoked: 0 },
      manual: { active_annual: 1, active_lifetime: 0 },
      grants: { active: 1, total: 2 },
      billing_events_30d: 6,
      recent_billing_events: [],
    },
    trips: { total: 40, active_upcoming: 18, past: 22, deleted: 5, ready: 38, processing: 1, failed: 1, created_30d: 12 },
    versions: { total: 100, created_30d: 25, bundle_bytes: 52_428_800 },
    previews: { total: 12, active: 3, published: 8, bytes: 2_000_000 },
    shares: { live: 6, revoked: 2, total_remixes: 14 },
    companions: { members: 9, trips_with_companions: 5, active_invites: 2 },
    gallery: { published: 8, draft: 3, hidden: 1, moderated: 0, total_remixes: 31, open_reports: 1, total_reports: 2, blocks: 0 },
    open_report_queue: [],
    top_templates: [],
    planning: { bookings_total: 42, bookings_booked: 28, bookings_held: 6, price_snapshots: 19 },
    agents: { active_tokens: 11, revoked_tokens: 2, tokens_used_30d: 7, users_with_tokens: 8, uploads_30d: 30, uploads_failed_30d: 1 },
    maps: { ready_extracts: 12, failed_extracts: 0, tiles_bytes: 120_000_000 },
    funnel: { total_users: 20, with_trip: 15, with_published_version: 14, with_api_token: 8, with_share_or_gallery: 6, pro_users: 7 },
    daily: [],
    ...overrides,
  };
}

describe("waypack admin", () => {
  it("checks admin membership and degrades safely if the table is unavailable", async () => {
    const { db } = fakeDb({ admins: [ADMIN_ID] });
    expect(await isAdmin(db, ADMIN_ID)).toBe(true);
    expect(await isAdmin(db, USER_ID)).toBe(false);

    const broken = fakeDb({ throwOnAdmins: true });
    expect(await isAdmin(broken.db, ADMIN_ID)).toBe(false);
  });

  it("enforces requireAdmin: allows cookie/bearer admins, rejects non-admins (403) and API tokens (401)", async () => {
    const { db } = fakeDb({ admins: [ADMIN_ID] });
    await expect(requireAdmin(db, { userId: ADMIN_ID, via: "cookie" })).resolves.toBeUndefined();
    await expect(requireAdmin(db, { userId: ADMIN_ID, via: "bearer" })).resolves.toBeUndefined();
    await expect(requireAdmin(db, { userId: ADMIN_ID, via: "api_token" })).rejects.toMatchObject({ status: 401 });
    await expect(requireAdmin(db, { userId: USER_ID, via: "cookie" })).rejects.toMatchObject({ status: 403 });
  });

  it("computes revenue, conversion, stickiness, and trip ratios accurately (ignoring sandbox/grants in ARR)", () => {
    const enriched = enrichOverview(sampleRawOverview());
    // 2 Stripe annual + 1 App Store annual = 3 * 14.99 = 44.97
    expect(enriched.derived.est_arr_usd).toBe(44.97);
    expect(enriched.derived.est_mrr_usd).toBe(3.75);
    // 1 Stripe lifetime + 1 App Store lifetime = 2 * 39.99 = 79.98
    expect(enriched.derived.est_lifetime_gross_usd).toBe(79.98);
    expect(enriched.derived.conversion_pct).toBe(25);
    expect(enriched.derived.pro_share_pct).toBe(35);
    expect(enriched.derived.stickiness_pct).toBe(25);
    expect(enriched.derived.wau_mau_pct).toBe(62.5);
    expect(enriched.derived.avg_trips_per_user).toBe(2);
    expect(enriched.derived.avg_versions_per_trip).toBe(2.5);
    expect(enriched.derived.list_prices_usd).toEqual(LIST_PRICES_USD);
  });

  it("handles zero users and zero trips without NaN or Infinity", () => {
    const zero = sampleRawOverview({
      users: { total: 0, new_7d: 0, new_30d: 0, dau: 0, wau: 0, mau: 0, returning_30d: 0, admins: 0 },
      monetization: {
        paying_users: 0,
        pro_users: 0,
        stripe: { active_annual: 0, active_lifetime: 0, customers: 0, active_subscriptions: 0, expired_or_inactive: 0 },
        app_store: { active_annual: 0, active_lifetime: 0, sandbox_active: 0, revoked: 0 },
        manual: { active_annual: 0, active_lifetime: 0 },
        grants: { active: 0, total: 0 },
        billing_events_30d: 0,
        recent_billing_events: [],
      },
      trips: { total: 0, active_upcoming: 0, past: 0, deleted: 0, ready: 0, processing: 0, failed: 0, created_30d: 0 },
      versions: { total: 0, created_30d: 0, bundle_bytes: 0 },
    });
    const d = enrichOverview(zero).derived;
    expect(d.conversion_pct).toBe(0);
    expect(d.stickiness_pct).toBe(0);
    expect(d.avg_trips_per_user).toBe(0);
    expect(d.avg_versions_per_trip).toBe(0);
  });

  it("clamps query parameters safely", () => {
    expect(parseDays(null)).toBe(30);
    expect(parseDays("abc")).toBe(30);
    expect(parseDays("2")).toBe(7);
    expect(parseDays("999")).toBe(365);
    expect(parseDays("90")).toBe(90);

    expect(parseLimit(null)).toBe(500);
    expect(parseLimit("0")).toBe(1);
    expect(parseLimit("5000")).toBe(2000);
    expect(parseLimit("250")).toBe(250);
  });

  it("validates UUIDs and maps RPC calls properly", async () => {
    const raw = sampleRawOverview();
    const { db, calls } = fakeDb({
      rpcResult: {
        admin_overview: raw,
        admin_users: [{ user_id: ADMIN_ID }],
        admin_user_detail: null,
      },
    });

    const ov = await getAdminOverview(db, 14);
    expect(ov.derived.est_arr_usd).toBe(44.97);
    expect(calls[0]).toEqual({ fn: "admin_overview", args: { p_days: 14 } });

    const users = await getAdminUsers(db, 100);
    expect(users).toHaveLength(1);
    expect(calls[1]).toEqual({ fn: "admin_users", args: { p_limit: 100 } });

    await expect(getAdminUserDetail(db, "not-a-uuid")).rejects.toThrow(AdminError);
    await expect(getAdminUserDetail(db, "not-a-uuid")).rejects.toMatchObject({ status: 400 });
    await expect(getAdminUserDetail(db, USER_ID)).rejects.toMatchObject({ status: 404 });
  });
});
