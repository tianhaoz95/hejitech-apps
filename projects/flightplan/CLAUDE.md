# Flightplan

A calendar for working with agents. The owner enters their own commitments, and agents plan the
remaining time (focus, review and launch blocks) inside a weekly routine and a daily cap. Finished
agent work becomes landings to review. Design record:
`reports/2026-11-30-agent-planner-ui/` (candidate 11, "Native + Calendar tab", is the chosen UI;
`site/mcp-schema.md` is the schema the server implements, plus routines). Decisions:
`docs/decisions.md`.

## Layout

```
services/server/          @flightplan/server: self-hosted backend, TypeScript, zero dependencies
  src/core/               runtime-agnostic: types, time (IANA zones via Intl), service (all rules),
                          mcp (Streamable HTTP JSON-RPC), http (fetch-style router), store (port + MemoryStore), demo
  src/node/               Node adapters: sqlite-store (node:sqlite), server (node:http)
  src/main.ts             CLI: serve | pair [--ttl] | agent add | user add/list | demo
  test/                   node --test: full flows on both stores, the HTTP server
  Dockerfile compose.yaml
apps/ios/                 XcodeGen project (Flightplan.xcodeproj is generated, git-ignored)
  App/Sources/Model       API client, AppModel (spaces, merge, actions), Keychain, CalendarSync (EventKit), Notifier,
                          DemoServer ("Try the demo": the server's API in-process via a URLProtocol on demo.flightplan.invalid)
  App/Sources/Views       Today, Calendar (Day/Week/Month grids), Review, Plan, Routine, Spaces, Settings
scripts/                  release_testflight.sh, asc_build_status.swift, make_icon.swift
docs/                     GitHub Pages docs (/flightplan/)
```

## Commands

```sh
cd projects/flightplan/services/server
npm test                                   # node --test (Node 22.18+ runs .ts directly)
npm run typecheck                          # tsc (uses the repo's TypeScript)
FLIGHTPLAN_DB=./data/dev.db node src/main.ts demo            # the sample day (mockups' data)
FLIGHTPLAN_DB=./data/dev.db FLIGHTPLAN_HOST=0.0.0.0 node src/main.ts serve
node src/main.ts pair --ttl 120            # pairing code for a phone (default 15 min)
node src/main.ts agent add "Claude Code"   # agent token + `claude mcp add` + hooks JSON

cd projects/flightplan/apps/ios && xcodegen generate
# Device (preferred): sign with the team's Apple Development identity via the ASC key.
xcodebuild -project Flightplan.xcodeproj -scheme Flightplan -destination "id=<udid>" -derivedDataPath build/dd-device \
  -allowProvisioningUpdates -authenticationKeyPath "$FA_KEY_LOCATION" -authenticationKeyID "$FA_ASC_KEY_ID" \
  -authenticationKeyIssuerID "$FA_ASC_ISSUER_ID" build
xcrun devicectl device process launch --device <udid> com.hejitech.flightplan -- -fpServer http://<mac-lan-ip>:8790 -fpCode <code>
```

Debug launch arguments: `-fpDemo YES` (add the demo space), `-fpNoPrompts YES` (no notification prompt, for
screenshots), `-fpServer URL -fpCode CODE` (pair on launch, or prefill Add space),
`-fpTab today|calendar|review|plan`, `-fpCalMode day|week|month`, `-fpOpen spaces|settings`.
Deep link: `flightplan://pair?server=…&code=…` (the CLI prints it).

## Architecture

- **One space per server, one user per person.** A server can hold several users (a company
  instance), but each user's records are separate. Spaces meet only on the phone (`AppModel.calItems`
  merges them). A server's display policy (`FLIGHTPLAN_DISPLAY_POLICY`: `side_by_side` | `busy` |
  `separate`) decides how it shows in "All". A locked space (Face ID) shows as busy until unlocked.
