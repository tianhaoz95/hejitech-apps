# nolid

Keep your Mac awake with the lid closed while a build or an AI agent works, know on your iPhone and
Apple Watch when it's done, and let it sleep again on its own.

```sh
curl -fsSL https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh | sh
```

Three ways to use it, each adding to the last; none needs anything but the `nolid` command:

| | What | How |
|---|---|---|
| CLI only | Awake until Ctrl-C, for a while, or while a command runs | `nolid`, `nolid 3h`, `nolid -- make release` (asks for your password) |
| + daemon & agents | Agents open and finish jobs; the Mac sleeps 30 min after the last one | `nolid install` once, then `nolid setup claude` or `claude mcp add nolid -- nolid mcp` |
| + iPhone app | Alerts on the phone and watch, a Live Activity, "+1 hour" and "Let it sleep" | `nolid pair`, scan the code with the nolid app |

nolid always gives sleep back: when work ends (after the idle time), when a job hits its limit, on
low battery or heat, and when it stops in any way. It never turns off a "sleep disabled" it didn't
turn on. No account and no servers: the phone talks to the Mac over Bluetooth, end-to-end encrypted.

Developer notes: [`CLAUDE.md`](CLAUDE.md). Docs: https://tianhaoz95.github.io/hejitech-apps/nolid/
