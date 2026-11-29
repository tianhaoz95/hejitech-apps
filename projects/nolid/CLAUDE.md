# nolid

Keeps a Mac awake with the lid closed while work runs, then lets it sleep. One Swift binary (the
CLI, the root daemon, the MCP server for agents, the Claude Code hook and the Bluetooth phone link)
plus an iPhone app that shows the jobs, gets alerts (mirrored to Apple Watch) and a Live Activity.
No backend (`BACKEND=none`): nothing leaves the Mac except encrypted Bluetooth to the paired phone.
Decisions and their reasons: `docs/decisions.md`. Root `CLAUDE.md` has the monorepo rules.

## Layout

```
cli/Package.swift            SwiftPM: the `nolid` executable + the NolidKit library
cli/Sources/NolidKit/        shared with the iPhone app, no UI: Protocol (Job, Request, Snapshot,
                             Event, Notice), JobBook (jobs, leases, idle grace; pure), Safety
                             (battery/heat/bag rules; pure), Wire (pairing, ChaCha20-Poly1305
                             envelopes with replay protection, Bluetooth framing, BLE UUIDs)
cli/Sources/nolid/           main (commands), System (paths, pmset switch, power probe, SleepGuard),
                             Socket (Unix socket + client), Daemon, Foreground (+ the `_hold`
                             helper), MCP, Hook (+ `setup claude`), Agent (Bluetooth peripheral),
                             Install (launchd), QR, Info.plist (embedded: Bluetooth usage string)
cli/Tests/NolidKitTests/     unit tests
apps/ios/project.yml         XcodeGen: Nolid (iOS 26) + NolidLiveActivity; NolidKit from ../../cli
apps/ios/App/Sources/        NolidApp, Link/ (BLEClient, LinkModel, Notifier), Views/
apps/ios/LiveActivity*/      Lock Screen / Dynamic Island Live Activity
scripts/                     test_cli.sh (end to end, no root), build_cli.sh (universal, sign,
                             notarize, zip + sha256), release_testflight.sh, make_icon.swift
docs/                        site pages at /hejitech-apps/nolid/; docs/public/install.sh is the
                             curl installer (served at /hejitech-apps/nolid/install.sh)
```

## Commands

