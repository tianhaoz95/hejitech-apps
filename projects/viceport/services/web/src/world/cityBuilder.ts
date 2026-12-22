import * as THREE from "three";
import {
  BUILDINGS,
  COLLECTIBLES,
  LANDMARKS,
  STUNT_RAMPS,
  type BuildingSpec,
  type Landmark,
} from "../data/worldConfig";
import type { PBRMaterialSet } from "./pbrTextures";

export interface CityHandles {
  update: (elapsed: number, collectedIds: Set<string>, visitedIds: Set<string>) => void;
}

export function buildCity(scene: THREE.Scene, pbr: PBRMaterialSet): CityHandles {
  const group = new THREE.Group();
  scene.add(group);

  // 1. Architectural buildings (glass towers, Art Deco hotels, coastal pavilion)
  for (const b of BUILDINGS) {
    buildStructure(group, b, pbr);
  }

  // 2. Real curved Miami palm trees with arching tropical fronds
  const palmPositions = generatePalmPositions();
  buildMiamiPalms(group, palmPositions);

  // 3. Miami Beach props (colorful umbrellas + lifeguard tower)
  buildBeachProps(group);

  // 4. Curved cantilevered boulevard streetlamps
  buildStreetlamps(group);

  // 5. Glowing Neon Stunt Ramps
  for (const ramp of STUNT_RAMPS) {
    buildStuntRamp(group, ramp.x, ramp.z, ramp.width, ramp.length, ramp.height, ramp.yaw, ramp.color);
  }

  // 6. Interactive Mission Rings
  const ringRefs: {
    id: string;
    ring: THREE.Mesh;
    pillar: THREE.Mesh;
    beacon: THREE.Mesh;
  }[] = [];

  for (const lm of LANDMARKS) {
    ringRefs.push(buildMissionMarker(group, lm));
  }

  // 7. Collectible Golden MCP Chips
  const chipRefs: { id: string; mesh: THREE.Group; baseY: number }[] = [];
  for (const c of COLLECTIBLES) {
    const chip = buildCollectibleChip(c.x, c.z);
    group.add(chip);
    chipRefs.push({ id: c.id, mesh: chip, baseY: 1.5 });
  }

  return {
    update(elapsed: number, collectedIds: Set<string>, visitedIds: Set<string>) {
      for (let i = 0; i < ringRefs.length; i++) {
        const ref = ringRefs[i];
        const pulse = 1 + Math.sin(elapsed * 3.2 + i) * 0.08;
        ref.ring.scale.set(pulse, pulse, 1);
        ref.beacon.rotation.y = elapsed * 2.2 + i;
        ref.beacon.position.y = 4.2 + Math.sin(elapsed * 2.8 + i) * 0.45;
        const visited = visitedIds.has(ref.id);
        const pillarMat = ref.pillar.material as THREE.MeshBasicMaterial;
        pillarMat.opacity = visited ? 0.1 : 0.22 + Math.sin(elapsed * 3.5 + i) * 0.05;
      }

      for (let i = 0; i < chipRefs.length; i++) {
        const ref = chipRefs[i];
        const taken = collectedIds.has(ref.id);
        ref.mesh.visible = !taken;
        if (!taken) {
          ref.mesh.rotation.y = elapsed * 2.4 + i;
          ref.mesh.position.y = ref.baseY + Math.sin(elapsed * 3.0 + i) * 0.35;
        }
      }
    },
  };
}

