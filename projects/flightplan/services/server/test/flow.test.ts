// End to end through the HTTP handler: the phone (device token) and agents (MCP), with a fixed
// clock in a real time zone. Runs on both stores.
import { test } from "node:test";
import assert from "node:assert/strict";
import { Flightplan } from "../src/core/service.ts";
import { MemoryStore, type Store } from "../src/core/store.ts";
import { handle } from "../src/core/http.ts";
import { SqliteStore } from "../src/node/sqlite-store.ts";
import { zoned, localParts, addDays, subtract } from "../src/core/time.ts";

const TZ = "America/Los_Angeles";
const DAY = "2026-12-01"; // a Tuesday

function setup(store: Store) {
  let now = zoned(DAY, "07:30", TZ);
  const fp = new Flightplan(store, { now: () => now, spaceName: "Test" });
  const call = async (method: string, path: string, token?: string, body?: unknown) => {
    const r = await handle(fp, new Request(`http://fp.test${path}`, {
      method, headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), "content-type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    }));
    const text = await r.text();
    return { status: r.status, body: text ? JSON.parse(text) : null };
  };
  let rpcId = 0;
  const mcp = async (token: string, name: string, args: unknown = {}) => {
    const r = await call("POST", "/mcp", token, { jsonrpc: "2.0", id: ++rpcId, method: "tools/call", params: { name, arguments: args } });
    assert.equal(r.status, 200);
    const res = r.body.result;
    if (res.isError) throw new Error(`${name}: ${res.content[0].text}`);
    return res.structuredContent;
  };
  return { fp, call, mcp, setNow: (t: number) => { now = t; }, at: (t: string, d = DAY) => new Date(zoned(d, t, TZ)).toISOString() };
}

async function boot(store: Store) {
  const h = setup(store);
  const u = await h.fp.createUser("Alex");
  const p = await h.fp.createPairing(u.id);
  const paired = await h.call("POST", "/api/pair", undefined, { code: p.code.toLowerCase().slice(0, 4) + "-" + p.code.slice(4), device_name: "iPhone" });
  assert.equal(paired.status, 200, JSON.stringify(paired.body));
  const dev = paired.body.token as string;
  assert.equal((await h.call("PATCH", "/api/settings", dev, { timezone: TZ })).status, 200);
  const ag = await h.call("POST", "/api/agents", dev, { name: "Claude Code · api" });
  const ag2 = await h.call("POST", "/api/agents", dev, { name: "Codex" });
  return { ...h, dev, agent: ag.body.token as string, agentId: ag.body.agent.id as string, agent2: ag2.body.token as string, setup: ag.body.setup };
}

test("time helpers handle DST and gaps", () => {
  assert.equal(new Date(zoned("2026-03-08", "09:00", TZ)).toISOString(), "2026-03-08T16:00:00.000Z"); // PDT
  assert.equal(new Date(zoned("2026-03-07", "09:00", TZ)).toISOString(), "2026-03-07T17:00:00.000Z"); // PST
  assert.equal(localParts(zoned("2026-12-01", "23:30", TZ), TZ).date, "2026-12-01");
  assert.equal(localParts(zoned("2026-12-01", "23:30", TZ), TZ).dow, 2);
  assert.equal(addDays("2026-12-31", 1), "2027-01-01");
  assert.deepEqual(subtract(0, 100, [[10, 20], [15, 30], [90, 120]]), [[0, 10], [30, 90]]);
});

for (const [name, make] of [["memory", () => new MemoryStore()], ["sqlite", () => new SqliteStore(":memory:")]] as const) {
  test(`full flow (${name} store)`, async () => {
    const h = await boot(make());
    const { call, mcp, dev, agent, agent2, at } = h;

    // Auth boundaries.
    assert.equal((await call("GET", "/api/state", agent)).status, 403);
    assert.equal((await call("POST", "/mcp", dev, { jsonrpc: "2.0", id: 1, method: "tools/list" })).status, 401);
    assert.equal((await call("POST", "/mcp", "nope", { jsonrpc: "2.0", id: 1, method: "tools/list" })).status, 401);
    assert.equal((await call("POST", "/api/pair", undefined, { code: "WRONGCODE" })).status, 401);
    assert.match(h.setup.claude_code, /claude mcp add --transport http flightplan http:\/\/fp\.test\/mcp/);

    // MCP handshake.
    const init = await call("POST", "/mcp", agent, { jsonrpc: "2.0", id: 1, method: "initialize", params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "t", version: "1" } } });
    assert.equal(init.body.result.protocolVersion, "2025-06-18");
    assert.equal((await call("POST", "/mcp", agent, { jsonrpc: "2.0", method: "notifications/initialized" })).status, 202);
    const tools = await call("POST", "/mcp", agent, { jsonrpc: "2.0", id: 2, method: "tools/list" });
    assert.deepEqual(tools.body.result.tools.map((t: { name: string }) => t.name), ["create_task", "pull_task", "register_run", "heartbeat", "land", "get_decision", "get_free_time", "propose_plan", "move_block", "withdraw", "get_routine", "propose_routine"]);
    const prompts = await call("POST", "/mcp", agent, { jsonrpc: "2.0", id: 3, method: "prompts/get", params: { name: "weekly_routine" } });
    assert.match(prompts.body.result.messages[0].content.text, /propose_routine/);

    // The owner's own entries: agents see them only as busy.
    await call("POST", "/api/entries", dev, { title: "Secret dentist", start: at("12:00"), end: at("13:00"), category: "life" });
    await call("POST", "/api/entries", dev, { title: "Standup", start: at("09:30"), end: at("09:45") });
    const ft = await mcp(agent, "get_free_time", { from: DAY });
    assert.equal(JSON.stringify(ft).includes("dentist"), false);
    assert.equal(ft.days.length, 1);
    assert.equal(ft.days[0].busy.length, 2);
    assert.equal(ft.days[0].routine_windows.length, 3);
    assert.equal(ft.days[0].free[0].start, at("08:00"));

    // Runs, hooks and landing.
    const run = await mcp(agent, "register_run", { title: "Cache prototypes", lane: "cluster", expected_end: at("09:00"), idempotency_key: "k1", session_ref: "sess-1" });
    assert.deepEqual(await mcp(agent, "register_run", { title: "dup", expected_end: at("09:00"), idempotency_key: "k1" }), { run_id: run.run_id, deduplicated: true });
    const hook = await call("POST", "/hooks/claude-code", agent, { session_id: "sess-1", hook_event_name: "Notification", message: "Claude needs your permission" });
    assert.equal(hook.body.matched, 1);
    let st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
    assert.equal(st.body.runs[0].health, "waiting");
    await assert.rejects(mcp(agent2, "heartbeat", { run_id: run.run_id, progress: 0.5 }), /No run/);
    await call("POST", `/api/runs/${run.run_id}/cancel`, dev);
    assert.equal((await mcp(agent, "heartbeat", { run_id: run.run_id, progress: 0.5, health: "ok" })).cancel_requested, true);
    const landed = await mcp(agent, "land", {
      run_id: run.run_id, title: "Cache layer: A or B?", decision: "Which cache layer?", options: ["A", "B"], recommendation: "B",
      skim: { min: 3, summary: "B is faster" }, deep: { min: 30, artifact_ref: "pr/412" }, blocks: ["x", "y"], idempotency_key: "l1",
    });
    assert.equal(landed.calibrated_min, 30);
    assert.equal((await mcp(agent, "get_decision", { landing_id: landed.landing_id })).status, "pending");
    await assert.rejects(mcp(agent2, "get_decision", { landing_id: landed.landing_id }), /No landing/);

    // Planning: first plan of the day is a draft.
    const v = (await mcp(agent, "get_free_time", { from: DAY })).version;
    const rejected = await mcp(agent, "propose_plan", { based_on: v, blocks: [
      { kind: "focus", start: at("09:00"), end: at("10:00"), why: "x" },
      { kind: "review", start: at("18:30"), end: at("19:00"), why: "late" },
    ] });
    assert.equal(rejected.status, "rejected");
    assert.ok(rejected.reasons.some((r: string) => r.includes("busy entry")));
    assert.ok(rejected.reasons.some((r: string) => r.includes("quiet hours")));
    const over = await mcp(agent, "propose_plan", { based_on: v, blocks: [
      { kind: "focus", start: at("08:00"), end: at("09:30"), why: "a" }, { kind: "focus", start: at("10:00"), end: at("12:00"), why: "b" },
    ] });
    assert.ok(over.reasons.some((r: string) => r.includes("daily cap")));
    const draft = await mcp(agent, "propose_plan", { based_on: v, note: "Focus first", blocks: [
      { kind: "focus", title: "Focus: retries", start: at("10:00"), end: at("11:30"), refs: [], why: "Morning window" },
      { kind: "review", title: "Review: cache", start: at("13:30"), end: at("14:15"), refs: [landed.landing_id], why: "Unblocks 2" },
    ] });
    assert.equal(draft.status, "draft");
    st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
    assert.equal(st.body.blocks.length, 0);
    assert.equal(st.body.plans[0].status, "draft");
    assert.equal((await call("POST", `/api/plans/${draft.plan_id}/accept`, dev)).status, 200);
    st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
    assert.equal(st.body.blocks.length, 2);

    // A second planner with a stale version gets a conflict; with a fresh one it applies at once.
    assert.equal((await mcp(agent2, "propose_plan", { based_on: v, blocks: [] , day: DAY })).status, "conflict");
    const ft2 = await mcp(agent2, "get_free_time", { from: DAY });
    assert.equal(ft2.days[0].booked_min, 135);
    assert.equal(ft2.queue.landings[0].has_review_block, true);
    const keep = ft2.days[0].agent_blocks.find((b: { kind: string }) => b.kind === "review");
    const replan = await mcp(agent2, "propose_plan", { based_on: ft2.version, blocks: [
      { id: keep.id, kind: "review", title: keep.title, start: keep.start, end: keep.end, refs: keep.refs, why: keep.why },
      { kind: "launch", title: "Launch overnight", start: at("17:30"), end: at("17:45"), refs: [], why: "Before you log off" },
    ] });
    assert.equal(replan.status, "accepted");
    st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
    assert.deepEqual(st.body.blocks.map((b: { kind: string }) => b.kind).sort(), ["launch", "review"]);
    assert.ok(st.body.blocks.some((b: { id: string }) => b.id === keep.id));
    // Undo puts the previous plan's blocks back.
    await call("POST", `/api/plans/${replan.plan_id}/undo`, dev);
    st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
    assert.deepEqual(st.body.blocks.map((b: { kind: string }) => b.kind).sort(), ["focus", "review"]);

    // move_block: agent blocks only, same rules.
    const focus = st.body.blocks.find((b: { kind: string }) => b.kind === "focus");
    const ver = (await mcp(agent, "get_free_time", { from: DAY })).version;
    assert.equal((await mcp(agent, "move_block", { block_id: focus.id, start: at("12:15"), end: at("12:45"), why: "x" })).status, "rejected");
    const moved = await mcp(agent, "move_block", { block_id: focus.id, start: at("15:00"), end: at("16:30"), why: "Standup ran long", based_on: ver });
    assert.equal(moved.status, "ok");
    await assert.rejects(mcp(agent, "move_block", { block_id: st.body.entries[0].id, start: at("15:00"), end: at("16:00"), why: "x" }), /own entries/);

    // A timed review calibrates the agent.
    h.setNow(zoned(DAY, "13:30", TZ));
    await call("POST", `/api/landings/${landed.landing_id}/start-review`, dev);
    h.setNow(zoned(DAY, "14:30", TZ));
    const decided = await call("POST", `/api/landings/${landed.landing_id}/decide`, dev, { option: "b", note: "Ship B" });
    assert.equal(decided.status, 200, JSON.stringify(decided.body));
    assert.deepEqual(await mcp(agent, "get_decision", { landing_id: landed.landing_id }), { status: "decided", chosen_option: "b", chosen_label: "B", note: "Ship B", decided_at: new Date(zoned(DAY, "14:30", TZ)).toISOString() });
    const land2 = await mcp(agent, "land", { title: "Next", decision: "?", deep: { min: 10 } });
    assert.equal(land2.calibrated_min, 13); // factor 1 → 0.7 + 2.0 × 0.3 = 1.3

    // Withdrawing a landing gives back its review block.
    const v3 = (await mcp(agent, "get_free_time", { from: DAY })).version;
    const p3 = await mcp(agent, "propose_plan", { based_on: v3, blocks: [{ kind: "review", start: at("16:30"), end: at("16:45"), refs: [land2.landing_id], why: "quick" }] });
    assert.equal(p3.status, "accepted");
    await mcp(agent, "withdraw", { landing_id: land2.landing_id, reason: "superseded" });
    st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
    assert.equal(st.body.blocks.length, 0);
  });
}

