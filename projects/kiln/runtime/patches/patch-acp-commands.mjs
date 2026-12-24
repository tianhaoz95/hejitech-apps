// Kiln: slash commands over ACP (decision #36). dsh's command runtime (`commands`: /compact, /plan,
// /goal, /feedback, skills) is loaded on the phone, but dsh-acp neither advertises nor runs it: the
// desktop UI calls it through its own web API. Two additions to dsh-acp's bridge:
//  1. After session/new and session/resume, the session's commands go out as ACP's standard
//     `available_commands_update` (name, description, input hint), a moment after the response so
//     the client knows the session id.
//  2. A prompt whose text starts with a registered `/name` runs through `commands.execute` instead
//     of reaching the model. The result is sent as an `agent_message_chunk` marked
//     `_meta.kiln.command`; if the command started a turn (/plan <message>, /goal <objective>) the
//     prompt waits until the agent is idle again, so its updates arrive inside this prompt.
// Anything else (an unknown /word, a busy session) takes dsh's normal prompt path.
import { readFileSync, writeFileSync } from 'node:fs'
const file = process.argv[2]
let src = readFileSync(file, 'utf8')
if (src.includes('kiln-acp-commands')) process.exit(0)

function once(anchor, replacement) {
  if (src.split(anchor).length !== 2) throw new Error(`${file}: dsh-acp layout changed near ${JSON.stringify(anchor.slice(0, 60))}; update patch-acp-commands.mjs`)
  src = src.replace(anchor, replacement)
}

const helpers = `
//#region kiln-acp-commands
function kilnCommands(record) {
	const commands = record.ctx.get("commands");
	return commands === void 0 ? [] : commands.list(record.agent).map((c) => ({
		name: c.name,
		description: c.description,
		input: c.input?.hint === void 0 ? null : { hint: c.input.hint }
	}));
}
function kilnAdvertiseCommands(record) {
	setTimeout(() => {
		if (record.closing !== void 0) return;
		let availableCommands;
		try { availableCommands = kilnCommands(record); } catch (error) { record.ctx.logger.warn(\`acp: commands list failed: \${errorChain(error)}\`); return; }
		const previous = record.outputTail;
		record.outputTail = previous.then(() => record.notify({
			sessionId: record.agent.session.id,
			update: { sessionUpdate: "available_commands_update", availableCommands }
		})).catch((error) => { record.ctx.logger.warn(\`acp: available commands update failed: \${errorChain(error)}\`); });
	}, 150);
}
async function kilnCommandPrompt(record, params, requestSignal) {
	if (record.inflight !== void 0 || record.kilnCommandRunning) return void 0;
	const commands = record.ctx.get("commands");
	if (commands === void 0) return void 0;
	const texts = params.prompt.filter((b) => b.type === "text");
	const line = texts.map((b) => b.text).join("\\n");
	const match = /^\\/([a-z][a-z0-9_-]*)(?=$|[\\t\\n\\r ])/u.exec(line);
	if (match === null || commands.find(record.agent, match[1]) === void 0) return void 0;
	const attachments = params.prompt.filter((b) => b.type === "image").map((b) => ({ type: "image", mediaType: b.mimeType, data: b.data }));
	const controller = new AbortController();
	const onAbort = () => controller.abort(new Error("ACP prompt cancelled"));
	requestSignal?.addEventListener("abort", onAbort, { once: true });
	record.kilnCommandAbort = controller;
	record.kilnCommandRunning = true;
	try {
		let text, kind;
		try {
			const out = await commands.execute(record.agent, line, attachments, controller.signal);
			kind = out?.result.kind ?? "error";
			text = out?.result.text ?? (kind === "success" ? \`/\${match[1]} done.\` : \`/\${match[1]} failed.\`);
		} catch (error) {
			if (controller.signal.aborted) return { stopReason: "cancelled" };
			kind = "error";
			text = error instanceof Error ? error.message : String(error);
		}
		const previous = record.outputTail;
		record.outputTail = previous.then(() => record.notify({
			sessionId: record.agent.session.id,
			update: {
				sessionUpdate: "agent_message_chunk",
				messageId: \`kiln-command-\${Date.now()}\`,
				content: { type: "text", text },
				_meta: { kiln: { command: match[1], kind } }
			}
		})).catch((error) => { record.ctx.logger.warn(\`acp: command result delivery failed: \${errorChain(error)}\`); });
		// A command may have queued a message (steer/followup): wait for that turn like a prompt does.
		await new Promise((resolve) => setTimeout(resolve, 50));
		while (record.agent.status !== "idle" && !controller.signal.aborted) {
			await Promise.race([record.agent.whenIdle(), new Promise((resolve) => controller.signal.addEventListener("abort", resolve, { once: true }))]);
		}
		await record.outputTail;
		return { stopReason: controller.signal.aborted ? "cancelled" : "end_turn" };
	} finally {
		requestSignal?.removeEventListener("abort", onAbort);
		record.kilnCommandRunning = false;
		record.kilnCommandAbort = void 0;
	}
}
//#endregion
var AcpSession = class AcpSession {`

