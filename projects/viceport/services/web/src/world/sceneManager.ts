import * as THREE from "three";
import { EffectComposer } from "three/examples/jsm/postprocessing/EffectComposer.js";
import { RenderPass } from "three/examples/jsm/postprocessing/RenderPass.js";
import { UnrealBloomPass } from "three/examples/jsm/postprocessing/UnrealBloomPass.js";
import { OutputPass } from "three/examples/jsm/postprocessing/OutputPass.js";

export type TimeOfDay = "sunset" | "night" | "noon" | "dawn";

export interface TimePreset {
  id: TimeOfDay;
  label: string;
  skyTop: number;
  skyMid: number;
  skyHorizon: number;
  sunColor: number;
  sunPos: [number, number, number];
  sunIntensity: number;
  hemiSky: number;
  hemiGround: number;
  hemiIntensity: number;
  fogColor: number;
  fogDensity: number;
  bloomStrength: number;
  exposure: number;
}

export const TIME_PRESETS: Record<TimeOfDay, TimePreset> = {
  sunset: {
    id: "sunset",
    label: "Miami Sunset",
    skyTop: 0x160a30,
    skyMid: 0x8e2469,
    skyHorizon: 0xff7b54,
    sunColor: 0xffa657,
    sunPos: [180, 52, -160],
    sunIntensity: 2.3,
    hemiSky: 0xff8ec4,
    hemiGround: 0x241740,
    hemiIntensity: 1.0,
    fogColor: 0x622658,
    fogDensity: 0.0022,
    bloomStrength: 0.62,
    exposure: 1.15,
  },
  night: {
    id: "night",
    label: "Neon Night",
    skyTop: 0x050516,
    skyMid: 0x120a2e,
    skyHorizon: 0x2f1148,
    sunColor: 0x7b9dff,
    sunPos: [-120, 95, -140],
    sunIntensity: 0.75,
    hemiSky: 0x453588,
    hemiGround: 0x0e0a1e,
    hemiIntensity: 0.7,
    fogColor: 0x120a29,
    fogDensity: 0.0028,
    bloomStrength: 0.92,
    exposure: 1.05,
  },
  noon: {
    id: "noon",
    label: "Leonida Noon",
    skyTop: 0x0d74d1,
    skyMid: 0x42b4f5,
    skyHorizon: 0xbef2ff,
    sunColor: 0xfff8e6,
    sunPos: [110, 175, 80],
    sunIntensity: 2.6,
    hemiSky: 0x9be2ff,
    hemiGround: 0x5c4c42,
    hemiIntensity: 1.25,
    fogColor: 0x8cdaf8,
    fogDensity: 0.0014,
    bloomStrength: 0.32,
    exposure: 1.12,
  },
  dawn: {
    id: "dawn",
    label: "Pastel Dawn",
    skyTop: 0x241a52,
    skyMid: 0xc2548e,
    skyHorizon: 0xffc691,
    sunColor: 0xffd0a1,
    sunPos: [200, 38, 90],
    sunIntensity: 1.9,
    hemiSky: 0xffb3d9,
    hemiGround: 0x2d2444,
    hemiIntensity: 1.05,
    fogColor: 0x7f4478,
    fogDensity: 0.0021,
    bloomStrength: 0.5,
    exposure: 1.14,
  },
};

export const TIME_ORDER: TimeOfDay[] = ["sunset", "night", "noon", "dawn"];

export class SceneManager {
  readonly scene: THREE.Scene;
  readonly camera: THREE.PerspectiveCamera;
  readonly renderer: THREE.WebGLRenderer;
  readonly composer: EffectComposer;
  private readonly bloomPass: UnrealBloomPass;
  private readonly pmremGenerator: THREE.PMREMGenerator;
  private envRenderTarget: THREE.WebGLRenderTarget | null = null;
  private readonly skyMesh: THREE.Mesh;
  private readonly sunLight: THREE.DirectionalLight;
  private readonly hemiLight: THREE.HemisphereLight;
  private readonly skyUniforms: {
    uTopColor: { value: THREE.Color };
    uMidColor: { value: THREE.Color };
    uHorizonColor: { value: THREE.Color };
    uSunDir: { value: THREE.Vector3 };
    uSunColor: { value: THREE.Color };
  };
  private currentTime: TimeOfDay = "sunset";

  // Smooth camera state
  private readonly camPos = new THREE.Vector3(78, 12, 66);
  private readonly camLook = new THREE.Vector3(78, 2, 48);

