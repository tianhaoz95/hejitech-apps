import { describe, expect, it } from "vitest";
import {
  createInitialOnFootState,
  createInitialVehicleState,
  resolveCircleAABB,
  sampleRampSurface,
  stepOnFoot,
  stepVehicle,
  type InputState,
} from "../src/sim/physics";
import { STUNT_RAMPS, WORLD_BOUNDS, getBuildingAABBs } from "../src/data/worldConfig";

const IDLE_INPUT: InputState = {
  forward: false,
  backward: false,
  left: false,
  right: false,
  brake: false,
  boost: false,
};

describe("Vehicle & On-Foot Physics", () => {
  it("accelerates forward along -Z when heading is 0", () => {
    const v = createInitialVehicleState();
    const startZ = v.z;
    const input = { ...IDLE_INPUT, forward: true };
    for (let i = 0; i < 30; i++) {
      stepVehicle(v, input, 1 / 60, []);
    }
    expect(v.speed).toBeGreaterThan(10);
    expect(v.z).toBeLessThan(startZ);
  });

  it("reaches higher speed and consumes nitro when boosting", () => {
    const normal = createInitialVehicleState();
    const boosted = createInitialVehicleState();
    for (let i = 0; i < 120; i++) {
      stepVehicle(normal, { ...IDLE_INPUT, forward: true }, 1 / 60, []);
      stepVehicle(boosted, { ...IDLE_INPUT, forward: true, boost: true }, 1 / 60, []);
    }
    expect(boosted.speed).toBeGreaterThan(normal.speed);
    expect(boosted.nitro).toBeLessThan(100);
  });

  it("resolves circle-vs-AABB building collisions cleanly", () => {
    const box = { minX: 10, maxX: 20, minZ: 10, maxZ: 20, height: 15 };
    const res = resolveCircleAABB(9.2, 15, 2.0, [box]);
    expect(res.hit).toBe(true);
    expect(res.x).toBeLessThanOrEqual(8.01);
  });

  it("clamps vehicles inside the drivable island bounds", () => {
    const v = createInitialVehicleState();
    v.x = 500;
    v.z = -500;
    stepVehicle(v, IDLE_INPUT, 1 / 60, []);
    expect(v.x).toBeLessThanOrEqual(WORLD_BOUNDS.drivableMaxX);
    expect(v.z).toBeGreaterThanOrEqual(WORLD_BOUNDS.drivableMinZ);
  });

  it("elevates vehicle on a stunt ramp and awards a stunt jump on landing", () => {
    const ramp = STUNT_RAMPS[0]; // Ocean Drive Launch, yaw = 0 (North / -Z)
    const sample = sampleRampSurface(ramp.x, ramp.z, STUNT_RAMPS);
    expect(sample.ramp?.id).toBe(ramp.id);
    expect(sample.groundY).toBeGreaterThan(0);

    const v = createInitialVehicleState();
    v.x = ramp.x;
    v.z = ramp.z + ramp.length / 2 - 0.5;
    v.yaw = ramp.yaw;
    v.speed = 46;

    let completed = false;
    let peakY = 0;
    for (let i = 0; i < 180; i++) {
      const res = stepVehicle(v, { ...IDLE_INPUT, forward: true }, 1 / 60, []);
      if (v.y > peakY) peakY = v.y;
      if (res.stuntCompleted) {
        completed = true;
        expect(res.stuntCompleted.bonus).toBeGreaterThan(500);
        break;
      }
    }
    expect(peakY).toBeGreaterThan(ramp.height);
    expect(completed).toBe(true);
  });

  it("moves on-foot character without penetrating buildings", () => {
    const p = createInitialOnFootState();
    const startZ = p.z;
    const buildings = getBuildingAABBs();
    for (let i = 0; i < 30; i++) {
      stepOnFoot(p, { ...IDLE_INPUT, forward: true, boost: true }, 1 / 60, buildings);
    }
    expect(p.z).toBeLessThan(startZ);
    expect(p.y).toBe(0);
  });
});
