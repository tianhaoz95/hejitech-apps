import * as THREE from "three";

export interface PlayerCarHandles {
  root: THREE.Group;
  updateVisuals: (
    x: number,
    y: number,
    z: number,
    yaw: number,
    pitch: number,
    steerAngle: number,
    speed: number,
    braking: boolean,
    boosting: boolean,
    dt: number
  ) => void;
}

/** Creates a soft radial glow texture for ground underglow & headlight pools */
function createGlowTexture(colorHex: string): THREE.CanvasTexture {
  const c = document.createElement("canvas");
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext("2d")!;
  const g = ctx.createRadialGradient(128, 128, 12, 128, 128, 124);
  g.addColorStop(0, colorHex);
  g.addColorStop(0.55, colorHex + "66");
  g.addColorStop(1, "rgba(0,0,0,0)");
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, 256, 256);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** Sculpted aerodynamic side-profile for a GTA6 Vice supercar */
function createSupercarBodyGeo(): THREE.ExtrudeGeometry {
  const s = new THREE.Shape();
  // Profile in (z, y): front nose at -2.5, rear at +2.4
  s.moveTo(-2.5, 0.34);
  s.quadraticCurveTo(-2.45, 0.66, -1.75, 0.78); // low sculpted front splitter & hood
  s.lineTo(-0.85, 0.92); // base of windshield
  s.quadraticCurveTo(-0.15, 1.38, 0.55, 1.34); // sweeping fastback roof
  s.quadraticCurveTo(1.45, 1.24, 2.28, 0.98); // louvred rear deck
  s.lineTo(2.42, 0.86);
  s.lineTo(2.38, 0.36); // rear diffuser tail
  s.lineTo(-2.5, 0.34);

  const geo = new THREE.ExtrudeGeometry(s, {
    depth: 1.92,
    bevelEnabled: true,
    bevelThickness: 0.16,
    bevelSize: 0.12,
    bevelSegments: 4,
    curveSegments: 16,
  });
  // Center along X (extrude was along +Z, so rotate so profile X becomes -Z..+Z)
  geo.translate(0, 0, -0.96);
  geo.rotateY(-Math.PI / 2);
  geo.computeVertexNormals();
  return geo;
}

/** Sculpted coupe/sedan profile for AI traffic */
function createTrafficBodyGeo(): THREE.ExtrudeGeometry {
  const s = new THREE.Shape();
  s.moveTo(-2.15, 0.34);
  s.quadraticCurveTo(-2.1, 0.72, -1.5, 0.82);
  s.lineTo(-0.85, 0.92);
  s.lineTo(-0.35, 1.44);
  s.lineTo(0.85, 1.44);
  s.lineTo(1.48, 0.96);
  s.lineTo(2.12, 0.92);
  s.lineTo(2.16, 0.36);
  s.closePath();

  const geo = new THREE.ExtrudeGeometry(s, {
    depth: 1.78,
    bevelEnabled: true,
    bevelThickness: 0.12,
    bevelSize: 0.1,
    bevelSegments: 3,
    curveSegments: 10,
  });
  geo.translate(0, 0, -0.89);
  geo.rotateY(-Math.PI / 2);
  geo.computeVertexNormals();
  return geo;
}

const SHARED_TRAFFIC_GEO = createTrafficBodyGeo();

