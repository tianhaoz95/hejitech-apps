import { createAdminClient, type Env } from "../env.ts";
import { getApnsConfig, sendApns } from "../_shared/apns.ts";
import { timingSafeEqual } from "../_shared/encoding.ts";
import { json } from "../_shared/http.ts";

export async function handleSendPush(req: Request, env: Env): Promise<Response> {
  if (req.method !== "POST") return json({ error: "method not allowed" }, 405);

  const secret = env.PUSH_WEBHOOK_SECRET;
  if (!secret) return json({ skipped: "push_not_configured" }, 200);
  if (!timingSafeEqual(req.headers.get("x-push-secret") ?? "", secret)) {
    return json({ error: "unauthorized" }, 401);
  }

  const config = getApnsConfig(env);
  if (!config) return json({ skipped: "push_not_configured" }, 200);

  let notificationId: string | undefined;
  try {
    notificationId = ((await req.json()) as { notification_id?: string }).notification_id;
  } catch {
    return json({ error: "invalid JSON body" }, 400);
  }
  if (!notificationId) return json({ error: "missing notification_id" }, 400);

  const admin = createAdminClient(env);

  const { data: notification, error } = await admin
    .from("notifications")
    .select("id, user_id, project_id, feedback_id, kind, title, body, read_at")
    .eq("id", notificationId)
    .maybeSingle();
  if (error) return json({ error: "failed to load notification", detail: error.message }, 500);
  if (!notification || notification.read_at) return json({ skipped: "not_found_or_read" }, 200);

  const [{ data: devices }, { count: unread }] = await Promise.all([
    admin.from("push_devices").select("id, token, environment, bundle_id").eq("user_id", notification.user_id),
    admin
      .from("notifications")
      .select("id", { count: "exact", head: true })
      .eq("user_id", notification.user_id)
      .is("read_at", null),
  ]);
  if (!devices || devices.length === 0) return json({ sent: 0 }, 200);

  const payload = {
    aps: {
      alert: { title: notification.title, body: notification.body ?? "" },
      sound: "default",
      badge: unread ?? 1,
      "thread-id": notification.project_id ?? "feedbackkit",
    },
    notification_id: notification.id,
    kind: notification.kind,
    project_id: notification.project_id,
    feedback_id: notification.feedback_id,
  };

  let sent = 0;
  const stale: string[] = [];
  for (const device of devices) {
    const result = await sendApns(
      { ...config, bundleId: device.bundle_id || config.bundleId },
      device.token,
      device.environment === "sandbox" ? "sandbox" : "production",
      payload,
      { collapseId: notification.id },
    );
    if (result.ok) sent++;
    else if (result.unregistered) stale.push(device.id);
    else console.warn(`APNs rejected a push: ${result.status} ${result.reason ?? ""}`);
  }
  if (stale.length > 0) await admin.from("push_devices").delete().in("id", stale);

  return json({ sent, removed: stale.length }, 200);
}
