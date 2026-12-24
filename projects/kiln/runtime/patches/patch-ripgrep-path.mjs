// Kiln: dsh's grep and glob tools run @vscode/ripgrep's binary, which has no Android build, so
// they failed on the phone ("ripgrep launch failed", decision #63). Origami ships Termux's rg
// (librg.so in the APK, /system/bin/kiln-rg on the image) and passes its path as KILN_RG.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-rg-path')) process.exit(0)
const anchor = `let resolved;
try {`
if (src.split(anchor).length !== 2) throw new Error(`${file}: @vscode/ripgrep's layout changed; update patch-ripgrep-path.mjs`)
src = src.replace(anchor, `let resolved = process.env.KILN_RG; /* kiln-rg-path */
if (!resolved) try {`)
writeFileSync(file, src)
