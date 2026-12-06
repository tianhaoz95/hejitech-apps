import { createHash } from "node:crypto";
import { describe, expect, it } from "vitest";
import { sha256Hex, widgetKey } from "../src/widgetkey.ts";

describe("widget key", () => {
  it("matches Node's SHA-256 (the Worker's hash of the token)", () => {
    for (const s of ["", "abc", "hwd_dev_local_device", "x".repeat(55), "y".repeat(64), "é漢字 ✓".repeat(20)]) {
      expect(sha256Hex(s)).toBe(createHash("sha256").update(s).digest("hex"));
    }
  });
  it("is empty without a token", () => {
    expect(widgetKey(null)).toBe("");
    expect(widgetKey("")).toBe("");
  });
});
