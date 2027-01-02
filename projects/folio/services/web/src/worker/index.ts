// The Folio site's Worker: Vite-built static pages (./dist), the API (/api/*) for the web app,
// rendered artifacts (/r/*, sandboxed), and the MCP server at /mcp guarded by OAuth 2.1
// (@cloudflare/workers-oauth-provider) and personal access tokens (`fol_…`).
import { AuthorizationError, OAuthProvider, type OAuthHelpers } from "@cloudflare/workers-oauth-provider";
import { handleApi } from "./api.ts";
import { handleMcp, type Caller } from "./mcp.ts";
import { notifyEvent } from "./push.ts";
import { handleRender } from "./render.ts";
import { handleNotification } from "./appstore.ts";
import { handleStripeWebhook } from "./billing.ts";
import { handleOg, withPreview } from "./og.ts";
import { setNotifier } from "./service.ts";
import { setFreeLimitsFrom, setSiteUrl } from "./plan.ts";
import { recordUsage } from "./retention.ts";
import { deliverEvent } from "./webhooks.ts";
import { admin, json, PREFIX, resolveAgentToken, supabaseUser, type Env as BaseEnv } from "./store.ts";

export interface Env extends BaseEnv {
  OAUTH_PROVIDER: OAuthHelpers;
}

interface Props {
  userId: string;
  via: "oauth" | "token";
  /** The OAuth client's registered name, or the token's name. */
  connection?: string;
}

const mcpHandler = {
  async fetch(req: Request, env: Env, ctx: ExecutionContext & { props?: Props }): Promise<Response> {
    const props = ctx.props;
    if (!props?.userId) return new Response("unauthorized", { status: 401 });
    const db = admin(env);
    const caller: Caller = {
      userId: props.userId,
      via: props.via,
      connection: props.connection ?? (props.via === "token" ? "Agent token" : "Agent"),
      countRequest: () => {
        const total = recordUsage(db, props.userId, "mcp");
        ctx.waitUntil(total);
        return total;
      },
    };
    return handleMcp(req, caller, db, env);
  },
};

function withoutLocation(headers: Headers): Headers {
  const h = new Headers(headers);
  h.delete("Location");
  return h;
}

async function authorize(req: Request, env: Env): Promise<Response> {
  const oauth = env.OAUTH_PROVIDER;
  try {
    if (req.method === "GET") {
      const authReq = await oauth.parseAuthRequest(req);
      const d = await oauth.describeConsent(authReq);
      const consent = await oauth.beginConsent(authReq);
      const page = new URL("/oauth/consent/", req.url);
      page.searchParams.set("handle", consent.handle);
      page.searchParams.set("client", d.clientName);
      if (d.clientDomain) page.searchParams.set("domain", d.clientDomain);
      page.searchParams.set("redirect_host", d.redirectHost);
      if (d.redirectIsLoopback) page.searchParams.set("loopback", "1");
      consent.headers.set("Location", page.toString());
      consent.headers.set("Cache-Control", "no-store");
      return new Response(null, { status: 302, headers: consent.headers });
    }
    if (req.method !== "POST") return json({ error: "method not allowed" }, 405);

    const body = (await req.json().catch(() => ({}))) as { handle?: string; decision?: string };
    const handle = String(body.handle ?? "");
    if (body.decision === "deny") {
      const denied = await oauth.denyConsent(req, handle);
      return json({ redirectTo: denied.headers.get("Location") }, 200, withoutLocation(denied.headers));
    }
    if (body.decision !== "approve") return json({ error: "decision must be approve or deny" }, 400);

    const user = await supabaseUser(env, req);
    if (!user) return json({ error: "Your session expired. Sign in again." }, 401);
    const approved = await oauth.approveConsent(req, handle, { scope: ["mcp"] });
    const client = await oauth.lookupClient(approved.request.clientId).catch(() => null);
    const props: Props = { userId: user.id, via: "oauth", connection: client?.clientName?.slice(0, 80) || "Agent" };
    const { redirectTo } = await oauth.completeAuthorization({
      request: approved.request,
      userId: user.id,
      metadata: { email: user.email },
      scope: approved.request.scope,
      props,
    });
    return json({ redirectTo }, 200, approved.headers);
  } catch (error) {
    if (error instanceof AuthorizationError) {
      if (req.method === "GET" && error.redirectTo) return Response.redirect(error.redirectTo, 302);
      const problem = new URL("/oauth/consent/", req.url);
      problem.searchParams.set("error", error.description ?? "This request is invalid or expired.");
      return req.method === "GET"
        ? Response.redirect(problem.toString(), 302)
        : json({ error: problem.searchParams.get("error"), redirectTo: error.redirectTo ?? null }, 400);
    }
    throw error;
  }
}

