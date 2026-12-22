import { OWNER, PROJECTS, SKILLS, TIMELINE } from "../data/portfolio";
import type { Landmark } from "../data/worldConfig";
import { escapeHtml } from "./hud";

export class ModalController {
  private readonly landmarkOverlay: HTMLElement;
  private readonly landmarkCard: HTMLElement;
  private readonly classicOverlay: HTMLElement;
  private openLandmark = false;
  private openClassic = false;

  constructor(private readonly onCloseAny: () => void) {
    this.landmarkOverlay = document.getElementById("landmark-modal")!;
    this.landmarkCard = document.getElementById("landmark-card")!;
    this.classicOverlay = document.getElementById("classic-overlay")!;

    this.landmarkOverlay.addEventListener("click", (e) => {
      if (e.target === this.landmarkOverlay) this.closeLandmark();
    });

    this.renderClassicView();
  }

  isAnyModalOpen(): boolean {
    return this.openLandmark || this.openClassic;
  }

  showLandmark(landmark: Landmark): void {
    this.openLandmark = true;
    this.landmarkCard.innerHTML = buildLandmarkHtml(landmark);
    this.landmarkOverlay.classList.add("open");

    this.landmarkCard.querySelector('[data-action="close-modal"]')?.addEventListener("click", () => {
      this.closeLandmark();
    });

    const copyBtn = this.landmarkCard.querySelector<HTMLButtonElement>('[data-action="copy-email"]');
    copyBtn?.addEventListener("click", () => {
      void navigator.clipboard?.writeText(OWNER.links.email);
      copyBtn.textContent = "Copied Email ✓";
      window.setTimeout(() => {
        copyBtn.textContent = `Copy ${OWNER.links.email}`;
      }, 2000);
    });
  }

  closeLandmark(): void {
    this.openLandmark = false;
    this.landmarkOverlay.classList.remove("open");
    this.onCloseAny();
  }

  showClassic(): void {
    this.openClassic = true;
    this.openLandmark = false;
    this.landmarkOverlay.classList.remove("open");
    this.classicOverlay.classList.add("open");
  }

  closeClassic(): void {
    this.openClassic = false;
    this.classicOverlay.classList.remove("open");
    this.onCloseAny();
  }

  toggleClassic(): boolean {
    if (this.openClassic) {
      this.closeClassic();
    } else {
      this.showClassic();
    }
    return this.openClassic;
  }

