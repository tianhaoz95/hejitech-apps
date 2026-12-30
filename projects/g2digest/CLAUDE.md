# G2 Digest

A brief compiled ahead of time into glanceable cards for Even G2 glasses + R1 ring and audio for
headphones. Compile time (an agent, through MCP) does the research, writing, audio and validation;
runtime (the plugin) only plays a self-contained bundle. Layout: `README.md`. Why things are the way
they are: `docs/decisions.md` (read it before changing behaviour). Going live: `docs/DEPLOY.md`.

## Commands (from the repo root)

```sh
npm run test:g2digest            # core (render, every validator rule, brief, gestures) + plugin (Reader)
npm run typecheck:g2digest
npm run build:g2digest           # web (needs WEB_ALLOW_LOCAL=1 without production env) + glasses
node projects/g2digest/scripts/sync-guide.mjs          # after editing packages/core/guide/*.md
node projects/g2digest/scripts/check-no-topics.mjs     # PRD §13 grep test (CI)

# local stack: `supabase start` from the repo root (seed: reader@example.com / g2digest-dev)
echo "SUPABASE_SERVICE_ROLE_KEY=<local service key>" > projects/g2digest/services/web/.dev.vars
npm run dev:worker -w @g2digest/web                    # 127.0.0.1:8790, email sign-in for the seed account
node projects/g2digest/scripts/test-api.mjs            # integration (21 checks incl. OAuth, pairing, feed, delete)
projects/g2digest/scripts/make_admin.sh <email> [--local] [--revoke] | --list  # grant/revoke/list admins (docs/ADMIN.md)
npm run package -w @g2digest/glasses                   # build/g2digest.ehpk
npx evenhub-simulator --automation-port 9898 "http://127.0.0.1:8790/glasses/?pair=<code>"

# iOS companion app
swift test --package-path projects/g2digest/apps/ios/G2DigestKit
(cd projects/g2digest/apps/ios && xcodegen generate)
xcodebuild -project projects/g2digest/apps/ios/G2Digest.xcodeproj -scheme App -destination "generic/platform=iOS Simulator" CODE_SIGN_IDENTITY=- CODE_SIGNING_REQUIRED=NO build
```

iPhone Debug launch arguments for screenshots without taps: `-card N`, `-showHistory`, `-showBrief`,
`-showSettings`, `-showSignIn`, `-seedSignIn` (the local seed account), `-g2digest_view_mode Native|Edition|"G2 Glasses HUD"`; preferences such as `-g2digest_device_token g2d_dev_local_device -g2digest_server_url
http://127.0.0.1:8790` pair it with the local stack. App Store screenshots: publish the 2026-10-22
fixture locally, then `scripts/store_screenshots.sh g2digest`.

Local tokens from the seed: agent `g2a_dev_local_token`, glasses `g2d_dev_local_device`, feed
`g2f_dev_local_feed`.

## Architecture

- **One render function** (`core/src/render.ts`): bundle → frames, wrapped by the glasses' measured
  glyph widths (`core/src/font.ts`, 510 px lines, 9 lines in the bordered frame, footer pinned by
  `screenText`, `positionDots` for the right edge). The plugin, the web preview, the
  validator and the publish snapshot all use it; never format card text anywhere else.
- **One gesture state machine** (`core/src/player.ts`), driven by R1 events in the plugin and by
  on-screen buttons/keys in `<G2Preview>`, both through `plugin/src/reader.ts`.
- **Guide = form, brief = content.** `core/guide/card-authoring-guide.md` is served live by
  `get_card_authoring_guide`; bump `guide_version` in it when a rule changes (stale bundles are
  then refused), run `sync-guide.mjs`, and keep `validate.ts` and its per-rule tests in step. Topics
  live only in users' briefs: no topic, company or source names in code, guide or UI
  (`check-no-topics.mjs`).
- **Worker** (`services/web/src/worker`): `api.ts` (session / device token / pairing), `feed.ts`
  (podcast fallback), `mcp.ts` (six tools), `publish.ts` (validate + publish), `store.ts` (db,
  tokens, brief join). Service key only here. Clients read own rows via RLS; all writes go through
  the Worker.
- **iPhone app** (`apps/ios`): signs in with Apple or Google to the web app's account and does what
  the web app does (brief editor with a Swift port of `checkBrief`, build agents, tokens, feeds,
  pairing, delete), plus the Edition reader and new-edition notifications (`worker/push.ts`,
  `push_devices`; setup: `scripts/setup_push.sh`). Pairing with a code still reads editions only.
  Keep `BriefTests` and `checkBrief` in step with core's rules.
