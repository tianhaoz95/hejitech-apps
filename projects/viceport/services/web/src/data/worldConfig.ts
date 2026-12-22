export type LandmarkKind = "about" | "project" | "skills" | "timeline" | "contact";

export interface Landmark {
  id: string;
  label: string;
  shortLabel: string;
  district: string;
  kind: LandmarkKind;
  projectId?: string;
  x: number;
  z: number;
  color: string;
  /** Spawn point & heading (radians, 0 = North/-Z) when fast-traveling here */
  spawnX: number;
  spawnZ: number;
  spawnYaw: number;
}

export interface BuildingSpec {
  id: string;
  x: number;
  z: number;
  width: number;
  depth: number;
  height: number;
  bodyColor: string;
  trimColor: string;
  style: "artdeco" | "tower" | "pavilion" | "hotel" | "booth";
  billboardTitle?: string;
  billboardSubtitle?: string;
  billboardColor?: string;
  billboardFace?: "N" | "S" | "E" | "W";
}

export interface StuntRampSpec {
  id: string;
  name: string;
  x: number;
  z: number;
  width: number;
  length: number;
  height: number;
  /** Direction the ramp launches toward (radians, 0 = North/-Z) */
  yaw: number;
  color: string;
}

export interface CollectibleSpec {
  id: string;
  label: string;
  x: number;
  z: number;
}

export interface AABB {
  minX: number;
  maxX: number;
  minZ: number;
  maxZ: number;
  height: number;
}

export const WORLD_BOUNDS = {
  islandMinX: -124,
  islandMaxX: 140,
  islandMinZ: -124,
  islandMaxZ: 124,
  drivableMinX: -116,
  drivableMaxX: 132,
  drivableMinZ: -116,
  drivableMaxZ: 116,
};

/**
 * Road centerlines:
 * Vertical roads at x = -78, 0, +78 (z from -90 to +90)
 * Horizontal roads at z = -90, 0, +90 (x from -78 to +78)
 */
export const ROAD_CONFIG = {
  width: 14,
  sidewalkWidth: 4,
  verticalX: [-78, 0, 78] as readonly number[],
  horizontalZ: [-90, 0, 90] as readonly number[],
  minX: -78,
  maxX: 78,
  minZ: -90,
  maxZ: 90,
};

export const PLAYER_START = {
  x: 78,
  z: 48,
  yaw: 0, // Facing North along Ocean Drive
};

