// GET /api/widget?key=<widget key>: the Even Hub Dashboard Widget's data (core's widget.ts says what
// each field holds). The Even app polls it and can't send headers, so the glasses prove who they are
// with a key in the query: the SHA-256 of their device token, which the plugin stores as
// `fitloop:widget_key` once paired. That's the hash device_tokens already keeps, so a key that leaks
// (query strings show up in logs) reads today's summary and nothing else: every other route needs the
// token itself. Always 200 with words: the widget shows text, never errors.
import { localDate, widgetMessage, widgetView, type WidgetView } from "@fitloop/core";
import { freshProStatus } from "./play.ts";
import { loadSettings, today, type Db, type Env } from "./store.ts";

const HEX64 = /^[0-9a-f]{64}$/;

export async function widget(env: Env, db: Db, url: URL, now = Date.now()): Promise<WidgetView> {
  const key = (url.searchParams.get("key") ?? "").trim().toLowerCase();
  if (!HEX64.test(key)) return widgetMessage("Open FitLoop on your\nglasses to connect", "Pair them in the FitLoop app first.");
  const { data } = await db.rpc("resolve_device_token", { p_token_hash: key });
  const userId = (Array.isArray(data) ? (data[0] as { user_id: string } | undefined) : undefined)?.user_id;
  if (!userId) return widgetMessage("These glasses aren't\npaired anymore", "Pair them again in the FitLoop app.");
  if (!(await freshProStatus(env, db, userId, undefined, now)).pro) return widgetMessage("FitLoop Pro is needed\nfor the glasses", "Get it in the FitLoop app.");
  // The user's own day: their settings' time zone says when today starts.
  const { settings } = await loadSettings(db, userId);
  const day = await today(db, userId, localDate(now, settings.timezone));
  return widgetView(day.state, day.plan?.change_note ?? null);
}
