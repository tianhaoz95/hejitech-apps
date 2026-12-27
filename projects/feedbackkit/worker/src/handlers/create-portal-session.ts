import { createCallerClient, type Env } from "../env.ts";
import { corsHeaders, json, notConfigured } from "../_shared/http.ts";
import { getStripe } from "../_shared/stripe.ts";

interface RequestBody {
  organization_id: string;
  return_url: string;
}

export async function handleCreatePortalSession(req: Request, env: Env): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method not allowed" }, 405);

  let body: RequestBody;
  try {
    body = (await req.json()) as RequestBody;
  } catch {
    return json({ error: "invalid JSON body" }, 400);
  }
  if (!body.organization_id || !body.return_url) {
    return json({ error: "missing required fields" }, 400);
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader) return json({ error: "missing Authorization header" }, 401);

  const callerClient = createCallerClient(env, { Authorization: authHeader });
  const { data: { user }, error: userError } = await callerClient.auth.getUser(authHeader.replace(/^Bearer\s+/i, ""));
  if (userError || !user) return json({ error: "unauthorized" }, 401);

  const { data: billing, error: billingError } = await callerClient
    .from("organization_billing")
    .select("stripe_customer_id")
    .eq("organization_id", body.organization_id)
    .single();
  if (billingError || !billing) {
    return json({ error: "unknown organization, or you're not a member of it" }, 403);
  }

  const stripe = getStripe(env);
  if (!stripe) {
    return notConfigured("Billing isn't set up yet — check back soon.");
  }

  if (!billing.stripe_customer_id) {
    return json({ error: "no_billing_account", message: "Subscribe to a plan first." }, 400);
  }

  const configuration = env.STRIPE_PORTAL_CONFIGURATION_ID || undefined;
  const session = await stripe.billingPortal.sessions.create({
    customer: billing.stripe_customer_id,
    return_url: body.return_url,
    ...(configuration ? { configuration } : {}),
  });

  return json({ url: session.url }, 200);
}
