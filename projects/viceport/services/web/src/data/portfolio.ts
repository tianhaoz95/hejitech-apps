export interface PortfolioLink {
  label: string;
  url: string;
  primary?: boolean;
}

export interface PortfolioProject {
  id: string;
  name: string;
  tagline: string;
  description: string;
  platforms: string[];
  highlights: string[];
  accentColor: string;
  links: PortfolioLink[];
}

export interface SkillGroup {
  category: string;
  items: string[];
}

export interface TimelineEntry {
  period: string;
  title: string;
  subtitle: string;
  summary: string;
}

export const OWNER = {
  name: "Tianhao Zhou",
  handle: "tianhaoz95",
  company: "HEJI TECH LLC",
  location: "San Francisco Bay Area",
  role: "Founder & Full-Stack Systems Builder",
  headline: "Building small, offline-first, AI-native apps across every screen.",
  bio: [
    "I design and ship focused software products under HEJI TECH LLC — spanning iPhone, Apple Watch, Android, macOS, Even G2 smart glasses, Chrome extensions, and edge-native Cloudflare Workers.",
    "My engineering philosophy is simple: apps should do one job extraordinarily well, keep working when the network disappears, respect privacy with on-device AI, and welcome your own AI assistant through open Model Context Protocol (MCP) servers.",
    "Viceport is my interactive Vice City-inspired portfolio — drive around the island, hit a few neon stunt ramps, tune the synthwave radio, or open Classic View anytime for the 30-second version.",
  ],
  principles: [
    {
      title: "Offline-First",
      body: "Trips open without signal; logs live on the device and sync when they can. The network is a bonus, not a dependency.",
    },
    {
      title: "MCP-Native",
      body: "Products expose typed MCP servers with proper OAuth 2.1 so Claude, Gemini, ChatGPT, and Codex can collaborate on your data.",
    },
    {
      title: "On-Device AI",
      body: "Voice transcription, story soundscapes, and deal summaries run locally via Whisper, MLX, Qwen3, and Chrome's built-in models.",
    },
    {
      title: "Clean Isolation",
      body: "Every product in the monorepo is built to stand alone and graduate to its own infrastructure at any time.",
    },
  ],
  links: {
    github: "https://github.com/tianhaoz95",
    repo: "https://github.com/tianhaoz95/hejitech-apps",
    hejiSite: "https://tianhaoz95.github.io/hejitech-apps/",
    youtube: "https://www.youtube.com/channel/UCaTlcJuZlIzoXE0CcRCaigg",
    email: "tianhaozhou95@icloud.com",
  },
};

