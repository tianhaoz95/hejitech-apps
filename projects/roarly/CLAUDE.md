# Roarly

An iPhone + Apple Watch app that listens while a parent tells a story and adds sound effects at the
right moment: the lion roars when it jumps out, rain falls when it starts to pour, a tiger running
away stays quiet. Purely local (`BACKEND=none`): no account, no backend, no data collection.
Decisions and their reasons: `docs/decisions.md`. Root `CLAUDE.md` has the monorepo rules.

## Layout

```
apps/ios/project.yml        XcodeGen (Roarly.xcodeproj is git-ignored): Roarly (iOS 26), RoarlyWatch
                            (watchOS 26, embedded), RoarlyLiveActivity (ActivityKit widget extension),
                            RoarlyUITests
apps/ios/RoarlyKit/         Swift package, no UI: SoundCatalog, TextNormalizer, CueMatcher,
                            ContextJudge, StoryEngine, DirectorPrompt, WatchLink (+ tests, story eval)
apps/ios/App/Sources/       AppModel (ties it together), Audio/AudioHub, Listening/SpeechListener,
                            Director/SmallModelDirector, LiveActivity/StoryLiveActivityController,
                            Store/ProStore, Watch/PhoneWatchBridge, Views/*, Debug/DebugFlags
apps/ios/App/Resources/     Sounds/*.m4a + CREDITS.txt (built by tools/build_sounds.py),
                            ML/RoarlyDirector*.mlmodel (en, es, zh; ~1.3 MB each)
                            (Qwen3-0.6B-4bit is downloaded on demand via HubApi, not bundled)
apps/ios/LiveActivity/      Lock Screen & Dynamic Island Live Activity extension (+ LiveActivityShared/)
apps/ios/Watch/Sources/     WatchModel (remote + speaker), WatchViews
apps/android/               Gradle project (Kotlin + Jetpack Compose + Wear Compose):
                            core/ (RoarlyKit port: SoundCatalog, TextNormalizer, Lexicon, CueMatcher,
                            ContextJudge, StoryEngine, WatchLink + JUnit story eval tests),
                            app/ (Android phone app: AudioHub, SpeechListener, StoryListeningService,
                            PhoneWatchBridge, Compose storybook UI),
                            wear/ (Wear OS companion app: WatchAudioHub, WatchBridge, Wear Compose UI).
                            Sounds and Lexicons are synced from apps/ios/ at build time (no duplication).
tools/                      build_sounds.py, classify_sound.swift (Apple's sound classifier as a
                            judge), make_icon.swift
evals/                      director_cases.json + director_eval.py (mlx-lm, bundled model),
                            apple_director_eval.swift (Apple's model on a Mac), stories/ (texts +
                            key.json for scripts/device_story_eval.sh)
ml/                         generate.swift (Apple's model writes labeled sentences), train.swift
                            (Create ML → App/Resources/ML/RoarlyDirector.mlmodel)
scripts/                    fetch_model.sh, release_testflight.sh, asc_build_status.swift
docs/                       site pages (privacy, support, decisions) at /hejitech-apps/roarly/
```

## Commands

```sh
cd apps/ios/RoarlyKit && swift test           # engine, matcher, story eval, catalog ↔ sound files
scripts/fetch_model.sh                        # once per checkout (335 MB)
cd apps/ios && xcodegen generate
xcodebuild -project Roarly.xcodeproj -scheme Roarly -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build

# Android + Wear OS (Gradle 8.11 needs JDK 17)
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
cd apps/android && ./gradlew :core:test :app:assembleDebug :wear:assembleDebug -q
cd apps/android && ./gradlew :app:lintVitalRelease :wear:lintVitalRelease :app:assembleDebug :wear:assembleDebug -PminifyDebug -q
```

On the attached iPhone (preferred): build `-destination generic/platform=iOS` with the ASC key flags
(`-allowProvisioningUpdates -authenticationKey…`), `xcrun devicectl device install app`, then launch
with `xcrun devicectl device process launch --console com.hejitech.roarly -- <flags>`. The app logs
every decision as `[Roarly …]` lines.

Debug launch flags (`App/Sources/Debug/DebugFlags.swift`): `-skipOnboarding`, `-resetOnboarding`,
`-proUnlocked`, `-pocket` (Pocket mode after `-autoListen`), `-modesHelp`, `-mode play|bedtime`, `-automation auto|balanced|ask`, `-showPaywall`, `-autoListen`,
`-demoStory` (scripted story through the real decision path, no mic), `-selfTest` (small model on the
director cases, logs answers + latency), `-listenFile <name>` (a recording copied into the app's
Documents with `devicectl device copy to --domain-type appDataContainer` is streamed through the
real SpeechAnalyzer instead of the mic: tests on-device speech without the permission prompt).

## How a decision is made