function buildStructure(parent: THREE.Group, b: BuildingSpec, pbr: PBRMaterialSet): void {
  const g = new THREE.Group();
  g.position.set(b.x, 0, b.z);

  const trimMat = new THREE.MeshStandardMaterial({
    color: new THREE.Color(b.trimColor),
    emissive: new THREE.Color(b.trimColor),
    emissiveIntensity: 2.2,
    roughness: 0.2,
  });

  if (b.style === "tower") {
    // Reflective glass curtain-wall skyscraper with podium + setback penthouse
    const glassMat = new THREE.MeshPhysicalMaterial({
      color: 0xdce6ff,
      map: pbr.glassTowerMap,
      emissive: new THREE.Color(0xffffff),
      emissiveMap: pbr.glassTowerEmissive,
      emissiveIntensity: 0.72,
      metalness: 0.65,
      roughness: 0.14,
      clearcoat: 0.85,
      clearcoatRoughness: 0.1,
      envMapIntensity: 1.7,
    });

    const podiumH = Math.min(6.5, b.height * 0.2);
    const podiumMat = new THREE.MeshStandardMaterial({
      color: 0x1a1d2e,
      metalness: 0.4,
      roughness: 0.45,
    });
    const podium = new THREE.Mesh(
      new THREE.BoxGeometry(b.width, podiumH, b.depth),
      podiumMat
    );
    podium.position.y = podiumH / 2;
    podium.castShadow = true;
    podium.receiveShadow = true;
    g.add(podium);

    // Glowing lobby awning band
    const lobbyBand = new THREE.Mesh(
      new THREE.BoxGeometry(b.width + 0.6, 0.35, b.depth + 0.6),
      trimMat
    );
    lobbyBand.position.y = podiumH;
    g.add(lobbyBand);

    // Main reflective glass shaft
    const shaftH = b.height - podiumH;
    const shaft = new THREE.Mesh(
      new THREE.BoxGeometry(b.width * 0.92, shaftH, b.depth * 0.92),
      glassMat
    );
    shaft.position.y = podiumH + shaftH / 2;
    shaft.castShadow = true;
    shaft.receiveShadow = true;
    g.add(shaft);

    // Vertical architectural corner fins
    const finMat = new THREE.MeshStandardMaterial({ color: 0x262c45, metalness: 0.7, roughness: 0.3 });
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        const fin = new THREE.Mesh(new THREE.BoxGeometry(0.75, shaftH, 0.75), finMat);
        fin.position.set(sx * b.width * 0.46, podiumH + shaftH / 2, sz * b.depth * 0.46);
        g.add(fin);
      }
    }

    // Stepped upper crown + neon halo + twin spires
    const crownH = 4.2;
    const crown = new THREE.Mesh(
      new THREE.BoxGeometry(b.width * 0.68, crownH, b.depth * 0.68),
      podiumMat
    );
    crown.position.y = b.height + crownH / 2;
    crown.castShadow = true;
    g.add(crown);

    const roofNeon = new THREE.Mesh(
      new THREE.BoxGeometry(b.width * 0.94, 0.42, b.depth * 0.94),
      trimMat
    );
    roofNeon.position.y = b.height + 0.1;
    g.add(roofNeon);

    const spire = new THREE.Mesh(new THREE.CylinderGeometry(0.1, 0.28, 10, 10), trimMat);
    spire.position.y = b.height + crownH + 5;
    g.add(spire);
  } else if (b.style === "artdeco" || b.style === "hotel") {
    // Classic Miami Ocean Drive Art Deco hotel: rounded corner columns + eyebrow ledges + stepped parapet
    const stuccoMat = new THREE.MeshStandardMaterial({
      color: new THREE.Color(b.bodyColor),
      map: pbr.artDecoMap,
      roughness: 0.65,
      metalness: 0.08,
    });
    const whiteTrimMat = new THREE.MeshStandardMaterial({
      color: 0xf7f2ec,
      roughness: 0.45,
      metalness: 0.05,
    });

    const core = new THREE.Mesh(
      new THREE.BoxGeometry(b.width - 1.4, b.height, b.depth - 1.4),
      stuccoMat
    );
    core.position.y = b.height / 2;
    core.castShadow = true;
    core.receiveShadow = true;
    g.add(core);

    // Rounded Art Deco corner pilasters (eliminates sharp Minecraft box corners!)
    const colGeo = new THREE.CylinderGeometry(1.1, 1.1, b.height, 14);
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        const col = new THREE.Mesh(colGeo, whiteTrimMat);
        col.position.set(sx * (b.width / 2 - 0.9), b.height / 2, sz * (b.depth / 2 - 0.9));
        col.castShadow = true;
        g.add(col);
      }
    }

    // Horizontal Miami "eyebrow" sunshade ledges every ~5.5 units
    for (let y = 5.0; y < b.height - 1.5; y += 5.5) {
      const ledge = new THREE.Mesh(
        new THREE.BoxGeometry(b.width + 0.8, 0.42, b.depth + 0.8),
        whiteTrimMat
      );
      ledge.position.y = y;
      g.add(ledge);
    }

    // Stepped Art Deco rooftop parapet + neon crown
    const parapet = new THREE.Mesh(
      new THREE.BoxGeometry(b.width * 0.56, 2.6, b.depth * 0.56),
      whiteTrimMat
    );
    parapet.position.y = b.height + 1.3;
    g.add(parapet);

    const roofNeon = new THREE.Mesh(
      new THREE.BoxGeometry(b.width + 0.5, 0.36, b.depth + 0.5),
      trimMat
    );
    roofNeon.position.y = b.height + 0.18;
    g.add(roofNeon);

    const parapetNeon = new THREE.Mesh(
      new THREE.BoxGeometry(b.width * 0.58, 0.28, b.depth * 0.58),
      trimMat
    );
    parapetNeon.position.y = b.height + 2.65;
    g.add(parapetNeon);
  } else {
    // Beachfront About Pavilion: open coastal lounge with columns & overhanging roof
    const deck = new THREE.Mesh(
      new THREE.BoxGeometry(b.width + 2, 0.5, b.depth + 2),
      new THREE.MeshStandardMaterial({ color: 0x9c6a49, roughness: 0.8 })
    );
    deck.position.y = 0.25;
    deck.receiveShadow = true;
    g.add(deck);

    const wall = new THREE.Mesh(
      new THREE.BoxGeometry(b.width * 0.72, b.height - 1, b.depth * 0.78),
      new THREE.MeshPhysicalMaterial({
        color: 0xfff3ea,
        roughness: 0.35,
        clearcoat: 0.3,
      })
    );
    wall.position.y = (b.height - 1) / 2 + 0.5;
    wall.castShadow = true;
    g.add(wall);

    const colMat = new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.4 });
    const colGeo = new THREE.CylinderGeometry(0.32, 0.36, b.height - 0.5, 12);
    for (const sx of [-1, 1]) {
      for (const sz of [-0.42, 0, 0.42]) {
        const c = new THREE.Mesh(colGeo, colMat);
        c.position.set(sx * (b.width / 2 - 0.4), b.height / 2, sz * b.depth);
        c.castShadow = true;
        g.add(c);
      }
    }

    const canopy = new THREE.Mesh(
      new THREE.BoxGeometry(b.width + 3.2, 0.65, b.depth + 3.2),
      new THREE.MeshStandardMaterial({ color: 0xfff8f2, roughness: 0.35 })
    );
    canopy.position.y = b.height + 0.1;
    canopy.castShadow = true;
    g.add(canopy);

    const canopyNeon = new THREE.Mesh(
      new THREE.BoxGeometry(b.width + 3.4, 0.24, b.depth + 3.4),
      trimMat
    );
    canopyNeon.position.y = b.height - 0.25;
    g.add(canopyNeon);
  }

  // High-res Neon 3D Billboard on landmark buildings
  if (b.billboardTitle && b.billboardFace) {
    const bb = createBillboard(
      b.billboardTitle,
      b.billboardSubtitle ?? "",
      b.billboardColor ?? b.trimColor
    );
    const yPos = Math.min(b.height * 0.72, 15.5);
    const offset = 0.75;
    if (b.billboardFace === "N") {
      bb.position.set(0, yPos, -b.depth / 2 - offset);
      bb.rotation.y = Math.PI;
    } else if (b.billboardFace === "S") {
      bb.position.set(0, yPos, b.depth / 2 + offset);
    } else if (b.billboardFace === "E") {
      bb.position.set(b.width / 2 + offset, yPos, 0);
      bb.rotation.y = Math.PI / 2;
    } else {
      bb.position.set(-b.width / 2 - offset, yPos, 0);
      bb.rotation.y = -Math.PI / 2;
    }
    g.add(bb);
  }

  parent.add(g);
}

