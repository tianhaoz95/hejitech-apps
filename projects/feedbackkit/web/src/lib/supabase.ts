import { createClient, FunctionsHttpError } from "@supabase/supabase-js";

// The anon/publishable key and project URL — safe to expose in a client
// bundle (same values `web/.env.local`/CI variables provide), and handed to
// the CLI at browser-login time (CliAuthPage.tsx) so `feedbackkit login`
// doesn't need its own copy of them configured separately.
export const SUPABASE_URL = import.meta.env.VITE_SUPABASE_URL;
export const SUPABASE_ANON_KEY = import.meta.env.VITE_SUPABASE_ANON_KEY;

export const SCREENSHOT_BUCKET = "feedbackkit";

/**
 * Base URL for FeedbackKit's server endpoints (`/functions/v1/*`), served by
 * the Cloudflare Worker alongside this SPA in production (`window.location.origin`),
 * or a local wrangler dev server during development.
 */
export const FUNCTIONS_BASE_URL = (
  import.meta.env.VITE_FUNCTIONS_URL ||
  (import.meta.env.DEV ? "http://127.0.0.1:8801" : typeof window !== "undefined" ? window.location.origin : "https://feedback-kit.hejitech.workers.dev")
).replace(/\/+$/, "");

/**
 * Single browser Supabase client for the whole app, scoped to the `feedbackkit`
 * schema on the shared HEJI Supabase project. RLS enforces tenancy.
 */
export const supabase = createClient(SUPABASE_URL, SUPABASE_ANON_KEY, {
  db: { schema: "feedbackkit" },
});

/**
 * Calls a FeedbackKit Worker endpoint (`/functions/v1/<name>`) with the
 * caller's current Supabase session, returning the same `{ data, error }`
 * contract as `supabase.functions.invoke` (including `FunctionsHttpError` on
 * non-2xx responses).
 */
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export async function invokeFunction<T = any>(
  name: string,
  options?: { body?: unknown },
): Promise<{ data: T | null; error: Error | null }> {
  const { data: sessionData } = await supabase.auth.getSession();
  const accessToken = sessionData.session?.access_token;
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`;

  const res = await fetch(`${FUNCTIONS_BASE_URL}/functions/v1/${name}`, {
    method: "POST",
    headers,
    body: options?.body === undefined ? undefined : JSON.stringify(options.body),
  });
  if (!res.ok) {
    return { data: null, error: new FunctionsHttpError(res) };
  }
  const text = await res.text();
  if (!text) return { data: null, error: null };
  try {
    return { data: JSON.parse(text) as T, error: null };
  } catch {
    return { data: text as unknown as T, error: null };
  }
}
