// Kiln: small local models drop the leading space of a context line in apply_patch (decision #62).
// qwen3-14b wrote `</html>` instead of ` </html>` as a hunk's last line, and dsh refused the whole
// patch ("Expected a context (' ') … line") on every retry. A line inside a hunk with no prefix is
// now read as context, whole. Context must still match the file, so a wrong guess fails the
// same way a wrong context line does, at matching, with dsh's usual message.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-patch-context')) process.exit(0)
const anchor = `	const prefix = line.text[0];
	if (line.text !== "" && prefix !== " " && prefix !== "+" && prefix !== "-") throw new PatchParseError(line.number, "Expected a context (' '), added ('+'), removed ('-') line, or '@@'");
	const hunk = previous ?? newHunk(line.number);
	if (previous === void 0) operation.hunks.push(hunk);
	const content = line.text.slice(1);`
if (src.split(anchor).length !== 2) throw new Error(`${file}: dsh-fs-patch's hunk parser changed; update patch-fs-patch-context.mjs`)
src = src.replace(anchor, `	const prefix = line.text[0];
	const bare = line.text !== "" && prefix !== " " && prefix !== "+" && prefix !== "-"; /* kiln-patch-context */
	const hunk = previous ?? newHunk(line.number);
	if (previous === void 0) operation.hunks.push(hunk);
	const content = bare ? line.text : line.text.slice(1);`)
writeFileSync(file, src)