export const LANDMARKS: Landmark[] = [
  {
    id: "about-pavilion",
    label: "Ocean Drive — About Tianhao",
    shortLabel: "About Me",
    district: "Ocean Drive",
    kind: "about",
    x: 96,
    z: 10,
    color: "#ff4fd8",
    spawnX: 81,
    spawnZ: 18,
    spawnYaw: -Math.PI * 0.25,
  },
  {
    id: "proj-waypack",
    label: "Waypack — Offline Trip Bundles",
    shortLabel: "Waypack",
    district: "Neon Strip",
    kind: "project",
    projectId: "waypack",
    x: 56,
    z: -77,
    color: "#00f0ff",
    spawnX: 56,
    spawnZ: -86,
    spawnYaw: Math.PI,
  },
  {
    id: "proj-folio",
    label: "Folio — Shared AI Artifacts",
    shortLabel: "Folio",
    district: "Neon Strip",
    kind: "project",
    projectId: "folio",
    x: 24,
    z: -77,
    color: "#ff3ea5",
    spawnX: 24,
    spawnZ: -86,
    spawnYaw: Math.PI,
  },
  {
    id: "proj-hq",
    label: "HQ — Repo Autopilot",
    shortLabel: "HQ",
    district: "Neon Strip",
    kind: "project",
    projectId: "hq",
    x: 13,
    z: -32,
    color: "#ff9e2c",
    spawnX: 3,
    spawnZ: -32,
    spawnYaw: -Math.PI * 0.5,
  },
  {
    id: "proj-headway",
    label: "Headway & G2 Digest — Smart Glasses",
    shortLabel: "Headway & G2",
    district: "Ocean Drive",
    kind: "project",
    projectId: "headway",
    x: 65,
    z: -38,
    color: "#7cff6b",
    spawnX: 75,
    spawnZ: -38,
    spawnYaw: Math.PI * 0.5,
  },
  {
    id: "proj-fitloop",
    label: "FitLoop — AI Coaching",
    shortLabel: "FitLoop",
    district: "Ocean Drive",
    kind: "project",
    projectId: "fitloop",
    x: 65,
    z: 34,
    color: "#ffe44d",
    spawnX: 75,
    spawnZ: 34,
    spawnYaw: Math.PI * 0.5,
  },
  {
    id: "proj-weehours",
    label: "Wee Hours & Family Suite",
    shortLabel: "Wee Hours",
    district: "Ocean Drive",
    kind: "project",
    projectId: "weehours",
    x: 24,
    z: 77,
    color: "#b47bff",
    spawnX: 24,
    spawnZ: 86,
    spawnYaw: 0,
  },
  {
    id: "proj-devtools",
    label: "Polymath, Meowtrix & nolid",
    shortLabel: "Dev Tools",
    district: "Skyline Blvd",
    kind: "project",
    projectId: "devtools",
    x: -24,
    z: -77,
    color: "#ff5c7c",
    spawnX: -24,
    spawnZ: -86,
    spawnYaw: Math.PI,
  },
  {
    id: "proj-feedbackkit",
    label: "FeedbackKit & Tradeboard",
    shortLabel: "FeedbackKit",
    district: "Skyline Blvd",
    kind: "project",
    projectId: "feedbackkit",
    x: -65,
    z: -36,
    color: "#38f2b5",
    spawnX: -75,
    spawnZ: -36,
    spawnYaw: -Math.PI * 0.5,
  },
  {
    id: "skills-tower",
    label: "Skyline Tower — Tech Stack & Craft",
    shortLabel: "Tech Stack",
    district: "Skyline Blvd",
    kind: "skills",
    x: -13,
    z: -24,
    color: "#00d9ff",
    spawnX: -3,
    spawnZ: -24,
    spawnYaw: Math.PI * 0.5,
  },
  {
    id: "timeline-plaza",
    label: "Bayfront Plaza — Journey & Philosophy",
    shortLabel: "Journey",
    district: "Bayfront Plaza",
    kind: "timeline",
    x: -24,
    z: 77,
    color: "#ffb84d",
    spawnX: -24,
    spawnZ: 86,
    spawnYaw: 0,
  },
  {
    id: "contact-payphone",
    label: "Bayfront Payphone — Contact & Links",
    shortLabel: "Contact",
    district: "Bayfront Plaza",
    kind: "contact",
    x: -65,
    z: 42,
    color: "#ff2a85",
    spawnX: -75,
    spawnZ: 42,
    spawnYaw: -Math.PI * 0.5,
  },
];

