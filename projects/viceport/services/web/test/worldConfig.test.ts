import { describe, expect, it } from "vitest";
import { OWNER, PROJECTS, SKILLS, TIMELINE } from "../src/data/portfolio";
import {
  COLLECTIBLES,
  LANDMARKS,
  PLAYER_START,
  WORLD_BOUNDS,
  getBuildingAABBs,
  getDistrictAt,
} from "../src/data/worldConfig";
import { resolveCircleAABB } from "../src/sim/physics";

describe("World Config & Portfolio Integrity", () => {
  const buildings = getBuildingAABBs();

  it("has valid owner and portfolio content", () => {
    expect(OWNER.name).toBe("Tianhao Zhou");
    expect(PROJECTS.length).toBeGreaterThanOrEqual(6);
    expect(SKILLS.length).toBeGreaterThanOrEqual(4);
    expect(TIMELINE.length).toBeGreaterThanOrEqual(3);
  });

  it("links every project landmark to an existing portfolio project", () => {
    const ids = new Set(PROJECTS.map((p) => p.id));
    for (const lm of LANDMARKS) {
      if (lm.kind === "project") {
        expect(lm.projectId).toBeDefined();
        expect(ids.has(lm.projectId!)).toBe(true);
      }
    }
  });

  it("keeps player start and every fast-travel spawn point outside all buildings", () => {
    expect(resolveCircleAABB(PLAYER_START.x, PLAYER_START.z, 2.0, buildings).hit).toBe(false);
    for (const lm of LANDMARKS) {
      const check = resolveCircleAABB(lm.spawnX, lm.spawnZ, 2.0, buildings);
      expect(check.hit, `Landmark spawn ${lm.id} overlaps a building`).toBe(false);
    }
  });

  it("places every collectible inside drivable island bounds and outside buildings", () => {
    for (const c of COLLECTIBLES) {
      expect(c.x).toBeGreaterThanOrEqual(WORLD_BOUNDS.drivableMinX);
      expect(c.x).toBeLessThanOrEqual(WORLD_BOUNDS.drivableMaxX);
      expect(c.z).toBeGreaterThanOrEqual(WORLD_BOUNDS.drivableMinZ);
      expect(c.z).toBeLessThanOrEqual(WORLD_BOUNDS.drivableMaxZ);
      expect(resolveCircleAABB(c.x, c.z, 1.0, buildings).hit).toBe(false);
    }
  });

  it("maps coordinates to the expected Viceport districts", () => {
    expect(getDistrictAt(100, 0)).toBe("Ocean Drive Beachfront");
    expect(getDistrictAt(40, -40)).toBe("Neon Strip");
    expect(getDistrictAt(-40, -40)).toBe("Skyline Boulevard");
    expect(getDistrictAt(40, 40)).toBe("Art Deco District");
    expect(getDistrictAt(-40, 40)).toBe("Bayfront Plaza");
  });
});
