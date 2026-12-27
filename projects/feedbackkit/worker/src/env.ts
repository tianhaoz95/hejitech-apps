import { createClient } from "@supabase/supabase-js";

export const SCREENSHOT_BUCKET = "feedbackkit";
export const DB_SCHEMA = "feedbackkit" as const;

export interface Env {
  ASSETS: Fetcher;
  SUPABASE_URL: string;
  SUPABASE_ANON_KEY: string;
  SUPABASE_SERVICE_ROLE_KEY: string;
  DASHBOARD_URL?: string;
  FEEDBACKKIT_PUBLIC_SUPABASE_URL?: string;
  INGEST_RATE_LIMIT_PER_MINUTE?: string;
  REPORTER_RATE_LIMIT_PER_MINUTE?: string;
  MAINTENANCE_SECRET?: string;
  PUSH_WEBHOOK_SECRET?: string;
  APNS_KEY_ID?: string;
  APNS_TEAM_ID?: string;
  APNS_PRIVATE_KEY?: string;
  APNS_BUNDLE_ID?: string;
  GITHUB_APP_ID?: string;
  GITHUB_APP_PRIVATE_KEY?: string;
  GITHUB_APP_CLIENT_ID?: string;
  GITHUB_APP_CLIENT_SECRET?: string;
  GITHUB_WEBHOOK_SECRET?: string;
  STRIPE_SECRET_KEY?: string;
  STRIPE_WEBHOOK_SECRET?: string;
  STRIPE_PRICE_ID_INDIE_MONTHLY?: string;
  STRIPE_PRICE_ID_INDIE_ANNUAL?: string;
  STRIPE_PORTAL_CONFIGURATION_ID?: string;
}

export function createAdminClient(env: Env) {
  return createClient(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY, {
    db: { schema: DB_SCHEMA },
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

export function createCallerClient(env: Env, headers: Record<string, string>) {
  return createClient(env.SUPABASE_URL, env.SUPABASE_ANON_KEY, {
    db: { schema: DB_SCHEMA },
    auth: { persistSession: false, autoRefreshToken: false },
    global: { headers },
  });
}

export function dashboardUrl(env: Env, req?: Request): string {
  if (env.DASHBOARD_URL) return env.DASHBOARD_URL.replace(/\/+$/, "");
  if (req) return new URL(req.url).origin;
  return "https://feedback-kit.hejitech.workers.dev";
}
