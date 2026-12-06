// GET /api/widget?key=<widget key>: the Even Hub Dashboard Widget's data (core's widget.ts says what
// each field holds). The Even app polls it every minute and can't send headers, so the glasses prove
// who they are with a key in the query: the SHA-256 of their device token, which the plugin stores
// as `headway:widget_key` once it's paired. That's the hash device_tokens already keeps, so a key
// that leaks (query strings show up in logs) reads this board and nothing else: every other route
// needs the token itself. Always 200 with a readable message: the widget shows text, never errors.
import { commuteBoard, message, progress, widgetView, type WidgetView } from "@headway/core";
import type { Db, Env } from "./store.ts";
import { loadSettings, loadSnapshot, loadTracked } from "./store.ts";
import { freshProStatus } from "./play.ts";

const HEX64 = /^[0-9a-f]{64}$/;

export async function widget(env: Env, db: Db, url: URL, now: number): Promise<WidgetView> {
  const key = (url.searchParams.get("key") ?? "").trim().toLowerCase();
  if (!HEX64.test(key)) return message("HEADWAY", "Open Headway on your\nglasses to connect", "Pair them in the Headway app first.");
  const { data } = await db.rpc("resolve_device_token", { p_token_hash: key });
  const row = Array.isArray(data) ? (data[0] as { user_id: string } | undefined) : undefined;
  if (!row) return message("HEADWAY", "These glasses aren't\npaired anymore", "Pair them again in the Headway app.");
  if (!(await freshProStatus(env, db, row.user_id, undefined, now)).pro) {
    return message("HEADWAY", "Headway Pro is needed\nfor the glasses", "Get it in the Headway app.");
  }
  const [{ settings }, snapshot, tracked] = await Promise.all([loadSettings(db, row.user_id), loadSnapshot(db), loadTracked(db, row.user_id)]);
  const board = commuteBoard(settings, now, snapshot);
  return widgetView(board, now, tracked ? progress(tracked, now, snapshot) : null);
}
