import { describe, expect, it } from "vitest";
import { addWantedHeat, clearWanted, createInitialCityAI, stepCityAI } from "../src/sim/cityAI";

describe("City AI & Wanted System", () => {
  it("moves traffic cars and pedestrians each tick", () => {
    const ai = createInitialCityAI();
    const initialCarX = ai.traffic[0].x;
    const initialCarZ = ai.traffic[0].z;
    const initialPedZ = ai.pedestrians[0].z;

    for (let i = 0; i < 60; i++) {
      stepCityAI(ai, 999, 999, false, 1 / 60);
    }

    const carMoved = Math.hypot(ai.traffic[0].x - initialCarX, ai.traffic[0].z - initialCarZ);
    expect(carMoved).toBeGreaterThan(2);
    expect(ai.pedestrians[0].z).not.toBe(initialPedZ);
  });

  it("escalates wanted stars on traffic bump and clears cleanly", () => {
    const ai = createInitialCityAI();
    const target = ai.traffic[0];
    const res = stepCityAI(ai, target.x, target.z, true, 1 / 60);
    expect(res.bumpedTraffic).toBe(true);
    expect(ai.wantedLevel).toBeGreaterThanOrEqual(1);

    clearWanted(ai);
    expect(ai.wantedLevel).toBe(0);
    expect(ai.wantedHeat).toBe(0);
  });

  it("caps wanted level at 5 stars and decays over time", () => {
    const ai = createInitialCityAI();
    addWantedHeat(ai, 200);
    expect(ai.wantedLevel).toBe(5);
    const heatBefore = ai.wantedHeat;
    stepCityAI(ai, 999, 999, false, 0.05);
    expect(ai.wantedHeat).toBeLessThan(heatBefore);
  });
});
