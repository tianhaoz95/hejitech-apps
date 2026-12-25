#!/usr/bin/env node
// Uploads Origami's Play bundle to a Google Play track (decision #102). Like the shared play.mjs
// (heji-google-play skill), but for a ~1.5 GB bundle: it streams the file instead of reading it into
// memory, and waits as long as Google takes to process it before answering (more than 5 minutes,
// which is where Node's fetch gives up).
//
//   node scripts/play_upload.mjs <app.aab> [track=internal] [release name]
//
// Credentials: PLAY_SERVICE_ACCOUNT_JSON, PLAY_SERVICE_ACCOUNT_FILE, or ~/Credentials/heji-play-publisher.json.
import { createSign } from "node:crypto";
import { createReadStream, readFileSync, statSync } from "node:fs";
import { request } from "node:https";
import { homedir } from "node:os";
import { join } from "node:path";

const PKG = "com.hejitech.kiln";
const API = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PKG}`;
const UPLOAD = `https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/${PKG}`;
const [file, track = "internal", name] = process.argv.slice(2);
if (!file) { console.error("usage: play_upload.mjs <app.aab> [track] [release name]"); process.exit(2); }

const sa = process.env.PLAY_SERVICE_ACCOUNT_JSON ? JSON.parse(process.env.PLAY_SERVICE_ACCOUNT_JSON)
  : JSON.parse(readFileSync(process.env.PLAY_SERVICE_ACCOUNT_FILE ?? join(homedir(), "Credentials", "heji-play-publisher.json"), "utf8"));

async function token() {
  const now = Math.floor(Date.now() / 1000);
  const enc = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
  const unsigned = `${enc({ alg: "RS256", typ: "JWT" })}.${enc({
    iss: sa.client_email, scope: "https://www.googleapis.com/auth/androidpublisher",
    aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600,
  })}`;
  const sig = createSign("RSA-SHA256").update(unsigned).sign(sa.private_key, "base64url");
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${unsigned}.${sig}` }),
  });
  const j = await r.json();
  if (!r.ok) throw new Error(`token: ${r.status} ${JSON.stringify(j)}`);
  return j.access_token;
}

async function call(auth, method, url, body) {
  const r = await fetch(url, {
    method, headers: { authorization: `Bearer ${auth}`, ...(body ? { "content-type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await r.text();
  if (!r.ok) throw new Error(`${method} ${url}: ${r.status} ${text.slice(0, 800)}`);
  return text ? JSON.parse(text) : {};
}

/** Streams the bundle; no timeout on the reply (Google processes a big bundle for minutes). */
function upload(auth, url, path) {
  const size = statSync(path).size;
  return new Promise((resolve, reject) => {
    const req = request(url, {
      method: "POST",
      headers: { authorization: `Bearer ${auth}`, "content-type": "application/octet-stream", "content-length": size },
      timeout: 0,
    }, (res) => {
      let text = "";
      res.on("data", (c) => { text += c; });
      res.on("end", () => res.statusCode < 300 ? resolve(JSON.parse(text)) : reject(new Error(`upload: ${res.statusCode} ${text.slice(0, 800)}`)));
    });
    req.on("error", reject);
    let sent = 0, shown = 0;
    const started = Date.now();
    createReadStream(path).on("data", (c) => {
      sent += c.length;
      const pct = Math.floor((sent / size) * 100);
      if (pct >= shown + 10) { shown = pct; console.log(`sent ${pct}% (${Math.round((Date.now() - started) / 1000)} s)`); }
    }).on("end", () => console.log("sent; Google is processing the bundle (can take 10+ minutes)")).pipe(req);
  });
}

let auth = await token();
console.log(`signed in as ${sa.client_email}`);
const edit = await call(auth, "POST", `${API}/edits`, {});
try {
  const bundle = await upload(auth, `${UPLOAD}/edits/${edit.id}/bundles?uploadType=media`, file);
  console.log(`uploaded versionCode ${bundle.versionCode}`);
  auth = await token(); // the processing may have outlived the first token
  await call(auth, "PUT", `${API}/edits/${edit.id}/tracks/${track}`, {
    track, releases: [{ name: name ?? String(bundle.versionCode), versionCodes: [String(bundle.versionCode)], status: "completed" }],
  });
  await call(auth, "POST", `${API}/edits/${edit.id}:commit`);
  console.log(`released ${bundle.versionCode} on ${track}`);
} catch (e) {
  await call(await token(), "DELETE", `${API}/edits/${edit.id}`).catch(() => {});
  throw e;
}