  constructor(container: HTMLElement) {
    this.scene = new THREE.Scene();

    const width = Math.max(container.clientWidth, 1);
    const height = Math.max(container.clientHeight, 1);

    this.camera = new THREE.PerspectiveCamera(62, width / height, 0.5, 950);
    this.camera.position.copy(this.camPos);

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    this.renderer = new THREE.WebGLRenderer({
      antialias: true,
      powerPreference: "high-performance",
    });
    this.renderer.setPixelRatio(dpr);
    this.renderer.setSize(width, height);
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.15;
    container.appendChild(this.renderer.domElement);

    // Post-processing with WebGL2 4x MSAA + full Retina pixelRatio + selective neon bloom
    const renderTarget = new THREE.WebGLRenderTarget(width * dpr, height * dpr, {
      type: THREE.HalfFloatType,
      samples: 4,
    });
    this.composer = new EffectComposer(this.renderer, renderTarget);
    this.composer.setPixelRatio(dpr);
    this.composer.setSize(width, height);
    this.composer.addPass(new RenderPass(this.scene, this.camera));
    this.bloomPass = new UnrealBloomPass(
      new THREE.Vector2(width * dpr, height * dpr),
      0.5,
      0.38,
      0.86
    );
    this.composer.addPass(this.bloomPass);
    this.composer.addPass(new OutputPass());

    // Lights
    this.hemiLight = new THREE.HemisphereLight(0xff8ec4, 0x241740, 1.0);
    this.scene.add(this.hemiLight);

    this.sunLight = new THREE.DirectionalLight(0xffa657, 2.3);
    this.sunLight.position.set(180, 52, -160);
    this.sunLight.castShadow = true;
    this.sunLight.shadow.mapSize.set(2048, 2048);
    this.sunLight.shadow.camera.near = 20;
    this.sunLight.shadow.camera.far = 480;
    const d = 155;
    this.sunLight.shadow.camera.left = -d;
    this.sunLight.shadow.camera.right = d;
    this.sunLight.shadow.camera.top = d;
    this.sunLight.shadow.camera.bottom = -d;
    this.sunLight.shadow.bias = -0.0005;
    this.scene.add(this.sunLight);

    // Stylized gradient sky dome with retro Vice sun disc
    this.skyUniforms = {
      uTopColor: { value: new THREE.Color(0x160a30) },
      uMidColor: { value: new THREE.Color(0x8e2469) },
      uHorizonColor: { value: new THREE.Color(0xff7b54) },
      uSunDir: { value: new THREE.Vector3(180, 52, -160).normalize() },
      uSunColor: { value: new THREE.Color(0xffcc66) },
    };

    const skyGeo = new THREE.SphereGeometry(620, 32, 20);
    const skyMat = new THREE.ShaderMaterial({
      side: THREE.BackSide,
      depthWrite: false,
      uniforms: this.skyUniforms,
      vertexShader: /* glsl */ `
        varying vec3 vWorldDir;
        void main() {
          vec4 wp = modelMatrix * vec4(position, 1.0);
          vWorldDir = normalize(position);
          gl_Position = projectionMatrix * viewMatrix * wp;
        }
      `,
      fragmentShader: /* glsl */ `
        uniform vec3 uTopColor;
        uniform vec3 uMidColor;
        uniform vec3 uHorizonColor;
        uniform vec3 uSunDir;
        uniform vec3 uSunColor;
        varying vec3 vWorldDir;
        void main() {
          vec3 dir = normalize(vWorldDir);
          float h = clamp(dir.y, 0.0, 1.0);
          vec3 col = mix(uHorizonColor, uMidColor, smoothstep(0.0, 0.28, h));
          col = mix(col, uTopColor, smoothstep(0.24, 0.82, h));

          // Glowing sun + retro halo + soft Leonida sunset clouds
          float sunDot = max(dot(dir, normalize(uSunDir)), 0.0);
          float halo = pow(sunDot, 12.0) * 0.65;
          float disc = smoothstep(0.9968, 0.9986, sunDot);
          col += uSunColor * halo;
          col = mix(col, vec3(1.0, 0.96, 0.86), disc);

          // Procedural horizon cloud bands
          float cloudBand = smoothstep(0.03, 0.16, h) * (1.0 - smoothstep(0.18, 0.42, h));
          float wave1 = sin(dir.x * 9.0 + dir.z * 5.0) * cos(dir.z * 7.0 - dir.x * 4.0);
          float wave2 = sin(dir.x * 19.0 - dir.z * 14.0) * 0.5;
          float cloud = smoothstep(0.15, 0.75, wave1 + wave2) * cloudBand;
          vec3 cloudCol = mix(uHorizonColor * 1.18, vec3(1.0, 0.85, 0.78), 0.35 + sunDot * 0.4);
          col = mix(col, cloudCol, cloud * 0.48);

          gl_FragColor = vec4(col, 1.0);
        }
      `,
    });
    this.skyMesh = new THREE.Mesh(skyGeo, skyMat);
    this.scene.add(this.skyMesh);

    this.pmremGenerator = new THREE.PMREMGenerator(this.renderer);
    this.pmremGenerator.compileEquirectangularShader();

    this.setTimeOfDay("sunset");
    window.addEventListener("resize", this.handleResize);
  }

  getTimeOfDay(): TimeOfDay {
    return this.currentTime;
  }

  cycleTimeOfDay(): TimeOfDay {
    const idx = TIME_ORDER.indexOf(this.currentTime);
    const next = TIME_ORDER[(idx + 1) % TIME_ORDER.length];
    this.setTimeOfDay(next);
    return next;
  }

