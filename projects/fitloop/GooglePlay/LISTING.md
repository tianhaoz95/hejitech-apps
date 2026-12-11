# FitLoop on Google Play

Play app "FitLoop: Workout Companion" (the App Store name), package `com.hejitech.fitloop`, app ID
`4973385431680507913` (HEJI TECH LLC console). Phone only in this listing: the Wear OS app exists in
`apps/android/wear` but isn't on the listing yet (no Wear OS form factor, no `wear:internal` upload), so
the text leaves the watch out. Screenshots are the current Android Debug app on the emulator against the
local stack (seed athlete `athlete@example.com`, the seeded plan v5 and its feedback, never production),
status bar in SystemUI demo mode: `phone/` (1080×1920), `tablet-7in/` (1080×1920 at 270 dpi),
`tablet-10in/` (1440×2560 at 280 dpi), `icon-512.png` (the App Store icon art),
`feature-graphic-1024x500.png` (rendered from HTML: icon, name, one line). Text adapted from
`apps/ios/AppStore/description.txt`, without what Android lacks (Apple Health, Apple Watch, Sign in with
Apple as a native sheet, Live Activities).

- **Category:** Health & Fitness · **Contact:** info@hejitech.com · **Website:** https://fitloop.hejitech.workers.dev/
- **Privacy policy:** https://fitloop.hejitech.workers.dev/privacy/ · **Terms:** https://fitloop.hejitech.workers.dev/terms/
  (both returned 200 on 2026-12-10; support page https://fitloop.hejitech.workers.dev/support/ too)

## Title (30)

FitLoop: Workout Companion

## Short description (80)

Your AI agent plans your workouts and meals. Follow along, check in, talk back.

## Full description (4000)

You already have a coach: the AI assistant you talk to every day. FitLoop is where its program becomes reps, rest and meals you can actually follow.

HOW IT WORKS
1. Connect Claude or another AI assistant (any MCP client) from Settings.
2. Your assistant asks about your goals, old injuries, equipment, schedule and food, then writes your week: every workout, every meal.
3. You train and eat from FitLoop. It writes the next week from what really happened.

IN THE GYM
The workout player walks you through each exercise: target reps and weight, an automatic rest timer, form cues and a demonstration when your plan has one. Swap to the alternative your coach planned, or skip and say why. While a workout is open, the exercise, your set and the rest timer stay in a notification, with Set done right there and a sound and vibration when rest is over.

AT THE TABLE
Today's meals sit next to the workout with calories and protein against your targets. Tap a meal done, or mark that you ate less or more.

TALK BACK
"Left knee twinged on lunges." "Still hungry after lunch." Notes on any set or meal go straight to your coach, who answers in Feedback and changes the plan.

THE LONG VIEW
Every version of your plan is kept. Four weeks of adherence, your streak, and weight, resting heart rate and sleep if you share them. Add manual entries and progress photos when you want to.

HEALTH CONNECT
FitLoop can read a daily summary from Health Connect (weight, resting heart rate, HRV, sleep, steps, active energy) and save your finished workouts there. Each is a switch, and you can say no.

ON YOUR HOME SCREEN AND IN VIEW
A home screen widget shows today's workout and meals and what's up next. Even Realities G2 glasses can show the same set hands-free between reps, and today's progress on the G2 Dashboard.

WHAT YOUR COACH SEES IS UP TO YOU
Check-ins, feedback notes, vitals and progress photos are separate switches. Health data never feeds advertising, and nothing tracks you across apps. Pounds or kilograms, your choice.

FitLoop shows the program your assistant writes; it is not medical advice. Check with a doctor before starting a new training or eating plan.

FITLOOP PRO
FitLoop is free to install and runs on FitLoop Pro: try it free for a week, then renew yearly, or unlock it once for good. One Pro covers your account everywhere: Android, iPhone, the web and your glasses. Manage or cancel it any time in Google Play.

## Data safety notes (from the Android code and the Worker, 2026-12-10)

Encrypted in transit: yes (release builds talk only to `https://fitloop.hejitech.workers.dev` and the
shared Supabase project over HTTPS; `core/…/Backend.kt` `BackendConfig.PRODUCTION`). No data is shared
with third parties; the only processors are the backend and Google Play (purchases). Accounts are created
by Google (or Apple) sign-in through the browser (PKCE); email sign-in is only for accounts FitLoop hands
out.

| Play data type | Collected | Why / where in the code | Required? |
| --- | --- | --- | --- |
| Email address | yes, stored | account (Supabase auth; `/api/settings` returns it) | required |
| User IDs | yes, stored | account id on every row | required |
| Health info + Fitness info | yes, stored | Health Connect daily summary (weight, resting HR, HRV, sleep, steps, active energy) as `/api/vitals` (`HealthConnect.kt`, `AppModel.syncHealth`); manual vitals on Progress; workout check-ins | optional (switches, Health Connect permission) |
| Photos | yes, stored | progress photos, `POST /api/photos` (`OtherScreens.kt` photo picker) | optional, off by default |
| Other user-generated content | yes, stored | check-ins, feedback notes, "About you" (goals, injuries, equipment, diet) | required for the app's purpose |
| Purchase history (Financial info) | yes, stored | Play Billing purchases sent to `POST /api/play/purchases`, verified by the Worker (`ProStore.kt`, `worker/play.ts`) | required to unlock Pro |
| Location, contacts, device or advertising IDs, analytics, crash logs | no | no location permission, no FCM, no analytics or crash SDK | - |

Purpose for all: app functionality (+ account management for email/user ID/purchases). Shared over MCP
only with the AI agent the user connects and allows (user-initiated, so not "sharing" under Play's
definition). **Deletion:** in the app, Settings › Delete my FitLoop data (`DELETE /api/account`), and on
the web; deletion URL https://fitloop.hejitech.workers.dev/privacy/ (the "Delete my FitLoop data"
section). **Advertising ID:** the merged release manifest
(`app/build/intermediates/merged_manifest/release/…`) has **no** `com.google.android.gms.permission.AD_ID`;
answer "No". Its permissions: INTERNET, ACCESS_NETWORK_STATE, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED,
VIBRATE, BILLING and seven Health Connect permissions (READ_WEIGHT, READ_RESTING_HEART_RATE,
READ_HEART_RATE_VARIABILITY, READ_SLEEP, READ_STEPS, READ_ACTIVE_CALORIES_BURNED, WRITE_EXERCISE), so
Play Console's **Health Connect declaration** (App content › Health apps / Health Connect permissions)
must list each with its use.

