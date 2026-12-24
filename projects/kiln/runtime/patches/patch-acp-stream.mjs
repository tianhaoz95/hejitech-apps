// Kiln: show the model's work while it writes (decision #60). dsh-acp sends only committed
// messages, so a model writing a 20 KB plugin_install left Origami at "working" for minutes.
// dsh emits every streamed chunk as `agent/assistant-stream`; this forwards a summary of the live
// attempt as the vendor notification `_kiln/stream`, at most every 250 ms: the reply so far (capped),
// the thinking's length and last words, and the tool being written with its size and target (a path). `end: true` rides
// the same output queue as the committed updates, so the live view clears after the real message lands.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-acp-stream')) process.exit(0)
const anchor = `	ctx.on("agent/status", ({ agent, status }) => {
		ownedRecord(agent)?.onAgentStatus(status);
	});`
if (src.split(anchor).length !== 2) throw new Error(`${file}: dsh-acp layout changed near ctx.on("agent/status"); update patch-acp-stream.mjs`)
src = src.replace(anchor, anchor + `
	const kilnLive = new Map(); // kiln-acp-stream
	ctx.on("agent/assistant-stream", ({ agent, frame }) => {
		const record = ownedRecord(agent);
		if (record === void 0) return;
		const sessionId = record.agent.session.id;
		const id = String(frame.attemptId);
		const send = (s, end) => conn.notify("_kiln/stream", {
			sessionId, attempt: id, end,
			text: s.text.length > 16000 ? s.text.slice(-16000) : s.text,
			reasoningChars: s.reasoning.length, reasoningTail: s.reasoning.slice(-240),
			tool: s.tool, toolChars: s.toolChars,
			toolTarget: /"(?:file_path|path|id|name|title)"\\s*:\\s*"([^"]{1,120})"/.exec(s.head)?.[1] ?? ""
		}).catch(() => {});
		if (frame.type === "start") { kilnLive.set(id, { text: "", reasoning: "", tool: "", toolChars: 0, head: "", timer: void 0 }); return; }
		const s = kilnLive.get(id);
		if (s === void 0) return;
		if (frame.type === "chunk") {
			const c = frame.chunk;
			if (c.type === "text-delta") s.text += c.text ?? "";
			else if (c.type === "reasoning-delta") s.reasoning += c.text ?? "";
			else if (c.type === "tool-call-delta") { if (c.name && c.name !== s.tool) { s.tool = c.name; s.head = ""; } const d = c.argumentsDelta ?? ""; s.toolChars += d.length; if (s.head.length < 2000) s.head += d; }
			else return;
			s.timer ??= setTimeout(() => { s.timer = void 0; if (kilnLive.get(id) === s) send(s, false); }, 250);
		} else if (frame.type === "end") {
			if (s.timer !== void 0) clearTimeout(s.timer);
			kilnLive.delete(id);
			record.outputTail = record.outputTail.then(() => send(s, true));
		}
	});`)
writeFileSync(file, src)
