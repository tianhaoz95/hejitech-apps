# Kiln

**A phone with no apps.** You talk to an agent that *is* the phone's operating system. It uses the
camera, location, alarms, texts and your data through a capability broker that asks you first, and
when you want something again (a timer, a list, a tracker) it builds it: a small plugin it writes,
tests and installs with your approval. The screen is an agent console like Claude Code or the
DeepSeek Harness desktop app (conversation, tool calls, approvals); a browser surface only
*presents* what the agent made.

Built on [DeepSeek Harness](https://www.npmjs.com/package/@deepseek-ai/dsh) (`dsh`), running on the
phone itself.

| | |
|---|---|
| **Phase 1**: `apps/android` | Kiln as the home screen of a stock Android phone (Kotlin, Compose). dsh runs on-device on Node (Termux build), the agent talks to it over ACP, and Kiln hosts an MCP server for the phone. |
| **Phase 2**: `aosp/` | Kiln as the system: an AOSP product for Cuttlefish arm64 where Kiln is a persistent privileged system app with pre-granted permissions, and there is no launcher and no stock apps. |

Models: quick phone actions run on a model bundled in the app (Liquid AI's LFM3 Omni 2B, on the
phone's CPU, offline); building plugins uses DeepSeek (add your API key in Settings) or any
OpenAI-compatible server (e.g. Ollama). No backend, no account: everything stays on the phone
except calls to the main model you chose. Light and dark themes (Settings → Appearance).

Developer guide: [`CLAUDE.md`](CLAUDE.md). Decisions: [`docs/decisions.md`](docs/decisions.md).
Phase 2 build: [`aosp/README.md`](aosp/README.md).
