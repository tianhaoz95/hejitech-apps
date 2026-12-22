import { TRAFFIC_LOOPS, type RoadWaypoint } from "../data/worldConfig";

export interface TrafficAgent {
  id: string;
  loopIndex: number;
  waypointIndex: number;
  x: number;
  z: number;
  yaw: number;
  speed: number;
  baseSpeed: number;
  color: number;
  isPolice: boolean;
  bumpCooldown: number;
}

export interface PedestrianAgent {
  id: string;
  x: number;
  z: number;
  yaw: number;
  minZ: number;
  maxZ: number;
  dir: 1 | -1;
  speed: number;
  shirtColor: number;
}

export interface CityAIState {
  traffic: TrafficAgent[];
  pedestrians: PedestrianAgent[];
  wantedLevel: number;
  wantedHeat: number;
}

const TRAFFIC_COLORS = [
  0x00e5ff,
  0xffb703,
  0xff5c8a,
  0x80ffdb,
  0xb5838d,
  0xff9f1c,
  0xc77dff,
  0x4cc9f0,
  0xfefae0,
];

const SHIRT_COLORS = [0xff4d94, 0x00e0ff, 0xffe066, 0x72efdd, 0xff9e64, 0xc77dff];

export function createInitialCityAI(): CityAIState {
  const traffic: TrafficAgent[] = [];

  for (let i = 0; i < 9; i++) {
    const loopIndex = i % TRAFFIC_LOOPS.length;
    const loop = TRAFFIC_LOOPS[loopIndex];
    const wpIdx = i % loop.length;
    const nextWp = loop[(wpIdx + 1) % loop.length];
    const currWp = loop[wpIdx];
    const t = ((i * 0.37) % 0.7) + 0.15;
    const x = currWp.x + (nextWp.x - currWp.x) * t;
    const z = currWp.z + (nextWp.z - currWp.z) * t;
    const yaw = Math.atan2(-(nextWp.x - currWp.x), -(nextWp.z - currWp.z));

    traffic.push({
      id: `traffic-${i}`,
      loopIndex,
      waypointIndex: (wpIdx + 1) % loop.length,
      x,
      z,
      yaw,
      speed: 14,
      baseSpeed: 13 + (i % 4) * 2.2,
      color: TRAFFIC_COLORS[i % TRAFFIC_COLORS.length],
      isPolice: false,
      bumpCooldown: 0,
    });
  }

  // Add 1 Vice Patrol cruiser on the outer boulevard
  traffic.push({
    id: "vice-patrol",
    loopIndex: 1,
    waypointIndex: 1,
    x: 74.5,
    z: -42,
    yaw: Math.PI,
    speed: 16,
    baseSpeed: 18,
    color: 0x161925,
    isPolice: true,
    bumpCooldown: 0,
  });

  // 10 strolling pedestrians on Ocean Drive boardwalk & sidewalks
  const pedestrians: PedestrianAgent[] = [];
  const pedTracks: [number, number, number][] = [
    [90.5, -75, -10],
    [92.0, -40, 40],
    [90.2, 22, 82],
    [92.5, -80, 15],
    [68.5, -70, -15],
    [68.5, 18, 72],
    [-68.5, -68, -16],
    [-68.5, 16, 70],
    [9.5, -72, -16],
    [-9.5, 18, 72],
  ];
  for (let i = 0; i < pedTracks.length; i++) {
    const [x, minZ, maxZ] = pedTracks[i];
    const startZ = minZ + ((i * 23) % Math.max(1, maxZ - minZ));
    const dir: 1 | -1 = i % 2 === 0 ? 1 : -1;
    pedestrians.push({
      id: `ped-${i}`,
      x,
      z: startZ,
      yaw: dir === 1 ? Math.PI : 0,
      minZ,
      maxZ,
      dir,
      speed: 2.2 + (i % 3) * 0.45,
      shirtColor: SHIRT_COLORS[i % SHIRT_COLORS.length],
    });
  }

  return {
    traffic,
    pedestrians,
    wantedLevel: 0,
    wantedHeat: 0,
  };
}

export function addWantedHeat(ai: CityAIState, amount: number): void {
  ai.wantedHeat = Math.min(100, ai.wantedHeat + amount);
  ai.wantedLevel = Math.min(5, Math.ceil(ai.wantedHeat / 20));
}

export function clearWanted(ai: CityAIState): void {
  ai.wantedHeat = 0;
  ai.wantedLevel = 0;
}

export function stepCityAI(
  ai: CityAIState,
  playerX: number,
  playerZ: number,
  playerDriving: boolean,
  dt: number
): { bumpedTraffic: boolean } {
  const clampedDt = Math.min(Math.max(dt, 0.001), 0.05);
  let bumpedTraffic = false;

  // Gradual wanted heat cooldown
  if (ai.wantedHeat > 0) {
    ai.wantedHeat = Math.max(0, ai.wantedHeat - 2.8 * clampedDt);
    ai.wantedLevel = ai.wantedHeat <= 1 ? 0 : Math.min(5, Math.ceil(ai.wantedHeat / 20));
  }

  for (const car of ai.traffic) {
    if (car.bumpCooldown > 0) car.bumpCooldown -= clampedDt;

    let targetX: number;
    let targetZ: number;
    let desiredSpeed = car.baseSpeed;

    if (car.isPolice && ai.wantedLevel >= 1) {
      // Patrol chases the player!
      targetX = playerX;
      targetZ = playerZ;
      desiredSpeed = 24 + ai.wantedLevel * 3.2;
    } else {
      const loop: RoadWaypoint[] = TRAFFIC_LOOPS[car.loopIndex];
      const wp = loop[car.waypointIndex];
      targetX = wp.x;
      targetZ = wp.z;
      if (Math.hypot(targetX - car.x, targetZ - car.z) < 4.5) {
        car.waypointIndex = (car.waypointIndex + 1) % loop.length;
      }
    }

    const dx = targetX - car.x;
    const dz = targetZ - car.z;
    const targetYaw = Math.atan2(-dx, -dz);

    // Shortest-angle turn
    let diff = targetYaw - car.yaw;
    while (diff > Math.PI) diff -= Math.PI * 2;
    while (diff < -Math.PI) diff += Math.PI * 2;
    car.yaw += diff * Math.min(1, 5.5 * clampedDt);

    // Slow down gently if approaching player from behind (unless chasing police)
    const distToPlayer = Math.hypot(playerX - car.x, playerZ - car.z);
    if (!car.isPolice && distToPlayer < 10) {
      desiredSpeed = 3;
    }

    car.speed += (desiredSpeed - car.speed) * Math.min(1, 4 * clampedDt);
    car.x += -Math.sin(car.yaw) * car.speed * clampedDt;
    car.z += -Math.cos(car.yaw) * car.speed * clampedDt;

    // Detect player vehicle bump
    if (playerDriving && distToPlayer < 3.4 && car.bumpCooldown <= 0) {
      car.bumpCooldown = 1.6;
      bumpedTraffic = true;
      addWantedHeat(ai, 22);
    }
  }

  for (const ped of ai.pedestrians) {
    ped.z += ped.dir * ped.speed * clampedDt;
    if (ped.z >= ped.maxZ) {
      ped.z = ped.maxZ;
      ped.dir = -1;
      ped.yaw = 0;
    } else if (ped.z <= ped.minZ) {
      ped.z = ped.minZ;
      ped.dir = 1;
      ped.yaw = Math.PI;
    }
  }

  return { bumpedTraffic };
}