export function createPlayerSportsCar(): PlayerCarHandles {
  const root = new THREE.Group();
  const bodyGroup = new THREE.Group();
  root.add(bodyGroup);

  // Glossy Miami metallic magenta-coral clearcoat paint
  const paintMat = new THREE.MeshPhysicalMaterial({
    color: 0xff247a,
    metalness: 0.68,
    roughness: 0.16,
    clearcoat: 1.0,
    clearcoatRoughness: 0.06,
    envMapIntensity: 1.85,
  });

  const carbonMat = new THREE.MeshStandardMaterial({
    color: 0x12131d,
    metalness: 0.45,
    roughness: 0.35,
  });

  const glassMat = new THREE.MeshPhysicalMaterial({
    color: 0x0b1224,
    metalness: 0.25,
    roughness: 0.04,
    clearcoat: 1.0,
    clearcoatRoughness: 0.03,
    envMapIntensity: 2.2,
  });

  // Main sculpted supercar body
  const mainBody = new THREE.Mesh(createSupercarBodyGeo(), paintMat);
  mainBody.castShadow = true;
  mainBody.receiveShadow = true;
  bodyGroup.add(mainBody);

  // Tinted wrap-around cockpit canopy
  const canopyGeo = new THREE.SphereGeometry(1.0, 24, 14);
  canopyGeo.scale(0.86, 0.42, 1.42);
  const canopy = new THREE.Mesh(canopyGeo, glassMat);
  canopy.position.set(0, 1.08, 0.08);
  bodyGroup.add(canopy);

  // Sculpted carbon side skirts & front splitter
  const splitter = new THREE.Mesh(new THREE.BoxGeometry(2.14, 0.1, 0.55), carbonMat);
  splitter.position.set(0, 0.28, -2.35);
  bodyGroup.add(splitter);

  const diffuser = new THREE.Mesh(new THREE.BoxGeometry(2.08, 0.26, 0.42), carbonMat);
  diffuser.position.set(0, 0.36, 2.34);
  bodyGroup.add(diffuser);

  // Side intakes & wing mirrors
  for (const side of [-1, 1]) {
    const intake = new THREE.Mesh(new THREE.BoxGeometry(0.14, 0.32, 1.1), carbonMat);
    intake.position.set(side * 1.07, 0.68, 0.45);
    bodyGroup.add(intake);

    const mirror = new THREE.Mesh(new THREE.BoxGeometry(0.24, 0.11, 0.18), paintMat);
    mirror.position.set(side * 1.12, 0.98, -0.58);
    bodyGroup.add(mirror);
  }

  // Aerodynamic rear wing spoiler
  const wing = new THREE.Mesh(new THREE.BoxGeometry(2.24, 0.07, 0.36), carbonMat);
  wing.position.set(0, 1.24, 2.18);
  wing.rotation.x = 0.08;
  wing.castShadow = true;
  bodyGroup.add(wing);
  for (const sx of [-0.72, 0.72]) {
    const pylon = new THREE.Mesh(new THREE.BoxGeometry(0.08, 0.3, 0.26), carbonMat);
    pylon.position.set(sx, 1.08, 2.18);
    bodyGroup.add(pylon);
  }

  // Quad chrome exhaust tips
  const chromeMat = new THREE.MeshStandardMaterial({ color: 0xe6ecff, metalness: 0.95, roughness: 0.12 });
  const tipGeo = new THREE.CylinderGeometry(0.075, 0.075, 0.22, 12);
  tipGeo.rotateX(Math.PI / 2);
  for (const ex of [-0.66, -0.46, 0.46, 0.66]) {
    const tip = new THREE.Mesh(tipGeo, chromeMat);
    tip.position.set(ex, 0.38, 2.52);
    bodyGroup.add(tip);
  }

  // Sleek LED headlights + volumetric light cones on the road
  const headMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    emissive: 0xeaf6ff,
    emissiveIntensity: 3.4,
  });
  for (const hx of [-0.72, 0.72]) {
    const hl = new THREE.Mesh(new THREE.BoxGeometry(0.46, 0.11, 0.18), headMat);
    hl.position.set(hx, 0.62, -2.42);
    hl.rotation.y = hx < 0 ? 0.18 : -0.18;
    bodyGroup.add(hl);
  }

  const headPoolMat = new THREE.MeshBasicMaterial({
    map: createGlowTexture("#fff5d8"),
    transparent: true,
    opacity: 0.34,
    blending: THREE.AdditiveBlending,
    depthWrite: false,
  });
  const headPool = new THREE.Mesh(new THREE.PlaneGeometry(5.6, 13.5), headPoolMat);
  headPool.rotation.x = -Math.PI / 2;
  headPool.position.set(0, 0.1, -8.8);
  root.add(headPool);

  // Full-width LED taillight blade (brightens on braking)
  const tailMat = new THREE.MeshStandardMaterial({
    color: 0xff1e42,
    emissive: 0xff1e42,
    emissiveIntensity: 2.2,
  });
  const tailBar = new THREE.Mesh(new THREE.BoxGeometry(1.94, 0.12, 0.09), tailMat);
  tailBar.position.set(0, 0.76, 2.46);
  bodyGroup.add(tailBar);

  // Soft feathered cyan neon underglow
  const underglowMat = new THREE.MeshBasicMaterial({
    map: createGlowTexture("#00f0ff"),
    transparent: true,
    opacity: 0.68,
    blending: THREE.AdditiveBlending,
    depthWrite: false,
  });
  const underglow = new THREE.Mesh(new THREE.PlaneGeometry(4.2, 6.6), underglowMat);
  underglow.rotation.x = -Math.PI / 2;
  underglow.position.set(0, 0.09, 0);
  root.add(underglow);

  // Twin nitro exhaust flames
  const flameMat = new THREE.MeshBasicMaterial({
    color: 0x00f7ff,
    transparent: true,
    opacity: 0.92,
    blending: THREE.AdditiveBlending,
    depthWrite: false,
  });
  const flames: THREE.Mesh[] = [];
  for (const ex of [-0.56, 0.56]) {
    const flame = new THREE.Mesh(new THREE.ConeGeometry(0.16, 1.5, 10), flameMat);
    flame.rotation.x = Math.PI / 2;
    flame.position.set(ex, 0.38, 3.25);
    flame.visible = false;
    bodyGroup.add(flame);
    flames.push(flame);
  }

  // Detailed alloy wheels + red brake calipers
  const tireGeo = new THREE.CylinderGeometry(0.41, 0.41, 0.34, 24);
  tireGeo.rotateZ(Math.PI / 2);
  const tireMat = new THREE.MeshStandardMaterial({ color: 0x101116, roughness: 0.75 });

  const rimGeo = new THREE.CylinderGeometry(0.28, 0.28, 0.355, 16);
  rimGeo.rotateZ(Math.PI / 2);
  const rimMat = new THREE.MeshStandardMaterial({
    color: 0xdce4f5,
    metalness: 0.92,
    roughness: 0.16,
  });

  const caliperMat = new THREE.MeshStandardMaterial({
    color: 0xff2244,
    metalness: 0.5,
    roughness: 0.3,
  });

  const frontPivots: THREE.Group[] = [];
  const spinWheels: THREE.Group[] = [];
  const wheelCoords: [number, number, boolean][] = [
    [-1.08, -1.46, true],
    [1.08, -1.46, true],
    [-1.08, 1.44, false],
    [1.08, 1.44, false],
  ];

  for (const [wx, wz, isFront] of wheelCoords) {
    const pivot = new THREE.Group();
    pivot.position.set(wx, 0.41, wz);

    // Brake caliper stays stationary inside wheel hub
    const caliper = new THREE.Mesh(new THREE.BoxGeometry(0.18, 0.22, 0.16), caliperMat);
    caliper.position.set(wx < 0 ? 0.06 : -0.06, 0.04, 0.14);
    pivot.add(caliper);

    const spin = new THREE.Group();
    const tire = new THREE.Mesh(tireGeo, tireMat);
    const rim = new THREE.Mesh(rimGeo, rimMat);
    // 5-spoke accent bars
    for (let s = 0; s < 5; s++) {
      const spoke = new THREE.Mesh(new THREE.BoxGeometry(0.365, 0.48, 0.05), carbonMat);
      spoke.rotation.x = (s * Math.PI) / 5;
      spin.add(spoke);
    }
    spin.add(tire, rim);
    pivot.add(spin);
    root.add(pivot);
    if (isFront) frontPivots.push(pivot);
    spinWheels.push(spin);
  }

  let wheelSpinAngle = 0;

  return {
    root,
    updateVisuals(x, y, z, yaw, pitch, steerAngle, speed, braking, boosting, dt) {
      root.position.set(x, y, z);
      root.rotation.y = yaw;
      bodyGroup.rotation.x = pitch;
      bodyGroup.rotation.z = -steerAngle * Math.min(Math.abs(speed) / 28, 1) * 0.14;

      for (const p of frontPivots) {
        p.rotation.y = steerAngle * 0.55;
      }
      wheelSpinAngle -= speed * dt * 2.3;
      for (const w of spinWheels) {
        w.rotation.x = wheelSpinAngle;
      }

      tailMat.emissiveIntensity = braking ? 5.2 : 2.1;
      for (const f of flames) {
        f.visible = boosting;
        if (boosting) {
          f.scale.set(1, 0.8 + Math.random() * 0.6, 1);
        }
      }
    },
  };
}

