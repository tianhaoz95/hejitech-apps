#!/usr/bin/env node
// End-to-end check of Kiln on the attached phone, without a model: calls Kiln's MCP server the way
// the agent does (through `adb forward`), writes plugins into the agent's workspace (`run-as`),
// and answers the system approval sheets by tapping them. Needs a debug build installed and
// running (it writes files/debug-mcp.json), adb, python3.
//
//   node projects/kiln/scripts/test-device.mjs
import { execFileSync, spawnSync } from 'node:child_process'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const PKG = 'com.hejitech.kiln'
const here = dirname(fileURLToPath(import.meta.url))
const TAP = join(here, '../../../.claude/skills/heji-android-app/tap.py')
const adb = (...a) => execFileSync('adb', a, { encoding: 'utf8' })
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
let failures = 0
const check = (ok, what, extra = '') => { console.log(`${ok ? '✓' : '✗'} ${what}${extra ? ` — ${extra}` : ''}`); if (!ok) failures++ }

/** Writes a file into the app's sandbox (no stdin piping: the command carries the bytes, base64). */
function writeFile(path, text) {
  const b64 = Buffer.from(text).toString('base64')
  const dir = path.split('/').slice(0, -1).join('/')
  const r = spawnSync('adb', ['shell', `run-as ${PKG} sh -c 'mkdir -p ${dir} && echo ${b64} | base64 -d > ${path}'`], { encoding: 'utf8' })
  if (r.status !== 0) throw new Error(`writing ${path} failed: ${r.stderr}`)
}

const { port, token } = JSON.parse(adb('exec-out', 'run-as', PKG, 'cat', 'files/debug-mcp.json'))
const local = adb('forward', 'tcp:0', `tcp:${port}`).trim()
const url = `http://127.0.0.1:${local}/mcp`
let id = 0
async function rpc(method, params = {}) {
  const r = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ jsonrpc: '2.0', id: ++id, method, params }),
  })
  if (!r.ok) throw new Error(`${method}: HTTP ${r.status}`)
  const body = await r.json()
  if (body.error) throw new Error(`${method}: ${body.error.message}`)
  return body.result
}
const call = async (name, args = {}) => {
  const r = await rpc('tools/call', { name, arguments: args })
  return { text: r.content.map((c) => c.text).join('\n'), isError: r.isError }
}
/**
 * Taps an approval-sheet button once it appears (the call is blocked until then). Only an exact
 * label counts: the sheet's title contains the same word ("Update ✅ … to version 3?"), and while
 * the sheet animates in the button may not be in the tree yet.
 */
async function answer(labels, timeoutMs = 30_000) {
  const until = Date.now() + timeoutMs
  while (Date.now() < until) {
    const onScreen = spawnSync('python3', [TAP, '--list'], { encoding: 'utf8' }).stdout.split(/\n| \| /).map((l) => l.trim())
    for (const label of [labels].flat()) {
      if (onScreen.includes(label) && spawnSync('python3', [TAP, label], { encoding: 'utf8' }).status === 0) return true
    }
    await sleep(700)
  }
  return false
}

// 1. Unauthorized requests are refused.
const anon = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' })
check(anon.status === 401, 'MCP refuses a request without the token', `HTTP ${anon.status}`)

// 2. Handshake and tool list.
const init = await rpc('initialize', { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 'test', version: '0' } })
check(init.serverInfo?.name === 'kiln', 'initialize', `${init.serverInfo?.name} ${init.serverInfo?.version}`)
const tools = (await rpc('tools/list')).tools.map((t) => t.name)
for (const t of ['phone_device_status', 'phone_location_get', 'phone_sms_send', 'plugin_install', 'plugin_open', 'present']) check(tools.includes(t), `tool ${t}`)

// 3. Low risk: runs without asking.
const dev = await call('phone_device_status')
check(!dev.isError && JSON.parse(dev.text).batteryPercent >= 0, 'phone_device_status runs without asking', dev.text.slice(0, 80))

// 4. Medium risk: the person is asked; "Don't allow" refuses it.
const locP = call('phone_location_get')
check(await answer("Don't allow"), 'location asks the person (approval sheet shown)')
const loc = await locP
check(loc.isError && /did not allow/.test(loc.text), 'refused location is reported to the agent', loc.text.slice(0, 80))

// 5. A plugin that uses a capability it didn't declare fails its install test (no approval asked).
const bad = { id: 'kiln-check-bad', name: 'Bad check', capabilities: [] }
writeFile(`files/workspace/plugins/${bad.id}/kiln.json`, JSON.stringify(bad))
writeFile(`files/workspace/plugins/${bad.id}/index.html`, '<!doctype html><html><head></head><body><script>kiln.vibrate(20)</script></body></html>')
const badR = await call('plugin_install', { id: bad.id })
check(badR.isError && /without declaring/.test(badR.text), 'undeclared capability fails the install test', badR.text.split('\n')[0].slice(0, 120))

