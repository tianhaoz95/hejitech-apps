# HEJI projects monorepo

One public repo for several products. Each lives in `projects/<name>/` with its own Cloudflare
site/Worker, mobile and desktop apps, docs and release settings. They share one Supabase project,
one npm workspace and the CI plumbing.

| Project | What | README |
|---|---|---|
| Waypack | Offline trip bundles: MCP server + Worker site, Flutter app (iOS, Android, macOS) | [`projects/waypack`](projects/waypack/README.md) |
| Wee Hours | Hands-free newborn log: iPhone + watch app with on-device voice (Swift), Even G2 glasses app, site + MCP Worker | [`projects/weehours`](projects/weehours/README.md) |
| FeedbackKit | In-app feedback with a closed fix loop: SDKs (iOS/macOS/watchOS, Android, web, Flutter, React Native, desktop), dashboard, Portal apps, CLI + MCP. Own Supabase project (`BACKEND=own`) | [`projects/feedbackkit`](projects/feedbackkit/README.md) |
| Voxbrief | Voice memos on Apple Watch → clean Markdown notes on iPhone/Mac, transcribed and rewritten on the device (Swift, Whisper + Qwen3). No backend (`BACKEND=none`) | [`projects/voxbrief`](projects/voxbrief/README.md) |
| Meowtrix | Remote workspace for vibe engineering: self-hosted Node server (split panes of terminals, browsers, editor), macOS desktop apps (Tauri). No backend (`BACKEND=none`); standalone npm project with its own lockfile | [`projects/meowtrix`](projects/meowtrix/README.md) |
| Contempo | AI-native hour tracker for STR material-participation tests: Android + Wear OS (Kotlin), iOS + watchOS (Swift), web app + admin + API on its Worker. Moved off Firebase onto the shared Supabase project (schema `contempo`) | [`projects/contempo`](projects/contempo/README.md) |
| ToddlerCam | Dual-camera app for toddlers (front + rear at once, face-tracking masks, toddler lock) with an Apple Watch remote for the parent (Swift). Kids Category, no backend (`BACKEND=none`) | [`projects/toddlercam`](projects/toddlercam/README.md) |
| TinyTouch | Toddler lock + low-stimulation play on Apple Watch (touch shield, Digital Crown toys, 3-second parent hold) with an iPhone remote (Swift). Kids Category, no backend (`BACKEND=none`) | [`projects/tinytouch`](projects/tinytouch/README.md) |
| G2 Digest | A brief compiled ahead of time into glanceable cards for Even G2 glasses + R1 ring and pre-made audio: web app + brief editor + G2 preview, Even Hub plugin, MCP for the build agent (one Worker, TypeScript) | [`projects/g2digest`](projects/g2digest/README.md) |
| Headway | Caltrain status on Even G2 glasses + R1 ring and iPhone and Android alerts (delays, cancellations, leave now, before your stop): Even Hub plugin, iPhone app (Swift), Android + Wear OS apps (Kotlin), site + API + alert cron + MCP Worker (TypeScript) | [`projects/headway`](projects/headway/README.md) |
| FitLoop | The fitness and nutrition plan your own AI agent writes over MCP, followed and checked in on iPhone + Apple Watch (Swift), Android (Kotlin), the web and Even G2 glasses, with in-the-moment feedback back to the agent (one Worker, TypeScript) | [`projects/fitloop`](projects/fitloop/README.md) |
| Tether | Phone-to-monitor tiling split-pane desktop workspace with Browser (`web`), SSH-only Terminal (`ssh`), and Local + SFTP Files (`files`) for iOS (Swift/UIKit), Android (Kotlin/Compose), and Web + MCP Worker (TypeScript) | [`projects/tether`](projects/tether/README.md) |
| Folio | Artifacts every AI agent can share: Claude, Gemini, ChatGPT, Codex and any MCP client create, edit, suggest, comment on and review the same HTML artifacts, with attributed versions, sandboxed rendering and an MCP Apps inline view, plus an iPhone app to review from notifications; Web + MCP Worker (TypeScript), iOS (SwiftUI) | [`projects/folio`](projects/folio/README.md) |
| Roarly | Listens while a parent tells a story and adds the sounds at the right moment (lion roars, rain falls), with tap-to-play suggestions; iPhone + Apple Watch, fully on-device (Swift/SwiftUI, SpeechAnalyzer, MLX) | [`projects/roarly`](projects/roarly/README.md) |
| nolid | Keeps a Mac awake with the lid closed while builds and AI agents work, then lets it sleep: one Swift binary (CLI, root daemon, MCP server, Claude Code hooks, Bluetooth phone link) + an iPhone app with watch alerts and a Live Activity. No backend (`BACKEND=none`) | [`projects/nolid`](projects/nolid/README.md) |
| Flightplan | A to-do list and calendar for working with AI agents: you enter what's yours, agents book focus, review and launch time around it within your weekly routine and a daily cap, and finished runs land for review. A self-hosted server (TypeScript, no dependencies, SQLite, MCP) + an iPhone app (SwiftUI). No hosted backend (`BACKEND=none`) | [`projects/flightplan`](projects/flightplan/README.md) |
| Kiln | A phone with no apps: an agent console as the home screen runs DeepSeek Harness on the phone, uses its hardware through a capability broker that asks first, and builds what you want again as tested, approved plugins (web surfaces); phase 2 is an AOSP product with Kiln as the system. Android (Kotlin/Compose) + AOSP device tree. No backend (`BACKEND=none`) | [`projects/kiln`](projects/kiln/README.md) |
| Trading Plan Board | Dated, collaborative trade plans: hosted agents debate over MCP, only the owner approves (portal, Google/Apple + TOTP), a local executor validates, re-quotes, sanity-checks with a local model and places through the official Robinhood MCP. One Worker + a Node executor (TypeScript) | [`projects/tradeboard`](projects/tradeboard/README.md) |
| Polymath | Agent-native interactive course player & extensible learning runtime: desktop app (Tauri v2), course component SDK, managed agent workspace authoring, and MCP server | [`projects/polymath`](projects/polymath/README.md) |
| Icecap | Real estate deal analysis as you browse: Chrome extension (Redfin, Zillow, Realtor.com) with on-device AI, web dashboard for saved deals, Pro through Stripe. One Worker (TypeScript, React). Moved off Firebase onto the shared Supabase project (schema `icecap`) | [`projects/icecap`](projects/icecap/README.md) |
| HQ | The repo's autopilot "CEO": scheduled agents propose maintenance, reliability and performance work as evidence-backed cards; the owner approves in a web portal or iPhone app; executors build, a second agent reviews. Portable to any repo with `.hq/` folders. One Worker (D1) + the `hq` CLI/runner (TypeScript) + SwiftUI app | [`projects/hq`](projects/hq/README.md) |
| Viceport | GTA6 / Vice City-inspired Three.js 3D interactive personal portfolio for Tianhao Zhou: drivable neon island, on-foot mode, stunt ramps, AI traffic, procedural synthwave radio, fast-travel phone, and 1-click Classic View. Static Worker (`BACKEND=none`) | [`projects/viceport`](projects/viceport/README.md) |

