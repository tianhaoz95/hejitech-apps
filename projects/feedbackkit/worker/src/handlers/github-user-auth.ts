import { createAdminClient, createCallerClient, type Env } from "../env.ts";
import { githubUserAuthConfig, requestGitHubUserToken, tokenRow } from "../_shared/github.ts";
import { corsHeaders, json } from "../_shared/http.ts";

export async function handleGitHubUserAuth(req: Request, env: Env): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const config = githubUserAuthConfig(env);
  if (!config) {
    return json({ error: "github_user_auth_not_configured", message: "GitHub account connection isn't set up on this server yet." }, 501);
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader) return json({ error: "missing_auth" }, 401);
  const userClient = createCallerClient(env, { Authorization: authHeader });
  const { data: { user }, error: userError } = await userClient.auth.getUser(authHeader.replace(/^Bearer\s+/i, ""));
  if (userError || !user) return json({ error: "unauthorized" }, 401);

  let body: { action?: string; code?: string; redirect_uri?: string; state?: string };
  try {
    body = (await req.json()) as { action?: string; code?: string; redirect_uri?: string; state?: string };
  } catch {
    return json({ error: "invalid_json_body" }, 400);
  }

  if (body.action === "authorize_url") {
    if (!body.redirect_uri || !body.state) return json({ error: "missing_fields" }, 400);
    const url = new URL("https://github.com/login/oauth/authorize");
    url.searchParams.set("client_id", config.clientId);
    url.searchParams.set("redirect_uri", body.redirect_uri);
    url.searchParams.set("state", body.state);
    return json({ url: url.toString() }, 200);
  }

  if (body.action === "exchange") {
    if (!body.code || !body.redirect_uri) return json({ error: "missing_fields" }, 400);
    const token = await requestGitHubUserToken(env, { code: body.code, redirect_uri: body.redirect_uri });
    if (!token.access_token) {
      return json({ error: "github_exchange_failed", message: token.error_description ?? token.error ?? "GitHub didn't return a token." }, 400);
    }
    const me = await fetch("https://api.github.com/user", {
      headers: { Authorization: `Bearer ${token.access_token}`, Accept: "application/vnd.github+json", "User-Agent": "FeedbackKit" },
    });
    const login = me.ok ? (((await me.json()) as { login?: string }).login ?? null) : null;

    const adminClient = createAdminClient(env);
    const { error } = await adminClient
      .from("github_user_tokens")
      .upsert({ user_id: user.id, github_login: login, ...tokenRow(token) });
    if (error) return json({ error: "store_failed", message: error.message }, 500);
    return json({ github_login: login }, 200);
  }

  return json({ error: "unknown_action" }, 400);
}
