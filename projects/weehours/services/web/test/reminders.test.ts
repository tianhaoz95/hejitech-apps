// The web app's reminders (src/logreminders.ts): the phone's ReminderPlanner rules.
import { describe, expect, it } from "vitest";
import { children, duty, entry, type Household, type Writer } from "../src/logmodel.ts";
import { planReminders, suggestedFeedInterval } from "../src/logreminders.ts";

const HH = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const MIA = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const LEO = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
const ME = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";
const ALEX = "ffffffff-ffff-4fff-8fff-ffffffffffff";

let n = 0;
const w: Writer = { householdId: HH, userId: ME, newId: () => `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}` };
const base = {
  id: HH, name: "Home", baby_id: MIA, baby_name: "Mia", birth_date: "2026-12-01", bottle_ml: 90,
  categories: ["bottle", "breast", "diaper", "sleep", "tummy_time"],
  babies: [{ id: MIA, name: "Mia", birth_date: "2026-12-01" }],
  caregivers: [{ id: ME, name: "Sam" }, { id: ALEX, name: "Alex" }],
};
const house = (extra: Record<string, unknown> = {}) => ({ ...base, ...extra }) as unknown as Household;
// Local times, as the night window and quiet hours are local.
const at = (h: number, m = 0) => new Date(2026, 11, 24, h, m);
const plan = (events: ReturnType<typeof entry>[], h: Household, now: Date) => planReminders(events, h, children(h), ME, now.getTime());

describe("web reminders", () => {
  it("plans a feed reminder from the last feed and an overdue one after the margin", () => {
    const h = house({ reminders: { feed_every_minutes: 180, overdue_margin_minutes: 20 } });
    const r = plan([entry(w, h, "feed.breast.start", { side: "left" }, MIA, at(9)), entry(w, h, "feed.breast.finish", {}, MIA, at(9, 20))], h, at(10));
    expect(r.map((x) => [x.title, new Date(x.fireAt).getHours(), new Date(x.fireAt).getMinutes()])).toEqual([["Feed due", 12, 0], ["Feed due (overdue)", 12, 20]]);
    expect(r[0].body).toBe("Right next");
    // Opened long after: only the overdue one, now, keyed by the due time so it shows once.
    const late = plan([entry(w, h, "feed.breast.start", { side: "left" }, MIA, at(1)), entry(w, h, "feed.breast.finish", {}, MIA, at(1, 20))], h, at(10));
    expect(late.map((x) => [x.title, x.fireAt])).toEqual([["Feed due (overdue)", at(10).getTime()]]);
    expect(late[0].key).toBe(plan([entry(w, h, "feed.breast.start", { side: "left" }, MIA, at(1)), entry(w, h, "feed.breast.finish", {}, MIA, at(1, 20))], h, at(11))[0].key);
  });

  it("keeps the same key while the due time stays, so a reminder shows once", () => {
    const h = house({ reminders: { diaper_every_minutes: 120 } });
    const events = [entry(w, h, "diaper", { kind: "wet" }, MIA, at(8))];
    expect(plan(events, h, at(9))[0].key).toBe(plan(events, h, at(10, 5))[0].key);
    expect(plan(events, h, at(10, 5))[0].fireAt).toBe(at(10, 5).getTime());
    expect(plan(events, h, at(10, 5))[0].body).toBe("Last diaper 2h5m ago");
  });

  it("nudges once when a daytime nap runs past its norm, but not a night's sleep", () => {
    const h = house();
    const nap = plan([entry(w, h, "sleep.start", {}, MIA, at(11))], h, at(13));
    expect(nap.map((x) => [x.title, new Date(x.fireAt).getHours()])).toEqual([["Still napping?", 14]]);
    expect(plan([entry(w, h, "sleep.start", {}, MIA, at(22))], h, at(23))).toEqual([]);
  });

  it("nudges for an open bottle and a timed activity", () => {
    const h = house();
    const r = plan([entry(w, h, "feed.bottle.start", {}, MIA, at(10)), entry(w, h, "tummy_time", { ongoing: true }, MIA, at(10))], h, at(10, 5));
    expect(r.map((x) => x.title).sort()).toEqual(["Still feeding?", "Tummy time still going?"]);
  });

  it("stays quiet while someone else is on duty, and inside my quiet hours unless someone is", () => {
    const h = house({ reminders: { diaper_every_minutes: 120 } });
    const d = entry(w, h, "diaper", { kind: "wet" }, MIA, at(8));
    expect(plan([d, { ...duty(w, h, ALEX), occurred_at: at(7).toISOString() }], h, at(9))).toEqual([]);
    const quiet = house({ reminders: { diaper_every_minutes: 120 }, caregivers: [{ id: ME, name: "Sam", quiet_start: 9 * 60, quiet_end: 11 * 60 }] });
    expect(plan([d], quiet, at(9))).toEqual([]);
    expect(plan([d, { ...duty(w, quiet, ME), occurred_at: at(7).toISOString() }], quiet, at(9))).toHaveLength(2);
  });

  it("names the child when there are several, and skips children not born yet", () => {
    const h = house({ reminders: { diaper_every_minutes: 120 }, babies: [
      { id: MIA, name: "Mia", birth_date: "2026-12-01" }, { id: LEO, name: "Leo", birth_date: "2026-12-01" }] });
    const r = plan([entry(w, h, "diaper", { kind: "wet" }, MIA, at(8)), entry(w, h, "diaper", { kind: "dirty" }, LEO, at(8, 30))], h, at(9));
    expect(r.map((x) => x.title)).toEqual(["Mia · Diaper check due", "Mia · Diaper check due (overdue)", "Leo · Diaper check due", "Leo · Diaper check due (overdue)"]);
  });

  it("suggests the median gap between feeds, rounded to 15 minutes", () => {
    const starts = [at(0), at(2, 50), at(6), at(9), at(12)].map((d) => d.getTime());
    expect(suggestedFeedInterval(starts, at(13).getTime())).toBe(180);
    expect(suggestedFeedInterval(starts.slice(0, 3), at(13).getTime())).toBeNull();
  });
});
