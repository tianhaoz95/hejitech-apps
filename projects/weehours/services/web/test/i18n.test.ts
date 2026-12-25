// Every string the web app shows through t("…") has a Spanish and a Chinese entry, with the same
// {placeholders}; and the translated status line and durations read right.
import { readFileSync, readdirSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { registry, type Status } from "@weehours/core";
import { DICT } from "../src/logi18n-dict.ts";
import { dur, statusText, t, useLang } from "../src/logi18n.ts";

const src = new URL("../src/", import.meta.url);
const files = readdirSync(src).filter((f) => /^log.*\.ts$/.test(f) && f !== "logi18n-dict.ts" && f !== "logi18n.ts");
const used = new Set<string>();
for (const f of files) for (const m of readFileSync(new URL(f, src), "utf8").matchAll(/\bt\("((?:[^"\\]|\\.)*)"/g)) used.add(m[1]);
// shown through t(variable): spec labels and the values the app translates as they come
for (const c of registry.categories) used.add(c.label);
const dynamic = ["wet", "dirty", "both", "dry", "left", "right", "both sides", "web", "voice", "watch", "glasses", "agent", "monthly", "yearly",
  "taste", "some", "most", "all", "none", "rash", "hives", "vomiting", "diarrhea", "gas", "spit up", "yellow", "brown", "green", "black", "red", "white",
  "formula", "breast milk", "wet and dirty", "fridge", "freezer", "fed straight away", "Care", "Health", "Activities", "More",
  "Now", "5 minutes ago", "15 minutes ago", "30 minutes ago", "1 hour ago", "2 hours ago", "All of it", "Half", "Day", "3 days", "Week", "Month"];
for (const d of dynamic) used.add(d);
const placeholders = (s: string) => [...s.matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort().join(",");

describe("translations", () => {
  for (const lang of ["es", "zh"] as const) {
    it(`${lang} has every string the app shows`, () => {
      expect([...used].filter((k) => !(k in DICT[lang]))).toEqual([]);
    });
    it(`${lang} keeps the placeholders`, () => {
      expect(Object.entries(DICT[lang]).filter(([en, x]) => placeholders(en) !== placeholders(x)).map(([en]) => en)).toEqual([]);
    });
  }

  it("falls back to English and fills placeholders", () => {
    useLang("es");
    expect(t("Hand to {name}", { name: "Sam" })).toBe("Pasar a Sam");
    expect(t("Not in the dictionary")).toBe("Not in the dictionary");
    useLang("en");
    expect(t("Hand to {name}", { name: "Sam" })).toBe("Hand to Sam");
  });

  it("writes durations and the status line in each language", () => {
    const now = Date.parse("2026-12-24T12:00:00Z");
    const s = { last_feed_at: now - 160 * 60_000, next_side: "left", last_diaper_at: now - 30_000, pending_captures: 0, to_review: 1 } as unknown as Status;
    useLang("en");
    expect(statusText(s, now)).toBe("Fed 2h40m ago · left next · diaper just now · 1 to review");
    useLang("es");
    expect(statusText(s, now)).toBe("Comió hace 2h40m · sigue el izquierdo · pañal ahora mismo · 1 por revisar");
    useLang("zh");
    expect(dur(160 * 60_000)).toBe("2小时40分");
    expect(statusText(s, now)).toBe("2小时40分前喂过 · 下次左侧 · 刚刚换尿布 · 1 条待确认");
    useLang("en");
  });
});