## Content rating notes

All Other App Types. Users interact with each other: **no** (only the user and their own AI agent). User
content shared with others: no. Location shared: no. **Digital purchases: yes** (FitLoop Pro through Play
Billing; no loot boxes). No gambling, violence or mature content. Gives no medical advice. Target audience
18+ (fitness and nutrition plans).

## Sign-in for review

Demo account `appreview+fitloop@hejitech.com` (production, `review.env`; password only in
`~/Credentials/review-accounts.env`, never here). On the sign-in screen tap "Sign in with email" below
Continue with Google. Every sign-in resets it to a sample plan. Make sure it has a Pro grant
(`scripts/grant_pro.sh fitloop --list`; not checked from here) so the reviewer gets past the paywall.

## Release notes (500), first production release

FitLoop is on Google Play.
• Your AI agent's workouts and meals, day by day
• Workout player with rest timer and form cues
• Notes to your coach and its answers in Feedback
• Health Connect summary and saved workouts
• FitLoop Pro: try it free for a week, then yearly or a one-time lifetime unlock

## Play Console state (2026-12-11)

Everything below is saved in the console; nothing is sent for review. Publishing overview: "Submit 11
changes for review" (managed publishing off: live as soon as Google approves). **Don't upload through
the API (play.mjs upload, the play-internal workflow, cut_release.sh) until it's sent:** the API sees
the console draft, and committing an edit would send it all for review.

- **Declarations:** privacy policy; sign-in details `appreview+fitloop@hejitech.com` (email sign-in,
  has Pro; **the password field is empty: the owner types it**; sharing with Google's testing partners
  off); ads none; advertising ID not used; government / financial none; health: Activity and fitness +
  Nutrition and weight management, with a justification for each of the 6 Health Connect read
  permissions (the daily summary sent to the user's own account as vitals); trader yes with the terms
  URL; target audience 18 and over; content rating All Other App Types with digital purchases (ESRB
  Everyone, "In-App Purchases").
- **Data safety:** encrypted in transit; OAuth accounts; deletion URL /privacy/. Collected, none
  shared: email + user IDs (required; functionality, account management), purchase history
  (optional), photos (optional), health info (optional), fitness info and other user content
  (required; functionality).
- **Store settings / listing:** Health & Fitness, info@hejitech.com, site. Listing text, icon, feature
  graphic, 6 phone, 4 + 4 tablet screenshots, the unlisted Play promo video
  (https://www.youtube.com/watch?v=RYPxzn2b7Zc), AI asset declaration "Don't label assets".
- **Pro on Play (created 2026-12-11, owner chose App Store prices):** `pro_annual` "FitLoop Pro
  (yearly)", base plan `yearly` $19.99/yr auto-renewing, 14-day grace, 175 regions; offer `free-week`
  (1-week free trial, new customers who never had this subscription); `pro_lifetime` "FitLoop Pro
  (lifetime)", purchase option `lifetime` $39.99, 174 regions. All active.
- **Play purchases verified by the Worker (2026-12-11):** play-publisher has "View financial data" +
  "Manage orders and subscriptions" on FitLoop, and the production Worker has the secrets
  `PLAY_SA_EMAIL` / `PLAY_SA_KEY` (from `~/Credentials/heji-play-publisher.json`, like Headway).
- **Staged production release:** United States only, phone 3627605 (1.4.0), notes below. Phone only:
  the Wear OS app isn't on Play yet.
