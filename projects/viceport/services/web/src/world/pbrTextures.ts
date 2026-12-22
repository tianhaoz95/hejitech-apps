import * as THREE from "three";

export interface PBRMaterialSet {
  asphaltMap: THREE.CanvasTexture;
  asphaltRoughness: THREE.CanvasTexture;
  sidewalkMap: THREE.CanvasTexture;
  sandMap: THREE.CanvasTexture;
  boardwalkMap: THREE.CanvasTexture;
  glassTowerMap: THREE.CanvasTexture;
  glassTowerEmissive: THREE.CanvasTexture;
  artDecoMap: THREE.CanvasTexture;
}

/**
 * Generates high-resolution procedural PBR textures (albedo, roughness, emissive)
 * so roads, sidewalks, beaches, and glass towers have realistic surface detail.
 */
export function createPBRTextures(): PBRMaterialSet {
  const asphaltMap = makeAsphaltAlbedo();
  const asphaltRoughness = makeAsphaltRoughness();
  const sidewalkMap = makeSidewalkTiles();
  const sandMap = makeBeachSand();
  const boardwalkMap = makeBoardwalkPlanks();
  const { map: glassTowerMap, emissive: glassTowerEmissive } = makeGlassFacade();
  const artDecoMap = makeArtDecoStucco();

  return {
    asphaltMap,
    asphaltRoughness,
    sidewalkMap,
    sandMap,
    boardwalkMap,
    glassTowerMap,
    glassTowerEmissive,
    artDecoMap,
  };
}

function configureTex(tex: THREE.CanvasTexture, repeatX: number, repeatY: number, srgb = true): THREE.CanvasTexture {
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(repeatX, repeatY);
  tex.anisotropy = 8;
  if (srgb) tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function makeAsphaltAlbedo(): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 512;
  c.height = 512;
  const ctx = c.getContext("2d")!;
  ctx.fillStyle = "#1c1e26";
  ctx.fillRect(0, 0, 512, 512);

  // Subtle aggregate grain
  for (let i = 0; i < 14000; i++) {
    const x = (i * 73) % 512;
    const y = (i * 137 + Math.floor(i / 7)) % 512;
    const v = 22 + ((i * 19) % 24);
    ctx.fillStyle = `rgb(${v},${v + 1},${v + 6})`;
    ctx.fillRect(x, y, 2, 2);
  }

  // Subtle tire wear lanes
  const grad = ctx.createLinearGradient(0, 0, 512, 0);
  grad.addColorStop(0.0, "rgba(0,0,0,0.18)");
  grad.addColorStop(0.22, "rgba(0,0,0,0.02)");
  grad.addColorStop(0.32, "rgba(255,255,255,0.03)");
  grad.addColorStop(0.5, "rgba(0,0,0,0.08)");
  grad.addColorStop(0.68, "rgba(255,255,255,0.03)");
  grad.addColorStop(0.78, "rgba(0,0,0,0.02)");
  grad.addColorStop(1.0, "rgba(0,0,0,0.18)");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 512, 512);

  // Outer white shoulder lines
  ctx.fillStyle = "rgba(215, 222, 240, 0.55)";
  ctx.fillRect(14, 0, 6, 512);
  ctx.fillRect(492, 0, 6, 512);

  return configureTex(new THREE.CanvasTexture(c), 1, 14, true);
}

function makeAsphaltRoughness(): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext("2d")!;
  ctx.fillStyle = "#969696";
  ctx.fillRect(0, 0, 256, 256);

  // Subtle damp Miami evening sheen patches (darker = glossier reflections)
  for (let i = 0; i < 24; i++) {
    const x = (i * 59) % 256;
    const y = (i * 97) % 256;
    const r = 24 + (i % 4) * 14;
    const g = ctx.createRadialGradient(x, y, 2, x, y, r);
    g.addColorStop(0, "rgba(55,55,55,0.55)");
    g.addColorStop(1, "rgba(150,150,150,0)");
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.arc(x, y, r, 0, Math.PI * 2);
    ctx.fill();
  }
  return configureTex(new THREE.CanvasTexture(c), 1, 14, false);
}

function makeSidewalkTiles(): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext("2d")!;
  ctx.fillStyle = "#6a647a";
  ctx.fillRect(0, 0, 256, 256);

  ctx.strokeStyle = "rgba(30, 25, 44, 0.35)";
  ctx.lineWidth = 3;
  for (let i = 0; i <= 256; i += 64) {
    ctx.beginPath();
    ctx.moveTo(i, 0);
    ctx.lineTo(i, 256);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(0, i);
    ctx.lineTo(256, i);
    ctx.stroke();
  }
  return configureTex(new THREE.CanvasTexture(c), 6, 36, true);
}

