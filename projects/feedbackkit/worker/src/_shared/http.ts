export const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-project-key, x-reporter-id, x-release-token, x-feedbackkit-token",
  "Access-Control-Allow-Methods": "POST, GET, OPTIONS, PUT, DELETE, HEAD",
};

export function json(body: unknown, status: number, extraHeaders?: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json", ...extraHeaders },
  });
}

/**
 * The one error shape every billing endpoint returns when Stripe hasn't
 * been configured yet (no STRIPE_SECRET_KEY/STRIPE_WEBHOOK_SECRET) — a
 * distinct `error` code the dashboard checks for specifically.
 */
export function notConfigured(message: string): Response {
  return json({ error: "billing_not_configured", message }, 501);
}
