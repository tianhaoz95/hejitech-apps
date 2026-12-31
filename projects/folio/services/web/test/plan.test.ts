import { afterEach, describe, expect, it } from "vitest";
import { FREE, freeArtifactCap, freeLimitsOn, freeLimitsStart, PRO_LIMITS, setFreeLimitsFrom, startDay } from "../src/worker/plan.ts";

const START = "2027-02-01T00:00:00Z";
const before = Date.parse(START) - 1;
const after = Date.parse(START);

describe("when the free plan's limits start", () => {
  afterEach(() => setFreeLimitsFrom(undefined));

  it("keeps the old 25 artifacts until then, and says when it changes", () => {
    setFreeLimitsFrom(START);
    expect(freeLimitsOn(before)).toBe(false);
    expect(freeArtifactCap(before)).toBe(25);
    expect(freeLimitsStart(before)).toBe("2027-02-01T00:00:00.000Z");
    expect(startDay(freeLimitsStart(before)!)).toBe("February 1, 2027");
  });

  it("enforces them from that moment on", () => {
    setFreeLimitsFrom(START);
    expect(freeLimitsOn(after)).toBe(true);
    expect(freeArtifactCap(after)).toBe(10);
    expect(freeLimitsStart(after)).toBeNull();
  });

  it("applies them without a date", () => {
    expect(freeLimitsOn()).toBe(true);
    expect(FREE.monthlySaves).toBe(100);
    expect(PRO_LIMITS.monthlySaves).toBeNull();
  });
});
