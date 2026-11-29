# Agents

nolid keeps the Mac awake while an agent works and lets it sleep after it stops. It needs the daemon
(`nolid install`, once).

## Claude Code

```sh
nolid setup claude
```

adds four hooks to `~/.claude/settings.json` (your other settings and hooks stay; a backup is kept)
and registers the MCP server:

| Hook | What nolid does |
|---|---|
| `UserPromptSubmit` | opens a job for the session ("myrepo: fix the flaky test"), tied to Claude's process |
| `Stop` | finishes it: "Done" on your phone and watch, and the idle time starts |
| `Notification` | "Claude needs you" on your phone and watch |
| `SessionEnd` | ends the job quietly |

## Any MCP agent

```sh
claude mcp add --scope user nolid -- nolid mcp      # or your agent's equivalent: command "nolid", args ["mcp"]
```

| Tool | Use |
|---|---|
| `start_job(title, detail?, max_minutes?, idle_minutes?, lease_minutes?)` | before long work; returns `job_id` |
| `update_job(job_id, message?, progress?)` | progress, also renews the lease |
| `finish_job(job_id, status, summary?)` | `succeeded`, `failed` or `cancelled`; the owner gets the summary |
| `notify(title, body?, level?, job_id?)` | `needs_input` when blocked on the owner |
| `status()` | awake or not, jobs, battery, lid, heat |

Jobs opened over MCP end when the MCP server exits (the agent quit) or when no nolid tool is called
for the lease (60 minutes).

## Scripts and other agents

```sh
id=$(nolid job start "render the video" --for 2h)
nolid job update "$id" --message "pass 2 of 3" --progress 0.66
nolid job finish "$id" --summary "render.mp4 ready"        # or --failed
nolid notify "Need a decision on the release notes" --level needs_input
```
