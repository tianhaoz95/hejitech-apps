import type { Env } from "./env.js";
import { completeGrant, errorPage, handleAuthorize } from "./auth/authorize.js";
import { devSession, devSignInAllowed, finishOAuth, isProvider, OAuthCallbackError, safeReturnPath, startOAuth } from "./auth/oauth.js";
import { userFromAccessToken } from "./auth/supabase.js";
import { clearSessionCookie, makeSessionCookie, readSession } from "./auth/session.js";
import { availablePlans, createCheckout, createPortal, handleStripeWebhook, stripe, StripeError, type Plan } from "./lib/stripe.js";
import { createApiToken, resolveApiToken } from "./auth/tokens.js";
import { verifySignedPath } from "./lib/crypto.js";
import { appleKey, revokeIfPossible } from "./lib/apple.js";
import { reviewSignIn } from "./auth/review.js";
import { Db, eq } from "./lib/db.js";
import { LIMITS, type Manifest } from "@waypack/bundle-schema";
import { onlineTilesUrl } from "./lib/planet.js";
import { planDetails, planFor } from "./lib/entitlements.js";
import { handleNotification, purchaseActive, recordTransactions } from "./lib/appstore.js";
import { deviceMaps, ensureExtractsForUser, deviceTiles, ensureTripExtracts, tripStatus, type ExtractRow, type TripRow } from "./lib/pipeline.js";
import { serveStored, signedFileUrl } from "./lib/storage.js";
import { recutExpired } from "./lib/tiles.js";
import { deleteTripData } from "./mcp/tools.js";
import { homePage } from "./pages.js";
import { handleMacDownload } from "./lib/releases.js";
import { proxyTiles } from "./lib/hosted.js";
import { deletePreview, listPreviews, PreviewError, previewOrigin, publishPreview } from "./lib/previews.js";
import { listShares, publicSummary, ShareError, shareByToken, shareTrip, unshareTrip } from "./lib/shares.js";
import { clearBlocks, reportTemplate, ReportError, type ReportInput } from "./lib/reports.js";
import { deleteTemplate, filterCards, homeFeed, listCard, listMyTemplates, matchReasons, parseQuery, publicTemplate, publishedCards, setTemplateStatus, templateBySlug, TemplateError } from "./lib/templates.js";
import { acceptInvite, companionTrips, createInvite, inviteSummary, listMembers, MemberError, removeMember, revokeInvite, tripAccess } from "./lib/members.js";
import { AdminError, getAdminOverview, getAdminUserDetail, getAdminUsers, isAdmin, parseDays, parseLimit, requireAdmin } from "./lib/admin.js";

const jsonErr = (status: number, error: string, extra: Record<string, unknown> = {}) => Response.json({ error, ...extra }, { status });

