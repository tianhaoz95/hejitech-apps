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

  it("shows the last feed, next side, last diaper and the last 24 hours for one child", () => {
    const events = [
      ev("mia", "sleep.start", 600), ev("mia", "sleep.end", 420),
      ev("mia", "feed.breast.start", 300, { side: "left" }), ev("mia", "feed.breast.finish", 280, { side: "left" }),
      ev("mia", "feed.bottle.single", 160, { amount_ml: 90 }),
      ev("mia", "diaper", 70, { kind: "wet" }), ev("mia", "diaper", 200, { kind: "both" }),
      ev("mia", "diaper", 2000, { kind: "dirty" }),
    ];
    const v = widgetView(events, [{ id: "mia", name: "Mia" }], now);
    expect(v.title).toBe("WEE HOURS · Mia");
    expect(v.main.split("\n")[0]).toBe("Fed 2h40m ago");
    expect(v.main).toContain("Right side next");
    expect(v.main).toContain("Diaper 1h10m ago (wet)");
    expect(v.main).toContain("24h: 2 feeds · 2 wet · 1 dirty");
    expect(v.main).toContain("3h sleep");
    expect(v.wide).toContain("24h: 2 feeds · 2 wet · 1 dirty · 3h sleep");
    expect(v.main.split("\n").length).toBeLessThanOrEqual(6);
  });

  it("gives each twin a line", () => {
    const v = widgetView([ev("a", "sleep.start", 30), ev("b", "feed.bottle.single", 90)], [{ id: "a", name: "Mia" }, { id: "b", name: "Leo" }], now, 2);
    expect(v.main).toBe("Mia: Sleeping 30m\nLeo: Fed 1h30m ago");
    expect(v.note).toBe("2 voice notes waiting for a phone");
  });
});
