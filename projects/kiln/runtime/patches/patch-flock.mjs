// Kiln: teach @deepseek-ai/node-addon-system's flock loader about Android, loading the NDK build
// that scripts/build_runtime.sh places at <package>/android/system.node.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-android')) process.exit(0)
const anchor = "    const { platform, arch } = process;\n"
if (!src.includes(anchor)) throw new Error('flock.js layout changed; update patch-flock.mjs')
src = src.replace(anchor, anchor + "    if (platform === 'android') { // kiln-android\n        binding = createRequire(import.meta.url)(join(dirname(new URL(import.meta.url).pathname), '..', 'android', 'system.node'));\n        return binding;\n    }\n")
writeFileSync(file, src)