test("tasks: propose, accept, pull, run, land", async () => {
  const { call, mcp, dev, agent, agent2, at } = await boot(new MemoryStore());
  const t = await mcp(agent, "create_task", { title: "Migrate tests", kind: "delegate", est: { run_min: 60 } });
  assert.equal(t.status, "proposed");
  assert.equal((await mcp(agent2, "pull_task", {})).none, true);
  await call("PATCH", `/api/tasks/${t.task_id}`, dev, { status: "todo", agent_may_start: true });
  assert.equal((await mcp(agent2, "pull_task", { max_run_min: 30 })).none, true);
  const pulled = await mcp(agent2, "pull_task", { max_run_min: 120 });
  assert.equal(pulled.task.id, t.task_id);
  assert.equal((await mcp(agent, "pull_task", {})).none, true); // claimed
  const r = await mcp(agent2, "register_run", { task_id: t.task_id, title: "Migrate", expected_end: at("12:00") });
  await mcp(agent2, "land", { run_id: r.run_id, title: "Migrated", decision: "Merge?" });
  const st = await call("GET", `/api/state?from=${DAY}&to=${DAY}`, dev);
  assert.equal(st.body.tasks[0].status, "review");
  assert.equal(st.body.runs[0].status, "landed");
});

test("routine: agent proposes, owner accepts, plans follow it", async () => {
  const { call, mcp, dev, agent, at } = await boot(new MemoryStore());
  const before = await mcp(agent, "get_routine");
  assert.equal(before.active.daily_cap_min, 180);
  const pr = await mcp(agent, "propose_routine", {
    why: "From our chat", daily_cap_min: 120, day_start: "08:30", quiet_start: "17:00", notes: "Best before lunch",
    windows: [{ kind: "focus", days: [1, 2, 3, 4, 5], start: "09:45", end: "12:00" }, { kind: "life", days: [2, 4], start: "16:00", end: "17:00", label: "School pickup" }],
  });
  assert.equal(pr.status, "draft");
  assert.equal((await call("POST", `/api/routine/${pr.routine_id}/accept`, dev)).status, 200);
  const after = await mcp(agent, "get_routine");
  assert.equal(after.active.daily_cap_min, 120);
  assert.equal(after.draft, null);
  const ft = await mcp(agent, "get_free_time", { from: DAY });
  assert.equal(ft.rules.quiet_start, "17:00");
  const res = await mcp(agent, "propose_plan", { based_on: ft.version, blocks: [{ kind: "review", start: at("16:00"), end: at("16:30"), why: "x" }] });
  assert.ok(res.reasons.some((r: string) => r.includes("protected time")));
  const ok = await mcp(agent, "propose_plan", { based_on: ft.version, blocks: [{ kind: "review", start: at("13:00"), end: at("13:30"), why: "after lunch" }] });
  assert.equal(ok.status, "draft");
  assert.ok(ok.warnings.length === 0);
});

test("calendar import mirrors a window", async () => {
  const { call, mcp, dev, agent, at } = await boot(new MemoryStore());
  const range = { source: "ios-calendar", from: at("00:00"), to: at("00:00", addDays(DAY, 1)) };
  let r = await call("PUT", "/api/entries/import", dev, { ...range, items: [
    { external_id: "e1", title: "Gym", start: at("07:00"), end: at("08:00"), category: "life" },
    { external_id: "e2", title: "Board", start: at("10:00"), end: at("11:00") },
  ] });
  assert.deepEqual([r.body.upserted, r.body.removed], [2, 0]);
  const v1 = r.body.version;
  r = await call("PUT", "/api/entries/import", dev, { ...range, items: [{ external_id: "e2", title: "Board", start: at("10:00"), end: at("11:00") }] });
  assert.deepEqual([r.body.upserted, r.body.removed], [0, 1]);
  assert.ok(r.body.version > v1);
  const ft = await mcp(agent, "get_free_time", { from: DAY });
  assert.equal(ft.days[0].busy.length, 1);
});