## Layout
```
projects/<name>/        everything one product owns (apps, services, packages, site, docs)
  release.env           how scripts/cut_release.sh releases it
  review.env            its App Review demo account (scripts/review_account.sh, skill heji-review-account)
  .hq/                  what HQ may do for it: HQ.md (tier ceiling, verbs, guidance) + bin/ verbs (health, verify, release)
.hq/                    HQ's repo-wide policy (HQ.md) and lib/ helpers the project verbs use (projects/hq)
supabase/               the shared Supabase project: config, schemas/<name>/, one migrations/ history
scripts/cut_release.sh  releases one project: scripts/cut_release.sh <name> [patch|minor|major|x.y.z]
scripts/review_account.sh <name>   App Review demo account: Worker secrets, live check, App Store Connect (asc_review_details.mjs)
scripts/db_migration.sh new migration for one project; check_supabase.mjs keeps projects apart
scripts/check_isolation.mjs, graduation_check.sh   each project can leave for its own Supabase (supabase/GRADUATION.md)
scripts/status/          live status probe (live-status.yml, every 5 min, outside Cloudflare): targets.json lists every production URL; /live on the site
branding/               marketing for every product: promo-videos/ (one Remotion project, media git-ignored; branding/README.md)
pages/                  the GitHub Pages site for every app (npm run pages:dev); project docs come from projects/<name>/docs
.claude/skills/         agent skills: heji-new-project, heji-migrate-project, heji-candidate-review, heji-fix-ci, heji-new-skill, heji-archive-reports, heji-build-next, heji-even-hub-submit, heji-update-toolchain, heji-report, heji-review-account, heji-app-store-connect, heji-app-store-iap, heji-google-play, heji-android-app, heji-remotion, heji-promo-video, heji-demo-video, heji-google-flow, heji-youtube-studio-upload, heji-machine-setup (.agents/skills/ links them for Codex, Antigravity, Gemini CLI, Cursor…)
.github/workflows/      <name>-*.yml per project
.github/actions/        apple-signing, evenhub-login (shared), <name>-toolchain
package.json            npm workspaces: projects/*/packages/*, projects/*/services/*, projects/*/apps/*
tsconfig.base.json      shared TypeScript settings
```

