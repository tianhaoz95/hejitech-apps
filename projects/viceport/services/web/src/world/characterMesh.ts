import * as THREE from "three";

export interface CharacterHandles {
  root: THREE.Group;
  update: (
    x: number,
    y: number,
    z: number,
    yaw: number,
    speed: number,
    visible: boolean,
    elapsed: number
  ) => void;
}

export function createPlayerCharacter(): CharacterHandles {
  const root = new THREE.Group();

  const jacketMat = new THREE.MeshStandardMaterial({
    color: 0x00cad9,
    roughness: 0.42,
    metalness: 0.12,
  });
  const shirtMat = new THREE.MeshStandardMaterial({ color: 0xff4c98, roughness: 0.5 });
  const pantsMat = new THREE.MeshStandardMaterial({ color: 0xf4f2fa, roughness: 0.6 });
  const shoeMat = new THREE.MeshStandardMaterial({ color: 0x161824, roughness: 0.5 });
  const skinMat = new THREE.MeshStandardMaterial({ color: 0xf0be96, roughness: 0.55 });
  const hairMat = new THREE.MeshStandardMaterial({ color: 0x181321, roughness: 0.7 });

  // Tapered sculpted torso (Capsule)
  const torso = new THREE.Mesh(new THREE.CapsuleGeometry(0.26, 0.42, 8, 16), jacketMat);
  torso.scale.set(1.18, 1.0, 0.72);
  torso.position.y = 1.24;
  torso.castShadow = true;
  root.add(torso);

  const tee = new THREE.Mesh(new THREE.CapsuleGeometry(0.16, 0.38, 6, 12), shirtMat);
  tee.position.set(0, 1.24, -0.07);
  root.add(tee);

  // Neck + smooth head + styled hair + aviator shades
  const neck = new THREE.Mesh(new THREE.CylinderGeometry(0.08, 0.1, 0.14, 12), skinMat);
  neck.position.y = 1.66;
  root.add(neck);

  const head = new THREE.Mesh(new THREE.SphereGeometry(0.21, 18, 16), skinMat);
  head.scale.set(0.92, 1.05, 0.96);
  head.position.y = 1.86;
  head.castShadow = true;
  root.add(head);

  const hair = new THREE.Mesh(
    new THREE.SphereGeometry(0.22, 16, 12, 0, Math.PI * 2, 0, Math.PI * 0.58),
    hairMat
  );
  hair.position.set(0, 1.89, 0.02);
  root.add(hair);

  const shades = new THREE.Mesh(
    new THREE.CapsuleGeometry(0.04, 0.24, 4, 8),
    new THREE.MeshPhysicalMaterial({ color: 0x0a0a12, metalness: 0.85, roughness: 0.08, clearcoat: 1 })
  );
  shades.rotation.z = Math.PI / 2;
  shades.position.set(0, 1.88, -0.19);
  root.add(shades);

  // Smooth articulated limbs pivoted at shoulders & hips
  const armGeo = new THREE.CapsuleGeometry(0.085, 0.44, 6, 12);
  armGeo.translate(0, -0.24, 0);
  const legGeo = new THREE.CapsuleGeometry(0.1, 0.56, 6, 12);
  legGeo.translate(0, -0.34, 0);
  const shoeGeo = new THREE.CapsuleGeometry(0.08, 0.14, 4, 8);
  shoeGeo.rotateX(Math.PI / 2);

  const leftArm = new THREE.Group();
  leftArm.position.set(-0.36, 1.5, 0);
  leftArm.add(new THREE.Mesh(armGeo, jacketMat));

  const rightArm = new THREE.Group();
  rightArm.position.set(0.36, 1.5, 0);
  rightArm.add(new THREE.Mesh(armGeo, jacketMat));

  const leftLeg = new THREE.Group();
  leftLeg.position.set(-0.14, 0.86, 0);
  const lLegMesh = new THREE.Mesh(legGeo, pantsMat);
  lLegMesh.castShadow = true;
  const lShoe = new THREE.Mesh(shoeGeo, shoeMat);
  lShoe.position.set(0, -0.78, -0.05);
  leftLeg.add(lLegMesh, lShoe);

  const rightLeg = new THREE.Group();
  rightLeg.position.set(0.14, 0.86, 0);
  const rLegMesh = new THREE.Mesh(legGeo, pantsMat);
  rLegMesh.castShadow = true;
  const rShoe = new THREE.Mesh(shoeGeo, shoeMat);
  rShoe.position.set(0, -0.78, -0.05);
  rightLeg.add(rLegMesh, rShoe);

  root.add(leftArm, rightArm, leftLeg, rightLeg);

  return {
    root,
    update(x, y, z, yaw, speed, visible, elapsed) {
      root.visible = visible;
      if (!visible) return;
      root.position.set(x, y, z);
      root.rotation.y = yaw;
      const stride = Math.min(speed / 9, 1.2);
      const swing = Math.sin(elapsed * 11) * 0.6 * stride;
      leftLeg.rotation.x = swing;
      rightLeg.rotation.x = -swing;
      leftArm.rotation.x = -swing * 0.85;
      rightArm.rotation.x = swing * 0.85;
    },
  };
}

export function createPedestrianMesh(shirtColor: number): THREE.Group {
  const g = new THREE.Group();
  const torso = new THREE.Mesh(
    new THREE.CapsuleGeometry(0.22, 0.4, 6, 12),
    new THREE.MeshStandardMaterial({ color: shirtColor, roughness: 0.55 })
  );
  torso.scale.set(1.1, 1, 0.75);
  torso.position.y = 1.18;
  torso.castShadow = true;
  g.add(torso);

  const head = new THREE.Mesh(
    new THREE.SphereGeometry(0.18, 12, 12),
    new THREE.MeshStandardMaterial({ color: 0xecc09a, roughness: 0.6 })
  );
  head.position.y = 1.72;
  g.add(head);

  const legMat = new THREE.MeshStandardMaterial({ color: 0x262a40, roughness: 0.75 });
  const legGeo = new THREE.CapsuleGeometry(0.085, 0.54, 6, 10);
  for (const lx of [-0.11, 0.11]) {
    const leg = new THREE.Mesh(legGeo, legMat);
    leg.position.set(lx, 0.42, 0);
    g.add(leg);
  }

  return g;
}
