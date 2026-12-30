# Deployment

G2 Digest is one Cloudflare Worker (web app, API, feed, MCP + OAuth) on the shared HEJI Supabase
project (schema and bucket `g2digest`), plus the Even Hub plugin package. Backend coordinates live
only in the files `backend.env` lists.

| What | Where |
|---|---|
| Web app + API + MCP | `https://g2digest.hejitech.workers.dev` (Worker `g2digest`, `services/web`) |
| Supabase | `https://jitdzllkxfhlrxxvljhp.supabase.co`, schema `g2digest`, bucket `g2digest` (private) |
| Plugin | `apps/glasses` → `build/g2digest.ehpk`, attached to each `g2digest-v<version>` GitHub Release |

## 1. Database

```sh
supabase db push --dry-run          # from the repo root: only *_g2digest_*.sql should be pending
supabase db push
```

Then **Settings → API → Exposed schemas**: add `g2digest` (after the push; an exposed schema that
doesn't exist breaks PostgREST).

## 2. Auth (shared settings: read, then extend; the Site URL belongs to Waypack)

- Provider: **Google** (already on for the shared project; no new client needed).
- Redirect URLs to add: `https://g2digest.hejitech.workers.dev/**`.
- For the iPhone app (read the lists first, extend, never replace): redirect URL
  `g2digest://login-callback` (Continue with Google) and `com.hejitech.g2digest` in the Apple
  provider's client IDs (the native Sign in with Apple sheet). The bundle ID has the
  `APPLE_ID_AUTH` capability; the app the `com.apple.developer.applesignin` entitlement.
- Email sign-in stays off; local development uses the seed account.

## 3. Worker

```sh
npm run deploy -w @g2digest/web                                   # from the repo root
npx wrangler secret put SUPABASE_SERVICE_ROLE_KEY --env production -c projects/g2digest/services/web/wrangler.jsonc
```

Use a separate Supabase secret key named `g2digest` (Settings → API keys) so it can be rotated
alone. The OAuth KV namespace is created on the first deploy.

Cloudflare Workers Builds (dashboard): repo root, build `npm ci`, deploy
`npm run deploy -w @g2digest/web`, non-production `npm run upload-version -w @g2digest/web`, watch
path `projects/g2digest/*`.

Smoke test: `/`, `/preview/fixture`, `/.well-known/oauth-authorization-server`, `POST /mcp` without
a token (401 with `resource_metadata`).


### Pro on the web (Stripe) and App Store notifications

Set up 2026-11-16 (decisions: "Pro on every platform"). Stripe is the shared HEJI account; the
product, the yearly and lifetime prices and the webhook (`https://g2digest.hejitech.workers.dev/stripe/webhook`,
five events) come from `node scripts/stripe_pro.mjs g2digest --live` (idempotent; ids and the webhook
secret in `~/Credentials/stripe.env`, `G2DIGEST_STRIPE_*`). The price ids are `env.production.vars` in
`wrangler.jsonc`; the keys are secrets:

```sh
npx wrangler secret put STRIPE_SECRET_KEY --env production       # HEJI_TECHNOLOGY_LIVE_SECRET_KEY
npx wrangler secret put STRIPE_WEBHOOK_SECRET --env production   # G2DIGEST_STRIPE_WEBHOOK_SECRET
```

App Store Server Notifications V2 (production and sandbox) go to `/appstore/notifications`:
`node .claude/skills/heji-app-store-iap/iap.mjs notifications com.hejitech.g2digest https://g2digest.hejitech.workers.dev/appstore/notifications`.
Locally, put the sandbox key and `node scripts/stripe_pro.mjs g2digest`'s price ids in `.dev.vars`.

## 4. Plugin

- Load the hosted page on the glasses with no package: `evenhub qr --url https://g2digest.hejitech.workers.dev/glasses/`
  (add `?pair=123456` with a fresh code to pair on launch).
- Package: `npm run package -w @g2digest/glasses` → `projects/g2digest/apps/glasses/build/g2digest.ehpk`;
  upload it in the Even Hub portal (`evenhub login`). The network whitelist in `app.json` is the
  Worker origin and the Supabase origin (signed audio URLs).
- Release: `scripts/cut_release.sh g2digest` bumps `apps/glasses/package.json`, tags
  `g2digest-v<version>`, and `g2digest-plugin-release.yml` attaches the `.ehpk`, uploads it to Even
  Hub (`evenhub upload`, changelog = the release notes) and promotes it to Beta, so it installs from
  Me → Beta tester. Submitting for review and publishing stay in the portal (no API for them).
  Even Hub login: repo secrets `EVENHUB_EMAIL` / `EVENHUB_PASSWORD` (shared action
  `.github/actions/evenhub-login` logs in on every run). Repository variable `G2DIGEST_EVENHUB_BETA=off` uploads without promoting.

### Even Hub submission

Listing text, icon, background and screenshots: `docs/even-hub/LISTING.md`. The portal's forms, limits and review rules for every HEJI plugin: the `heji-even-hub-submit` skill. In the portal: upload
the release's `.ehpk` as a **Beta** build, install it on the glasses as a beta tester (QR sideloads
die when the phone locks, so they can't check the rest), then go through the review checklist:

- [ ] First launch, unpaired: the tour shows within a few seconds, never a black screen.
- [ ] Every gesture answers on every card: swipe moves, tap and tap-then-hold flash on the tour.
- [ ] Double-tap with nothing playing opens the **system** exit dialog; confirming closes the phone
      page too; Conversate then opens without a restart. Exit in the contextual menu does the same.
- [ ] Phone locked, Even app in the background, 5 minutes: still alive and responsive.
- [ ] Pair with a code, read an edition, play a glance and a deep dive, double-tap stops audio first.
- [ ] Release notes for `en` (1–3 lines), then the tag → **Public** → submit.

Published versions are immutable: a fix needs a higher version (`cut_release.sh`), so the build
under review must be the one on the release.

## 5. The audio spike (do first on hardware, PRD §7.3)

`evenhub qr --url https://g2digest.hejitech.workers.dev/spike/`, press Start, lock the phone for
30–120 s, tap the ring while locked, unlock. The page prints PASS/FAIL with how far audio advanced
and which ring events arrived. Record the result in `docs/decisions.md`. On FAIL, users switch the
plugin's Audio setting to "In my podcast app" and add the feed from the Pair page.

## 6. Build agent

See `pipeline/README.md`: the MCP URL, a `g2a_` token from the Pair page (or OAuth), and
`pipeline/build-prompt.md` on a schedule before the brief's delivery time.

## Graduating

Edit exactly the files in `backend.env`'s `BACKEND_FILES`, per `supabase/GRADUATION.md`.

## iPhone notifications (once)

`projects/g2digest/scripts/setup_push.sh` applies the `push_devices` migration to production and sets
the Worker's `APNS_TEAM_ID`, `APNS_KEY_ID` and `APNS_PRIVATE_KEY` (the team's APNs key from
`~/Credentials`; one key serves every app of the team, the topic is `com.hejitech.g2digest`). The
bundle ID has the Push Notifications capability. Until then the app's switch registers nothing and
publishes notify no one.

