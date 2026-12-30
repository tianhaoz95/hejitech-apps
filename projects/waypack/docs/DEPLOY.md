# Deploying Waypack

Everything runs locally today (see the Waypack README). This is the checklist to go to production. Nothing here has been run against real accounts yet.

Paths are relative to `projects/waypack/` unless they start at the repo root (`supabase/`, `scripts/`, `.github/`). Waypack shares the Supabase project, Stripe account and GitHub repo with the other projects in this monorepo.

## 0. Accounts you need
| Service | Used for | Plan |
|---|---|---|
| Cloudflare | Worker (site + portal + API + MCP), KV, Queues, Containers | **Workers Paid** (Containers + Queues); not needed with device maps (§2a) |
| Supabase | Auth + Postgres + **Storage** (all files: bundles, uploads, previews, shares) | Free (50 MB per file, 1 GB total) → Pro at launch |
| OpenRouteService | `geocode` / `compute_route` | Free key for dogfooding |
| Stripe | Pro subscriptions on the web portal | Standard |
| Apple Developer / Google Play Console | App distribution | — |
| Domain | `waypack.app` (site, portal, API and MCP on one origin; `planet.` for the basemap mirror) | — |

## 1. Supabase
```sh
# from the repo root: one Supabase project and migration history for every project (supabase/README.md)
supabase link --project-ref <ref>
supabase db push                                   # supabase/migrations
```
Waypack's tables are in its own `waypack` schema (moved out of `public` on 2026-10-16; source:
`supabase/schemas/waypack/`, migrations via `scripts/db_migration.sh waypack <what>`), and the
Worker selects it per request (`Accept-Profile`/`Content-Profile` in `lib/db.ts`). Users are shared
with the other projects, so Waypack creates its rows lazily: there is no sign-up trigger (dropped
by `20261016070000_waypack_lazy_user_rows.sql`); a missing `entitlements` row reads as the free
plan and Stripe upserts one on purchase.
Dashboard → Authentication → **Sign In / Providers**:
- **Email: turn it off.** Waypack signs in only with Google and Apple.
- **Google** (≈15 min): Google Cloud Console → APIs & Services → OAuth consent screen (External; app name, support email, logo, `waypack.app` as authorized domain; scopes `email`, `profile`, `openid`) → Publish. Credentials → Create OAuth client ID → *Web application* → authorized redirect URI `https://<ref>.supabase.co/auth/v1/callback`. Paste the client ID and secret into Supabase's Google provider. Basic scopes don't need Google's verification review.
- **Apple** (≈30 min, needs the Apple Developer account):
  1. Identifiers → your App ID `com.hejitech.waypack` → enable *Sign in with Apple*.
  2. Identifiers → new **Services ID** (e.g. `com.hejitech.waypack.web`) → enable Sign in with Apple → domain `<ref>.supabase.co`, return URL `https://<ref>.supabase.co/auth/v1/callback`.
  3. Keys → new key with Sign in with Apple → download the `.p8` (Key ID + Team ID).
  4. Supabase Apple provider: **Client IDs** = `com.hejitech.waypack.web,com.hejitech.waypack` (web Services ID + app bundle id for the native iOS sheet); **Secret Key** = a client-secret JWT generated from the `.p8` (Supabase's Apple docs include a generator). **It expires after at most 6 months**: put a calendar reminder to regenerate it. Only web/Android Apple sign-in needs it; the native iPhone sheet doesn't.
- **URL configuration**: Site URL `https://waypack.app`; redirect URLs `https://waypack.app/auth/callback` and `com.hejitech.waypack://login-callback`.

## 2. Cloudflare
**Live setup (2026-10-05):** `env.production` in `services/mcp/wrangler.jsonc` → Worker `waypack` at https://waypack.hejitech.workers.dev (free plan, device maps, no container/queue/R2, previews off; KV auto-provisioned). Cloudflare Workers Builds deploys every push to `main`:
- Root directory: `/` (the repo root: the install needs the root lockfile and workspaces). Every command starts in the Worker's folder:
  - Build: `cd projects/waypack/services/mcp && npm run build -w @waypack/bundle-schema -w @waypack/trip-sdk`
  - Deploy: `cd projects/waypack/services/mcp && npm run deploy -- --env production`
  - Version (other branches): `cd projects/waypack/services/mcp && npm run upload-version -- --env production` (preview URLs share production data)
- Build watch paths: `projects/waypack/*`, `package.json`, `package-lock.json`, `tsconfig.base.json`, so other projects' pushes don't redeploy Waypack.
- Secrets (`wrangler secret put <name> --env production`): `SUPABASE_SERVICE_ROLE_KEY` (the project's secret key), `SUPABASE_ANON_KEY` (publishable key), `SIGNING_SECRET`, and `APPLE_SIWA_KEY_ID` + `APPLE_SIWA_PRIVATE_KEY` (a Sign in with Apple key for `com.hejitech.waypack`: account deletion revokes the Apple token, `src/lib/apple.ts`; without them deletion skips it).

The original paid-plan checklist (container, R2 mirror, custom domain) follows for when it's needed.

```sh
cd services/mcp
npx wrangler login
npx wrangler kv namespace create OAUTH_KV           # put ids into wrangler.jsonc
npx wrangler kv namespace create CACHE_KV
# Files live in Supabase Storage (bucket "waypack", created by the migrations); no R2 bucket for them.
npx wrangler r2 bucket create waypack-basemap      # container mode's planet mirror only; connect planet.waypack.app (public)
npx wrangler queues create waypack-tiles
npx wrangler queues create waypack-tiles-dlq
```
Edit `wrangler.jsonc`:
- `vars.PUBLIC_URL = "https://waypack.app"`, `vars.SUPABASE_URL = "https://<ref>.supabase.co"`
- `vars.TILER_URL = ""` (use the container binding), `vars.PLANET_URL = "mirror"`, `vars.BASEMAP_PUBLIC_URL = "https://planet.waypack.app"`, `vars.ENVIRONMENT = "production"`
- uncomment `routes` for `waypack.app` (serves the site, `/account`, `/api`, OAuth and `/mcp`)
- **Live previews need a second domain.** Previews are agent-written HTML, so they're served from their own origin with no cookies, API or portal. Register a separate domain (e.g. `waypackpreview.com`, like GitHub's `githubusercontent.com`), add it to `routes`, and set `vars.PREVIEW_URL = "https://waypackpreview.com"`. A subdomain such as `preview.waypack.app` also works (the session cookie is host-only and API writes check `Origin`), but a separate domain keeps previews out of `waypack.app`'s same-site context. Leave `PREVIEW_URL` empty to turn previews off; the Worker refuses a `PREVIEW_URL` on the same host as `PUBLIC_URL`.

Secrets:
```sh
npx wrangler secret put SUPABASE_SERVICE_ROLE_KEY
npx wrangler secret put SUPABASE_ANON_KEY
npx wrangler secret put SIGNING_SECRET          # openssl rand -base64 48
npx wrangler secret put ORS_API_KEY
npx wrangler secret put MIRROR_TOKEN            # openssl rand -hex 32
npx wrangler secret put R2_ACCOUNT_ID
npx wrangler secret put R2_ACCESS_KEY_ID        # R2 API token with write access to waypack-basemap
npx wrangler secret put R2_SECRET_ACCESS_KEY
npx wrangler secret put STRIPE_SECRET_KEY       # sk_live_… (sk_test_… for staging)
npx wrangler secret put STRIPE_WEBHOOK_SECRET   # whsec_… from the webhook endpoint below
npx wrangler secret put STRIPE_PRICE_ANNUAL     # price_… (recurring, yearly)
npx wrangler secret put STRIPE_PRICE_LIFETIME   # optional price_… (one-time); omit to hide lifetime
npm run deploy                                   # builds the tiler image from services/tiler/Dockerfile too
```
First planet mirror: trigger the monthly cron once (`npx wrangler triggers` / dashboard → "Trigger cron" for `0 4 2 * *`). Until it lands (~1–3 h for ~130 GB), extracts read the public Protomaps build directly. **Check Protomaps' terms before relying on direct reads in production** (design open question 5).

Smoke test against production:
```sh
WAYPACK_URL=https://waypack.app WAYPACK_PREVIEW_URL=https://waypackpreview.com node scripts/e2e-preview.mjs   # dev sign-in only; run against staging
WAYPACK_URL=https://waypack.app SUPABASE_URL=https://<ref>.supabase.co node scripts/e2e.mjs   # dev sign-in is disabled in production: sign in with a real Google/Apple test account and run the agent steps manually
```
Then connect for real: `claude mcp add --transport http waypack https://waypack.app/mcp`, and add it as a claude.ai custom connector (design §6.1 says to test real clients early; MCP Inspector works too).

## 2a. Device maps (no tiler container)
Until there are paying users, run without the container (DECISIONS #54): set `vars.MAP_EXTRACTS = "device"` and remove the `containers` block from `wrangler.jsonc`. Publishing then cuts nothing on the server: `/api/trips/{id}/download` returns `tiles_status: "device"` and `device_tiles: { source, build, areas: [{ area_hash, bbox, max_zoom }] }`, and the app reads just those tiles from the planet with range requests and writes the `.pmtiles` itself (`apps/mobile/lib/services/pmtiles.dart`). Same plan gating as before (Pro gets maps), no map storage in R2, no queue traffic.
- Planet: `PLANET_URL = "latest"` reads build.protomaps.com directly. The Worker pins one build for 30 days (so unchanged areas keep their `area_hash` and aren't re-downloaded) and checks daily that it still answers, moving to the newest build when Protomaps drops it. **Check Protomaps' terms** for direct reads by many devices; the R2 mirror (`PLANET_URL = "mirror"`, needs the container's `/mirror`) is the fix if it becomes a problem.
- Dev: `npx wrangler dev --var MAP_EXTRACTS:device`, then `MAP_EXTRACTS=device node scripts/e2e.mjs` (needs `dart`, runs the app's extractor on the first area).
- Back to the container later: set `MAP_EXTRACTS = "server"`, restore `containers`. Trips get server extracts on their next download (`ensureTripExtracts`).
- Compare against the reference: `dart run tool/pmtiles_extract.dart <planet> <bbox> <z> out.pmtiles` (apps/mobile), then `pmtiles verify out.pmtiles`. Verified tile-for-tile against `pmtiles extract` (go-pmtiles 1.31.2).

## 3. Site + account portal
`site/` is deployed with the Worker (Workers static assets), so `npm run deploy` publishes the landing page and `https://waypack.app/account` too. Replace the beta `mailto:` links with TestFlight / Play links when ready.

## 4. Stripe
**Live setup (2026-10-05)** on the HEJI TECHNOLOGY account, which other products share: every Waypack object carries `metadata.app = "waypack"`, and the webhook ignores events without it.
- Product `prod_VO2LNvFpem4Obw` "Waypack Pro": annual `price_1UNGGjJiNqYDPd3ocrYtlQOR` ($14.99/yr, lookup key `waypack_pro_annual`), lifetime `price_1UNGGkJiNqYDPd3o2uawnedI` ($39.99 once, `waypack_pro_lifetime`).
- Webhook `we_1UNGGtJiNqYDPd3oEVoepE0D` → `https://waypack.hejitech.workers.dev/stripe/webhook`, API version `2025-09-30.clover` (the version the Worker sends), 5 events below.
- Customer Portal: Waypack's own configuration `bpc_1UNGGuJiNqYDPd3omLmtc9Tq` (not the account default, which other products use); cancel at period end, payment methods, invoices.
- Worker: price ids and `STRIPE_PORTAL_CONFIG` are `env.production.vars`; `STRIPE_SECRET_KEY` (live) and `STRIPE_WEBHOOK_SECRET` are Worker secrets. No GitHub Actions secret is needed: no workflow talks to Stripe.
- Owner coupon `3jJS1A6P`: 100% off forever, Waypack Pro only; single-use promotion code in `~/Credentials/stripe.env` (`WAYPACK_OWNER_PROMO_CODE`). Checkout accepts promotion codes.

Original checklist:
- Dashboard → Products: **Waypack Pro** with a yearly recurring price ($14.99) → `STRIPE_PRICE_ANNUAL`; optionally a one-time "Lifetime" price ($39.99) → `STRIPE_PRICE_LIFETIME`.
- Webhook endpoint `https://waypack.app/stripe/webhook`, events: `checkout.session.completed`, `customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`, `charge.refunded` → signing secret → `STRIPE_WEBHOOK_SECRET`.
- Customer Portal: enable cancel, update payment method and invoice history; set the return URL to `https://waypack.app/account`.
- Branding, receipts and tax (Stripe Tax) as needed.
- Test (milestone M4): with test keys, subscribe from `/account` using card `4242 4242 4242 4242` → plan shows Pro and existing trips get offline maps; cancel in the portal → back to Free at period end; as a free user, upload a 2nd trip and confirm the agent shows the upgrade link.
- Local: `stripe listen --forward-to 127.0.0.1:8787/stripe/webhook` and put its `whsec_…` in `services/mcp/.dev.vars`.

## 4a. App Store in-app purchases (DECISIONS #72)
**Live setup (2026-11-14)**, app 6819131220:
- Subscription group "Waypack Pro" (22581081): `com.hejitech.waypack.pro.annual` (6835005042), 1 year,
  $14.99 in the US and Apple's equalized price in all 175 territories, a 1-week free trial for new
  subscribers (one introductory offer per territory). Non-consumable `com.hejitech.waypack.pro.lifetime`
  (6835004963), $39.99 base (US), Apple equalizes the rest. Both have an en-US name, description, review
  note and review screenshot (the Pro sheet).
- App Store Server Notifications V2, production and sandbox: `https://waypack.hejitech.workers.dev/appstore/notifications`.
- Nothing to put in the Worker: transactions are checked against Apple's root certificate, which is in
  the code. (The App Store Server API, which needs an In-App Purchase key, isn't used.)
- The first in-app purchases go to App Review **with an app version**: submit them from the version page
  together with the build that has the Pro sheet. The App Store description needs links to the Terms of
  Use (Apple's standard EULA) and the privacy policy.
- Test: a TestFlight build buys in the sandbox with the tester's own Apple Account at no charge (the annual
  plan renews every few minutes there). `integration_test/pro_test.dart` (`flutter drive`, see the file)
  checks that both products load and saves a screenshot of the sheet. Locally the Worker accepts only
  Apple-signed transactions, so StoreKit configuration files (Xcode-signed) don't unlock Pro.
- Apple keeps 30% (15% after the App Store Small Business Program, which the team account hasn't joined).
- Pro for free by email (testers, early adopters, the owner): `scripts/grant_pro.sh waypack <email>
  [--until YYYY-MM-DD] [--revoke] | --list`; `planDetails()` counts it everywhere (plan_source `grant`).

## 4c. Gallery moderation (DECISIONS #73)
Reports on gallery templates: `node projects/waypack/services/mcp/scripts/moderation.mjs list` (open
reports by template, with each reporter's reason and note, never who), then `remove <slug> "why"` or
`keep <slug>` (`--local` for the local stack). Three open reports already hide a template from everyone.
The terms promise a review within 24 hours: check the list daily while there's no alert.

## 4d. Admin dashboard (`/admin`)
Business and operational metrics (users, DAU/WAU/MAU, Stripe + App Store revenue mix, trips/versions/storage,
gallery & open moderation queue, per-user drill-down) live at `/admin` and are gated strictly by
`waypack.admins`. Manage admins only via CLI (see `docs/ADMIN.md`):
```sh
projects/waypack/scripts/make_admin.sh you@example.com --note "owner"
projects/waypack/scripts/make_admin.sh --list
```

## 4b. Releases (GitHub Actions)
- **CI** (`.github/workflows/waypack-ci.yml`): pushes/PRs touching `projects/waypack/`, `supabase/` or the shared root files run Waypack's package builds, typechecks and tests (incl. the SDK's Playwright tests), plus `flutter analyze` and `flutter test`.
- **Ship a version:** `scripts/cut_release.sh waypack` from the repo root (try `--dry-run` first; settings in `projects/waypack/release.env`). It checks main is clean, pushed and green in Waypack CI, bumps `pubspec.yaml`, and publishes GitHub Release `waypack-v<major>.<minor>.<patch>` marked as the repo's latest (releases up to v1.8.9 were tagged `v<version>`), which starts:
  - `waypack-testflight.yml`: iOS build `<version> (2000 + run number)` → App Store Connect → TestFlight (`apps/mobile/tool/release_ios.sh`).
  - `waypack-mac-release.yml`: Mac build → Developer ID signing → notarization → `Waypack.dmg` attached to the release (`release_mac.sh --attach`). `/download/mac` serves it once attached (~20–30 min).
  Both can also be started from the Actions tab.
- **Secrets:** `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8_BASE64` (App Store Connect API key: uploads, signing profiles, notarization), `SIGNING_P12_BASE64` + `SIGNING_P12_PASSWORD` (Apple Distribution: HEJI TECHNOLOGY LLC), `DEV_SIGNING_P12_BASE64` + `DEV_SIGNING_P12_PASSWORD` (Apple Development: Tianhao Zhou; `~/Credentials/tianhaozhou-apple-dev-cert.p12`, password `APPLE_DEV_CERT_PASSWORD` in `hejitech.env`), `MAC_SIGNING_P12_BASE64` + `MAC_SIGNING_P12_PASSWORD` (Developer ID Application: HEJI TECHNOLOGY LLC)., `SPARKLE_PRIVATE_KEY` (EdDSA key that signs Mac auto-updates; backup `~/Credentials/waypack-sparkle-ed25519.key`, also in the login keychain under Sparkle account `waypack`) **Variables:** `WAYPACK_SUPABASE_URL`, `WAYPACK_SUPABASE_ANON_KEY` (publishable), `WAYPACK_API_URL` (project-prefixed so Waypack can move to its own Supabase project; see `supabase/GRADUATION.md`).
- **Waypack owns the repo's "latest" release.** Installed Mac apps read `releases/latest/download/appcast.xml` and `/download/mac` redirects to `releases/latest/download/Waypack.dmg`, so other projects publish with `--latest=false` (`LATEST=false` in their `release.env`; the script refuses two owners).
- **Mac auto-updates (Sparkle 2.9.6):** `waypack-mac-release.yml` also attaches `Waypack.zip` (the notarized, stapled app, zipped with `ditto`) and `appcast.xml` to each release, both written by `release_mac.sh` and signed with `SPARKLE_PRIVATE_KEY`. Installed apps read `releases/latest/download/appcast.xml` (`SUFeedURL` in `macos/Runner/Info.plist`) once a day and offer the update; the public key is `SUPublicEDKey`. **Never lose or rotate the private key casually:** apps in the field only accept updates signed with it. Between publishing a release and the Mac job attaching the appcast (~20–30 min), update checks find no feed and quietly try again later. Builds before v1.5.0 have no updater: those users install the new DMG once by hand.
- CI imports exported certificates every run instead of letting Xcode create them: the distribution identity and, for iOS archives, an **Apple Development** identity. Without the development one, automatic signing (`-allowProvisioningUpdates` + the API key) mints a new "Created via API" development certificate per run, which filled Apple's per-team limit on 2026-10-09 and failed the v1.4.1 archive ("Choose a certificate to revoke. Your account has reached the maximum number of certificates"). `waypack-testflight.yml` now refuses to build without the pinned development identity. If the limit is hit anyway, revoke unused "Created via API" development certificates (their keys lived on discarded runners).
- The Worker deploys separately (Cloudflare Workers Builds, §2); database migrations are still pushed by hand (`supabase db push`).

## 5. Mobile app
```sh
npm run build -w @waypack/trip-sdk && node apps/mobile/tool/bundle_sdk.mjs
cd apps/mobile
flutter build ipa --dart-define=SUPABASE_URL=https://<ref>.supabase.co --dart-define=SUPABASE_ANON_KEY=<publishable> \
  --dart-define=API_URL=https://waypack.app
flutter build appbundle  …same defines…
```
- iOS: team signing in Xcode, bundle id `com.hejitech.waypack`, capability **Sign in with Apple** (already in `Runner.entitlements`). The `local-testflight-setup` skill can script uploads.
- Android: create an upload keystore and a `signingConfigs.release` (currently signs with debug keys).
- The apps are **free with no in-app purchases** (App Store 3.1.3(f) companion app: no purchase buttons or links in the app). Listing copy, privacy labels and review notes: `docs/store-listing.md`. Privacy policy: `https://waypack.app/privacy.html`.

## 5b. Mac app (DMG on the site)
Needs the **Developer ID Application** certificate (in this Mac's keychain) and notary credentials (`FA_ASC_KEY_ID` + `FA_ASC_ISSUER_ID`, already set in `~/.zshrc`, or a `notarytool store-credentials` profile in `WAYPACK_NOTARY_PROFILE`).
```sh
cd apps/mobile
tool/release_mac.sh --check
SUPABASE_URL=https://<ref>.supabase.co SUPABASE_ANON_KEY=<publishable> API_URL=https://waypack.app \
  tool/release_mac.sh --notarize --upload      # → GitHub release mac-v<version> (asset Waypack.dmg); /download/mac redirects to it
```
Needs `gh` logged in with write access to the repo. Bump `version:` in `pubspec.yaml` for each release (the script refuses an existing tag); `/download/mac` always redirects to `releases/latest/download/Waypack.dmg`. There's no auto-updater yet: users re-download from the site.

## 6. Before launch
- [ ] Field test (design §15): drive into a no-service area with only downloaded data; check the blue dot on a walk.
- [ ] Android emulator/device run of `integration_test/app_test.dart` (iOS passes; Android was only build-verified).
- [ ] Rate limits in `lib/geo.ts` tuned to the ORS quota.
- [ ] Legal review of `site/privacy.html` and `site/terms.html` (drafts).
- [ ] Try real Google and Apple sign-in on a device, the portal and the agent sign-in page (locally only the redirects and dev sign-in are tested).
- [ ] Calendar reminder: regenerate the Apple client secret every 6 months.
