import { describe, expect, it } from "vitest";
import {
  enrichOverview,
  enrichUsers,
  getAdminUserDetail,
  isAdmin,
  LIST_PRICES_USD,
  requireAdmin,
  type AdminOverviewRaw,
  type AdminUserRaw,
} from "../src/worker/admin.ts";
import { FREE, PRO_LIMITS } from "../src/worker/plan.ts";
import type { Db } from "../src/worker/store.ts";

function makeDb(opts: { adminIds?: string[]; rpcResult?: Record<string, unknown> } = {}): Db {
  const adminSet = new Set(opts.adminIds ?? []);
  return {
    from: (table: string) => ({
      select: () => ({
        eq: (_col: string, val: string) => ({
          maybeSingle: async () => {
            if (table === "admins") {
              return { data: adminSet.has(val) ? { user_id: val } : null, error: null };
            }
            throw new Error(`unexpected table ${table}`);
          },
        }),
      }),
    }),
    rpc: async (name: string) => ({ data: opts.rpcResult?.[name] ?? null, error: null }),
  } as unknown as Db;
}

const sampleOverview: AdminOverviewRaw = {
  generated_at: "2026-12-30T12:00:00.000Z",
  window_days: 30,
  current_period: "2026-12",
  users: {
    total: 50,
    dau: 10,
    wau: 20,
    mau: 40,
    new_7d: 12,
    new_prev_7d: 8,
    new_30d: 30,
    new_prev_30d: 20,
    admins: 1,
  },
  monetization: {
    paying_pro: 6,
    stripe_annual: 2,
    stripe_lifetime: 1,
    app_store_annual: 2,
    app_store_lifetime: 1,
    active_grants: 2,
    lapsed_paid: 1,
    sandbox_active: 1,
    billing_customers: 5,
  },
  usage: {
    current_month: { period: "2026-12", requests: 10_000, api_requests: 2_500, mcp_requests: 7_500, active_users: 32 },
    prev_month: { period: "2026-11", requests: 8_000, api_requests: 2_000, mcp_requests: 6_000, active_users: 25 },
    all_time_requests: 25_000,
    all_time_api_requests: 7_000,
    all_time_mcp_requests: 18_000,
    monthly_series: [],
  },
  storage: {
    total_bytes: 50 * 1024 * 1024,
    text_bytes: 30 * 1024 * 1024,
    binary_bytes: 19 * 1024 * 1024,
    live_data_bytes: 1 * 1024 * 1024,
    blob_count: 420,
    binary_blob_count: 40,
    live_data_artifacts: 8,
  },
  content: {
    artifacts_total: 125,
    artifacts_link: 40,
    artifacts_private: 85,
    artifacts_forked: 12,
    artifacts_with_tags: 60,
    versions_total: 600,
    versions_window: 210,
    suggestions_total: 40,
    suggestions_open: 4,
    suggestions_accepted: 27,
    suggestions_rejected: 9,
    suggestions_withdrawn: 0,
    comments_total: 90,
    comments_resolved: 60,
    comments_unresolved: 30,
    events_total: 950,
    events_window: 340,
    favorites_total: 55,
  },
  collaboration: {
    shared_artifacts: 15,
    memberships_total: 22,
    invites_total: 18,
    invites_active: 12,
    invite_uses_total: 19,
  },
  surfaces: {
    users_with_tokens: 18,
    tokens_total: 25,
    tokens_active_30d: 19,
    users_with_push: 9,
    push_devices_prod: 8,
    push_devices_sandbox: 2,
    users_with_webhooks: 3,
    webhooks_total: 4,
    webhooks_failing: 1,
    webhooks_paused: 0,
  },
  funnel: {
    total_users: 50,
    created_artifact: 42,
    used_mcp: 31,
    collaborated: 20,
    paying_pro: 6,
  },
  daily_series: [],
  top_agents: [],
  via_mix: [],
  top_artifacts: [],
  failing_webhooks: [],
  recent_billing_events: [],
  pro_grants: [],
};

describe("admin auth guards", () => {
  it("checks folio.admins membership", async () => {
    const db = makeDb({ adminIds: ["00000000-0000-4000-8000-000000000001"] });
    expect(await isAdmin(db, "00000000-0000-4000-8000-000000000001")).toBe(true);
    expect(await isAdmin(db, "00000000-0000-4000-8000-000000000002")).toBe(false);
  });

  it("rejects unauthenticated and non-admin callers with 401 and 403", async () => {
    const db = makeDb({ adminIds: ["00000000-0000-4000-8000-000000000001"] });
    await expect(requireAdmin(db, null)).rejects.toMatchObject({ status: 401, code: "sign_in" });
    await expect(
      requireAdmin(db, { id: "00000000-0000-4000-8000-000000000002", email: "user@example.com" })
    ).rejects.toMatchObject({ status: 403, code: "forbidden" });
    const ok = await requireAdmin(db, { id: "00000000-0000-4000-8000-000000000001", email: "owner@example.com" });
    expect(ok.id).toBe("00000000-0000-4000-8000-000000000001");
  });

  it("validates UUID on user detail lookup", async () => {
    const db = makeDb({ rpcResult: { admin_user_detail: { user: null } } });
    await expect(getAdminUserDetail(db, "not-a-uuid")).rejects.toMatchObject({ status: 400, code: "bad_user_id" });
    await expect(getAdminUserDetail(db, "00000000-0000-4000-8000-000000000099")).rejects.toMatchObject({
      status: 404,
      code: "not_found",
    });
  });
});

