import { describe, expect, it } from "vitest";
import { sha256Hex, widgetKey } from "../src/widgetkey.ts";

// Known SHA-256 values (shasum -a 256): the Worker looks the token up by this hash.
const CASES: [string, string][] = [
  ["", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"],
  ["abc", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"],
  ["wh_dev_local_token", "c22baf50f78f7b9e90bdcef1a7d47b15a80cd48c06c385cd5d3d8c81ec85afc0"],
  ["yyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyy", "ffbf30ab94107b2c14d75cfb455ec94f200400ddc5ce304e0c21894090db055f"],
  ["é漢字 ✓", "40e2ecb2928bec9d3efbd18a24271e90281cf57ad1aededa81f1165b28bb818e"],
];

describe("widget key", () => {
  it("is the SHA-256 the Worker stores for the token", () => {
    for (const [input, hex] of CASES) expect(sha256Hex(input)).toBe(hex);
  });
  it("is empty without a token", () => {
    expect(widgetKey(null)).toBe("");
    expect(widgetKey("")).toBe("");
  });
});