export const PROJECTS: PortfolioProject[] = [
  {
    id: "waypack",
    name: "Waypack",
    tagline: "Your trip, packed.",
    description:
      "Your AI assistant plans the itinerary over MCP; Waypack compiles it into a self-contained offline travel bundle with vector maps that works with zero cell signal.",
    platforms: ["iPhone", "Android", "macOS", "MCP", "Cloudflare Worker"],
    highlights: [
      "Offline vector map tiles and self-contained trip bundles",
      "Cross-platform Flutter app + StoreKit 2 & Stripe Pro sync",
      "OAuth 2.1 MCP server for agent-planned itineraries",
    ],
    accentColor: "#00f0ff",
    links: [
      { label: "Live App", url: "https://waypack.hejitech.workers.dev", primary: true },
      { label: "Docs", url: "https://tianhaoz95.github.io/hejitech-apps/waypack/" },
    ],
  },
  {
    id: "folio",
    name: "Folio",
    tagline: "One home for the pages your AI agents make.",
    description:
      "Claude, Gemini, ChatGPT, Codex, and any MCP client create, edit, suggest, and review shared HTML artifacts — with attributed version history, sandboxed rendering, MCP Apps inline views, and an iPhone review app.",
    platforms: ["Web", "iPhone (SwiftUI)", "MCP Apps", "Cloudflare Worker"],
    highlights: [
      "Multi-agent version history with inline suggestions and comments",
      "Sandboxed iframe rendering and MCP Apps inline UI",
      "iOS Share extension and push notifications for review",
    ],
    accentColor: "#ff3ea5",
    links: [
      { label: "Live App", url: "https://folio.hejitech.workers.dev", primary: true },
      { label: "Docs", url: "https://tianhaoz95.github.io/hejitech-apps/folio/" },
    ],
  },
  {
    id: "hq",
    name: "HQ",
    tagline: "Your repo's autopilot. You keep the final say.",
    description:
      "Scheduled agents scout a repository for reliability, maintenance, and performance wins and propose evidence-backed cards. Approve from web or iPhone; executors build in isolated worktrees while a second agent reviews.",
    platforms: ["iPhone (SwiftUI)", "Web Portal", "CLI (@hejitech/hq)", "MCP"],
    highlights: [
      "Tiered governance policy (.hq/HQ.md) with human-in-the-loop approvals",
      "Automated worktree execution, verification, and release verbs",
      "Cloudflare Worker + D1 + hourly scheduler",
    ],
    accentColor: "#ff9e2c",
    links: [
      { label: "Live Portal", url: "https://hq.hejitech.workers.dev", primary: true },
      { label: "Docs", url: "https://tianhaoz95.github.io/hejitech-apps/hq/" },
    ],
  },
  {
    id: "headway",
    name: "Headway & G2 Digest",
    tagline: "Smart-glasses software for the real world.",
    description:
      "Headway puts live Caltrain departures and delay alerts right on Even G2 smart glasses (steered by the R1 ring), iPhone, and Android. G2 Digest compiles agent-authored daily briefs into glanceable glasses cards and commute audio.",
    platforms: ["Even G2 Glasses", "iPhone", "Android & Wear OS", "MCP"],
    highlights: [
      "Real-time transit cron + push alerts when a train is delayed or near your stop",
      "Custom Even Hub (.ehpk) plugins with ring-gesture navigation",
      "Full timetable planner and audio briefing pipeline",
    ],
    accentColor: "#7cff6b",
    links: [
      { label: "Headway", url: "https://headway.hejitech.workers.dev", primary: true },
      { label: "G2 Digest", url: "https://g2digest.hejitech.workers.dev" },
    ],
  },
  {
    id: "fitloop",
    name: "FitLoop",
    tagline: "Your agent coaches. FitLoop keeps you on the plan.",
    description:
      "Your AI agent writes workouts and meal plans over MCP; follow them seamlessly across iPhone, Apple Watch, Android, web, and Even G2 glasses, logging check-ins and notes your coach reads back.",
    platforms: ["iPhone", "Apple Watch", "Android", "Even G2", "MCP"],
    highlights: [
      "Closed-loop agent coaching via OAuth-protected MCP tools",
      "Unified Pro entitlement across App Store, Google Play, and Stripe",
      "Native SwiftUI + Jetpack Compose + glasses surfaces",
    ],
    accentColor: "#ffe44d",
    links: [
      { label: "Live App", url: "https://fitloop.hejitech.workers.dev", primary: true },
      { label: "Docs", url: "https://tianhaoz95.github.io/hejitech-apps/fitloop/" },
    ],
  },
  {
    id: "weehours",
    name: "Wee Hours & Family Suite",
    tagline: "Built for 3am parents and curious toddlers.",
    description:
      "Wee Hours logs newborn feeds, diapers, and naps in 3 seconds by on-device voice across iPhone, Apple Watch, Android, and smart glasses. Alongside ToddlerCam, TinyTouch, and Roarly (on-device MLX story soundscapes).",
    platforms: ["iPhone", "Apple Watch", "Android & Wear OS", "On-Device AI"],
    highlights: [
      "On-device voice parsing & SpeechAnalyzer / MLX audio triggers",
      "Kids-category zero-backend privacy apps (nothing leaves the device)",
      "Hands-free Apple Watch & Even G2 logging",
    ],
    accentColor: "#b47bff",
    links: [
      { label: "Wee Hours", url: "https://weehours.hejitech.workers.dev", primary: true },
      { label: "All Apps", url: "https://tianhaoz95.github.io/hejitech-apps/" },
    ],
  },
  {
    id: "devtools",
    name: "Polymath, Meowtrix & nolid",
    tagline: "Developer tools for the agentic era.",
    description:
      "Polymath is a Tauri v2 agent-native course player for deep systems learning. Meowtrix is a self-hosted remote split-pane workspace for coding agents. nolid keeps your Mac awake with the lid closed over encrypted Bluetooth to iPhone & Watch.",
    platforms: ["macOS (Tauri & Swift)", "iPhone & Watch", "CLI", "MCP"],
    highlights: [
      "Notarized universal macOS binaries, Tauri v2 apps, and Bluetooth BLE daemons",
      "Claude Code hooks and MCP integration built in",
      "Zero-cloud local-first architecture",
    ],
    accentColor: "#ff5c7c",
    links: [
      { label: "Polymath", url: "https://polymath.hejitech.workers.dev", primary: true },
      { label: "nolid Docs", url: "https://tianhaoz95.github.io/hejitech-apps/nolid/" },
    ],
  },
  {
    id: "feedbackkit",
    name: "FeedbackKit & Trading Plan Board",
    tagline: "Closed-loop systems with human approval.",
    description:
      "FeedbackKit captures in-app screenshots, hands them to a coding agent to fix, and asks the reporter if it's resolved in the next build. Trading Plan Board lets agents debate trade plans over MCP while a local policy-checked executor runs only owner-approved orders.",
    platforms: ["iOS/Android/Web/Flutter SDKs", "Cloudflare Workers", "MCP"],
    highlights: [
      "Multi-platform feedback SDKs shipped across every HEJI product",
      "Local LLM sanity-checks + TOTP owner approvals for high-stakes actions",
      "End-to-end automated CI/CD across App Store, Play Store, npm, and Even Hub",
    ],
    accentColor: "#38f2b5",
    links: [
      { label: "FeedbackKit Docs", url: "https://tianhaoz95.github.io/hejitech-apps/feedbackkit/", primary: true },
      { label: "Tradeboard", url: "https://tradeboard.hejitech.workers.dev" },
    ],
  },
];

