# HEJI projects monorepo

Several products live in `projects/<name>/` (`waypack`, `weehours`, `feedbackkit`, `voxbrief`, `meowtrix`, `contempo`, `toddlercam`, `tinytouch`, `g2digest`, `headway`, `fitloop`, `tether`, `tradeboard`, `icecap`, `hq`, `roarly`, `folio`, `nolid`, `flightplan`), sharing one
Supabase project (FeedbackKit keeps its own: `BACKEND=own`; Voxbrief, Meowtrix, ToddlerCam, TinyTouch, Roarly, nolid and Flightplan have none: `BACKEND=none`) (`supabase/`, read `supabase/README.md` before any schema change), npm workspaces and CI
plumbing. Layout and how to add a project: `README.md`. Keep each project self-contained; put
something at the root only when it is genuinely shared. Each project has its own `CLAUDE.md`
(`projects/<name>/CLAUDE.md`, loaded when you work there) for its commands, architecture and
decisions; keep this file about what they share. `AGENTS.md` files are symlinks to the `CLAUDE.md`
next to them, for Codex, Antigravity and other agents.

"Add a skill" always means a repo skill in `.claude/skills/heji-<name>/`, never a user-level one,
and every repo skill's name starts with `heji-`. Every skill, including any added later, also gets a
symlink `.agents/skills/heji-<name> -> ../../.claude/skills/heji-<name>` (`ln -s
../../.claude/skills/heji-<name> .agents/skills/heji-<name>`) so Codex, Antigravity, Gemini CLI,
Cursor and other agents can use it, and a mention in the `README.md` layout. Steps: the
`heji-new-skill` skill.

Sharing the Supabase project is temporary: a project moves to its own once its revenue pays for it,
and that must stay possible at any time. Never tie projects together: no references to another
project's code, packages, schema, bucket or CI settings, no shared sessions, and backend
coordinates only in the files a project lists in its `backend.env`. Products talk through public
APIs, never the database. Rules, checks (`check_isolation.mjs`, `graduation_check.sh`, run by
`supabase-ci.yml`) and the move itself: `supabase/GRADUATION.md`.

## HQ (the repo's autopilot)

