import type { Db } from "./db.js";
import { eq } from "./db.js";

/**
 * Waypack admin dashboard backend.
 *
 * Authorization is backed strictly by `waypack.admins`, which can only be modified via the manual
 * CLI (`projects/waypack/scripts/make_admin.sh`). Neither the Worker nor MCP exposes any endpoint
 * to grant or revoke admin privileges.
 */

export const LIST_PRICES_USD = {
  annual: 14.99,
  lifetime: 39.99,
} as const;

export const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export class AdminError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

export interface AdminAuthContext {
  userId: string;
  email?: string;
  via: "bearer" | "cookie" | "api_token";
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
    stripe: {
      active_annual: number;
      active_lifetime: number;
      customers: number;
      active_subscriptions: number;
      expired_or_inactive: number;
    };
    app_store: {
      active_annual: number;
      active_lifetime: number;
      sandbox_active: number;
      revoked: number;
    };
    manual: {
      active_annual: number;
      active_lifetime: number;
    };
    grants: {
      active: number;
      total: number;
    };
    billing_events_30d: number;
    recent_billing_events: Array<{
      id: string;
      user_id: string | null;
      email: string | null;
      type: string;
      received_at: string;
    }>;
  };
  trips: {
    total: number;
    active_upcoming: number;
    past: number;
    deleted: number;
    ready: number;
    processing: number;
    failed: number;
    created_30d: number;
  };
  versions: {
    total: number;
    created_30d: number;
    bundle_bytes: number;
  };
  previews: {
    total: number;
    active: number;
    published: number;
    bytes: number;
  };
  shares: {
    live: number;
    revoked: number;
    total_remixes: number;
  };
  companions: {
    members: number;
    trips_with_companions: number;
    active_invites: number;
  };
  gallery: {
    published: number;
    draft: number;
    hidden: number;
    moderated: number;
    total_remixes: number;
    open_reports: number;
    total_reports: number;
    blocks: number;
  };
  open_report_queue: Array<{
    slug: string;
    title: string;
    open_count: number;
    moderated: boolean;
    latest_report_at: string;
    reasons: string[];
  }>;
  top_templates: Array<{
    slug: string;
    title: string;
    remix_count: number;
    published_at: string | null;
    author_email: string | null;
  }>;
  planning: {
    bookings_total: number;
    bookings_booked: number;
    bookings_held: number;
    price_snapshots: number;
  };
  agents: {
    active_tokens: number;
    revoked_tokens: number;
    tokens_used_30d: number;
    users_with_tokens: number;
    uploads_30d: number;
    uploads_failed_30d: number;
  };
  maps: {
    ready_extracts: number;
    failed_extracts: number;
    tiles_bytes: number;
  };
  funnel: {
    total_users: number;
    with_trip: number;
    with_published_version: number;
    with_api_token: number;
    with_share_or_gallery: number;
    pro_users: number;
  };
  daily: Array<{
    day: string;
    active_users: number;
    new_users: number;
    trips_created: number;
    versions_published: number;
    uploads: number;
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
    avg_trips_per_user: number;
    avg_versions_per_trip: number;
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

/** Returns true iff userId has a row in waypack.admins. Safe if the table does not exist yet. */
export async function isAdmin(db: Db, userId: string): Promise<boolean> {
  try {
    const row = await db.one<{ user_id: string }>("admins", `select=user_id&user_id=${eq(userId)}`);
    return !!row;
  } catch {
    return false;
  }
}

/**
 * Enforces admin access for /api/admin/*.
 * Rejects personal API tokens (wpk_*) with 401 so agent tokens cannot read business metrics.
 */
export async function requireAdmin(db: Db, user: AdminAuthContext): Promise<void> {
  if (user.via === "api_token") {
    throw new AdminError(401, "Sign in with your Waypack account to access admin (API tokens are not allowed).");
  }
  if (!(await isAdmin(db, user.userId))) {
    throw new AdminError(403, "Admin access is required for this endpoint.");
  }
}

export function enrichOverview(raw: AdminOverviewRaw): AdminOverview {
  const annualPaid = (raw.monetization.stripe.active_annual || 0) + (raw.monetization.app_store.active_annual || 0);
  const lifetimePaid = (raw.monetization.stripe.active_lifetime || 0) + (raw.monetization.app_store.active_lifetime || 0);
  const estArr = round2(annualPaid * LIST_PRICES_USD.annual);
  const estMrr = round2(estArr / 12);
  const estLifetime = round2(lifetimePaid * LIST_PRICES_USD.lifetime);

  const totalUsers = raw.users.total || 0;
  const mau = raw.users.mau || 0;
  const totalTrips = raw.trips.total || 0;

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
      avg_trips_per_user: totalUsers > 0 ? round2(totalTrips / totalUsers) : 0,
      avg_versions_per_trip: totalTrips > 0 ? round2((raw.versions.total || 0) / totalTrips) : 0,
      list_prices_usd: LIST_PRICES_USD,
    },
  };
}

export async function getAdminOverview(db: Db, days = 30): Promise<AdminOverview> {
  const raw = await db.rpc<AdminOverviewRaw>("admin_overview", { p_days: days });
  return enrichOverview(raw);
}

export async function getAdminUsers(db: Db, limit = 500): Promise<unknown[]> {
  const rows = await db.rpc<unknown[]>("admin_users", { p_limit: limit });
  return Array.isArray(rows) ? rows : [];
}

export async function getAdminUserDetail(db: Db, userId: string): Promise<unknown | null> {
  if (!UUID_RE.test(userId)) throw new AdminError(400, "Invalid user id.");
  const detail = await db.rpc<unknown | null>("admin_user_detail", { p_user: userId });
  if (!detail) throw new AdminError(404, "User not found.");
  return detail;
}