1. `SpeechListener` streams the mic (16 kHz via the analyzer's best format) into `SpeechAnalyzer`
   with `SpeechTranscriber` (`DictationTranscriber` on iPhones without it); the catalog's words are
   contextual strings. Partial ("volatile") and final text both go to `AppModel.heard`.
2. `StoryEngine.ingest` finds mentions (`CueMatcher`: triggers, inflections, multi-word phrases,
   shared sound words like "roared" go to the most recent matching cue) and scores each with
   `ContextJudge` (negation, leaving/asleep/quiet after, remembering before, arriving/acting, the
   sound word itself → 0.95). Thresholds per `Automation`, a bit stricter in Bedtime.
3. Sure → `.play` / `.startAmbient` at once, often from partial text (~1 s before the sentence
   ends). Unsure → `.suggest` (card on phone and watch, 9 s). Final unsure → `reviews` for
   `SmallModelDirector`: Apple's model where available, else the story-sense classifier
   (`RoarlyDirector.mlmodel`, P(play) ≥ 0.6 plays, ≤ 0.4 drops, between leaves the card up); the
   bundled 0.6B LLM only when opted in. 2.5 s limit; no answer leaves the card up. "The rain stopped", "the sun came out", "the end/good night" stop loops.
4. `AudioHub`: one `AVAudioEngine` with voice processing on the input (echo cancellation uses our
   own output as reference), a pool of one-shot player nodes, one looping node per bed with fades.

## Story languages

Every story language is one file, `RoarlyKit/Sources/RoarlyKit/Lexicons/<id>.json`, like an i18n
catalog; no code names a language (`StoryLanguage` is a struct loaded from those files; Settings ›
Story language lists them; the default follows the phone's language via `languageCodes`;
`-language <id>`). `SoundCatalog` holds what is the same everywhere (id, emoji, files, loudness);
each lexicon maps every cue id to its `words` (names) and `sounds` (noises), plus how the language
is read: `negations`/`notNegations`, `arrivals`, `departures`, `memories`, `askBefore`/`askAfter`,
`blockers` (words that contain a name but aren't it, e.g. "马上"), `stopWords`, `clearSkies`,
`goodnight`/`notGoodnight`, `plurals` (singular → plural endings), `interjections`,
`negationSuffixes`, `reach` (token windows), `speechLocales`, `storySenseClassifier` (the
classifier is English-only; other languages use Apple's model or a tap) and
`holdNamesAtEndOfPartial` (for scripts without spaces). Tokens are accent-folded and every Han
character is a token (Traditional → Simplified), which is script-level and needs no language code.

**Adding a language:** copy `es.json` to `<id>.json`, translate every cue and list, set the
locales; add `Tests/RoarlyKitTests/Resources/stories_<id>.json` (the eval runs every lexicon and
fails without it; another test fails if a cue has no words); `swift test`; then check on the iPhone:
render a story with `say -v <voice>` (`[[slnc 900]]` between sentences and 3 s of silence at the
end, or the last final never comes), copy it into Documents, run `-language <id> -listenFile …`
(the first run downloads the speech model, ~20 s). `-settings` opens Settings.

## Pitfalls

- **MLX never runs in the Simulator** (Metal allocator abort): `SmallModelDirector.builtInAvailable`
  is false there. Test the bundled model on the device (`-selfTest`).
- **The bundled 0.6B is weak at this task** (chance on the director eval). Don't make it the default
  without re-running `evals/director_eval.py`; Apple's model scored 18/22, the classifier 20/22.
- **Retraining the classifier** (Mac with Apple Intelligence): `swiftc -O -o build/gen ml/generate.swift
  && build/gen build/director_data.jsonl 8`, then `swift ml/train.swift build/director_data.jsonl
  apps/ios/App/Resources/ML/RoarlyDirector.mlmodel bert`. Keep `DirectorPrompt.masked` and
  `ml/train.swift`'s `mask` in step.
- **Device story eval**: render stories with Kokoro: `uv venv --python 3.12 build/tts && uv pip
  install --python build/tts/bin/python mlx-audio "misaki[en]" soundfile` plus the spaCy
  `en_core_web_sm` wheel, then `VIRTUAL_ENV=build/tts build/tts/bin/python tools/tts_say.py af_heart
  build/voices/farm_af_heart.wav evals/stories/farm.txt`; then `scripts/device_story_eval.sh <udid> build/voices/*.wav`.
- **Audio tap blocks are built off the main actor** (`AudioHub.makeTap`, `SpeechListener.makeFeeder`):
  a closure formed in a `@MainActor` method and run on the audio thread trips isolation checks.
- **Sounds**: every catalog file must exist (RoarlyKit `SoundFileTests`). Add a sound in
  `tools/build_sounds.py` (with its credit) and the cue's `files`; keep the watch app under 75 MB
  (it bundles the same Sounds folder, ~7 MB now). `python3 tools/build_sounds.py <sources> <name>…`
  rebuilds only those sounds (the sources folder isn't committed; get each file from the URL in
  its credit). Only CC0, public domain and CC BY: never SA or NC. Wikimedia's file server answers
  429 for ~10 min after a few downloads; wait it out rather than retry fast. Pick clip windows with
  `tools/classify_sound.swift`, and check the built file with it too.
- **Voice processing posts a configuration change ~0.4 s after the engine starts.** Rebuilding the
  engine in response re-enables voice processing and loops ("Getting ready" ↔ "Listening", 0.1.0).
  `AudioHub.handleConfigurationChange` resumes the same engine in place; full restarts are capped.
  The log line "microphone audio is flowing" proves the mic reaches the analyzer after a (re)start.
- **Logs go to stderr** (`log()`): `devicectl … --console` doesn't show the app's stdout.
- **UI tests on the iPhone** need Settings › Developer › Enable UI Automation; otherwise
  "Timed out while enabling automation mode".
- What's New (`Views/WhatsNewView.swift`) must describe a version before `cut_release.sh` will cut it.

## Releasing

`scripts/cut_release.sh roarly --dry-run`, then `scripts/cut_release.sh roarly` from the repo root.
It bumps `MARKETING_VERSION` in `apps/ios/project.yml` and publishes `roarly-v<version>`, which runs
`.github/workflows/roarly-testflight.yml` (fetches the model, archives Roarly with RoarlyWatch,
uploads, waits for Apple's verdict). App Store Connect app: "Roarly: Story Sound Effects"
(6836171344, bundle `com.hejitech.roarly`). Pro products: `com.hejitech.roarly.pro.yearly`
(subscription, 1-week free trial) and `com.hejitech.roarly.pro.lifetime`.
