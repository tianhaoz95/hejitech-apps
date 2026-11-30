# Connect an agent

Every agent gets its own token, so everything it adds to your calendar carries its name. To make
one, go to **Settings → your space → Connect an agent** in the app, or run
`node src/main.ts agent add "Claude Code"` on the server.

## Claude Code

```sh
claude mcp add --transport http flightplan https://<your-server>/mcp --header "Authorization: Bearer fpa_…"
```

Then try:

- `/mcp__flightplan__weekly_routine` to talk your week through. The agent proposes a routine, and you accept it in the app's Plan tab.
- `/mcp__flightplan__plan_day` to plan today's focus, review and launch blocks around your calendar.

Optional hooks show a run as *waiting* when Claude needs you, without spending any tokens. The app
shows them when you create the token. They are three `curl` commands that post the hook's input to
`/hooks/claude-code`. Pass your session id as `session_ref` when you call `register_run`.

## The tools

| Tool | What it does |
|---|---|
| `get_free_time` | Your busy time (never what it is), placed blocks, routine windows, free gaps, the cap, the review queue, and the calendar `version` |
| `propose_plan` | One day's focus / review / launch blocks; atomic, checked against your entries, routine, quiet hours and cap. The first plan of a day waits for your tap |
| `move_block` | Move one agent-placed block (never your entries) |
| `register_run`, `heartbeat` | Show long work in an agent lane; `health: waiting` is status only |
| `land`, `get_decision` | Hand over finished work for a decision; read your answer |
| `create_task`, `pull_task` | Propose follow-ups; pull tasks you marked *agent may start* |
| `get_routine`, `propose_routine` | Read and propose your weekly routine |
| `withdraw` | Take back a run, landing, block or task |

Mid-run questions belong in the agent's own app, which already notifies you. Flightplan only
records that a run is waiting.
