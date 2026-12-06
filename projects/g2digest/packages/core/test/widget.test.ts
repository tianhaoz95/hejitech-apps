import { describe, expect, it } from "vitest";
import { widgetView, type Bundle, type CardInput } from "../src/index.ts";

const card = (slug: string, kind: CardInput["kind"], title: string, extra: Partial<CardInput> = {}): CardInput => ({ slug, kind, title, body: `${title} body`, ...extra }) as CardInput;
const bundle = (cards: CardInput[]): Bundle => ({ date: "2026-12-05", guide_version: "x", brief_version: 1, edition: { title: "Morning brief", sections: [] }, cards } as unknown as Bundle);
const now = Date.parse("2026-12-05T16:00:00Z");

describe("dashboard widget", () => {
  it("waits for the first edition", () => {
    expect(widgetView(null, now).main).toContain("No edition yet");
  });

  it("shows the edition, its size and headlines with alerts first", () => {
    const cards = [
      card("cover", "cover", "Morning brief"),
      card("tldr", "tldr", "TL;DR", { body: "Rain from 4 pm.\nMarkets flat." }),
      ...["One", "Two", "Three", "Four", "Five", "Six", "Seven"].map((t, i) => card(`s${i}`, "section", t)),
      card("storm", "section", "Storm warning", { alert: true }),
      card("end", "end", "That's all"),
    ];
    const v = widgetView({ date: "2026-12-05", title: "Morning brief", published_at: "2026-12-05T14:00:00Z", bundle: bundle(cards) }, now);
    expect(v.title).toBe("G2 DIGEST · Sat Dec 5");
    expect(v.main).toBe("Morning brief\n8 cards · 1 alert · 2h ago\n\n! Storm warning\n- One\n- Two");
    expect(v.wide.split("\n")).toHaveLength(8);
    expect(v.note).toBe("Rain from 4 pm. Markets flat.");
  });
});
