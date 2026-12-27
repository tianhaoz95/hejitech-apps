import { createAdminClient, createCallerClient, type Env } from "../env.ts";
import { corsHeaders, json, notConfigured } from "../_shared/http.ts";
import { type BillingInterval, getIndiePriceId, getStripe } from "../_shared/stripe.ts";

interface RequestBody {
  organization_id: string;
  success_url: string;
  cancel_url: string;
  interval?: BillingInterval;
}

export async function handleCreateCheckoutSession(req: Request, env: Env): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method not allowed" }, 405);

  let body: RequestBody;
  try {
    body = (await req.json()) as RequestBody;
  } catch {
    return json({ error: "invalid JSON body" }, 400);
  }
  if (!body.organization_id || !body.success_url || !body.cancel_url) {
    return json({ error: "missing required fields" }, 400);
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader) return json({ error: "missing Authorization header" }, 401);

  const callerClient = createCallerClient(env, { Authorization: authHeader });
  const { data: { user }, error: userError } = await callerClient.auth.getUser(authHeader.replace(/^Bearer\s+/i, ""));
  if (userError || !user) return json({ error: "unauthorized" }, 401);

  const { data: org, error: orgError } = await callerClient
    .from("organizations")
    .select("id")
    .eq("id", body.organization_id)
    .single();
  if (orgError || !org) {
    return json({ error: "unknown organization, or you're not a member of it" }, 403);
  }

  const { data: isOwner } = await callerClient.rpc("is_org_owner", { p_org_id: body.organization_id });
  if (!isOwner) {
    return json({ error: "only an owner can change the plan", message: "Only an owner can change the plan." }, 403);
  }

  const stripe = getStripe(env);
  const priceId = getIndiePriceId(env, body.interval === "year" ? "year" : "month");
  if (!stripe || !priceId) {
    return notConfigured("Billing isn't set up yet — check back soon.");
  }

  const admin = createAdminClient(env);

  const { data: billing, error: billingError } = await admin
    .from("organization_billing")
    .select("stripe_customer_id")
    .eq("organization_id", body.organization_id)
    .single();
  if (billingError) {
    return json({ error: "failed to load billing account", detail: billingError.message }, 500);
  }

  let customerId = billing.stripe_customer_id as string | null;
  if (customerId) {
    const existing = await stripe.customers.retrieve(customerId).catch(() => null);
    if (!existing || existing.deleted) customerId = null;
  }
  if (!customerId) {
    const customer = await stripe.customers.create({
      metadata: { organization_id: body.organization_id },
    });
    customerId = customer.id;
    const { error: updateError } = await admin
      .from("organization_billing")
      .update({ stripe_customer_id: customerId })
      .eq("organization_id", body.organization_id);
    if (updateError) {
      return json({ error: "failed to save Stripe customer", detail: updateError.message }, 500);
    }
  }

  const session = await stripe.checkout.sessions.create({
    mode: "subscription",
    customer: customerId,
    line_items: [{ price: priceId, quantity: 1 }],
    allow_promotion_codes: true,
    payment_method_collection: "if_required",
    success_url: body.success_url,
    cancel_url: body.cancel_url,
    metadata: { organization_id: body.organization_id },
    subscription_data: { metadata: { organization_id: body.organization_id, plan: "indie" } },
  });

  return json({ url: session.url }, 200);
}
