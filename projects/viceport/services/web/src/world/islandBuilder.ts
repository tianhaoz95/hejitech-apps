import * as THREE from "three";
import { ROAD_CONFIG } from "../data/worldConfig";
import type { PBRMaterialSet } from "./pbrTextures";

export interface IslandHandles {
  update: (elapsed: number) => void;
}

export function buildIsland(scene: THREE.Scene, pbr: PBRMaterialSet): IslandHandles {
  const group = new THREE.Group();
  scene.add(group);

  // 1. Animated tropical Vice Ocean
  const oceanUniforms = {
    uTime: { value: 0 },
    uDeepColor: { value: new THREE.Color(0x0b2247) },
    uShallowColor: { value: new THREE.Color(0x00b4c8) },
    uHighlight: { value: new THREE.Color(0xff6eb4) },
  };
  const oceanGeo = new THREE.PlaneGeometry(1400, 1400, 72, 72);
  oceanGeo.rotateX(-Math.PI / 2);
  const oceanMat = new THREE.ShaderMaterial({
    uniforms: oceanUniforms,
    vertexShader: /* glsl */ `
      uniform float uTime;
      varying vec3 vWorldPos;
      varying float vWave;
      void main() {
        vec3 pos = position;
        float w = sin(pos.x * 0.045 + uTime * 1.4) * 0.35
                + cos(pos.z * 0.052 - uTime * 1.1) * 0.32;
        pos.y += w;
        vWave = w;
        vec4 wp = modelMatrix * vec4(pos, 1.0);
        vWorldPos = wp.xyz;
        gl_Position = projectionMatrix * viewMatrix * wp;
      }
    `,
    fragmentShader: /* glsl */ `
      uniform vec3 uDeepColor;
      uniform vec3 uShallowColor;
      uniform vec3 uHighlight;
      varying vec3 vWorldPos;
      varying float vWave;
      void main() {
        float distFromIsland = length(max(abs(vWorldPos.xz - vec2(8.0, 0.0)) - vec2(126.0, 118.0), 0.0));
        float shore = 1.0 - smoothstep(0.0, 52.0, distFromIsland);
        vec3 col = mix(uDeepColor, uShallowColor, shore);

        // Fresnel sunset sky reflection + golden sun shimmer path
        vec3 viewDir = normalize(cameraPosition - vWorldPos);
        vec3 normal = normalize(vec3(vWave * 0.25, 1.0, vWave * 0.22));
        float fresnel = pow(1.0 - max(dot(viewDir, normal), 0.0), 3.0);
        col = mix(col, vec3(0.45, 0.22, 0.48), fresnel * 0.45);

        vec3 sunDir = normalize(vec3(180.0, 52.0, -160.0));
        vec3 halfVec = normalize(sunDir + viewDir);
        float spec = pow(max(dot(normal, halfVec), 0.0), 64.0);
        col += vec3(1.0, 0.76, 0.54) * spec * 1.15;

        float foam = smoothstep(0.0, 7.5, 7.5 - distFromIsland) * (0.45 + 0.55 * smoothstep(0.15, 0.55, vWave));
        col = mix(col, vec3(0.92, 0.99, 1.0), clamp(foam * 0.65, 0.0, 0.75));
        float crest = smoothstep(0.28, 0.65, vWave);
        col += uHighlight * crest * 0.14;
        gl_FragColor = vec4(col, 1.0);
      }
    `,
  });
  const ocean = new THREE.Mesh(oceanGeo, oceanMat);
  ocean.position.y = -1.1;
  group.add(ocean);

  // 2. Main Island landmass (urban concrete/tropical grass base)
  const islandGeo = new THREE.BoxGeometry(224, 3.0, 240);
  const islandMat = new THREE.MeshStandardMaterial({
    color: 0x26293d,
    roughness: 0.9,
    metalness: 0.05,
  });
  const island = new THREE.Mesh(islandGeo, islandMat);
  island.position.set(-10, -1.5, 0);
  island.receiveShadow = true;
  group.add(island);

  // Tropical green park strips inside each block
  const grassMat = new THREE.MeshStandardMaterial({ color: 0x225c54, roughness: 0.95 });
  const quadCenters: [number, number][] = [
    [39, -45],
    [-39, -45],
    [39, 45],
    [-39, 45],
  ];
  for (const [qx, qz] of quadCenters) {
    const lawn = new THREE.Mesh(new THREE.PlaneGeometry(54, 66), grassMat);
    lawn.rotation.x = -Math.PI / 2;
    lawn.position.set(qx, 0.02, qz);
    lawn.receiveShadow = true;
    group.add(lawn);
  }

  // 3. Golden Miami Beach on the East side (x = 92..140)
  const beachGeo = new THREE.BoxGeometry(46, 2.2, 236);
  const beachMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    map: pbr.sandMap,
    roughness: 0.92,
  });
  const beach = new THREE.Mesh(beachGeo, beachMat);
  beach.position.set(117, -1.15, 0);
  beach.receiveShadow = true;
  group.add(beach);

  // Ocean Drive Wooden Boardwalk (x = 91)
  const boardwalk = new THREE.Mesh(
    new THREE.BoxGeometry(7, 0.22, 212),
    new THREE.MeshStandardMaterial({ color: 0xffffff, map: pbr.boardwalkMap, roughness: 0.8 })
  );
  boardwalk.position.set(91, 0.11, 0);
  boardwalk.receiveShadow = true;
  group.add(boardwalk);

  // Glowing pink/cyan seawall trim along the west & north/south edges
  const seawallMat = new THREE.MeshStandardMaterial({
    color: 0x3b3554,
    roughness: 0.8,
  });
  const westWall = new THREE.Mesh(new THREE.BoxGeometry(3, 1.4, 240), seawallMat);
  westWall.position.set(-121, 0.3, 0);
  group.add(westWall);

  // 4. Road network (PBR damp Miami asphalt + tiled sidewalks + dashed yellow lines + crosswalks)
  const roadMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    map: pbr.asphaltMap,
    roughnessMap: pbr.asphaltRoughness,
    roughness: 0.68,
    metalness: 0.18,
    envMapIntensity: 1.25,
  });
  const sidewalkMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    map: pbr.sidewalkMap,
    roughness: 0.85,
  });
  const dashMat = new THREE.MeshBasicMaterial({ color: 0xd9a84e });
  const crosswalkMat = new THREE.MeshBasicMaterial({ color: 0x8b93ad });

  const roadW = ROAD_CONFIG.width;
  const swW = ROAD_CONFIG.sidewalkWidth;

  // Vertical roads (x = -78, 0, +78)
  const vLen = ROAD_CONFIG.maxZ - ROAD_CONFIG.minZ + roadW;
  for (const rx of ROAD_CONFIG.verticalX) {
    const sw = new THREE.Mesh(new THREE.PlaneGeometry(roadW + swW * 2, vLen + swW * 2), sidewalkMat);
    sw.rotation.x = -Math.PI / 2;
    sw.position.set(rx, 0.03, 0);
    sw.receiveShadow = true;
    group.add(sw);

    const road = new THREE.Mesh(new THREE.PlaneGeometry(roadW, vLen), roadMat);
    road.rotation.x = -Math.PI / 2;
    road.position.set(rx, 0.05, 0);
    road.receiveShadow = true;
    group.add(road);

    for (let z = -82; z <= 82; z += 9) {
      if (Math.abs(z) < 9) continue;
      const dash = new THREE.Mesh(new THREE.PlaneGeometry(0.45, 4.2), dashMat);
      dash.rotation.x = -Math.PI / 2;
      dash.position.set(rx, 0.07, z);
      group.add(dash);
    }
  }

  // Horizontal roads (z = -90, 0, +90)
  const hLen = ROAD_CONFIG.maxX - ROAD_CONFIG.minX + roadW;
  for (const rz of ROAD_CONFIG.horizontalZ) {
    const sw = new THREE.Mesh(new THREE.PlaneGeometry(hLen + swW * 2, roadW + swW * 2), sidewalkMat);
    sw.rotation.x = -Math.PI / 2;
    sw.position.set(0, 0.028, rz);
    sw.receiveShadow = true;
    group.add(sw);

    const road = new THREE.Mesh(new THREE.PlaneGeometry(hLen, roadW), roadMat);
    road.rotation.x = -Math.PI / 2;
    road.position.set(0, 0.052, rz);
    road.receiveShadow = true;
    group.add(road);

    for (let x = -70; x <= 70; x += 9) {
      if (Math.abs(x) < 9) continue;
      const dash = new THREE.Mesh(new THREE.PlaneGeometry(4.2, 0.45), dashMat);
      dash.rotation.x = -Math.PI / 2;
      dash.position.set(x, 0.072, rz);
      group.add(dash);
    }
  }

  // Crosswalks at all 9 intersections
  for (const rx of ROAD_CONFIG.verticalX) {
    for (const rz of ROAD_CONFIG.horizontalZ) {
      for (let s = -4.5; s <= 4.5; s += 2.25) {
        const stripeN = new THREE.Mesh(new THREE.PlaneGeometry(0.8, 2.4), crosswalkMat);
        stripeN.rotation.x = -Math.PI / 2;
        stripeN.position.set(rx + s, 0.075, rz - 8.2);
        group.add(stripeN);

        const stripeS = new THREE.Mesh(new THREE.PlaneGeometry(0.8, 2.4), crosswalkMat);
        stripeS.rotation.x = -Math.PI / 2;
        stripeS.position.set(rx + s, 0.075, rz + 8.2);
        group.add(stripeS);
      }
    }
  }

  // 5. Iconic "WELCOME TO VICEPORT" Neon Archway spanning Ocean Drive ahead of spawn
  buildWelcomeArch(group, 78, 24);

  return {
    update(elapsed: number) {
      oceanUniforms.uTime.value = elapsed;
    },
  };
}

