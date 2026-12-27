import assert from "node:assert/strict";
import { test } from "node:test";
import { signScreenshotToken, verifyScreenshotToken } from "./screenshotToken.ts";

test("signScreenshotToken generates deterministic 32-character hex token", async () => {
  const secret = "test-secret-key-12345";
  const id = "981d57dd-ef62-4ace-96f9-7ba84a4d2a16";
  const token1 = await signScreenshotToken(id, secret);
  const token2 = await signScreenshotToken(id, secret);

  assert.equal(token1.length, 32);
  assert.equal(token1, token2);
});

test("verifyScreenshotToken validates valid token and rejects invalid token or secret", async () => {
  const secret = "super-secret-service-role-key";
  const id = "981d57dd-ef62-4ace-96f9-7ba84a4d2a16";
  const token = await signScreenshotToken(id, secret);

  assert.ok(await verifyScreenshotToken(id, token, secret));
  assert.ok(!(await verifyScreenshotToken("other-id", token, secret)));
  assert.ok(!(await verifyScreenshotToken(id, token, "wrong-secret")));

  const tampered = token.slice(0, -1) + (token.endsWith("a") ? "b" : "a");
  assert.ok(!(await verifyScreenshotToken(id, tampered, secret)));
  assert.ok(!(await verifyScreenshotToken("", token, secret)));
  assert.ok(!(await verifyScreenshotToken(id, "", secret)));
  assert.ok(!(await verifyScreenshotToken(id, token, "")));
});
