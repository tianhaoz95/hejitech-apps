# Headway

Caltrain status on Apple Watch, Even G2 glasses + R1 ring, with iPhone alerts. A Worker merges Caltrain's
timetable (compiled in) with 511.org's live feed into boards for the glasses, the iPhone app, the
web page and an MCP server, and its every-minute cron pushes alerts through APNs (iPhone) and FCM (Android). Layout:
`README.md`. Why things are the way they are: `docs/decisions.md` (read it before changing
behaviour). Going live: `docs/DEPLOY.md`. Read the root `CLAUDE.md` too.

## Commands (from the repo root)

```sh
npm run test:headway && npm run typecheck:headway      # core (timetable, live merge, alerts, glasses, GTFS-RT) + plugin
npm run build:headway                                  # web (WEB_ALLOW_LOCAL=1 without production env) + glasses
node projects/headway/scripts/build-timetable.mjs      # new Caltrain timetable → packages/core/src/timetable.gen.json
node projects/headway/scripts/build-weather-grid.mjs   # stations → NWS forecast cells + alert zones → packages/core/src/weathergrid.gen.json

# local stack: `supabase start` from the repo root (seed: rider@example.com / headway-dev)
echo "SUPABASE_SERVICE_ROLE_KEY=<local service key>" > projects/headway/services/web/.dev.vars
npm run dev:worker -w @headway/web                     # 127.0.0.1:8792 (+ TRANSIT_511_API_KEY in .dev.vars for live data)
curl "http://127.0.0.1:8792/cdn-cgi/handler/scheduled?cron=*+*+*+*+*"   # run the cron once
curl -X PUT 127.0.0.1:8792/api/dev/clock -d '{"at":"2026-11-09T07:40:00-08:00"}'   # local only: pretend it's then ({"at":null} resets)
node projects/headway/scripts/test-api.mjs             # integration (28 checks: boards, weather, assistant settings, on-train, commute done, pairing, push, family, MCP/OAuth, RLS)
projects/headway/scripts/glasses-sim.sh [--e2e]        # the plugin in the Even Hub simulator, paired to the seed rider
projects/headway/scripts/make_admin.sh <email> [--local] [--revoke] | --list   # grant/revoke/list admins (docs/ADMIN.md)
npm run package -w @headway/glasses                    # apps/glasses/build/headway.ehpk (version = MARKETING_VERSION)

cd projects/headway/apps/ios/HeadwayKit && swift test  # models, API client, sign-in helpers
cd projects/headway/apps/ios && xcodegen generate      # Headway.xcodeproj is generated and git-ignored
xcodebuild -project Headway.xcodeproj -scheme App -destination 'generic/platform=iOS Simulator' -derivedDataPath .derived CODE_SIGN_IDENTITY=- build

# Android & Wear OS apps
./projects/headway/apps/android/gradlew -p projects/headway/apps/android :core:test          # shared Kotlin models, clock & sync
./projects/headway/apps/android/gradlew -p projects/headway/apps/android :app:assembleDebug   # Android mobile app (Compose Material 3)
./projects/headway/apps/android/gradlew -p projects/headway/apps/android :wear:assembleDebug  # Wear OS watch app (Wear Compose + Tile + Complication)
```

Local tokens from the seed: glasses `hwd_dev_local_device`, assistant `hwa_dev_local_token` (MCP at
`http://127.0.0.1:8792/mcp`). App Review demo accounts: locally `review@example.com` /
`headway-review-dev` and, never Pro, `review-free@example.com` / `headway-review-free-dev` (wrangler.jsonc
vars); production via `scripts/review_account.sh headway` (`review.env`, skill heji-review-account).
App Review asked for an account without a subscription (2026-12-07), so App Store Connect gets the
no-Pro one (`appreview+headway-free@`, its purchases cleared on every sign-in) and the notes name
the Pro one (`appreview+headway@`, a Pro grant). iPhone launch arguments (Debug): `-autoSignIn` (seed rider on the local
stack), `-reviewSignIn` (the App Review sign-in path), `-screen trains|commute|family|settings`, `-weatherTheme rain` (any core `WeatherTheme`: force the backdrop), `-production` (Debug build against production).

## Architecture

