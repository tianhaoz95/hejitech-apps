// Shared by the scripts in scripts/agent-preview/: reading a FeedbackKit
// report and attaching an after-fix preview to it, as the access token in
// FEEDBACKKIT_TOKEN (an agent run's report-limited token, or any token with
// feedback:read / previews:write). Mirrors cli/src/loop.ts attachPreview.

import { mkdirSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

// Same defaults as cli/src/supabaseClient.ts (the hosted backend's public URL and publishable key).
const API_URL = (process.env.FEEDBACKKIT_API_URL ?? "https://jitdzllkxfhlrxxvljhp.supabase.co").replace(/\/+$/, "");
const ANON_KEY = process.env.FEEDBACKKIT_ANON_KEY ?? "sb_publishable_lZSe_L4Wd0Sw01h25eixzQ_vLU7FPP8";
const FUNCTIONS_URL = (process.env.FEEDBACKKIT_FUNCTIONS_URL ?? "https://feedback-kit.hejitech.workers.dev").replace(/\/+$/, "");
const TOKEN = process.env.FEEDBACKKIT_TOKEN?.trim() || null;

/** Exit code for "nothing to capture" (not this kind of report, or already attached). */
export const SKIP = 3;

/**
 * Where a capture goes without --out: .agent-preview/ in this repo (gitignored).
 * Not the system temp dir: headless Antigravity can't open files outside the
 * workspace, and trying ends the agent's whole run.
 */
export function defaultOut() {
  const dir = join(resolve(dirname(fileURLToPath(import.meta.url)), "../.."), ".agent-preview");
  mkdirSync(dir, { recursive: true });
  return join(dir, `after-${new Date().toISOString().replace(/[:.]/g, "-")}.png`);
}

export function log(message) {
  console.error(`agent-preview: ${message}`);
}

export async function hosted(path, init = {}) {
  if (!TOKEN) throw new Error("Needs FEEDBACKKIT_TOKEN (a FeedbackKit access token for the report).");
  const extra = path.startsWith("/rest/v1/") ? { "Accept-Profile": "feedbackkit", "Content-Profile": "feedbackkit" } : {};
  const res = await fetch(`${API_URL}${path}`, {
    ...init,
    headers: { apikey: ANON_KEY, "x-feedbackkit-token": TOKEN, ...extra, ...(init.headers ?? {}) },
  });
  if (!res.ok) throw new Error(`${path.split("?")[0]}: ${res.status} ${await res.text()}`);
  return res;
}

/** The report, its timeline and project name, and (with `images`) its screenshots' bytes by storage path. */
export async function fetchReport(id, { images: withImages = false } = {}) {
  const [item] = await (await hosted(`/rest/v1/feedback_items?id=eq.${id}&select=*`)).json();
  if (!item) throw new Error(`Report ${id} not found (or the token can't read it).`);
  const events = await hosted(`/rest/v1/feedback_events?feedback_id=eq.${id}&select=*&order=created_at`)
    .then((r) => r.json())
    .catch(() => []);
  const project = await hosted(`/rest/v1/projects?id=eq.${item.project_id}&select=id,name`)
    .then((r) => r.json())
    .then((rows) => rows[0] ?? null)
    .catch(() => null);
  const images = {};
  for (const path of withImages ? [item.screenshot_raw_path, item.screenshot_annotated_path].filter(Boolean) : []) {
    try {
      const { signedURL } = await (
        await hosted(`/storage/v1/object/sign/feedbackkit/${path}`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ expiresIn: 300 }),
        })
      ).json();
      const res = await fetch(`${API_URL}/storage/v1${signedURL}`);
      if (res.ok) images[path] = new Uint8Array(await res.arrayBuffer());
    } catch {
      // A placeholder shows instead; the page itself is what matters.
    }
  }
  return { item, events, project, images };
}

/** True when the report got an after-fix preview at or after `since` (an ISO time). */
export function hasPreviewSince(report, since) {
  const t = Date.parse(since);
  return report.events.some((e) => e.kind === "after_screenshot" && Date.parse(e.created_at) >= t);
}

export async function attach(id, bytes, caption) {
  if (!TOKEN) throw new Error("Needs FEEDBACKKIT_TOKEN (a FeedbackKit access token for the report).");
  const url = new URL(`${FUNCTIONS_URL}/functions/v1/attach-preview`);
  url.searchParams.set("feedback_id", id);
  url.searchParams.set("actor_label", process.env.FEEDBACKKIT_ACTOR_LABEL ?? "Coding agent");
  url.searchParams.set("actor_type", "agent");
  if (caption) url.searchParams.set("caption", caption);
  const res = await fetch(url, {
    method: "POST",
    headers: { apikey: ANON_KEY, "x-feedbackkit-token": TOKEN, "Content-Type": "application/octet-stream" },
    body: bytes,
  });
  if (!res.ok) throw new Error(`${url.pathname}: ${res.status} ${await res.text()}`);
  return res.json();
}