describe("admin analytics enrichment", () => {
  it("computes stickiness, conversion, growth deltas, and list-price revenue estimates", () => {
    const enriched = enrichOverview(sampleOverview);
    expect(enriched.derived.dau_mau_pct).toBe(25);
    expect(enriched.derived.wau_mau_pct).toBe(50);
    expect(enriched.derived.paid_conversion_total_pct).toBe(12);
    expect(enriched.derived.paid_conversion_mau_pct).toBe(15);
    expect(enriched.derived.mcp_request_share_pct).toBe(75);
    expect(enriched.derived.new_7d_delta_pct).toBe(50);
    expect(enriched.derived.new_30d_delta_pct).toBe(50);
    expect(enriched.derived.requests_mom_pct).toBe(25);
    expect(enriched.derived.suggestion_accept_rate_pct).toBe(75);
    expect(enriched.derived.avg_artifacts_per_user).toBe(2.5);
    expect(enriched.derived.revenue_estimate.est_arr_usd).toBe(Math.round(4 * LIST_PRICES_USD.annual * 100) / 100);
    expect(enriched.derived.revenue_estimate.est_lifetime_gross_usd).toBe(Math.round(2 * LIST_PRICES_USD.lifetime * 100) / 100);
    expect(enriched.limits).toEqual({ free: FREE, pro: PRO_LIMITS });
  });

  it("handles zero denominators without NaN", () => {
    const empty: AdminOverviewRaw = {
      ...sampleOverview,
      users: { total: 0, dau: 0, wau: 0, mau: 0, new_7d: 0, new_prev_7d: 0, new_30d: 0, new_prev_30d: 0, admins: 0 },
      monetization: {
        paying_pro: 0,
        stripe_annual: 0,
        stripe_lifetime: 0,
        app_store_annual: 0,
        app_store_lifetime: 0,
        active_grants: 0,
        lapsed_paid: 0,
        sandbox_active: 0,
        billing_customers: 0,
      },
      usage: {
        current_month: { period: "2026-12", requests: 0, api_requests: 0, mcp_requests: 0, active_users: 0 },
        prev_month: { period: "2026-11", requests: 0, api_requests: 0, mcp_requests: 0, active_users: 0 },
        all_time_requests: 0,
        all_time_api_requests: 0,
        all_time_mcp_requests: 0,
        monthly_series: [],
      },
      content: { ...sampleOverview.content, artifacts_total: 0, suggestions_accepted: 0, suggestions_rejected: 0 },
    };
    const enriched = enrichOverview(empty);
    expect(enriched.derived.dau_mau_pct).toBeNull();
    expect(enriched.derived.paid_conversion_total_pct).toBeNull();
    expect(enriched.derived.requests_mom_pct).toBeNull();
    expect(enriched.derived.suggestion_accept_rate_pct).toBeNull();
    expect(enriched.derived.avg_artifacts_per_user).toBe(0);
  });

  it("computes per-user plan utilization and flags free accounts near limits", () => {
    const baseUser: AdminUserRaw = {
      user_id: "00000000-0000-4000-8000-000000000010",
      email: "free-heavy@example.com",
      provider: "google",
      auth_created_at: "2026-11-01T00:00:00Z",
      last_sign_in_at: "2026-12-30T00:00:00Z",
      first_seen_at: "2026-11-20T00:00:00Z",
      last_active_at: "2026-12-30T00:00:00Z",
      is_admin: false,
      plan: { pro: false, source: null, tier: null, environment: null, until: null, had_purchase: false, grant_note: null },
      artifacts_owned: 20, // 80% of FREE.artifacts (25)
      artifacts_link: 5,
      artifacts_shared_in: 1,
      favorites: 3,
      versions: 50,
      storage_bytes: 10 * 1024 * 1024,
      live_data_bytes: 0,
      requests_month: 1000,
      api_requests_month: 300,
      mcp_requests_month: 700,
      requests_total: 2000,
      api_requests_total: 600,
      mcp_requests_total: 1400,
      events_30d: 35,
      events_total: 80,
      comments_total: 4,
      suggestions_total: 2,
      tokens_count: 1,
      push_devices_count: 0,
      webhooks_count: 0,
      webhooks_failing: 0,
      top_agent: "Claude Code",
    };
    const proUser: AdminUserRaw = {
      ...baseUser,
      user_id: "00000000-0000-4000-8000-000000000011",
      email: "pro@example.com",
      plan: { pro: true, source: "stripe", tier: "annual", environment: "production", until: "2027-12-01T00:00:00Z", had_purchase: true, grant_note: null },
      artifacts_owned: 800, // 80% of PRO_LIMITS.artifacts, should NOT count as free near_limit
    };
    const res = enrichUsers({ period: "2026-12", total: 2, users: [baseUser, proUser] });
    expect(res.near_limit_free_count).toBe(1);
    expect(res.users[0].utilization.artifacts_pct).toBe(80);
    expect(res.users[0].utilization.near_limit).toBe(true);
    expect(res.users[1].utilization.artifacts_pct).toBe(80);
    expect(res.users[1].utilization.near_limit).toBe(false);
  });
});