// 6. A good plugin: tested, approved on the sheet, installed, opened.
const good = { id: 'kiln-check', name: 'Kiln check', icon: '✅', description: 'Counts taps into your data', capabilities: ['data:kiln-check', 'vibrate'] }
writeFile(`files/workspace/plugins/${good.id}/kiln.json`, JSON.stringify(good))
writeFile(`files/workspace/plugins/${good.id}/index.html`, `<!doctype html><html><head><meta name="viewport" content="width=device-width"></head>
<body style="background:#0E0F11;color:#E7E5E1;font:18px system-ui;padding:24px">
<h2>Kiln check</h2><p id="n">…</p><button id="b" style="font-size:20px;padding:12px 20px">Tap</button>
<script>
async function show(){ const v = await kiln.data.get('kiln-check','taps'); document.getElementById('n').textContent = 'Taps: ' + (v || 0) }
document.getElementById('b').onclick = async () => { const v = (await kiln.data.get('kiln-check','taps')) || 0; await kiln.data.put('kiln-check','taps', v + 1); kiln.vibrate(15); show() }
window.kilnSelfTest = async () => { await kiln.data.get('kiln-check','taps') }
show()
</script></body></html>`)
const installP = call('plugin_install', { id: good.id })
check(await answer(['Install', 'Update'], 40_000), 'install asks the person (capabilities sheet shown)')
const inst = await installP
check(!inst.isError && /installed/.test(inst.text), 'plugin_install', inst.text.split('\n')[0].slice(0, 120))
const list = await call('plugin_list')
check(/kiln-check: Kiln check v\d+/.test(list.text), 'plugin_list shows it', list.text.split('\n').find((l) => l.startsWith('kiln-check:')))
const opened = await call('plugin_open', { id: good.id })
check(!opened.isError, 'plugin_open')
await sleep(2500)
check(await answer('Tap', 10_000), 'the plugin renders in its surface (tapped its button)')
await sleep(1500)
// Agent access to data is medium risk: answer the sheet.
const dataP = call('phone_data_get', { collection: 'kiln-check', key: 'taps' })
await answer('Allow once', 15_000)
const taps = await dataP
check(!taps.isError && Number(taps.text) >= 1, 'the tap reached the person\'s data store through the broker', `taps=${taps.text}`)

// 7. present: one-off UI in the conversation.
adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
const pr = await call('present', { title: 'Check card', html: '<!doctype html><html><head></head><body style="background:#0E0F11;color:#E8743B;font:28px system-ui;padding:20px">Presented by the test</body></html>' })
check(!pr.isError, 'present', pr.text)

// 8. Home: a plugin's glance shows as a card, drawn by Kiln. (A malformed glance fails the install test, like any page error.)
const gl = { id: 'kiln-glance', name: 'Glance check', icon: '🧪', description: 'Publishes a glance for Home', capabilities: [] }
writeFile(`files/workspace/plugins/${gl.id}/kiln.json`, JSON.stringify(gl))
writeFile(`files/workspace/plugins/${gl.id}/index.html`, `<!doctype html><html><head></head><body style="font:18px system-ui;padding:20px">Glance check
<script>
kiln.glance({ value: '7 to go', text: 'from the device test', rows: ['first row'] })
window.kilnSelfTest = async () => {}
</script></body></html>`)
const glP = call('plugin_install', { id: gl.id })
check(await answer(['Install', 'Update'], 40_000), 'install sheet for the glance plugin (Show on Home is on by default)')
const glI = await glP
check(!glI.isError, 'plugin_install (glance plugin)', glI.text.slice(0, 300))
adb('shell', 'am', 'start', '-n', `${PKG}/.ui.MainActivity`, '--es', 'screen', 'home')
await sleep(4000) // it runs live on Home (installed last), which publishes its glance
await call('plugin_open', { id: good.id }) // now kiln-check runs live and the glance plugin is a card
await sleep(1500)
adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
await sleep(2000)
const onHome = () => spawnSync('python3', [TAP, '--list'], { encoding: 'utf8' }).stdout
check(/7 to go/.test(onHome()) && /Made by Origami/.test(onHome()), 'Home shows the plugin\'s glance under "Made by Origami"')

adb('forward', '--remove', `tcp:${local}`)
console.log(failures ? `\n${failures} check(s) failed` : '\nall checks passed')
process.exit(failures ? 1 : 0)
