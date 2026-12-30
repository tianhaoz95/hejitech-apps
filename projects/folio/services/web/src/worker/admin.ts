// Admin access checks and business-intelligence analytics for /admin/.
// Admin privileges are stored in folio.admins and granted manually via
// `projects/folio/scripts/make_admin.sh` — never via the web UI, REST API, or MCP.
import { FREE, PRO_LIMITS, type Limits } from "./plan.ts";
import { FolioError } from "./service.ts";
import type { Db, SessionUser } from "./store.ts";

/** List prices used for directional revenue estimates (exact net revenue lives in Stripe & ASC). */
export const LIST_PRICES_USD = {
  annual: 19.99,
  lifetime: 49.99,
} as const;

export const NEAR_LIMIT_THRESHOLD = 0.7;

export interface AdminOverviewRaw {
  generated_at: string;
  window_days: number;
  current_period: string;
  users: {
    total: number;
    dau: number;
    wau: number;
    mau: number;
    new_7d: number;
    new_prev_7d: number;
    new_30d: number;
    new_prev_30d: number;
    admins: number;
  };
  monetization: {
    paying_pro: number;
    stripe_annual: number;
    stripe_lifetime: number;
    app_store_annual: number;
    app_store_lifetime: number;
    active_grants: number;
    lapsed_paid: number;
    sandbox_active: number;
    billing_customers: number;
  };
  usage: {
    current_month: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users: number };
    prev_month: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users: number };
    all_time_requests: number;
    all_time_api_requests: number;
    all_time_mcp_requests: number;
    monthly_series: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users: number }[];
  };
  storage: {
    total_bytes: number;
    text_bytes: number;
    binary_bytes: number;
    live_data_bytes: number;
    blob_count: number;
    binary_blob_count: number;
    live_data_artifacts: number;
  };
  content: {
    artifacts_total: number;
    artifacts_link: number;
    artifacts_private: number;
    artifacts_forked: number;
    artifacts_with_tags: number;
    versions_total: number;
    versions_window: number;
    suggestions_total: number;
    suggestions_open: number;
    suggestions_accepted: number;
    suggestions_rejected: number;
    suggestions_withdrawn: number;
    comments_total: number;
    comments_resolved: number;
    comments_unresolved: number;
    events_total: number;
    events_window: number;
    favorites_total: number;
  };
  collaboration: {
    shared_artifacts: number;
    memberships_total: number;
    invites_total: number;
    invites_active: number;
    invite_uses_total: number;
  };
  surfaces: {
    users_with_tokens: number;
    tokens_total: number;
    tokens_active_30d: number;
    users_with_push: number;
    push_devices_prod: number;
    push_devices_sandbox: number;
    users_with_webhooks: number;
    webhooks_total: number;
    webhooks_failing: number;
    webhooks_paused: number;
  };
  funnel: {
    total_users: number;
    created_artifact: number;
    used_mcp: number;
    collaborated: number;
    paying_pro: number;
  };
  daily_series: {
    date: string;
    active_users: number;
    new_users: number;
    artifacts: number;
    versions: number;
    events: number;
    comments: number;
    suggestions: number;
  }[];
  top_agents: { agent: string; via: string; events_window: number; events_total: number; unique_users: number }[];
  via_mix: { via: string; events_window: number; events_total: number }[];
  top_artifacts: {
    slug: string;
    title: string;
    owner_id: string;
    owner_email: string | null;
    visibility: string;
    head_version: number;
    storage_bytes: number;
    updated_at: string;
  }[];
  failing_webhooks: {
    id: string;
    user_id: string;
    email: string | null;
    url: string;
    failures: number;
    last_status: number | null;
    last_error: string | null;
    last_sent_at: string | null;
  }[];
  recent_billing_events: {
    id: string;
    type: string;
    user_id: string | null;
    email: string | null;
    received_at: string;
  }[];
  pro_grants: {
    email: string;
    until: string | null;
    note: string | null;
    granted_at: string;
    active: boolean;
  }[];
}

