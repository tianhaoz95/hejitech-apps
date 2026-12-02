// Link previews. When someone pastes a Folio link in Slack, iMessage, Discord or a doc, the unfurl
// shows what the artifact is: its title, description and a picture of the page itself.
//
// Only artifacts anyone with the link can view (visibility "link") say anything: a private
// artifact's /a/ page gets Folio's generic card, so a pasted private link never leaks a title.
// The picture is a 1200×630 screenshot of the current version, taken with Cloudflare Browser
// Rendering (the BROWSER binding) the first time it's asked for and kept in the bucket at
// <artifact>/og-v<n>.png, so each version is drawn once. Without the binding, or when drawing
// fails, it's the plain Folio card (public/og.png).
import puppeteer from "@cloudflare/puppeteer";
import { SLUG_RE } from "@folio/core";
import { renderBase } from "./render.ts";
import type { ArtifactRow } from "./service.ts";
import { BUCKET, type Db, type Env } from "./store.ts";

const W = 1200;
const H = 630;

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/"/g, "&quot;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

async function linkArtifact(db: Db, slug: string): Promise<ArtifactRow | null> {
  if (!SLUG_RE.test(slug)) return null;
  const { data } = await db.from("artifacts").select("id, slug, title, description, visibility, head_version, updated_at").eq("slug", slug).maybeSingle();
  return data && data.visibility === "link" ? (data as ArtifactRow) : null;
}

/** The <meta> tags for an /a/<slug> page (generic for anything not shared by link). */
export async function previewTags(env: Env, db: Db, slug: string): Promise<string> {
  const a = await linkArtifact(db, slug).catch(() => null);
  const title = a ? a.title : "An artifact on Folio";
  const description = a
    ? a.description || `An artifact on Folio, version ${a.head_version}. Open it to see the page, its history, suggestions and comments.`
    : "Artifacts every AI agent can share: one page, its full history, and the agents that worked on it.";
  const image = a ? `${env.PUBLIC_URL}/og/${a.slug}/${a.head_version}.png` : `${env.PUBLIC_URL}/og.png`;
  const url = a ? `${env.PUBLIC_URL}/a/${a.slug}` : env.PUBLIC_URL;
  return [
    `<meta property="og:type" content="website">`,
    `<meta property="og:site_name" content="Folio">`,
    `<meta property="og:title" content="${esc(title)}">`,
    `<meta property="og:description" content="${esc(description.slice(0, 300))}">`,
    `<meta property="og:url" content="${esc(url)}">`,
    `<meta property="og:image" content="${esc(image)}">`,
    `<meta property="og:image:width" content="${W}">`,
    `<meta property="og:image:height" content="${H}">`,
    `<meta name="twitter:card" content="summary_large_image">`,
    `<meta name="twitter:title" content="${esc(title)}">`,
    `<meta name="twitter:description" content="${esc(description.slice(0, 200))}">`,
    `<meta name="twitter:image" content="${esc(image)}">`,
    `<meta name="description" content="${esc(description.slice(0, 300))}">`,
  ].join("\n    ");
}

/** Adds the preview tags to the /a/ page's <head> (and its title for link artifacts). */
export async function withPreview(env: Env, db: Db, slug: string, res: Response): Promise<Response> {
  if (!(res.headers.get("Content-Type") ?? "").includes("text/html")) return res;
  const tags = await previewTags(env, db, slug);
  const a = await linkArtifact(db, slug).catch(() => null);
  let rw = new HTMLRewriter().on("head", { element: (el) => void el.append(tags, { html: true }) });
  if (a) rw = rw.on("title", { element: (el) => void el.setInnerContent(`${a.title} · Folio`) });
  return rw.transform(res);
}

const png = (body: BodyInit, cache: string) => new Response(body, { headers: { "Content-Type": "image/png", "Cache-Control": cache } });

async function fallback(env: Env, req: Request): Promise<Response> {
  const u = new URL(req.url);
  u.pathname = "/og.png";
  const r = await env.ASSETS.fetch(new Request(u.toString()));
  return png(await r.arrayBuffer(), "public, max-age=600");
}

/** A screenshot of the page at 1200×630 (null when it can't be drawn). */
export async function screenshot(env: Env, url: string): Promise<Uint8Array | null> {
  if (!env.BROWSER) return null;
  const browser = await puppeteer.launch(env.BROWSER as never);
  try {
    const page = await browser.newPage();
    await page.setViewport({ width: W, height: H, deviceScaleFactor: 1 });
    await page.goto(url, { waitUntil: "networkidle0", timeout: 8000 }).catch(() => undefined);
    // Charts and fonts settle a moment after the network goes quiet.
    await new Promise((r) => setTimeout(r, 400));
    return new Uint8Array((await page.screenshot({ type: "png", clip: { x: 0, y: 0, width: W, height: H } })) as Uint8Array);
  } finally {
    await browser.close().catch(() => undefined);
  }
}

