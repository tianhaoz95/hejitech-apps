import { createAdminClient, SCREENSHOT_BUCKET, type Env } from "../env.ts";
import { corsHeaders, json } from "../_shared/http.ts";
import { normalizeCode, sanitizeEvents, sha256Hex, summarize } from "../_shared/sessions.ts";

const MAX_BODY_BYTES = 2 * 1024 * 1024;
export const MAX_SESSION_VIDEO_BYTES = 48 * 1024 * 1024;
const SESSIONS_PER_MINUTE = 30;
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

/**
 * Tester sessions from the SDK. Every call carries the project key and the tester's invite code, so
 * revoking a tester stops their uploads at once. Actions:
 *   join     checks the code (the app's opt-in screen, and once per launch)
 *   upload   stores a session's trace; with `video_bytes`, answers with a URL to PUT the video to
 *   uploaded confirms that the video arrived
 */
export async function handleTestSessions(req: Request, env: Env): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const text = await req.text();
  if (text.length > MAX_BODY_BYTES) return json({ error: "too_large" }, 413);
  let body: Record<string, unknown>;
  try {
    body = JSON.parse(text) as Record<string, unknown>;
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!body || typeof body !== "object") return json({ error: "invalid_json" }, 400);

  const admin = createAdminClient(env);
  const code = normalizeCode(body.code);
  if (typeof body.project_key !== "string" || !code) return json({ error: "invalid_code" }, 403);

  const { data: tester, error: testerError } = await admin
    .from("testers")
    .select("id, name, project_id, revoked_at, projects!inner(project_key)")
    .eq("code_hash", await sha256Hex(code))
    .eq("projects.project_key", body.project_key)
    .maybeSingle();
  // A failing database must not look like a revoked tester: the app would drop their sessions.
  if (testerError) return json({ error: "unavailable" }, 503);
  if (!tester || tester.revoked_at) return json({ error: "invalid_code" }, 403);

  if (body.action === "join") {
    await admin.from("testers").update({ last_seen_at: new Date().toISOString() }).eq("id", tester.id);
    return json({ tester: { name: tester.name } }, 200);
  }

  const id = typeof body.id === "string" && UUID.test(body.id) ? body.id.toLowerCase() : null;
  if (!id) return json({ error: "invalid_id" }, 400);
  const { data: existing, error: existingError } = await admin
    .from("test_sessions")
    .select("id, project_id, tester_id, video_path, video_state")
    .eq("id", id)
    .maybeSingle();
  if (existingError) return json({ error: "unavailable" }, 503);
  if (existing && (existing.project_id !== tester.project_id || existing.tester_id !== tester.id)) {
    return json({ error: "invalid_id" }, 409);
  }

  if (body.action === "upload") {
    const startedAt = new Date(String(body.started_at));
    const duration = Number(body.duration_ms);
    if (Number.isNaN(startedAt.getTime()) || !Number.isFinite(duration) || duration < 0) {
      return json({ error: "invalid_session" }, 400);
    }
    if (!existing) {
      const { count } = await admin
        .from("test_sessions")
        .select("id", { count: "exact", head: true })
        .eq("tester_id", tester.id)
        .gte("received_at", new Date(Date.now() - 60_000).toISOString());
      if ((count ?? 0) >= SESSIONS_PER_MINUTE) return json({ error: "rate_limited" }, 429);
    }

    const videoBytes = Number(body.video_bytes ?? 0);
    if (videoBytes > MAX_SESSION_VIDEO_BYTES) return json({ error: "video_too_large" }, 413);
    let wantsVideo = videoBytes > 0 && existing?.video_state !== "ready";
    if (wantsVideo) {
      // Over the plan's storage, the trace is still worth keeping.
      const { data: admission } = await admin.rpc("report_admission", { p_project_id: tester.project_id });
      if (admission?.store_media === false) wantsVideo = false;
    }
    const path = `${tester.project_id}/${id}/session.mp4`;
    const events = sanitizeEvents(body.events);
    const durationMs = Math.min(Math.round(duration), 86_400_000);
    const { error } = await admin.from("test_sessions").upsert({
      id,
      project_id: tester.project_id,
      tester_id: tester.id,
      mode: body.mode === "video" ? "video" : "trace",
      started_at: startedAt.toISOString(),
      duration_ms: durationMs,
      environment: body.environment && typeof body.environment === "object" ? body.environment : {},
      events,
      event_count: events.length,
      summary: summarize(events, durationMs),
      note: typeof body.note === "string" && body.note.trim() ? body.note.trim().slice(0, 2000) : null,
      ...(wantsVideo ? { video_path: path, video_state: "pending" } : {}),
    });
    if (error) return json({ error: "store_failed", message: error.message }, 500);
    if (!wantsVideo) return json({ id }, 200);

    const { data: signed, error: signError } = await admin.storage
      .from(SCREENSHOT_BUCKET)
      .createSignedUploadUrl(path, { upsert: true });
    if (signError || !signed) return json({ error: "store_failed", message: signError?.message }, 500);
    return json({ id, video_upload_url: signed.signedUrl }, 200);
  }

  if (body.action === "uploaded") {
    if (!existing?.video_path) return json({ error: "invalid_id" }, 404);
    if (existing.video_state === "ready") return json({ id }, 200);
    const { data: info, error } = await admin.storage.from(SCREENSHOT_BUCKET).info(existing.video_path);
    if (error || !info) return json({ error: "video_missing" }, 409);
    const size = Number(info.size ?? 0);
    if (size > MAX_SESSION_VIDEO_BYTES) {
      await admin.storage.from(SCREENSHOT_BUCKET).remove([existing.video_path]);
      await admin.from("test_sessions").update({ video_path: null, video_state: "none" }).eq("id", id);
      return json({ error: "video_too_large" }, 413);
    }
    const { error: updateError } = await admin
      .from("test_sessions")
      .update({ video_state: "ready", video_bytes: size })
      .eq("id", id);
    if (updateError) return json({ error: "store_failed", message: updateError.message }, 500);
    return json({ id }, 200);
  }

  return json({ error: "unknown_action" }, 400);
}