- **`@headway/core` is the one engine** (`packages/core/src`): `schedule.ts` (timetable → departures,
  live predictions, boards, the commute leg for now, a train's progress), `alerts.ts` (which
  notifications are due and which are priority, pure), `ontrain.ts` (which train a phone's fixes are riding,
  the in-train card), `family.ts` (family groups: who sees what, follows, which family notifications are due), `glasses.ts` (screens laid out in pixels by `font.ts`'s measured
  glyph widths, 9 lines in a bordered frame, and the R1 `Navigator`), `gtfsrt.ts` (protobuf
  reader), `settings.ts` (defaults + `checkSettings`), `agent.ts` (what an assistant may change: a commute-only
  patch checked by `checkSettings`, and the before/after in words), `weather.ts` (station weather from the National Weather
  Service: what to fetch when, NWS JSON → hours and alerts, every station's report, a board's weather at both ends and its backdrop `theme`). Change behaviour there, with a test; never
  format glasses text elsewhere.
- **Worker** (`services/web/src/worker`): `api.ts` (public boards, session / glasses token, pairing,
  push registration), `review.ts` (App Review's demo account: `/api/review-sign-in` checks the
  Worker's REVIEW_* secrets, resets the account to a demo commute and mints a Supabase session; no
  email sign-in for people), `cron.ts` + `realtime.ts` (511 → `headway.realtime` snapshot, alert engine →
  `push.ts`: APNs for iPhones, FCM's HTTP v1 API for Android phones; a `push_devices` row has one token or the other), `family.ts` (`/api/family/*` and the cron's family pass: notifications and
  followed-train Live Activities, update tokens `follow:<sharer>:<trip>`), `weather.ts` (the cron fetches NWS forecasts, a batch of
  cells a minute, each every two hours, alerts every 30 minutes, into one KV value; `/api/weather` and every board read it), `agent.ts` (assistants changing the commute: the rider's
  switch `headway.agent_access`, off by default and reachable only from their own session, never MCP; every change in
  `headway.agent_changes` with before/after, a push to their phones and undo), `mcp.ts` (eleven tools: `get_settings`
  always, `update_commute` only with the switch on), `store.ts`. Service key only here; clients read their own
  rows through RLS and every write goes through the Worker.
- **Plugin** (`apps/glasses/src`): `app.ts` (HeadwayApp: board sources, offline timetable, tracking,
  pairing; tested with fakes) and `main.ts` (bridge, one full-screen text container, R1 events, the
  phone page). Production API only (`https://headway.hejitech.workers.dev`, its one whitelist entry).