Done 2026-11-14: the migration was already applied; the three APNS_* secrets are set on the production Worker.

## Price

Price (owner's call; paid upfront 2026-11-13, then on 2026-11-14 changed to a free download with
in-app purchases): **G2 Digest Pro**, needed for the whole iPhone app after a 1-week free trial, as the
yearly subscription `com.hejitech.g2digest.pro.annual` ($14.99/yr, the trial is its introductory
offer) or the lifetime unlock `com.hejitech.g2digest.pro.lifetime` ($29.99 once). The App Store price of
the app itself is Free. StoreKit 2 checks the purchase on the phone (`ProStore.swift`, `ProViews.swift`:
the gate, the purchase screen, Settings › G2 Digest Pro); no server is involved, so the web app, glasses
and Android aren't gated. Debug builds skip the gate with `-proUnlocked`. Pro for free by email (testers, early adopters, the
owner): `scripts/grant_pro.sh g2digest <email> [--until YYYY-MM-DD] [--revoke] | --list`; the person taps "Have a
Pro invite? Sign in" on the purchase screen. Products, review
screenshots and notes: skill `heji-app-store-iap` (`iap.mjs status com.hejitech.g2digest`).
Storage grows with each reader's editions and audio: if that cost climbs, add a retention limit.

## Admin dashboard

`/admin/` (`docs/ADMIN.md`) is gated by `g2digest.admins`, managed manually via CLI:

```sh
projects/g2digest/scripts/make_admin.sh <email> --note "owner"
projects/g2digest/scripts/make_admin.sh --list
```
