// One fetch-style handler for every route: (Request) => Response. Node serves it today
// (src/node/server.ts); a Cloudflare Worker or a Deno/Supabase function can export it unchanged.
import { ApiError, type Flightplan } from "./service.ts";
import { handleRpc } from "./mcp.ts";
import type { Ctx } from "./types.ts";

const MAX_BODY = 1_000_000;

const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers } });

const err = (status: number, code: string, message: string) => json({ error: { code, message } }, status);

async function body(req: Request): Promise<unknown> {
  const text = await req.text();
  if (text.length > MAX_BODY) throw new ApiError("too_large", "Request body is too large", 413);
  if (!text) return {};
  try { return JSON.parse(text); } catch { throw new ApiError("bad_json", "Body must be JSON", 400); }
}

function bearer(req: Request) {
  const h = req.headers.get("authorization") ?? "";
  const m = /^Bearer\s+(.+)$/i.exec(h);
  return m ? m[1] : null;
}

type Route = { method: string; re: RegExp; role: "device" | "agent" | "any" | "none"; fn: (fp: Flightplan, ctx: Ctx, m: RegExpExecArray, req: Request, url: URL) => Promise<unknown> };

const R = (method: string, path: string, role: Route["role"], fn: Route["fn"]): Route =>
  ({ method, re: new RegExp(`^${path.replace(/:(\w+)/g, "(?<$1>[A-Za-z0-9_-]+)")}$`), role, fn });

const id = (m: RegExpExecArray) => m.groups!.id!;
const q = (url: URL) => Object.fromEntries(url.searchParams);

const ROUTES: Route[] = [
  // The phone app (device tokens).
  R("GET", "/api/state", "device", (fp, c, _m, _r, u) => fp.state(c, q(u))),
  R("PATCH", "/api/settings", "device", async (fp, c, _m, r) => fp.updateSettings(c, await body(r))),
  R("POST", "/api/entries", "device", async (fp, c, _m, r) => fp.createEntry(c, await body(r))),
  R("PUT", "/api/entries/import", "device", async (fp, c, _m, r) => fp.importEntries(c, await body(r))),
  R("PATCH", "/api/entries/:id", "device", async (fp, c, m, r) => fp.updateEntry(c, id(m), await body(r))),
  R("DELETE", "/api/entries/:id", "device", (fp, c, m) => fp.deleteEntry(c, id(m))),
  R("PATCH", "/api/blocks/:id", "device", async (fp, c, m, r) => fp.moveBlock(c, { ...(await body(r) as object), block_id: id(m) })),
  R("DELETE", "/api/blocks/:id", "device", (fp, c, m) => fp.deleteBlock(c, id(m))),
  R("POST", "/api/plans/:id/accept", "device", (fp, c, m) => fp.decidePlan(c, id(m), true)),
  R("POST", "/api/plans/:id/reject", "device", (fp, c, m) => fp.decidePlan(c, id(m), false)),
  R("POST", "/api/plans/:id/undo", "device", (fp, c, m) => fp.undoPlan(c, id(m))),
  R("POST", "/api/landings/:id/start-review", "device", (fp, c, m) => fp.startReview(c, id(m))),
  R("POST", "/api/landings/:id/decide", "device", async (fp, c, m, r) => fp.decide(c, id(m), await body(r))),
  R("POST", "/api/tasks", "device", async (fp, c, _m, r) => fp.createTask(c, await body(r))),
  R("PATCH", "/api/tasks/:id", "device", async (fp, c, m, r) => fp.updateTask(c, id(m), await body(r))),
  R("POST", "/api/runs/:id/cancel", "device", (fp, c, m) => fp.cancelRun(c, id(m))),
  R("POST", "/api/runs/:id/dismiss", "device", (fp, c, m) => fp.dismissRun(c, id(m))),
  R("PUT", "/api/routine", "device", async (fp, c, _m, r) => fp.setRoutine(c, await body(r))),
  R("POST", "/api/routine/:id/accept", "device", (fp, c, m) => fp.decideRoutine(c, id(m), true)),
  R("POST", "/api/routine/:id/reject", "device", (fp, c, m) => fp.decideRoutine(c, id(m), false)),
  R("POST", "/api/agents", "device", async (fp, c, _m, r) => {
    const out = await fp.createAgent(c.user, await body(r));
    return { ...out, setup: setupFor(fp, r, out.token) };
  }),
  R("DELETE", "/api/agents/:id", "device", (fp, c, m) => fp.revokeAgent(c, id(m))),
  R("POST", "/api/devices/self/revoke", "device", (fp, c) => fp.revokeDevice(c)),
  // Pairing and discovery (no token).
  R("GET", "/api/info", "none", async (fp) => fp.info()),
  R("POST", "/api/pair", "none", async (fp, _c, _m, r) => fp.pair(await body(r))),
  // Claude Code hooks: `curl … --data-binary @-` with the hook's stdin JSON (agent token).
  R("POST", "/hooks/claude-code", "agent", async (fp, c, _m, r) => fp.hookEvent(c, await body(r))),
];

