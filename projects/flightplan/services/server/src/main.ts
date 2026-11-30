#!/usr/bin/env node
// flightplan: run and administer a self-hosted Flightplan backend.
//
//   flightplan serve                     start the server (default command)
//   flightplan pair [user] [--ttl min]   one-time code to add this space in the app
//   flightplan agent add <name> [user]   a token for an agent, with its MCP and hook setup
//   flightplan user add <name> | list    people on this backend (one per person)
//   flightplan demo [user] [--tz Zone]   add the sample day (screenshots, demos)
//
// Settings (environment): FLIGHTPLAN_DB (./data/flightplan.db), FLIGHTPLAN_HOST (127.0.0.1),
// FLIGHTPLAN_PORT (8790), FLIGHTPLAN_PUBLIC_URL, FLIGHTPLAN_SPACE_NAME (Personal),
// FLIGHTPLAN_DISPLAY_POLICY (side_by_side | busy | separate).
import { readFileSync } from "node:fs";
import { networkInterfaces } from "node:os";
import { Flightplan } from "./core/service.ts";
import { setupFor } from "./core/http.ts";
import { seedDemo } from "./core/demo.ts";
import { SqliteStore } from "./node/sqlite-store.ts";
import { serve } from "./node/server.ts";
import type { DisplayPolicy } from "./core/types.ts";

const env = process.env;
const pkg = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8")) as { version: string };
const host = env.FLIGHTPLAN_HOST ?? "127.0.0.1";
const port = Number(env.FLIGHTPLAN_PORT ?? 8790);
const policy = (env.FLIGHTPLAN_DISPLAY_POLICY ?? "side_by_side") as DisplayPolicy;
if (!["side_by_side", "busy", "separate"].includes(policy)) fail("FLIGHTPLAN_DISPLAY_POLICY must be side_by_side, busy or separate");

function lanUrl() {
  if (env.FLIGHTPLAN_PUBLIC_URL) return env.FLIGHTPLAN_PUBLIC_URL.replace(/\/$/, "");
  if (host !== "0.0.0.0" && host !== "::") return `http://${host}:${port}`;
  for (const list of Object.values(networkInterfaces())) for (const a of list ?? []) if (a.family === "IPv4" && !a.internal) return `http://${a.address}:${port}`;
  return `http://localhost:${port}`;
}

const store = new SqliteStore(env.FLIGHTPLAN_DB ?? "./data/flightplan.db");
const fp = new Flightplan(store, { spaceName: env.FLIGHTPLAN_SPACE_NAME ?? "Personal", displayPolicy: policy, version: pkg.version, publicUrl: env.FLIGHTPLAN_PUBLIC_URL });

function fail(m: string): never { console.error(`flightplan: ${m}`); process.exit(1); }

async function userArg(name?: string) {
  const users = await fp.listUsers();
  if (name) { if (!users.some((u) => u.id === name)) fail(`no user ${name} (flightplan user list)`); return name; }
  if (users.length === 1) return users[0]!.id;
  if (!users.length) return (await fp.createUser("me")).id;
  fail(`several users here; name one: ${users.map((u) => u.id).join(", ")}`);
}

async function printPairing(user: string, ttlMin = 15) {
  const p = await fp.createPairing(user, ttlMin);
  const url = lanUrl();
  console.log(`\n  Add this space in the Flightplan app: Spaces → Add space\n`);
  console.log(`    Server  ${url}`);
  console.log(`    Code    ${p.code.slice(0, 4)}-${p.code.slice(4)}   (one use, expires in ${ttlMin >= 120 ? `${Math.round(ttlMin / 60)} hours` : `${ttlMin} minutes`})\n`);
  console.log(`    or open on the phone: flightplan://pair?server=${encodeURIComponent(url)}&code=${p.code}\n`);
}

const [cmd = "serve", ...args] = process.argv.slice(2);
const flag = (n: string) => { const i = args.indexOf(n); if (i < 0) return undefined; const v = args[i + 1]; args.splice(i, 2); return v; };

switch (cmd) {
  case "serve": {
    const users = await fp.listUsers();
    const server = await serve(fp, { host, port, log: env.FLIGHTPLAN_LOG !== "0" });
    console.log(`Flightplan ${pkg.version} · space "${fp.spaceName}" · http://${host}:${port}  (MCP at /mcp)`);
    if (!users.length) {
      const u = await fp.createUser("me");
      console.log("First run: made user \"me\".");
      await printPairing(u.id);
    }
    const stop = () => { server.close(); store.close(); process.exit(0); };
    process.on("SIGINT", stop);
    process.on("SIGTERM", stop);
    break;
  }
  case "pair": { const ttl = Number(flag("--ttl") ?? 15); if (!(ttl > 0 && ttl <= 7 * 24 * 60)) fail("--ttl is minutes, up to 7 days"); await printPairing(await userArg(args[0]), ttl); break; }
  case "user": {
    if (args[0] === "add") { const u = await fp.createUser(args.slice(1).join(" ") || fail("flightplan user add <name>")); console.log(`Added ${u.id}. Pair a phone: flightplan pair ${u.id}`); }
    else for (const u of await fp.listUsers()) console.log(`${u.id}\t${u.name}\t${u.created_at}`);
    break;
  }
  case "agent": {
    if (args[0] !== "add" || !args[1]) fail("flightplan agent add <name> [user]");
    const { agent, token } = await fp.createAgent(await userArg(args[2]), { name: args[1] });
    const setup = setupFor(fp, new Request(lanUrl()), token);
    console.log(`\nAgent "${agent.name}" (${agent.id}). The token is shown once.\n\n  ${token}\n`);
    console.log(`Claude Code:\n  ${setup.claude_code}\n`);
    console.log(`Other MCP clients: ${setup.mcp_url} with header Authorization: Bearer <token>\n`);
    console.log(`Optional hooks (.claude/settings.json) so runs show "waiting" for free:\n${JSON.stringify(setup.hooks_json, null, 2)}\n`);
    break;
  }
  case "demo": {
    const tz = flag("--tz") ?? Intl.DateTimeFormat().resolvedOptions().timeZone;
    const r = await seedDemo(fp, await userArg(args[0]), tz);
    console.log(`Added the sample day around ${r.today} (${tz}).`);
    break;
  }
  default: fail(`unknown command ${cmd}. Commands: serve, pair, agent add, user add|list, demo`);
}
if (cmd !== "serve") store.close();
