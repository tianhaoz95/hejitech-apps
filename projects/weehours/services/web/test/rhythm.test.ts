// "Today vs yesterday" (src/logrhythm.ts): the iPhone's RhythmCompare rules.
import { describe, expect, it } from "vitest";
import { derive } from "@weehours/core";
import { entry, type Household, type Writer } from "../src/logmodel.ts";
import { dayRows, delta, frac, rhythm } from "../src/logrhythm.ts";

const HH = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const MIA = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const ME = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";
let n = 0;
const w: Writer = { householdId: HH, userId: ME, newId: () => `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}` };
const h = {
  id: HH, name: "Home", baby_id: MIA, baby_name: "Mia", birth_date: "2026-12-01", bottle_ml: 100,
  categories: ["bottle", "breast", "diaper", "sleep"], babies: [{ id: MIA, name: "Mia", birth_date: "2026-12-01" }], caregivers: [{ id: ME, name: "Sam" }],
} as unknown as Household;
// Local times: the ribbons are by clock time.
const at = (day: number, hr: number, m = 0) => new Date(2026, 11, day, hr, m);
const log = (type: string, fields: Record<string, unknown>, when: Date) => entry(w, h, type, fields as never, MIA, when);

describe("today vs yesterday", () => {
  it("compares today with yesterday up to the same time of day", () => {
    const events = [
      // yesterday: a feed before 10:00 and one after (not counted), a 2h nap from 7, one diaper before 10
      log("feed.bottle.single", { consumed_ml: 80 }, at(24, 6)), log("feed.bottle.single", { consumed_ml: 80 }, at(24, 14)),
      log("sleep.start", {}, at(24, 7)), log("sleep.end", {}, at(24, 9)),
      log("diaper", { kind: "wet" }, at(24, 8)),
      // today: two feeds (one bottle half of 100 ml), a nap still going since 9:00, two diapers
      log("feed.bottle.start", {}, at(25, 5)), log("feed.bottle.finish", { consumed_fraction: 0.5 }, at(25, 5, 20)),
      log("feed.breast.start", { side: "left" }, at(25, 8)), log("feed.breast.finish", {}, at(25, 8, 15)),
      log("diaper", { kind: "wet" }, at(25, 6)), log("diaper", { kind: "dirty" }, at(25, 7)),
      log("sleep.start", {}, at(25, 9)),
    ];
    const r = rhythm(derive(events, MIA), at(25, 10).getTime(), () => 100);
    expect(r.t).toEqual({ sleep: 3_600_000, feeds: 2, ml: 50, diapers: 2 });
    expect(r.y).toEqual({ sleep: 7_200_000, feeds: 1, ml: 80, diapers: 1 });
    expect(r.now).toBeCloseTo(10 / 24);
    expect(r.cutoff).toBeCloseTo(10 / 24);
    const sleepToday = r.today.find((m) => m.kind === "sleep")!;
    expect([sleepToday.from, sleepToday.to].map((x) => +(x * 24).toFixed(2))).toEqual([9, 10]);
    expect(r.today.filter((m) => m.kind === "feed")).toHaveLength(2);
    expect(r.yesterday.filter((m) => m.kind === "feed")).toHaveLength(2);
    expect(r.yesterday.every((m) => m.event)).toBe(true);
    expect(r.cluster).toBeNull();
  });

  it("swiped back a day, compares two whole days without a now line", () => {
    const events = [
      log("feed.bottle.single", { consumed_ml: 80 }, at(23, 6)),
      log("feed.bottle.single", { consumed_ml: 80 }, at(24, 6)), log("feed.bottle.single", { consumed_ml: 90 }, at(24, 22)),
      log("diaper", { kind: "wet" }, at(24, 23)),
      log("feed.bottle.single", { consumed_ml: 70 }, at(25, 1)),
    ];
    const r = rhythm(derive(events, MIA), at(25, 10).getTime(), () => 100, 1);
    expect(r.live).toBe(false);
    expect(new Date(r.day).getDate()).toBe(24);
    expect(new Date(r.prev).getDate()).toBe(23);
    expect(r.t).toEqual({ sleep: 0, feeds: 2, ml: 170, diapers: 1 });
    expect(r.y).toEqual({ sleep: 0, feeds: 1, ml: 80, diapers: 0 });
    expect([r.now, r.cutoff]).toEqual([1, 1]);
  });

  it("lays out the Days view: one row per day, newest first, a night's sleep split at midnight", () => {
    const events = [
      log("sleep.start", {}, at(23, 22)), log("sleep.end", {}, at(24, 5)),
      log("feed.bottle.single", { consumed_ml: 80 }, at(24, 6)),
      log("diaper", { kind: "dirty" }, at(25, 7)),
    ];
    const rows = dayRows(derive(events, MIA), at(25, 10).getTime(), 3);
    expect(rows.map((r) => new Date(r.day).getDate())).toEqual([25, 24, 23]);
    expect(rows[0].marks.map((m) => m.kind)).toEqual(["diaper"]);
    const kinds = (i: number) => rows[i].marks.map((m) => m.kind).sort();
    expect(kinds(1)).toEqual(["feed", "sleep"]);
    const [late] = rows[2].marks, [early] = rows[1].marks.filter((m) => m.kind === "sleep");
    expect([late.from * 24, late.to]).toEqual([22, 1]);
    expect([early.from, +(early.to * 24).toFixed(2)]).toEqual([0, 5]);
  });

  it("marks cluster feeding: four feeds starting within three hours", () => {
    const events = [17, 18, 18.5, 19.5].map((x) => log("feed.bottle.single", { consumed_ml: 60 }, at(25, Math.floor(x), (x % 1) * 60)));
    const r = rhythm(derive(events, MIA), at(25, 21).getTime(), () => 100);
    expect(r.cluster?.map((x) => new Date(x).getHours())).toEqual([17, 19]);
    expect(r.today[0].kind).toBe("cluster");
  });

  it("puts a time on the ribbon by clock time and writes changes like the app", () => {
    expect(frac(at(25, 18).getTime(), at(25, 0).getTime())).toBeCloseTo(0.75);
    expect(frac(at(24, 23).getTime(), at(25, 0).getTime())).toBe(0);
    expect(delta(0)).toBe("same");
    expect(delta(2)).toBe("+2");
    expect(delta(-1)).toBe("−1");
    expect(delta(30_000, String, 60_000)).toBe("same");
  });
});
