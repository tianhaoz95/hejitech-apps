import type { Env } from "../env.ts";

export interface ApnsConfig {
  keyId: string;
  teamId: string;
  privateKeyPem: string;
  bundleId: string;
}

export const DEFAULT_APNS_BUNDLE_ID = "com.feedbackkit.developer";

export function getApnsConfig(env: Env): ApnsConfig | null {
  const keyId = env.APNS_KEY_ID;
  const teamId = env.APNS_TEAM_ID;
  const privateKeyPem = env.APNS_PRIVATE_KEY;
  if (!keyId || !teamId || !privateKeyPem) return null;
  return {
    keyId,
    teamId,
    privateKeyPem: privateKeyPem.replace(/\\n/g, "\n"),
    bundleId: env.APNS_BUNDLE_ID || DEFAULT_APNS_BUNDLE_ID,
  };
}

function base64url(bytes: Uint8Array | string): string {
  const raw = typeof bytes === "string" ? new TextEncoder().encode(bytes) : bytes;
  let binary = "";
  for (const b of raw) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function importPrivateKey(pem: string): Promise<CryptoKey> {
  const body = pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(body), (c) => c.charCodeAt(0));
  return await crypto.subtle.importKey("pkcs8", der, { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
}

let cachedToken: { keyId: string; value: string; issuedAt: number } | null = null;

async function providerToken(config: ApnsConfig): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (cachedToken && cachedToken.keyId === config.keyId && now - cachedToken.issuedAt < 45 * 60) {
    return cachedToken.value;
  }

  const header = base64url(JSON.stringify({ alg: "ES256", kid: config.keyId }));
  const claims = base64url(JSON.stringify({ iss: config.teamId, iat: now }));
  const key = await importPrivateKey(config.privateKeyPem);
  const signature = new Uint8Array(
    await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(`${header}.${claims}`)),
  );
  const value = `${header}.${claims}.${base64url(signature)}`;
  cachedToken = { keyId: config.keyId, value, issuedAt: now };
  return value;
}

export interface ApnsResult {
  ok: boolean;
  status: number;
  reason?: string;
  unregistered: boolean;
}

export async function sendApns(
  config: ApnsConfig,
  deviceToken: string,
  environment: "sandbox" | "production",
  payload: Record<string, unknown>,
  options: { collapseId?: string } = {},
): Promise<ApnsResult> {
  const host = environment === "sandbox" ? "api.sandbox.push.apple.com" : "api.push.apple.com";
  const headers: Record<string, string> = {
    authorization: `bearer ${await providerToken(config)}`,
    "apns-topic": config.bundleId,
    "apns-push-type": "alert",
    "apns-priority": "10",
    "content-type": "application/json",
  };
  if (options.collapseId) headers["apns-collapse-id"] = options.collapseId.slice(0, 64);

  const res = await fetch(`https://${host}/3/device/${deviceToken}`, {
    method: "POST",
    headers,
    body: JSON.stringify(payload),
  });
  if (res.ok) return { ok: true, status: res.status, unregistered: false };

  const reason = ((await res.json().catch(() => ({}))) as { reason?: string }).reason;
  const unregistered = res.status === 410 || reason === "BadDeviceToken" || reason === "Unregistered";
  return { ok: false, status: res.status, reason, unregistered };
}
