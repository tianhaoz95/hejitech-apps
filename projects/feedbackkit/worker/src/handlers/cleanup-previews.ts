import { createAdminClient, SCREENSHOT_BUCKET, type Env } from "../env.ts";
import { timingSafeEqual } from "../_shared/encoding.ts";
import { json } from "../_shared/http.ts";

export async function handleCleanupPreviews(req: Request, env: Env): Promise<Response> {
  const secret = env.MAINTENANCE_SECRET;
  const provided = req.headers.get("x-maintenance-secret") ?? "";
  if (!secret || !timingSafeEqual(provided, secret)) {
    return json({ error: "unauthorized" }, 401);
  }

  try {
    const admin = createAdminClient(env);

    let expired = 0;
    for (let round = 0; round < 10; round++) {
      const { data: due, error } = await admin.rpc("previews_to_expire", { p_limit: 200 });
      if (error) return json({ error: "query_failed", message: error.message }, 500);
      if (!due?.length) break;

      const { error: removeError } = await admin.storage.from(SCREENSHOT_BUCKET).remove(due.map((d: { path: string }) => d.path));
      if (removeError) return json({ error: "remove_failed", message: removeError.message, expired }, 500);

      const now = new Date().toISOString();
      for (const { event_id } of due as { event_id: string }[]) {
        const { data: event } = await admin.from("feedback_events").select("data").eq("id", event_id).single();
        if (!event) continue;
        const { media_path: _m, screenshot_path: _s, ...rest } = event.data ?? {};
        await admin.from("feedback_events").update({ data: { ...rest, expired_at: now } }).eq("id", event_id);
        expired++;
      }
    }

    let mediaExpired = 0;
    for (let round = 0; round < 10; round++) {
      const { data: due, error } = await admin.rpc("free_media_to_expire", { p_limit: 200 });
      if (error || !due?.length) break;

      const paths = (due as { paths: string[] }[]).flatMap((d) => d.paths);
      if (paths.length) {
        const { error: removeError } = await admin.storage.from(SCREENSHOT_BUCKET).remove(paths);
        if (removeError) return json({ error: "remove_failed", message: removeError.message, expired, mediaExpired }, 500);
      }
      const { error: updateError } = await admin
        .from("feedback_items")
        .update({
          screenshot_raw_path: null,
          screenshot_annotated_path: null,
          attachment_path: null,
          media_expired_at: new Date().toISOString(),
        })
        .in("id", (due as { feedback_id: string }[]).map((d) => d.feedback_id));
      if (updateError) return json({ error: "update_failed", message: updateError.message, expired, mediaExpired }, 500);
      mediaExpired += due.length;
    }

    // Tester sessions: videos are kept 14 days, traces 90.
    let sessionVideos = 0;
    const videoCutoff = new Date(Date.now() - 14 * 24 * 3600 * 1000).toISOString();
    for (let round = 0; round < 10; round++) {
      const { data: due, error } = await admin
        .from("test_sessions")
        .select("id, video_path")
        .not("video_path", "is", null)
        .lt("received_at", videoCutoff)
        .limit(100);
      if (error) return json({ error: "query_failed", message: error.message }, 500);
      if (!due?.length) break;
      const { error: removeError } = await admin.storage.from(SCREENSHOT_BUCKET).remove(due.map((d) => d.video_path as string));
      if (removeError) return json({ error: "remove_failed", message: removeError.message, sessionVideos }, 500);
      const { error: updateError } = await admin
        .from("test_sessions")
        .update({ video_path: null, video_state: "expired" })
        .in("id", due.map((d) => d.id));
      if (updateError) return json({ error: "update_failed", message: updateError.message, sessionVideos }, 500);
      sessionVideos += due.length;
    }
    const { count: sessions } = await admin
      .from("test_sessions")
      .delete({ count: "exact" })
      .lt("received_at", new Date(Date.now() - 90 * 24 * 3600 * 1000).toISOString());

    const dayAgo = new Date(Date.now() - 24 * 3600 * 1000).toISOString();
    const { count: tokens } = await admin
      .from("access_tokens")
      .delete({ count: "exact" })
      .not("feedback_id", "is", null)
      .lt("expires_at", dayAgo);

    return json({ expired, media_expired: mediaExpired, deleted_tokens: tokens ?? 0, session_videos: sessionVideos, sessions: sessions ?? 0 }, 200);
  } catch (err) {
    console.error("cleanup-previews error:", err);
    return json({ error: "internal_error", message: err instanceof Error ? err.message : String(err) }, 500);
  }
}
