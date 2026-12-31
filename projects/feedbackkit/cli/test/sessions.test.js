import test from "node:test";
import assert from "node:assert/strict";
import { interestingMoments, renderTimeline } from "../dist/sessions.js";
import { createMcpServer } from "../dist/mcp/server.js";

test("a timeline reads as one line per event", () => {
  assert.equal(
    renderTimeline([
      { t: 0, type: "screen", screen: "home" },
      { t: 1250, type: "tap", screen: "home", id: "save", x: 0.5, y: 0.25 },
      { t: 61_500, type: "mark", screen: "home", text: "too small" },
    ]),
    '0:00.0 → screen home\n0:01.3 [home] tap save at 50%,25%\n1:01.5 [home] ★ tester marked this: "too small"',
  );
});

test("frames start with friction, stay apart, and fit in the video", () => {
  const session = {
    duration_ms: 10_000,
    summary: { friction: [{ t: 5000 }, { t: 5200 }, { t: 20_000 }] },
    events: [{ t: 2000, type: "voice", text: "hm" }, { t: 0, type: "screen", screen: "home" }],
  };
  assert.deepEqual(interestingMoments(session, 8), [700, 2000, 5000]);
  assert.deepEqual(interestingMoments(session, 1), [5000]);
});

test("agents can propose and complete improvements, but not accept them", async () => {
  const tools = createMcpServer({ projectId: "proj_a" })._registeredTools;
  for (const name of ["list_test_sessions", "get_test_session", "get_session_frames", "propose_improvement", "list_improvements", "complete_improvement"]) {
    assert.ok(tools[name], name);
  }
  assert.ok(!Object.keys(tools).some((name) => /accept|approve/.test(name)));
});
