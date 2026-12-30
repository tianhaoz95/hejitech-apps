import { describe, expect, it } from "vitest";
import {
  enrichOverview,
  getAdminUserDetail,
  isAdmin,
  LIST_PRICES_USD,
  requireAdmin,
  type G2DigestAdminOverviewRaw,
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

const sampleRaw: G2DigestAdminOverviewRaw = {
  generated_at: "2026-12-30T12:00:00.000Z",
  window_days: 30,
  users: { total: 25, dau: 5, wau: 10, mau: 20, new_7d: 4, new_prev_7d: 2, new_30d: 12, new_prev_30d: 8, admins: 1 },
  monetization: {
    paying_pro: 4,
    stripe_annual: 1,
    stripe_lifetime: 1,
    app_store_annual: 1,
    app_store_lifetime: 0,
    play_annual: 0,
    play_lifetime: 1,
    active_grants: 2,
    lapsed_paid: 1,
    sandbox_active: 0,
    billing_customers: 3,
  },
  content: {
    editions_total: 100,
    editions_window: 30,
    editions_published: 95,
    editions_draft: 3,
    editions_scheduled: 2,
    cards_total: 800,
    audio_sec_total: 36_000,
    briefs_total: 22,
    bookmarks_total: 45,
    shares_total: 12,
    shares_active: 8,
    signals_total: 600,
    signals_window: 180,
  },
  pipeline: {
    runs_total: 200,
    runs_window: 50,
    runs_ok: 180,
    runs_error: 20,
    runs_window_ok: 45,
    runs_window_error: 5,
    publish_runs: 110,
    validate_runs: 90,
  },
  storage: { audio_bytes: 50 * 1024 * 1024, audio_files: 300, users_with_audio: 15 },
  surfaces: {
    users_with_glasses: 12,
    glasses_total: 14,
    glasses_active_30d: 10,
    feeds_total: 6,
    feeds_active_30d: 5,
    users_with_tokens: 18,
    tokens_total: 22,
    tokens_active_30d: 16,
    push_ios_prod: 11,
    push_ios_sandbox: 1,
    push_android: 4,
  },
  funnel: { total_users: 25, configured_brief: 22, published_edition: 18, paired_surface: 15, paying_pro: 4 },
  daily_series: [],
  build_agents: [],
  signal_mix: [],
  languages: [],
  guide_versions: [],
  failed_builds: [],
  top_storage: [],
  recent_billing_events: [],
  pro_grants: [],
};

describe("g2digest admin guards & KPIs", () => {
  it("enforces session + g2digest.admins membership", async () => {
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

  it("computes stickiness, build pass rates, averages, and 3-store revenue estimates", () => {
    const ov = enrichOverview(sampleRaw);
    expect(ov.derived.dau_mau_pct).toBe(25);
    expect(ov.derived.paid_conversion_total_pct).toBe(16);
    expect(ov.derived.build_success_rate_pct).toBe(90);
    expect(ov.derived.build_window_success_rate_pct).toBe(90);
    expect(ov.derived.avg_cards_per_edition).toBe(8);
    expect(ov.derived.avg_audio_sec_per_edition).toBe(360);
    expect(ov.derived.revenue_estimate.est_arr_usd).toBe(Math.round(2 * LIST_PRICES_USD.annual * 100) / 100);
    expect(ov.derived.revenue_estimate.est_lifetime_gross_usd).toBe(Math.round(2 * LIST_PRICES_USD.lifetime * 100) / 100);
  });
});
