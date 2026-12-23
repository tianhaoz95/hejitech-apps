// Android packages and extracts only files named lib*.so from an APK's jniLibs, and an app may
// execute or map code only from that extracted folder. Termux's libraries carry versioned names
// (libssl.so.4, libicuuc.so.79), so they are renamed (libssl4.so, libicuuc79.so) and every
// DT_NEEDED / DT_SONAME string that names them is rewritten in place. Each new name is no longer
// than the old one, so the string table keeps its layout (the rest is NUL padding).
//
//   node rename-sonames.mjs <dir>   (renames the files in <dir> and patches every ELF in it)
import { readdirSync, readFileSync, writeFileSync, renameSync } from 'node:fs'
import { join } from 'node:path'

export const RENAMES = {
  'libz.so.1': 'libz1.so',
  'libcrypto.so.4': 'libcrypto4.so',
  'libssl.so.4': 'libssl4.so',
  'libicui18n.so.79': 'libicui18n79.so',
  'libicuuc.so.79': 'libicuuc79.so',
  'libicudata.so.79': 'libicudata79.so',
  'libtalloc.so.2': 'libtalloc2.so',
}

function patch(buf) {
  let count = 0
  for (const [from, to] of Object.entries(RENAMES)) {
    if (to.length > from.length) throw new Error(`${to} is longer than ${from}`)
    const needle = Buffer.from(`\0${from}\0`)
    const repl = Buffer.concat([Buffer.from(`\0${to}`), Buffer.alloc(from.length - to.length + 1)])
    for (let i = buf.indexOf(needle); i >= 0; i = buf.indexOf(needle, i + 1)) { repl.copy(buf, i); count++ }
  }
  return count
}

const dir = process.argv[2]
if (!dir) { console.error('usage: rename-sonames.mjs <dir>'); process.exit(2) }
for (const [from, to] of Object.entries(RENAMES)) {
  try { renameSync(join(dir, from), join(dir, to)) } catch (e) { if (e.code !== 'ENOENT') throw e }
}
for (const f of readdirSync(dir)) {
  const p = join(dir, f)
  const buf = readFileSync(p)
  if (buf.readUInt32BE(0) !== 0x7f454c46) continue
  const n = patch(buf)
  if (n) { writeFileSync(p, buf); console.log(`  ${f}: ${n} name(s) rewritten`) }
}
