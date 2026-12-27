import assert from "node:assert/strict";
import { test } from "node:test";
import { prVerification } from "./prStatus.ts";

test("no linked reports -> no status", () => {
  assert.equal(prVerification([]), null);
});

test("pending until every linked report is verified", () => {
  assert.equal(prVerification(["pr_open"])?.state, "pending");
  assert.equal(prVerification(["pr_open"])?.description, "0/1 report verified; ship a preview build to check it");
  assert.equal(prVerification(["verified", "shipped"])?.description, "1/2 reports verified; waiting on the preview check");
  assert.deepEqual(prVerification(["verified", "verified"]), { state: "success", description: "All 2 reports verified" });
});

test("a reopened report fails the check", () => {
  assert.equal(prVerification(["verified", "reopened"])?.state, "failure");
});
