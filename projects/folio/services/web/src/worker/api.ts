// The site's API (/api/*) for the web app. Same service layer as MCP; changes made here are
// attributed to "Web". Artifacts anyone with the link can view are readable without signing in.
import { bytesToBase64, DATA_PATH, isTextType, unifiedDiff, zip } from "@folio/core";
import { resetDemo } from "./demo.ts";
import { watchSnapshot } from "./og.ts";
import { renderBase } from "./render.ts";
import { reviewSignIn } from "./review.ts";
import {
  acceptInvite,
  access,
  activityAcross,
  addComment,
  createArtifact,
  createInvite,
  deleteAccountData,
  deleteArtifact,
  diffVersions,
  editArtifact,
  FolioError,
  forkArtifact,
  getAccountSettings,
  getSuggestion,
  listArtifacts,
  listComments,
  listEvents,
  listSharing,
  listSuggestions,
  listVersions,
  loadVersion,
  previewInvite,
  readBytes,
  readFile,
  removeMember,
  setFavorite,
  resolveComment,
  restoreVersion,
  reviewSuggestion,
  reviseSuggestion,
  revokeInvite,
  setMemberRole,
  suggestEdit,
  updateAccountSettings,
  updateArtifact,
  versionFiles,
  webActor,
  dataRow,
  getData,
  searchArtifacts,
} from "./service.ts";
import { getAdminOverview, getAdminUserDetail, getAdminUsers, isAdmin, requireAdmin } from "./admin.ts";
import { checkout, offers, portal, StripeError } from "./billing.ts";
import { recordTransactions } from "./appstore.ts";
import { FREE, freeLimitsStart, planFor, PRO_LIMITS } from "./plan.ts";
import { recordUsage } from "./retention.ts";
import { createWebhook, deleteWebhook, listWebhooks, testWebhook, WEBHOOK_KINDS } from "./webhooks.ts";
import { admin, BUCKET, json, PREFIX, randomToken, sha256, supabaseUser, watchKey, type Env } from "./store.ts";
import { SERVER_VERSION, TOOLS } from "./mcp.ts";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, content-type, x-folio-client",
  "Access-Control-Allow-Methods": "GET, POST, PATCH, DELETE, OPTIONS",
};
const reply = (body: unknown, status = 200, extra: Record<string, string> = {}) => json(body, status, { ...cors, ...extra });

async function body(req: Request): Promise<Record<string, unknown>> {
  const b = await req.json().catch(() => null);
  return b && typeof b === "object" ? (b as Record<string, unknown>) : {};
}

export async function handleApi(req: Request, env: Env, url: URL, ctx?: ExecutionContext): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { headers: cors });
  try {
    return await route(req, env, url, ctx);
  } catch (e) {
    if (e instanceof FolioError) return reply({ error: e.message, code: e.code, ...e.extra }, e.status);
    console.error("api failed", url.pathname, e);
    return reply({ error: "Something went wrong on our side. Try again." }, 500);
  }
}

