import type { Db } from "./store.ts";

/**
 * FitLoop admin dashboard backend.
 *
 * Authorization is backed strictly by `fitloop.admins`, which can only be modified via the manual
 * CLI (`projects/fitloop/scripts/make_admin.sh`). Neither the Worker nor MCP exposes any endpoint
 * to grant or revoke admin privileges.
 */

export const LIST_PRICES_USD = {
  annual: 19.99,
  lifetime: 39.99,
} as const;

export const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export class AdminError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

export interface AdminCaller {
  userId: string;
  via: "session" | "device";
  email?: string;
}

export interface AdminOverviewRaw {
  generated_at: string;
  window_days: number;
  users: {
    total: number;
    new_7d: number;
    new_30d: number;
    dau: number;
    wau: number;
    mau: number;
    returning_30d: number;
    admins: number;
  };
  monetization: {
    paying_users: number;
    pro_users: number;
    stripe: { active_annual: number; active_lifetime: number; customers: number };
    app_store: { active_annual: number; active_lifetime: number; sandbox_active: number; revoked: number };
    play: { active_annual: number; active_lifetime: number; revoked: number };
    grants: { active: number; total: number };
    billing_events_30d: number;
    recent_billing_events: Array<{
      id: string;
      user_id: string | null;
      email: string | null;
      type: string;
      received_at: string;
    }>;
  };
  plans: {
    total_versions: number;
    versions_30d: number;
    users_with_plan: number;
  };
  checkins: {
    total: number;
    last_7d: number;
    last_30d: number;
    users_30d: number;
    by_kind_30d: Array<{ kind: string; count: number }>;
    by_status_30d: Array<{ status: string; count: number }>;
    by_source_30d: Array<{ source: string; count: number }>;
  };
  feedback: {
    total: number;
    open: number;
    addressed: number;
    created_30d: number;
    addressed_30d: number;
  };
  vitals: {
    total: number;
    last_30d: number;
    users_with_vitals: number;
    by_source: Array<{ source: string; count: number }>;
    top_metrics: Array<{ metric: string; count: number }>;
  };
  photos: {
    total: number;
    last_30d: number;
    users_with_photos: number;
  };
  devices: {
    glasses_total: number;
    glasses_active_30d: number;
    users_with_glasses: number;
    agent_tokens_total: number;
    agent_tokens_active_30d: number;
    users_with_agent_tokens: number;
    pairings_30d: number;
    live_hr_users_30d: number;
  };
  funnel: {
    total_users: number;
    with_profile: number;
    with_plan: number;
    with_checkin: number;
    with_feedback_or_vitals: number;
    with_glasses_or_token: number;
    pro_users: number;
  };
  daily: Array<{
    day: string;
    active_users: number;
    new_users: number;
    checkins: number;
    plans_published: number;
    feedback_created: number;
  }>;
}

export interface AdminOverview extends AdminOverviewRaw {
  derived: {
    est_arr_usd: number;
    est_mrr_usd: number;
    est_lifetime_gross_usd: number;
    conversion_pct: number;
    pro_share_pct: number;
    stickiness_pct: number;
    wau_mau_pct: number;
    feedback_response_rate_pct: number;
    avg_versions_per_user: number;
    avg_checkins_per_active_user_30d: number;
    list_prices_usd: typeof LIST_PRICES_USD;
  };
}

const round1 = (n: number) => Math.round(n * 10) / 10;
const round2 = (n: number) => Math.round(n * 100) / 100;

export function parseDays(raw: string | null): number {
  if (!raw) return 30;
  const n = Number(raw);
  if (!Number.isFinite(n)) return 30;
  return Math.max(7, Math.min(365, Math.floor(n)));
}

export function parseLimit(raw: string | null): number {
  if (!raw) return 500;
  const n = Number(raw);
  if (!Number.isFinite(n)) return 500;
  return Math.max(1, Math.min(2000, Math.floor(n)));
}

