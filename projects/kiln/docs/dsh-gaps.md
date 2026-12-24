# Origami and desktop dsh: what's missing

What DeepSeek Harness (dsh 0.3.0-rc.4) offers on the desktop, and whether Origami offers it on the
phone. Read from dsh's own packages (2026-12-23): the desktop app is the `dsh-web-app` bundle; the
phone runs `dsh-base` + `dsh-acp-app` with Kiln's patch layer (`runtime/profile/cordis.patch.yml`).

**Where the gaps are.** The phone's dsh host already loads most of what the desktop host does:
plan mode, slash commands (`/compact`, `/goal`, `/plan`, `/feedback`), skills, compaction, image
attachments, session titles and the session database all come with `dsh-base`. What's missing is
almost entirely **reach**: Origami talks to dsh over ACP, and dsh's ACP agent (`dsh-acp`) exposes
only part of the host:

| ACP surface (dsh-acp) | Origami |
|---|---|
| `initialize`: `promptCapabilities.image`, session `close`/`list`/`resume` | reads image (#33); uses close and resume |
| `session/new`, `session/resume` with MCP servers | yes (Kiln's server, connectors #31) |
| `session/prompt`: text, images, `resource_link` | text and images (#33) |
| `session/set_config_option`: `model`, `reasoning_effort` | yes: the chips on the status line (#35) |
| `session/list` | not used |
| updates: message/thought chunks, `tool_call(_update)`, `plan`, `usage_update`, `config_option_update` | all |
| slash commands, modes (plan mode), skills list | yes, through Kiln's dsh-acp patch (#36): `available_commands_update`, `/name` prompts run by dsh's command runtime |

## The list

Status: **yes** / **partly** / **no**. Why: *not wired* (dsh has it, Origami doesn't use it),
*not exposed* (dsh has it but not over ACP), *deliberate* (a decision says no), *n/a* (no phone
meaning).

| Desktop dsh | Origami | Why | Effort | Notes |
|---|---|---|---|---|
| Images in prompts (paste, drop, attach) | **yes** | done in #33 | — | photo picker; needs a model that sees (lfm3-omni locally) |
| Subagents | yes | #29 | — | cloud main model only |
| MCP connectors (remote) | yes | #31 | — | local stdio servers would need the terminal |
| Voice input | yes | #27 | — | Origami's own on-device model |
| Terminal / shell | partly | #30 | — | Origami Terminal (Alpine in proot), not dsh's bash tool |
| Todo / plan display | yes | — | — | `plan` updates drawn in the timeline |
| Web fetch and search | yes | — | — | in dsh-base; search uses DeepSeek's API (needs the key) |
| Approvals / permission presets | partly | deliberate | — | Origami's broker approves phone capabilities; dsh's presets aren't shown |
| Model switch per conversation | **yes** | done in #35 | — | a chip on the status line; every model the local server has, plus the cloud catalog; no restart |
| Reasoning effort | **yes** | done in #35 | — | a second chip, shown only when the chosen model has efforts (DeepSeek's); not yet tried on the phone (no key) |
| Conversation history (list, reopen) | **yes** | done in #51 | — | the clock in the conversation's header: Origami's saved timelines, resumed over ACP |
| `/compact` | **yes** | done in #36 | — | the command menu in the box; dsh also compacts by itself near the limit |
| Plan mode (`/plan`, reviewed exit) | **yes** | done in #36 | — | the plan is reviewed on Origami's approval sheet (Approve / Keep planning) |
| Slash commands in general, skills menu | **yes** | done in #36 | — | `runtime/patches/patch-acp-commands.mjs`; `/goal` stays off with the goal tool; skills appear once there are any |
| Skills (`skill` tool) | partly | done in #51 | — | Settings → Skills lists and removes what dsh loads; the agent writes them; none ship |
| User instructions (global AGENTS.md) | **yes** | done in #51 | — | Settings → About you writes `$DSH_HOME/AGENTS.md` |
| Read aloud (TTS of replies) | **yes** | done in #52 | — | a speaker under each reply (the phone's speech engine); hidden on the GSI image, which has no engine |
| Schedules, background jobs | no | deliberate | L | tool-jobs off: needs a foreground service and Android's alarm rules; plugins have alarms instead |
| Goals, workflows, agent teams | no | deliberate | — | off to keep small and local models on task (profile) |
| Plugin market / plugin manager (dsh plugins) | no | deliberate | — | Origami's plugins are its own (the agent writes them); dsh's are host extensions |
| Session log export, message feedback, quotes | no | not wired | S | low value on a phone |
| Files sidebar, document preview, deliverables | partly | n/a | — | the agent presents what it makes (`present`, plugins) |
| Computer use, SSH execution hosts, worktrees, forge (GitHub) | no | n/a | — | desktop work |

## Order of work

1. **Photos** — done (#33). It also made the phone runtime able to store any image dsh is given
   (the sharp stand-in and the directory-sync patch), which the next items reuse.
2. **Model and reasoning effort per conversation** — done (#35): a chip on the status line, the
   options from `configOptions`, set with `session/set_config_option`; no runtime restart.
3. **Slash commands through ACP** — done (#36): one Kiln patch to dsh-acp (commands list → ACP
   `available_commands_update`; a prompt starting with `/name` → `CommandRuntime.execute`; dsh's
   user questions → `session/request_permission`), and a command menu in the box.
4. **Conversation list** — done (#51): Origami's saved timelines, reopened with resume.