export interface AdminOverview extends AdminOverviewRaw {
  derived: {
    dau_mau_pct: number | null;
    wau_mau_pct: number | null;
    paid_conversion_total_pct: number | null;
    paid_conversion_mau_pct: number | null;
    mcp_request_share_pct: number | null;
    new_7d_delta_pct: number | null;
    new_30d_delta_pct: number | null;
    requests_mom_pct: number | null;
    suggestion_accept_rate_pct: number | null;
    avg_artifacts_per_user: number;
    avg_storage_per_user_bytes: number;
    revenue_estimate: {
      annual_price_usd: number;
      lifetime_price_usd: number;
      est_arr_usd: number;
      est_lifetime_gross_usd: number;
    };
  };
  limits: {
    free: Limits;
    pro: Limits;
  };
}

export interface AdminUserRaw {
  user_id: string;
  email: string | null;
  provider: string;
  auth_created_at: string | null;
  last_sign_in_at: string | null;
  first_seen_at: string;
  last_active_at: string;
  is_admin: boolean;
  plan: {
    pro: boolean;
    source: "stripe" | "app_store" | "grant" | null;
    tier: "annual" | "lifetime" | null;
    environment: string | null;
    until: string | null;
    had_purchase: boolean;
    grant_note: string | null;
  };
  artifacts_owned: number;
  artifacts_link: number;
  artifacts_shared_in: number;
  favorites: number;
  versions: number;
  storage_bytes: number;
  live_data_bytes: number;
  requests_month: number;
  api_requests_month: number;
  mcp_requests_month: number;
  requests_total: number;
  api_requests_total: number;
  mcp_requests_total: number;
  events_30d: number;
  events_total: number;
  comments_total: number;
  suggestions_total: number;
  tokens_count: number;
  push_devices_count: number;
  webhooks_count: number;
  webhooks_failing: number;
  top_agent: string | null;
}

export interface AdminUser extends AdminUserRaw {
  utilization: {
    artifacts_pct: number;
    storage_pct: number;
    requests_pct: number;
    max_pct: number;
    near_limit: boolean;
  };
}

export interface AdminUsersResponse {
  period: string;
  total: number;
  near_limit_free_count: number;
  limits: { free: Limits; pro: Limits };
  users: AdminUser[];
}

const pct = (num: number, den: number): number | null => (den > 0 ? Math.round((num / den) * 1000) / 10 : null);
const deltaPct = (cur: number, prev: number): number | null => (prev > 0 ? Math.round(((cur - prev) / prev) * 1000) / 10 : null);

/** Pure enrichment helper for overview business KPIs (unit-tested). */
export function enrichOverview(raw: AdminOverviewRaw): AdminOverview {
  const annualCount = raw.monetization.stripe_annual + raw.monetization.app_store_annual;
  const lifetimeCount = raw.monetization.stripe_lifetime + raw.monetization.app_store_lifetime;
  const resolvedSuggestions = raw.content.suggestions_accepted + raw.content.suggestions_rejected;
  const totalUsers = raw.users.total;

  return {
    ...raw,
    derived: {
      dau_mau_pct: pct(raw.users.dau, raw.users.mau),
      wau_mau_pct: pct(raw.users.wau, raw.users.mau),
      paid_conversion_total_pct: pct(raw.monetization.paying_pro, totalUsers),
      paid_conversion_mau_pct: pct(raw.monetization.paying_pro, raw.users.mau),
      mcp_request_share_pct: pct(raw.usage.current_month.mcp_requests, raw.usage.current_month.requests),
      new_7d_delta_pct: deltaPct(raw.users.new_7d, raw.users.new_prev_7d),
      new_30d_delta_pct: deltaPct(raw.users.new_30d, raw.users.new_prev_30d),
      requests_mom_pct: deltaPct(raw.usage.current_month.requests, raw.usage.prev_month.requests),
      suggestion_accept_rate_pct: pct(raw.content.suggestions_accepted, resolvedSuggestions),
      avg_artifacts_per_user: totalUsers > 0 ? Math.round((raw.content.artifacts_total / totalUsers) * 10) / 10 : 0,
      avg_storage_per_user_bytes: totalUsers > 0 ? Math.round(raw.storage.total_bytes / totalUsers) : 0,
      revenue_estimate: {
        annual_price_usd: LIST_PRICES_USD.annual,
        lifetime_price_usd: LIST_PRICES_USD.lifetime,
        est_arr_usd: Math.round(annualCount * LIST_PRICES_USD.annual * 100) / 100,
        est_lifetime_gross_usd: Math.round(lifetimeCount * LIST_PRICES_USD.lifetime * 100) / 100,
      },
    },
    limits: { free: FREE, pro: PRO_LIMITS },
  };
}