export const BUILDINGS: BuildingSpec[] = [
  // === NE BLOCK: Neon Strip (x in [16, 62], z in [-72, -16]) ===
  {
    id: "b-waypack",
    x: 50,
    z: -58,
    width: 18,
    depth: 18,
    height: 30,
    bodyColor: "#24193a",
    trimColor: "#00f0ff",
    style: "hotel",
    billboardTitle: "WAYPACK",
    billboardSubtitle: "OFFLINE TRIP BUNDLES",
    billboardColor: "#00f0ff",
    billboardFace: "N",
  },
  {
    id: "b-folio",
    x: 26,
    z: -58,
    width: 18,
    depth: 18,
    height: 36,
    bodyColor: "#2a1638",
    trimColor: "#ff3ea5",
    style: "tower",
    billboardTitle: "FOLIO",
    billboardSubtitle: "SHARED AI ARTIFACTS",
    billboardColor: "#ff3ea5",
    billboardFace: "N",
  },
  {
    id: "b-hq",
    x: 26,
    z: -30,
    width: 18,
    depth: 20,
    height: 44,
    bodyColor: "#1f1d3a",
    trimColor: "#ff9e2c",
    style: "tower",
    billboardTitle: "HQ",
    billboardSubtitle: "REPO AUTOPILOT",
    billboardColor: "#ff9e2c",
    billboardFace: "W",
  },
  {
    id: "b-headway",
    x: 52,
    z: -32,
    width: 16,
    depth: 20,
    height: 24,
    bodyColor: "#332246",
    trimColor: "#7cff6b",
    style: "artdeco",
    billboardTitle: "HEADWAY",
    billboardSubtitle: "EVEN G2 + CALTRAIN",
    billboardColor: "#7cff6b",
    billboardFace: "E",
  },

  // === SE BLOCK: Ocean Drive Art Deco (x in [16, 62], z in [16, 72]) ===
  {
    id: "b-fitloop",
    x: 52,
    z: 32,
    width: 18,
    depth: 22,
    height: 22,
    bodyColor: "#ff9bb8",
    trimColor: "#ffe44d",
    style: "artdeco",
    billboardTitle: "FITLOOP",
    billboardSubtitle: "AI AGENT COACHING",
    billboardColor: "#ffe44d",
    billboardFace: "E",
  },
  {
    id: "b-weehours",
    x: 26,
    z: 58,
    width: 20,
    depth: 18,
    height: 20,
    bodyColor: "#8be0ff",
    trimColor: "#b47bff",
    style: "artdeco",
    billboardTitle: "WEE HOURS",
    billboardSubtitle: "3AM VOICE BABY LOG",
    billboardColor: "#b47bff",
    billboardFace: "S",
  },
  {
    id: "b-pastel-1",
    x: 26,
    z: 28,
    width: 18,
    depth: 18,
    height: 16,
    bodyColor: "#ffd2a6",
    trimColor: "#00f0ff",
    style: "hotel",
  },
  {
    id: "b-pastel-2",
    x: 52,
    z: 60,
    width: 16,
    depth: 16,
    height: 18,
    bodyColor: "#c8a2ff",
    trimColor: "#ff3ea5",
    style: "artdeco",
  },

  // === NW BLOCK: Skyline Blvd (x in [-62, -16], z in [-72, -16]) ===
  {
    id: "b-devtools",
    x: -26,
    z: -58,
    width: 18,
    depth: 18,
    height: 46,
    bodyColor: "#1b1c36",
    trimColor: "#ff5c7c",
    style: "tower",
    billboardTitle: "POLYMATH",
    billboardSubtitle: "MEOWTRIX & NOLID",
    billboardColor: "#ff5c7c",
    billboardFace: "N",
  },
  {
    id: "b-feedbackkit",
    x: -52,
    z: -36,
    width: 18,
    depth: 22,
    height: 38,
    bodyColor: "#18243a",
    trimColor: "#38f2b5",
    style: "tower",
    billboardTitle: "FEEDBACKKIT",
    billboardSubtitle: "CLOSED-LOOP FIXES",
    billboardColor: "#38f2b5",
    billboardFace: "W",
  },
  {
    id: "b-skills",
    x: -26,
    z: -28,
    width: 18,
    depth: 20,
    height: 58,
    bodyColor: "#161a32",
    trimColor: "#00d9ff",
    style: "tower",
    billboardTitle: "TECH STACK",
    billboardSubtitle: "SWIFT · TS · MCP · AI",
    billboardColor: "#00d9ff",
    billboardFace: "E",
  },
  {
    id: "b-skyline-4",
    x: -52,
    z: -62,
    width: 16,
    depth: 16,
    height: 32,
    bodyColor: "#241d42",
    trimColor: "#ff72c6",
    style: "tower",
  },

  // === SW BLOCK: Bayfront Plaza (x in [-62, -16], z in [16, 72]) ===
  {
    id: "b-timeline",
    x: -26,
    z: 58,
    width: 20,
    depth: 18,
    height: 26,
    bodyColor: "#2c1e42",
    trimColor: "#ffb84d",
    style: "hotel",
    billboardTitle: "HEJI TECH",
    billboardSubtitle: "BUILDER JOURNEY",
    billboardColor: "#ffb84d",
    billboardFace: "S",
  },
  {
    id: "b-bayfront-hotel",
    x: -26,
    z: 28,
    width: 18,
    depth: 18,
    height: 28,
    bodyColor: "#35214a",
    trimColor: "#00f0ff",
    style: "hotel",
  },
  {
    id: "b-payphone-diner",
    x: -52,
    z: 42,
    width: 16,
    depth: 20,
    height: 14,
    bodyColor: "#3d1e48",
    trimColor: "#ff2a85",
    style: "artdeco",
    billboardTitle: "CONTACT",
    billboardSubtitle: "BAYFRONT PAYPHONE",
    billboardColor: "#ff2a85",
    billboardFace: "W",
  },
  {
    id: "b-sw-corner",
    x: -52,
    z: 64,
    width: 14,
    depth: 12,
    height: 18,
    bodyColor: "#282246",
    trimColor: "#38f2b5",
    style: "artdeco",
  },

  // === BEACHFRONT PAVILION (East of Ocean Drive, x = 108) ===
  {
    id: "b-about-pavilion",
    x: 108,
    z: 10,
    width: 14,
    depth: 22,
    height: 10,
    bodyColor: "#fff1e6",
    trimColor: "#ff4fd8",
    style: "pavilion",
    billboardTitle: "TIANHAO ZHOU",
    billboardSubtitle: "ABOUT & PHILOSOPHY",
    billboardColor: "#ff4fd8",
    billboardFace: "W",
  },
];

