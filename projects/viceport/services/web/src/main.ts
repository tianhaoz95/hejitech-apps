import "./style.css";
import {
  COLLECTIBLES,
  LANDMARKS,
  getBuildingAABBs,
  getDistrictAt,
  type Landmark,
} from "./data/worldConfig";
import { SceneManager, TIME_PRESETS } from "./world/sceneManager";
import { createPBRTextures } from "./world/pbrTextures";
import { buildIsland } from "./world/islandBuilder";
import { buildCity } from "./world/cityBuilder";
import { createPlayerSportsCar, createTrafficCar, type TrafficCarHandles } from "./world/vehicleMesh";
import { createPedestrianMesh, createPlayerCharacter } from "./world/characterMesh";
import {
  createInitialOnFootState,
  createInitialVehicleState,
  stepOnFoot,
  stepVehicle,
  type InputState,
} from "./sim/physics";
import { clearWanted, createInitialCityAI, stepCityAI } from "./sim/cityAI";
import { ViceAudioEngine } from "./sim/audio";
import { HudController } from "./ui/hud";
import { PhoneController } from "./ui/phone";
import { ModalController } from "./ui/modals";

function bootstrap(): void {
  const container = document.getElementById("canvas-root");
  if (!container) return;

  const sceneMgr = new SceneManager(container);
  const pbr = createPBRTextures();
  const island = buildIsland(sceneMgr.scene, pbr);
  const city = buildCity(sceneMgr.scene, pbr);

  const playerCarMesh = createPlayerSportsCar();
  sceneMgr.scene.add(playerCarMesh.root);

  const playerCharMesh = createPlayerCharacter();
  sceneMgr.scene.add(playerCharMesh.root);

  // Simulation state
  const buildings = getBuildingAABBs();
  const vehicle = createInitialVehicleState();
  const onFoot = createInitialOnFootState();
  const ai = createInitialCityAI();
  const audio = new ViceAudioEngine();

  // Spawn traffic & pedestrian meshes
  const trafficMeshes = new Map<string, TrafficCarHandles>();
  for (const agent of ai.traffic) {
    const mesh = createTrafficCar(agent.color, agent.isPolice);
    sceneMgr.scene.add(mesh.root);
    trafficMeshes.set(agent.id, mesh);
  }
  const pedMeshes = new Map<string, ReturnType<typeof createPedestrianMesh>>();
  for (const ped of ai.pedestrians) {
    const mesh = createPedestrianMesh(ped.shirtColor);
    sceneMgr.scene.add(mesh);
    pedMeshes.set(ped.id, mesh);
  }

  let started = false;
  let isDriving = true;
  let cash = 0;
  const collectedIds = new Set<string>();
  const visitedIds = new Set<string>();
  let nearbyLandmark: Landmark | null = null;

  const input: InputState = {
    forward: false,
    backward: false,
    left: false,
    right: false,
    brake: false,
    boost: false,
  };

  const resetInputs = () => {
    input.forward = false;
    input.backward = false;
    input.left = false;
    input.right = false;
    input.brake = false;
    input.boost = false;
  };

  const hud = new HudController();
  const modals = new ModalController(() => {
    resetInputs();
  });

  const fastTravelTo = (lm: Landmark, openModal = false) => {
    vehicle.x = lm.spawnX;
    vehicle.z = lm.spawnZ;
    vehicle.y = 0;
    vehicle.vy = 0;
    vehicle.yaw = lm.spawnYaw;
    vehicle.speed = 0;
    isDriving = true;
    sceneMgr.snapCameraBehind(vehicle.x, vehicle.y, vehicle.z, vehicle.yaw);
    hud.showBanner(`FAST TRAVEL · ${lm.district}`, lm.label, lm.color);
    if (openModal) {
      inspectLandmark(lm);
    }
  };

  const phone = new PhoneController({
    onFastTravel: (lm) => fastTravelTo(lm, false),
    onSetTimeOfDay: (mode) => {
      sceneMgr.setTimeOfDay(mode);
      hud.showBanner(TIME_PRESETS[mode].label, "Atmosphere updated", "#ff7b54");
    },
    onSetStation: (id) => {
      const s = audio.setStation(id);
      hud.showBanner(s.name, s.tagline, "#ff3ea5");
    },
    onClearWanted: () => {
      clearWanted(ai);
      hud.showBanner("HEAT CLEARED", "Vice Patrol called off", "#7cff9b");
    },
    onOpenClassic: () => {
      resetInputs();
      modals.showClassic();
    },
    onClose: () => {},
  });

  const inspectLandmark = (lm: Landmark) => {
    resetInputs();
    if (!visitedIds.has(lm.id)) {
      visitedIds.add(lm.id);
      cash += 1000;
      audio.playChime("mission");
    }
    clearWanted(ai);
    modals.showLandmark(lm);
  };

  // Title screen & HUD buttons
  const titleScreen = document.getElementById("title-screen")!;
  const hudRoot = document.getElementById("hud")!;

  const enter3DWorld = () => {
    if (started) return;
    started = true;
    audio.unlock();
    titleScreen.classList.add("fade-out");
    window.setTimeout(() => titleScreen.classList.add("hidden"), 450);
    hudRoot.classList.remove("hidden");
    sceneMgr.snapCameraBehind(vehicle.x, vehicle.y, vehicle.z, vehicle.yaw);
    const st = audio.getCurrentStation();
    hud.showBanner("WELCOME TO VICEPORT", `Now playing: ${st.name} · Press P for Fast Travel`, "#00f0ff");
  };

  document.getElementById("btn-enter-3d")?.addEventListener("click", enter3DWorld);
  document.getElementById("btn-open-classic-splash")?.addEventListener("click", () => {
    enter3DWorld();
    modals.showClassic();
  });

  document.getElementById("btn-hud-classic")?.addEventListener("click", () => {
    resetInputs();
    phone.close();
    modals.showClassic();
  });

  document.getElementById("btn-hud-phone")?.addEventListener("click", () => {
    phone.toggle(sceneMgr.getTimeOfDay(), audio.getCurrentStation().id, visitedIds);
  });

  document.getElementById("btn-hud-time")?.addEventListener("click", () => {
    const next = sceneMgr.cycleTimeOfDay();
    hud.showBanner(TIME_PRESETS[next].label, "Press T anytime to switch sky", "#ff7b54");
  });

  document.getElementById("btn-hud-radio")?.addEventListener("click", () => {
    const s = audio.cycleStation();
    hud.showBanner(s.name, s.tagline, "#ff3ea5");
  });

  const muteBtn = document.getElementById("btn-hud-mute");
  muteBtn?.addEventListener("click", () => {
    const muted = audio.toggleMute();
    if (muteBtn) muteBtn.textContent = muted ? "🔇" : "🔊";
  });

  // Top-left Quick Nav pills
  document.querySelectorAll<HTMLButtonElement>("[data-quick]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const lm = LANDMARKS.find((item) => item.id === btn.dataset.quick);
      if (lm) {
        phone.close();
        fastTravelTo(lm, true);
      }
    });
  });

  // Mobile touch buttons
  document.querySelectorAll<HTMLButtonElement>("[data-touch]").forEach((btn) => {
    const key = btn.dataset.touch as keyof InputState;
    const set = (val: boolean) => {
      audio.unlock();
      input[key] = val;
    };
    btn.addEventListener("pointerdown", () => set(true));
    btn.addEventListener("pointerup", () => set(false));
    btn.addEventListener("pointerleave", () => set(false));
    btn.addEventListener("pointercancel", () => set(false));
  });
  document.getElementById("btn-touch-action")?.addEventListener("click", () => {
    if (nearbyLandmark) {
      inspectLandmark(nearbyLandmark);
    } else {
      toggleVehicleMode();
    }
  });

  const toggleVehicleMode = () => {
    if (isDriving) {
      // Exit car to the left side
      onFoot.x = vehicle.x - Math.cos(vehicle.yaw) * 3.0;
      onFoot.z = vehicle.z + Math.sin(vehicle.yaw) * 3.0;
      onFoot.yaw = vehicle.yaw;
      onFoot.speed = 0;
      vehicle.speed *= 0.2;
      isDriving = false;
      hud.showBanner("ON FOOT", "Walk up to any glowing ring or press F near your coupe", "#00f0ff");
    } else {
      const dist = Math.hypot(onFoot.x - vehicle.x, onFoot.z - vehicle.z);
      if (dist < 6.5) {
        isDriving = true;
        hud.showBanner("VICE COUPE", "Hold Shift for Nitro · Space to Drift", "#ff3ea5");
      } else {
        hud.showBanner("TOO FAR FROM CAR", "Walk closer to your pink coupe (or press P to fast travel)", "#ffd166");
      }
    }
  };

  // Keyboard bindings
  window.addEventListener("keydown", (e) => {
    if (e.code === "Escape") {
      if (modals.isAnyModalOpen()) {
        modals.closeLandmark();
        modals.closeClassic();
      } else if (phone.isOpen()) {
        phone.close();
      }
      return;
    }

    if (e.code === "Tab") {
      e.preventDefault();
      if (!started) enter3DWorld();
      phone.close();
      modals.toggleClassic();
      return;
    }

    if (!started) {
      if (e.code === "Enter" || e.code === "Space") {
        e.preventDefault();
        enter3DWorld();
      }
      return;
    }

    if (modals.isAnyModalOpen()) return;

    switch (e.code) {
      case "KeyW":
      case "ArrowUp":
        input.forward = true;
        break;
      case "KeyS":
      case "ArrowDown":
        input.backward = true;
        break;
      case "KeyA":
      case "ArrowLeft":
        input.left = true;
        break;
      case "KeyD":
      case "ArrowRight":
        input.right = true;
        break;
      case "Space":
        e.preventDefault();
        input.brake = true;
        break;
      case "ShiftLeft":
      case "ShiftRight":
        input.boost = true;
        break;
      case "KeyF":
        if (!e.repeat) toggleVehicleMode();
        break;
      case "KeyE":
      case "Enter":
        if (!e.repeat && nearbyLandmark) {
          inspectLandmark(nearbyLandmark);
        }
        break;
      case "KeyP":
        if (!e.repeat) {
          phone.toggle(sceneMgr.getTimeOfDay(), audio.getCurrentStation().id, visitedIds);
        }
        break;
      case "KeyT":
        if (!e.repeat) {
          const next = sceneMgr.cycleTimeOfDay();
          hud.showBanner(TIME_PRESETS[next].label, "Time of day switched", "#ff7b54");
        }
        break;
      case "KeyR":
        if (!e.repeat) {
          const s = audio.cycleStation();
          hud.showBanner(s.name, s.tagline, "#ff3ea5");
        }
        break;
      case "KeyM":
        if (!e.repeat) {
          const muted = audio.toggleMute();
          if (muteBtn) muteBtn.textContent = muted ? "🔇" : "🔊";
        }
        break;
      case "KeyH":
        if (!e.repeat && isDriving) {
          audio.playHorn();
        }
        break;
      case "KeyC":
        if (!e.repeat && ai.wantedLevel > 0) {
          clearWanted(ai);
          hud.showBanner("WANTED CLEARED", "Back to cruising", "#7cff9b");
        }
        break;
    }
  });

  window.addEventListener("keyup", (e) => {
    switch (e.code) {
      case "KeyW":
      case "ArrowUp":
        input.forward = false;
        break;
      case "KeyS":
      case "ArrowDown":
        input.backward = false;
        break;
      case "KeyA":
      case "ArrowLeft":
        input.left = false;
        break;
      case "KeyD":
      case "ArrowRight":
        input.right = false;
        break;
      case "Space":
        input.brake = false;
        break;
      case "ShiftLeft":
      case "ShiftRight":
        input.boost = false;
        break;
    }
  });

  // Expose minimal read/demo API for verification
  (window as unknown as Record<string, unknown>).__viceport = {
    enter3D: enter3DWorld,
    fastTravel: (id: string, openModal = false) => {
      const lm = LANDMARKS.find((l) => l.id === id);
      if (lm) fastTravelTo(lm, openModal);
    },
    setTime: (mode: "sunset" | "night" | "noon" | "dawn") => sceneMgr.setTimeOfDay(mode),
    toggleVehicleMode,
    openClassic: () => modals.showClassic(),
    closeClassic: () => modals.closeClassic(),
    getState: () => ({
      started,
      isDriving,
      cash,
      wantedLevel: ai.wantedLevel,
      timeOfDay: sceneMgr.getTimeOfDay(),
      player: isDriving
        ? { x: vehicle.x, y: vehicle.y, z: vehicle.z, speed: vehicle.speed }
        : { x: onFoot.x, y: onFoot.y, z: onFoot.z, speed: onFoot.speed },
      visitedCount: visitedIds.size,
      collectedCount: collectedIds.size,
    }),
  };

  // Main animation loop
  let prevTime = performance.now();
  let elapsed = 0;

  function frame(now: number): void {
    requestAnimationFrame(frame);
    const dt = Math.min((now - prevTime) / 1000, 0.05);
    prevTime = now;
    elapsed += dt;

    island.update(elapsed);
    city.update(elapsed, collectedIds, visitedIds);

    let boosting = false;

    if (started && !modals.isAnyModalOpen()) {
      if (isDriving) {
        const res = stepVehicle(vehicle, input, dt, buildings);
        boosting = res.boosting;
        if (res.stuntCompleted) {
          cash += res.stuntCompleted.bonus;
          audio.playChime("stunt");
          hud.showBanner(
            `STUNT JUMP · ${res.stuntCompleted.rampName}`,
            `Air time ${res.stuntCompleted.airTime}s · +$${res.stuntCompleted.bonus}`,
            "#ffe44d"
          );
        }
      } else {
        stepOnFoot(onFoot, input, dt, buildings);
        // Car rolls to a gentle halt if parked
        vehicle.speed *= Math.max(0, 1 - 4 * dt);
      }

      const px = isDriving ? vehicle.x : onFoot.x;
      const pz = isDriving ? vehicle.z : onFoot.z;

      const aiRes = stepCityAI(ai, px, pz, isDriving, dt);
      if (aiRes.bumpedTraffic) {
        vehicle.speed *= 0.45;
        audio.playChime("bump");
        hud.showBanner(
          `WANTED LEVEL ${"★".repeat(ai.wantedLevel)}`,
          "Vice Patrol alerted! Press C or visit a landmark to clear",
          "#ff3ea5"
        );
      }

      // Check collectibles
      for (const c of COLLECTIBLES) {
        if (collectedIds.has(c.id)) continue;
        if (Math.hypot(px - c.x, pz - c.z) < 4.0) {
          collectedIds.add(c.id);
          cash += 750;
          audio.playChime("collectible");
          hud.showBanner(
            `MCP CHIP COLLECTED (${collectedIds.size}/${COLLECTIBLES.length})`,
            `${c.label} · +$750`,
            "#ffd166"
          );
        }
      }

      // Find nearest mission ring
      nearbyLandmark = null;
      let bestDist = 6.2;
      for (const lm of LANDMARKS) {
        const d = Math.hypot(px - lm.x, pz - lm.z);
        if (d < bestDist) {
          bestDist = d;
          nearbyLandmark = lm;
        }
      }

      audio.updateEngine(vehicle.speed, isDriving, boosting);
    } else {
      // Still animate traffic smoothly in the background on Title Screen
      stepCityAI(ai, 9999, 9999, false, dt);
      audio.updateEngine(0, false, false);
    }

    // Sync 3D meshes
    playerCarMesh.updateVisuals(
      vehicle.x,
      vehicle.y,
      vehicle.z,
      vehicle.yaw,
      vehicle.pitch,
      vehicle.steerAngle,
      vehicle.speed,
      input.brake || (input.backward && vehicle.speed > 1),
      boosting,
      dt
    );

    playerCharMesh.update(
      onFoot.x,
      onFoot.y,
      onFoot.z,
      onFoot.yaw,
      Math.abs(onFoot.speed),
      !isDriving,
      elapsed
    );

    for (const agent of ai.traffic) {
      const m = trafficMeshes.get(agent.id);
      if (m) {
        m.root.position.set(agent.x, 0, agent.z);
        m.root.rotation.y = agent.yaw;
        m.updateLights?.(elapsed, ai.wantedLevel >= 1);
      }
    }

    for (const ped of ai.pedestrians) {
      const m = pedMeshes.get(ped.id);
      if (m) {
        m.position.set(ped.x, 0, ped.z);
        m.rotation.y = ped.yaw;
      }
    }

    // Update camera
    if (!started) {
      sceneMgr.updateCinematicOrbit(elapsed);
    } else {
      const targetX = isDriving ? vehicle.x : onFoot.x;
      const targetY = isDriving ? vehicle.y : onFoot.y;
      const targetZ = isDriving ? vehicle.z : onFoot.z;
      const targetYaw = isDriving ? vehicle.yaw : onFoot.yaw;
      const targetSpeed = isDriving ? vehicle.speed : onFoot.speed;

      sceneMgr.updateChaseCamera(
        targetX,
        targetY,
        targetZ,
        targetYaw,
        targetSpeed,
        isDriving,
        boosting,
        dt
      );

      hud.update({
        playerX: targetX,
        playerZ: targetZ,
        playerYaw: targetYaw,
        carX: vehicle.x,
        carZ: vehicle.z,
        isDriving,
        speed: targetSpeed,
        nitro: vehicle.nitro,
        cash,
        wantedLevel: ai.wantedLevel,
        collectedCount: collectedIds.size,
        totalCollectibles: COLLECTIBLES.length,
        visitedCount: visitedIds.size,
        totalLandmarks: LANDMARKS.length,
        district: getDistrictAt(targetX, targetZ),
        nearbyLandmark,
        canEnterCar: Math.hypot(onFoot.x - vehicle.x, onFoot.z - vehicle.z) < 6.5,
        traffic: ai.traffic,
        visitedIds,
      });
    }

    sceneMgr.render();
  }

  requestAnimationFrame(frame);
}

bootstrap();
