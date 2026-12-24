// Kiln: Origami's own MCP server waits on the person (decision #58). dsh gives every MCP tool call
// 60 s (dsh-mcp-client DEFAULT_TOOL_CALL_TIMEOUT_MS) and dsh-acp passes no other value for servers a
// client names in session/new. Origami's tools can rightly take longer: an approval sheet waits up
// to 10 min (broker/Approvals), terminal_run up to 30 min. At 60 s the agent saw "Request timed out"
// while the person was still reading the install sheet. The server named `kiln` gets 31 min, longer
// than any of its own limits, so Origami always answers first; connectors keep dsh's default.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-mcp-timeout')) process.exit(0)
const anchor = `					url: server.url,
					headers,
					failOnStartupError: true
				})),`
if (src.split(anchor).length !== 2) throw new Error(`${file}: dsh-acp layout changed near the http server config; update patch-acp-mcp-timeout.mjs`)
src = src.replace(anchor, `					url: server.url,
					headers,
					failOnStartupError: true,
					...serverName === "kiln" ? { toolCallTimeoutMs: 31 * 60 * 1e3 } : {} /* kiln-mcp-timeout */
				})),`)
writeFileSync(file, src)