/** Everything that isn't /mcp or the OAuth endpoints: authorize page, uploads, file downloads, app REST API. */
export async function handleApp(req: Request, env: Env): Promise<Response> {
  const url = new URL(req.url);
  const path = url.pathname;

  if (path === "/healthz") return Response.json({ ok: true });
  if (path === "/stripe/webhook" && req.method === "POST") return handleStripeWebhook(env, req);
  // App Store Server Notifications V2 (renewals, expiries, refunds), signed by Apple: lib/appstore.ts.
  if (path === "/appstore/notifications" && req.method === "POST") {
    const db = new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY);
    const r = await handleNotification(db, await req.json().catch(() => null));
    console.log("appstore notification", r.result);
    if (r.becamePro && r.userId) await ensureExtractsForUser(env, db, r.userId);
    return Response.json({ ok: r.status < 300, result: r.result }, { status: r.status });
  }
  if (path === "/authorize") return handleAuthorize(req, env);

  // Sign in with Google / Apple (portal). The MCP authorize page starts the same flow via POST.
  if (path === "/auth/start" && req.method === "GET") {
    const provider = url.searchParams.get("provider");
    if (!isProvider(provider)) return jsonErr(400, "provider must be google or apple");
    return startOAuth(env, req, { purpose: "portal", provider, returnTo: safeReturnPath(url.searchParams.get("return")) });
  }
  if (path === "/auth/callback" && req.method === "GET") {
    try {
      const r = await finishOAuth(env, req);
      if (r.pending.purpose === "mcp" && r.pending.handle) return completeGrant(env, req, r.pending.handle, r.userId, r.email, r.headers);
      r.headers.set("Location", safeReturnPath(r.pending.returnTo));
      return new Response(null, { status: 302, headers: r.headers });
    } catch (e) {
      if (!(e instanceof OAuthCallbackError)) throw e;
      return new Response(errorPage(`${e.message}`), { status: 400, headers: { "Content-Type": "text/html; charset=utf-8" } });
    }
  }

  // Signed, credential-less upload of a bundle zip (from `curl -T`).
  const up = path.match(/^\/upload\/([0-9a-f-]{36})$/);
  if (up && req.method === "PUT") return handleUpload(req, env, up[1], url);

  // Signed, credential-less download with Range support (bundles, tiles).
  if (path.startsWith("/files/") && (req.method === "GET" || req.method === "HEAD")) {
    if (!(await verifySignedPath(env.SIGNING_SECRET, url))) return jsonErr(403, "link expired or invalid");
    return serveStored(env, decodeURIComponent(path.slice("/files/".length)), req);
  }

  // Mac app downloads (public): /download/mac → the latest GitHub release's DMG; see apps/mobile/tool/release_mac.sh.
  if (path.startsWith("/download/mac") && (req.method === "GET" || req.method === "HEAD")) return handleMacDownload(req, env, path);

  // Public, remixable trips: the remix page (static, site/remix.html) and its data.
  if (/^\/remix\/[A-Za-z0-9_-]{32}$/.test(path) && req.method === "GET" && env.ASSETS) {
    return env.ASSETS.fetch(new Request(new URL("/remix", req.url), req));
  }
  // Companion invites: the join page (static, site/join.html) and its data.
  if (/^\/join\/[A-Za-z0-9_-]{24}$/.test(path) && req.method === "GET" && env.ASSETS) {
    return env.ASSETS.fetch(new Request(new URL("/join", req.url), req));
  }
  // Trip gallery (Discover): the magazine home and search share one page (site/discover.html);
  // each template has its own page (site/template.html). Data comes from /api/public/templates.
  if ((path === "/discover/search" || path === "/discover/") && req.method === "GET" && env.ASSETS) {
    return env.ASSETS.fetch(new Request(new URL("/discover", req.url), req));
  }
  if (/^\/trips\/[a-z0-9-]{3,80}$/.test(path) && req.method === "GET" && env.ASSETS) {
    return env.ASSETS.fetch(new Request(new URL("/template", req.url), req));
  }
  // Online basemap for the gallery's route maps (range requests into the planet .pmtiles).
  if (path === "/api/public/basemap.pmtiles" && (req.method === "GET" || req.method === "HEAD")) {
    const online = await onlineTilesUrl(env);
    if (!online) return jsonErr(404, "no online basemap");
    return proxyTiles(req, online);
  }
  if (path.startsWith("/api/public/templates") && req.method === "GET") return handlePublicTemplates(req, env, url);
  const inv = path.match(/^\/api\/public\/invites\/([A-Za-z0-9_-]{24})$/);
  if (inv && req.method === "GET") {
    const s = await inviteSummary(new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY), inv[1]);
    if (!s) return jsonErr(404, "This invite link has expired or was turned off.");
    return Response.json(s, { headers: { "Cache-Control": "no-store" } });
  }
  const pub = path.match(/^\/api\/public\/shares\/([A-Za-z0-9_-]{32})$/);
  if (pub && req.method === "GET") {
    const s = await shareByToken(new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY), pub[1]);
    if (!s) return jsonErr(404, "This trip isn't shared (anymore).");
    return Response.json(publicSummary(env, s), { headers: { "Cache-Control": "no-store" } });
  }

  if ((path === "/settings" || path === "/settings/") && (req.method === "GET" || req.method === "HEAD")) {
    return Response.redirect(new URL("/account", req.url).toString(), 302);
  }
  if (path === "/admin/" && (req.method === "GET" || req.method === "HEAD")) {
    return Response.redirect(new URL("/admin", req.url).toString(), 302);
  }
  if (path === "/api/review-sign-in" && req.method === "POST") {
    const r = await reviewSignIn(env, req, (userId) => resetReviewAccount(new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY), userId));
    return Response.json(r.body, { status: r.status, headers: { "Cache-Control": "no-store" } });
  }
  if (path.startsWith("/api/auth/")) return handlePortalAuth(req, env, path);
  if (path.startsWith("/api/")) return handleApi(req, env, url);
  // Landing page, account portal and other static files (site/) — same origin as the API.
  if (env.ASSETS && (req.method === "GET" || req.method === "HEAD")) return env.ASSETS.fetch(req);
  if (path === "/" && req.method === "GET") return new Response(homePage(env.PUBLIC_URL), { headers: { "Content-Type": "text/html; charset=utf-8" } });
  return jsonErr(404, "not found");
}

