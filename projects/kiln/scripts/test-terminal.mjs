#!/usr/bin/env node
// Checks Origami Terminal on the attached phone through Origami's own MCP server, as the agent
// would: the tools are listed, Alpine runs, packages install, files copy both ways, and commands
// can't reach the person's data or Origami's files. Needs a debug Origami running (it writes
// files/debug-mcp.json) and Origami Terminal installed with the Terminal switch on.
//   node scripts/test-terminal.mjs
import { execFileSync } from 'node:child_process'

const PKG = 'com.hejitech.kiln'
const adb = (...a) => execFileSync('adb', a, { encoding: 'utf8' })
const { port, token } = JSON.parse(adb('exec-out', 'run-as', PKG, 'cat', 'files/debug-mcp.json'))
const local = adb('forward', 'tcp:0', `tcp:${port}`).trim()
const url = `http://127.0.0.1:${local}/mcp`
let id = 0, failed = 0
async function rpc(method, params = {}) {
  const r = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ jsonrpc: '2.0', id: ++id, method, params }),
  })
  const body = await r.json()
  if (body.error) throw new Error(`${method}: ${body.error.message}`)
  return body.result
}
const call = async (name, args = {}) => {
  const r = await rpc('tools/call', { name, arguments: args })
  return { text: r.content.map((c) => c.text).join('\n'), isError: !!r.isError }
}
const run = (command, timeout_seconds = 120) => call('terminal_run', { command, timeout_seconds })
function check(name, ok, detail = '') {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${detail ? `: ${detail.trim().split('\n').slice(0, 4).join(' | ')}` : ''}`)
  if (!ok) failed++
}

try {
  const tools = (await rpc('tools/list')).tools.map((t) => t.name)
  check('terminal tools are listed', ['terminal_run', 'terminal_copy_in', 'terminal_copy_out', 'terminal_reset'].every((t) => tools.includes(t)), tools.filter((t) => t.startsWith('terminal')).join(', '))

  let r = await run('cat /etc/alpine-release && uname -m && id -u')
  check('Alpine runs', !r.isError && /^exit 0/.test(r.text) && /aarch64/.test(r.text), r.text)

  r = await run('ls /data/data/com.hejitech.kiln/files 2>&1; ls /data/user/0/com.hejitech.kiln 2>&1; echo done')
  check("Origami's files are out of reach", !/workspace|audit\.json|plugins/.test(r.text.replace(/^exit \d+\n/, '')), r.text)
  r = await run('ls /sdcard /storage/emulated/0 2>&1; ls /system/bin/content 2>&1; echo done')
  check('no shared storage, no Android tools', !/DCIM|Download/.test(r.text) && /No such file|denied/i.test(r.text), r.text)
  const denied = (() => { try { return adb('shell', 'run-as', 'com.hejitech.kiln.terminal', 'ls', `/data/user/0/${PKG}/files`) } catch (e) { return String(e.stdout || e.message) } })()
  check("the terminal's Linux user can't open Origami's folder", /Permission denied/.test(denied), denied)
  r = await run('grep -E "^(Uid|Groups)" /proc/self/status')
  check('a different Linux user from Origami', !r.isError, r.text)

  r = await run('apk add --no-progress -q python3 >/dev/null 2>&1; python3 -c "print(sum(range(10)))"', 600)
  check('packages install and run (apk add python3)', /exit 0\n45/.test(r.text), r.text)

  r = await call('terminal_copy_in', { paths: ['AGENTS.md'] })
  check('copy in', !r.isError, r.text)
  r = await run('head -1 AGENTS.md')
  check('the copied file is in /workspace', /Origami/.test(r.text), r.text)
  r = await run('mkdir -p term-test && python3 -c "open(\'term-test/out.txt\',\'w\').write(\'made in the terminal\')"')
  r = await call('terminal_copy_out', { paths: ['term-test'] })
  check('copy out', !r.isError && /out\.txt/.test(r.text), r.text)
  const back = adb('exec-out', 'run-as', PKG, 'cat', 'files/workspace/term-test/out.txt')
  check("the file reached Origami's workspace", back === 'made in the terminal', back)
  adb('shell', 'run-as', PKG, 'rm', '-rf', 'files/workspace/term-test')
  await run('rm -rf term-test AGENTS.md')

  r = await run('sleep 5', 2)
  check('timeouts stop a command', /exit 124/.test(r.text), r.text)
  r = await call('terminal_copy_in', { paths: ['../audit.json'] })
  check('copy in refuses paths outside the workspace', r.isError, r.text)
} finally {
  adb('forward', '--remove', `tcp:${local}`)
}
console.log(failed ? `${failed} failed` : 'all passed')
process.exit(failed ? 1 : 0)