- **iPhone app** (`apps/ios`): `HeadwayKit` (Codable mirrors of core's JSON, the Worker client,
  Supabase sign-in without an SDK) and `App/Sources` (`AppModel` drives `phase`; `route()` ends every
  sign-in path). Release builds use production, Debug the local stack. Tabs: Trains (board, flip,
  pick, swipe to track; the ride's weather as an animated backdrop and a from → to chip, `WeatherBackdrop.swift`), Commute (legs, alerts), Family (group, shares, follows, status, invites), Settings (alerts, on-train mode, location estimate, Even G2 glasses pairing, Assistants: the "let assistants change my commute" switch and their changes with Undo, account, What's New, delete data). Keeps the Watch in step via `WatchLink`.
  `Intents/` (shared by the iPhone and watch apps; each target's `IntentHost.swift` supplies the signed-in client):
  Siri / Shortcuts / Spotlight actions Next Train, Track My Next Train, Where's My Train and Stop Tracking, with
  App Shortcuts phrases ("When's my next train in Headway"); what Siri says is HeadwayKit's `SiriSpeech` (tested).
  `StationEntity` lives there too (the widget uses it). On iPhone they need Pro like the app; on the watch they use
  the session the phone shared.
  `Widgets/`: the Home/Lock Screen "Next trains" widget (stations picked in its App Intent, public board, no
  App Group), the tracked-train Live Activity and the "next trains" board Live Activity (pinned from the Trains
  tab; the cron pushes it via update tokens whose `trip_id` is `board:<from>><to>`).
- **Apple Watch app** (`apps/ios/Watch`): Companion watchOS app with glanceable departure board, live delays, countdowns, direction flip, express filtering, and train progress tracking synced with the iPhone app via WatchConnectivity and able to refresh directly.
- **Android app** (`apps/android/app`): Native Jetpack Compose Material 3 phone app, kept at parity with the iPhone app (what has no counterpart: Live Activities and pinning to the Lock Screen, the Home Screen widget, Sign in with Apple). `HeadwayViewModel` mirrors `AppModel` (`Phase`; `route()` ends every sign-in path); `SessionStore` keeps the session encrypted (Keystore) and `AppBackend.client()` gives services a signed-in client. Sign-in: Google in a browser tab with PKCE back to `headway://login-callback`, or email for issued accounts (`/api/review-sign-in`). Tabs: Trains (leave-by card, tip, badges, sort, flip, pick stations, track, share live ETA, on-train and commute-done cards; weather backdrop and chip, `WeatherBackdrop.kt`), Commute (both legs in full, alert days, every alert), Family (group, shares, follows, status, invites), Settings (alerts, on-train mode, location estimate, Even G2 glasses pairing, Assistants switch and changes with Undo, account, What's New, delete data). Skill: `heji-android-app`. Keeps paired Wear OS watches in step via Google Play Services Wearable Data Layer (`/headway/sync_state`). Alerts arrive through FCM (`PushService`; token registered at sign-in with `POST /api/push {platform: "android"}`; Firebase is configured by `res/values/firebase.xml`, no google-services plugin). Debug builds default to production and can switch to the local stack (Settings › Developer, or the sign-in screen); `adb shell am start -n com.hejitech.headway/.app.MainActivity --ez autoSignIn true` switches and signs the seed rider in, `--es screen commute` opens a tab, `--es weatherTheme storm` forces the backdrop (a phone on USB needs `adb reverse tcp:8792 tcp:8792; adb reverse tcp:55421 tcp:55421`). On the local stack the app follows the Worker's demo clock (`Clock.offsetMs`).
- **Wear OS app** (`apps/android/wear`): Companion smartwatch app built with Wear Compose. Features live wrist departure board, one-tap trip tracking, a glanceable Wear OS Tile (`HeadwayBoardTileService`) on the watch carousel, and a watch face complication (`NextTrainComplicationService`) for departure countdowns.
- **Android Core library** (`apps/android/core`): Shared Kotlin data models, Caltrain station index, Pacific time conversions (`Clock`), coroutine HTTP API client (`HeadwayApiClient`), and Wearable Data Layer message serialization (`WatchSyncState`).

**Pro on every platform** (`docs/decisions.md`, 2026-11-16): `worker/billing.ts` (purchases from every store +
`pro_grants` → `proStatus()`, GET /api/pro, Stripe Checkout/portal/webhook, the 402 gate for the web, glasses and
MCP), `worker/appstore.ts` (App Store JWS + Server Notifications), `worker/play.ts` (Google Play purchases), `worker/pro-config.ts` (names, products, the
web's Pro page), web `src/pro.ts` (the Peek paywall over Stripe). The iPhone app's `ProStore` hands its
transactions to the account; the Android app sells Pro with Play Billing (`ProStore.kt`, `ProScreen.kt`). Tests: `services/web/test/billing.test.ts`. Setup: `docs/DEPLOY.md`.

**Admin dashboard** (`docs/ADMIN.md`): `/admin/` (`admin/index.html`, `src/admin.ts`, `worker/admin.ts`,
`supabase/schemas/headway/admin.sql`) shows rider growth, DAU/WAU/MAU, Pro monetization, commute corridors,
surfaces, and 511/timetable/weather health. Access is strictly controlled by `headway.admins` via
`scripts/make_admin.sh` (never UI/API/MCP). `/api/me` and `/api/admin/*` run before the Pro 402 gate.

## Pitfalls

- `test-api.mjs`'s "Not on it" uses its second user: on the seed rider it hides the card for 20 minutes.
  To simulate a ride on the simulator, `xcrun simctl location booted start --speed=22 --interval=3 lat,lon lat,lon …`
  along the stations of a train running now.
- Locally, "now" is the Worker's demo clock (`worker/clock.ts`, `/api/dev/clock`): use it to test a weekday rush,
  a late night or a delay at any time. The Debug app and the plugin read it at launch (relaunch after moving it);
  restarting the Worker resets it. Server code takes `now(env)`, never `Date.now()`, for anything a rider sees.
- Times are Pacific everywhere (`core/src/time.ts`); GTFS service days start at noon minus 12 h, and
  trains after midnight belong to the day before.
- 511's trip updates don't always carry a `start_date`: `liveTrip` then gives the update to the run
  nearest the snapshot, never yesterday's run of the same train (it showed "+1,440 min" and won on-train
  detection). Keep that when touching the live merge (`test/servicedate.test.ts`).
- The timetable runs out (`feed_end`; a core test fails 21 days before): rebuild it with
  `build-timetable.mjs` when Caltrain publishes a new one, and check new stations get a short name.
- PostgREST only sees `headway` after `supabase start` with it in `config.toml` (restart the stack
  after adding a schema). Worker isolates cache the snapshot for 20 s.
- Locally `wrangler dev` runs cron at `/cdn-cgi/handler/scheduled`, not `/__scheduled`. Each run also fetches up to
  10 NWS forecast cells (29 in all) until they're fresh, so three runs fill the weather; `WEATHER_DISABLED=1` stops it.
- api.weather.gov wants a User-Agent naming the app (never a personal email) and points with at most four decimals
  (more answers 301). A forecast URL answering 404 means NWS re-gridded: rerun `build-weather-grid.mjs`.
- An unsigned simulator build can't use the Keychain (the session doesn't survive a relaunch): build
  with `CODE_SIGN_IDENTITY=-`.
- The family cron pass only runs with APNs or FCM configured, so locally it's skipped: to exercise it, put a throwaway
  P-256 key in `.dev.vars` (APNS_TEAM_ID/KEY_ID/PRIVATE_KEY); pushes then fail at Apple but keys are recorded.
  `FCM_PRIVATE_KEY` in `.dev.vars` (the service account's key, `\n` for newlines) sends real alerts to Android phones,
  and then `test-api.mjs`'s push steps fail (they expect an unconfigured server).
- Gradle needs JDK 17 (`JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`); Android Studio's JBR is too new.
- The Even SDK returns a bridge object in any browser: `main.ts` checks `flutter_inappwebview` first.
  Simulator screenshots are RGBA with the text in alpha: composite on black to look at them.
- No "Apple" in any App Intent strings if intents are added (root CLAUDE.md pitfall).
- Even Hub review rules the plugin keeps (`heji-even-hub-submit` skill, `docs/decisions.md`): double
  tap on the board (the root page) sends `exit` → `shutDownPageContainer(1)`; menus live on a hold;
  unpaired it opens on a live default board; every gesture answers. Listing kit: `docs/even-hub/`.
- **Dashboard Widget** (Even Hub widgets, CLI 0.3.1+, Even app 2.5.0+; added 2026-12-05): `apps/glasses/public/widget/` (`manifest.json`, `layout.json`, `fixture.json` for the offline preview) builds to `dist/widget/` and `evenhub pack` validates it. The Even app polls `GET /api/widget?key=` every 60 s and shows next train with when to leave, the trains after it, and the tracked train, tip or alert; `packages/core/src/widget.ts` writes every line (the widget can't compute) and `services/web/src/worker/widget.ts` serves it, always 200 with readable text. The Even app sends no headers, so the key is the SHA-256 of the device token, which the plugin saves as `headway:widget_key` (`apps/glasses/src/widgetkey.ts`) and the database already stores: a leaked key reads the widget and nothing else. Keep the storage key, the manifest's `source.localStorage` and the route in step. The simulator can't show widgets: check them with Even Hub → profile → Developer hub → Widget preview (`evenhub qr --url http://<lan-ip>:<port>/`).

## Releasing

**What's New** (`apps/ios/App/Sources/WhatsNewView.swift` and Android's `ui/screens/WhatsNew.kt`): every
release prepends its notes to both and sets `currentVersion` / `CURRENT_VERSION`; `release.env`'s
`release_check` refuses a version either doesn't describe.
`scripts/cut_release.sh headway --dry-run`, then for real: it bumps `MARKETING_VERSION`, pushes
(Cloudflare deploys the Worker) and publishes `headway-v<version>` → `headway-testflight.yml`
(iPhone), `headway-glasses-release.yml` (the `.ehpk`, attached to the release, uploaded to Even Hub and promoted to Beta)
and `headway-play-internal.yml` (the Android app, same version, to Google Play's internal testing track).

**Google Play**: app "Headway: Caltrain Alerts" (`com.hejitech.headway`, Play app ID 4975322077562037950), internal
testing (phone `internal`, watch `wear:internal`: the Wear OS app shares the package and its version code is the
phone's + 1), tester list "HEJI owner". Store listing, screenshots, declaration answers and the background-location
demo video: `GooglePlay/` (`LISTING.md` says which Play forms are still the owner's). Background location ("On a
train → Also with the app closed") is behind an in-app disclosure (`SettingsScreen.kt` `LocationDisclosure`) that
Play's policy requires before Android's prompt; keep it if that flow changes. Upload key in `~/Credentials/headway/` and the
`HEADWAY_ANDROID_*` GitHub secrets. `versionName` is read from `apps/ios/project.yml`'s MARKETING_VERSION; release
builds are R8-shrunk (`app/proguard-rules.pro`) and target API 36. The workflow uploads with
`changesNotSentForReview` (managed publishing is off, so a plain commit would send every console draft for review):
production is a release made by hand in the console from the library's bundle, then sent from Publishing overview, which
also sends the internal upload. Wear screens follow the Wear App Quality guidelines: a scrollable screen shows a
`PositionIndicator` (1.11.0 was rejected without one, 2026-12-15). The Android app signs in with Google (browser
PKCE to `headway://login-callback`, session kept encrypted by `SessionStore`) or the review email account; its What's New
(`ui/screens/WhatsNew.kt`) is checked by `release_check` alongside the iPhone one. Steps: skill `heji-google-play`.
