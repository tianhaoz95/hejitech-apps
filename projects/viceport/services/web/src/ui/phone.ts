import { LANDMARKS, type Landmark } from "../data/worldConfig";
import { OWNER } from "../data/portfolio";
import { RADIO_STATIONS, type RadioStationId } from "../sim/audio";
import { TIME_ORDER, TIME_PRESETS, type TimeOfDay } from "../world/sceneManager";
import { escapeHtml } from "./hud";

export interface PhoneCallbacks {
  onFastTravel: (landmark: Landmark) => void;
  onSetTimeOfDay: (mode: TimeOfDay) => void;
  onSetStation: (id: RadioStationId) => void;
  onClearWanted: () => void;
  onOpenClassic: () => void;
  onClose: () => void;
}

export class PhoneController {
  private readonly root: HTMLElement;
  private open = false;
  private readonly cb: PhoneCallbacks;

  constructor(callbacks: PhoneCallbacks) {
    this.root = document.getElementById("phone-panel")!;
    this.cb = callbacks;
    this.render("sunset", "vice-fm", new Set());
  }

  isOpen(): boolean {
    return this.open;
  }

  toggle(timeOfDay: TimeOfDay, station: RadioStationId, visited: ReadonlySet<string>): boolean {
    this.open = !this.open;
    if (this.open) {
      this.render(timeOfDay, station, visited);
      this.root.classList.add("open");
    } else {
      this.root.classList.remove("open");
    }
    return this.open;
  }

  close(): void {
    this.open = false;
    this.root.classList.remove("open");
  }

  render(timeOfDay: TimeOfDay, station: RadioStationId, visited: ReadonlySet<string>): void {
    const timeButtons = TIME_ORDER.map((t) => {
      const p = TIME_PRESETS[t];
      return `<button type="button" class="phone-chip ${t === timeOfDay ? "active" : ""}" data-time="${t}">${escapeHtml(p.label.split(" ")[1] ?? p.label)}</button>`;
    }).join("");

    const radioLabels: Record<RadioStationId, string> = {
      "vice-fm": "Vice FM",
      "leonida-lofi": "Lo-Fi",
      off: "Off",
    };
    const radioButtons = RADIO_STATIONS.map(
      (s) =>
        `<button type="button" class="phone-chip ${s.id === station ? "active" : ""}" data-radio="${s.id}">${radioLabels[s.id]}</button>`
    ).join("");

    const travelItems = LANDMARKS.map((lm) => {
      const done = visited.has(lm.id);
      return `
        <button type="button" class="phone-travel-btn" data-travel="${lm.id}">
          <span class="dot" style="background:${lm.color}"></span>
          <span class="travel-meta">
            <strong>${escapeHtml(lm.shortLabel)}</strong>
            <small>${escapeHtml(lm.district)}</small>
          </span>
          <span class="travel-tag">${done ? "✓" : "GO →"}</span>
        </button>
      `;
    }).join("");

    this.root.innerHTML = `
      <div class="phone-notch"></div>
      <div class="phone-header">
        <div>
          <div class="phone-brand">HEJI OS · VICEPORT</div>
          <div class="phone-sub">Fast Travel & Controls</div>
        </div>
        <button type="button" class="phone-close" data-action="close" aria-label="Close phone">✕</button>
      </div>
      <div class="phone-body">
        <div class="phone-section">
          <div class="phone-label">TIME OF DAY</div>
          <div class="phone-chips">${timeButtons}</div>
        </div>
        <div class="phone-section">
          <div class="phone-label">CAR RADIO</div>
          <div class="phone-chips cols-3">${radioButtons}</div>
        </div>
        <div class="phone-section">
          <div class="phone-label">FAST TRAVEL (${visited.size}/${LANDMARKS.length} VISITED)</div>
          <div class="phone-travel-list">${travelItems}</div>
        </div>
        <div class="phone-actions">
          <button type="button" class="phone-action-btn" data-action="clear-wanted">Clear Wanted Stars</button>
          <button type="button" class="phone-action-btn primary" data-action="classic">Classic 2D Portfolio</button>
          <a class="phone-action-btn" href="${OWNER.links.github}" target="_blank" rel="noopener">GitHub ↗</a>
        </div>
      </div>
    `;

    this.root.querySelector('[data-action="close"]')?.addEventListener("click", () => {
      this.close();
      this.cb.onClose();
    });
    this.root.querySelector('[data-action="clear-wanted"]')?.addEventListener("click", () => {
      this.cb.onClearWanted();
    });
    this.root.querySelector('[data-action="classic"]')?.addEventListener("click", () => {
      this.close();
      this.cb.onOpenClassic();
    });
    this.root.querySelectorAll<HTMLButtonElement>("[data-time]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const t = btn.dataset.time as TimeOfDay;
        this.cb.onSetTimeOfDay(t);
        this.render(t, station, visited);
      });
    });
    this.root.querySelectorAll<HTMLButtonElement>("[data-radio]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const r = btn.dataset.radio as RadioStationId;
        this.cb.onSetStation(r);
        this.render(timeOfDay, r, visited);
      });
    });
    this.root.querySelectorAll<HTMLButtonElement>("[data-travel]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const lm = LANDMARKS.find((item) => item.id === btn.dataset.travel);
        if (lm) {
          this.close();
          this.cb.onFastTravel(lm);
        }
      });
    });
  }
}
