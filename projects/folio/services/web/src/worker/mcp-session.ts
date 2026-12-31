// What an MCP client says about itself in `initialize` (its name, shown on the changes it makes) has
// to reach its later calls. It travels in the Mcp-Session-Id itself, `<details>.<nonce>.<mac>`, signed
// for the signed-in person, so opening a connection stores nothing: some clients reconnect for nearly
// every call, and one KV write each used up the whole Cloudflare account's 1,000 a day (2026-12-31).
import { macKey } from "./render.ts";
import { b64url, type Env } from "./store.ts";

export interface McpSession {
  client?: string;
  clientVersion?: string;
}

type SessionEnv = Pick<Env, "RENDER_SECRET" | "SUPABASE_SERVICE_ROLE_KEY" | "OAUTH_KV">;

// The prefix keeps these signatures apart from the render URLs' (same key).
const signed = (userId: string, head: string) => new TextEncoder().encode(`mcp-session\n${userId}\n${head}`);

const bytes = (s: string) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));

export async function createSession(env: SessionEnv, userId: string, s: McpSession): Promise<string> {
  const head = `${b64url(new TextEncoder().encode(JSON.stringify(s)))}.${b64url(crypto.getRandomValues(new Uint8Array(9)))}`;
  return `${head}.${b64url(await crypto.subtle.sign("HMAC", await macKey(env), signed(userId, head)))}`;
}

/** Unknown, altered or someone else's: no details, and the call goes on without them. */
export async function readSession(env: SessionEnv, userId: string, id: string | null): Promise<McpSession> {
  if (!id || id.length > 1024) return {};
  // Connections opened before 2027 kept theirs in KV for 30 days. Delete this line after January.
  if (/^[0-9a-f]{32}$/.test(id)) return ((await env.OAUTH_KV.get(`mcp:${id}`, "json")) as McpSession | null) ?? {};
  const [details, nonce, mac, extra] = id.split(".");
  if (!details || !nonce || !mac || extra !== undefined) return {};
  try {
    const ok = await crypto.subtle.verify("HMAC", await macKey(env), bytes(mac), signed(userId, `${details}.${nonce}`));
    return ok ? (JSON.parse(new TextDecoder().decode(bytes(details))) as McpSession) : {};
  } catch {
    return {};
  }
}
