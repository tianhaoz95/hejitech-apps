---
layout: home
hero:
  name: "nolid"
  text: "Close the lid. Keep working."
  tagline: "Your Mac stays awake with the lid closed while a build or an AI agent works, tells your iPhone and Apple Watch when it's done, and sleeps again on its own."
  image:
    src: /nolid/icon.png
    alt: nolid
  actions:
    - theme: brand
      text: Agents
      link: /agents
    - theme: alt
      text: Privacy
      link: /privacy
    - theme: alt
      text: Support
      link: /support

features:
  - title: Just the command
    details: "nolid keeps the Mac awake until Ctrl-C, nolid 3h for a while, nolid -- make release while a command runs. Sleep comes back the moment it ends, however it ends."
  - title: Made for agents
    details: "One daemon, an MCP server and Claude Code hooks: the Mac stays awake while the agent works and sleeps 30 minutes after the last job. Battery, heat and time limits always win."
  - title: On your wrist, not on the internet
    details: "The nolid iPhone app shows the jobs, sends done / failed / needs-you alerts to your watch and puts the Mac to sleep with one tap, over end-to-end encrypted Bluetooth. No account, no servers."
---

## Install

```sh
curl -fsSL https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh | sh
```

The script downloads the signed, notarized binary from GitHub Releases, checks its SHA-256 and puts
it in `/usr/local/bin` (`| sh -s -- --user` for `~/.local/bin`, `| sh -s -- 0.1.0` for a version).
`nolid update` installs the newest release; `nolid uninstall --all` removes everything.

## Three levels, one command

```sh
nolid                        # awake (lid closed too) until Ctrl-C; asks for your password
nolid 90m                    # for a while
nolid -- ./train.sh          # while a command runs; its exit code is passed through
nolid status                 # what's holding it, battery, lid, heat

nolid install                # the daemon, once: no more passwords, agents and the phone
nolid setup claude           # Claude Code keeps the Mac awake while it works
nolid job start "nightly build" --for 3h      # prints a job id
nolid job finish j_ab12cd --summary "all green"
nolid sleep-now              # end every job, sleep normally

nolid pair                   # QR code (or a code to type) for the nolid iPhone app
```

## When the Mac sleeps again

- The work ends: the last job finishes, then the **idle time** (30 minutes, `nolid install --idle 45m`)
  passes with no new job. Stopping a job by hand (Ctrl-C, Stop, Let it sleep) skips the idle time.
- A job hits its time limit (12 hours unless you give one, `+1 hour` from the phone).
- An agent's job hears nothing for its lease (60 minutes), or its process exits.
- The battery reaches 10% on battery power, or the Mac gets critically hot. nolid stops every job and
  holds off until it charges or cools.
- nolid itself stops in any way: Ctrl-C, closing the terminal, `kill -9` (a helper notices),
  `nolid uninstall`, a crash (the next `nolid` or the daemon's restart puts sleep back).

If sleep was already disabled before nolid (another app, or `pmset` by hand), nolid leaves it that way.

## How it works

```
 agent ──MCP──▶ nolid mcp ─┐
 Claude Code ──hook──────▶ │   Unix socket    ┌────────────── nolid daemon (root) ──────────────┐
 nolid / nolid job ──────▶ ├────────────────▶ │ jobs · leases · idle time · battery/heat rules │
                           │                  │ pmset disablesleep 1 / back to what it was     │
 nolid agent (you) ◀──events──────────────────┴────────────────────────────────────────────────┘
      │ Bluetooth LE, ChaCha20-Poly1305 with the pairing key
      ▼
 nolid iPhone app ── notifications ──▶ Apple Watch     Live Activity on the Lock Screen
```
