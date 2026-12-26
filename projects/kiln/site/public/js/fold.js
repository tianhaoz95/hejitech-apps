// The folding paper boat: a sheet folds in five real folds into Origami's boat.
// Each fold turns a flap about its crease (drawn dashed first): a point p moves to
// proj + (p - proj)·cos(πt), its projection onto the crease line staying put, so the flap narrows to
// the crease and opens on the other side, showing the paper's back past the middle.
// Fold.mount(svg, { mode: "loop" })          the hero: fold, colour, rest, sail off, a new sheet, again
// Fold.mount(svg, { mode: "manual" })        returns { at(p) }: p 0–6, for folds driven by scrolling
// Fold.mount(svg, { mode: "step", step: n }) a still of the paper after n folds (one fold animating if animate)
(() => {
  const NS = "http://www.w3.org/2000/svg";
  const sheet = [[10, 30], [98, 30], [98, 150], [10, 150]];
  // [crease a, crease b, flap polygon, what's left of the paper after the flap leaves it]
  const FOLDS = [
    { a: [5, 90], b: [103, 90], flap: [[10, 90], [98, 90], [98, 150], [10, 150]], rest: [[10, 30], [98, 30], [98, 90], [10, 90]],
      say: "Fold the sheet in half, bottom edge to top." },
    { a: [54, 30], b: [10, 74], flap: [[10, 30], [54, 30], [10, 74]], rest: [[54, 30], [98, 30], [98, 90], [10, 90], [10, 74]],
      say: "Valley-fold the left corner down to the centre line." },
    { a: [54, 30], b: [98, 74], flap: [[54, 30], [98, 30], [98, 74]], rest: [[54, 30], [98, 74], [98, 90], [10, 90], [10, 74]],
      say: "Then the right corner. The sail appears." },
    { a: [10, 74], b: [26, 90], flap: [[10, 74], [10, 90], [26, 90]], rest: [[54, 30], [98, 74], [98, 90], [26, 90], [10, 74]],
      say: "Tuck the hull's left corner in." },
    { a: [98, 74], b: [82, 90], flap: [[98, 74], [98, 90], [82, 90]], rest: [[54, 30], [98, 74], [82, 90], [26, 90], [10, 74]],
      say: "And the right. Unfold it in colour." },
  ];
  // Origami's boat (ic_launcher_foreground.xml) placed over the folded shape: x' = 10 + (x − 19.8)·k, y' = 74 + (y − 62.5)·k.
  // y is scaled apart above and below the hull line so the sail's tip and the keel land where the paper's are.
  const k = 88 / 68.4, L = ([x, y]) => [10 + (x - 19.8) * k, 74 + (y - 62.5) * (y < 62.5 ? 44 / 39.5 : 16 / 19.7)];
  const BOAT = [
    { p: [[54, 23], [54, 62.5], [36.9, 62.5]], c: "var(--boat-sail, #fff)" },
    { p: [[54, 23], [71.1, 62.5], [54, 62.5]], c: "#E8735A" },
    { p: [[19.8, 62.5], [54, 62.5], [54, 82.2], [35, 82.2]], c: "#C9503B" },
    { p: [[54, 62.5], [88.2, 62.5], [73, 82.2], [54, 82.2]], c: "#E8735A" },
  ].map((s) => ({ ...s, p: s.p.map(L) }));

  const reflect = (p, a, b, t) => {
    const dx = b[0] - a[0], dy = b[1] - a[1], len = dx * dx + dy * dy;
    const u = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / len;
    const q = [a[0] + u * dx, a[1] + u * dy], c = Math.cos(Math.PI * t);
    return [q[0] + (p[0] - q[0]) * c, q[1] + (p[1] - q[1]) * c];
  };
  const pts = (ps) => ps.map((p) => p.map((v) => v.toFixed(2)).join(",")).join(" ");
  const ease = (t) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);
  const el = (tag, attrs) => { const e = document.createElementNS(NS, tag); for (const k in attrs) e.setAttribute(k, attrs[k]); return e; };

  // The paper after n folds: what's left, plus each finished flap lying back side up.
  const layers = (n) => {
    const out = [{ p: n ? FOLDS[n - 1].rest : sheet, back: false }];
    // fold 1's flap lands exactly on what's left, so it adds nothing to draw; the corner flaps lie on top
    for (let i = 1; i < n; i++) out.push({ p: FOLDS[i].flap.map((p) => reflect(p, FOLDS[i].a, FOLDS[i].b, 1)), back: true });
    return out;
  };

  function mount(svg, opts = {}) {
    const mode = opts.mode || "loop";
    svg.setAttribute("viewBox", opts.viewBox || "0 14 108 140");
    svg.innerHTML = "";
    const paper = el("g", { class: "paper" }), crease = el("line", { class: "crease" }), flap = el("polygon", { class: "flap" }), boat = el("g", { class: "boat" });
    // the water the finished boat sails off on (dashed, like a fold line)
    const wave = el("path", { class: "wave", d: "M-30 97 q 9 -4 18 0 t 18 0 t 18 0 t 18 0 t 18 0 t 18 0 t 18 0 t 18 0 t 18 0 t 18 0", opacity: 0 });
    svg.append(wave, paper, flap, crease, boat);
    BOAT.forEach((s) => boat.append(el("polygon", { points: pts(s.p), fill: s.c })));
    const caption = opts.caption;

    const draw = (n, t = 0, creaseOn = 0, boatOn = 0) => {
      // the paper under the moving flap: before fold n's flap leaves, what's left is fold n's rest
      const base = t > 0 || creaseOn > 0 ? [{ p: FOLDS[n].rest, back: false }, ...layers(n).slice(1)] : layers(n);
      paper.innerHTML = "";
      base.forEach((l) => paper.append(el("polygon", { points: pts(l.p), class: l.back ? "back" : "front" })));
      if (n < FOLDS.length && (t > 0 || creaseOn > 0)) {
        const f = FOLDS[n];
        flap.setAttribute("points", pts(f.flap.map((p) => reflect(p, f.a, f.b, t))));
        flap.setAttribute("class", "flap " + (t > 0.5 ? "back" : "front"));
        flap.style.display = "";
        const [a, b] = [f.a, f.b];
        crease.setAttribute("x1", a[0]); crease.setAttribute("y1", a[1]); crease.setAttribute("x2", b[0]); crease.setAttribute("y2", b[1]);
        crease.style.opacity = creaseOn * (1 - Math.max(0, t - 0.8) * 5);
      } else { flap.style.display = "none"; crease.style.opacity = 0; }
      paper.style.opacity = 1 - boatOn; boat.style.opacity = boatOn;
      paper.removeAttribute("transform"); boat.removeAttribute("transform"); wave.setAttribute("opacity", boatOn * 0.9);
    };
    // p from 0 to 6: folds 1–5 (each: its crease draws, then the flap turns), then the colour comes in.
    const at = (p) => {
      p = Math.max(0, Math.min(6, p));
      if (p >= 5) return draw(5, 0, 0, ease(p - 5));
      const n = Math.floor(p), u = p - n;
      draw(n, u < 0.25 ? 0 : ease((u - 0.25) / 0.75), Math.min(1, u / 0.25));
    };

    // a still: the paper after n folds, with fold n's crease dashed if opts.crease
    const still = () => { const n = Math.min(opts.step ?? FOLDS.length, FOLDS.length); draw(n, 0, opts.crease && n < FOLDS.length ? 1 : 0, n === FOLDS.length && opts.colour !== false ? 1 : 0); };
    const reduced = matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (mode === "step" && !opts.animate) { still(); return { set(n) { opts.step = n; still(); }, stop() {} }; }
    if (mode === "manual") { at(0); return { at, stop() {} }; }
    if (reduced) { opts.step = mode === "step" ? opts.step : FOLDS.length; still(); return { stop() {} }; }

    // A timeline of phases: crease in, fold, settle; then colour, rest, fade, again.
    const CREASE = 450, FOLD = 1100, SETTLE = 350, COLOUR = 700, REST = 2600;
    const plan = [];
    const only = mode === "step" ? [opts.step] : FOLDS.map((_, i) => i);
    for (const i of only) plan.push({ n: i, kind: "crease", d: CREASE }, { n: i, kind: "fold", d: FOLD }, { n: i + 1, kind: "settle", d: SETTLE });
    if (mode === "loop") plan.push({ n: FOLDS.length, kind: "colour", d: COLOUR }, { n: FOLDS.length, kind: "rest", d: REST }, { n: FOLDS.length, kind: "sail", d: 2200 }, { n: 0, kind: "enter", d: 700 });
    else plan.push({ n: opts.step + 1, kind: "rest", d: 1400 });
    const total = plan.reduce((s, p) => s + p.d, 0);
    let start = null, raf = 0, said = -1;
    const frame = (now) => {
      if (start === null) start = now;
      let at = (now - start) % total;
      svg.style.opacity = 1;
      for (const p of plan) {
        if (at > p.d) { at -= p.d; continue; }
        const t = at / p.d;
        if (p.kind === "crease") draw(p.n, 0, ease(t));
        else if (p.kind === "fold") draw(p.n, ease(t), 1);
        else if (p.kind === "settle" || p.kind === "rest" && p.n < FOLDS.length) draw(p.n);
        else if (p.kind === "colour") draw(p.n, 0, 0, ease(t));
        else if (p.kind === "rest") draw(p.n, 0, 0, 1);
        else if (p.kind === "sail") {
          // the boat sails off to the right, bobbing, and the water goes with it
          draw(p.n, 0, 0, 1);
          const k = t * t, x = k * 150, y = Math.sin(t * Math.PI * 4) * 1.6, r = Math.sin(t * Math.PI * 4 + 0.8) * 3;
          boat.setAttribute("transform", `translate(${x.toFixed(2)} ${y.toFixed(2)}) rotate(${r.toFixed(2)} 54 80)`);
          boat.style.opacity = 1 - Math.max(0, (t - 0.55) / 0.45);
          wave.setAttribute("transform", `translate(${(-t * 36).toFixed(2)} 0)`); wave.setAttribute("opacity", 0.9 * (1 - t));
        } else if (p.kind === "enter") {
          // a fresh sheet slides in from the left, turning flat
          draw(0);
          const e = ease(t);
          paper.setAttribute("transform", `translate(${(-60 * (1 - e)).toFixed(2)} ${(-8 * (1 - e)).toFixed(2)}) rotate(${(-12 * (1 - e)).toFixed(2)} 54 90)`);
          paper.style.opacity = e;
        }
        if (caption && (p.kind === "crease" || p.kind === "fold") && said !== p.n) { said = p.n; caption(p.n, FOLDS[p.n].say); }
        if (caption && p.kind === "colour" && said !== 99) { said = 99; caption(5, "Origami."); }
        if (p.kind === "enter") said = -1;
        break;
      }
      raf = requestAnimationFrame(frame);
    };
    // Only animate while on screen.
    const io = new IntersectionObserver(([e]) => { if (e.isIntersecting) { if (!raf) raf = requestAnimationFrame(frame); } else { cancelAnimationFrame(raf); raf = 0; } });
    io.observe(svg);
    return { stop() { cancelAnimationFrame(raf); io.disconnect(); } };
  }

  window.Fold = { mount, FOLDS, steps: FOLDS.length, ease };
})();
