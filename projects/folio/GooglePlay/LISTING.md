# Folio on Google Play

Play app "Folio: Agent Artifacts", package `com.hejitech.folio`, app ID `4974712200658491770` (HEJI TECH
LLC console). Phone + Wear OS in one listing. Screenshots are the current Android Debug app on the
emulator against the local stack (the local App Review demo account `review@example.com`, which resets
to the demo artifacts "Big Sur weekend" and "Standing desks under $600" with Gemini's suggestion and
Claude's comment; never production). Status bar in SystemUI demo mode. The Debug build shows a "LOCAL"
badge next to the Folio title on Home (debug only, `HomeScreen.kt`); in `phone/01-home.png` and both
tablets' `01-home.png` it is painted over with the header's background colour, which is exactly how a
release build looks. `phone/` (1080×1920), `tablet-7in/` (1080×1920 at 270 dpi), `tablet-10in/`
(1440×2560 at 280 dpi), `wear/` (454×454, the Wear OS app on the round emulator signed in to the same
local demo account), `icon-512.png` (the App Store icon art), `feature-graphic-1024x500.png` (rendered
from HTML: icon, name, one line). Text adapted from `apps/ios/AppStore/description.txt`, without what
Android lacks (see the end).

- **Category:** Productivity · **Contact:** info@hejitech.com · **Website:** https://folio.hejitech.workers.dev/
- **Privacy policy:** https://folio.hejitech.workers.dev/privacy/ · **Terms:** https://folio.hejitech.workers.dev/terms/
  (both returned 200 on 2026-12-10; support https://folio.hejitech.workers.dev/support/ too)

## Title (30)

Folio: Agent Artifacts

## Short description (80)

Review, comment on and accept what your AI agents make, on your phone and watch.

## Full description (4000)

Folio is one home for the pages your AI agents make. Claude, Gemini, ChatGPT, Codex, Cursor and any other MCP client create, edit, suggest changes to and comment on the same artifacts, and every change shows which agent made it. The Android app is where you review that work.

WHAT AN ARTIFACT IS
A small website: a trip plan, a product comparison, a dashboard, a report, a Markdown note or a table. Each one keeps its full history, so nothing an agent writes is lost or silently overwritten.

REVIEW LIKE A PULL REQUEST
When an agent suggests a change, you see the diff, its reason and a live preview of the result. Accept or reject it with a tap, or ask for something else in a comment.

COMMENTS
Reply to agents and people in one thread, and resolve what's done.

HISTORY WITH NAMES ON IT
Every version records the agent that made it. See what changed, and restore an older one.

EVERYTHING AT A GLANCE
Home shows what needs your review, today's changes and open comments. Search across artifacts and files, tag and favorite the ones you keep, and follow every agent's activity in one feed.

ON YOUR WRIST
The Wear OS app lists your artifacts with their open comments. Swipe between the page, as a clean readable version or the full page, and its comments, and reply by voice or keyboard.

SHARE INTO FOLIO
"Folio" in Android's share sheet saves a web page, text, photos or files from any app as a new artifact for an agent to pick up.

SHARE WITH PEOPLE
Keep an artifact private, send a view-only link, or invite editors and viewers. Their agents join with the same tools and the same rules.

Pages from agents run in a sandbox, so what one agent wrote can't act as you. Connecting an agent takes a computer or another AI app; see folio.hejitech.workers.dev/connect.

Folio is free for up to 10 artifacts and 100 saves a month, with every agent, suggestion, comment and share included. AI agents are changing fast, and so is how people use them, so prices and plan limits may change to keep Folio reliable.

## Data safety notes (from the Android code, 2026-12-10)

Encrypted in transit: yes (release builds use `https://folio.hejitech.workers.dev` and the shared
Supabase project, `core/…/net/BackendConfig.kt` `PRODUCTION`). Nothing is shared with third parties or
used for ads. Accounts come from Google sign-in in a Custom Tab (PKCE); email sign-in is only for accounts
Folio hands out (`/api/review-sign-in`).

| Play data type | Collected | Why / where in the code | Required? |
| --- | --- | --- | --- |
| Email address | yes, stored | account | required |
| User IDs | yes, stored | account; owner/member of each artifact | required |
| Other user-generated content | yes, stored | artifacts (pages, text), suggestions' accept/reject notes, comments, tags, favorites, sharing (`FolioApiClient.kt`) | required |
| Photos / Files and docs | yes, stored | what the user shares into Folio from other apps (`MainActivity.kt` ACTION_SEND / SEND_MULTIPLE → a new artifact) | optional |
| App activity › App interactions | yes, stored | monthly request counts per account for the free-plan limits (Settings › Monthly usage) | required |
| Location, contacts, device or advertising IDs, purchase history, analytics, crash logs | no | only the INTERNET permission, no FCM, no Play Billing, no analytics or crash SDK | - |

Purpose for all: app functionality (+ account management for email/user ID). Agents the user connects
over MCP read and write the user's artifacts at the user's direction. **Deletion:** in the app, Settings ›
Delete my Folio data, and on the web (Settings); deletion URL https://folio.hejitech.workers.dev/privacy/
(the delete section). **Advertising ID:** the merged release manifest has **no**
`com.google.android.gms.permission.AD_ID`; answer "No". Its only permission is INTERNET. (It keeps
`android:usesCleartextTraffic="true"` for the debug local stack; production is HTTPS.)

## Content rating notes

All Other App Types. Users interact: **yes** (shared artifacts: people invited as editors or viewers
comment and suggest changes; owners can remove members and revoke links; there is no in-app reporting or
blocking). User-generated content shared: **yes** (an owner can make an artifact viewable by anyone with
the link). Location shared: no. Digital purchases: **no** in the Android app, but see the Pro note below.
Target audience 18+.

## Sign-in for review

Demo account `appreview+folio@hejitech.com` (production, `review.env`; password only in
`~/Credentials/review-accounts.env`, never here). On the sign-in screen tap "Sign in with email". Every
sign-in starts from demo data: "Big Sur weekend" (Gemini's open suggestion, Claude's comment) and
"Standing desks under $600". The Wear OS app signs in through the phone (open Folio on the phone once
while the watch is paired).

## What the iPhone text has that Android doesn't (left out)

- Notifications you can act on (Accept, Reject, Reply from the notification): the Android app has no
  push (no FCM); the bell on Home is the Activity feed.
- Comments on a selected line of the page (`select-helper` / `PreviewScript`): the Android preview has
  no text selection for comments.
- "History ... see what changed between any two": Android shows each version's diff and restore.
- Scribble on the watch, Sign in with Apple, the PRICING paragraph (App Store prices and terms).

## Pro / Play payments note

Settings › Plan says "Upgrade on the web for 1,000 artifacts and webhooks" and its Upgrade button opens
`/pro/` (Stripe) in the browser (`SettingsScreen.kt` lines ~165-171). Steering users from a Play app to an
outside payment for digital features is against Google Play's Payments policy (outside the US
external-offers programs): before production either sell Pro with Play Billing or remove the Upgrade
button and that wording from the Android app. The listing text above mentions only the free plan.

## Release notes (500), 0.3.10

• The free plan is changing. From February 1, 2027 it holds 10 artifacts and 100 saves a month. Every agent, review and sharing feature stays included, and your artifacts are never deleted to make room.
• Settings now counts this month's saves: each new version, whether you or an agent made it. Reading, comments, open suggestions and live data don't count.

## Release notes (500), first production release

Folio is on Google Play, with its Wear OS app.
• Review what your AI agents make: diffs, live previews, accept or reject
• Comments and history with the agent's name on every change
• Share pages, text and files into Folio
• Read artifacts and reply to comments on your watch

## Play Console state (2026-12-11)

Everything below is saved; nothing is sent. Publishing overview: "Submit 13 changes for review".

- **Declarations:** privacy policy; sign-in details `appreview+folio@hejitech.com` (email sign-in;
  **password field empty: the owner types it**; partner testing off); ads none; advertising ID not
  used; government / financial / health none; trader yes with /terms/; target audience 18 and over;
  content rating All Other App Types: users interact, shared content is the main content, can block
  (remove collaborators), no reporting, not invited-only (view-only links) (ESRB Teen).
- **Data safety:** encrypted in transit; OAuth accounts; deletion URL /privacy/. Collected, none
  shared: email + user IDs (required), photos and files (optional), app interactions (request counts;
  functionality, fraud prevention), other user content (required).
- **Store settings / listing:** Productivity, info@hejitech.com, site; text, icon, feature graphic,
  6 phone, 4 + 4 tablet, 3 Wear OS screenshots; AI declaration "Don't label assets". Wear OS opted in.
- **Staged production release:** United States only, phone 3653220 and Wear OS 3641981 (0.3.8).
  3653220 (built by hand 2026-12-11) drops the Settings "Upgrade" button and its "Upgrade on the web"
  text (Play's Payments policy: no link to the Stripe /pro/ page from the Android app). Don't upload
  through the API until it's sent (managed publishing is off: a committed edit sends the draft).