  private renderClassicView(): void {
    const projectCards = PROJECTS.map(
      (p) => `
        <article class="classic-card" style="--accent:${p.accentColor}">
          <div class="classic-card-top">
            <h3>${escapeHtml(p.name)}</h3>
            <p class="classic-tagline">${escapeHtml(p.tagline)}</p>
          </div>
          <p class="classic-desc">${escapeHtml(p.description)}</p>
          <div class="tag-row">
            ${p.platforms.map((pl) => `<span class="tag">${escapeHtml(pl)}</span>`).join("")}
          </div>
          <ul class="bullet-list">
            ${p.highlights.map((h) => `<li>${escapeHtml(h)}</li>`).join("")}
          </ul>
          <div class="link-row">
            ${p.links
              .map(
                (l) =>
                  `<a class="btn ${l.primary ? "primary" : ""}" href="${l.url}" target="_blank" rel="noopener">${escapeHtml(l.label)} ↗</a>`
              )
              .join("")}
          </div>
        </article>
      `
    ).join("");

    const skillCards = SKILLS.map(
      (s) => `
        <div class="skill-group">
          <h4>${escapeHtml(s.category)}</h4>
          <div class="tag-row">
            ${s.items.map((item) => `<span class="tag">${escapeHtml(item)}</span>`).join("")}
          </div>
        </div>
      `
    ).join("");

    const timelineItems = TIMELINE.map(
      (t) => `
        <div class="timeline-item">
          <div class="timeline-period">${escapeHtml(t.period)}</div>
          <h4>${escapeHtml(t.title)}</h4>
          <div class="timeline-sub">${escapeHtml(t.subtitle)}</div>
          <p>${escapeHtml(t.summary)}</p>
        </div>
      `
    ).join("");

    this.classicOverlay.innerHTML = `
      <div class="classic-shell">
        <header class="classic-header">
          <div>
            <div class="eyebrow">${escapeHtml(OWNER.company)} · ${escapeHtml(OWNER.location)}</div>
            <h1>${escapeHtml(OWNER.name)}</h1>
            <p class="lead">${escapeHtml(OWNER.headline)}</p>
          </div>
          <button type="button" class="btn primary" data-action="back-to-3d">← Back to 3D Viceport</button>
        </header>

        <section class="classic-section">
          <h2>About & Engineering Principles</h2>
          <div class="bio-copy">
            ${OWNER.bio.map((p) => `<p>${escapeHtml(p)}</p>`).join("")}
          </div>
          <div class="principles-grid">
            ${OWNER.principles
              .map(
                (pr) => `
                <div class="principle-card">
                  <h4>${escapeHtml(pr.title)}</h4>
                  <p>${escapeHtml(pr.body)}</p>
                </div>
              `
              )
              .join("")}
          </div>
        </section>

        <section class="classic-section">
          <h2>Featured Products</h2>
          <div class="classic-grid">${projectCards}</div>
        </section>

        <section class="classic-section">
          <h2>Tech Stack & Craft</h2>
          <div class="skills-grid">${skillCards}</div>
        </section>

        <section class="classic-section">
          <h2>Journey</h2>
          <div class="timeline-grid">${timelineItems}</div>
        </section>

        <section class="classic-section classic-footer">
          <h2>Connect</h2>
          <div class="link-row">
            <a class="btn primary" href="mailto:${OWNER.links.email}">Email ${escapeHtml(OWNER.links.email)}</a>
            <a class="btn" href="${OWNER.links.github}" target="_blank" rel="noopener">GitHub (@${OWNER.handle}) ↗</a>
            <a class="btn" href="${OWNER.links.hejiSite}" target="_blank" rel="noopener">HEJI Apps Portal ↗</a>
            <a class="btn" href="${OWNER.links.youtube}" target="_blank" rel="noopener">YouTube Demos ↗</a>
          </div>
        </section>
      </div>
    `;

    this.classicOverlay.querySelector('[data-action="back-to-3d"]')?.addEventListener("click", () => {
      this.closeClassic();
    });
  }
}