/** Portal session endpoints. Sign-in itself is Google/Apple via /auth/start. */
async function handlePortalAuth(req: Request, env: Env, path: string): Promise<Response> {
  if (req.method !== "POST") return jsonErr(405, "POST only");
  if (!sameOrigin(req, env)) return jsonErr(403, "cross-origin request refused");
  if (path === "/api/auth/signout") return Response.json({ ok: true }, { headers: { "Set-Cookie": clearSessionCookie() } });
  // Local development and automated tests only: refused unless ENVIRONMENT=development on a loopback URL.
  if (path === "/api/auth/dev" && devSignInAllowed(env)) {
    const body = (await req.json().catch(() => ({}))) as { email?: string };
    const email = String(body.email ?? "").trim().toLowerCase();
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) return jsonErr(400, "email required");
    const s = await devSession(env, email);
    const cookie = await makeSessionCookie(env.SIGNING_SECRET, s.userId, s.email, new URL(req.url).protocol === "https:");
    return Response.json(s, { headers: { "Set-Cookie": cookie } });
  }
  return jsonErr(404, "not found");
}

/**
 * CSRF guard for cookie-authenticated requests: the browser must send our custom header
 * (forces a CORS preflight we never approve) and, when present, a same-origin Origin.
 */
function sameOrigin(req: Request, env: Env): boolean {
  if (req.headers.get("X-Waypack") !== "1") return false;
  const origin = req.headers.get("Origin");
  return !origin || origin === new URL(env.PUBLIC_URL).origin || origin === new URL(req.url).origin;
}

async function handleUpload(req: Request, env: Env, id: string, url: URL): Promise<Response> {
  if (!(await verifySignedPath(env.SIGNING_SECRET, url))) return jsonErr(403, "upload link expired or invalid — call create_upload again");
  const db = new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY);
  const row = await db.one<{ id: string; object_key: string; status: string; size_bytes: number }>("uploads", `select=*&id=${eq(id)}`);
  if (!row || (row.status !== "pending" && row.status !== "received")) return jsonErr(409, "upload is not open");
  const len = Number(req.headers.get("Content-Length"));
  if (!len) return jsonErr(411, "Content-Length required (use curl -T)");
  if (len > LIMITS.maxZippedBytes) return jsonErr(413, "bundle exceeds 25 MB");
  if (!req.body) return jsonErr(400, "empty body");
  await env.BUCKET.put(row.object_key, req.body, { httpMetadata: { contentType: "application/zip" } });
  await db.update("uploads", `id=${eq(id)}`, { status: "received" });
  return Response.json({ ok: true, upload_id: id, bytes: len, next: "call finalize_upload" });
}

