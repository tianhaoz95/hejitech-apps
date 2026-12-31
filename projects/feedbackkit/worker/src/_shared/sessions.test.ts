import assert from "node:assert/strict";
import { test } from "node:test";
import { normalizeCode, sanitizeEvents, sha256Hex, summarize } from "./sessions.ts";

test("events keep only known fields, and text only on marks and voice", () => {
  const events = sanitizeEvents([
    { t: 20.4, type: "tap", x: 0.12345, y: 2, id: "save", label: "Mia", text: "Mia's bottle", screen: "home" },
    { t: 5, type: "mark", text: " too small " },
    { t: 1, type: "unknown" },
    { type: "tap" },
    "nope",
  ]);
  assert.deepEqual(events, [
    { t: 5, type: "mark", text: "too small" },
    { t: 20, type: "tap", x: 0.123, y: 1, screen: "home", id: "save" },
  ]);
  assert.deepEqual(sanitizeEvents({}), []);
});

test("three quick taps on one spot are friction; two, or spread-out ones, aren't", () => {
  const tap = (t: number, x = 0.5) => ({ t, type: "tap", x, y: 0.5, screen: "home", id: "save" });
  assert.deepEqual(summarize([tap(0), tap(300), tap(600)], 1000).friction, [
    { kind: "repeated_taps", t: 0, screen: "home", detail: "3 quick taps on save" },
  ]);
  assert.equal(summarize([tap(0), tap(300)], 1000).friction.length, 0);
  assert.equal(summarize([tap(0, 0.1), tap(300, 0.5), tap(600, 0.9)], 1000).friction.length, 0);
  assert.equal(summarize([tap(0), tap(2000), tap(4000)], 5000).friction.length, 0);
});

test("time per screen, and a screen left again at once", () => {
  const screen = (t: number, name: string) => ({ t, type: "screen", screen: name });
  const summary = summarize([screen(0, "home"), screen(10_000, "settings"), screen(11_500, "home")], 20_000);
  assert.deepEqual(summary.screens, [
    { screen: "home", visits: 2, ms: 18_500, taps: 0 },
    { screen: "settings", visits: 1, ms: 1500, taps: 0 },
  ]);
  assert.equal(summary.friction[0].kind, "quick_return");
  assert.equal(summary.friction[0].t, 10_000);
});

test("codes are forgiving about case and dashes", async () => {
  assert.equal(normalizeCode("abcd-efgh 2345"), "ABCDEFGH2345");
  assert.equal(normalizeCode("abcd"), null);
  assert.equal(await sha256Hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
});
