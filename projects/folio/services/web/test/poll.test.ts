import { expect, test } from "vitest";
import { pollDelay, POLL_MS } from "../src/poll.ts";

const min = 60_000;

test("an open page checks less often the longer nothing happens", () => {
  expect(pollDelay(0)).toBe(POLL_MS.active);
  expect(pollDelay(2 * min - 1)).toBe(POLL_MS.active);
  expect(pollDelay(2 * min)).toBe(POLL_MS.quiet);
  expect(pollDelay(10 * min)).toBe(POLL_MS.idle);
  expect(pollDelay(24 * 60 * min)).toBe(POLL_MS.idle);
});

test("a tab left open for a working day stays under 600 checks", () => {
  let t = 0;
  let checks = 0;
  for (; t < 8 * 60 * min; checks++) t += pollDelay(t);
  expect(checks).toBeLessThan(600); // it was 5,760 at a fixed 5 seconds
});