export function publicUrl(fp: Flightplan, req: Request) {
  return fp.publicUrl ?? new URL(req.url).origin;
}

/** What the app shows after making an agent token: copy-paste setup for Claude Code and others. */
export function setupFor(fp: Flightplan, req: Request, token: string) {
  const base = publicUrl(fp, req);
  return {
    mcp_url: `${base}/mcp`,
    claude_code: `claude mcp add --transport http flightplan ${base}/mcp --header "Authorization: Bearer ${token}"`,
    hook_url: `${base}/hooks/claude-code`,
    hooks_json: {
      hooks: Object.fromEntries(["Notification", "Stop", "UserPromptSubmit"].map((e) => [e, [{ hooks: [{ type: "command", command: `curl -s -m 3 -X POST -H 'Authorization: Bearer ${token}' -H 'content-type: application/json' --data-binary @- ${base}/hooks/claude-code >/dev/null || true` }] }]])),
    },
  };
}

export async function handle(fp: Flightplan, req: Request): Promise<Response> {
  const url = new URL(req.url);
  try {
    if (url.pathname === "/health" || url.pathname === "/") {
      return json({ ok: true, ...fp.info() });
    }
    if (url.pathname === "/mcp") {
      if (req.method === "GET" || req.method === "DELETE") return new Response(null, { status: 405, headers: { allow: "POST" } });
      if (req.method !== "POST") return err(405, "method", "Use POST");
      const ctx = await fp.auth(bearer(req));
      if (!ctx || ctx.role !== "agent") {
        return json({ error: { code: "unauthorized", message: "Flightplan's MCP needs an agent token: make one in the app (Settings → Agents) or with `flightplan agent add`." } }, 401, { "www-authenticate": 'Bearer realm="flightplan"' });
      }
      const msg = await body(req);
      if (Array.isArray(msg)) {
        const out = (await Promise.all(msg.map((m) => handleRpc(fp, ctx, m)))).filter((x) => x !== null);
        return out.length ? json(out) : new Response(null, { status: 202 });
      }
      const out = await handleRpc(fp, ctx, msg as Record<string, unknown>);
      return out === null ? new Response(null, { status: 202 }) : json(out);
    }
    for (const r of ROUTES) {
      const m = r.re.exec(url.pathname);
      if (!m) continue;
      if (r.method !== req.method) continue;
      let ctx: Ctx | null = null;
      if (r.role !== "none") {
        ctx = await fp.auth(bearer(req));
        if (!ctx) return err(401, "unauthorized", "Missing or revoked token");
        if (r.role !== "any" && ctx.role !== r.role) return err(403, "forbidden", `This needs a ${r.role} token`);
      }
      return json(await r.fn(fp, ctx!, m, req, url));
    }
    return ROUTES.some((r) => r.re.test(url.pathname)) ? err(405, "method", "Method not allowed") : err(404, "not_found", "No such route");
  } catch (e) {
    if (e instanceof ApiError) return err(e.status, e.code, e.message);
    console.error(e);
    return err(500, "internal", "Something went wrong");
  }
}