/** Returns true iff userId has a row in fitloop.admins. Fails closed on errors. */
export async function isAdmin(db: Db, userId: string): Promise<boolean> {
  try {
    const { data, error } = await db.from("admins").select("user_id").eq("user_id", userId).maybeSingle();
    if (error) return false;
    return Boolean(data);
  } catch {
    return false;
  }
}

/** Enforces admin access for /api/admin/*. Device tokens (glasses) are rejected with 401. */
export async function requireAdmin(db: Db, who: AdminCaller): Promise<void> {
  if (who.via !== "session") {
    throw new AdminError(401, "Sign in with your FitLoop account to access admin.");
  }
  if (!(await isAdmin(db, who.userId))) {
    throw new AdminError(403, "Admin access is required for this endpoint.");
  }
}

export function enrichOverview(raw: AdminOverviewRaw): AdminOverview {
  const annualPaid =
    (raw.monetization.stripe.active_annual || 0) +
    (raw.monetization.app_store.active_annual || 0) +
    (raw.monetization.play.active_annual || 0);
  const lifetimePaid =
    (raw.monetization.stripe.active_lifetime || 0) +
    (raw.monetization.app_store.active_lifetime || 0) +
    (raw.monetization.play.active_lifetime || 0);

  const estArr = round2(annualPaid * LIST_PRICES_USD.annual);
  const estMrr = round2(estArr / 12);
  const estLifetime = round2(lifetimePaid * LIST_PRICES_USD.lifetime);

  const totalUsers = raw.users.total || 0;
  const mau = raw.users.mau || 0;
  const totalFeedback = raw.feedback.total || 0;
  const usersWithPlan = raw.plans.users_with_plan || 0;
  const checkinUsers30d = raw.checkins.users_30d || 0;

  return {
    ...raw,
    derived: {
      est_arr_usd: estArr,
      est_mrr_usd: estMrr,
      est_lifetime_gross_usd: estLifetime,
      conversion_pct: totalUsers > 0 ? round1((raw.monetization.paying_users / totalUsers) * 100) : 0,
      pro_share_pct: totalUsers > 0 ? round1((raw.monetization.pro_users / totalUsers) * 100) : 0,
      stickiness_pct: mau > 0 ? round1((raw.users.dau / mau) * 100) : 0,
      wau_mau_pct: mau > 0 ? round1((raw.users.wau / mau) * 100) : 0,
      feedback_response_rate_pct: totalFeedback > 0 ? round1((raw.feedback.addressed / totalFeedback) * 100) : 0,
      avg_versions_per_user: usersWithPlan > 0 ? round2((raw.plans.total_versions || 0) / usersWithPlan) : 0,
      avg_checkins_per_active_user_30d: checkinUsers30d > 0 ? round1((raw.checkins.last_30d || 0) / checkinUsers30d) : 0,
      list_prices_usd: LIST_PRICES_USD,
    },
  };
}

export async function getAdminOverview(db: Db, days = 30): Promise<AdminOverview> {
  const { data, error } = await db.rpc("admin_overview", { p_days: days });
  if (error || !data) throw new AdminError(500, error?.message ?? "Failed to load admin overview.");
  return enrichOverview(data as AdminOverviewRaw);
}

export async function getAdminUsers(db: Db, limit = 500): Promise<unknown[]> {
  const { data, error } = await db.rpc("admin_users", { p_limit: limit });
  if (error) throw new AdminError(500, error.message);
  return Array.isArray(data) ? data : [];
}

export async function getAdminUserDetail(db: Db, userId: string): Promise<unknown> {
  if (!UUID_RE.test(userId)) throw new AdminError(400, "Invalid user id.");
  const { data, error } = await db.rpc("admin_user_detail", { p_user: userId });
  if (error) throw new AdminError(500, error.message);
  if (!data) throw new AdminError(404, "User not found.");
  return data;
}