This repo is managed by HQ (`projects/hq`). For proposals, approvals, scouting or releases on HQ's
behalf, read `.hq/HQ.md` (and the project's `.hq/HQ.md`) and use the HQ MCP tool `get_context`
first. "Do a sweep for HQ" means the HQ MCP tool `start_sweep`: follow what it returns (it can include
building approved cards in their own worktrees, reviews, verbs and health), then `finish_sweep`.
No CLI is needed for any of it. Never edit a `.hq/` folder without the owner's approval: it's HQ's
policy.

## Live status

https://tianhaoz95.github.io/hejitech-apps/live shows whether every product is up, checked every 5
minutes by `live-status.yml` (`scripts/status/probe.mjs`) from GitHub Actions, outside Cloudflare
(a G2 Digest bug once used up the account's 100k/day Worker requests and took every Worker down).
`scripts/status/targets.json` is the one list of production URLs (the CI page at `/status` reads it
too): add every new live Worker or site there, with its Worker script name. The probe writes no
commits (a push to any branch can start Workers Builds): history is JSON in the locked issue
labeled `status-data`, outages are `incident` issues that close on recovery, and `quota` issues
open at 70% of the daily request limit. Its Cloudflare token ("hejitech-apps live status
(analytics read)", Account Analytics Read only) is in `~/Credentials/cloudflare-analytics.env` and
the repo secrets `CLOUDFLARE_ANALYTICS_TOKEN` / `CLOUDFLARE_ACCOUNT_ID`.

## Testing on devices

Always prefer the connected physical device over a simulator/emulator when testing mobile apps
(an iPhone is usually attached: `xcrun devicectl list devices`; Android: `adb devices`). Use a
simulator only when no device is connected or the test can't run on one, and say so. Debug device
builds sign with the team's existing Apple Development identity via the App Store Connect API key
(`-allowProvisioningUpdates` with `-authenticationKey…`); never let signing mint a new certificate.
Android apps (build, the local stack over `adb reverse`, driving the phone, sign-in and FCM patterns):
the `heji-android-app` skill; putting one on Google Play: `heji-google-play`.

## Releases

Cut every release with `scripts/cut_release.sh <project>`. Don't improvise: no hand-made tags, no
`gh release create`, no running `tool/release_ios.sh` / `tool/release_mac.sh` in place of it.
The script keeps every surface on the same version and refuses to ship from a dirty, unpushed
or CI-red `main`.

```sh
scripts/cut_release.sh waypack --dry-run        # always look first (same for the others)
scripts/cut_release.sh waypack                  # next patch; or: minor | major | 1.4.0
scripts/cut_release.sh waypack minor --notes "…" --watch
```

Every iOS app's TestFlight workflow also runs weekly on Wednesday from `main` (staggered from
17:00 UTC): same version, new build number, so builds never expire and the delivery path is tested
end to end. A new iOS project's workflow gets the same `schedule:`.

Per-project settings are in `projects/<name>/release.env`. For Waypack it bumps
`projects/waypack/apps/mobile/pubspec.yaml`, pushes (Cloudflare deploys the Worker + site), and
publishes GitHub Release `waypack-v<version>` (legacy tags were `v<version>`), which runs
`waypack-testflight.yml` (iOS → TestFlight) and `waypack-mac-release.yml` (notarized `Waypack.dmg`
attached to the release, served at `/download/mac`). CI assigns build numbers. Only Waypack may
mark its releases "latest": installed Mac apps update from `releases/latest`. Setup, secrets and
recovery: `projects/waypack/docs/DEPLOY.md` §4b.

For Wee Hours it bumps `MARKETING_VERSION` in `projects/weehours/apps/ios/project.yml`, pushes
(Cloudflare deploys the site + MCP Worker), and publishes `weehours-v<version>`, which runs
`weehours-testflight.yml` with the same team-wide Apple signing secrets and
`weehours-glasses-release.yml` (the Even G2 plugin `.ehpk`, same version, attached to the release;
upload it to the Even Hub portal by hand) and `weehours-play-internal.yml` (the Android phone app and
its Wear OS app, same version, to Google Play's internal testing tracks: `internal` and
`wear:internal`). Setup: `projects/weehours/docs/DEPLOY.md`.

For Voxbrief it bumps `MARKETING_VERSION` in `projects/voxbrief/project.yml` (refusing until the
in-app What's New describes the version), and publishes `voxbrief-v<version>`, which runs
`voxbrief-testflight.yml` and `voxbrief-mac-release.yml` (notarized DMG on the release; the Mac
app finds it by listing `voxbrief-v` releases, not `releases/latest`). See
`projects/voxbrief/CLAUDE.md`.

For Meowtrix it releases `package.json`'s version (pass it: `scripts/cut_release.sh meowtrix 1.35.0`)
as `meowtrix-v<version>`, which runs `meowtrix-release.yml` (server tarballs) and
`meowtrix-mac-release.yml` (DMGs + Tauri updater). Both refresh the rolling prerelease
`meowtrix-latest`, the stable URLs installs and updaters read instead of `releases/latest`. See
`projects/meowtrix/CLAUDE.md`.

For Contempo it bumps `MARKETING_VERSION` in `projects/contempo/ios/project.yml` and publishes
`contempo-v<version>`, which runs `contempo-testflight.yml` (bundled model fetched in CI, same
team-wide signing secrets). Android goes to Play Console by hand. See `projects/contempo/CLAUDE.md`.

For ToddlerCam it bumps `MARKETING_VERSION` in `projects/toddlercam/project.yml` and publishes
`toddlercam-v<version>`, which runs `toddlercam-testflight.yml` (iPhone app with the watch app and
complications embedded, same team-wide signing secrets) and `toddlercam-play-internal.yml` (the Android
phone app and its Wear OS app, same version, to Google Play's internal testing tracks: `internal` and
`wear:internal`). See `projects/toddlercam/CLAUDE.md`.

For TinyTouch it bumps `MARKETING_VERSION` in `projects/tinytouch/ToddlerPlay.xcodeproj/project.pbxproj`
(written by its own `tools/generate_project.py`, no XcodeGen) and publishes `tinytouch-v<version>`,
which runs `tinytouch-testflight.yml` and `tinytouch-play-internal.yml` (the Android phone app and its
Wear OS app, same version, to Google Play's internal testing tracks: `internal` and `wear:internal`).
See `projects/tinytouch/CLAUDE.md`.

For G2 Digest it bumps the Even Hub plugin's version in `projects/g2digest/apps/glasses/package.json`
(stamped into `app.json` when packing) and publishes `g2digest-v<version>`, which runs
`g2digest-plugin-release.yml` (attaches the `.ehpk`, uploads it to Even Hub and promotes it to Beta;
submit for review in the portal) and `g2digest-testflight.yml` (the iPhone app, same version, refusing
until its in-app What's New describes it). Its
Worker (web app, API, MCP) deploys on push. See `projects/g2digest/CLAUDE.md`.

For Headway it bumps `MARKETING_VERSION` in `projects/headway/apps/ios/project.yml` (refusing until the
in-app What's New describes the version) and publishes `headway-v<version>`, which runs
`headway-testflight.yml` (iPhone app with its Watch app), `headway-glasses-release.yml` (the Even Hub plugin `.ehpk`, same version;
attaches the `.ehpk`, uploads it to Even Hub and promotes it to Beta; submit for review in the portal) and
`headway-play-internal.yml` (the Android app, same version, to Google Play's internal testing track). Its Worker (site, API, the
every-minute realtime + alert cron, MCP) deploys on push. See `projects/headway/CLAUDE.md`.

For FitLoop it bumps `MARKETING_VERSION` in `projects/fitloop/apps/ios/project.yml` (refusing until the
in-app What's New describes the version) and publishes `fitloop-v<version>`, which runs
`fitloop-testflight.yml` (iPhone app with its Watch app), `fitloop-glasses-release.yml` (the Even Hub
plugin `.ehpk`, same version; attaches the `.ehpk`, uploads it to Even Hub and promotes it to Beta;
submit for review in the portal) and `fitloop-play-internal.yml` (the Android app, same version, to
Google Play's internal testing track; new Play apps: the `heji-google-play` skill). Its Worker (web app, API,
MCP) deploys on push. See `projects/fitloop/CLAUDE.md`.

For Tether it bumps `MARKETING_VERSION` in `projects/tether/apps/ios/project.yml` (refusing until the
in-app What's New describes the version) and publishes `tether-v<version>`, which runs
`tether-testflight.yml`. Its Worker (web workspace, API, MCP) deploys on push. See `projects/tether/CLAUDE.md`.

For the Trading Plan Board it bumps `projects/tradeboard/apps/executor/package.json` and publishes
`tradeboard-v<version>`, which runs `tradeboard-executor-release.yml` (tests, bundles the local
executor and attaches `tradeboard-executor.mjs`, `install.sh` and `policy.example.json`; the owner's
machine updates with `bash install.sh <version>`), `tradeboard-mac-release.yml` (the Tradeboard Executor
Mac app with that executor inside: notarized DMG + Tauri updater on the release and the rolling
`tradeboard-latest`, which installed apps and `install.sh latest` read) and `tradeboard-testflight.yml` (the iPhone app, same
version, refusing until its in-app What's New describes it). Its Worker (portal, Board MCP, executor API, minute
cron) deploys on push. It handles real-money trading: never place a live order yourself. See
`projects/tradeboard/CLAUDE.md`.

For Polymath it releases `projects/polymath/apps/desktop/package.json`'s version as `polymath-v<version>`,
which runs `polymath-mac-release.yml` (signed & notarized Tauri macOS DMGs). Its Worker (site, docs, MCP)
deploys on push. See `projects/polymath/CLAUDE.md`.

For Icecap it bumps the Chrome extension's version in `projects/icecap/apps/extension/package.json` and
publishes `icecap-v<version>`, which runs `icecap-extension-release.yml` (attaches
`icecap-extension-<version>.zip` for the Chrome Web Store, uploaded by hand, and the `-sideload.zip`).
Its Worker (every page, API, Stripe webhook) deploys on push. See `projects/icecap/CLAUDE.md`.

For Roarly it bumps `MARKETING_VERSION` in `projects/roarly/apps/ios/project.yml` (refusing until the
in-app What's New describes the version) and publishes `roarly-v<version>`, which runs
`roarly-testflight.yml` (iPhone app with its Watch app; fetches the bundled model first). No backend.
See `projects/roarly/CLAUDE.md`.

For Folio it bumps `projects/folio/services/web/package.json` (also the MCP server's
`serverInfo.version`; refusing until the iPhone app's What's New describes the version) and publishes
`folio-v<version>`, which runs `folio-testflight.yml` (the iPhone app with its Share extension, same
version) and `folio-play-internal.yml` (the Android phone app and its Wear OS app, same version, to Google
Play's internal testing tracks: `internal` and `wear:internal`). Its Worker (site, artifact
workspace, sandboxed `/r/` rendering, API, MCP with an MCP Apps view) deploys on push. See
`projects/folio/CLAUDE.md`.

For nolid it bumps `MARKETING_VERSION` in `projects/nolid/apps/ios/project.yml` (the one version of the
iPhone app and the CLI binary; refusing until the in-app What's New describes the version) and publishes
`nolid-v<version>`, which runs `nolid-cli-release.yml` (the universal `nolid` binary, Developer ID signed
and notarized, attached as `nolid-<version>-macos.zip` + `.sha256` + `install.sh`; the curl installer at
`/hejitech-apps/nolid/install.sh` and `nolid update` take the newest `nolid-v` release) and
`nolid-testflight.yml`. No backend. See `projects/nolid/CLAUDE.md`.

For Flightplan it bumps `MARKETING_VERSION` in `projects/flightplan/apps/ios/project.yml` (refusing until the
in-app What's New describes the version) and publishes `flightplan-v<version>`, which runs
`flightplan-testflight.yml` (App Store Connect app "Flightplan: Agent Planner"). Its backend is self-hosted
(`services/server`, Node + SQLite or Docker), shipped from source. See `projects/flightplan/CLAUDE.md`.

For Kiln (Origami) it bumps `projects/kiln/package.json` (the Android app's versionName) and publishes
`kiln-v<version>`, which runs `kiln-play-internal.yml` (the Play edition, built with its runtime and
models, to Google Play's internal testing track). The system image is built and flashed from a Linux
host. See `projects/kiln/CLAUDE.md`.

For HQ it bumps `MARKETING_VERSION` in `projects/hq/apps/ios/project.yml` (refusing until the in-app
What's New describes the version) and publishes `hq-v<version>`, which runs `hq-testflight.yml`
(App Store Connect app "HQ: Repo Autopilot", same team-wide signing secrets) and
`hq-cli-release.yml` (the `hq` command, same version, published as `@hejitech/hq` to npm and
`@tianhaoz95/hq` to GitHub Packages). Its
Worker (portal, API, MCP, hourly scheduler) deploys on push. Releases
of every project can also be started from an HQ card (`.hq/bin/release` wraps this script; L3,
owner only). See `projects/hq/CLAUDE.md`.

## New App Store Connect apps

Steps and API client: the `heji-app-store-connect` skill. Create the app record yourself; don't hand it to the owner. Register the bundle ID and its
capabilities with the App Store Connect API, then create the record in App Store Connect (the API
can't create apps) through the Mac's signed-in Safari, then fill in the rest by API. Ask the owner
only if Apple wants a sign-in or 2FA code, or if the session has no computer-use or browser tools
(then do every other step and leave only the record to them). If the name is taken, don't ask: use
`<Name>: <short descriptor>` (e.g. "FitLoop: Workout Tracker"), at most 30 characters, and say
which name you used. Every new app also gets `tianhaozhou95@icloud.com` as a TestFlight tester,
with the invite sent (by API: add the tester to a beta group, then send the invitation).

## In-app purchases

Set up 2026-11-14 for Waypack, Headway, FitLoop and G2 Digest; the steps, `iap.mjs` and the lessons
are the `heji-app-store-iap` skill. What worked:
- Products by API with `iap.mjs` (idempotent, retries Apple's 429s): a yearly subscription with a
  1-week free trial (one introductory offer per territory) and a lifetime non-consumable, prices
  equalized in all 175 territories, the app itself set to Free. Products stay "Missing Metadata"
  until a review screenshot of the purchase screen is uploaded.
- An app that is only gated on iPhone checks Pro on the phone with StoreKit 2
  (`Transaction.currentEntitlements`): `ProStore.swift` + `ProViews.swift` in each app (gate,
  purchase screen with the 3.1.2 terms, Settings section), `-proUnlocked` for Debug screenshots.
  When Pro must also unlock a server (web, Mac, Android), the Worker verifies Apple's signed
  transactions itself like Waypack (DECISIONS #72), not with an SDK.
- New products take a while (minutes to hours) to load in the sandbox; show a Try Again state.
- The first in-app purchases are reviewed together with an app version: add them on their pages
  in the App Store Connect website (Add for Review), then the version and submit by API (skill §1).
  Headway, FitLoop and G2 Digest went in this way on 2026-11-14 (Waypack isn't submitted yet).
- Free Pro for an email address (testers, early adopters, the owner): `scripts/grant_pro.sh <project>
  <email> [--until YYYY-MM-DD] [--revoke] | --list` (skill §5). Waypack, Headway, FitLoop, G2 Digest.
- Pro on every platform (Headway, FitLoop, G2 Digest, 2026-11-16): one answer per account. Each Worker
  keeps `<project>.purchases` (App Store transactions verified against Apple's root, Stripe's signed
  webhook) and combines it with `pro_grants` in GET /api/pro (`worker/billing.ts`, `appstore.ts`,
  `pro-config.ts`; the same files in each project). The web sells Pro with Stripe Checkout (`node
  scripts/stripe_pro.mjs <project> [--live]` makes the product, prices and webhook) and the web, glasses
  and MCP get 402 without it; the iPhone apps gate on the phone and hand their transactions to the
  account. Headway's and FitLoop's Android apps sell Pro with Play Billing, verified by the Worker
  (`worker/play.ts`); both apps are free on Play.
- Owner's prices and model: memory, and each project's `docs/DEPLOY.md` price note.

## Common pitfalls

- **A green TestFlight upload isn't a build in TestFlight.** App Store Connect can accept an upload
  and reject the build minutes later while processing it; CI stays green and the build just never
  appears. Wee Hours lost 0.8.2–0.8.4 this way. Check the verdict with the App Store Connect API
  (`GET /v1/apps/{id}/buildUploads`: state `COMPLETE` or `FAILED` with Apple's errors), as
  `projects/weehours/scripts/asc_build_status.swift` does after every Wee Hours upload; the other
  projects' release scripts don't wait for it yet.
- **No "Apple" in App Intent strings.** Intent titles, descriptions, parameter names and App
  Shortcut phrases may not contain "Apple" (ITMS-90626, "Invalid Siri Support … cannot contain
  'apple'"), which rejects the whole build as above. Write "your watch", not "Apple Watch".
