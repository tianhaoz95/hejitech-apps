import { describe, expect, it } from "vitest";
import { clip, commuteBoard, message, widgetView } from "../src/index.ts";
import { at, commuter, snapshot, WEEKDAY } from "./helpers.ts";

describe("dashboard widget", () => {
  it("asks for a commute when there is none", () => {
    expect(widgetView(null, at(WEEKDAY, "07:40")).lead).toContain("Save your commute");
  });

  it("leads with when to leave for the next train and lists the ones after", () => {
    const now = at(WEEKDAY, "07:40");
    const b = commuteBoard(commuter(), now, snapshot(now))!;
    const v = widgetView(b, now);
    expect(v.title).toMatch(/^MTN VIEW > SF {3}7:40 /);
    expect(v.lead.split("\n")).toHaveLength(2);
    expect(v.lead).toMatch(/^(Leave in \d+ min|LEAVE NOW|RUN: train in .+)\n\d+:\d\d #\d+ (LOC|LTD|EXP|SCC) > \d+:\d\d/);
    expect(v.next.split("\n").length).toBeLessThanOrEqual(2);
    expect(v.more.split("\n").length).toBeLessThanOrEqual(4);
    expect(v.more.startsWith(v.next.split("\n")[0]!)).toBe(true);
    for (const text of Object.values(v)) expect(new TextEncoder().encode(text).length).toBeLessThanOrEqual(512);
  });

  it("keeps every field under the Even app's 512-byte limit", () => {
    expect(new TextEncoder().encode(clip("é".repeat(400))).length).toBeLessThanOrEqual(512);
    expect(message("A", "B").next).toBe("");
  });
});