/** Pure enrichment helper computing each user's plan utilization and upgrade-pressure flag (unit-tested). */
export function enrichUsers(raw: { period: string; total: number; users: AdminUserRaw[] }): AdminUsersResponse {
  let nearLimitFree = 0;
  const users: AdminUser[] = raw.users.map((u) => {
    const lim = u.plan.pro ? PRO_LIMITS : FREE;
    const artifactsPct = Math.round((u.artifacts_owned / lim.artifacts) * 1000) / 10;
    const storagePct = Math.round((u.storage_bytes / lim.storageBytes) * 1000) / 10;
    const requestsPct = Math.round((u.requests_month / lim.monthlyRequests) * 1000) / 10;
    const maxPct = Math.max(artifactsPct, storagePct, requestsPct);
    const nearLimit = !u.plan.pro && maxPct >= NEAR_LIMIT_THRESHOLD * 100;
    if (nearLimit) nearLimitFree++;
    return {
      ...u,
      utilization: {
        artifacts_pct: artifactsPct,
        storage_pct: storagePct,
        requests_pct: requestsPct,
        max_pct: maxPct,
        near_limit: nearLimit,
      },
    };
  });
  return {
    period: raw.period,
    total: raw.total,
    near_limit_free_count: nearLimitFree,
    limits: { free: FREE, pro: PRO_LIMITS },
    users,
  };
}

/** Checks whether a Supabase user id is listed in folio.admins. */
export async function isAdmin(db: Db, userId: string): Promise<boolean> {
  const { data } = await db.from("admins").select("user_id").eq("user_id", userId).maybeSingle();
  return !!data?.user_id;
}

/** Enforces that the request comes from a signed-in user who is a Folio admin. */
export async function requireAdmin(db: Db, user: SessionUser | null): Promise<SessionUser> {
  if (!user) throw new FolioError(401, "sign_in", "Sign in first.");
  if (!(await isAdmin(db, user.id))) throw new FolioError(403, "forbidden", "Admin access required.");
  return user;
}

export async function getAdminOverview(db: Db, days = 30): Promise<AdminOverview> {
  const clamped = Math.max(7, Math.min(180, Number.isFinite(days) ? Math.round(days) : 30));
  const { data, error } = await db.rpc("admin_overview", { p_days: clamped });
  if (error) throw new FolioError(500, "database", error.message);
  return enrichOverview(data as AdminOverviewRaw);
}

export async function getAdminUsers(db: Db, limit = 500): Promise<AdminUsersResponse> {
  const clamped = Math.max(1, Math.min(2000, Number.isFinite(limit) ? Math.round(limit) : 500));
  const { data, error } = await db.rpc("admin_users", { p_limit: clamped });
  if (error) throw new FolioError(500, "database", error.message);
  return enrichUsers(data as { period: string; total: number; users: AdminUserRaw[] });
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export async function getAdminUserDetail(db: Db, userId: string): Promise<Record<string, unknown>> {
  if (!UUID_RE.test(userId)) throw new FolioError(400, "bad_user_id", "user id must be a UUID.");
  const { data, error } = await db.rpc("admin_user_detail", { p_user: userId });
  if (error) throw new FolioError(500, "database", error.message);
  const detail = data as Record<string, unknown> | null;
  if (!detail?.user) throw new FolioError(404, "not_found", "User not found.");
  return detail;
}