```sh
npm install                 # every project's workspaces
supabase start              # shared local stack (ports 554xx)
npm run build:waypack       # per-project scripts: build:<name>, test:<name>, typecheck:<name> (waypack, weehours, g2digest, headway, fitloop, tether, tradeboard, hq, icecap, folio)
```

## Adding a project
1. **Code** in `projects/<name>/`: Node packages under `packages/` or `services/`, apps under `apps/`
   (any of them with a `package.json` is picked up by the workspaces; name them `@<name>/…`). Add `build:`/`test:`/`typecheck:<name>`
   scripts to the root `package.json`.
2. **Backend:** `projects/<name>/backend.env` (copy Wee Hours'): which Supabase project it uses and
   the only files allowed to contain its coordinates. Projects share the HEJI project until they
   graduate to their own; keep that possible ([`supabase/GRADUATION.md`](supabase/GRADUATION.md)).
   **Database:** its own Postgres schema (named after the project, so the folder name must be a
   valid identifier) and Storage bucket. Tables go in `supabase/schemas/<name>/`; generate
   migrations with `scripts/db_migration.sh <name> <what>`. Read [`supabase/README.md`](supabase/README.md)
   first: users, auth settings, the service key and the plan's quota are shared (that's the point).
   Wee Hours is the worked example of a non-legacy project.
3. **CI:** `.github/workflows/<name>-ci.yml` with `paths:` covering `projects/<name>/**` and the
   shared root files (copy `waypack-ci.yml`). Release workflows trigger on `release: published`
   and must skip other projects' tags: `if: startsWith(github.event.release.tag_name, '<name>-v')`.
   Name its GitHub variables and secrets `<NAME>_…` (only the Apple team signing secrets are shared).
4. **Docs:** `projects/<name>/docs/` with an `index.md` (and optionally `pages.json` for the
   sidebar) appears on the site as `/<name>/`; add a card for the app to `pages/index.md`.
5. **Releases:** `projects/<name>/release.env` (copy Waypack's) with `TAG_PREFIX="<name>-v"` and
   `LATEST=false`. Waypack owns the repo's "latest" release: its installed Mac apps update from
   `releases/latest`.
6. **Cloudflare:** a Workers Builds project per Worker, root directory = repo root, deploy command
   `cd projects/<name>/services/<worker> && npm run deploy`, build watch paths `projects/<name>/*`.
7. **Apple/Google:** per-app bundle IDs under `com.hejitech.*`; signing secrets in `apple-signing`
   are team-wide and reusable.
