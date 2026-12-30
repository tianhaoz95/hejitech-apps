import { describe, expect, it } from "vitest";
import {
  enrichOverview,
  getAdminUserDetail,
  isAdmin,
  LIST_PRICES_USD,
  requireAdmin,
  type HeadwayAdminOverviewRaw,
  type HeadwayRuntimeHealth,
} from "../src/worker/admin.ts";
import type { Db } from "../src/worker/store.ts";

function makeDb(opts: { adminIds?: string[]; rpcResult?: Record<string, unknown> } = {}): Db {
  const adminSet = new Set(opts.adminIds ?? []);
  return {
    from: (table: string) => ({
      select: () => ({
        eq: (_col: string, val: string) => ({
          maybeSingle: async () => {
            if (table === "admins") return { data: adminSet.has(val) ? { user_id: val } : null, error: null };
            throw new Error(`unexpected table ${table}`);
          },
        }),
      }),
    }),
    rpc: async (name: string) => ({ data: opts.rpcResult?.[name] ?? null, error: null }),
  } as unknown as Db;
}

const sampleRaw: HeadwayAdminOverviewRaw = {
  generated_at: "2026-12-30T12:00:00.000Z",
  window_days: 30,
  users: { total: 40, dau: 8, wau: 16, mau: 32, new_7d: 6, new_prev_7d: 4, new_30d: 20, new_prev_30d: 10, admins: 1 },
  monetization: {
    paying_pro: 5,
    stripe_annual: 1,
    stripe_lifetime: 1,
    app_store_annual: 1,
    app_store_lifetime: 1,
    play_annual: 1,
    play_lifetime: 0,
    active_grants: 2,
    lapsed_paid: 1,
    sandbox_active: 1,
    billing_customers: 4,
  },
  surfaces: {
    profiles_total: 35,
    users_with_glasses: 10,
    glasses_total: 12,
    glasses_active_30d: 9,
    users_with_push: 28,
    push_ios_prod: 20,
    push_ios_sandbox: 2,
    push_android: 8,
    users_with_tokens: 5,
    tokens_total: 6,
    tokens_active_30d: 4,
    activity_tokens_total: 14,
    users_with_live_activities: 11,
  },
  engagement: {
    tracked_trips_now: 3,
    notifications_window: 400,
    notifications_24h: 22,
    notifications_total: 1500,
    eta_shares_total: 18,
    eta_shares_active: 2,
    family_groups: 4,
    family_members: 10,
    family_invites_pending: 1,
    agent_edit_enabled: 3,
    agent_changes_total: 9,
    agent_changes_undone: 1,
    pairing_codes_used: 15,
  },
  funnel: { total_users: 40, configured_commute: 35, enabled_push: 28, paired_glasses_or_agent: 12, paying_pro: 5 },
  realtime_row: { fetched_at: "2026-12-30T11:59:00.000Z", error: null },
  top_corridors: [],
  daily_series: [],
  recent_billing_events: [],
  pro_grants: [],
};

const sampleRuntime: HeadwayRuntimeHealth = {
  realtime_configured: true,
  realtime_live: true,
  realtime_fetched_at: Date.parse("2026-12-30T11:59:00.000Z"),
  realtime_trips: 42,
  realtime_alerts: 1,
  realtime_error: null,
  timetable_version: "2026-10",
  timetable_valid_until: "2027-04-01",
  timetable_days_left: 92,
  weather_cells: 29,
  weather_cells_total: 29,
  weather_alerts: 0,
};

describe("headway admin guards & KPIs", () => {
  it("enforces session + headway.admins membership", async () => {
    const db = makeDb({ adminIds: ["00000000-0000-4000-8000-000000000001"] });
    expect(await isAdmin(db, "00000000-0000-4000-8000-000000000001")).toBe(true);
    expect(await isAdmin(db, "00000000-0000-4000-8000-000000000002")).toBe(false);
    await expect(requireAdmin(db, null)).rejects.toMatchObject({ status: 401 });
    await expect(requireAdmin(db, { userId: "00000000-0000-4000-8000-000000000001", via: "device" })).rejects.toMatchObject({ status: 401 });
    await expect(requireAdmin(db, { userId: "00000000-0000-4000-8000-000000000002", via: "session" })).rejects.toMatchObject({ status: 403 });
    expect(await requireAdmin(db, { userId: "00000000-0000-4000-8000-000000000001", via: "session" })).toBe("00000000-0000-4000-8000-000000000001");
  });

  it("validates UUID on user detail", async () => {
    const db = makeDb({ rpcResult: { admin_user_detail: { user: null } } });
    await expect(getAdminUserDetail(db, "bad")).rejects.toMatchObject({ status: 400 });
    await expect(getAdminUserDetail(db, "00000000-0000-4000-8000-000000000099")).rejects.toMatchObject({ status: 404 });
  });

  it("computes stickiness, conversion, deltas, and 3-store revenue estimates", () => {
    const ov = enrichOverview(sampleRaw, sampleRuntime);
    expect(ov.derived.dau_mau_pct).toBe(25);
    expect(ov.derived.wau_mau_pct).toBe(50);
    expect(ov.derived.paid_conversion_total_pct).toBe(12.5);
    expect(ov.derived.new_7d_delta_pct).toBe(50);
    expect(ov.derived.new_30d_delta_pct).toBe(100);
    expect(ov.derived.revenue_estimate.est_arr_usd).toBe(Math.round(3 * LIST_PRICES_USD.annual * 100) / 100);
    expect(ov.derived.revenue_estimate.est_lifetime_gross_usd).toBe(Math.round(2 * LIST_PRICES_USD.lifetime * 100) / 100);
  });
});