function makeBeachSand(): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext("2d")!;
  ctx.fillStyle = "#e8c48e";
  ctx.fillRect(0, 0, 256, 256);

  // Soft wind-blown sand ripples
  for (let y = 0; y < 256; y += 8) {
    ctx.fillStyle = y % 16 === 0 ? "rgba(255,244,218,0.22)" : "rgba(180,136,84,0.12)";
    ctx.fillRect(0, y, 256, 3);
  }
  for (let i = 0; i < 4000; i++) {
    const x = (i * 47) % 256;
    const y = (i * 89) % 256;
    ctx.fillStyle = i % 2 === 0 ? "rgba(255,250,235,0.2)" : "rgba(165,120,70,0.16)";
    ctx.fillRect(x, y, 1.5, 1.5);
  }
  return configureTex(new THREE.CanvasTexture(c), 8, 28, true);
}

function makeBoardwalkPlanks(): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext("2d")!;
  ctx.fillStyle = "#8a5a3c";
  ctx.fillRect(0, 0, 256, 256);
  for (let y = 0; y < 256; y += 16) {
    ctx.fillStyle = y % 32 === 0 ? "#966343" : "#7d4f34";
    ctx.fillRect(0, y, 256, 14);
    ctx.fillStyle = "#3c2314";
    ctx.fillRect(0, y + 14, 256, 2);
  }
  return configureTex(new THREE.CanvasTexture(c), 1, 32, true);
}

function makeGlassFacade(): { map: THREE.CanvasTexture; emissive: THREE.CanvasTexture } {
  const albedo = document.createElement("canvas");
  albedo.width = 512;
  albedo.height = 1024;
  const ctx = albedo.getContext("2d")!;

  const em = document.createElement("canvas");
  em.width = 512;
  em.height = 1024;
  const ectx = em.getContext("2d")!;

  // Dark metallic curtain-wall frame
  ctx.fillStyle = "#161b2c";
  ctx.fillRect(0, 0, 512, 1024);
  ectx.fillStyle = "#000000";
  ectx.fillRect(0, 0, 512, 1024);

  const cols = 8;
  const rows = 20;
  const cw = 512 / cols;
  const rh = 1024 / rows;

  for (let r = 0; r < rows; r++) {
    // Floor slab divider
    ctx.fillStyle = "#222940";
    ctx.fillRect(0, r * rh, 512, 7);

    for (let c = 0; c < cols; c++) {
      const seed = (r * 37 + c * 19 + r * c) % 17;
      const wx = c * cw + 5;
      const wy = r * rh + 9;
      const ww = cw - 10;
      const wh = rh - 14;

      // Reflective glass gradient
      const g = ctx.createLinearGradient(wx, wy, wx, wy + wh);
      if (seed < 7) {
        g.addColorStop(0, "#1d2c4a");
        g.addColorStop(1, "#0f172a");
      } else if (seed < 12) {
        // Warm interior office / condo glow
        g.addColorStop(0, "#ffcf8c");
        g.addColorStop(1, "#b86b4b");
        ectx.fillStyle = "#ffbf73";
        ectx.fillRect(wx + 2, wy + 2, ww - 4, wh - 4);
      } else if (seed < 15) {
        // Cool cyan penthouse glow
        g.addColorStop(0, "#7ceeff");
        g.addColorStop(1, "#2a5d8a");
        ectx.fillStyle = "#48d4ff";
        ectx.fillRect(wx + 2, wy + 2, ww - 4, wh - 4);
      } else {
        // Magenta lounge accent
        g.addColorStop(0, "#ff7cc8");
        g.addColorStop(1, "#6a2564");
        ectx.fillStyle = "#ff5cb8";
        ectx.fillRect(wx + 2, wy + 2, ww - 4, wh - 4);
      }
      ctx.fillStyle = g;
      ctx.fillRect(wx, wy, ww, wh);
    }
  }

  return {
    map: configureTex(new THREE.CanvasTexture(albedo), 1, 1, true),
    emissive: configureTex(new THREE.CanvasTexture(em), 1, 1, true),
  };
}

function makeArtDecoStucco(): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 512;
  c.height = 512;
  const ctx = c.getContext("2d")!;
  ctx.fillStyle = "#efe7e2";
  ctx.fillRect(0, 0, 512, 512);

  // Subtle horizontal Art Deco fluting & warm recessed windows
  const rows = 5;
  const cols = 6;
  const rh = 512 / rows;
  const cw = 512 / cols;
  for (let r = 0; r < rows; r++) {
    ctx.fillStyle = "rgba(255,255,255,0.35)";
    ctx.fillRect(0, r * rh, 512, 6);
    for (let col = 0; col < cols; col++) {
      const wx = col * cw + 14;
      const wy = r * rh + 18;
      ctx.fillStyle = "#222940";
      ctx.fillRect(wx, wy, cw - 28, rh - 36);
      ctx.fillStyle = (r + col) % 3 === 0 ? "rgba(255, 210, 145, 0.72)" : "rgba(110, 195, 235, 0.35)";
      ctx.fillRect(wx + 4, wy + 4, cw - 36, rh - 44);
    }
  }
  return configureTex(new THREE.CanvasTexture(c), 1, 1, true);
}
