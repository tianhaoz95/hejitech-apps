# Support

**The Mac still sleeps with the lid closed.** Run `nolid status`. It says whether the daemon runs and
why the Mac may sleep (for example "Battery at 8%"). Without the daemon, `nolid` needs your password
each time.

**Sleep stays disabled after nolid.** `sudo nolid restore` puts it back. If sleep was disabled before
nolid by another app, nolid leaves it so; `sudo nolid restore --force` turns it on anyway.

**The iPhone app says "Out of range".** The phone talks to the Mac over Bluetooth: keep it within
about 10 m. Check that `nolid install` was run (it starts the phone link) and that macOS allowed nolid
to use Bluetooth (System Settings › Privacy & Security › Bluetooth). Logs:
`~/Library/Logs/nolid-agent.log`.

**Pair again / stop a phone.** `nolid pair --reset` makes a new key; every phone must scan (or type the code) again.

**Remove nolid.** `nolid uninstall --all`.

Report a problem or ask a question: [GitHub issues](https://github.com/tianhaoz95/hejitech-apps/issues).