- **Tokens.** The phone gets a device token (`fpd_…`) by trading a one-time pairing code. Each agent
  gets its own token (`fpa_…`), made in the app (Settings → space → Connect an agent) or by the CLI.
  Only SHA-256 hashes are stored. Provenance (whose name is on a block, landing or run) comes from
  the token.
- **Entries vs blocks.** Entries are the owner's (solid, never moved by agents). Agents see entries
  only as busy time, never their titles. Blocks are agent-placed (dashed) and only come from
  `propose_plan` / `move_block`.
- **Planning rules** (`service.ts` `check`): blocks fall within the day, inside `day_start`…`quiet_start`
  (launch blocks of 15 minutes or less may run until 23:00), don't overlap busy entries or protected
  routine windows (`life`, `no_agents`), and stay under `daily_cap_min`. A plan is atomic and replaces
  the day's agent blocks. Plans use optimistic concurrency on the calendar `version` (`based_on`). The
  first plan of the day is a draft, and later ones apply at once and are undoable.
- **Routine.** It is agreed with an agent in conversation (the MCP prompt `weekly_routine`), arrives as
  a draft through `propose_routine`, and the owner accepts it in the app. Owner edits from the app
  apply directly.
- **Calibration.** The phone times a deep review (start-review → decide). The agent's factor moves by
  an EMA (exponential moving average) and multiplies its later deep estimates (`calibrated_min`).
- **No mid-run interruptions.** `health: waiting` is status only. Claude Code hooks POST their stdin
  to `/hooks/claude-code` (matched by `session_ref`), so marking a run waiting spends no tokens.
- **Push.** None yet (self-hosted servers have no APNs keys). The app refreshes on foreground and by
  BGAppRefresh, and schedules local notifications before agent blocks and for new landings. The
  planned hosted push relay is in docs/decisions.md.
- **Portability.** Everything in `src/core` uses only Web APIs (fetch Request/Response, Web Crypto,
  Intl). Hosting on Workers or Supabase means writing a `Store` (D1 or Postgres) and exporting
  `handle(fp, request)`. The `transaction()` contract needs a batch or serializable equivalent there.

## Demo space

`DemoServer.swift` answers the app's own API in memory (a sample day like `services/server/src/core/demo.ts`,
reset on every launch). It's how App Review and curious users try the app without a server, so keep it in step
with the server: a new app endpoint needs a demo case too, or the demo answers "isn't available in the demo".
Store screenshots: `-fpNoPrompts YES` plus the demo server (`node src/main.ts demo`) on a 6.9" simulator, saved in
`apps/ios/AppStore/screenshots/iphone-6.9/` (uploaded with `asc.mjs upload-screenshots … APP_IPHONE_67`).

## Pitfalls

- The iPhone app needs **local network permission** to reach a LAN server. The first launch on a
  device shows the prompt, and pairing fails until it's allowed. Simulators don't ask.
- Unsigned simulator builds can't use the Keychain, so the token is lost. Build for the simulator with
  the team signing (as above, simulator destination) rather than `CODE_SIGNING_ALLOWED=NO`.
- ATS: only local networking is allowed over http (`NSAllowsLocalNetworking`). Off the LAN, put the
  server behind HTTPS (Tailscale Serve, Caddy, Cloudflare Tunnel).
- Node runs the TypeScript by type stripping: use erasable syntax only (no enums, parameter
  properties or namespaces) and `.ts` import extensions. `tsconfig` enforces this.
- iOS 26 squeezes leading toolbar text into a bubble, so put the date in `navigationSubtitle` (see
  `TodayView`).

## Releasing

`scripts/cut_release.sh flightplan --dry-run`, then `scripts/cut_release.sh flightplan`. It bumps
`MARKETING_VERSION` in `apps/ios/project.yml` and refuses until What's New
(`SettingsView.swift` `WhatsNewView`) describes the version. The `flightplan-v<version>` release runs
`flightplan-testflight.yml` (also weekly, Wednesdays 21:15 UTC). App Store Connect app: "Flightplan: Agent
Planner" (id 6841153694; plain "Flightplan" was taken), internal TestFlight group "Team". The
server ships from source / Docker.
