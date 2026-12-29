import { describe, expect, it } from "vitest";
import type { LogEvent } from "../src/core.ts";
import { widgetView } from "../src/widget.ts";

const now = Date.parse("2026-12-05T12:00:00Z");
let n = 0;
const ev = (baby: string, type: string, minutesAgo: number, fields: LogEvent["fields"] = {}): LogEvent => {
  const at = new Date(now - minutesAgo * 60_000).toISOString();
  return { id: `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}`, household_id: "h", baby_id: baby, type, fields, occurred_at: at, logged_at: at, logged_by: "u1", provenance: { surface: "phone", input: "tap" } } as LogEvent;
};

describe("dashboard widget", () => {
  it("asks for a baby when there is none", () => {
    expect(widgetView([], [], now).main).toContain("Add your baby");
  });

  it("shows feed amount, wake window, next side, diaper and 24h totals for one child", () => {
    const events = [
      ev("mia", "sleep.start", 600), ev("mia", "sleep.end", 95),
      ev("mia", "feed.breast.start", 300, { side: "left" }), ev("mia", "feed.breast.finish", 280, { side: "left" }),
      ev("mia", "feed.bottle.single", 160, { consumed_ml: 90 }),
      ev("mia", "diaper", 70, { kind: "wet" }), ev("mia", "diaper", 200, { kind: "both" }),
      ev("mia", "diaper", 2000, { kind: "dirty" }),
    ];
    const v = widgetView(events, [{ id: "mia", name: "Mia" }], now);
    expect(v.title).toBe("WEE HOURS · Mia");
    expect(v.main.split("\n")[0]).toBe("Fed 2h40m ago (90 ml)");
    expect(v.main).toContain("Awake 1h35m · Right side next");
    expect(v.main).toContain("Diaper 1h10m ago (wet)");
    expect(v.main).toContain("24h: 2 feeds · 2 wet · 1 dirty");
    expect(v.main).toContain("8.4h sleep");
    expect(v.wide).toContain("Fed 2h40m ago (90 ml) · Awake 1h35m · Right side next");
    expect(v.wide).toContain("24h: 2 feeds · 2 wet · 1 dirty · 8.4h sleep");
    expect(v.main.split("\n").length).toBeLessThanOrEqual(6);
  });

  it("keeps last feed visible while sleeping and shows active nursing side", () => {
    const sleeping = widgetView(
      [ev("mia", "feed.bottle.single", 160, { consumed_fraction: 0.5 }), ev("mia", "sleep.start", 35)],
      [{ id: "mia", name: "Mia", bottle_ml: 120 }],
      now,
    );
    expect(sleeping.main.split("\n")[0]).toBe("Sleeping 35m · Fed 2h40m ago");
    expect(sleeping.wide).toContain("Sleeping 35m · Fed 2h40m ago (60 ml)");
    expect(sleeping.main).not.toContain("Awake");

    const nursing = widgetView(
      [ev("mia", "feed.breast.start", 12, { side: "left" })],
      [{ id: "mia", name: "Mia" }],
      now,
    );
    expect(nursing.main.split("\n")[0]).toBe("Nursing 12m (left)");
    expect(nursing.main).not.toContain("side next");
  });

  it("shows ongoing timed activities and quiet still-going nudges", () => {
    const active = widgetView(
      [ev("mia", "feed.bottle.single", 60, { consumed_ml: 100 }), ev("mia", "tummy_time", 8, { ongoing: true })],
      [{ id: "mia", name: "Mia" }],
      now,
    );
    expect(active.main).toContain("Tummy time 8m");
    expect(active.main).not.toContain("still going?");

    const longRunning = widgetView(
      [ev("mia", "feed.bottle.single", 60, { consumed_ml: 100 }), ev("mia", "tummy_time", 35, { ongoing: true })],
      [{ id: "mia", name: "Mia" }],
      now,
    );
    expect(longRunning.main).toContain("Tummy time still going? 35m");
    expect(longRunning.main.split("\n").length).toBeLessThanOrEqual(6);
  });

  it("surfaces due/overdue reminders and suppresses them when someone else is on duty", () => {
    const events = [
      ev("mia", "feed.bottle.single", 210, { consumed_ml: 120 }),
      ev("mia", "diaper", 40, { kind: "wet" }),
    ];
    const overdue = widgetView(events, [{ id: "mia", name: "Mia" }], now, 0, {
      reminders: { feed_every_minutes: 180, overdue_margin_minutes: 20 },
      me: "u1",
    });
    expect(overdue.main).toContain("Feed overdue (30m)");
    expect(overdue.wide).toContain("Diaper 40m ago (wet) · Feed overdue (30m)");

    const partnerId = "11111111-1111-4111-8111-111111111111";
    const suppressed = widgetView(
      [...events, ev("mia", "duty", 90, { caregiver: partnerId })],
      [{ id: "mia", name: "Mia" }],
      now,
      0,
      {
        reminders: { feed_every_minutes: 180, overdue_margin_minutes: 20 },
        me: "u1",
        caregivers: { [partnerId]: "Alex" },
      },
    );
    expect(suppressed.main).not.toContain("Feed overdue");
    expect(suppressed.note).toBe("Alex on duty 1h30m");
  });

  it("never prints raw caregiver UUIDs on duty", () => {
    const unknownId = "22222222-2222-4222-8222-222222222222";
    const v = widgetView([ev("mia", "duty", 45, { caregiver: unknownId })], [{ id: "mia", name: "Mia" }], now);
    expect(v.note).toBe("Someone on duty 45m");
  });

  it("supports expecting households before birth", () => {
    const events = [
      ev("baby", "movement", 25),
      ev("baby", "movement", 180),
      ev("baby", "kick_count", 240, { count: 10, minutes: 34 }),
    ];
    const v = widgetView(events, [{ id: "baby", name: "Baby", expected: true }], now);
    expect(v.title).toBe("WEE HOURS · Baby");
    expect(v.main).toContain("Moved 25m ago");
    expect(v.main).toContain("Last count: 10 in 34m");
    expect(v.main).toContain("24h: 2 movements · 1 kick count");
    expect(v.wide).toContain("Moved 25m ago · Last count: 10 in 34m");
  });

  it("gives twins two compact lines each on the card", () => {
    const events = [
      ev("a", "sleep.start", 30),
      ev("a", "feed.breast.start", 180, { side: "left" }),
      ev("a", "feed.breast.finish", 160, { side: "left" }),
      ev("a", "diaper", 50, { kind: "wet" }),
      ev("b", "feed.bottle.single", 90, { consumed_ml: 110 }),
      ev("b", "diaper", 40, { kind: "dirty" }),
    ];
    const v = widgetView(events, [{ id: "a", name: "Mia" }, { id: "b", name: "Leo" }], now, 2);
    expect(v.main).toBe("Mia: Sleeping 30m · Fed 3h ago\n  Right next · Diaper 50m (wet)\n\nLeo: Fed 1h30m ago (110 ml)\n  Diaper 40m (dirty)");
    expect(v.note).toBe("2 voice notes waiting for a phone");
  });
});
