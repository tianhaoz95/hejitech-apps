// Origami's site: the theme switch, the hero's folding boat, and the install strip's folds (each folds on hover).
(() => {
  const root = document.documentElement;
  document.querySelector(".theme")?.addEventListener("click", () => {
    const dark = root.dataset.theme ? root.dataset.theme === "dark" : matchMedia("(prefers-color-scheme: dark)").matches;
    root.dataset.theme = dark ? "light" : "dark";
    try { localStorage.setItem("origami-theme", root.dataset.theme); } catch {}
  });

  const hero = document.getElementById("hero-fold");
  if (hero) {
    const n = document.getElementById("fold-n"), say = document.getElementById("fold-say"), dots = [...document.querySelectorAll("#fold-dots i")];
    Fold.mount(hero, {
      caption: (i, text) => {
        n.textContent = i < Fold.steps ? `Fold ${i + 1}` : "Done";
        say.textContent = text;
        dots.forEach((d, j) => d.classList.toggle("on", j <= i));
      },
    });
  }

  document.querySelectorAll("svg.fold-art.step").forEach((svg) => {
    const step = +svg.dataset.step;
    let live = null;
    const rest = () => { live?.stop(); live = Fold.mount(svg, { mode: "step", step, crease: true }); };
    rest();
    const cell = svg.parentElement;
    cell.addEventListener("mouseenter", () => { live?.stop(); live = Fold.mount(svg, { mode: "step", step, animate: true }); });
    cell.addEventListener("mouseleave", rest);
  });
})();
