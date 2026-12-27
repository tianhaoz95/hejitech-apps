import type { supabase as supabaseInstance } from "@/lib/supabase";

type FeedbackKitSupabase = typeof supabaseInstance;
let client: Promise<FeedbackKitSupabase> | undefined;

/**
 * The browser Supabase client (lib/supabase.ts), loaded on first use. supabase-js is most of the
 * entry script's weight, so code that runs on the landing page (the auth provider, analytics)
 * goes through this instead of importing it, and the landing page paints without waiting for it.
 * Dashboard code, already in lazily loaded chunks, imports lib/supabase directly.
 */
export function loadSupabase(): Promise<FeedbackKitSupabase> {
  return (client ??= import("@/lib/supabase").then((m) => m.supabase));
}
