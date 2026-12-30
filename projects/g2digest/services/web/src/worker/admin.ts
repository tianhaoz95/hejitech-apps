// Admin access checks and business-intelligence analytics for G2 Digest /admin/.
// Admin privileges live in g2digest.admins and are granted manually via
// `projects/g2digest/scripts/make_admin.sh` — never via the web UI, REST API, or MCP.
import type { Db } from "./store.ts";

/** List prices used for directional revenue estimates (exact net payouts live in Stripe/ASC/Play). */
export const LIST_PRICES_USD = {
  annual: 14.99,
  lifetime: 29.99,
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

export interface G2DigestAdminOverviewRaw {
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
  content: {
    editions_total: number;
    editions_window: number;
    editions_published: number;
    editions_draft: number;
    editions_scheduled: number;
    cards_total: number;
    audio_sec_total: number;
    briefs_total: number;
    bookmarks_total: number;
    shares_total: number;
    shares_active: number;
    signals_total: number;
    signals_window: number;
  };
  pipeline: {
    runs_total: number;
    runs_window: number;
    runs_ok: number;
    runs_error: number;
    runs_window_ok: number;
    runs_window_error: number;
    publish_runs: number;
    validate_runs: number;
  };
  storage: {
    audio_bytes: number;
    audio_files: number;
    users_with_audio: number;
  };
  surfaces: {
    users_with_glasses: number;
    glasses_total: number;
    glasses_active_30d: number;
    feeds_total: number;
    feeds_active_30d: number;
    users_with_tokens: number;
    tokens_total: number;
    tokens_active_30d: number;
    push_ios_prod: number;
    push_ios_sandbox: number;
    push_android: number;
  };
  funnel: {
    total_users: number;
    configured_brief: number;
    published_edition: number;
    paired_surface: number;
    paying_pro: number;
  };
  daily_series: {
    date: string;
    active_users: number;
    new_users: number;
    editions: number;
    build_runs: number;
    signals: number;
  }[];
  build_agents: { agent: string; runs_window: number; ok_total: number; error_total: number; unique_users: number }[];
  signal_mix: { signal: string; count_window: number; count_total: number }[];
  languages: { language: string; users: number }[];
  guide_versions: { guide_version: string; editions: number }[];
  failed_builds: {
    id: string;
    user_id: string;
    email: string | null;
    action: string;
    edition_date: string | null;
    error_count: number;
    agent_name: string | null;
    first_error: unknown;
    created_at: string;
  }[];
  top_storage: { user_id: string; email: string | null; audio_files: number; audio_bytes: number; editions_count: number }[];
  recent_billing_events: { id: string; type: string; user_id: string | null; email: string | null; received_at: string }[];
  pro_grants: { email: string; until: string | null; note: string | null; granted_at: string; active: boolean }[];
}

export interface G2DigestAdminOverview extends G2DigestAdminOverviewRaw {
  derived: {
    dau_mau_pct: number | null;
    wau_mau_pct: number | null;
    paid_conversion_total_pct: number | null;
    paid_conversion_mau_pct: number | null;
    new_7d_delta_pct: number | null;
    new_30d_delta_pct: number | null;
    build_success_rate_pct: number | null;
    build_window_success_rate_pct: number | null;
    avg_cards_per_edition: number;
    avg_audio_sec_per_edition: number;
    avg_storage_per_user_bytes: number;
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
export function enrichOverview(raw: G2DigestAdminOverviewRaw): G2DigestAdminOverview {
  const annualCount = raw.monetization.stripe_annual + raw.monetization.app_store_annual + raw.monetization.play_annual;
  const lifetimeCount = raw.monetization.stripe_lifetime + raw.monetization.app_store_lifetime + raw.monetization.play_lifetime;
  const editions = raw.content.editions_total;
  const totalUsers = raw.users.total;
  return {
    ...raw,
    derived: {
      dau_mau_pct: pct(raw.users.dau, raw.users.mau),
      wau_mau_pct: pct(raw.users.wau, raw.users.mau),
      paid_conversion_total_pct: pct(raw.monetization.paying_pro, totalUsers),
      paid_conversion_mau_pct: pct(raw.monetization.paying_pro, raw.users.mau),
      new_7d_delta_pct: deltaPct(raw.users.new_7d, raw.users.new_prev_7d),
      new_30d_delta_pct: deltaPct(raw.users.new_30d, raw.users.new_prev_30d),
      build_success_rate_pct: pct(raw.pipeline.runs_ok, raw.pipeline.runs_total),
      build_window_success_rate_pct: pct(raw.pipeline.runs_window_ok, raw.pipeline.runs_window),
      avg_cards_per_edition: editions > 0 ? Math.round((raw.content.cards_total / editions) * 10) / 10 : 0,
      avg_audio_sec_per_edition: editions > 0 ? Math.round(Number(raw.content.audio_sec_total) / editions) : 0,
      avg_storage_per_user_bytes: totalUsers > 0 ? Math.round(raw.storage.audio_bytes / totalUsers) : 0,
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

export async function getAdminOverview(db: Db, days = 30): Promise<G2DigestAdminOverview> {
  const clamped = Math.max(7, Math.min(180, Number.isFinite(days) ? Math.round(days) : 30));
  const { data, error } = await db.rpc("admin_overview", { p_days: clamped });
  if (error) throw new AdminError(500, "database", error.message);
  return enrichOverview(data as G2DigestAdminOverviewRaw);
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
