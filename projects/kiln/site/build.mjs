// Writes Origami's site into public/: index.html (landing), install/index.html, 404.html and docs/*.html, from the pages below,
// so the header, the docs nav and the pager stay in step. Run after editing: node projects/kiln/site/build.mjs
// The look is "Folding instructions" (reports/2026-12-25-origami-site, candidate 10). Served by the Worker
// "origami" (wrangler.jsonc) at https://origami.hejitech.workers.dev. Every link is relative.
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const REPO = "https://github.com/tianhaoz95/hejitech-apps";
const RELEASES = `${REPO}/releases?q=kiln-v&expanded=true`;

const boatInner = `<path fill="var(--boat-sail)" stroke="#C9503B" stroke-width="1.6" stroke-linejoin="round" d="M54,23 L54,62.5 L36.9,62.5 Z"/><path fill="#E8735A" d="M54,23 L71.1,62.5 L54,62.5 Z"/><path fill="#C9503B" d="M19.8,62.5 L54,62.5 L54,82.2 L35,82.2 Z"/><path fill="#E8735A" d="M54,62.5 L88.2,62.5 L73,82.2 L54,82.2 Z"/>`;
const boat = `<svg viewBox="14 18 80 70" aria-hidden="true"><path fill="var(--boat-sail)" stroke="#C9503B" stroke-width="1.6" stroke-linejoin="round" d="M54,23 L54,62.5 L36.9,62.5 Z"/><path fill="#E8735A" d="M54,23 L71.1,62.5 L54,62.5 Z"/><path fill="#C9503B" d="M19.8,62.5 L54,62.5 L54,82.2 L35,82.2 Z"/><path fill="#E8735A" d="M54,62.5 L88.2,62.5 L73,82.2 L54,82.2 Z"/></svg>`;
const arrow = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12h14M13 6l6 6-6 6"/></svg>`;
const moon = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/></svg>`;

const STEPS = [
  ["Check your phone", "A Pixel 8 or newer, a USB cable, and Chrome or Edge on a computer."],
  ["Turn on OEM unlocking", "On the phone: Settings → About phone → tap Build number 7 times, then Settings → System → Developer options → OEM unlocking."],
  ["Download Origami", "The release file for your Pixel from GitHub Releases. One file, under 2 GB."],
  ["Pick the file", "Choose it from your Downloads. The page checks it against the release before anything is written."],
  ["Install", "Unlock the bootloader, write Origami and its key, lock it again. About 10 minutes; it erases the phone."],
];

// ---- docs: [group, [[slug, title, lead, body]]] ----
const DOCS = [
  ["Start", [
    ["index", "What Origami is", "Origami is an operating system for phones where an agent is the whole interface. There are no apps to find, install or update: you ask, and it does it.", `
<h2 id="idea">The idea</h2>
<p>A phone today is a grid of apps, each with its own sign-in, menus and settings. Origami replaces the grid with one conversation. You speak or type; the agent uses the phone's hardware and your data to do what you asked, and asks you first when it matters.</p>
<p>When you ask for something you'll want again (a tea timer, a habit tracker, a shopping list), the agent builds it: a small <b>plugin</b> it writes, tests off screen and installs on Home with your approval. Plugins are the only "apps" Origami has, and they're made for you on the spot.</p>
<h2 id="pieces">What's in it</h2>
<table><tr><th>Part</th><th>What it does</th></tr>
<tr><td>Home</td><td>The clock, your next event, the weather, texts, and the plugins the agent made, as live cards. The ask bar is at the bottom.</td></tr>
<tr><td>The agent</td><td>DeepSeek Harness (<code>dsh</code>), running on the phone. It talks to the phone only through Origami's broker.</td></tr>
<tr><td>The broker</td><td>Every action (a text, a call, your location) goes through it: it checks the policy, asks you when it should, and logs every use in Activity.</td></tr>
<tr><td>Two models</td><td>A small model on the phone for quick things, offline; your main model (a DeepSeek key or your own server) for building and bigger jobs.</td></tr>
<tr><td>The built-ins</td><td>Phone, messages, alarms, reminders, a calendar, a browser, a terminal and Origami Keyboard. They work without a model.</td></tr></table>
<h2 id="not">What it isn't</h2>
<ul><li><b>Not Android with a new launcher.</b> The stock apps are gone; Origami is the system app that owns Home, calls, messages and the keyboard.</li>
<li><b>Not tied to Google.</b> No Google services, no Play Store, no account to make. Services come in as MCP connectors, or through a browser you can take over.</li>
<li><b>Not a cloud phone.</b> The agent runs on the phone. Only your main model's requests leave it, to the provider you chose.</li></ul>
<div class="callout"><p><b>Early.</b> Origami runs today as a test image on a tablet and as an app on Android phones (in testing). The Pixel build, with its own signing keys and a relocked bootloader, is the work in progress.</p></div>`],
    ["install", "Install on a Pixel", "The installer runs in your browser and writes Origami to the phone over USB. You download the release yourself; the page checks it before writing anything.", `
