// GET/PATCH/DELETE /api/grants (src/worker/grants.ts) with stubbed OAuthProvider and KV.
import { describe, expect, it } from "vitest";
import { grantLabelKey, handleGrants, revokeAllUserGrants, type GrantsDeps } from "../src/worker/grants.ts";

interface FakeGrant {
  id: string;
  clientId: string;
  userId: string;
  scope: string[];
  createdAt: number;
}

function makeDeps(initialGrants: FakeGrant[] = []) {
  const store = new Map<string, string>();
  let grants = [...initialGrants];
  const clients: Record<string, { clientName?: string; clientUri?: string }> = {
    c1: { clientName: "Claude", clientUri: "https://claude.ai" },
    c2: { clientName: "ChatGPT" },
  };
  const deps: GrantsDeps = {
    sessionUser: async (req) => {
      const auth = req.headers.get("Authorization");
      if (auth === "Bearer u1") return { id: "u1" };
      if (auth === "Bearer u2") return { id: "u2" };
      return null;
    },
    oauth: {
      listUserGrants: async (userId) => ({ items: grants.filter((g) => g.userId === userId) }),
      lookupClient: async (clientId) => (clients[clientId] ? ({ clientId, redirectUris: [], tokenEndpointAuthMethod: "none", ...clients[clientId] } as never) : null),
      revokeGrant: async (grantId, userId) => {
        grants = grants.filter((g) => !(g.id === grantId && g.userId === userId));
      },
    },
    kv: {
      get: (async (key: string) => store.get(key) ?? null) as never,
      put: (async (key: string, value: string) => void store.set(key, value)) as never,
      delete: (async (key: string) => void store.delete(key)) as never,
    },
  };
  return { deps, store, grants: () => grants };
}

const req = (method: string, path: string, auth?: string, body?: unknown) => {
  const url = new URL(`https://weehours.hejitech.workers.dev${path}`);
  const headers: Record<string, string> = {};
  if (auth) headers.Authorization = auth;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  return { req: new Request(url, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined }), url };
};

describe("grants API", () => {
  it("requires a session", async () => {
    const { deps } = makeDeps();
    const { req: r, url } = req("GET", "/api/grants");
    expect((await handleGrants(r, url, deps)).status).toBe(401);
  });

  it("lists grants with client_name by default and custom name after PATCH", async () => {
    const { deps, store } = makeDeps([
      { id: "g1", clientId: "c1", userId: "u1", scope: ["mcp"], createdAt: 1700000000 },
    ]);

    const list1 = req("GET", "/api/grants", "Bearer u1");
    const r1 = await handleGrants(list1.req, list1.url, deps);
    expect(r1.status).toBe(200);
    expect(await r1.json()).toEqual([
      { id: "g1", name: "Claude", client_name: "Claude", client_uri: "https://claude.ai", created_at: "2023-11-14T22:13:20.000Z" },
    ]);

    const patch = req("PATCH", "/api/grants/g1", "Bearer u1", { name: "  Work MacBook Claude  " });
    const rp = await handleGrants(patch.req, patch.url, deps);
    expect(rp.status).toBe(200);
    expect(await rp.json()).toEqual({ ok: true, id: "g1", name: "Work MacBook Claude" });
    expect(store.get(grantLabelKey("u1", "g1"))).toBe("Work MacBook Claude");

    const list2 = req("GET", "/api/grants", "Bearer u1");
    const r2 = await handleGrants(list2.req, list2.url, deps);
    expect(await r2.json()).toEqual([
      { id: "g1", name: "Work MacBook Claude", client_name: "Claude", client_uri: "https://claude.ai", created_at: "2023-11-14T22:13:20.000Z" },
    ]);
  });

  it("validates name and ownership on PATCH", async () => {
    const { deps } = makeDeps([
      { id: "g1", clientId: "c1", userId: "u1", scope: ["mcp"], createdAt: 1700000000 },
    ]);

    const empty = req("PATCH", "/api/grants/g1", "Bearer u1", { name: "   " });
    expect((await handleGrants(empty.req, empty.url, deps)).status).toBe(400);

    const long = req("PATCH", "/api/grants/g1", "Bearer u1", { name: "a".repeat(61) });
    expect((await handleGrants(long.req, long.url, deps)).status).toBe(400);

    const otherUser = req("PATCH", "/api/grants/g1", "Bearer u2", { name: "Hijack" });
    expect((await handleGrants(otherUser.req, otherUser.url, deps)).status).toBe(404);

    const missing = req("PATCH", "/api/grants/nope", "Bearer u1", { name: "Ghost" });
    expect((await handleGrants(missing.req, missing.url, deps)).status).toBe(404);
  });

  it("deletes custom label on DELETE and revokeAllUserGrants", async () => {
    const { deps, store } = makeDeps([
      { id: "g1", clientId: "c1", userId: "u1", scope: ["mcp"], createdAt: 1700000000 },
      { id: "g2", clientId: "c2", userId: "u1", scope: ["mcp"], createdAt: 1700000010 },
    ]);
    store.set(grantLabelKey("u1", "g1"), "Home Claude");
    store.set(grantLabelKey("u1", "g2"), "Phone ChatGPT");

    const del = req("DELETE", "/api/grants/g1", "Bearer u1");
    expect((await handleGrants(del.req, del.url, deps)).status).toBe(200);
    expect(store.has(grantLabelKey("u1", "g1"))).toBe(false);
    expect(store.has(grantLabelKey("u1", "g2"))).toBe(true);

    await revokeAllUserGrants(deps, "u1");
    expect(store.has(grantLabelKey("u1", "g2"))).toBe(false);
  });
});
