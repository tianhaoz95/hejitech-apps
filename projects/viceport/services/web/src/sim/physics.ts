import {
  PLAYER_START,
  STUNT_RAMPS,
  WORLD_BOUNDS,
  type AABB,
  type StuntRampSpec,
} from "../data/worldConfig";

export interface InputState {
  forward: boolean;
  backward: boolean;
  left: boolean;
  right: boolean;
  brake: boolean;
  boost: boolean;
}

export interface VehicleState {
  x: number;
  y: number;
  z: number;
  vy: number;
  yaw: number;
  pitch: number;
  speed: number;
  steerAngle: number;
  nitro: number;
  airborne: boolean;
  airTime: number;
  lastRampName: string | null;
}

export interface OnFootState {
  x: number;
  y: number;
  z: number;
  yaw: number;
  speed: number;
}

export interface VehicleStepResult {
  stuntCompleted?: { rampName: string; airTime: number; bonus: number };
  collidedBuilding: boolean;
  boosting: boolean;
}

export function createInitialVehicleState(): VehicleState {
  return {
    x: PLAYER_START.x,
    y: 0,
    z: PLAYER_START.z,
    vy: 0,
    yaw: PLAYER_START.yaw,
    pitch: 0,
    speed: 0,
    steerAngle: 0,
    nitro: 100,
    airborne: false,
    airTime: 0,
    lastRampName: null,
  };
}

export function createInitialOnFootState(): OnFootState {
  return {
    x: PLAYER_START.x + 3.2,
    y: 0,
    z: PLAYER_START.z,
    yaw: PLAYER_START.yaw,
    speed: 0,
  };
}

export function sampleRampSurface(
  x: number,
  z: number,
  ramps: readonly StuntRampSpec[] = STUNT_RAMPS
): { groundY: number; slopeAngle: number; ramp: StuntRampSpec | null } {
  for (const r of ramps) {
    const dx = x - r.x;
    const dz = z - r.z;
    // Transform into ramp local space (inverse rotation by -r.yaw)
    const cos = Math.cos(-r.yaw);
    const sin = Math.sin(-r.yaw);
    const localX = dx * cos + dz * sin;
    const localZ = -dx * sin + dz * cos;

    if (Math.abs(localX) <= r.width / 2 + 0.8 && Math.abs(localZ) <= r.length / 2) {
      // Ramp rises from +length/2 (ground) to -length/2 (launch lip)
      const t = (r.length / 2 - localZ) / r.length;
      const clampedT = Math.max(0, Math.min(1, t));
      return {
        groundY: clampedT * r.height,
        slopeAngle: Math.atan2(r.height, r.length),
        ramp: r,
      };
    }
  }
  return { groundY: 0, slopeAngle: 0, ramp: null };
}

export function resolveCircleAABB(
  x: number,
  z: number,
  radius: number,
  boxes: readonly AABB[]
): { x: number; z: number; hit: boolean } {
  let outX = x;
  let outZ = z;
  let hit = false;

  for (const b of boxes) {
    const closestX = Math.max(b.minX, Math.min(outX, b.maxX));
    const closestZ = Math.max(b.minZ, Math.min(outZ, b.maxZ));
    const dx = outX - closestX;
    const dz = outZ - closestZ;
    const distSq = dx * dx + dz * dz;

    if (distSq < radius * radius) {
      hit = true;
      const dist = Math.sqrt(distSq);
      if (dist > 0.0001) {
        const push = radius - dist;
        outX += (dx / dist) * push;
        outZ += (dz / dist) * push;
      } else {
        // Center is inside box: push out along shortest axis
        const penLeft = Math.abs(outX - b.minX);
        const penRight = Math.abs(b.maxX - outX);
        const penTop = Math.abs(outZ - b.minZ);
        const penBottom = Math.abs(b.maxZ - outZ);
        const m = Math.min(penLeft, penRight, penTop, penBottom);
        if (m === penLeft) outX = b.minX - radius;
        else if (m === penRight) outX = b.maxX + radius;
        else if (m === penTop) outZ = b.minZ - radius;
        else outZ = b.maxZ + radius;
      }
    }
  }
  return { x: outX, z: outZ, hit };
}

