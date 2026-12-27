import { corsHeaders, json } from "../_shared/http.ts";

export function handleSyncBillingSeats(req: Request): Response {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method not allowed" }, 405);
  return json({ synced: false }, 200);
}
