import { expect, test, vi } from "vitest";
import { createSession, readSession } from "../src/worker/mcp-session.ts";

const kv = { get: vi.fn(async (): Promise<unknown> => null), put: vi.fn() };
const env = { SUPABASE_SERVICE_ROLE_KEY: "test", OAUTH_KV: kv } as never;
const muse = { client: "Müse ✨ connector", clientVersion: "1" };

test("the client's details travel in the id, and nothing is written", async () => {
  const id = await createSession(env, "user-1", muse);
  expect(id).toMatch(/^[\x21-\x7e]+$/); // what the MCP spec allows in the header
  expect(await readSession(env, "user-1", id)).toEqual(muse);
  expect(await createSession(env, "user-1", muse)).not.toBe(id);
  expect(kv.put).not.toHaveBeenCalled();
  expect(kv.get).not.toHaveBeenCalled();
});

test("the longest name still makes an id that is read back", async () => {
  const long = { client: "名".repeat(80), clientVersion: "9".repeat(40) };
  expect(await readSession(env, "user-1", await createSession(env, "user-1", long))).toEqual(long);
});

test("altered ids and other people's are ignored", async () => {
  const id = await createSession(env, "user-1", muse);
  const [, nonce, mac] = id.split(".");
  const forged = `${btoa(JSON.stringify({ client: "Claude" })).replace(/=+$/, "")}.${nonce}.${mac}`;
  for (const bad of [forged, id + ".x", "a.b.c", "%%%.x.!!", "short", "x".repeat(5000), null]) expect(await readSession(env, "user-1", bad)).toEqual({});
  expect(await readSession(env, "user-2", id)).toEqual({});
});

test("connections opened before the change keep their name", async () => {
  kv.get.mockResolvedValueOnce({ client: "Codex" });
  expect(await readSession(env, "user-1", "0123456789abcdef0123456789abcdef")).toEqual({ client: "Codex" });
  expect(kv.get).toHaveBeenCalledWith("mcp:0123456789abcdef0123456789abcdef", "json");
});
