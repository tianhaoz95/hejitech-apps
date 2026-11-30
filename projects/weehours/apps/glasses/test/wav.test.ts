import { describe, expect, it } from "vitest";
import { concat, durationMs, wav } from "../src/wav.ts";

describe("wav", () => {
  it("wraps 16 kHz PCM16 with a valid header", () => {
    const pcm = concat([new Uint8Array(3200), new Uint8Array(3200)]);
    const w = wav(pcm);
    const v = new DataView(w.buffer);
    expect(String.fromCharCode(...w.slice(0, 4))).toBe("RIFF");
    expect(String.fromCharCode(...w.slice(8, 12))).toBe("WAVE");
    expect(v.getUint32(24, true)).toBe(16000);
    expect(v.getUint32(40, true)).toBe(6400);
    expect(w.length).toBe(44 + 6400);
    expect(durationMs(pcm)).toBe(200);
  });

  it("truncates odd-byte PCM input to an even 16-bit frame boundary", () => {
    const odd = new Uint8Array([1, 2, 3, 4, 5]);
    const w = wav(odd);
    const v = new DataView(w.buffer);
    expect(w.length).toBe(44 + 4);
    expect(v.getUint32(4, true)).toBe(36 + 4);
    expect(v.getUint32(40, true)).toBe(4);
    expect([...w.slice(44)]).toEqual([1, 2, 3, 4]);
    expect(durationMs(odd)).toBe((4 / 2 / 16000) * 1000);
  });
});
