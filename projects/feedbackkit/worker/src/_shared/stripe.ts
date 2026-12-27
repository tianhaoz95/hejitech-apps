import Stripe from "stripe";
import type { Env } from "../env.ts";

export function getStripe(env: Env): Stripe | null {
  const key = env.STRIPE_SECRET_KEY;
  if (!key) return null;
  return new Stripe(key, {
    apiVersion: "2025-08-27.basil",
    httpClient: Stripe.createFetchHttpClient(),
  });
}

export type BillingInterval = "month" | "year";

export function getIndiePriceId(env: Env, interval: BillingInterval): string | null {
  return (interval === "year" ? env.STRIPE_PRICE_ID_INDIE_ANNUAL : env.STRIPE_PRICE_ID_INDIE_MONTHLY) ?? null;
}

export function planForPrice(env: Env, priceId: string | undefined): "indie" | "team" {
  const indie = [env.STRIPE_PRICE_ID_INDIE_MONTHLY, env.STRIPE_PRICE_ID_INDIE_ANNUAL];
  return priceId && indie.includes(priceId) ? "indie" : "team";
}
