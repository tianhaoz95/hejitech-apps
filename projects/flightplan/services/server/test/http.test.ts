// The real Node server over HTTP: health, pairing and the MCP handshake on a random port.
import { test } from "node:test";
import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import { Flightplan } from "../src/core/service.ts";
import { SqliteStore } from "../src/node/sqlite-store.ts";
import { serve } from "../src/node/server.ts";

test("node server: health, pair, MCP over HTTP", async () => {
  const fp = new Flightplan(new SqliteStore(":memory:"), { spaceName: "CI" });
  const server = await serve(fp, { host: "127.0.0.1", port: 0 });
  const base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  try {
    const health = await (await fetch(`${base}/health`)).json();
    assert.equal(health.space_name, "CI");
    const u = await fp.createUser("me");
    const { code } = await fp.createPairing(u.id);
    const paired = await (await fetch(`${base}/api/pair`, { method: "POST", body: JSON.stringify({ code }) })).json();
    assert.match(paired.token, /^fpd_/);
    const agent = await (await fetch(`${base}/api/agents`, { method: "POST", headers: { authorization: `Bearer ${paired.token}` }, body: JSON.stringify({ name: "CI agent" }) })).json();
    assert.match(agent.setup.claude_code, new RegExp(`${base}/mcp`));
    const rpc = (body: unknown) => fetch(`${base}/mcp`, { method: "POST", headers: { authorization: `Bearer ${agent.token}`, "content-type": "application/json", accept: "application/json, text/event-stream" }, body: JSON.stringify(body) });
    const init = await (await rpc({ jsonrpc: "2.0", id: 1, method: "initialize", params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "ci", version: "1" } } })).json();
    assert.equal(init.result.serverInfo.name, "flightplan");
    assert.equal((await rpc({ jsonrpc: "2.0", method: "notifications/initialized" })).status, 202);
    const call = await (await rpc({ jsonrpc: "2.0", id: 2, method: "tools/call", params: { name: "get_routine", arguments: {} } })).json();
    assert.equal(call.result.isError, false);
    assert.equal((await fetch(`${base}/mcp`)).status, 405);
  } finally {
    server.close();
  }
});