async function grants(req: Request, env: Env, url: URL): Promise<Response> {
  const user = await supabaseUser(env, req);
  if (!user) return json({ error: "sign in required" }, 401);
  const oauth = env.OAUTH_PROVIDER;
  if (req.method === "GET" && url.pathname === "/api/grants") {
    const { items } = await oauth.listUserGrants(user.id);
    const rows = await Promise.all(
      items.map(async (g) => {
        const client = await oauth.lookupClient(g.clientId).catch(() => null);
        return { id: g.id, client_name: client?.clientName ?? null, created_at: new Date(g.createdAt * 1000).toISOString() };
      })
    );
    return json(rows);
  }
  const m = url.pathname.match(/^\/api\/grants\/([^/]+)$/);
  if (req.method === "DELETE" && m) {
    await oauth.revokeGrant(decodeURIComponent(m[1]), user.id);
    return json({ ok: true });
  }
  return json({ error: "not found" }, 404);
}

/** Static page for a path (the artifact page serves every /a/<slug>/… URL). */
function asset(env: Env, req: Request, path: string): Promise<Response> {
  const u = new URL(req.url);
  u.pathname = path;
  u.search = "";
  // No conditional headers: the rewritten response must always carry the page's body.
  const headers = new Headers(req.headers);
  headers.delete("If-None-Match");
  headers.delete("If-Modified-Since");
  return env.ASSETS.fetch(new Request(u.toString(), { headers }));
}

const app = {
  async fetch(req: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const url = new URL(req.url);
    if (url.pathname === "/authorize") return authorize(req, env);
    if (url.pathname.startsWith("/r/")) return handleRender(req, env, admin(env), url);
    if (url.pathname.startsWith("/og/") && req.method === "GET") return handleOg(req, env, admin(env), url);
    // The stores tell us about renewals, cancellations and refunds (billing.ts, appstore.ts).
    if (url.pathname === "/stripe/webhook" && req.method === "POST") return handleStripeWebhook(env, admin(env), req);
    if (url.pathname === "/appstore/notifications" && req.method === "POST") {
      const r = await handleNotification(admin(env), await req.json().catch(() => null));
      console.log("appstore notification", r.result);
      return json({ ok: r.status === 200, result: r.result }, r.status);
    }
    if (url.pathname === "/api/grants" || url.pathname.startsWith("/api/grants/")) return grants(req, env, url);
    if (url.pathname === "/api/account" && req.method === "DELETE") {
      const user = await supabaseUser(env, req);
      if (user) {
        const { items } = await env.OAUTH_PROVIDER.listUserGrants(user.id);
        await Promise.all(items.map((g) => env.OAUTH_PROVIDER.revokeGrant(g.id, user.id)));
      }
    }
    if (url.pathname.startsWith("/api/")) return handleApi(req, env, url, ctx);
    if (/^\/a\/[^/]+(\/.*)?$/.test(url.pathname)) {
      const res = await asset(env, req, "/a/");
      const h = new Headers(res.headers);
      h.set("Cache-Control", "no-cache");
      h.delete("ETag");
      // Link previews (og.ts): what Slack, iMessage and friends show for a pasted link.
      return withPreview(env, admin(env), url.pathname.split("/")[2], new Response(res.body, { status: res.status, headers: h }));
    }
    return env.ASSETS.fetch(req);
  },
};

let provider: OAuthProvider<Env> | null = null;
let providerFor = "";

function getProvider(env: Env): OAuthProvider<Env> {
  if (provider && providerFor === env.PUBLIC_URL) return provider;
  const resource = `${env.PUBLIC_URL}/mcp`;
  providerFor = env.PUBLIC_URL;
  provider = new OAuthProvider<Env>({
    apiRoute: "/mcp",
    apiHandler: mcpHandler as never,
    defaultHandler: app as never,
    authorizeEndpoint: "/authorize",
    tokenEndpoint: "/token",
    clientRegistrationEndpoint: "/register",
    scopesSupported: ["mcp", "offline_access"],
    requiredScopes: ["mcp"],
    resourceMetadata: { resource, authorization_servers: [env.PUBLIC_URL], resource_name: "Folio" },
    // A day, not an hour: every renewal is 2 KV writes, and the account shares 1,000 a day across all
    // products (decisions #23). Disconnecting an agent deletes its tokens, whatever their age.
    accessTokenTTL: 86400,
    refreshTokenTTL: 90 * 86400,
    resolveExternalToken: async ({ token, env: e }) => {
      if (!token.startsWith(PREFIX.agent)) return null;
      const t = await resolveAgentToken(admin(e as Env), token);
      if (!t) return null;
      const props: Props = { userId: t.userId, via: "token", connection: t.name };
      return { props, audience: resource };
    },
  });
  return provider;
}

export default {
  fetch: (req: Request, env: Env, ctx: ExecutionContext) => {
    setSiteUrl(env.PUBLIC_URL);
    setFreeLimitsFrom(env.FREE_LIMITS_FROM);
    setNotifier((e) => Promise.all([notifyEvent(env, admin(env), e), deliverEvent(env, admin(env), e)]));
    return getProvider(env).fetch(req, env, ctx);
  },
} satisfies ExportedHandler<Env>;
