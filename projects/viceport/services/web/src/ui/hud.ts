import { LANDMARKS, ROAD_CONFIG, WORLD_BOUNDS, type Landmark } from "../data/worldConfig";
import type { TrafficAgent } from "../sim/cityAI";

export interface HudUpdateData {
  playerX: number;
  playerZ: number;
  playerYaw: number;
  carX: number;
  carZ: number;
  isDriving: boolean;
  speed: number;
  nitro: number;
  cash: number;
  wantedLevel: number;
  collectedCount: number;
  totalCollectibles: number;
  visitedCount: number;
  totalLandmarks: number;
  district: string;
  nearbyLandmark: Landmark | null;
  canEnterCar: boolean;
  traffic: readonly TrafficAgent[];
  visitedIds: ReadonlySet<string>;
}

export class HudController {
  private readonly minimapCanvas: HTMLCanvasElement;
  private readonly minimapCtx: CanvasRenderingContext2D | null;
  private readonly districtEl: HTMLElement;
  private readonly cashEl: HTMLElement;
  private readonly starsEl: HTMLElement;
  private readonly chipsEl: HTMLElement;
  private readonly speedNumEl: HTMLElement;
  private readonly modeTagEl: HTMLElement;
  private readonly nitroFillEl: HTMLElement;
  private readonly promptEl: HTMLElement;
  private readonly bannerEl: HTMLElement;
  private bannerTimer: number | null = null;

  constructor() {
    this.minimapCanvas = document.getElementById("minimap-canvas") as HTMLCanvasElement;
    this.minimapCtx = this.minimapCanvas.getContext("2d");
    this.districtEl = document.getElementById("hud-district")!;
    this.cashEl = document.getElementById("hud-cash")!;
    this.starsEl = document.getElementById("hud-stars")!;
    this.chipsEl = document.getElementById("hud-chips")!;
    this.speedNumEl = document.getElementById("hud-speed-num")!;
    this.modeTagEl = document.getElementById("hud-mode-tag")!;
    this.nitroFillEl = document.getElementById("hud-nitro-fill")!;
    this.promptEl = document.getElementById("hud-prompt")!;
    this.bannerEl = document.getElementById("hud-banner")!;
  }

  showBanner(title: string, subtitle?: string, accent = "#00f0ff"): void {
    if (this.bannerTimer !== null) {
      window.clearTimeout(this.bannerTimer);
    }
    this.bannerEl.innerHTML = `
      <div class="banner-title" style="color:${accent}">${escapeHtml(title)}</div>
      ${subtitle ? `<div class="banner-sub">${escapeHtml(subtitle)}</div>` : ""}
    `;
    this.bannerEl.classList.add("visible");
    this.bannerTimer = window.setTimeout(() => {
      this.bannerEl.classList.remove("visible");
    }, 3200);
  }

  update(data: HudUpdateData): void {
    this.districtEl.textContent = data.district;
    this.cashEl.textContent = `$${data.cash.toLocaleString("en-US").padStart(6, "0")}`;
    this.chipsEl.textContent = `CHIPS ${data.collectedCount}/${data.totalCollectibles} · SPOTS ${data.visitedCount}/${data.totalLandmarks}`;

    // Render 5-star wanted/vibe meter
    let starsHtml = "";
    for (let i = 1; i <= 5; i++) {
      const active = i <= data.wantedLevel;
      starsHtml += `<span class="star ${active ? "active" : ""}">★</span>`;
    }
    if (this.starsEl.innerHTML !== starsHtml) {
      this.starsEl.innerHTML = starsHtml;
    }

    // Speedometer (scale units/s to arcade MPH)
    const mph = Math.round(Math.abs(data.speed) * 2.55);
    this.speedNumEl.textContent = String(mph);
    this.modeTagEl.textContent = data.isDriving ? "VICE COUPE" : "ON FOOT";
    this.nitroFillEl.style.width = `${Math.round(data.nitro)}%`;

    // Context action prompt
    if (data.nearbyLandmark) {
      this.promptEl.innerHTML = `<span class="key">E</span> Inspect <strong>${escapeHtml(data.nearbyLandmark.label)}</strong>`;
      this.promptEl.classList.add("visible");
    } else if (!data.isDriving && data.canEnterCar) {
      this.promptEl.innerHTML = `<span class="key">F</span> Enter <strong>Vice Coupe</strong>`;
      this.promptEl.classList.add("visible");
    } else {
      this.promptEl.classList.remove("visible");
    }

    this.drawMinimap(data);
  }

