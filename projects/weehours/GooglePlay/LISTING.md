# Wee Hours on Google Play

Play app "Wee Hours: Hands-Free Baby Log", package `com.hejitech.weehours`, app ID `4973129376279509482`
(HEJI TECH LLC console). Phone + Wear OS in one listing. Screenshots are the current Android Debug app on
the emulator with demo data and no account (a local-only household "The Parks", baby Mia, 4 weeks: about
27 hours of feeds, diapers, naps and a weight written into the app's own on-device database), never
production data; the Wear OS shots are the watch app on the Wear OS round emulator showing the same
household's status as the phone would send it. Status bar in SystemUI demo mode. `phone/` (1080×1920),
`tablet-7in/` (1080×1920 at 270 dpi), `tablet-10in/` (1440×2560 at 280 dpi), `wear/` (454×454),
`icon-512.png` (the App Store icon art), `feature-graphic-1024x500.png` (rendered from HTML: icon, name,
one line). Text adapted from `apps/ios/AppStore/description.txt`, without what Android lacks or does
differently (see the notes at the end).

- **Category:** Parenting · **Contact:** info@hejitech.com · **Website:** https://weehours.hejitech.workers.dev/
- **Privacy policy:** https://weehours.hejitech.workers.dev/privacy/ · **Terms:** https://weehours.hejitech.workers.dev/terms/
  (both returned 200 on 2026-12-10; support https://weehours.hejitech.workers.dev/support/, account page
  https://weehours.hejitech.workers.dev/account/ too)

## Title (30)

Wee Hours: Baby Log by Voice

(Play\'s app-name check flags "Free" in "Hands-Free" as a price keyword, so the Play title differs from the App Store name.)

## Short description (80)

Log feeds, diapers and sleep by voice or one tap, shared with everyone at home.

## Full description (4000)

Wee Hours is a baby log you can use with your hands full.

Say "finished the bottle, about 90 ml" or "dirty diaper" and it's logged. Or tap once on the Now screen. At 3 a.m., the red Night mode keeps the screen dim and the big buttons within reach of one thumb.

LOG ANY WAY
• Voice, in English or Chinese, from the app or the Speak widget
• One tap on the Now screen, or the one-handed thumb dock
• Your Wear OS watch: buttons, or tilt mode with just the watch arm
• A Wear OS tile with your baby's status, and watch face complications that start Speak or tilt mode in one tap
• Even Realities G2 glasses and R1 ring

ONE LOG FOR THE WHOLE HOUSEHOLD
• Partners and caregivers see every entry within seconds
• "Sleeping 45m · left next · diaper 1h10m ago" at a glance
• Who's on duty, shift notes and gentle reminders
• A caregiver pass for a grandparent or sitter, no account needed
• Twins and siblings, and the weeks before birth (kick counts)

TRACK WHAT YOU NEED
Feeds (bottle, breast, pumping, solids), diapers, sleep, growth, and optional care, health and activity entries like baths, medication, temperature and tummy time. Turn on only what you use. A day grid and timeline show the rhythm; a pediatrician summary sums up the last week.

ON YOUR HOME SCREEN
Widgets for your baby's status, everyone in the household, and one tap to speak.

YOURS
• Use it without an account, or sign in with Google to sync
• Photos on entries, CSV export
• Ask your own AI assistant "when did she last eat?"
• Nothing about your baby is sold or used for ads

Wee Hours records what happened. It doesn't give medical advice.

## Data safety notes (from the Android code, 2026-12-10)

Encrypted in transit: yes (production is the shared Supabase project and the Worker over
HTTPS; `core/…/Sync.kt` `BackendConfig.production`). Nothing is shared with third parties or used for ads.
Without an account, everything stays on the phone (SQLite in app storage, `allowBackup="false"`); the rows
below apply once someone signs in with Google (release builds have no email sign-in).

| Play data type | Collected | Why / where in the code | Required? |
| --- | --- | --- | --- |
| Email address | yes, stored | account (Supabase auth) | optional (only with sync) |
| User IDs | yes, stored | account and household member ids on every event | optional (only with sync) |
| Name | yes, stored | caregiver display names, children's names (household settings) | optional (only with sync) |
| Health info | yes, stored | the baby's feeds, diapers, sleep, growth, medication, temperature, symptoms, doctor visits (the event log, `Sync.kt` `/rest/v1/events`) | optional (only with sync) |
| Photos | yes, stored | photos attached to entries, uploaded to the household's storage (`AppModel.kt` `uploadPhoto`) | optional |
| Other user-generated content | yes, stored | notes, shift notes, voice transcripts (capture rows, `pushCaptures`) | optional |
| App info and performance › Other / Email | only when the user sends one | Settings › Send Feedback / Report Bug posts the message, an optional contact email, app version, OS version and device model to HEJI's FeedbackKit service (`FeedbackReporting.kt`, HTTPS) | optional, user-initiated |
| Audio | no | the Android app records only for on-phone recognition; audio files stay in app storage, nothing uploads them (`uploadAudio` is never called) | - |
| Location, contacts, device or advertising IDs, analytics, crash logs | no | no such permissions, no FCM, no analytics or crash SDK (the `feedback-kit` library is a dependency but unused in code and adds no manifest entries) | - |

Purpose for all: app functionality (+ account management for email/user ID). **Voice:** Android's
`SpeechRecognizer` (the phone's system speech service, usually Google's) turns speech into text, so the
iPhone wording "audio never leaves your phone / works offline" is **not** true on Android and was left
out; the privacy policy says audio "never reaches our servers", which still holds for HEJI, but it should
mention the system recognizer for Android. **Deletion:** the Android app has **no** in-app "Delete account
& data" (the iPhone app does; `SettingsView.kt` only signs out). Deletion URL for the form:
https://weehours.hejitech.workers.dev/account/ (Delete account & data, returns 200). Play's account
deletion policy also wants an in-app path for apps that create accounts: add one before production.
**Advertising ID:** the merged release manifest has **no** `com.google.android.gms.permission.AD_ID`;
answer "No". Its permissions: INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, CAMERA, POST_NOTIFICATIONS,
VIBRATE, FOREGROUND_SERVICE, RECEIVE_BOOT_COMPLETED, WAKE_LOCK. The release manifest also keeps
`android:usesCleartextTraffic="true"` (for the debug local stack); production is HTTPS only, but it's
worth limiting to debug.

## Content rating notes

All Other App Types. Users interact: **yes, limited** (a household shares one log with partners and
caregivers they invite by code or caregiver pass; shift notes are visible to the household; no public
content, no chat with strangers). User content shared publicly: no. Location shared: no. Digital
purchases: **no** (the Android app sells nothing; Wee Hours Pro exists only on iPhone). No ads. Target
audience: parents, 18+.

## Sign-in for review

No sign-in needed: on first launch choose New Household and Start Logging (a local-only household), and
every logging screen, the timeline, widgets and the watch work without an account. Cloud features
(partner invites, glasses pairing, agent tokens) need Google sign-in; Wee Hours has **no** App Review demo
account (`review-accounts.md` lists none for it), and Android has no email sign-in in release builds, so
for "App access" answer that all functionality is available without special access, or create a review
account first (skill `heji-review-account`) if Google asks for the synced features.

## What the iPhone text has that Android doesn't (left out)

- "Speech is transcribed and understood on your iPhone, works offline, and the audio never leaves your
  phone": Android uses the system speech recognizer (`VoiceService.kt`), not on-device Whisper + Laya.
- Spanish voice: Android offers Auto (bilingual), English and Chinese only.
- Siri, Control Center, Lock Screen widgets: no Android counterpart (the three home screen widgets are kept).
- Sign in with Apple: Google only.
- Wee Hours Pro (14-day trial, $2.99/mo, $19.99/yr, $39.99 lifetime): no Play Billing in the Android app.

## Known app issues seen while capturing (not fixed here)

- Now › Today's Rhythm always shows 0 diaper changes: `HomeView.kt` counts `type.startsWith("diaper.")`
  but diaper events are type `"diaper"`. Visible in the tablet Now screenshots.
- Now › Growth card says "No growth measurements logged yet" right after a weight entry.
- The Feed card's Start / More buttons wrap mid-word ("Star t") at phone width (visible in `phone/01-now.png`).

## Release notes (500), first production release

Wee Hours is on Google Play, with its Wear OS app.
• Log feeds, diapers and sleep by voice or one tap
• One shared log for everyone at home, with who's on duty
• Night mode for 3 a.m. feeds
• Tilt mode on your watch, and Even G2 glasses
• Use it without an account, or sign in with Google to sync

## Play Console state (2026-12-11)

Everything below is saved; nothing is sent. Publishing overview: "Submit 13 changes for review".

- **Declarations:** privacy policy; sign-in details still "No" (no account needed: New Household →
  Start Logging). The reviewers' demo account exists since 2026-12-11 (`appreview+weehours@hejitech.com`,
  password in `~/Credentials/review-accounts.env`, instructions `REVIEW_NOTES` in `review.env`): **the
  owner switches App access to it and types the password**, once main is pushed so the Worker serves
  `/api/review-sign-in`; ads none; advertising ID not
  used; government / financial none; health: Sleep management + Nutrition and weight management;
  trader yes with /terms/; target audience 18 and over; content rating All Other App Types, users
  interact (invited household only, can block) (ESRB Everyone, "Users Interact").
- **Data safety:** encrypted in transit; accounts by OAuth and username/password; deletion URL
  https://weehours.hejitech.workers.dev/account/ ("Delete account & data" on the web, and in the Android app
  since build 3653235: Settings → Data, Support & Account). Collected only after Cloud Sign-In, all optional, none shared: name,
  email, user IDs, health info (the baby's log), photos, other user content, diagnostics (bug
  reports to FeedbackKit).
- **Store settings / listing:** Parenting, info@hejitech.com, site; title "Wee Hours: Baby Log by
  Voice"; text, icon, feature graphic, 6 phone, 4 + 4 tablet, 3 Wear OS screenshots; AI declaration
  "Don't label assets". Wear OS form factor opted in.
- **Staged production release:** United States only, phone 3653235 and Wear OS 3644725 (1.2.0).
  3653235 (built by hand 2026-12-11) adds "Sign in with email" for the review account, in-app account
  deletion, the Worker URL fix (weehours.app → weehours.hejitech.workers.dev), the Today's Rhythm
  diaper count and the Feed tile's one-line buttons. Don't upload through the API until it's sent
  (managed publishing is off: a committed edit sends the draft).