export function stepVehicle(
  v: VehicleState,
  input: InputState,
  dt: number,
  buildings: readonly AABB[],
  ramps: readonly StuntRampSpec[] = STUNT_RAMPS
): VehicleStepResult {
  const clampedDt = Math.min(Math.max(dt, 0.001), 0.05);

  const boosting = input.boost && input.forward && v.nitro > 1;
  if (boosting) {
    v.nitro = Math.max(0, v.nitro - 28 * clampedDt);
  } else {
    v.nitro = Math.min(100, v.nitro + 12 * clampedDt);
  }

  const maxSpeed = boosting ? 62 : 42;
  const maxReverse = -16;
  const accel = boosting ? 48 : 29;
  const brakeForce = 44;

  if (input.forward) {
    v.speed = Math.min(maxSpeed, v.speed + accel * clampedDt);
  } else if (input.backward) {
    if (v.speed > 1.5) {
      v.speed = Math.max(0, v.speed - brakeForce * clampedDt);
    } else {
      v.speed = Math.max(maxReverse, v.speed - 22 * clampedDt);
    }
  } else {
    // Natural rolling friction
    const drag = v.airborne ? 2.5 : 13.5;
    if (Math.abs(v.speed) <= drag * clampedDt) {
      v.speed = 0;
    } else {
      v.speed -= Math.sign(v.speed) * drag * clampedDt;
    }
  }

  if (input.brake && !v.airborne) {
    const handbrakeDrag = 24 * clampedDt;
    if (Math.abs(v.speed) <= handbrakeDrag) v.speed = 0;
    else v.speed -= Math.sign(v.speed) * handbrakeDrag;
  }

  // Steering (arcade responsive; tighter during handbrake drift)
  const targetSteer = (input.left ? 1 : 0) - (input.right ? 1 : 0);
  v.steerAngle += (targetSteer - v.steerAngle) * Math.min(1, 12 * clampedDt);

  const speedFactor = Math.min(Math.abs(v.speed) / 9, 1);
  const turnRate = (input.brake ? 3.2 : 2.35) * (v.airborne ? 0.25 : 1);
  const dirSign = v.speed >= -0.01 ? 1 : -1;
  v.yaw += v.steerAngle * turnRate * speedFactor * dirSign * clampedDt;

  // Forward vector in Three.js convention: (-sin(yaw), 0, -cos(yaw))
  const fx = -Math.sin(v.yaw);
  const fz = -Math.cos(v.yaw);
  const nextX = v.x + fx * v.speed * clampedDt;
  const nextZ = v.z + fz * v.speed * clampedDt;

  // Collisions & world bounds
  const resolved = resolveCircleAABB(nextX, nextZ, 2.05, buildings);
  let collidedBuilding = resolved.hit;
  if (resolved.hit) {
    v.speed *= -0.25;
  }

  v.x = Math.max(WORLD_BOUNDS.drivableMinX, Math.min(WORLD_BOUNDS.drivableMaxX, resolved.x));
  v.z = Math.max(WORLD_BOUNDS.drivableMinZ, Math.min(WORLD_BOUNDS.drivableMaxZ, resolved.z));
  if (v.x !== resolved.x || v.z !== resolved.z) {
    v.speed *= 0.4;
  }

  // Vertical / Stunt Ramp physics
  const surface = sampleRampSurface(v.x, v.z, ramps);
  let stuntCompleted: VehicleStepResult["stuntCompleted"];

  if (surface.ramp && v.y <= surface.groundY + 0.55) {
    v.y = surface.groundY;
    v.airborne = false;
    v.lastRampName = surface.ramp.name;
    // Launch velocity proportional to forward speed and ramp angle
    const forwardAlign =
      Math.cos(v.yaw - surface.ramp.yaw) > 0.35 ? Math.max(0, v.speed) : 0;
    v.vy = forwardAlign * Math.sin(surface.slopeAngle) * 1.15;
    v.pitch += (surface.slopeAngle * 0.85 - v.pitch) * Math.min(1, 14 * clampedDt);
  } else {
    v.vy -= 26 * clampedDt;
    v.y += v.vy * clampedDt;
    if (v.y > 0.25) {
      v.airborne = true;
      v.airTime += clampedDt;
      const targetPitch = Math.max(-0.35, Math.min(0.4, v.vy * 0.032));
      v.pitch += (targetPitch - v.pitch) * Math.min(1, 6 * clampedDt);
    } else {
      if (v.airborne && v.airTime >= 0.45 && v.lastRampName) {
        const bonus = Math.round(500 + v.airTime * 450);
        stuntCompleted = {
          rampName: v.lastRampName,
          airTime: Number(v.airTime.toFixed(2)),
          bonus,
        };
      }
      v.y = 0;
      v.vy = 0;
      v.airborne = false;
      v.airTime = 0;
      v.lastRampName = null;
      v.pitch += (0 - v.pitch) * Math.min(1, 12 * clampedDt);
    }
  }

  return { stuntCompleted, collidedBuilding, boosting };
}

export function stepOnFoot(
  p: OnFootState,
  input: InputState,
  dt: number,
  buildings: readonly AABB[]
): void {
  const clampedDt = Math.min(Math.max(dt, 0.001), 0.05);

  const turnInput = (input.left ? 1 : 0) - (input.right ? 1 : 0);
  p.yaw += turnInput * 3.1 * clampedDt;

  const moveDir = (input.forward ? 1 : 0) - (input.backward ? 1 : 0);
  const maxSpeed = input.boost ? 14.5 : 8.8;
  const targetSpeed = moveDir * maxSpeed;
  p.speed += (targetSpeed - p.speed) * Math.min(1, 14 * clampedDt);

  const fx = -Math.sin(p.yaw);
  const fz = -Math.cos(p.yaw);
  const nextX = p.x + fx * p.speed * clampedDt;
  const nextZ = p.z + fz * p.speed * clampedDt;

  const resolved = resolveCircleAABB(nextX, nextZ, 0.75, buildings);
  p.x = Math.max(WORLD_BOUNDS.drivableMinX, Math.min(WORLD_BOUNDS.drivableMaxX, resolved.x));
  p.z = Math.max(WORLD_BOUNDS.drivableMinZ, Math.min(WORLD_BOUNDS.drivableMaxZ, resolved.z));
  p.y = 0;
}