- **Plugin** (`packages/plugin`): `detectBridge()` (Even WebView handler, 5 s), two pages (the
  list of editions, the root page, where double tap exits; an edition's cards, opened at the first
  card: a bordered full-screen text container plus the position-dots container, double tap back to
  the list; the tour is the root page when there's nothing to read), contextual menu as a second route to the deep dive, bridge local storage for the
  token / last bundle / position / audio mode, Cache Storage for audio.

**Pro on every platform** (`docs/decisions.md`, 2026-11-16): `worker/billing.ts` (purchases from every store +
`pro_grants` → `proStatus()`, GET /api/pro, Stripe Checkout/portal/webhook, the 402 gate for the web, glasses and
MCP), `worker/appstore.ts` (App Store JWS + Server Notifications), `worker/pro-config.ts` (names, products, the
web's Pro page), web `src/pro.ts` (the Peek paywall over Stripe). The iPhone app's `ProStore` hands its
transactions to the account. Tests: `services/web/test/billing.test.ts`. Setup: `docs/DEPLOY.md`.

**Admin dashboard** (`docs/ADMIN.md`): `/admin/` (`admin/index.html`, `src/admin.ts`, `worker/admin.ts`,
`supabase/schemas/g2digest/admin.sql`) shows user growth, DAU/WAU/MAU, Pro monetization, editions, build
pipeline health, audio storage, reader signals, and surfaces. Access is strictly controlled by
`g2digest.admins` via `scripts/make_admin.sh` (never UI/API/MCP). `/api/me` and `/api/admin/*` run before
the Pro 402 gate.

## Pitfalls

- The Even SDK returns a bridge object in any browser: check `flutter_inappwebview` (as
  `detectBridge` does) before trusting it.
- `textContainerUpgrade` with just `content` replaces the whole text (verified in the simulator).
- Simulator screenshots are RGBA with the text in alpha: composite on black to look at them.
- List events leave out a click's `eventType` (0) and the first row's `currentSelectItemIndex`:
  treat both as missing-means-zero. `createStartUpPageContainer` works once; switch pages with
  `rebuildPageContainer`.
- Re-measure `font.ts` if the firmware font changes:
  `node .claude/skills/heji-even-hub-submit/measure-font/measure.mjs` (prints the widths as JSON).
- Local Worker builds must not load `.env.production` (production Supabase): `dev:worker` builds
  with `--mode development`.
- Pairing is throttled per client address (KV `pairfail:<ip>`): locally everything is "local", so
  repeated wrong codes block local pairing for 10 minutes; tests send their own `CF-Connecting-IP`.
- The simulator isn't faithful for BLE lag, font metrics or container limits: a layout change
  isn't done until it's checked on the glasses.
- Even Hub review rules the plugin must keep (`docs/decisions.md` §Even Hub readiness): double-tap
  with nothing playing calls `shutDownPageContainer(1)` (never `0`, never a custom dialog); the glasses
  never show a dead end (no edition → the tour); no links on the phone page. Listing kit:
  `docs/even-hub/`.
- **Dashboard Widget** (Even Hub widgets, CLI 0.3.1+, Even app 2.5.0+; added 2026-12-05): `apps/glasses/public/widget/` (`manifest.json`, `layout.json`, `fixture.json` for the offline preview) builds to `dist/widget/` and `evenhub pack` validates it. The Even app polls `GET /api/widget?key=` every 30 min and shows the latest published edition: title, card and alert counts, headlines (alerts first) and its TL;DR; `packages/core/src/widget.ts` writes every line (the widget can't compute) and `services/web/src/worker/widget.ts` serves it, always 200 with readable text. The Even app sends no headers, so the key is the SHA-256 of the device token, which the plugin saves as `g2digest:widget_key` (`packages/plugin/src/widgetkey.ts`) and the database already stores: a leaked key reads the widget and nothing else. Keep the storage key, the manifest's `source.localStorage` and the route in step. The simulator can't show widgets: check them with Even Hub → profile → Developer hub → Widget preview (`evenhub qr --url http://<lan-ip>:<port>/`).

## Releasing

`scripts/cut_release.sh g2digest --dry-run`, then for real. It bumps `apps/glasses/package.json`
(the plugin's version; `scripts/pack.mjs` stamps it into `app.json`) and publishes
`g2digest-v<version>`, whose workflow attaches the `.ehpk`, uploads it to Even Hub and promotes it to
Beta (secrets `EVENHUB_EMAIL` / `EVENHUB_PASSWORD`, see `docs/DEPLOY.md` §4). Review and publishing are in the portal.
The same release runs `g2digest-testflight.yml`: the iPhone app (`scripts/release_testflight.sh`) ships
the plugin's version, so the script refuses until `apps/ios/App/Sources/WhatsNewView.swift` describes it.
The Worker deploys on push to `main`.