const WATCH_W = 360;
const WATCH_MAX_H = 2400;

/** A narrow mobile/watch-width full-page PNG screenshot for Apple Watch Full Page mode. */
export async function watchSnapshot(env: Env, url: string): Promise<Uint8Array | null> {
  if (!env.BROWSER) return null;
  const browser = await puppeteer.launch(env.BROWSER as never);
  try {
    const page = await browser.newPage();
    await page.setViewport({ width: WATCH_W, height: 640, deviceScaleFactor: 2, isMobile: true });
    await page.goto(url, { waitUntil: "networkidle0", timeout: 8000 }).catch(() => undefined);
    await new Promise((r) => setTimeout(r, 400));
    const docHeight = await page
      .evaluate("Math.max(document.body?.scrollHeight || 640, document.documentElement?.scrollHeight || 640)")
      .catch(() => 640);
    const clipHeight = Math.min(Math.max(Number(docHeight) || 640, 200), WATCH_MAX_H);
    const shot = (await page.screenshot({ type: "png", clip: { x: 0, y: 0, width: WATCH_W, height: clipHeight } })) as Uint8Array;
    return new Uint8Array(shot);
  } finally {
    await browser.close().catch(() => undefined);
  }
}

export interface InspectResult {
  available: boolean;
  width: number;
  height: number;
  image: Uint8Array | null;
  page_errors: string[];
  console_errors: string[];
  failed_requests: { url: string; status: number | string }[];
}

/**
 * Renders an artifact URL in headless Chrome (Cloudflare Browser Rendering) and returns a PNG
 * screenshot plus any uncaught JS errors, console.error messages, and failed subresource requests.
 */
export async function inspectPage(
  env: Env,
  url: string,
  opts: { viewport?: "desktop" | "mobile"; fullPage?: boolean } = {}
): Promise<InspectResult> {
  const mobile = opts.viewport === "mobile";
  const width = mobile ? 390 : 1280;
  const height = mobile ? 844 : 800;
  if (!env.BROWSER) {
    return { available: false, width, height, image: null, page_errors: [], console_errors: [], failed_requests: [] };
  }
  const page_errors: string[] = [];
  const console_errors: string[] = [];
  const failed_requests: { url: string; status: number | string }[] = [];
  const browser = await puppeteer.launch(env.BROWSER as never);
  try {
    const page = await browser.newPage();
    await page.setViewport({ width, height, deviceScaleFactor: 1, isMobile: mobile });
    page.on("pageerror", (err: unknown) => {
      if (page_errors.length < 20) page_errors.push(err instanceof Error ? err.message : String(err));
    });
    page.on("console", (msg: { type(): string; text(): string }) => {
      if (msg.type() === "error" && console_errors.length < 20) console_errors.push(msg.text().slice(0, 500));
    });
    page.on("requestfailed", (req: { url(): string; failure(): { errorText?: string } | null }) => {
      if (failed_requests.length < 20) {
        failed_requests.push({ url: req.url().slice(0, 300), status: req.failure()?.errorText || "failed" });
      }
    });
    page.on("response", (res: { url(): string; status(): number }) => {
      if (res.status() >= 400 && failed_requests.length < 20) {
        failed_requests.push({ url: res.url().slice(0, 300), status: res.status() });
      }
    });
    await page.goto(url, { waitUntil: "networkidle0", timeout: 8000 }).catch(() => undefined);
    await new Promise((r) => setTimeout(r, 400));
    const shot = (await page.screenshot({ type: "png", fullPage: !!opts.fullPage })) as Uint8Array;
    return { available: true, width, height, image: new Uint8Array(shot), page_errors, console_errors, failed_requests };
  } finally {
    await browser.close().catch(() => undefined);
  }
}

/** GET /og/<slug>/<version>.png */
export async function handleOg(req: Request, env: Env, db: Db, url: URL): Promise<Response> {
  const m = url.pathname.match(/^\/og\/([^/]+)\/(\d+)\.png$/);
  const a = m ? await linkArtifact(db, m[1]).catch(() => null) : null;
  if (!a) return fallback(env, req);
  const version = Math.min(Number(m![2]) || a.head_version, a.head_version);
  const key = `${a.id}/og-v${version}.png`;
  const cached = await db.storage.from(BUCKET).download(key).catch(() => ({ data: null }));
  if (cached.data) return png(await cached.data.arrayBuffer(), "public, max-age=86400");
  try {
    const shot = await screenshot(env, `${await renderBase(env, a, version)}`);
    if (!shot) return fallback(env, req);
    await db.storage.from(BUCKET).upload(key, shot, { contentType: "image/png", upsert: true });
    return png(shot, "public, max-age=86400");
  } catch (e) {
    console.error("og screenshot failed", a.slug, e);
    return fallback(env, req);
  }
}
