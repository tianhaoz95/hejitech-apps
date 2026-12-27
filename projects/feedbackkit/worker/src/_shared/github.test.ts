import assert from "node:assert/strict";
import { test } from "node:test";
import { dispatchSettingsFor } from "./github.ts";

const project = { dispatch_labels: ["antigravity", "claude"], dispatch_comment: "@claude please fix", dispatch_copilot: true };

test("no agent keeps every configured trigger", () => {
  assert.deepEqual(dispatchSettingsFor(project), {
    dispatch_labels: ["antigravity", "claude"],
    dispatch_comment: "@claude please fix",
    copilot: true,
  });
  assert.deepEqual(dispatchSettingsFor(project, "all"), dispatchSettingsFor(project));
});

test("a picked label dispatches only that label", () => {
  assert.deepEqual(dispatchSettingsFor(project, "claude"), { dispatch_labels: ["claude"], dispatch_comment: null, copilot: false });
});

test("copilot and the trigger comment can be picked on their own", () => {
  assert.deepEqual(dispatchSettingsFor(project, "copilot"), { dispatch_labels: [], dispatch_comment: null, copilot: true });
  assert.deepEqual(dispatchSettingsFor(project, "comment"), {
    dispatch_labels: [],
    dispatch_comment: "@claude please fix",
    copilot: false,
  });
});

test("an agent that isn't configured is refused", () => {
  assert.equal(dispatchSettingsFor(project, "codex"), null);
  assert.equal(dispatchSettingsFor({ dispatch_labels: [], dispatch_copilot: false }, "copilot"), null);
  assert.equal(dispatchSettingsFor({ dispatch_labels: ["claude"] }, "comment"), null);
});
