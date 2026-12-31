// End-to-end check of tester sessions against a *local* stack: invite codes, uploads (trace and
// video), who can read what, and revoking. Not part of `npm test` (it needs Docker). Run it with:
//
//   supabase start                                 # repo root
//   npx wrangler dev --port 8801 …                 # projects/feedbackkit, with the local keys
//   cd cli && node --test test/test-sessions.integration.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createHmac, randomBytes, randomUUID } from "node:crypto";
import { createClient } from "@supabase/supabase-js";

const status = JSON.parse(execFileSync("supabase", ["status", "-o", "json"], { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }));
const ENDPOINT = `${process.env.FEEDBACKKIT_FUNCTIONS_URL ?? "http://127.0.0.1:8801"}/functions/v1/test-sessions`;
const admin = createClient(status.API_URL, status.SERVICE_ROLE_KEY, { db: { schema: "feedbackkit" }, auth: { persistSession: false } });

function mintJwt(userId) {
  const b64 = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const unsigned = `${b64({ alg: "HS256", typ: "JWT" })}.${b64({ sub: userId, role: "authenticated", aud: "authenticated", iat: now, exp: now + 3600 })}`;
  return `${unsigned}.${createHmac("sha256", status.JWT_SECRET).update(unsigned).digest("base64url")}`;
}

async function member(t) {
  const { data, error } = await admin.auth.admin.createUser({
    email: `sessions-${randomUUID()}@example.com`, password: randomBytes(12).toString("hex"), email_confirm: true,
  });
  assert.ifError(error);
  const jwt = mintJwt(data.user.id);
  const client = createClient(status.API_URL, status.ANON_KEY, { db: { schema: "feedbackkit" }, accessToken: async () => jwt });
  const { data: org, error: orgError } = await client.rpc("ensure_default_organization");
  assert.ifError(orgError);
  const { data: project, error: projectError } = await client.from("projects").insert({ name: "Sessions", organization_id: org }).select().single();
  assert.ifError(projectError);
  t.after(async () => {
    const { data: files } = await admin.from("test_sessions").select("video_path").eq("project_id", project.id).not("video_path", "is", null);
    if (files?.length) await admin.storage.from("feedbackkit").remove(files.map((f) => f.video_path));
    await admin.from("organizations").delete().eq("id", org);
    await admin.auth.admin.deleteUser(data.user.id);
  });
  return { client, project, org };
}

async function call(body) {
  const res = await fetch(ENDPOINT, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
  return { status: res.status, body: await res.json() };
}

test("a tester's sessions reach their team, and nobody else's", async (t) => {
  const [mine, other] = await Promise.all([member(t), member(t)]);
  // Unlimited plans skip the read-only seat check, which must not open the door to strangers.
  await admin.from("organization_billing").update({ limits_exempt: true }).in("organization_id", [mine.org, other.org]);

  const stolen = await other.client.rpc("create_tester", { p_project_id: mine.project.id, p_name: "Mallory" });
  assert.equal(stolen.error?.code, "42501");
  const { data: code, error } = await mine.client.rpc("create_tester", { p_project_id: mine.project.id, p_name: "Sam" });
  assert.ifError(error);
  assert.match(code, /^[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$/);
  assert.ok((await mine.client.from("testers").select("code_hash")).error, "the code's hash must not be readable");

  const auth = { project_key: mine.project.project_key, code: code.toLowerCase().replaceAll("-", " ") };
  assert.deepEqual(await call({ ...auth, action: "join" }), { status: 200, body: { tester: { name: "Sam" } } });
  assert.equal((await call({ ...auth, project_key: other.project.project_key, action: "join" })).status, 403);
  assert.equal((await call({ ...auth, code: "AAAA-AAAA-AAAA", action: "join" })).status, 403);

  const id = randomUUID();
  const session = {
    ...auth, action: "upload", id, mode: "trace", started_at: new Date().toISOString(), duration_ms: 5000,
    environment: { appVersion: "1.0" },
    events: [0, 200, 400].map((ms) => ({ t: ms, type: "tap", screen: "home", x: 0.5, y: 0.5, id: "save", label: "Mia" })),
  };
  assert.deepEqual(await call(session), { status: 200, body: { id } });
  assert.equal((await call(session)).status, 200, "sending again after a lost answer is fine");

  const { data: seen } = await mine.client.from("test_sessions").select("*");
  assert.equal(seen.length, 1);
  assert.equal(seen[0].summary.friction[0].kind, "repeated_taps");
  assert.ok(!JSON.stringify(seen[0].events).includes("Mia"));
  assert.deepEqual((await other.client.from("test_sessions").select("*")).data, []);
  assert.deepEqual((await other.client.from("testers").select("id")).data, []);

  // Another project's tester can't overwrite this session.
  const { data: otherCode } = await other.client.rpc("create_tester", { p_project_id: other.project.id, p_name: "Eve" });
  assert.equal((await call({ ...session, project_key: other.project.project_key, code: otherCode })).status, 409);

  // Members can mark a session reviewed, and nothing else.
  assert.ifError((await mine.client.from("test_sessions").update({ reviewed_at: new Date().toISOString() }).eq("id", id)).error);
  assert.ok((await mine.client.from("test_sessions").update({ note: "x" }).eq("id", id)).error);

  // Video: straight to storage with the URL, then confirmed.
  const video = randomUUID();
  const bytes = randomBytes(4096);
  const upload = await call({ ...session, id: video, mode: "video", video_bytes: bytes.length });
  assert.equal(upload.status, 200);
  assert.equal((await call({ ...auth, action: "uploaded", id: video })).status, 409, "not there yet");
  const put = await fetch(upload.body.video_upload_url, { method: "PUT", headers: { "Content-Type": "video/mp4" }, body: bytes });
  assert.equal(put.status, 200, await put.text());
  assert.equal((await call({ ...auth, action: "uploaded", id: video })).status, 200);
  const { data: stored } = await mine.client.from("test_sessions").select("video_path, video_bytes, video_state").eq("id", video).single();
  assert.equal(stored.video_state, "ready");
  assert.equal(stored.video_bytes, bytes.length);
  const { data: signed } = await mine.client.storage.from("feedbackkit").createSignedUrl(stored.video_path, 60);
  assert.equal((await (await fetch(signed.signedUrl)).arrayBuffer()).byteLength, bytes.length);
  assert.ok((await other.client.storage.from("feedbackkit").createSignedUrl(stored.video_path, 60)).error);
  assert.equal((await call({ ...session, id: randomUUID(), mode: "video", video_bytes: 60 * 1024 * 1024 })).status, 413);

  // Improvements belong to the project's team.
  const idea = { project_id: mine.project.id, title: "Bigger Save button" };
  assert.ok((await other.client.from("session_improvements").insert(idea)).error);
  assert.ifError((await mine.client.from("session_improvements").insert(idea)).error);

  // Revoking stops the tester at once.
  assert.ifError((await mine.client.from("testers").update({ revoked_at: new Date().toISOString() }).eq("name", "Sam")).error);
  assert.deepEqual(await call({ ...session, id: randomUUID() }), { status: 403, body: { error: "invalid_code" } });
});
