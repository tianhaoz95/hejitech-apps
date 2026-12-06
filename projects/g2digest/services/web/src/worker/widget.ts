// GET /api/widget?key=<widget key>: the Even Hub Dashboard Widget's data (core's widget.ts says what
// each field holds). The Even app polls it and can't send headers, so the glasses prove who they are
// with a key in the query: the SHA-256 of their device token, which the plugin stores as
// `g2digest:widget_key` once paired. That's the hash device_tokens already keeps, so a key that leaks
// (query strings show up in logs) reads the latest edition's headlines and nothing else: every other
// route needs the token itself. Always 200 with words: the widget shows text, never errors.
import { widgetMessage, widgetView, type Bundle, type WidgetView } from "@g2digest/core";
import { proStatus } from "./billing.ts";
import { promoteDueEditions, type Db } from "./store.ts";

const HEX64 = /^[0-9a-f]{64}$/;

export async function widget(db: Db, url: URL, now = Date.now()): Promise<WidgetView> {
  const key = (url.searchParams.get("key") ?? "").trim().toLowerCase();
  if (!HEX64.test(key)) return widgetMessage("Open G2 Digest on your\nglasses to connect", "Pair them in the G2 Digest app first.");
  const { data } = await db.rpc("resolve_device_token", { p_token_hash: key });
  const row = Array.isArray(data) ? (data[0] as { user_id: string; kind: "glasses" | "feed" } | undefined) : undefined;
  if (!row || row.kind !== "glasses") return widgetMessage("These glasses aren't\npaired anymore", "Pair them again in the G2 Digest app.");
  const email = (await db.auth.admin.getUserById(row.user_id).catch(() => null))?.data.user?.email;
  if (!(await proStatus(db, row.user_id, email)).pro) return widgetMessage("G2 Digest Pro is\nneeded for the glasses", "Get it in the G2 Digest app.");
  await promoteDueEditions(db, row.user_id).catch(() => undefined);
  const { data: e } = await db.from("editions").select("date, title, published_at, bundle").eq("user_id", row.user_id).eq("status", "published")
    .order("date", { ascending: false }).limit(1).maybeSingle();
  return widgetView(e ? (e as { date: string; title: string; published_at: string | null; bundle: Bundle }) : null, now);
}