once('var AcpSession = class AcpSession {', helpers)

// Run commands before dsh's own prompt admission.
once('\tasync prompt(params, imageEnabled, requestSignal) {\n\t\tthis.assertActive();\n',
  '\tasync prompt(params, imageEnabled, requestSignal) {\n\t\tthis.assertActive();\n' +
  '\t\tconst kilnCommand = await kilnCommandPrompt(this, params, requestSignal); // kiln-acp-commands\n' +
  '\t\tif (kilnCommand !== void 0) return kilnCommand;\n')

// session/cancel stops a running command and the turn it started.
once('\tcancel() {\n\t\tconst inflight = this.inflight;\n',
  '\tcancel() {\n\t\tif (this.kilnCommandRunning) { this.kilnCommandAbort?.abort(new Error("ACP prompt cancelled")); this.agent.cancel({ kind: "user" }); return; }\n' +
  '\t\tconst inflight = this.inflight;\n')

// Advertise commands once a session is up.
once('\t\t\t\tawait ctx.sessions.flush(record.agent.session);\n\t\t\t\tassertOpen();\n\t\t\t\treturn {\n\t\t\t\t\tsessionId,\n\t\t\t\t\tconfigOptions\n\t\t\t\t};',
  '\t\t\t\tawait ctx.sessions.flush(record.agent.session);\n\t\t\t\tassertOpen();\n\t\t\t\tkilnAdvertiseCommands(record);\n\t\t\t\treturn {\n\t\t\t\t\tsessionId,\n\t\t\t\t\tconfigOptions\n\t\t\t\t};')
once('\t\t\t\t\treturn { configOptions: await record.configOptions(signal) };\n\t\t\t\t} catch (error) {\n\t\t\t\t\tsessions.delete(sessionId);\n\t\t\t\t\tawait record.close("session/resume option discovery failed");',
  '\t\t\t\t\tconst configOptions = await record.configOptions(signal);\n\t\t\t\t\tkilnAdvertiseCommands(record);\n\t\t\t\t\treturn { configOptions };\n\t\t\t\t} catch (error) {\n\t\t\t\t\tsessions.delete(sessionId);\n\t\t\t\t\tawait record.close("session/resume option discovery failed");')

// 3. dsh's user questions (ask_user_question, /plan's reviewed exit_plan_mode) had no answerer over
//    ACP ("no user-questions answerer accepted the request"), so the model retried forever. Each
//    question with choices goes to the client as ACP's own session/request_permission (Origami's
//    approval sheet); the chosen option's label is the answer. Free-text-only questions fail with
//    a clear message instead.
once('\tctx.on("approval/request", (request, next) => {\n',
  `\tctx.on("user-questions/request", async (request, next) => { // kiln-acp-commands
		const record = ownedRecord(request.agent);
		if (record === void 0) return next();
		await record.drainUpdates();
		const answers = [];
		for (const q of request.questions) {
			const labels = (q.options ?? []).map((o) => o.label);
			if (labels.length === 0) throw new Error("Origami can only answer questions with choices; ask with options.");
			const intent = q.intent;
			const kindOf = (label) => intent?.kind === "approval" ? (label === intent.approve ? "allow_once" : label === intent.reject ? "reject_once" : label === intent.remember?.approve ? "allow_always" : "reject_always")
				: intent?.kind === "plan-review" ? (label === intent.approve ? "allow_once" : "reject_once") : "allow_once";
			const { outcome } = await conn.request(methods.client.session.requestPermission, {
				sessionId: record.agent.session.id,
				toolCall: {
					toolCallId: \`kiln-question-\${q.id}-\${Date.now()}\`,
					title: [q.header, q.question].filter((s) => typeof s === "string" && s.length > 0).join(": "),
					...q.detail === void 0 ? {} : { rawInput: { detail: q.detail } }
				},
				options: labels.map((label, i) => ({ optionId: \`o\${i}\`, name: label, kind: kindOf(label) }))
			});
			if (outcome.outcome === "cancelled") throw new Error("The person dismissed the question.");
			const chosen = labels[Number(String(outcome.optionId).slice(1))];
			if (chosen === void 0) throw new Error("Origami answered with an unknown option.");
			answers.push({ id: q.id, selected: [chosen] });
		}
		return { answers };
	});
	ctx.on("approval/request", (request, next) => {\n`)

writeFileSync(file, src)
