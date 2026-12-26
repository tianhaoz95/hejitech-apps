// Origami's site: the theme switch and the paper's motion (decisions #151, #152).
// The hero folds on a loop and tilts toward the pointer; "Install in five folds" folds as you scroll;
// cards, rows and headings unfold as they come into view; the footer's boat sails as you scroll.
(() => {
  const root = document.documentElement;
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
  document.querySelector(".theme")?.addEventListener("click", () => {
    const dark = root.dataset.theme ? root.dataset.theme === "dark" : matchMedia("(prefers-color-scheme: dark)").matches;
    const flip = () => { root.dataset.theme = dark ? "light" : "dark"; };
    // the page turns over to its other side
    if (document.startViewTransition && !still) document.startViewTransition(flip); else flip();
    try { localStorage.setItem("origami-theme", dark ? "light" : "dark"); } catch {}
  });

  // The hero: the loop, its caption, and the tilt.
  const hero = document.getElementById("hero-fold");
  if (hero) {
    const n = document.getElementById("fold-n"), say = document.getElementById("fold-say"), dots = [...document.querySelectorAll("#fold-dots i")];
    Fold.mount(hero, {
      caption: (i, text) => {
        if (!n) return;
        n.textContent = i < Fold.steps ? `Fold ${i + 1}` : "Done";
        say.textContent = text;
        dots.forEach((d, j) => d.classList.toggle("on", j <= i));
      },
    });
    const stage = hero.closest(".hero") || hero.parentElement;
    if (!still && matchMedia("(pointer: fine)").matches) {
      stage.addEventListener("pointermove", (e) => {
        const r = hero.getBoundingClientRect();
        const x = (e.clientX - (r.left + r.width / 2)) / innerWidth, y = (e.clientY - (r.top + r.height / 2)) / innerHeight;
        hero.style.setProperty("--ry", (x * 22).toFixed(2) + "deg");
        hero.style.setProperty("--rx", (-y * 16).toFixed(2) + "deg");
        hero.style.setProperty("--sx", (-x * 30).toFixed(1) + "px");
      });
      stage.addEventListener("pointerleave", () => ["--rx", "--ry", "--sx"].forEach((v) => hero.style.removeProperty(v)));
    }
  }

  // Unfold on the way into view, once.
  const io = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { e.target.classList.add("in"); io.unobserve(e.target); } }), { threshold: 0.2, rootMargin: "0px 0px -8% 0px" });
  document.querySelectorAll(".unfold, .crease-in").forEach((el) => io.observe(el));

  // Scroll-driven: the story's folds and the footer's boat.
  const story = document.getElementById("story");
  const storyFold = story && Fold.mount(document.getElementById("story-fold"), { mode: "manual" });
  const steps = story ? [...story.querySelectorAll(".story-steps li")] : [];
  const bar = document.getElementById("story-bar");
  const sea = document.querySelector(".sea"), boat = sea?.querySelector(".sea-boat");
  let queued = false;
  const onScroll = () => {
    queued = false;
    if (story) {
      const r = story.getBoundingClientRect();
      const span = r.height - innerHeight;
      const k = still ? 1 : Math.max(0, Math.min(1, -r.top / span));
      const p = k * 6.3; // the last 0.3 holds the finished boat
      storyFold.at(p);
      const cur = Math.min(4, Math.floor(p));
      steps.forEach((li, i) => { li.classList.toggle("on", p < 5 ? i === cur : false); li.classList.toggle("done", i < cur || p >= 5); });
      if (bar) bar.style.width = Math.min(100, (p / 6) * 100) + "%";
    }
    if (boat && !still) {
      const max = document.documentElement.scrollHeight - innerHeight;
      const k = max > 0 ? scrollY / max : 1;
      const w = sea.clientWidth - 46;
      boat.style.setProperty("--x", (k * w).toFixed(1) + "px");
    }
  };
  addEventListener("scroll", () => { if (!queued) { queued = true; requestAnimationFrame(onScroll); } }, { passive: true });
  addEventListener("resize", onScroll);
  onScroll();

  // The boat bobs on the water while the sea is on screen.
  if (boat && !still) {
    let raf = 0;
    const bob = (t) => {
      boat.style.setProperty("--y", (Math.sin(t / 520) * 2.2).toFixed(2) + "px");
      boat.style.setProperty("--r", (Math.sin(t / 520 + 0.9) * 4).toFixed(2) + "deg");
      raf = requestAnimationFrame(bob);
    };
    new IntersectionObserver(([e]) => { if (e.isIntersecting) { if (!raf) raf = requestAnimationFrame(bob); } else { cancelAnimationFrame(raf); raf = 0; } }).observe(sea);
  }
})();