<h2 id="need">What you need</h2>
<ul><li>A Pixel 8 or newer that isn't carrier-locked (OEM unlocking must be possible).</li>
<li>A computer with Chrome or Edge (they have WebUSB; Firefox and Safari don't), and a USB cable.</li>
<li>About 2 GB free on the computer and 15 minutes.</li></ul>
<div class="callout"><p><b>Installing erases the phone.</b> Back up anything you want to keep first.</p></div>
<h2 id="steps">The five folds</h2>
<ol>${STEPS.map(([h, d]) => `<li><b>${h}.</b> ${d}</li>`).join("")}</ol>
<h2 id="why-file">Why you pick the file yourself</h2>
<p>GitHub's release downloads can't be read by another site's page, so the installer can't fetch Origami for you. Your browser downloads it like any file; you then choose it on the page, which reads it locally, checks its SHA-256 against the release, checks it was made for the phone you plugged in, and writes it. Nothing is uploaded.</p>
<h2 id="after">After it's installed</h2>
<p>The phone starts into Origami with the bootloader locked again, and the screen shows Origami's key fingerprint at boot (yellow, not orange: a locked phone running an OS with its own key). See <a href="first-steps.html">First steps</a>.</p>
<p><a class="btn go" href="../install/">Open the installer ${arrow}</a></p>`],
    ["first-steps", "First steps", "What to do in the first five minutes.", `
<h2 id="lock">Set a screen lock</h2>
<p>Set a PIN or password when the phone asks. Origami's lock screen shows the time, your next alarm and glances from your plugins; anything private waits for the unlock. What it shows is in Settings → Home and lock screen.</p>
<h2 id="model">Choose a main model</h2>
<p>The on-phone model handles quick requests without one. To build plugins and handle bigger jobs, add a main model in Settings → Main model: a DeepSeek API key, or any OpenAI-compatible server you run (for example Ollama on your computer). See <a href="main-model.html">Your main model</a>.</p>
<h2 id="ask">Ask for something</h2>
<p>Tap the ask bar, or say "Hey Ori". Try "Set an alarm for 7", "Text Sam I'm running late", or "Build me a tea timer with green and black tea".</p>
<h2 id="connect">Connect your services</h2>
<p>Settings → Connectors adds the MCP servers you use, each signed in by Origami. See <a href="connectors.html">Connectors</a>.</p>`],
    ["updates", "Updates", "How Origami will stay current.", `
<h2 id="ota">Over the air</h2>
<p>Pixel builds will update over the air, signed with Origami's release key and checked by the phone before they apply, the way a locked Pixel checks its own updates. The on-phone model isn't part of an update: it downloads once and stays.</p>
<h2 id="now">Until then</h2>
<p>Test builds are installed again with the installer, which erases the phone. Plugins and settings don't carry over yet.</p>
<h2 id="app">The app</h2>
<p>The Origami app for Android phones (the Play edition) updates through Google Play's testing track.</p>`],
  ]],
  ["Using it", [
    ["asking", "Asking and voice", "Speak or type: the ask bar on Home opens the conversation.", `
<h2 id="type">Typing</h2>
<p>Origami Keyboard is the system's keyboard. On a wide screen it can split in two halves for your thumbs (the Split button above the keys).</p>
<h2 id="voice">Voice</h2>
<p>The mic in the ask bar turns it into a recorder: your words type themselves in as you speak, on the phone (Moonshine), with nothing stored or sent. ✓ keeps them to fix or send, ✕ drops them. Then two passes tidy the words: the whole recording again, and your main model's correction if you allow it (Settings → Voice).</p>
<h2 id="wake">"Hey Ori"</h2>
<p>Turn on the wake word in Settings → Voice. A small model on the phone listens for the phrase only; nothing is recorded until it hears it.</p>
<h2 id="aloud">Read aloud</h2>
<p>The speaker button on a reply reads it in Origami's own voice (Kokoro, on the phone).</p>
<h2 id="attach">Attachments</h2>
<p>The + in the composer adds photos, files and links to a request.</p>`],
    ["plugins", "Plugins", "Anything you'll want again, the agent builds as a plugin: a small web surface on Home.", `
<h2 id="how">How one is made</h2>
<ol><li>You ask: "Build me a habit tracker for water, reading and a walk."</li>
<li>The agent writes the plugin: a page, its styles, and a manifest naming the capabilities it needs.</li>
<li>Origami runs it off screen with those capabilities mocked. A plugin that touches something it didn't declare fails.</li>
<li>You approve its capabilities, once. Then it's on Home.</li></ol>
<h2 id="safe">What a plugin can do</h2>
<p>Only what you approved. Each plugin has its own origin, a strict content policy and no network except hosts you granted. High-risk actions (a text, a call) still ask every time.</p>
<h2 id="change">Changing one</h2>
<p>Ask: "Add coffee to the tea timer." Every version is kept; "Undo that" rolls back. Remove a plugin from Edit Home or by asking.</p>
<h2 id="builtin">Built-in plugins</h2>
<p>Calendar, alarms, reminders, the browser and the terminal come with Origami as plugins, and are changed the same way.</p>`],
    ["approvals", "Approvals and Activity", "Nothing happens without your say, and everything is written down.", `
<h2 id="risk">Three kinds of action</h2>
<table><tr><th>Risk</th><th>Examples</th><th>In Ask mode</th></tr>
<tr><td>Low</td><td>Volume, a timer, the flashlight</td><td>Runs</td></tr>
<tr><td>Medium</td><td>Your location, the camera, reading texts</td><td>Asks once a conversation</td></tr>
<tr><td>High</td><td>Sending a text, calling, paying, call audio</td><td>Asks every time</td></tr></table>
<h2 id="modes">Permission modes</h2>
<p>Ask (the default), Auto review, and Full access, in Settings → Agent → Permissions. High-risk actions from plugins always ask.</p>
<h2 id="activity">Activity</h2>
<p>Every use of a capability, by the agent or a plugin, is in Activity with what was asked and what happened. Medium and high uses show as live chips on every screen while they happen.</p>`],
    ["calls", "Calls and messages", "Origami is the phone and messages app.", `
<h2 id="calls">Calls</h2>
<p>Calls work without any model, including emergency calls. The agent can place a call for you. On Origami's own internet phone line (SIP) it can also hold a short call with a goal ("Call the restaurant and book a table for two at 7"). Listening to call audio is a high-risk capability that asks every time.</p>
<h2 id="messages">Texts</h2>
<p>SMS and picture messages. The agent can read them when you allow it and draft replies; sending asks every time.</p>`],
    ["browser", "The browser", "Where there's no connector, the agent uses a browser, and you can take over.", `
<h2 id="shared">One browser, two users</h2>
<p>The agent opens tabs, reads pages and acts on them. You see the same tabs and can take over at any point: to sign in, to pay, or because you'd rather do it yourself.</p>
<h2 id="guard">What it never does</h2>
<p>The agent stops at sign-in and payment forms and hands them to you. Sign-ins persist like a normal browser, and passkeys work through Origami's own passkey provider.</p>`],
  ]],
  ["Models", [
    ["on-phone-model", "The on-phone model", "Origami carries no model in its image. The first time you ask for something, it downloads a small model (1.1 GB) once, and from then on quick requests run on the phone, with no network.", `
<h2 id="when">When it downloads</h2>
<p>On your first request. On Wi-Fi it starts at once and the status line shows its progress; on mobile data it waits, and you can start it from Settings → Models → Quick actions. Until it's done, requests go to your main model if you set one.</p>
<div class="callout"><p><b>Why not in the image?</b> It keeps the file you install under 2 GB and updates quick: the model rarely changes, so updates don't carry it. The download is checked against its SHA-256 before it's used.</p></div>
<h2 id="what">What it handles</h2>
<table><tr><th>Request</th><th>Where it runs</th></tr>
<tr><td>"Set an alarm for 7"</td><td>On the phone</td></tr><tr><td>"Turn the volume down"</td><td>On the phone</td></tr>
<tr><td>"Build me a habit tracker"</td><td>Main model</td></tr><tr><td>"What's on my calendar and what should I move?"</td><td>Main model</td></tr></table>
<p>The quick lane only has the phone's own tools and hands anything bigger to the main model. The model is LFM3 Omni 2B, run by llama.cpp's server on the phone's CPU.</p>
<h2 id="remove">Turning it off</h2>
<p>Settings → Models → Quick actions. Quick requests then go to the main model.</p>`],
    ["main-model", "Your main model", "The agent's main model builds plugins and handles anything the phone's model hands off. You choose it.", `
<h2 id="deepseek">A DeepSeek key</h2>
<p>Settings → Main model → DeepSeek, then paste your API key. Origami keeps it encrypted on the phone and sends it only to DeepSeek.</p>
<h2 id="own">Your own server</h2>
<p>Any OpenAI-compatible endpoint: Ollama, llama.cpp or vLLM on your computer or a server. Use a model of 14B or more for building plugins; smaller ones wander. With Ollama, set the context to 16K or more.</p>
<h2 id="pick">Picking per request</h2>
<p>The model picker in the composer switches models for a conversation, and shows the reasoning effort where the model has one.</p>`],
    ["connectors", "Connectors (MCP)", "Your services come in as MCP connectors, not apps.", `
<h2 id="add">Adding one</h2>
<p>Settings → Connectors → Add, then the server's URL. Origami signs in for you with the server's own sign-in (OAuth), keeps the tokens encrypted and refreshes them.</p>
<h2 id="use">Using one</h2>
<p>Name it in a request ("From my calendar connector, …") or just ask; every enabled connector that answers is offered to the agent in each conversation. Its tools reach the service, not the phone, so they don't go through the phone's approvals.</p>
<h2 id="none">When there's no connector</h2>
<p>The agent uses <a href="browser.html">the browser</a>, and you can take over.</p>`],
  ]],
  ["Under the hood", [
    ["security", "Security model", "Who may do what, and how the phone knows it's running Origami.", `
<h2 id="broker">The broker</h2>
<p>The agent and plugins never call Android directly. Every action is a broker call: policy, then your approval if needed, then the action, then the audit log.</p>
<h2 id="sandbox">Sandboxes</h2>
<p>Plugins run in their own web origin with a strict content policy and no network except granted hosts. The terminal runs as a separate app's Linux user, with no access to Origami's files.</p>
<h2 id="boot">Verified boot</h2>
<p>Pixel builds are signed with Origami's own keys and installed with the bootloader locked again, so the phone verifies every boot and refuses a changed system.</p>`],
    ["building", "Building from source", "Origami lives in the HEJI monorepo under projects/kiln.", `
<h2 id="app">The app</h2>
<p>Gradle, JDK 17: <code>apps/android</code>, <code>./gradlew :app:assembleOsDebug</code>. The runtime (Node and dsh for Android) is built first with <code>runtime/scripts/build_runtime.sh</code>.</p>
<h2 id="image">The image</h2>
<p>The AOSP product tree is <code>aosp/device/heji/kiln</code> and Origami's changes to AOSP are patches in <code>aosp/patches</code>. Images are built on a Linux host.</p>
<p><a href="${REPO}/tree/main/projects/kiln">Source on GitHub</a></p>`],
  ]],
];
const flat = DOCS.flatMap(([g, pages]) => pages.map((p) => ({ g, slug: p[0], title: p[1], lead: p[2], body: p[3] })));