/** Authenticates the mobile app (Supabase access token), a personal API token, or the portal session cookie. */
async function authUser(req: Request, env: Env): Promise<{ userId: string; email?: string; via: "bearer" | "cookie" | "api_token" } | null> {
  const token = req.headers.get("Authorization")?.replace(/^Bearer\s+/i, "");
  if (!token) {
    const s = await readSession(env.SIGNING_SECRET, req);
    if (!s) return null;
    if (req.method !== "GET" && !sameOrigin(req, env)) return null;
    return { userId: s.uid, email: s.email, via: "cookie" };
  }
  if (token.startsWith("wpk_")) {
    const r = await resolveApiToken(env, token);
    return r ? { ...r, via: "api_token" } : null;
  }
  const u = await userFromAccessToken(env, token);
  return u ? { userId: u.id, email: u.email, via: "bearer" } : null;
}

async function handleApi(req: Request, env: Env, url: URL): Promise<Response> {
  const user = await authUser(req, env);
  if (!user) return jsonErr(401, "sign in required", devSignInAllowed(env) ? { dev_sign_in: true } : {});
  const db = new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY);
  const path = url.pathname;
  const m = (re: RegExp) => path.match(re);

  if (path === "/api/me" && req.method === "GET") {
    const [details, ent, admin] = await Promise.all([
      planDetails(db, user.userId, new Date(), { email: user.email }),
      db.one<{ tier: string; expires_at: string | null; stripe_subscription_id: string | null; stripe_customer_id: string | null }>(
        "entitlements",
        `select=tier,expires_at,stripe_subscription_id,stripe_customer_id&user_id=${eq(user.userId)}`,
      ),
      user.via === "api_token" ? Promise.resolve(false) : isAdmin(db, user.userId),
    ]);
    const plan = details.plan;
    return Response.json({
      user_id: user.userId,
      email: user.email ?? null,
      is_admin: admin,
      plan,
      expires_at: details.expires_at,
      // stripe (web, managed in the Stripe portal), app_store (managed in the person's Apple ID
      // subscriptions) or manual; null on the free plan. The iPhone app sells Pro only when it's null.
      plan_source: details.source,
      app_store_product: details.app_store_product ?? null,
      billing: { configured: !!env.STRIPE_SECRET_KEY, plans: availablePlans(env), has_customer: !!ent?.stripe_customer_id, has_subscription: !!ent?.stripe_subscription_id },
      mcp_url: `${env.PUBLIC_URL}/mcp`,
      account_url: `${env.PUBLIC_URL}/account`,
    });
  }

  // Admin business & operations dashboard (strictly gated by waypack.admins; CLI-managed only).
  if (path.startsWith("/api/admin/") && req.method === "GET") {
    try {
      await requireAdmin(db, user);
      const noStore = { "Cache-Control": "no-store" };
      if (path === "/api/admin/overview") {
        return Response.json(await getAdminOverview(db, parseDays(url.searchParams.get("days"))), { headers: noStore });
      }
      if (path === "/api/admin/users") {
        return Response.json({ users: await getAdminUsers(db, parseLimit(url.searchParams.get("limit"))) }, { headers: noStore });
      }
      const userDetail = m(/^\/api\/admin\/users\/([^/]+)$/);
      if (userDetail) {
        return Response.json(await getAdminUserDetail(db, decodeURIComponent(userDetail[1])), { headers: noStore });
      }
      return jsonErr(404, "not found");
    } catch (e) {
      if (e instanceof AdminError) return jsonErr(e.status, e.message);
      throw e;
    }
  }

  // The iPhone app posts every StoreKit 2 transaction it sees (after a purchase, a restore, or at
  // launch) as signed JWS; each is verified against Apple's root before it counts (lib/appstore.ts).
  if (path === "/api/appstore/transactions" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { transactions?: unknown };
    const before = (await planFor(db, user.userId)).tier;
    const { saved, rejected } = await recordTransactions(db, user.userId, body.transactions);
    const after = await planDetails(db, user.userId);
    if (before === "free" && after.plan.tier !== "free") await ensureExtractsForUser(env, db, user.userId);
    return Response.json({
      plan: after.plan,
      plan_source: after.source,
      expires_at: after.expires_at,
      saved: saved.map((r) => ({ product_id: r.product_id, active: purchaseActive(r), expires_at: r.expires_at })),
      rejected,
    }, { status: saved.length || !rejected.length ? 200 : 400 });
  }

  if (path === "/api/billing/checkout" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { plan?: Plan };
    try {
      return Response.json({ url: await createCheckout(env, db, user, body.plan === "lifetime" ? "lifetime" : "annual") });
    } catch (e) {
      return jsonErr(e instanceof StripeError ? e.status : 500, (e as Error).message);
    }
  }
  if (path === "/api/billing/portal" && req.method === "POST") {
    try {
      return Response.json({ url: await createPortal(env, db, user) });
    } catch (e) {
      return jsonErr(e instanceof StripeError ? e.status : 500, (e as Error).message);
    }
  }

  if (path === "/api/trips" && req.method === "GET") {
    const own = await db.select<TripRow>("trips", `select=id,title,start_date,end_date,current_version,status,updated_at,user_id&user_id=${eq(user.userId)}&deleted_at=is.null&order=start_date.desc.nullslast`);
    const joined = await companionTrips(db, user.userId);
    const rows = [...own.map((t) => ({ ...t, role: "owner" as const, owner_email: null })), ...joined.filter((t) => t.current_version > 0).map((t) => ({ ...t, role: "member" as const }))];
    rows.sort((a, b) => String(b.start_date ?? "").localeCompare(String(a.start_date ?? "")));
    const out = await Promise.all(
      rows.map(({ user_id, ...t }) =>
        tripStatus(env, db, user_id, t.id, { portal: true }).then((s) => ({
          ...t,
          sizes: s?.sizes,
          tiles_status: s?.tiles_status,
          cover_image: s?.cover_image ?? null,
          cover_image_url: s?.cover_image_url ?? null,
          listing: s?.listing ?? null,
        }))
      )
    );
    return Response.json({ trips: out });
  }

  // Companions.
  if (r_invite(path) && req.method === "POST") return members(() => createInvite(env, db, user.userId, user.email, r_invite(path)!));
  if (r_invite(path) && req.method === "DELETE") return members(() => revokeInvite(db, user.userId, r_invite(path)!).then(() => ({ ok: true })));
  const mem = m(/^\/api\/trips\/([0-9a-f-]{36})\/members$/);
  if (mem && req.method === "GET") return members(() => listMembers(env, db, user.userId, mem[1]));
  const memDel = m(/^\/api\/trips\/([0-9a-f-]{36})\/members\/([0-9a-f-]{36})$/);
  if (memDel && req.method === "DELETE") return members(() => removeMember(db, user.userId, memDel[1], memDel[2]).then(() => ({ ok: true })));
  const acc = m(/^\/api\/invites\/([A-Za-z0-9_-]{24})\/accept$/);
  if (acc && req.method === "POST") return members(() => acceptInvite(db, user.userId, user.email, acc[1]));

  // The owner's templates (drafts are reviewed and published here or by the agent).
  if (path === "/api/templates" && req.method === "GET") return Response.json({ templates: await listMyTemplates(env, db, user.userId) });
  // Report a gallery template (App Store guideline 1.2): lib/reports.ts.
  const rep = m(/^\/api\/templates\/([a-z0-9-]{3,80})\/report$/);
  if (rep && req.method === "POST") {
    try {
      return Response.json(await reportTemplate(db, user.userId, rep[1], (await req.json().catch(() => ({}))) as ReportInput));
    } catch (e) {
      if (e instanceof ReportError) return jsonErr(e.status, e.message);
      throw e;
    }
  }
  if (path === "/api/template-blocks" && req.method === "DELETE") return Response.json({ unblocked: await clearBlocks(db, user.userId) });
  const tpl = m(/^\/api\/templates\/([0-9a-f-]{36})(\/publish|\/unpublish)?$/);
  if (tpl) {
    try {
      if (req.method === "POST" && tpl[2] === "/publish") return Response.json(await setTemplateStatus(env, db, user.userId, tpl[1], "published"));
      if (req.method === "POST" && tpl[2] === "/unpublish") return Response.json(await setTemplateStatus(env, db, user.userId, tpl[1], "hidden"));
      if (req.method === "DELETE" && !tpl[2]) return Response.json({ ok: await deleteTemplate(db, user.userId, tpl[1]) });
    } catch (e) {
      if (e instanceof TemplateError) return jsonErr(e.status, e.message);
      throw e;
    }
  }

  // Public shares of published trips.
  if (path === "/api/shares" && req.method === "GET") {
    if (!previewOrigin(env)) return Response.json({ shares: [], enabled: false });
    return Response.json({ shares: await listShares(env, db, user.userId), enabled: true });
  }
  const sh = m(/^\/api\/trips\/([0-9a-f-]{36})\/share$/);
  if (sh && (req.method === "POST" || req.method === "DELETE")) {
    try {
      if (req.method === "DELETE") return Response.json({ ok: await unshareTrip(env, db, user.userId, sh[1]) });
      return Response.json(await shareTrip(env, db, user.userId, sh[1]));
    } catch (e) {
      if (e instanceof ShareError) return jsonErr(e.status, e.message);
      throw e;
    }
  }

  // Live previews (drafts pushed by agents).
  if (path === "/api/previews" && req.method === "GET") {
    if (!previewOrigin(env)) return Response.json({ previews: [], enabled: false });
    return Response.json({ previews: await listPreviews(env, db, user.userId), enabled: true });
  }
  let r = m(/^\/api\/previews\/([0-9a-f-]{36})\/publish$/);
  if (r && req.method === "POST") {
    try {
      const p = await publishPreview(env, db, user.userId, r[1]);
      return Response.json(p, { status: p.ok ? 200 : 422 });
    } catch (e) {
      if (e instanceof PreviewError) return jsonErr(e.status, e.message);
      throw e;
    }
  }
  r = m(/^\/api\/previews\/([0-9a-f-]{36})$/);
  if (r && req.method === "DELETE") {
    try {
      await deletePreview(env, db, user.userId, r[1]);
      return Response.json({ ok: true });
    } catch (e) {
      if (e instanceof PreviewError) return jsonErr(e.status, e.message);
      throw e;
    }
  }

  r = m(/^\/api\/trips\/([0-9a-f-]{36})\/download$/);
  if (r && req.method === "GET") return downloadInfo(env, db, user.userId, r[1]);

  r = m(/^\/api\/trips\/([0-9a-f-]{36})$/);
  if (r && req.method === "DELETE") {
    const t = await db.one<TripRow>("trips", `select=id&id=${eq(r[1])}&user_id=${eq(user.userId)}&deleted_at=is.null`);
    if (!t) return jsonErr(404, "trip not found");
    await deleteTripData(env, db, user.userId, t.id);
    return Response.json({ ok: true });
  }

  if (path === "/api/tokens" && req.method === "GET") {
    const tokens = await db.select("api_tokens", `select=id,label,token_prefix,created_at,last_used_at&user_id=${eq(user.userId)}&revoked_at=is.null&order=created_at.desc`);
    return Response.json({ tokens });
  }
  if (path === "/api/tokens" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { label?: string };
    const t = await createApiToken(db, user.userId, body.label?.slice(0, 60) ?? null);
    return Response.json({ ...t, note: "Shown once. Use as `Authorization: Bearer <token>` for headless MCP clients." }, { status: 201 });
  }
  r = m(/^\/api\/tokens\/([0-9a-f-]{36})$/);
  if (r && req.method === "DELETE") {
    await db.update("api_tokens", `id=${eq(r[1])}&user_id=${eq(user.userId)}`, { revoked_at: new Date().toISOString() });
    return Response.json({ ok: true });
  }

  if (path === "/api/account" && req.method === "DELETE") {
    // Design §12: account deletion removes DB rows and stored files. Cancel any subscription first.
    // The iPhone app sends a fresh Sign in with Apple code when the person signed in with Apple (lib/apple.ts).
    const { apple_authorization_code } = (await req.json().catch(() => ({}))) as { apple_authorization_code?: unknown };
    const appleRevoked = await revokeIfPossible(appleKey(env), apple_authorization_code);
    const ent = await db.one<{ stripe_subscription_id: string | null }>("entitlements", `select=stripe_subscription_id&user_id=${eq(user.userId)}`);
    if (ent?.stripe_subscription_id && env.STRIPE_SECRET_KEY) {
      await stripe(env, "POST", `subscriptions/${ent.stripe_subscription_id}/cancel`, {}).catch(() => undefined);
    }
    for (const prefix of [`bundles/${user.userId}/`, `tiles/${user.userId}/`, `uploads/${user.userId}/`]) {
      let cursor: string | undefined;
      do {
        const list = await env.BUCKET.list({ prefix, cursor });
        if (list.objects.length) await env.BUCKET.delete(list.objects.map((o) => o.key));
        cursor = list.truncated ? list.cursor : undefined;
      } while (cursor);
    }
    // The sign-in itself is the shared HEJI login, which other HEJI apps use too: Waypack deletes
    // only its own rows (trips first: their children cascade) and connected assistants, never the
    // auth user.
    try {
      await db.delete("trips", `user_id=${eq(user.userId)}`);
      for (const t of USER_TABLES) await db.delete(t, `user_id=${eq(user.userId)}`);
      await db.delete("profiles", `id=${eq(user.userId)}`);
    } catch {
      return jsonErr(500, "could not delete account; contact support");
    }
    const grants = await env.OAUTH_PROVIDER?.listUserGrants(user.userId).catch(() => null);
    await Promise.all((grants?.items ?? []).map((g) => env.OAUTH_PROVIDER.revokeGrant(g.id, user.userId).catch(() => undefined)));
    return Response.json({ ok: true, apple_revoked: appleRevoked }, { headers: user.via === "cookie" ? { "Set-Cookie": clearSessionCookie() } : {} });
  }

  return jsonErr(404, "not found");
}