export interface TrafficCarHandles {
  root: THREE.Group;
  isPolice: boolean;
  updateLights?: (elapsed: number, active: boolean) => void;
}

export function createTrafficCar(colorHex: number, isPolice = false): TrafficCarHandles {
  const root = new THREE.Group();

  const bodyMat = new THREE.MeshPhysicalMaterial({
    color: isPolice ? 0x151926 : colorHex,
    metalness: 0.55,
    roughness: 0.22,
    clearcoat: 0.9,
    clearcoatRoughness: 0.12,
    envMapIntensity: 1.5,
  });
  const body = new THREE.Mesh(SHARED_TRAFFIC_GEO, bodyMat);
  body.castShadow = true;
  body.receiveShadow = true;
  root.add(body);

  // Tinted glass wrap
  const glass = new THREE.Mesh(
    new THREE.BoxGeometry(1.72, 0.44, 1.95),
    new THREE.MeshPhysicalMaterial({
      color: isPolice ? 0xf2f6ff : 0x0f182c,
      metalness: 0.3,
      roughness: 0.08,
      clearcoat: 1.0,
    })
  );
  glass.position.set(0, 1.18, 0.16);
  root.add(glass);

  // Headlights & taillights
  const hl = new THREE.Mesh(
    new THREE.BoxGeometry(1.62, 0.14, 0.1),
    new THREE.MeshStandardMaterial({ color: 0xffffff, emissive: 0xfff3cc, emissiveIntensity: 2.5 })
  );
  hl.position.set(0, 0.68, -2.22);
  root.add(hl);

  const tl = new THREE.Mesh(
    new THREE.BoxGeometry(1.64, 0.14, 0.1),
    new THREE.MeshStandardMaterial({ color: 0xff2244, emissive: 0xff2244, emissiveIntensity: 2.0 })
  );
  tl.position.set(0, 0.7, 2.22);
  root.add(tl);

  // Smooth wheels
  const wheelGeo = new THREE.CylinderGeometry(0.37, 0.37, 0.28, 16);
  wheelGeo.rotateZ(Math.PI / 2);
  const wheelMat = new THREE.MeshStandardMaterial({ color: 0x111118, roughness: 0.8 });
  for (const [wx, wz] of [
    [-0.98, -1.28],
    [0.98, -1.28],
    [-0.98, 1.28],
    [0.98, 1.28],
  ]) {
    const w = new THREE.Mesh(wheelGeo, wheelMat);
    w.position.set(wx, 0.37, wz);
    root.add(w);
  }

  let updateLights: ((elapsed: number, active: boolean) => void) | undefined;
  if (isPolice) {
    const redMat = new THREE.MeshStandardMaterial({
      color: 0xff1e3c,
      emissive: 0xff1e3c,
      emissiveIntensity: 0.6,
    });
    const blueMat = new THREE.MeshStandardMaterial({
      color: 0x1e88ff,
      emissive: 0x1e88ff,
      emissiveIntensity: 0.6,
    });
    const barRed = new THREE.Mesh(new THREE.BoxGeometry(0.62, 0.18, 0.3), redMat);
    barRed.position.set(-0.34, 1.62, 0.15);
    const barBlue = new THREE.Mesh(new THREE.BoxGeometry(0.62, 0.18, 0.3), blueMat);
    barBlue.position.set(0.34, 1.62, 0.15);
    root.add(barRed, barBlue);

    updateLights = (elapsed: number, active: boolean) => {
      if (!active) {
        redMat.emissiveIntensity = 0.5;
        blueMat.emissiveIntensity = 0.5;
        return;
      }
      const phase = Math.sin(elapsed * 16) > 0;
      redMat.emissiveIntensity = phase ? 5.0 : 0.3;
      blueMat.emissiveIntensity = phase ? 0.3 : 5.0;
    };
  }

  return { root, isPolice, updateLights };
}