function page({ title, desc, depth, active, body, script = "" }) {
  const up = depth ? "../" : "";
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title><meta name="description" content="${desc}">
<link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&family=JetBrains+Mono:wght@400;500&display=swap" rel="stylesheet">
<link rel="stylesheet" href="${up}css/site.css"><script>try{const t=localStorage.getItem("origami-theme");if(t)document.documentElement.dataset.theme=t}catch{}</script>
</head><body>
<header class="top"><div class="wrap"><a class="brand" href="${up}index.html">${boat}Origami</a>
<nav><a class="${active === "docs" ? "on" : ""}" href="${up}docs/index.html">Docs</a><a class="hide-s" href="https://tianhaoz95.github.io/hejitech-apps/kiln/design-system/">Design System</a><a class="hide-s ${active === "install" ? "on" : ""}" href="${up}install/index.html">Install</a><a class="hide-s" href="${RELEASES}">Releases</a><a class="hide-s" href="${REPO}/tree/main/projects/kiln">GitHub</a>
<button class="theme" title="Light or dark" aria-label="Light or dark">${moon}</button><a class="btn go" href="${up}install/index.html">Install</a></nav></div></header>
<div class="note"><div class="wrap"><b>Early.</b> There's no Pixel release yet: Origami runs as a test image on a tablet and as an app on Android phones, in testing. The installer is ready for the first release.</div></div>
<div class="page">${body}</div>
<div class="sea" aria-hidden="true"><svg viewBox="0 0 1200 40" preserveAspectRatio="none"><path class="wave" d="M0 26 ${Array.from({ length: 40 }, () => "q 15 -6 30 0").join(" ")}"/></svg><svg class="sea-boat" viewBox="14 18 80 70">${boatInner}</svg></div>
<footer class="foot"><div class="wrap"><span>Origami, by HEJI · <span class="mono">Fig. ${depth ? "2" : "1"}</span></span><nav><a href="${up}docs/index.html">Docs</a><a href="${up}install/index.html">Install</a><a href="${RELEASES}">Releases</a><a href="${REPO}/tree/main/projects/kiln">GitHub</a></nav></div></footer>
<script src="${up}js/fold.js"></script><script src="${up}js/site.js"></script>${script}
</body></html>
`;
}

// ---- landing ----
const landing = page({
  title: "Origami: a phone with no apps", depth: 0, active: "",
  desc: "Origami is an operating system for Pixel phones where an agent is the whole interface.",
  body: `<section class="hero"><div class="wrap">
  <div><div class="mono">Fig. 1 — Origami</div>
    <h1>A phone with no apps.</h1>
    <p class="lead">Origami is an operating system for Pixel phones where an agent is the whole interface. Ask, and it does it. Ask for something you'll want again, and it builds it, tests it and installs it, with your approval.</p>
    <div class="acts"><a class="btn go" href="install/index.html">Install on a Pixel ${arrow}</a><a class="btn line" href="docs/index.html">Read the docs</a></div>
    <small>No Google services · No account · Source on GitHub</small></div>
  <div class="stage"><svg class="fold-art" id="hero-fold" role="img" aria-label="A sheet of paper folding into Origami's paper boat"></svg>
    <div class="fig"><b id="fold-n">Fold 1</b><span id="fold-say">Fold the sheet in half, bottom edge to top.</span></div><div class="dots" id="fold-dots"><i></i><i></i><i></i><i></i><i></i></div></div>
</div></section>
<section class="story" id="story"><div class="story-pin"><div class="wrap">
  <div class="story-head"><h2 class="crease-in">Install in five folds</h2><p class="sub">From a Pixel and a browser to Origami, in about fifteen minutes. Scroll to fold.</p></div>
  <div class="story-body"><div class="story-art"><svg class="fold-art" id="story-fold" aria-hidden="true"></svg><div class="story-meter"><i id="story-bar"></i></div></div>
  <ol class="story-steps">${STEPS.map(([h, d], i) => `<li data-i="${i}"><span class="mono">0${i + 1}</span><div><b>${h}</b><small>${d}</small></div></li>`).join("")}</ol></div>
</div></div></section>
<section class="sec"><div class="wrap"><h2 class="crease-in">What it does</h2><p class="sub">One conversation instead of a grid of apps.</p>
  <div class="feats">${[
    ["Ask, don't hunt", "Speak or type. Quick things run on a model inside the phone, offline; bigger jobs go to the model you choose."],
    ["Made for you, on the spot", "A tea timer, a habit tracker, a shopping list: the agent writes a small plugin, tests it off screen, and puts it on Home."],
    ["Nothing without your say", "Location and camera ask once a conversation; texts, calls and payments ask every time. Every use is in Activity."],
    ["Your services, by MCP", "Connect the services you use as MCP connectors. Where there's no connector yet, the agent uses a browser you can take over."],
    ["Calls, texts, alarms, calendar", "The phone's own things are built in and work without a model, emergency calls included."],
    ["No Google, no account", "No Google services and no sign-up. Bring a DeepSeek key or your own model server; the on-phone model needs neither."],
  ].map(([h, d], i) => `<div class="unfold" style="--i:${i % 3}"><span class="mono">0${i + 1}</span><b>${h}</b><p>${d}</p></div>`).join("")}</div></div></section>
<section class="sec"><div class="wrap"><h2 class="crease-in">Where it runs today</h2><p class="sub">Origami is early. This is the honest list.</p>
  <table class="ledger"><tr><th>Device</th><th>Status</th><th>Notes</th></tr>
  <tr class="unfold" style="--i:0"><td>Pixel 8 and newer</td><td>In progress</td><td>The target: Origami's own keys, a relocked bootloader, updates over the air.</td></tr>
  <tr class="unfold" style="--i:1"><td>Lenovo Yoga Tab 13</td><td class="ok">Test image</td><td>Origami as the whole system, built as a GSI over the tablet's vendor.</td></tr>
  <tr class="unfold" style="--i:2"><td>Android phones</td><td class="ok">App, in testing</td><td>Origami as Home, phone, messages and assistant on stock Android, through Google Play's testing track.</td></tr></table></div></section>
<section class="cta"><div class="wrap"><h2>Fold your own.</h2><div class="acts" style="display:flex;gap:12px;flex-wrap:wrap"><a class="btn go" href="install/index.html">Open the installer ${arrow}</a><a class="btn line" href="docs/install.html">Read the install guide</a></div></div></section>`,
});

// ---- docs ----
function docPage(i) {
  const d = flat[i], prev = flat[i - 1], next = flat[i + 1];
  const nav = DOCS.map(([g, pages]) => `<div class="grp"><b>${g}</b>${pages.map(([s, t]) => `<a class="${s === d.slug ? "on" : ""}" href="${s}.html">${t}</a>`).join("")}</div>`).join("") + `<div class="grp"><b>More</b><a href="https://tianhaoz95.github.io/hejitech-apps/kiln/design-system/">Design System</a><a href="https://tianhaoz95.github.io/hejitech-apps/kiln/decisions">Decisions</a></div>`;
  const toc = [...d.body.matchAll(/<h2 id="([^"]+)">([^<]+)<\/h2>/g)].map((m) => `<a href="#${m[1]}">${m[2]}</a>`).join("");
  return page({
    title: `${d.title} · Origami docs`, depth: 1, active: "docs", desc: d.lead.replace(/"/g, "&quot;"),
    body: `<main class="docs"><div class="wrap"><nav class="dnav">${nav}</nav>
  <article><div class="crumb">${d.g}</div><h1 class="crease-in">${d.title}</h1><p class="lead">${d.lead}</p>${d.body}
  <div class="pager">${prev ? `<a href="${prev.slug}.html"><span>Previous</span><b>${prev.title}</b></a>` : ""}${next ? `<a class="next" href="${next.slug}.html"><span>Next</span><b>${next.title}</b></a>` : ""}</div></article>
  <aside class="toc"><b>On this page</b>${toc}</aside></div></main>`,
  });
}

// ---- installer ----
const install = page({
  title: "Install Origami", depth: 1, active: "install", desc: "Install Origami on a Pixel from your browser.",
  body: `<main class="inst"><div class="wrap">
  <aside class="irail"><svg class="fold-art" id="inst-fold" aria-hidden="true"></svg>
    <ol class="isteps">${STEPS.map(([h, d], i) => `<li data-i="${i}"><span class="n">0${i + 1}</span><div><b>${h}</b><small>${d}</small></div></li>`).join("")}</ol></aside>
  <section class="ipanel" id="panel"></section>
</div></main>`,
  script: `<script src="../js/install.js"></script>`,
});

const out = (rel, html) => { const f = join(here, "public", rel); mkdirSync(dirname(f), { recursive: true }); writeFileSync(f, html); };
out("index.html", landing);
out("404.html", page({ title: "Not found · Origami", depth: 0, active: "", desc: "Page not found.", body: `<section class="hero"><div class="wrap"><div><div class="mono">Fig. 404</div><h1>This sheet is blank.</h1><p class="lead">There's no page here. Try the <a href="/">home page</a> or <a href="/docs/">the docs</a>.</p></div><div class="stage"><svg class="fold-art" id="hero-fold" aria-hidden="true"></svg><div class="fig"><b id="fold-n"></b><span id="fold-say"></span></div><div class="dots" id="fold-dots"><i></i><i></i><i></i><i></i><i></i></div></div></div></section>` }).replace(/(href|src)="(?!https?:|\/|#)/g, '$1="/'));
out("install/index.html", install);
flat.forEach((_, i) => out(`docs/${flat[i].slug}.html`, docPage(i)));
console.log(`site: index, install, ${flat.length} docs pages`);
