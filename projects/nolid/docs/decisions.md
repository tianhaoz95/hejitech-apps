# Decisions

**2026-11-28: the product.** The owner wanted a macOS tool that prevents sleep even with the lid
closed, then shaped it in conversation:

1. **Lid closed means `pmset disablesleep`.** `caffeinate` and power assertions don't hold a
   closed-lid Mac awake; only `pmset -a disablesleep 1` does, and it needs root. Because it's a
   global switch that stays on, nolid makes giving it back the core feature: a holder list, restore
   on every exit path, a helper that survives `kill -9` of the CLI, and never turning off a "sleep
   disabled" someone else set.
2. **A daemon with jobs, for agents.** Agents register work (MCP tools, Claude Code hooks, `nolid
   job`); the Mac sleeps after no active job for 30 minutes (the owner's number). Jobs are leases,
   not start/finish pairs: they also end with their process, their lease or their time limit, so a
   crashed agent can't hold the Mac awake.
3. **Three levels, one binary.** The owner: "the usage shouldn't depend on anything extra other
   than the cli itself". CLI alone works (`sudo` per run), `nolid install` adds the daemon, the
   iPhone app is the only other install.
4. **No internet, for privacy.** The owner ruled out push through a server. A local network was
   considered (phone hotspot, office Wi-Fi) but iOS suspends apps that aren't open and Local Push
   Connectivity doesn't run while the phone hosts a hotspot. Bluetooth fits the "laptop in the
   backpack, phone in the pocket" case: background wakes and state restoration work for a central.
   Messages are ChaCha20-Poly1305 with a key from the QR code. The watch gets the iPhone's
   notifications (with their buttons), so it needs no app.
5. **Distribution: a curl script first** (owner), from GitHub Releases, notarized Developer ID
   binary with a SHA-256. Homebrew, npm and a Claude Code plugin can come later.
6. **Not phased** (owner): the CLI, daemon, MCP, hooks, phone link and iPhone app ship together.

**Bluetooth runs as the user, not root.** macOS grants Bluetooth per responsible process; the root
daemon only switches sleep and keeps jobs, and `nolid agent` (a launchd agent, the same binary)
carries the phone link with an embedded Info.plist for the permission prompt.

**One version for everything.** The iPhone app's `MARKETING_VERSION` is the version; the CLI build
stamps it into the binary.