async function route(req: Request, env: Env, url: URL, ctx?: ExecutionContext): Promise<Response> {
  const db = admin(env);
  const path = url.pathname;
  const method = req.method;

  if (path === "/api/status" && method === "GET") {
    return reply({ service: "folio", version: SERVER_VERSION, mcp: `${env.PUBLIC_URL}/mcp`, tools: TOOLS.map((t) => t.name) });
  }

  // App Review's demo account (only with the Worker's REVIEW_* secrets; skill heji-review-account).
  // resetDemo also clears its purchases, so every review starts without Pro (Headway was rejected
  // once for a demo account that had Pro).
  if (path === "/api/review-sign-in" && method === "POST") {
    const r = await reviewSignIn(env, req, (userId) => resetDemo(db, userId));
    return reply(r.body, r.status);
  }

  const user = await supabaseUser(env, req);
  // An open page asks for news every 5 seconds; that isn't the person using their requests.
  const polling = path.endsWith("/events") && url.searchParams.has("after");
  if (user && !polling && path !== "/api/me" && !path.startsWith("/api/admin/")) {
    const p = recordUsage(db, user.id, "api");
    if (ctx) ctx.waitUntil(p);
    else void p;
  }
  const actor = webActor(user?.id ?? null, req.headers.get("X-Folio-Client"));
  const need = () => {
    if (!user) throw new FolioError(401, "sign_in", "Sign in first.");
    return user;
  };

  // ---------------------------------------------------------------- invites (token in the body)
  if (path === "/api/invites/preview" && method === "POST") {
    return reply(await previewInvite(db, String((await body(req)).token ?? "")));
  }
  if (path === "/api/invites/accept" && method === "POST") {
    need();
    return reply(await acceptInvite(db, actor, String((await body(req)).token ?? "")));
  }

  // ---------------------------------------------------------------- artifacts
  if (path === "/api/me" && method === "GET") {
    const u = need();
    return reply({ id: u.id, email: u.email ?? null, is_admin: await isAdmin(db, u.id) });
  }

  // ---------------------------------------------------------------- admin dashboard (folio.admins only)
  if (path === "/api/admin/overview" && method === "GET") {
    await requireAdmin(db, user);
    const days = url.searchParams.get("days") ? Number(url.searchParams.get("days")) : 30;
    return reply(await getAdminOverview(db, days));
  }
  if (path === "/api/admin/users" && method === "GET") {
    await requireAdmin(db, user);
    const limit = url.searchParams.get("limit") ? Number(url.searchParams.get("limit")) : 500;
    return reply(await getAdminUsers(db, limit));
  }
  const admUser = path.match(/^\/api\/admin\/users\/([^/]+)$/);
  if (admUser && method === "GET") {
    await requireAdmin(db, user);
    return reply(await getAdminUserDetail(db, decodeURIComponent(admUser[1])));
  }
  if (path === "/api/artifacts" && method === "GET") {
    need();
    return reply(await listArtifacts(db, actor.userId!, url.searchParams.get("q") ?? undefined, 500, url.searchParams.get("tag") ?? undefined));
  }
  if (path === "/api/artifacts" && method === "POST") {
    need();
    const b = await body(req);
    const { a, version } = await createArtifact(db, actor, { title: b.title, description: b.description, files: b.files, message: b.message, visibility: b.visibility, tags: b.tags });
    return reply({ slug: a.slug, id: a.id, version }, 201);
  }
  if (path === "/api/search" && method === "GET") {
    need();
    return reply(await searchArtifacts(db, actor.userId!, url.searchParams.get("q") ?? "", Number(url.searchParams.get("limit")) || 30, url.searchParams.get("tag") ?? undefined));
  }

  // ---------------------------------------------------------------- account settings & monthly usage
  if (path === "/api/settings" && method === "GET") {
    const u = need();
    return reply(await getAccountSettings(db, u.id, u.email));
  }
  if (path === "/api/settings" && method === "PATCH") {
    const u = need();
    const b = await body(req);
    return reply(await updateAccountSettings(db, u.id, u.email, { max_artifacts: b.max_artifacts, max_versions: b.max_versions }));
  }

  // ---------------------------------------------------------------- Pro (billing.ts, appstore.ts, plan.ts)
  if (path === "/api/pro" && method === "GET") {
    const u = need();
    const { status, limits } = await planFor(db, u.id, u.email);
    const { count } = await db.from("artifacts").select("id", { count: "exact", head: true }).eq("owner_id", u.id);
    return reply({
      ...status,
      email: u.email ?? null,
      limits,
      free: FREE,
      pro_limits: PRO_LIMITS,
      limits_start: status.pro ? null : freeLimitsStart(),
      artifacts: count ?? 0,
      // The iPhone app sells through the App Store; only the web shows Stripe's prices.
      offers: req.headers.get("X-Folio-Client") === "iPhone" ? [] : await offers(env).catch(() => []),
    });
  }
  if (path === "/api/appstore/transactions" && method === "POST") {
    const u = need();
    const b = await body(req);
    const r = await recordTransactions(db, u.id, b.transactions);
    return reply({ ...r, ...(await planFor(db, u.id, u.email)).status });
  }
  if ((path === "/api/billing/checkout" || path === "/api/billing/portal") && method === "POST") {
    const u = need();
    try {
      const b = await body(req);
      const who = { userId: u.id, email: u.email };
      return reply({ url: path.endsWith("checkout") ? await checkout(env, db, who, b.plan) : await portal(env, db, who) });
    } catch (e) {
      if (e instanceof StripeError) return reply({ error: e.message }, e.status);
      throw e;
    }
  }

  // ---------------------------------------------------------------- webhooks (people only; webhooks.ts)
  if (path === "/api/webhooks" && method === "GET") {
    need();
    return reply({ webhooks: await listWebhooks(db, actor.userId!), kinds: WEBHOOK_KINDS });
  }
  if (path === "/api/webhooks" && method === "POST") {
    need();
    const b = await body(req);
    return reply(await createWebhook(db, env, actor, b, (ref) => access(db, actor, ref, "read").then((r) => r.a)), 201);
  }
  const wh = path.match(/^\/api\/webhooks\/([0-9a-f-]{36})(\/test)?$/);
  if (wh && !wh[2] && method === "DELETE") {
    need();
    return reply(await deleteWebhook(db, actor.userId!, wh[1]));
  }
  if (wh && wh[2] && method === "POST") {
    need();
    return reply(await testWebhook(db, env, actor.userId!, wh[1]));
  }

  if (path === "/api/activity" && method === "GET") {
    need();
    return reply(await activityAcross(db, actor.userId!, url.searchParams.get("since") ?? undefined, 100));
  }

  const m = path.match(/^\/api\/artifacts\/([^/]+)(\/.*)?$/);
  if (m) {
    const ref = decodeURIComponent(m[1]);
    const sub = m[2] ?? "";
    const num = (k: string) => (url.searchParams.get(k) ? Number(url.searchParams.get(k)) : undefined);

    if (sub === "" && method === "GET") {
      const { a, role } = await access(db, actor, ref, "read");
      const v = await loadVersion(db, a, a.head_version);
      const [files, sugg, comments] = await Promise.all([
        versionFiles(db, a, v, { content: false }),
        listSuggestions(db, actor, a.id, "open"),
        listComments(db, actor, a.id),
      ]);
      return reply({
        artifact: { ...a, owner_id: undefined },
        role,
        signed_in: !!user,
        is_owner: role === "owner",
        head: { number: v.number, message: v.message, agent: v.agent, model: v.model, kind: v.kind, created_at: v.created_at },
        files,
        open_suggestions: sugg.suggestions.length,
        unresolved_comments: comments.comments.length,
        mcp_url: `${env.PUBLIC_URL}/mcp`,
      });
    }
    if (sub === "" && method === "PATCH") {
      need();
      return reply(await updateArtifact(db, actor, ref, await body(req)));
    }
    if (sub === "" && method === "DELETE") {
      need();
      return reply(await deleteArtifact(db, actor, ref));
    }
    if (sub === "/render" && method === "GET") {
      const { a } = await access(db, actor, ref, "read");
      const s = num("suggestion");
      const v = s ? null : await loadVersion(db, a, num("version") ?? null);
      return reply({ url: await renderBase(env, a, s ? (`s${s}` as const) : v!.number) });
    }
    if (sub === "/snapshot" && method === "GET") {
      const { a } = await access(db, actor, ref, "read");
      const v = await loadVersion(db, a, num("version") ?? null);
      const key = watchKey(a.id, v.number);
      const cached = await db.storage.from(BUCKET).download(key).catch(() => ({ data: null }));
      if (cached.data) {
        return new Response(await cached.data.arrayBuffer(), {
          headers: { ...cors, "Content-Type": "image/png", "Cache-Control": "private, max-age=3600" },
        });
      }
      const shot = await watchSnapshot(env, await renderBase(env, a, v.number)).catch(() => null);
      if (!shot) {
        return reply({ error: "Full Page rendering is unavailable on this server.", code: "snapshot_unavailable" }, 503);
      }
      await db.storage.from(BUCKET).upload(key, shot, { contentType: "image/png", upsert: true }).catch(() => undefined);
      return new Response(shot as BodyInit, {
        headers: { ...cors, "Content-Type": "image/png", "Cache-Control": "private, max-age=3600" },
      });
    }
    if (sub === "/versions" && method === "GET") {
      const r = await listVersions(db, actor, ref, num("limit") ?? 200);
      return reply(r.versions);
    }
    const vm = sub.match(/^\/versions\/(\d+)$/);
    if (vm && method === "GET") {
      const { a } = await access(db, actor, ref, "read");
      const v = await loadVersion(db, a, Number(vm[1]));
      const { manifest, ...meta } = v;
      return reply({ ...meta, files: await versionFiles(db, a, v, { content: false }), file_count: Object.keys(manifest).length });
    }
    if (sub === "/file" && method === "GET") {
      const r = await readFile(db, actor, ref, { path: url.searchParams.get("path"), version: num("version") });
      return reply({ path: r.path, version: r.version, type: r.type, size: r.size, content: r.content });
    }
    if (sub === "/diff" && method === "GET") {
      const r = await diffVersions(db, actor, ref, num("from"), num("to"));
      return reply({ from: r.from, to: r.to, files: r.files, unified: unifiedDiff(r.files, { a: `v${r.from}`, b: `v${r.to}` }) });
    }
    if (sub === "/edits" && method === "POST") {
      need();
      const b = await body(req);
      const r = await editArtifact(db, actor, ref, { base_version: b.base_version, ops: b.ops, message: b.message });
      return reply({ version: r.version, changed: r.changed, rebased_from: r.rebased_from ?? null });
    }
    if (sub === "/restore" && method === "POST") {
      need();
      const b = await body(req);
      return reply(await restoreVersion(db, actor, ref, b.version, b.message).then((r) => ({ version: r.version })));
    }
    if (sub === "/fork" && method === "POST") {
      need();
      const b = await body(req);
      const r = await forkArtifact(db, actor, ref, { title: b.title, version: b.version });
      return reply({ slug: r.a.slug, version: r.version }, 201);
    }
    if (sub === "/export.zip" && method === "GET") {
      const { a } = await access(db, actor, ref, "read");
      const v = await loadVersion(db, a, num("version") ?? null);
      const entries = await Promise.all(
        Object.entries(v.manifest).map(async ([p, f]) => ({ path: p, data: await readBytes(db, a.id, f.hash, f.type), date: new Date(v.created_at) }))
      );
      // Live data as it is now, so pages that read it still work from the zip.
      const live = await dataRow(db, a.id);
      if (live) entries.push({ path: DATA_PATH, data: new TextEncoder().encode(JSON.stringify(live.data, null, 2)), date: new Date(live.updated_at) });
      const name = `${a.title.replace(/[^\w\- ]+/g, "").trim().replace(/\s+/g, "-").toLowerCase() || a.slug}-v${v.number}.zip`;
      return new Response(zip(entries) as BodyInit, {
        headers: { ...cors, "Content-Type": "application/zip", "Content-Disposition": `attachment; filename="${name}"`, "Cache-Control": "no-store" },
      });
    }
    if (sub === "/data" && method === "GET") {
      const r = await getData(db, actor, ref);
      return reply({ data: r.data, set: r.info });
    }
    if (sub === "/bundle" && method === "GET") {
      // Every file of a version in one response (text inline, bytes as base64): the web editor's source view.
      const { a } = await access(db, actor, ref, "read");
      const v = await loadVersion(db, a, num("version") ?? null);
      const files = await versionFiles(db, a, v, { content: true, budget: 5_000_000 });
      for (const f of files) if (!f.text && f.size < 2_000_000) (f as unknown as Record<string, unknown>).base64 = bytesToBase64(await readBytes(db, a.id, f.hash, f.type));
      return reply({ version: v.number, files: files.map((f) => ({ ...f, text: isTextType(f.type) })) });
    }

    // suggestions
    if (sub === "/suggestions" && method === "GET") {
      return reply((await listSuggestions(db, actor, ref, url.searchParams.get("status") ?? "all")).suggestions);
    }
    if (sub === "/suggestions" && method === "POST") {
      need();
      const b = await body(req);
      const r = await suggestEdit(db, actor, ref, { base_version: b.base_version, ops: b.ops, title: b.title, rationale: b.rationale });
      return reply({ number: r.suggestion.number }, 201);
    }
    const sm = sub.match(/^\/suggestions\/(\d+)(\/review)?$/);
    if (sm && !sm[2] && method === "GET") {
      const r = await getSuggestion(db, actor, ref, Number(sm[1]));
      return reply({ suggestion: r.suggestion, files: r.files, applies_to_head: r.applies_to_head, head_version: r.a.head_version });
    }
    if (sm && !sm[2] && method === "PATCH") {
      need();
      const r = await reviseSuggestion(db, actor, ref, Number(sm[1]), await body(req));
      return reply({ number: r.suggestion.number });
    }
    if (sm && sm[2] && method === "POST") {
      need();
      const b = await body(req);
      const r = await reviewSuggestion(db, actor, ref, Number(sm[1]), b.decision, b.note);
      return reply({ status: r.suggestion.status, version: r.version ?? null });
    }

    // comments
    if (sub === "/comments" && method === "GET") {
      return reply((await listComments(db, actor, ref, { include_resolved: url.searchParams.get("resolved") === "1", suggestion: url.searchParams.get("suggestion") ?? undefined })).comments);
    }
    if (sub === "/comments" && method === "POST") {
      need();
      const r = await addComment(db, actor, ref, (await body(req)) as { body: unknown });
      return reply(r.comment, 201);
    }
    const cm = sub.match(/^\/comments\/([0-9a-f-]{36})\/resolve$/);
    if (cm && method === "POST") {
      need();
      const b = await body(req);
      return reply(await resolveComment(db, actor, ref, cm[1], b.resolved !== false).then((r) => ({ id: r.id, resolved: r.resolved })));
    }

    // activity
    if (sub === "/events" && method === "GET") {
      const r = await listEvents(db, actor, ref, num("after") ?? 0, 100);
      return reply({ head_version: r.a.head_version, events: r.events });
    }

    // favorites (per person)
    if (sub === "/favorite" && (method === "POST" || method === "DELETE")) {
      need();
      return reply(await setFavorite(db, actor, ref, method === "POST"));
    }

    // sharing
    if (sub === "/sharing" && method === "GET") {
      need();
      const r = await listSharing(db, actor, ref);
      return reply({ owner: r.owner, members: r.members, invites: r.invites, visibility: r.a.visibility });
    }
    if (sub === "/invites" && method === "POST") {
      need();
      const b = await body(req);
      const r = await createInvite(db, actor, ref, b.role, b.expires_in_days);
      return reply({ url: `${env.PUBLIC_URL}/invite/#${r.token}`, role: r.role, expires_at: r.expires_at }, 201);
    }
    const im = sub.match(/^\/invites\/([0-9a-f-]{36})$/);
    if (im && method === "DELETE") {
      need();
      return reply(await revokeInvite(db, actor, ref, im[1]));
    }
    const mm = sub.match(/^\/members\/([0-9a-f-]{36})$/);
    if (mm && method === "DELETE") {
      need();
      return reply(await removeMember(db, actor, ref, mm[1]));
    }
    if (mm && method === "PATCH") {
      need();
      return reply(await setMemberRole(db, actor, ref, mm[1], (await body(req)).role));
    }
  }

  // ---------------------------------------------------------------- agent tokens (MCP)
  if (path === "/api/tokens" && method === "GET") {
    need();
    const { data } = await db.from("access_tokens").select("id, name, created_at, last_used_at").eq("user_id", actor.userId!).order("created_at");
    return reply(data ?? []);
  }
  if (path === "/api/tokens" && method === "POST") {
    need();
    const b = await body(req);
    const token = randomToken(PREFIX.agent);
    const { data, error } = await db
      .from("access_tokens")
      .insert({ token_hash: await sha256(token), user_id: actor.userId, name: String(b.name ?? "Agent").trim().slice(0, 60) || "Agent" })
      .select("id")
      .single();
    if (error) throw new FolioError(500, "database", error.message);
    return reply({ id: data.id, token }, 201);
  }
  const tok = path.match(/^\/api\/tokens\/([0-9a-f-]{36})$/);
  if (tok && method === "DELETE") {
    need();
    await db.from("access_tokens").delete().eq("user_id", actor.userId!).eq("id", tok[1]);
    return reply({ ok: true });
  }

  // ---------------------------------------------------------------- iPhone notifications (APNs device tokens)
  if (path === "/api/push" && method === "POST") {
    const u = need();
    const b = await body(req);
    const token = String(b.token ?? "").toLowerCase();
    if (!/^[0-9a-f]{64,200}$/.test(token)) throw new FolioError(400, "bad_token", "token must be an APNs device token (hex).");
    const flag = (k: string) => (typeof b[k] === "boolean" ? (b[k] as boolean) : true);
    const row = {
      apns_token: token,
      user_id: u.id,
      environment: b.sandbox === true ? "sandbox" : "production",
      notify_suggestions: flag("suggestions"),
      notify_comments: flag("comments"),
      notify_edits: flag("edits"),
    };
    const { error } = await db.from("push_devices").upsert(row, { onConflict: "apns_token" });
    if (error) throw new FolioError(500, "database", error.message);
    return reply({ ok: true, suggestions: row.notify_suggestions, comments: row.notify_comments, edits: row.notify_edits });
  }
  const pushTok = path.match(/^\/api\/push\/([0-9a-fA-F]{64,200})$/);
  if (pushTok && method === "DELETE") {
    const u = need();
    await db.from("push_devices").delete().eq("user_id", u.id).eq("apns_token", pushTok[1].toLowerCase());
    return reply({ ok: true });
  }

  // ---------------------------------------------------------------- delete everything Folio keeps
  if (path === "/api/account" && method === "DELETE") {
    need();
    await deleteAccountData(db, actor.userId!);
    return reply({ ok: true });
  }

  return reply({ error: "not found" }, 404);
}
