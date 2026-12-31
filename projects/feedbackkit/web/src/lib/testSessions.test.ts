import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { clock, describeEvent, eventIndexAt, sortImprovements, type Improvement } from "./testSessions.ts";

describe("tester sessions", () => {
  it("formats times and events", () => {
    assert.equal(clock(65_900), "1:05");
    assert.equal(describeEvent({ t: 0, type: "tap", id: "finish-bottle" }), "Tapped finish-bottle");
    assert.equal(describeEvent({ t: 0, type: "tap" }), "Tapped the screen");
    assert.equal(describeEvent({ t: 0, type: "mark", text: "too small" }), "Marked: too small");
  });

  it("follows a video", () => {
    const events = [0, 1000, 2000].map((t) => ({ t, type: "tap" }));
    assert.equal(eventIndexAt(events, 1500), 1);
    assert.equal(eventIndexAt(events, 9000), 2);
    assert.equal(eventIndexAt([{ t: 500, type: "tap" }], 100), -1);
  });

  it("puts undecided, high-impact ideas first", () => {
    const item = (id: string, status: string, impact: string) => ({ id, status, impact, created_at: "2026-01-01" }) as Improvement;
    const sorted = sortImprovements([item("a", "done", "high"), item("b", "proposed", "low"), item("c", "proposed", "high")]);
    assert.deepEqual(sorted.map((i) => i.id), ["c", "b", "a"]);
  });
});
