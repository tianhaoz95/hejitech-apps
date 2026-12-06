import { describe, expect, it } from "vitest";
import { dayState, demoPlan, widgetView, type Checkin } from "../src/index.ts";

const plan = demoPlan("2026-11-30");
// The first date in the demo week with a workout.
const date = ["2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04"].find((d) => dayState(plan, d, []).workouts.some((w) => w.exercises.length))!;

describe("dashboard widget", () => {
  it("says so when there's no plan", () => {
    expect(widgetView(dayState(null, date, [])).main).toBe("No plan for today");
  });

  it("shows progress, the next exercise and the next meal", () => {
    const fresh = dayState(plan, date, []);
    const w = fresh.workouts.find((x) => x.exercises.length)!;
    const first = w.exercises[0]!;
    const checkins: Checkin[] = [{ date, ref: `${first.ref}/1`, kind: "set", status: "done", plan_version: 1 } as Checkin];
    const v = widgetView(dayState(plan, date, checkins));
    expect(v.title).toBe(`FITLOOP · ${fresh.day!.title}`);
    expect(v.main.split("\n")[0]).toMatch(/^1\/\d+ sets/);
    expect(v.main).toContain(first.exercise.sets > 1 ? `Next: ${first.exercise.name} (set 2 of ${first.exercise.sets})` : `Next: ${w.exercises[1]!.exercise.name}\n`);
    expect(v.wide).toContain(`[>] ${w.workout.title}`);
    expect(v.wide.split("\n").length).toBeLessThanOrEqual(7);
    for (const text of Object.values(v)) expect(new TextEncoder().encode(text).length).toBeLessThanOrEqual(512);
  });
});