/** Waypack's rows keyed by user_id besides `trips` (billing_events stays: the payment record). */
const USER_TABLES = ["uploads", "trip_previews", "trip_templates", "trip_shares", "place_price_snapshots", "place_bookings", "trip_members", "api_tokens", "entitlements", "app_store_purchases"] as const;

/**
 * App Review's demo account (#71): Pro, so offline maps download. Unlike other projects' demo
 * accounts its trips are kept between sign-ins: the Sequoia example (uploaded once by
 * `scripts/seed-dev.mjs --review`) is a whole bundle the Worker can't rebuild here.
 */
async function resetReviewAccount(db: Db, userId: string): Promise<void> {
  await db.insert("entitlements", {
    user_id: userId, tier: "annual", active: true, source: "manual",
    expires_at: new Date(Date.now() + 365 * 86400000).toISOString(),
  }, { upsert: true, onConflict: "user_id" });
}

async function downloadInfo(env: Env, db: Db, userId: string, tripId: string): Promise<Response> {
  // Owners and companions can download; maps follow the owner's plan.
  const access = await tripAccess(db, userId, tripId);
  if (!access) return jsonErr(404, "trip not found");
  const t = access.trip;
  const ownerId = t.user_id;
  const v = await db.one<{ version: number; bundle_key: string; bundle_sha256: string; bundle_bytes: number; manifest: Manifest }>(
    "trip_versions",
    `select=version,bundle_key,bundle_sha256,bundle_bytes,manifest&trip_id=${eq(tripId)}&version=${eq(t.current_version)}`,
  );
  if (!v) return jsonErr(409, "trip has no published version yet");
  const plan = await planFor(db, ownerId);
  const bundle = { url: await signedFileUrl(env, v.bundle_key, 6 * 3600), sha256: v.bundle_sha256, bytes: v.bundle_bytes };
  const head = { trip_id: t.id, title: t.title, start_date: t.start_date, end_date: t.end_date, version: v.version, status: t.status, bundle };
  const tail = { online_tiles_url: await onlineTilesUrl(env), manifest: v.manifest, expires_in: 6 * 3600 };
  if (deviceMaps(env)) {
    // The app cuts the map from the planet itself (apps/mobile/lib/services/pmtiles.dart).
    const device = plan.offlineMaps ? await deviceTiles(env, plan, v.manifest) : null;
    return Response.json({ ...head, tiles: [], tiles_status: device ? "device" : "not_included", device_tiles: device, ...tail });
  }
  let extracts = await db.select<ExtractRow>("map_extracts", `select=*&trip_id=${eq(tripId)}&status=in.(pending,processing,ready,failed,expired)&order=area_index`);
  if (plan.offlineMaps && !extracts.length) {
    // Published on the free plan, upgraded since: cut the map now.
    await ensureTripExtracts(env, db, ownerId, tripId);
    extracts = await db.select<ExtractRow>("map_extracts", `select=*&trip_id=${eq(tripId)}&status=in.(pending,processing,ready,failed)&order=area_index`);
  }
  if (plan.offlineMaps && extracts.some((e) => e.status === "expired")) {
    await recutExpired(env, db, tripId);
    extracts = await db.select<ExtractRow>("map_extracts", `select=*&trip_id=${eq(tripId)}&status=in.(pending,processing,ready,failed)&order=area_index`);
  }
  const ready = extracts.filter((e) => e.status === "ready" && e.tiles_key);
  const tiles = await Promise.all(
    ready.map(async (e) => ({
      id: e.id,
      area_index: e.area_index,
      area_hash: e.area_hash,
      url: await signedFileUrl(env, e.tiles_key!, 6 * 3600),
      sha256: e.tiles_sha256,
      bytes: e.tiles_bytes,
      bbox: e.bbox,
      max_zoom: e.max_zoom,
    })),
  );
  const tiles_status = !extracts.length ? "not_included" : extracts.some((e) => e.status === "pending" || e.status === "processing") ? "processing" : extracts.some((e) => e.status === "failed") ? "failed" : "ready";
  return Response.json({ ...head, tiles, tiles_status, ...tail });
}

