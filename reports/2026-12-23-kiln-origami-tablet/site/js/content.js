// The report's config and its design blocks. The page text lives in index.html.
window.REPORT = {
  key: "2026-12-23-kiln-origami-tablet-v1", dir: "reports/2026-12-23-kiln-origami-tablet", repo: "tianhaoz95/hejitech-apps", port: 8850,
  title: "Origami on a real device, and three dsh gaps closed",
  project: "projects/kiln",
  context: [
    "projects/kiln/CLAUDE.md",
    "projects/kiln/docs/decisions.md (#32 GSI, #33 photos, #34 wide Home, #35 model per conversation, #36 slash commands, #37 image defaults)",
    "projects/kiln/docs/dsh-gaps.md",
    "projects/kiln/aosp/README.md (Real devices)",
  ],
  brief: "Autonomous 4-hour block: find the next thing that makes Origami (the agent-native phone OS) better and build it; then continue the dsh-gap work (what desktop dsh has that the phone lacks).",
  nextSteps: ({ ticks }) => [
    `Read the report at ${window.REPORT.dir} (serve: ${window.REPORT.dir}/script/serve.sh).`,
    "The work is uncommitted in the clone ~/dev/hejitech-apps (branch claude/kiln-tablet-home); commit or merge it only if the reader says so.",
    ticks.total ? `${ticks.done} of ${ticks.total} checklist items are done; pick up from the first open one.` : "",
    "Act on the reader's notes, then update the report so it stays the record.",
  ].filter(Boolean),

  blocks: {
    photo: {
      kind: "flow", title: "How a photo reaches the model",
      note: "New pieces in green. dsh stores every image as an attachment before the model sees it; on Android that needed the sharp stand-in and the sync patch.",
      today: {
        nodes: [
          { id: "box", label: "Conversation box", sub: "text only", col: 0, row: 0, type: "ui" },
          { id: "acp", label: "ACP client", sub: "core/acp/Acp.kt", col: 1, row: 0 },
          { id: "dsh", label: "dsh on the phone", sub: "dsh-acp", col: 2, row: 0 },
          { id: "m", label: "Model", sub: "local or DeepSeek", col: 3, row: 0, type: "model" },
        ],
        edges: [{ from: "box", to: "acp", label: "text" }, { from: "acp", to: "dsh", label: "session/prompt" }, { from: "dsh", to: "m" }],
      },
      proposed: {
        nodes: [
          { id: "pick", label: "Photo picker", sub: "no permission", col: 0, row: 0, type: "ui", state: "new" },
          { id: "prep", label: "Photos.prepare", sub: "≤1568 px JPEG, no EXIF/ICC", col: 0, row: 1, state: "new" },
          { id: "box", label: "Conversation box", sub: "thumbnails, up to 4", col: 1, row: 0, type: "ui", state: "changed" },
          { id: "acp", label: "ACP client", sub: "image blocks", col: 1, row: 1, state: "changed" },
          { id: "dsh", label: "dsh on the phone", sub: "attachment store", col: 2, row: 1, state: "changed" },
          { id: "shim", label: "sharp stand-in", sub: "runtime/shims/sharp.cjs", col: 2, row: 0, state: "new" },
          { id: "vis", label: "Ollama /api/show", sub: "\"vision\"?", col: 3, row: 0, state: "new" },
          { id: "m", label: "Model that sees", sub: "lfm3-omni", col: 3, row: 1, type: "model" },
        ],
        edges: [
          { from: "pick", to: "prep", state: "new" }, { from: "prep", to: "box", state: "new" },
          { from: "box", to: "acp", label: "text + photos" }, { from: "acp", to: "dsh", label: "session/prompt" },
          { from: "dsh", to: "shim", label: "headers", state: "new" }, { from: "dsh", to: "m" },
          { from: "vis", to: "dsh", label: "KILN_LOCAL_VISION", state: "new" },
        ],
      },
    },
    gaps: {
      kind: "table", title: "Next dsh gaps, in order", note: "From docs/dsh-gaps.md. S/M is effort. Photos (#33), model + effort (#35) and slash commands (#36) are done.",
      head: ["Gap", "Why it's missing", "Effort", "Gives"],
      rows: [
        ["Conversation list", "not wired: session/list + Origami's saved timelines", "M", "reopen past conversations"],
        ["Read-aloud on replies", "not wired: the broker already speaks", "S", "hands-free answers"],
      ],
    },
  },
};
