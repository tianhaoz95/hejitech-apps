import { describe, expect, it } from "vitest";
import { defaultServiceDay, staticSchedule } from "../src/index.ts";
import { at, SATURDAY, WEEKDAY } from "./helpers.ts";

describe("staticSchedule", () => {
  it("returns sorted weekday trains with Express, Limited, and Local between SF and Mountain View", () => {
    const s = staticSchedule("san_francisco", "mountain_view", "weekday");
    expect(s).not.toBeNull();
    expect(s!.dir).toBe("S");
    expect(s!.day).toBe("weekday");
    expect(s!.trains.length).toBeGreaterThan(30);
    const kinds = new Set(s!.trains.map((t) => t.kind));
    expect(kinds.has("EXP")).toBe(true);
    expect(kinds.has("LTD")).toBe(true);
    expect(kinds.has("LOC")).toBe(true);
    for (let i = 1; i < s!.trains.length; i++) {
      expect(s!.trains[i].dep_min).toBeGreaterThanOrEqual(s!.trains[i - 1].dep_min);
    }
    // Express trains are strictly faster than Local trains on this corridor.
    const expDur = Math.min(...s!.trains.filter((t) => t.kind === "EXP").map((t) => t.duration_min));
    const locDur = Math.min(...s!.trains.filter((t) => t.kind === "LOC").map((t) => t.duration_min));
    expect(expDur).toBeLessThan(locDur);
  });

  it("returns weekend local trains in northbound direction", () => {
    const s = staticSchedule("palo_alto", "san_francisco", "weekend");
    expect(s).not.toBeNull();
    expect(s!.dir).toBe("N");
    expect(s!.day).toBe("weekend");
    expect(s!.trains.length).toBeGreaterThan(20);
    expect(s!.trains.every((t) => t.duration_min > 0)).toBe(true);
  });

  it("returns null for unknown or identical stations", () => {
    expect(staticSchedule("san_francisco", "san_francisco", "weekday")).toBeNull();
    expect(staticSchedule("nonexistent", "san_francisco", "weekday")).toBeNull();
  });

  it("detects defaultServiceDay in Pacific time", () => {
    expect(defaultServiceDay(at(WEEKDAY, "08:00"))).toBe("weekday");
    expect(defaultServiceDay(at(SATURDAY, "10:00"))).toBe("weekend");
  });
});