function createBillboard(title: string, subtitle: string, accentHex: string): THREE.Group {
  const group = new THREE.Group();

  const canvas = document.createElement("canvas");
  canvas.width = 1024;
  canvas.height = 384;
  const ctx = canvas.getContext("2d");
  if (ctx) {
    ctx.fillStyle = "#120924";
    ctx.fillRect(0, 0, 1024, 384);

    ctx.strokeStyle = accentHex;
    ctx.lineWidth = 18;
    ctx.strokeRect(14, 14, 996, 356);

    ctx.textAlign = "center";
    ctx.shadowColor = accentHex;
    ctx.shadowBlur = 24;
    ctx.fillStyle = "#ffffff";
    ctx.font = "900 112px 'Trebuchet MS', system-ui, sans-serif";
    ctx.fillText(title, 512, 184);

    ctx.shadowBlur = 12;
    ctx.fillStyle = accentHex;
    ctx.font = "700 48px 'Trebuchet MS', system-ui, sans-serif";
    ctx.fillText(subtitle, 512, 292);
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 8;
  const face = new THREE.Mesh(
    new THREE.PlaneGeometry(13.5, 5.0),
    new THREE.MeshBasicMaterial({ map: tex })
  );
  group.add(face);

  return group;
}

function generatePalmPositions(): [number, number][] {
  const pts: [number, number][] = [];
  for (let z = -98; z <= 98; z += 14) {
    if (Math.abs(z - 10) < 14) continue;
    if (Math.abs(z + 48) < 14) continue;
    pts.push([97, z]);
    if (z % 28 === 0) pts.push([122, z + 5]);
  }
  for (let x = -76; x <= 76; x += 22) {
    if (Math.abs(x) < 12) continue;
    pts.push([x, -104]);
    pts.push([x, 104]);
  }
  for (let z = -80; z <= 80; z += 20) {
    if (Math.abs(z) < 12) continue;
    pts.push([-94, z]);
  }
  return pts;
}

/**
 * Builds curved organic Miami palm trunks + arched drooping palm fronds
 * (replaces primitive cones with recognizable tropical palms).
 */
function buildMiamiPalms(parent: THREE.Group, positions: [number, number][]): void {
  // Curved trunk geometry via TubeGeometry
  const trunkCurve = new THREE.CatmullRomCurve3([
    new THREE.Vector3(0, 0, 0),
    new THREE.Vector3(0.35, 3.0, 0.15),
    new THREE.Vector3(0.9, 6.2, 0.3),
    new THREE.Vector3(1.15, 9.0, 0.35),
  ]);
  const trunkGeo = new THREE.TubeGeometry(trunkCurve, 12, 0.28, 8, false);
  // Taper the trunk from base to crown
  const posAttr = trunkGeo.attributes.position;
  for (let i = 0; i < posAttr.count; i++) {
    const y = posAttr.getY(i);
    const t = Math.max(0, Math.min(1, y / 9.0));
    const center = trunkCurve.getPoint(t);
    const scale = 1.35 - t * 0.65;
    posAttr.setX(i, center.x + (posAttr.getX(i) - center.x) * scale);
    posAttr.setZ(i, center.z + (posAttr.getZ(i) - center.z) * scale);
  }
  trunkGeo.computeVertexNormals();

  // Single arched drooping palm frond geometry (pointing along +Z, arching up then down)
  const frondGeo = new THREE.PlaneGeometry(1.15, 4.4, 2, 8);
  const fPos = frondGeo.attributes.position;
  for (let i = 0; i < fPos.count; i++) {
    const u = fPos.getX(i); // width (-0.57..+0.57)
    const v = Math.max(0, Math.min(1, (fPos.getY(i) + 2.2) / 4.4)); // 0 at stem, 1 at tip
    const taper = Math.sin(Math.pow(v, 0.65) * Math.PI);
    const z = v * 4.4;
    const archY = Math.sin(v * Math.PI * 0.85) * 1.1 - v * v * 1.45;
    const foldY = -Math.abs(u) * 0.22; // slight V-fold along midrib
    fPos.setXYZ(i, u * taper, archY + foldY, z);
  }
  frondGeo.computeVertexNormals();

  const trunkMat = new THREE.MeshStandardMaterial({ color: 0x76533e, roughness: 0.92 });
  const frondMat = new THREE.MeshStandardMaterial({
    color: 0x268f5c,
    roughness: 0.62,
    side: THREE.DoubleSide,
  });
  const coconutMat = new THREE.MeshStandardMaterial({ color: 0x4b2e19, roughness: 0.85 });
  const coconutGeo = new THREE.SphereGeometry(0.24, 8, 8);

  const count = positions.length;
  const frondsPerPalm = 8;
  const trunkInst = new THREE.InstancedMesh(trunkGeo, trunkMat, count);
  trunkInst.castShadow = true;

  const frondInst = new THREE.InstancedMesh(frondGeo, frondMat, count * frondsPerPalm);
  frondInst.castShadow = true;

  const coconutInst = new THREE.InstancedMesh(coconutGeo, coconutMat, count * 3);

  const dummy = new THREE.Object3D();
  const crown = new THREE.Vector3();
  const frondObj = new THREE.Object3D();

  let fIdx = 0;
  let cIdx = 0;
  for (let i = 0; i < count; i++) {
    const [x, z] = positions[i];
    const scale = 0.85 + ((i * 37) % 10) * 0.036;
    const rotY = (i * 2.13) % (Math.PI * 2);

    dummy.position.set(x, 0, z);
    dummy.rotation.set(0, rotY, 0);
    dummy.scale.setScalar(scale);
    dummy.updateMatrix();
    trunkInst.setMatrixAt(i, dummy.matrix);

    // Crown world position at top of curved trunk
    crown.set(1.15, 9.0, 0.35).multiplyScalar(scale).applyAxisAngle(new THREE.Vector3(0, 1, 0), rotY).add(new THREE.Vector3(x, 0, z));

    for (let f = 0; f < frondsPerPalm; f++) {
      const angle = rotY + (f / frondsPerPalm) * Math.PI * 2 + (i % 3) * 0.15;
      const pitch = -0.18 + (f % 2) * 0.24;
      frondObj.position.copy(crown);
      frondObj.rotation.set(pitch, angle, 0, "YXZ");
      frondObj.scale.setScalar(scale * (0.9 + (f % 3) * 0.08));
      frondObj.updateMatrix();
      frondInst.setMatrixAt(fIdx++, frondObj.matrix);
    }

    for (let c = 0; c < 3; c++) {
      const ca = (c / 3) * Math.PI * 2;
      frondObj.position.set(crown.x + Math.cos(ca) * 0.32, crown.y - 0.35, crown.z + Math.sin(ca) * 0.32);
      frondObj.rotation.set(0, 0, 0);
      frondObj.scale.setScalar(scale);
      frondObj.updateMatrix();
      coconutInst.setMatrixAt(cIdx++, frondObj.matrix);
    }
  }

  trunkInst.instanceMatrix.needsUpdate = true;
  frondInst.instanceMatrix.needsUpdate = true;
  coconutInst.instanceMatrix.needsUpdate = true;
  parent.add(trunkInst, frondInst, coconutInst);
}

function buildBeachProps(parent: THREE.Group): void {
  // Colorful Miami Beach umbrellas along the sand
  const colors = [0xff4d94, 0x00d9ff, 0xffd166, 0x72efdd, 0xff7b54];
  const poleMat = new THREE.MeshStandardMaterial({ color: 0xe6e6f0, metalness: 0.5, roughness: 0.3 });
  const poleGeo = new THREE.CylinderGeometry(0.06, 0.06, 2.7, 8);
  const canopyGeo = new THREE.ConeGeometry(2.1, 0.72, 12, 1, true);

  let idx = 0;
  for (let z = -80; z <= 84; z += 22) {
    if (Math.abs(z - 10) < 15 || Math.abs(z + 48) < 15) continue;
    const ux = 114 + (idx % 2) * 8;
    const g = new THREE.Group();
    g.position.set(ux, 0, z);
    const pole = new THREE.Mesh(poleGeo, poleMat);
    pole.position.y = 1.35;
    const canopy = new THREE.Mesh(
      canopyGeo,
      new THREE.MeshStandardMaterial({
        color: colors[idx % colors.length],
        roughness: 0.65,
        side: THREE.DoubleSide,
      })
    );
    canopy.position.y = 2.65;
    canopy.castShadow = true;
    g.add(pole, canopy);
    parent.add(g);
    idx++;
  }

  // Iconic pastel Miami Beach Lifeguard Tower on stilts
  const tower = new THREE.Group();
  tower.position.set(122, 0, 46);
  const woodMat = new THREE.MeshStandardMaterial({ color: 0xf4f0ea, roughness: 0.6 });
  const aquaMat = new THREE.MeshStandardMaterial({ color: 0x00d4c8, roughness: 0.5 });
  const coralMat = new THREE.MeshStandardMaterial({ color: 0xff5e84, roughness: 0.5 });
  for (const sx of [-1.4, 1.4]) {
    for (const sz of [-1.4, 1.4]) {
      const leg = new THREE.Mesh(new THREE.CylinderGeometry(0.14, 0.18, 3.2, 8), woodMat);
      leg.position.set(sx, 1.6, sz);
      tower.add(leg);
    }
  }
  const deck = new THREE.Mesh(new THREE.BoxGeometry(4.2, 0.25, 4.2), woodMat);
  deck.position.y = 3.2;
  const hut = new THREE.Mesh(new THREE.BoxGeometry(2.8, 2.4, 2.8), aquaMat);
  hut.position.y = 4.4;
  hut.castShadow = true;
  const roof = new THREE.Mesh(new THREE.ConeGeometry(2.6, 1.2, 4), coralMat);
  roof.rotation.y = Math.PI / 4;
  roof.position.y = 6.2;
  tower.add(deck, hut, roof);
  parent.add(tower);
}

function buildStreetlamps(parent: THREE.Group): void {
  const lampPts: [number, number, number][] = [];
  for (let z = -76; z <= 76; z += 26) {
    if (Math.abs(z) < 12) continue;
    lampPts.push([68.5, z, 1]);
    lampPts.push([-68.5, z, -1]);
    lampPts.push([9.5, z, -1]);
  }
  const poleMat = new THREE.MeshStandardMaterial({ color: 0x25283d, metalness: 0.7, roughness: 0.3 });
  const bulbMat = new THREE.MeshStandardMaterial({
    color: 0xffe4f3,
    emissive: 0xffb8df,
    emissiveIntensity: 3.0,
  });

  const poleGeo = new THREE.CylinderGeometry(0.11, 0.16, 7.8, 8);
  const armGeo = new THREE.BoxGeometry(1.9, 0.14, 0.16);
  const fixtureGeo = new THREE.SphereGeometry(0.32, 10, 10);

  for (const [x, z, dir] of lampPts) {
    const g = new THREE.Group();
    g.position.set(x, 0, z);
    const pole = new THREE.Mesh(poleGeo, poleMat);
    pole.position.y = 3.9;
    const arm = new THREE.Mesh(armGeo, poleMat);
    arm.position.set(dir * 0.9, 7.8, 0);
    const bulb = new THREE.Mesh(fixtureGeo, bulbMat);
    bulb.position.set(dir * 1.75, 7.65, 0);
    g.add(pole, arm, bulb);
    parent.add(g);
  }
}

function buildStuntRamp(
  parent: THREE.Group,
  x: number,
  z: number,
  width: number,
  length: number,
  height: number,
  yaw: number,
  colorHex: string
): void {
  const group = new THREE.Group();
  group.position.set(x, 0, z);
  group.rotation.y = yaw;

  const shape = new THREE.Shape();
  shape.moveTo(-length / 2, 0);
  shape.lineTo(length / 2, 0);
  shape.lineTo(-length / 2, height);
  shape.closePath();

  const extrude = new THREE.ExtrudeGeometry(shape, { depth: width, bevelEnabled: false });
  extrude.translate(0, 0, -width / 2);
  extrude.rotateY(-Math.PI / 2);

  const rampMat = new THREE.MeshStandardMaterial({
    color: 0x231d3a,
    roughness: 0.4,
    metalness: 0.35,
  });
  const mesh = new THREE.Mesh(extrude, rampMat);
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  group.add(mesh);

  const neonMat = new THREE.MeshStandardMaterial({
    color: new THREE.Color(colorHex),
    emissive: new THREE.Color(colorHex),
    emissiveIntensity: 2.5,
  });
  const slopeLen = Math.hypot(length, height);
  const slopeAngle = Math.atan2(height, length);
  for (const side of [-1, 1]) {
    const rail = new THREE.Mesh(new THREE.BoxGeometry(0.28, 0.28, slopeLen), neonMat);
    rail.position.set(side * (width / 2 - 0.15), height / 2 + 0.14, 0);
    rail.rotation.x = slopeAngle;
    group.add(rail);
  }

  parent.add(group);
}

function buildMissionMarker(parent: THREE.Group, lm: Landmark) {
  const g = new THREE.Group();
  g.position.set(lm.x, 0, lm.z);

  const color = new THREE.Color(lm.color);

  const ring = new THREE.Mesh(
    new THREE.TorusGeometry(3.2, 0.2, 12, 40),
    new THREE.MeshStandardMaterial({ color, emissive: color, emissiveIntensity: 2.2 })
  );
  ring.rotation.x = Math.PI / 2;
  ring.position.y = 0.22;
  g.add(ring);

  const pillar = new THREE.Mesh(
    new THREE.CylinderGeometry(2.9, 2.9, 5.2, 32, 1, true),
    new THREE.MeshBasicMaterial({
      color,
      transparent: true,
      opacity: 0.22,
      side: THREE.DoubleSide,
      depthWrite: false,
    })
  );
  pillar.position.y = 2.6;
  g.add(pillar);

  const beacon = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.8, 0),
    new THREE.MeshStandardMaterial({
      color,
      emissive: color,
      emissiveIntensity: 2.6,
      roughness: 0.1,
    })
  );
  beacon.position.y = 4.2;
  g.add(beacon);

  parent.add(g);
  return { id: lm.id, ring, pillar, beacon };
}

function buildCollectibleChip(x: number, z: number): THREE.Group {
  const g = new THREE.Group();
  g.position.set(x, 1.5, z);

  const goldMat = new THREE.MeshStandardMaterial({
    color: 0xffd94a,
    emissive: 0xffaa00,
    emissiveIntensity: 2.0,
    metalness: 0.85,
    roughness: 0.15,
  });
  const core = new THREE.Mesh(new THREE.OctahedronGeometry(0.9, 0), goldMat);
  g.add(core);

  const halo = new THREE.Mesh(
    new THREE.TorusGeometry(1.38, 0.08, 10, 32),
    new THREE.MeshStandardMaterial({ color: 0x00f0ff, emissive: 0x00f0ff, emissiveIntensity: 2.2 })
  );
  halo.rotation.x = Math.PI / 3;
  g.add(halo);

  return g;
}