function buildLandmarkHtml(lm: Landmark): string {
  const closeHeader = `
    <div class="modal-top" style="--accent:${lm.color}">
      <div>
        <div class="eyebrow">${escapeHtml(lm.district)}</div>
        <h2>${escapeHtml(lm.label)}</h2>
      </div>
      <button type="button" class="icon-close" data-action="close-modal" aria-label="Close">✕</button>
    </div>
  `;

  if (lm.kind === "project" && lm.projectId) {
    const project = PROJECTS.find((p) => p.id === lm.projectId);
    if (project) {
      return `
        ${closeHeader}
        <p class="modal-tagline" style="color:${project.accentColor}">${escapeHtml(project.tagline)}</p>
        <p class="modal-desc">${escapeHtml(project.description)}</p>
        <div class="tag-row">
          ${project.platforms.map((pl) => `<span class="tag">${escapeHtml(pl)}</span>`).join("")}
        </div>
        <ul class="bullet-list">
          ${project.highlights.map((h) => `<li>${escapeHtml(h)}</li>`).join("")}
        </ul>
        <div class="modal-footer">
          <div class="link-row">
            ${project.links
              .map(
                (l) =>
                  `<a class="btn ${l.primary ? "primary" : ""}" href="${l.url}" target="_blank" rel="noopener">${escapeHtml(l.label)} ↗</a>`
              )
              .join("")}
          </div>
          <button type="button" class="btn ghost" data-action="close-modal">Resume Driving [ESC]</button>
        </div>
      `;
    }
  }

  if (lm.kind === "about") {
    return `
      ${closeHeader}
      <p class="modal-tagline" style="color:${lm.color}">${escapeHtml(OWNER.role)} · ${escapeHtml(OWNER.location)}</p>
      <div class="bio-copy">
        ${OWNER.bio.map((p) => `<p>${escapeHtml(p)}</p>`).join("")}
      </div>
      <div class="principles-grid compact">
        ${OWNER.principles
          .map(
            (pr) => `
          <div class="principle-card">
            <h4>${escapeHtml(pr.title)}</h4>
            <p>${escapeHtml(pr.body)}</p>
          </div>
        `
          )
          .join("")}
      </div>
      <div class="modal-footer">
        <a class="btn primary" href="${OWNER.links.hejiSite}" target="_blank" rel="noopener">Explore All HEJI Apps ↗</a>
        <button type="button" class="btn ghost" data-action="close-modal">Resume Driving [ESC]</button>
      </div>
    `;
  }

  if (lm.kind === "skills") {
    return `
      ${closeHeader}
      <p class="modal-tagline" style="color:${lm.color}">Full-Stack · Native Mobile · Wearables · Edge · AI</p>
      <div class="skills-grid compact">
        ${SKILLS.map(
          (s) => `
          <div class="skill-group">
            <h4>${escapeHtml(s.category)}</h4>
            <div class="tag-row">
              ${s.items.map((i) => `<span class="tag">${escapeHtml(i)}</span>`).join("")}
            </div>
          </div>
        `
        ).join("")}
      </div>
      <div class="modal-footer">
        <a class="btn primary" href="${OWNER.links.repo}" target="_blank" rel="noopener">Inspect Monorepo on GitHub ↗</a>
        <button type="button" class="btn ghost" data-action="close-modal">Resume Driving [ESC]</button>
      </div>
    `;
  }

  if (lm.kind === "timeline") {
    return `
      ${closeHeader}
      <div class="timeline-grid compact">
        ${TIMELINE.map(
          (t) => `
          <div class="timeline-item">
            <div class="timeline-period">${escapeHtml(t.period)}</div>
            <h4>${escapeHtml(t.title)}</h4>
            <div class="timeline-sub">${escapeHtml(t.subtitle)}</div>
            <p>${escapeHtml(t.summary)}</p>
          </div>
        `
        ).join("")}
      </div>
      <div class="modal-footer">
        <a class="btn primary" href="${OWNER.links.hejiSite}" target="_blank" rel="noopener">HEJI Apps Portal ↗</a>
        <button type="button" class="btn ghost" data-action="close-modal">Resume Driving [ESC]</button>
      </div>
    `;
  }

  // Contact payphone
  return `
    ${closeHeader}
    <p class="modal-tagline" style="color:${lm.color}">Direct line to ${escapeHtml(OWNER.name)} (${escapeHtml(OWNER.company)})</p>
    <p class="modal-desc">Want to collaborate on AI-native tools, offline-first apps, smart-glasses software, or just say hi? Reach out directly on any channel below.</p>
    <div class="contact-actions">
      <a class="btn primary" href="mailto:${OWNER.links.email}">Send Email ↗</a>
      <button type="button" class="btn" data-action="copy-email">Copy ${escapeHtml(OWNER.links.email)}</button>
      <a class="btn" href="${OWNER.links.github}" target="_blank" rel="noopener">GitHub (@${OWNER.handle}) ↗</a>
      <a class="btn" href="${OWNER.links.hejiSite}" target="_blank" rel="noopener">HEJI Apps Site ↗</a>
      <a class="btn" href="${OWNER.links.youtube}" target="_blank" rel="noopener">YouTube Channel ↗</a>
    </div>
    <div class="modal-footer">
      <span></span>
      <button type="button" class="btn ghost" data-action="close-modal">Hang Up & Drive [ESC]</button>
    </div>
  `;
}
