import Stripe from "stripe";
import { createAdminClient, type Env } from "../env.ts";
import { json, notConfigured } from "../_shared/http.ts";
import { getStripe, planForPrice } from "../_shared/stripe.ts";

function toBillingStatus(status: Stripe.Subscription.Status): string {
  return status;
}

async function upsertFromSubscription(env: Env, subscription: Stripe.Subscription, organizationId: string) {
  const item = subscription.items.data[0];
  const { error } = await createAdminClient(env)
    .from("organization_billing")
    .update({
      plan: planForPrice(env, item?.price.id),
      status: toBillingStatus(subscription.status),
      seats: null,
      stripe_subscription_id: subscription.id,
      current_period_end: item ? new Date(item.current_period_end * 1000).toISOString() : null,
      cancel_at_period_end: subscription.cancel_at_period_end,
      updated_at: new Date().toISOString(),
    })
    .eq("organization_id", organizationId);
  if (error) throw new Error(`failed to update organization_billing: ${error.message}`);
}

export async function handleStripeWebhook(req: Request, env: Env): Promise<Response> {
  if (req.method !== "POST") return json({ error: "method not allowed" }, 405);

  const stripe = getStripe(env);
  const webhookSecret = env.STRIPE_WEBHOOK_SECRET;
  if (!stripe || !webhookSecret) {
    return notConfigured("Stripe webhook isn't configured yet.");
  }

  const signature = req.headers.get("Stripe-Signature");
  if (!signature) return json({ error: "missing Stripe-Signature header" }, 400);

  const body = await req.text();
  let event: Stripe.Event;
  try {
    event = await stripe.webhooks.constructEventAsync(
      body,
      signature,
      webhookSecret,
      undefined,
      Stripe.createSubtleCryptoProvider(),
    );
  } catch (err) {
    return json({ error: "invalid signature", detail: err instanceof Error ? err.message : String(err) }, 400);
  }

  try {
    switch (event.type) {
      case "checkout.session.completed": {
        const session = event.data.object as Stripe.Checkout.Session;
        const organizationId = session.metadata?.organization_id;
        if (!organizationId || typeof session.subscription !== "string") break;
        const subscription = await stripe.subscriptions.retrieve(session.subscription);
        await upsertFromSubscription(env, subscription, organizationId);
        break;
      }
      case "customer.subscription.updated": {
        const subscription = event.data.object as Stripe.Subscription;
        const organizationId = subscription.metadata?.organization_id;
        if (!organizationId) break;
        await upsertFromSubscription(env, subscription, organizationId);
        break;
      }
      case "customer.subscription.deleted": {
        const subscription = event.data.object as Stripe.Subscription;
        const organizationId = subscription.metadata?.organization_id;
        if (!organizationId) break;
        const { error } = await createAdminClient(env)
          .from("organization_billing")
          .update({
            plan: "free",
            status: "canceled",
            cancel_at_period_end: false,
            updated_at: new Date().toISOString(),
          })
          .eq("organization_id", organizationId);
        if (error) throw new Error(`failed to reset organization_billing: ${error.message}`);
        break;
      }
      default:
        break;
    }
  } catch (err) {
    return json({ error: "webhook handler failed", detail: err instanceof Error ? err.message : String(err) }, 500);
  }

  return json({ received: true }, 200);
}
