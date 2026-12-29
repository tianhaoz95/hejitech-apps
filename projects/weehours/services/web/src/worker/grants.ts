// Connected OAuth assistants (/api/grants): list, rename (custom label in KV), and disconnect.
// OAuth grants themselves live in OAUTH_KV via @cloudflare/workers-oauth-provider; user-chosen
// display names live beside them under `grant-label:<userId>:<grantId>`.
import type { OAuthHelpers } from "@cloudflare/workers-oauth-provider";

export interface GrantsDeps {
  oauth: Pick<OAuthHelpers, "listUserGrants" | "lookupClient" | "revokeGrant">;
  kv: Pick<KVNamespace, "get" | "put" | "delete">;
  sessionUser: (req: Request) => Promise<{ id: string } | null>;
}

const MAX_NAME = 60;

export const grantLabelKey = (userId: string, grantId: string) => `grant-label:${userId}:${grantId}`;

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });

/** Lists every grant for a user (paginates if there are many). */
export async function allUserGrants(oauth: GrantsDeps["oauth"], userId: string) {
  const out = [];
  let cursor: string | undefined;
  for (let i = 0; i < 20; i++) {
    const page = await oauth.listUserGrants(userId, cursor ? { cursor } : undefined);
    out.push(...page.items);
    if (!page.cursor) break;
    cursor = page.cursor;
  }
  return out;
}

/** Revokes every grant for a user and deletes any custom names they gave them. */
export async function revokeAllUserGrants(deps: Pick<GrantsDeps, "oauth" | "kv">, userId: string): Promise<void> {
  const items = await allUserGrants(deps.oauth, userId);
  await Promise.all(
    items.map(async (g) => {
      await deps.oauth.revokeGrant(g.id, userId);
      await deps.kv.delete(grantLabelKey(userId, g.id)).catch(() => {});
    }),
  );
}

export async function handleGrants(req: Request, url: URL, deps: GrantsDeps): Promise<Response> {
  const user = await deps.sessionUser(req);
  if (!user) return json({ error: "sign in required" }, 401);

  if (req.method === "GET" && url.pathname === "/api/grants") {
    const items = await allUserGrants(deps.oauth, user.id);
    const rows = await Promise.all(
      items.map(async (g) => {
        const [client, label] = await Promise.all([
          deps.oauth.lookupClient(g.clientId).catch(() => null),
          deps.kv.get(grantLabelKey(user.id, g.id)).catch(() => null),
        ]);
        const clientName = client?.clientName ?? null;
        return {
          id: g.id,
          name: label || clientName,
          client_name: clientName,
          client_uri: client?.clientUri ?? null,
          created_at: new Date(g.createdAt * 1000).toISOString(),
        };
      }),
    );
    return json(rows);
  }

  const m = url.pathname.match(/^\/api\/grants\/([^/]+)$/);
  if (!m) return json({ error: "not found" }, 404);
  const grantId = decodeURIComponent(m[1]);

  if (req.method === "PATCH") {
    const body = (await req.json().catch(() => null)) as { name?: unknown } | null;
    const raw = typeof body?.name === "string" ? body.name.trim() : "";
    if (!raw) return json({ error: "name is required" }, 400);
    if (raw.length > MAX_NAME) return json({ error: `name must be at most ${MAX_NAME} characters` }, 400);
    const items = await allUserGrants(deps.oauth, user.id);
    if (!items.some((g) => g.id === grantId)) return json({ error: "grant not found" }, 404);
    await deps.kv.put(grantLabelKey(user.id, grantId), raw);
    return json({ ok: true, id: grantId, name: raw });
  }

  if (req.method === "DELETE") {
    await deps.oauth.revokeGrant(grantId, user.id);
    await deps.kv.delete(grantLabelKey(user.id, grantId)).catch(() => {});
    return json({ ok: true });
  }

  return json({ error: "method not allowed" }, 405);
}
