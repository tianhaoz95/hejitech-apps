// FeedbackKit Cloudflare Worker: serves the 16 `/functions/v1/*` backend
// endpoints (moved off Supabase Edge Functions when joining the shared HEJI
// Supabase project) and falls back to the static SPA dashboard (`ASSETS`).
import type { Env } from "./env.ts";
import { corsHeaders, json } from "./_shared/http.ts";
import { handleAttachPreview } from "./handlers/attach-preview.ts";
import { handleCiRelease } from "./handlers/ci-release.ts";
import { handleCleanupPreviews } from "./handlers/cleanup-previews.ts";
import { handleCreateCheckoutSession } from "./handlers/create-checkout-session.ts";
import { handleCreateGitHubIssue } from "./handlers/create-github-issue.ts";
import { handleCreatePortalSession } from "./handlers/create-portal-session.ts";
import { handleFeedbackScreenshot } from "./handlers/feedback-screenshot.ts";
import { handleGitHubUserAuth } from "./handlers/github-user-auth.ts";
import { handleGitHubWebhook } from "./handlers/github-webhook.ts";
import { handleIngestFeedback } from "./handlers/ingest-feedback.ts";
import { handlePrStatus } from "./handlers/pr-status.ts";
import { handleReporterUpdates } from "./handlers/reporter-updates.ts";
import { handleSendPush } from "./handlers/send-push.ts";
import { handleStripeWebhook } from "./handlers/stripe-webhook.ts";
import { handleSyncBillingSeats } from "./handlers/sync-billing-seats.ts";
import { handleTestSessions } from "./handlers/test-sessions.ts";

type Handler = (req: Request, env: Env) => Response | Promise<Response>;

const FUNCTIONS: Record<string, Handler> = {
  "attach-preview": handleAttachPreview,
  "ci-release": handleCiRelease,
  "cleanup-previews": handleCleanupPreviews,
  "create-checkout-session": handleCreateCheckoutSession,
  "create-github-issue": handleCreateGitHubIssue,
  "create-portal-session": handleCreatePortalSession,
  "feedback-screenshot": handleFeedbackScreenshot,
  "github-user-auth": handleGitHubUserAuth,
  "github-webhook": handleGitHubWebhook,
  "ingest-feedback": handleIngestFeedback,
  "pr-status": handlePrStatus,
  "reporter-updates": handleReporterUpdates,
  "send-push": handleSendPush,
  "stripe-webhook": handleStripeWebhook,
  "sync-billing-seats": (req) => handleSyncBillingSeats(req),
  "test-sessions": handleTestSessions,
};

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    const fnMatch = url.pathname.match(/^\/functions\/v1\/([a-z0-9-]+)\/?$/);
    if (fnMatch) {
      const handler = FUNCTIONS[fnMatch[1]];
      if (!handler) {
        if (request.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
        return json({ error: "not_found" }, 404);
      }
      return await handler(request, env);
    }

    // SPA fallback for the static dashboard (see web/worker.js history).
    const isPageNavigation =
      (request.method === "GET" || request.method === "HEAD") &&
      !/\.[a-z0-9]+$/i.test(url.pathname) &&
      (request.headers.get("Sec-Fetch-Mode") === "navigate" ||
        (request.headers.get("Accept") ?? "").includes("text/html"));
    if (!isPageNavigation) return env.ASSETS.fetch(request);
    return env.ASSETS.fetch(
      new Request(new URL("/", url), { method: request.method, headers: request.headers }),
    );
  },
};
