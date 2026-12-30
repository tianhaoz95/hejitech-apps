// Admin access checks and business-intelligence analytics for Headway /admin/.
// Admin privileges live in headway.admins and are granted manually via
// `projects/headway/scripts/make_admin.sh` — never via the web UI, REST API, or MCP.
import { TIMETABLE, timetableDaysLeft, WEATHER_CELLS, weatherReport } from "@headway/core";
import { loadWeather } from "./weather.ts";
import { loadSnapshot, type Db, type Env } from "./store.ts";

/** List prices used for directional revenue estimates (exact net payouts live in Stripe/ASC/Play). */
export const LIST_PRICES_USD = {
  annual: 4.99,
  lifetime: 9.99,
} as const;

export class AdminError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string
  ) {
    super(message);
  }
}

export interface HeadwayAdminOverviewRaw {
  generated_at: string;
  window_days: number;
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
    play_annual: number;
    play_lifetime: number;
    active_grants: number;
    lapsed_paid: number;
    sandbox_active: number;
    billing_customers: number;
  };
  surfaces: {
    profiles_total: number;
    users_with_glasses: number;
    glasses_total: number;
    glasses_active_30d: number;
    users_with_push: number;
    push_ios_prod: number;
    push_ios_sandbox: number;
    push_android: number;
    users_with_tokens: number;
    tokens_total: number;
    tokens_active_30d: number;
    activity_tokens_total: number;
    users_with_live_activities: number;
  };
  engagement: {
    tracked_trips_now: number;
    notifications_window: number;
    notifications_24h: number;
    notifications_total: number;
    eta_shares_total: number;
    eta_shares_active: number;
    family_groups: number;
    family_members: number;
    family_invites_pending: number;
    agent_edit_enabled: number;
    agent_changes_total: number;
    agent_changes_undone: number;
    pairing_codes_used: number;
  };
  funnel: {
    total_users: number;
    configured_commute: number;
    enabled_push: number;
    paired_glasses_or_agent: number;
    paying_pro: number;
  };
  realtime_row: { fetched_at: string; error: string | null } | null;
  top_corridors: { pair: string; riders: number }[];
  daily_series: {
    date: string;
    active_users: number;
    new_users: number;
    notifications: number;
    eta_shares: number;
    agent_changes: number;
  }[];
  recent_billing_events: { id: string; type: string; user_id: string | null; email: string | null; received_at: string }[];
  pro_grants: { email: string; until: string | null; note: string | null; granted_at: string; active: boolean }[];
}

export interface HeadwayRuntimeHealth {
  realtime_configured: boolean;
  realtime_live: boolean;
  realtime_fetched_at: number | null;
  realtime_trips: number;
  realtime_alerts: number;
  realtime_error: string | null;
  timetable_version: string;
  timetable_valid_until: string;
  timetable_days_left: number;
  weather_cells: number;
  weather_cells_total: number;
  weather_alerts: number;
}

export interface HeadwayAdminOverview extends HeadwayAdminOverviewRaw {
  runtime: HeadwayRuntimeHealth;
  derived: {
    dau_mau_pct: number | null;
    wau_mau_pct: number | null;
    paid_conversion_total_pct: number | null;
    paid_conversion_mau_pct: number | null;
    new_7d_delta_pct: number | null;
    new_30d_delta_pct: number | null;
    revenue_estimate: {
      annual_price_usd: number;
      lifetime_price_usd: number;
      est_arr_usd: number;
      est_lifetime_gross_usd: number;
    };
  };
}

const pct = (num: number, den: number): number | null => (den > 0 ? Math.round((num / den) * 1000) / 10 : null);
const deltaPct = (cur: number, prev: number): number | null => (prev > 0 ? Math.round(((cur - prev) / prev) * 1000) / 10 : null);