```sh
cd cli && swift build && swift test
scripts/test_cli.sh                 # the real binary end to end, fake pmset (never touches sleep)
scripts/build_cli.sh --unsigned     # universal release build → build/cli/
cd apps/ios && xcodegen generate && xcodebuild -project Nolid.xcodeproj -scheme Nolid \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

Test hooks (environment): `NOLID_FAKE_PMSET=<file>` replaces `pmset disablesleep` with a file
holding 0/1 and drops the root requirement; `NOLID_FAKE_POWER=<json>` replaces the battery, lid and
thermal sensors; `NOLID_SOCKET`, `NOLID_STATE_DIR`, `NOLID_USER_DIR` move the socket and state.
**Never run the real daemon or `nolid` without the fake on this Mac while testing**: it changes the
owner's sleep setting (which may already be disabled by another app; nolid preserves that).

## How it works

- **Sleep switch:** `pmset -a disablesleep 1` is the only thing that keeps a Mac awake with the lid
  closed (caffeinate and power assertions don't). It needs root. `SleepGuard` keeps a holder list in
  `/Library/Application Support/nolid/holders.json` under a file lock; the first holder records
  whether sleep was already disabled and the last one restores exactly that. Dead holders are
  dropped whenever anyone looks (daemon start, `nolid restore`, the next foreground run).
- **Foreground** (`nolid`, `nolid 3h`, `nolid -- cmd`): through the daemon when its socket answers
  (a job with the CLI's pid, no password); otherwise `sudo -v`, then `sudo -n nolid _hold --parent
  <pid>`, a root helper that holds sleep off until the parent exits (kqueue), its stdin closes or
  SIGTERM/SIGHUP. Ctrl-C is ignored by the helper so the parent cleans up first.
- **Daemon** (`nolid serve`, or launchd `com.hejitech.nolid` running `/usr/local/libexec/nolid/nolid
  _daemon`): Unix socket `/var/run/nolid.sock` (owner-only; peers checked with getpeereid), one JSON
  line per request. `JobBook` decides: awake while any job is open, then the idle grace (30 min
  default, `--idle`) after a job that ended normally; cancelled/abandoned/expired/stopped jobs skip
  the grace. Jobs end by finish, their pid exiting, their lease (agent jobs) or their time limit
  (12 h cap, +1 h from the phone). Safety (`Safety.check`, every 5 s): battery ≤ 10% on battery or
  critical heat stops every job and holds sleep on until it clears; lid closed + battery + phone
  says walking + serious heat sends the bag warning.
- **Agents:** `nolid mcp` (stdio JSON-RPC; tools start_job, update_job, finish_job, notify, status;
  jobs carry the MCP server's pid and a 60 min lease renewed by any tool call). `nolid hook` for
  Claude Code: UserPromptSubmit opens a job keyed by the session (pid = the nearest non-shell
  ancestor), Stop finishes it (notice "Done" + idle grace), Notification → needs_input notice,
  SessionEnd ends it quietly. The hook prints nothing (Claude would add it to the prompt) and always
  exits 0. `nolid setup claude` merges the hooks into ~/.claude/settings.json (backup kept) and runs
  `claude mcp add --scope user nolid -- <path> mcp`.
- **Phone link:** `nolid agent`, as the user (launchd agent `com.hejitech.nolid.agent`, or a child
  of `nolid serve`): a Bluetooth peripheral that follows the daemon (`subscribe`) and forwards
  snapshots and notices, sealed with the pairing key; phone commands allowed: status, sleep_now,
  extend, cancel, activity. `nolid pair` makes the key (`~/Library/Application Support/nolid/
  pairing.json`, 0600) and shows `nolid://pair?...` as a terminal QR code plus a 53-character code to type (Crockford base32 of
  the key and a checksum byte; the Mac's id is derived from the key, so the code is enough; the app
  takes the Mac's name from its first snapshot). Debug app builds accept `-pair <code or link>` at
  launch, so a test can pair the attached iPhone with `devicectl device process launch`. The iPhone app is a
  central with state restoration (`bluetooth-central` background mode), posts local notifications
  (shown on a worn watch with the same +1 hour / Let it sleep actions) and runs one Live Activity per
  Mac (started only while the app is in the foreground; updated from background wakes).
- **macOS Bluetooth permission is per responsible process.** Run from a terminal (or an agent's
  shell), `nolid agent` is attributed to that app, which crashes it if the app lacks a Bluetooth
  usage string. Under launchd the binary is its own responsible process and its embedded Info.plist
  (`-sectcreate __TEXT __info_plist`) supplies the string; macOS asks the owner once.

## Releasing

From the repo root: `scripts/cut_release.sh nolid --dry-run`, then `scripts/cut_release.sh nolid`.
It refuses until What's New (`apps/ios/App/Sources/Views/SettingsView.swift`, `WhatsNewView`)
describes the version, bumps `MARKETING_VERSION` in `apps/ios/project.yml` (the one version for
the app and the CLI) and publishes `nolid-v<version>`, which runs `nolid-cli-release.yml` (universal
binary, Developer ID, notarized; attaches `nolid-<v>-macos.zip`, `.sha256` and `install.sh`) and
`nolid-testflight.yml`. `install.sh` and `nolid update` take the newest `nolid-v` release (never
`releases/latest`, which is Waypack's). A bare binary can't be stapled: Gatekeeper checks the
ticket online, and curl downloads aren't quarantined anyway.

## Pitfalls

- The zip must hold the bare binary at its root (`zip -X`, not `ditto --keepParent`, which added
  the parent folder and an AppleDouble file).
- `build_cli.sh` stamps the version into `System.swift` and restores it on exit: don't edit that
  file while a release build runs.
- Don't print anything from `nolid hook`, and don't let it fail: it runs on every prompt.
