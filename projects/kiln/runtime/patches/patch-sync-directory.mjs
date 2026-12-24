// Kiln: dsh's attachment store fsyncs every directory from DSH_HOME up to `/` ("durable home").
// An Android app may not open the directories above its own data folder (/data/user/0 is EACCES),
// so saving any image failed. Directories the app can't open are outside its storage and not its
// to sync: skip them on EACCES/EPERM. Directories inside the app's storage are still synced.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-android-sync')) process.exit(0)
const anchor = '\tconst handle = await open(path, constants.O_RDONLY);\n'
if (src.split(anchor).length !== 2) throw new Error(`${file}: syncDirectory layout changed; update patch-sync-directory.mjs`)
src = src.replace(anchor,
  '\tlet handle; // kiln-android-sync\n' +
  '\ttry { handle = await open(path, constants.O_RDONLY); }\n' +
  '\tcatch (error) { if (error && (error.code === "EACCES" || error.code === "EPERM")) return; throw error; }\n')
writeFileSync(file, src)
