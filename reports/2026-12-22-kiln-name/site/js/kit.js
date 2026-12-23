// Shared drawing kit for the Kiln name + logo review.
// Every candidate gives: bg(uid) → the icon's full-bleed background (1024 space), glyph(ink, uid) → the
// mark, ink / accent colours, a wordmark font, and the words the shell would use ("Made by …",
// "Ask … anything"). The kit draws it as an Android adaptive icon (circle, squircle, rounded square,
// themed monochrome), a size ladder, on a stock phone's home screen, as Kiln's boot screen and inside
// Kiln's own Home.
window.KIT = window.KIT || {};
(() => {
  let n = 0;
  KIT.uid = (p = "k") => `${p}${++n}${Math.random().toString(36).slice(2, 6)}`;

  KIT.squircle = (() => {
    const N = 5, R = 512, pts = [];
    for (let i = 0; i < 360; i += 3) {
      const t = (i * Math.PI) / 180, ct = Math.cos(t), st = Math.sin(t);
      pts.push([512 + R * Math.sign(ct) * Math.abs(ct) ** (2 / N), 512 + R * Math.sign(st) * Math.abs(st) ** (2 / N)]);
    }
    return "M" + pts.map((q) => q.map((v) => v.toFixed(1)).join(" ")).join(" L") + " Z";
  })();

  // Android adaptive icons: the 108dp layer is masked by the launcher; the safe zone is the middle 66dp.
  // Glyphs are drawn for that: within ~620px of the 1024 canvas, centred.
  const SHAPES = {
    circle: `<circle cx="512" cy="512" r="512"/>`,
    squircle: `<path d="${KIT.squircle}"/>`,
    rounded: `<rect width="1024" height="1024" rx="230"/>`,
    square: `<rect width="1024" height="1024" rx="0"/>`,
  };

  /** One icon. shape: circle | squircle | rounded | square; themed: Android 13+ themed icon (monochrome). */
  KIT.icon = (c, { size = 96, shape = "circle", themed = false, dark = false, shadow = true } = {}) => {
    const u = KIT.uid();
    const clip = `<clipPath id="${u}c">${SHAPES[shape]}</clipPath>`;
    // Launchers show the middle 72dp of the 108dp layer: scale the layer by 108/72 around the centre.
    const zoom = (b) => `<g transform="translate(512 512) scale(1.5) translate(-512 -512)">${b}</g>`;
    const body0 = themed
      ? `<rect width="1024" height="1024" fill="${dark ? "#2B2F36" : "#DCE6F5"}"/>${c.glyph(dark ? "#B9CBEA" : "#304A78", u, true)}`
      : `${c.bg(u)}${c.glyph(c.ink, u, false)}`;
    const body = themed ? `<rect width="1024" height="1024" fill="${dark ? "#2B2F36" : "#DCE6F5"}"/>${zoom(c.glyph(dark ? "#B9CBEA" : "#304A78", u, true))}` : zoom(body0);
    const sh = shadow ? `filter:drop-shadow(0 ${size * 0.05}px ${size * 0.1}px rgba(0,0,0,.22));` : "";
    return `<svg width="${size}" height="${size}" viewBox="0 0 1024 1024" style="display:block;${sh}"><defs>${clip}</defs><g clip-path="url(#${u}c)">${body}</g></svg>`;
  };

  /** The mark alone, no tile: boot screen, wordmark lockup. */
  KIT.mark = (c, size = 80, ink) => {
    const u = KIT.uid();
    const full = c.markFull && !ink;   // round 2: the mark in full colour (glow, facets), not flat
    return `<svg width="${size}" height="${size}" viewBox="200 200 624 624" style="display:block">${c.glyph(full ? c.ink : ink || c.accent, u, !full)}</svg>`;
  };

  KIT.word = (c, px, color) => `<span class="wm" style="font-family:${c.font};font-weight:${c.weight || 600};font-size:${px}px;letter-spacing:${c.track || "-0.02em"};color:${color || "inherit"}">${c.word || c.name}</span>`;

  // ── The gallery card: icon + wordmark + how you'd call it.
  KIT.card = (c, { dark }) => `<div class="card ${dark ? "dark" : ""}">
      <div class="glow" style="background:radial-gradient(circle,${c.accent}33 0%,transparent 70%)"></div>
      <div class="ic">${KIT.icon(c, { size: 168, shape: "circle", dark })}</div>
      ${KIT.word(c, 44)}
      <div class="hey">“Hey ${c.name}” · ${c.made}</div>
    </div>`;

  // ── Shapes, themed icons and the size ladder.
  KIT.sheet = (c, { dark }) => `<div class="sheet ${dark ? "dark" : ""}">
      <div class="lbl">Launcher shapes</div>
      <div class="shapes">${["circle", "squircle", "rounded", "square"].map((s) => `<figure>${KIT.icon(c, { size: 84, shape: s, dark })}<figcaption>${s}</figcaption></figure>`).join("")}</div>
      <div class="lbl">Themed icons (Android 13+, one colour)</div>
      <div class="shapes">${[false, true].map((d) => `<figure class="${d ? "dk" : "lt"}">${KIT.icon(c, { size: 84, themed: true, dark: d })}<figcaption>${d ? "dark" : "light"}</figcaption></figure>`).join("")}
        <figure>${KIT.mark(c, 84, dark ? "#EDE7E0" : "#16171B")}<figcaption>mark alone</figcaption></figure></div>
      <div class="lbl">Sizes</div>
      <div class="ladder">${[192, 96, 48, 32, 24, 16].map((s) => `<figure>${KIT.icon(c, { size: s, shadow: s > 40, dark })}<figcaption>${s}</figcaption></figure>`).join("")}</div>
      <div class="lbl">Wordmark</div>
      <div class="lock">${KIT.mark(c, 54)}${KIT.word(c, 46)}</div>
    </div>`;

  // Generic neighbours for a stock phone (no real brands): simple coloured circles with plain glyphs.
  const NB = [
    ["#3D7BF5", `<path d="M300 380h424v300H300z" fill="none" stroke="#fff" stroke-width="56" stroke-linejoin="round"/><path d="M300 380l212 160 212-160" fill="none" stroke="#fff" stroke-width="56" stroke-linejoin="round"/>`, "Mail"],
    ["#22A06B", `<path d="M330 360h364a40 40 0 0 1 40 40v200a40 40 0 0 1-40 40H470l-110 90v-90h-30a40 40 0 0 1-40-40V400a40 40 0 0 1 40-40z" fill="#fff"/>`, "Messages"],
    ["#F5B83D", `<circle cx="512" cy="512" r="190" fill="#fff"/>`, "Weather"],
    ["#6B7280", `<circle cx="512" cy="512" r="150" fill="none" stroke="#fff" stroke-width="70" stroke-dasharray="70 40"/>`, "Settings"],
    ["#E5484D", `<path d="M430 360v304l240-152z" fill="#fff"/>`, "Videos"],
    ["#8B5CF6", `<rect x="330" y="330" width="364" height="364" rx="40" fill="none" stroke="#fff" stroke-width="56"/><circle cx="440" cy="450" r="40" fill="#fff"/><path d="M350 660l120-120 80 80 70-70 100 100" fill="none" stroke="#fff" stroke-width="44"/>`, "Photos"],
    ["#0EA5E9", `<circle cx="512" cy="512" r="200" fill="none" stroke="#fff" stroke-width="50"/><path d="M512 312v400M312 512h400" stroke="#fff" stroke-width="40"/>`, "Browser"],
  ];
  const nb = ([col, g, label], size) => `<div class="app"><svg width="${size}" height="${size}" viewBox="0 0 1024 1024"><circle cx="512" cy="512" r="512" fill="${col}"/>${g}</svg><span>${label}</span></div>`;

  KIT.statusBar = (light) => `<div class="sb ${light ? "lt" : ""}"><b>11:38</b><span>▾ ◢ 80%</span></div>`;

  // ── On a stock Android phone (phase 1: Kiln is an app you install and set as Home).
  KIT.stockHome = (c, { dark }) => `<div class="stock ${dark ? "dark" : ""}">${KIT.statusBar(true)}
      <div class="clockw">11:38<small>Tuesday, December 22</small></div>
      <div class="grid">${nb(NB[0], 58)}${nb(NB[1], 58)}${nb(NB[2], 58)}${nb(NB[3], 58)}
        ${nb(NB[5], 58)}<div class="app me">${KIT.icon(c, { size: 58, dark })}<span>${c.name}</span></div>${nb(NB[4], 58)}${nb(NB[6], 58)}</div>
      <div class="drawer"><div class="dh">Set ${c.name} as your Home app?</div>
        <div class="opt on">${KIT.icon(c, { size: 34, dark, shadow: false })}<b>${c.name}</b><i>●</i></div>
        <div class="opt">${nb(NB[3], 34).replace('<span>Settings</span>', '')}<b>Phone's launcher</b><i>○</i></div></div>
      <div class="gest"></div></div>`;

  // ── The Kiln system image's boot screen (phase 2).
  KIT.boot = (c, { dark }) => `<div class="boot" style="--a:${c.accent}">
      <div class="bc">${KIT.icon(c, { size: 132, shape: "squircle" })}${KIT.word(c, 40, "#F2EDE6")}</div>
      <div class="bt">no apps · just ask</div></div>`;

  // ── Inside the shell: Home's words with the new name.
  KIT.shell = (c, { dark }) => `<div class="shell ${dark ? "dark" : ""}" style="--a:${c.accent}">${KIT.statusBar(!dark)}
      <div class="sc">11:38</div><div class="sd">Tuesday, December 22</div>
      <div class="w1"></div><div class="w3"><i></i><i></i><i></i></div>
      <div class="mk">${KIT.mark(c, 18)}<span>Made by ${c.name}</span></div>
      <div class="car"><div class="cp">${KIT.mark(c, 34)}<b>Tea timer</b><small>4:00 · ready</small></div></div>
      <div class="ask">${KIT.mark(c, 18, "currentColor")}<span>Ask ${c.name} or build anything</span><b>🎙</b></div></div>`;


  // ── The mark as the agent's status light, in the ask bar: idle, listening, working, done.
  KIT.states = (c, { dark }) => {
    const row = (label, cls, body) => `<div class="st"><div class="sl">${label}</div><div class="sbar ${cls}">${body}</div></div>`;
    const wave = `<div class="wave">${Array.from({ length: 26 }, (_, i) => `<b style="height:${(Math.abs(Math.sin(i * 1.3)) * 0.8 + 0.2) * 100}%"></b>`).join("")}</div>`;
    return `<div class="states shell ${dark ? "dark" : ""}" style="--a:${c.accent}">
      <div class="sh">How the mark behaves</div>
      ${row("Idle", "", `<span class="m">${KIT.mark(c, 24, "currentColor")}</span><span class="t">Ask ${c.name} or build anything</span><b class="mic">🎙</b>`)}
      ${row("Listening: it glows with your voice", "on", `<span class="m glow">${KIT.mark(c, 28)}</span>${wave}<em>0:03</em>`)}
      ${row("Working: it breathes", "on", `<span class="m glow soft">${KIT.mark(c, 28)}</span><span class="t">Building Tea timer…</span>`)}
      ${row("Done", "", `<span class="m">${KIT.mark(c, 24)}</span><span class="t"><b>Tea timer</b> is ready</span>`)}
      <div class="sh">Large, on the boot screen and in Settings → About</div>
      <div class="big">${KIT.icon(c, { size: 150, shape: "squircle" })}</div></div>`;
  };

  KIT.views = (c) => [
    { name: "Shapes, themed icons, sizes, wordmark", render: (o) => KIT.sheet(c, o), frame: "phone" },
    { name: "On a stock phone (phase 1)", render: (o) => KIT.stockHome(c, o), frame: "phone" },
    { name: "Boot screen (phase 2 system image)", render: (o) => KIT.boot(c, o), frame: "phone" },
    { name: "Inside the shell", render: (o) => KIT.shell(c, o), frame: "phone" },
    { name: "As the status light", render: (o) => KIT.states(c, o), frame: "phone" },
  ];
})();
