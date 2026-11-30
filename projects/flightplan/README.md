# Flightplan

A to-do list and calendar for working alongside AI agents. You enter only what's yours (meetings,
your own work, life). Agents plan the rest of your time around it: they book focus, review and
launch blocks inside your weekly routine and a daily cap you set. When a run finishes, it lands in
your review queue with a decision to make, a recommendation and an honest estimate of the review
time.

- **iPhone app** (`apps/ios`, SwiftUI). Its tabs are Today, Calendar (Day / Week / Month), Review
  and Plan. Your entries are solid, agent-placed blocks are dashed, and agent runs are a thin rail
  beside the day.
- **Try the demo** on the app's first screen: a sample day that runs inside the app, no server needed.
- **Self-hosted server** (`services/server`, TypeScript, no dependencies). It serves the phone's API
  and the MCP server agents use, and stores everything in one SQLite file.

```sh
cd projects/flightplan/services/server
node src/main.ts serve                 # prints a pairing code on first start
node src/main.ts agent add "Claude Code"  # a token + the `claude mcp add …` line
docker compose up -d                   # or run it in Docker
```

**Spaces.** Each server is a space: your personal one, or one your company runs. The phone can
show them side by side or switch between them. A company space can ask to appear only as busy time,
or not at all, next to your other spaces.

Developer notes: [`CLAUDE.md`](CLAUDE.md). Docs: https://tianhaoz95.github.io/hejitech-apps/flightplan/