export const SKILLS: SkillGroup[] = [
  {
    category: "Mobile & Wearables",
    items: ["Swift / SwiftUI", "watchOS", "Kotlin / Jetpack Compose", "Wear OS", "Flutter", "Even G2 Smart Glasses"],
  },
  {
    category: "Web, 3D & Desktop",
    items: ["TypeScript", "Three.js / WebGL", "Vite & VitePress", "Tauri v2 (Rust)", "Chrome Extensions", "Web Audio API"],
  },
  {
    category: "Backend & Edge",
    items: ["Cloudflare Workers & D1", "Supabase (Postgres / RLS)", "OAuth 2.1", "Model Context Protocol (MCP)", "Stripe & StoreKit 2"],
  },
  {
    category: "AI & Automation",
    items: ["On-Device AI (Whisper, MLX, Qwen3)", "Autonomous Agent Loops", "GitHub Actions CI/CD", "Apple Notarization & TestFlight"],
  },
];

export const TIMELINE: TimelineEntry[] = [
  {
    period: "2026 — Present",
    title: "Founder, HEJI TECH LLC",
    subtitle: "20+ products shipped in one isolated monorepo",
    summary:
      "Building an ecosystem of offline-first, MCP-native apps across iOS, watchOS, Android, macOS, smart glasses, and Cloudflare Workers — plus HQ, an autonomous repo autopilot.",
  },
  {
    period: "Core Craft",
    title: "End-to-End Product Engineering",
    subtitle: "Idea → Native Apps → Edge Backend → CI/CD → App Store",
    summary:
      "Obsessed with fast feedback loops, zero-dependency reliability, crisp UI polish, and shipping real software that works even without an internet connection.",
  },
  {
    period: "This Site",
    title: "Viceport (Three.js Open World)",
    subtitle: "Procedural Vice City island in a single web bundle",
    summary:
      "Built with Three.js, UnrealBloomPass, custom arcade vehicle physics, AI traffic, procedural Web Audio synthwave radio, and a 1-click Classic View for recruiters.",
  },
];