/** Pure business KPI enrichment helper (unit-tested). */
export function enrichOverview(raw: HeadwayAdminOverviewRaw, runtime: HeadwayRuntimeHealth): HeadwayAdminOverview {
  const annualCount = raw.monetization.stripe_annual + raw.monetization.app_store_annual + raw.monetization.play_annual;
  const lifetimeCount = raw.monetization.stripe_lifetime + raw.monetization.app_store_lifetime + raw.monetization.play_lifetime;
  return {
    ...raw,
    runtime,
    derived: {
      dau_mau_pct: pct(raw.users.dau, raw.users.mau),
      wau_mau_pct: pct(raw.users.wau, raw.users.mau),
      paid_conversion_total_pct: pct(raw.monetization.paying_pro, raw.users.total),
      paid_conversion_mau_pct: pct(raw.monetization.paying_pro, raw.users.mau),
      new_7d_delta_pct: deltaPct(raw.users.new_7d, raw.users.new_prev_7d),
      new_30d_delta_pct: deltaPct(raw.users.new_30d, raw.users.new_prev_30d),
      revenue_estimate: {
        annual_price_usd: LIST_PRICES_USD.annual,
        lifetime_price_usd: LIST_PRICES_USD.lifetime,
        est_arr_usd: Math.round(annualCount * LIST_PRICES_USD.annual * 100) / 100,
        est_lifetime_gross_usd: Math.round(lifetimeCount * LIST_PRICES_USD.lifetime * 100) / 100,
      },
    },
  };
}

export async function isAdmin(db: Db, userId: string): Promise<boolean> {
  const { data } = await db.from("admins").select("user_id").eq("user_id", userId).maybeSingle();
  return !!data?.user_id;
}

export async function requireAdmin(db: Db, who: { userId: string; via: "session" | "device" } | null): Promise<string> {
  if (!who || who.via !== "session") throw new AdminError(401, "sign_in", "Sign in first.");
  if (!(await isAdmin(db, who.userId))) throw new AdminError(403, "forbidden", "Admin access required.");
  return who.userId;
}

export async function getAdminOverview(env: Env, db: Db, now: number, days = 30): Promise<HeadwayAdminOverview> {
  const clamped = Math.max(7, Math.min(180, Number.isFinite(days) ? Math.round(days) : 30));
  const [rpcRes, snap, weather] = await Promise.all([
    db.rpc("admin_overview", { p_days: clamped }),
    loadSnapshot(db),
    loadWeather(env).catch(() => null),
  ]);
  if (rpcRes.error) throw new AdminError(500, "database", rpcRes.error.message);
  const raw = rpcRes.data as HeadwayAdminOverviewRaw;
  const wReport = weatherReport(weather, now);
  const runtime: HeadwayRuntimeHealth = {
    realtime_configured: Boolean(env.TRANSIT_511_API_KEY),
    realtime_live: Boolean(snap && now - snap.fetched_at < 10 * 60_000),
    realtime_fetched_at: snap?.fetched_at ?? null,
    realtime_trips: snap ? Object.keys(snap.trips).length : 0,
    realtime_alerts: snap?.alerts.length ?? 0,
    realtime_error: raw.realtime_row?.error ?? null,
    timetable_version: TIMETABLE.feed_version,
    timetable_valid_until: TIMETABLE.feed_end,
    timetable_days_left: timetableDaysLeft(now),
    weather_cells: Object.keys(weather?.cells ?? {}).length,
    weather_cells_total: WEATHER_CELLS.length,
    weather_alerts: wReport.alerts.length,
  };
  return enrichOverview(raw, runtime);
}

export async function getAdminUsers(db: Db, limit = 500): Promise<Record<string, unknown>> {
  const clamped = Math.max(1, Math.min(2000, Number.isFinite(limit) ? Math.round(limit) : 500));
  const { data, error } = await db.rpc("admin_users", { p_limit: clamped });
  if (error) throw new AdminError(500, "database", error.message);
  return data as Record<string, unknown>;
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export async function getAdminUserDetail(db: Db, userId: string): Promise<Record<string, unknown>> {
  if (!UUID_RE.test(userId)) throw new AdminError(400, "bad_user_id", "user id must be a UUID.");
  const { data, error } = await db.rpc("admin_user_detail", { p_user: userId });
  if (error) throw new AdminError(500, "database", error.message);
  const detail = data as Record<string, unknown> | null;
  if (!detail?.user) throw new AdminError(404, "not_found", "User not found.");
  return detail;
}