  private drawMinimap(data: HudUpdateData): void {
    const ctx = this.minimapCtx;
    if (!ctx) return;
    const w = this.minimapCanvas.width;
    const h = this.minimapCanvas.height;
    ctx.clearRect(0, 0, w, h);

    // Ocean backdrop
    ctx.fillStyle = "#081c3a";
    ctx.fillRect(0, 0, w, h);

    const pad = 12;
    const worldW = WORLD_BOUNDS.islandMaxX - WORLD_BOUNDS.islandMinX;
    const worldH = WORLD_BOUNDS.islandMaxZ - WORLD_BOUNDS.islandMinZ;
    const toX = (wx: number) => pad + ((wx - WORLD_BOUNDS.islandMinX) / worldW) * (w - pad * 2);
    const toY = (wz: number) => pad + ((wz - WORLD_BOUNDS.islandMinZ) / worldH) * (h - pad * 2);

    // Island urban landmass
    ctx.fillStyle = "#26233f";
    ctx.fillRect(toX(-122), toY(-120), toX(95) - toX(-122), toY(120) - toY(-120));

    // Golden beach strip
    ctx.fillStyle = "#c99f68";
    ctx.fillRect(toX(95), toY(-118), toX(138) - toX(95), toY(118) - toY(-118));

    // Roads
    ctx.strokeStyle = "#5b5578";
    ctx.lineWidth = 5;
    for (const rx of ROAD_CONFIG.verticalX) {
      ctx.beginPath();
      ctx.moveTo(toX(rx), toY(ROAD_CONFIG.minZ));
      ctx.lineTo(toX(rx), toY(ROAD_CONFIG.maxZ));
      ctx.stroke();
    }
    for (const rz of ROAD_CONFIG.horizontalZ) {
      ctx.beginPath();
      ctx.moveTo(toX(ROAD_CONFIG.minX), toY(rz));
      ctx.lineTo(toX(ROAD_CONFIG.maxX), toY(rz));
      ctx.stroke();
    }

    // Landmark blips
    for (const lm of LANDMARKS) {
      const lx = toX(lm.x);
      const ly = toY(lm.z);
      ctx.beginPath();
      ctx.arc(lx, ly, 3.6, 0, Math.PI * 2);
      ctx.fillStyle = lm.color;
      ctx.fill();
      if (!data.visitedIds.has(lm.id)) {
        ctx.strokeStyle = "#ffffff";
        ctx.lineWidth = 1.2;
        ctx.stroke();
      }
    }

    // Traffic dots
    for (const car of data.traffic) {
      const cx = toX(car.x);
      const cy = toY(car.z);
      ctx.fillStyle = car.isPolice ? (data.wantedLevel > 0 ? "#ff2a55" : "#4da6ff") : "#9ca3c9";
      ctx.fillRect(cx - 1.8, cy - 1.8, 3.6, 3.6);
    }

    // Parked car icon if on foot
    if (!data.isDriving) {
      ctx.fillStyle = "#ff2e93";
      ctx.fillRect(toX(data.carX) - 3, toY(data.carZ) - 3, 6, 6);
    }

    // Player directional triangle
    const px = toX(data.playerX);
    const py = toY(data.playerZ);
    ctx.save();
    ctx.translate(px, py);
    // Forward is (-sin(yaw), -cos(yaw)) in world (x, z) -> canvas (x, y)
    ctx.rotate(-data.playerYaw);
    ctx.beginPath();
    ctx.moveTo(0, -6.5);
    ctx.lineTo(4.8, 5.2);
    ctx.lineTo(0, 2.5);
    ctx.lineTo(-4.8, 5.2);
    ctx.closePath();
    ctx.fillStyle = "#ffffff";
    ctx.fill();
    ctx.strokeStyle = "#00f0ff";
    ctx.lineWidth = 1.4;
    ctx.stroke();
    ctx.restore();
  }
}

export function escapeHtml(str: string): string {
  return str
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}