export const STUNT_RAMPS: StuntRampSpec[] = [
  {
    id: "ramp-beach",
    name: "Ocean Drive Launch",
    x: 108,
    z: -48,
    width: 9,
    length: 16,
    height: 3.4,
    yaw: 0, // launches North
    color: "#ff3ea5",
  },
  {
    id: "ramp-avenue",
    name: "HEJI Way Leap",
    x: -40,
    z: 0,
    width: 7,
    length: 14,
    height: 2.8,
    yaw: -Math.PI * 0.5, // launches East (+X)
    color: "#00f0ff",
  },
  {
    id: "ramp-bayfront",
    name: "Sunset Causeway Jump",
    x: 36,
    z: 90,
    width: 7,
    length: 14,
    height: 3.0,
    yaw: Math.PI * 0.5, // launches West (-X)
    color: "#ffe44d",
  },
];

export const COLLECTIBLES: CollectibleSpec[] = [
  { id: "chip-1", label: "MCP Protocol Core", x: 96, z: -20 },
  { id: "chip-2", label: "Offline Vector Tile", x: 56, z: -98 },
  { id: "chip-3", label: "On-Device Whisper", x: 0, z: -56 },
  { id: "chip-4", label: "SwiftUI Glass Shader", x: -40, z: -98 },
  { id: "chip-5", label: "Cloudflare Edge Key", x: -94, z: -12 },
  { id: "chip-6", label: "Even G2 Waveguide", x: -94, z: 62 },
  { id: "chip-7", label: "Worktree Autopilot", x: 0, z: 54 },
  { id: "chip-8", label: "Miami Sunset Synth", x: 116, z: 64 },
];

export interface RoadWaypoint {
  x: number;
  z: number;
}

/** Outer boulevard clockwise & counter-clockwise loops for AI traffic */
export const TRAFFIC_LOOPS: RoadWaypoint[][] = [
  // Outer loop (right-hand lane)
  [
    { x: 81.5, z: 86 },
    { x: 81.5, z: -86 },
    { x: -74.5, z: -86 },
    { x: -74.5, z: 86 },
  ],
  // Outer loop reverse (opposite lane)
  [
    { x: 74.5, z: -86 },
    { x: 74.5, z: 86 },
    { x: -81.5, z: 86 },
    { x: -81.5, z: -86 },
  ],
  // Inner figure loop NE/NW
  [
    { x: 3.5, z: -3.5 },
    { x: 74.5, z: -3.5 },
    { x: 74.5, z: -86.5 },
    { x: 3.5, z: -86.5 },
  ],
  // Inner figure loop SW/SE
  [
    { x: -3.5, z: 3.5 },
    { x: -74.5, z: 3.5 },
    { x: -74.5, z: 86.5 },
    { x: -3.5, z: 86.5 },
  ],
];

export function getBuildingAABBs(): AABB[] {
  return BUILDINGS.map((b) => ({
    minX: b.x - b.width / 2,
    maxX: b.x + b.width / 2,
    minZ: b.z - b.depth / 2,
    maxZ: b.z + b.depth / 2,
    height: b.height,
  }));
}

export function getDistrictAt(x: number, z: number): string {
  if (x >= 88) return "Ocean Drive Beachfront";
  if (x >= 0 && z <= 0) return "Neon Strip";
  if (x < 0 && z <= 0) return "Skyline Boulevard";
  if (x >= 0 && z > 0) return "Art Deco District";
  return "Bayfront Plaza";
}