  setTimeOfDay(mode: TimeOfDay): void {
    this.currentTime = mode;
    const p = TIME_PRESETS[mode];
    this.skyUniforms.uTopColor.value.setHex(p.skyTop);
    this.skyUniforms.uMidColor.value.setHex(p.skyMid);
    this.skyUniforms.uHorizonColor.value.setHex(p.skyHorizon);
    this.skyUniforms.uSunColor.value.setHex(p.sunColor);
    this.skyUniforms.uSunDir.value.set(...p.sunPos).normalize();

    this.sunLight.color.setHex(p.sunColor);
    this.sunLight.position.set(...p.sunPos);
    this.sunLight.intensity = p.sunIntensity;

    this.hemiLight.color.setHex(p.hemiSky);
    this.hemiLight.groundColor.setHex(p.hemiGround);
    this.hemiLight.intensity = p.hemiIntensity;

    this.scene.fog = new THREE.FogExp2(p.fogColor, p.fogDensity);
    this.bloomPass.strength = p.bloomStrength;
    this.renderer.toneMappingExposure = p.exposure;

    // Bake PMREM environment map from the live sky so clearcoat car paint & glass towers reflect it
    const envScene = new THREE.Scene();
    const envSky = new THREE.Mesh(this.skyMesh.geometry, this.skyMesh.material);
    envScene.add(envSky);
    this.envRenderTarget?.dispose();
    this.envRenderTarget = this.pmremGenerator.fromScene(envScene, 0.04);
    this.scene.environment = this.envRenderTarget.texture;
  }

  updateChaseCamera(
    targetX: number,
    targetY: number,
    targetZ: number,
    yaw: number,
    speed: number,
    isDriving: boolean,
    boosting: boolean,
    dt: number
  ): void {
    const dist = isDriving ? 11.5 + Math.min(Math.abs(speed) * 0.11, 3.8) : 7.2;
    const height = isDriving ? 4.8 + Math.min(targetY * 0.25, 2.5) : 3.8;

    // Forward is (-sin(yaw), 0, -cos(yaw)), so behind is (+sin(yaw), 0, +cos(yaw))
    const desiredX = targetX + Math.sin(yaw) * dist;
    const desiredY = Math.max(2.2, targetY + height);
    const desiredZ = targetZ + Math.cos(yaw) * dist;

    const smooth = 1 - Math.exp(-7.5 * dt);
    this.camPos.x += (desiredX - this.camPos.x) * smooth;
    this.camPos.y += (desiredY - this.camPos.y) * smooth;
    this.camPos.z += (desiredZ - this.camPos.z) * smooth;

    const lookAhead = isDriving ? 4.5 : 2.0;
    const lookX = targetX - Math.sin(yaw) * lookAhead;
    const lookY = targetY + (isDriving ? 1.6 : 1.8);
    const lookZ = targetZ - Math.cos(yaw) * lookAhead;

    const lookSmooth = 1 - Math.exp(-10 * dt);
    this.camLook.x += (lookX - this.camLook.x) * lookSmooth;
    this.camLook.y += (lookY - this.camLook.y) * lookSmooth;
    this.camLook.z += (lookZ - this.camLook.z) * lookSmooth;

    this.camera.position.copy(this.camPos);
    this.camera.lookAt(this.camLook);

    const targetFov = isDriving ? (boosting ? 76 : 62 + Math.min(Math.abs(speed) * 0.22, 8)) : 58;
    if (Math.abs(this.camera.fov - targetFov) > 0.05) {
      this.camera.fov += (targetFov - this.camera.fov) * (1 - Math.exp(-6 * dt));
      this.camera.updateProjectionMatrix();
    }
  }

  updateCinematicOrbit(elapsed: number): void {
    const angle = elapsed * 0.14 + 0.55;
    const radius = 148;
    this.camera.position.set(
      Math.cos(angle) * radius + 12,
      44 + Math.sin(elapsed * 0.25) * 6,
      Math.sin(angle) * radius
    );
    this.camera.lookAt(12, 8, -4);
  }

  snapCameraBehind(x: number, y: number, z: number, yaw: number): void {
    this.camPos.set(x + Math.sin(yaw) * 12, y + 5, z + Math.cos(yaw) * 12);
    this.camLook.set(x - Math.sin(yaw) * 4, y + 1.6, z - Math.cos(yaw) * 4);
    this.camera.position.copy(this.camPos);
    this.camera.lookAt(this.camLook);
  }

  render(): void {
    this.composer.render();
  }

  private readonly handleResize = (): void => {
    const parent = this.renderer.domElement.parentElement;
    if (!parent) return;
    const w = Math.max(parent.clientWidth, 1);
    const h = Math.max(parent.clientHeight, 1);
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    this.camera.aspect = w / h;
    this.camera.updateProjectionMatrix();
    this.renderer.setPixelRatio(dpr);
    this.renderer.setSize(w, h);
    this.composer.setPixelRatio(dpr);
    this.composer.setSize(w, h);
    this.bloomPass.setSize(w * dpr, h * dpr);
  };

  dispose(): void {
    window.removeEventListener("resize", this.handleResize);
    this.renderer.dispose();
  }
}
