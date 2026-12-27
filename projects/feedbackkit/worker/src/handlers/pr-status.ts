import { createAdminClient, createCallerClient, type Env } from "../env.ts";
import { corsHeaders, json } from "../_shared/http.ts";
import { syncPrStatus } from "../_shared/prStatus.ts";

export async function handlePrStatus(req: Request, env: Env): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const authHeader = req.headers.get("Authorization");
  if (!authHeader) return json({ error: "missing_auth" }, 401);

  let body: { project_id?: string; pr_number?: number };
  try {
    body = (await req.json()) as { project_id?: string; pr_number?: number };
  } catch {
    return json({ error: "invalid_json_body" }, 400);
  }
  if (!body.project_id || !Number.isInteger(body.pr_number)) return json({ error: "missing_fields" }, 400);

  const userClient = createCallerClient(env, { Authorization: authHeader });
  const { data: { user }, error: userError } = await userClient.auth.getUser(authHeader.replace(/^Bearer\s+/i, ""));
  if (userError || !user) return json({ error: "unauthorized" }, 401);

  const { data: project } = await userClient.from("projects").select("id").eq("id", body.project_id).maybeSingle();
  if (!project) return json({ error: "project_not_found" }, 404);

  await syncPrStatus(env, createAdminClient(env), project.id, body.pr_number!);
  return json({ ok: true }, 200);
}