const r_invite = (path: string) => path.match(/^\/api\/trips\/([0-9a-f-]{36})\/invite$/)?.[1];

async function members(fn: () => Promise<unknown>): Promise<Response> {
  try {
    return Response.json(await fn());
  } catch (e) {
    if (e instanceof MemberError) return jsonErr(e.status, e.message);
    throw e;
  }
}

/**
 * Public gallery data (no sign-in): `/api/public/templates/home` (magazine), `/api/public/templates?…`
 * (search, see parseQuery) and `/api/public/templates/<slug>` (one template; drafts only for their owner).
 */
async function handlePublicTemplates(req: Request, env: Env, url: URL): Promise<Response> {
  const db = new Db(env.SUPABASE_URL, env.SUPABASE_SERVICE_ROLE_KEY);
  const path = url.pathname.replace(/\/$/, "");
  // Vary: a signed-in viewer gets a filtered answer (reports, blocks), never the shared anonymous copy.
  const cache = { "Cache-Control": "public, max-age=60", Vary: "Cookie, Authorization" };
  // Signed in: leave out what the viewer reported or blocked (lib/reports.ts), and don't share the cache.
  const viewer = req.headers.has("Authorization") || req.headers.get("Cookie")?.includes("wp_session") ? await authUser(req, env).catch(() => null) : null;
  const headers = viewer ? { "Cache-Control": "private, no-store", Vary: "Cookie, Authorization" } : cache;
  if (path === "/api/public/templates/home") return Response.json(homeFeed(await publishedCards(db, viewer?.userId)), { headers });
  if (path === "/api/public/templates") {
    const q = parseQuery(url.searchParams);
    const all = await publishedCards(db, viewer?.userId);
    const results = filterCards(all, q).map((c) => ({ ...listCard(c), reasons: matchReasons(c, q) }));
    return Response.json({ query: q, total: all.length, count: results.length, results }, { headers });
  }
  const one = path.match(/^\/api\/public\/templates\/([a-z0-9-]{3,80})$/);
  if (one) {
    const row = await templateBySlug(db, one[1], viewer?.userId);
    if (!row) return jsonErr(404, "This trip isn't in the gallery (anymore).");
    return Response.json(publicTemplate(env, row, viewer?.userId), { headers: { "Cache-Control": row.status === "published" && !viewer ? "public, max-age=60" : "no-store", Vary: "Cookie, Authorization" } });
  }
  return jsonErr(404, "not found");
}
