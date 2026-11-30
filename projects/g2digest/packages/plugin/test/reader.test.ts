import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import type { Bundle } from "@g2digest/core";
import { Reader, type AudioOut } from "../src/reader.ts";
import { buildCardMenu } from "../src/plugin.ts";

const bundle: Bundle = JSON.parse(readFileSync(join(dirname(fileURLToPath(import.meta.url)), "../../core/fixtures/2026-10-22/bundle.json"), "utf8"));

function setup(urls: Record<string, string | null> = {}) {
  const calls: string[] = [];
  let exits = 0;
  let editions = 0;
  let ended = () => {};
  const audio: AudioOut = {
    play: async (u) => void calls.push(`play ${u}`),
    pause: () => void calls.push("pause"),
    resume: () => void calls.push("resume"),
    stop: () => void calls.push("stop"),
    onEnded: (cb) => void (ended = cb),
  };
  const shown: string[][] = [];
  const persisted: number[] = [];
  const reader = new Reader({
    audio,
    audioUrl: async (p) => (p in urls ? urls[p] : `https://audio/${p}`),
    onChange: (lines) => void shown.push(lines),
    persist: (_d, i) => void persisted.push(i),
    onBack: () => void exits++,
    onEditions: () => void editions++,
    now: () => 1000,
  });
  reader.load(bundle);
  return { reader, calls, shown, persisted, end: () => ended(), exits: () => exits, editions: () => editions };
}

describe("Reader", () => {
  it("plays the card's own files and returns to skimming when they end", async () => {
    const { reader, calls, shown, end } = setup();
    await reader.gesture("next");
    await reader.gesture("tap");
    expect(calls).toContain("play https://audio/2026-10-22/tldr-glance.mp3");
    expect(shown.at(-1)!.at(-1)).toBe("> GLANCE PLAYING");
    end();
    expect(shown.at(-1)!.at(-1)).toBe(reader.frames[1].footer);
  });
  it("resumes at a position", () => {
    const { reader } = setup();
    reader.load(bundle, 4);
    expect(reader.state.index).toBe(4);
  });
  it("persists swipes", async () => {
    const { reader, persisted } = setup();
    await reader.gesture("next");
    await reader.gesture("next");
    expect(persisted).toEqual([1, 2]);
  });
  it("flashes AUDIO OFFLINE when a file can't be reached", async () => {
    const { reader, shown } = setup({ "2026-10-22/tldr-glance.mp3": null });
    await reader.gesture("next");
    await reader.gesture("tap");
    expect(shown.at(-1)!.at(-1)).toBe("[ AUDIO OFFLINE ]");
    expect(reader.state.audio).toBeNull();
  });
  it("in podcast mode, names the episode instead of playing", async () => {
    const { reader, calls, shown } = setup();
    reader.mode = "podcast";
    for (let i = 0; i < 3; i++) await reader.gesture("next");
    await reader.gesture("long_press");
    expect(calls.filter((c) => c.startsWith("play"))).toEqual([]);
    // Episodes: tldr glance 1, providers glance 2, proteina glance 3, proteina deep dive 4.
    expect(shown.at(-1)!.at(-1)).toBe("[ PODCAST EPISODE 4 ]");
  });
  it("double tap stops audio first, then goes back", async () => {
    const { reader, calls, exits } = setup();
    await reader.gesture("next");
    await reader.gesture("tap");
    await reader.gesture("double_tap");
    expect(calls.at(-1)).toBe("stop");
    expect(exits()).toBe(0);
    await reader.gesture("double_tap");
    expect(exits()).toBe(1);
  });
  it("swiping down on the End opens the past editions; a flash answers when they can't", async () => {
    const { reader, shown, editions } = setup();
    for (let i = 0; i < reader.frames.length; i++) await reader.gesture("next");
    expect(editions()).toBe(1);
    reader.flash("OFFLINE");
    expect(shown.at(-1)!.at(-1)).toBe("[ OFFLINE ]");
  });
  it("commute mode auto-advances to the next audio card and jumpTo moves directly", async () => {
    const { reader, end, calls } = setup();
    reader.autoAdvance = true;
    await reader.gesture("next");
    await reader.gesture("tap");
    const startIdx = reader.state.index;
    end();
    await new Promise((r) => setTimeout(r, 10));
    expect(reader.state.index).toBeGreaterThan(startIdx);
    expect(calls.filter((c) => c.startsWith("play")).length).toBe(2);
    reader.jumpTo(0);
    expect(reader.state.index).toBe(0);
    expect(reader.state.audio).toBeNull();
  });
});

describe("buildCardMenu", () => {
  it("hides Stop audio when idle and shows live commute and bookmark labels", () => {
    const idle = buildCardMenu({ audioActive: false, bookmarked: false, commute: false, hasSections: true, isTour: false });
    expect(idle.some((m) => m.id === 3)).toBe(false);
    expect(idle.find((m) => m.id === 7)?.name).toBe("Bookmark card");
    expect(idle.find((m) => m.id === 9)?.name).toBe("Commute mode: OFF");

    const active = buildCardMenu({ audioActive: true, bookmarked: true, commute: true, hasSections: true, isTour: false });
    expect(active.find((m) => m.id === 3)?.name).toBe("Stop audio");
    expect(active.find((m) => m.id === 7)?.name).toBe("Remove bookmark");
    expect(active.find((m) => m.id === 9)?.name).toBe("Commute mode: ON");
  });

  it("omits bookmark and section jump on tour cards without sections", () => {
    const tourMenu = buildCardMenu({ audioActive: false, bookmarked: false, commute: false, hasSections: false, isTour: true });
    expect(tourMenu.some((m) => m.id === 7)).toBe(false);
    expect(tourMenu.some((m) => m.id === 8)).toBe(false);
    expect(tourMenu.at(-1)?.name).toBe("Exit");
  });
});
