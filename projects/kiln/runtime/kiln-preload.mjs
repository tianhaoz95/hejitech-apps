// Kiln Android preload (node --import). Android's SELinux policy refuses hard links (link(2)) in
// app and shell domains, and dsh's atomic writes commit with link(). Fall back to an exclusive
// copy, which keeps link()'s "fail with EEXIST if the target exists" contract; the callers unlink
// the temporary name right after, so the missing shared inode is never observed.
import fs from 'node:fs'
import { syncBuiltinESMExports } from 'node:module'

const denied = (err) => err && (err.code === 'EACCES' || err.code === 'EPERM')
const { link, linkSync } = fs
const linkP = fs.promises.link
const EXCL = fs.constants.COPYFILE_EXCL

fs.linkSync = function kilnLinkSync(existing, target) {
  try { return linkSync(existing, target) } catch (err) {
    if (!denied(err)) throw err
    return fs.copyFileSync(existing, target, EXCL)
  }
}
fs.link = function kilnLink(existing, target, cb) {
  link(existing, target, (err) => {
    if (!denied(err)) return cb(err)
    fs.copyFile(existing, target, EXCL, cb)
  })
}
fs.promises.link = async function kilnLinkP(existing, target) {
  try { return await linkP(existing, target) } catch (err) {
    if (!denied(err)) throw err
    return fs.promises.copyFile(existing, target, EXCL)
  }
}
syncBuiltinESMExports()