function buildWelcomeArch(parent: THREE.Group, x: number, z: number): void {
  const arch = new THREE.Group();
  arch.position.set(x, 0, z);

  const pillarMat = new THREE.MeshStandardMaterial({ color: 0x251a3b, roughness: 0.4, metalness: 0.5 });
  const neonPink = new THREE.MeshStandardMaterial({
    color: 0xff3ea5,
    emissive: 0xff3ea5,
    emissiveIntensity: 2.2,
  });
  const neonCyan = new THREE.MeshStandardMaterial({
    color: 0x00f0ff,
    emissive: 0x00f0ff,
    emissiveIntensity: 2.0,
  });

  const leftPillar = new THREE.Mesh(new THREE.BoxGeometry(1.4, 11.5, 1.4), pillarMat);
  leftPillar.position.set(-9.2, 5.75, 0);
  arch.add(leftPillar);

  const rightPillar = new THREE.Mesh(new THREE.BoxGeometry(1.4, 11.5, 1.4), pillarMat);
  rightPillar.position.set(9.2, 5.75, 0);
  arch.add(rightPillar);

  const beam = new THREE.Mesh(new THREE.BoxGeometry(20.4, 3.2, 1.2), pillarMat);
  beam.position.set(0, 10.6, 0);
  arch.add(beam);

  const topStrip = new THREE.Mesh(new THREE.BoxGeometry(20.6, 0.28, 1.4), neonPink);
  topStrip.position.set(0, 12.25, 0);
  arch.add(topStrip);

  const botStrip = new THREE.Mesh(new THREE.BoxGeometry(20.6, 0.28, 1.4), neonCyan);
  botStrip.position.set(0, 8.95, 0);
  arch.add(botStrip);

  // Canvas sign texture
  const canvas = document.createElement("canvas");
  canvas.width = 1024;
  canvas.height = 192;
  const ctx = canvas.getContext("2d");
  if (ctx) {
    const grad = ctx.createLinearGradient(0, 0, 1024, 0);
    grad.addColorStop(0, "#1c0b33");
    grad.addColorStop(0.5, "#381252");
    grad.addColorStop(1, "#1c0b33");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 1024, 192);

    ctx.textAlign = "center";
    ctx.shadowColor = "#ff3ea5";
    ctx.shadowBlur = 18;
    ctx.fillStyle = "#ffffff";
    ctx.font = "900 74px 'Trebuchet MS', system-ui, sans-serif";
    ctx.fillText("WELCOME TO VICEPORT", 512, 92);

    ctx.shadowColor = "#00f0ff";
    ctx.shadowBlur = 12;
    ctx.fillStyle = "#7cf6ff";
    ctx.font = "700 32px 'Trebuchet MS', system-ui, sans-serif";
    ctx.fillText("TIANHAO ZHOU  ·  HEJI TECH PORTFOLIO ISLAND", 512, 148);
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 8;
  const signMat = new THREE.MeshBasicMaterial({ map: tex });

  const signFront = new THREE.Mesh(new THREE.PlaneGeometry(18.8, 2.8), signMat);
  signFront.position.set(0, 10.6, 0.65);
  arch.add(signFront);

  const signBack = new THREE.Mesh(new THREE.PlaneGeometry(18.8, 2.8), signMat);
  signBack.rotation.y = Math.PI;
  signBack.position.set(0, 10.6, -0.65);
  arch.add(signBack);

  parent.add(arch);
}
