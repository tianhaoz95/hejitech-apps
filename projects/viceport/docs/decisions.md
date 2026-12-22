# Viceport Design Decisions

1. **Static site (`BACKEND=none`):** A personal portfolio needs zero accounts or database. Serving Vite-built static assets from a single Cloudflare Worker keeps latency low and isolation clean.
2. **Procedural 3D & Web Audio:** Rather than shipping tens of megabytes of third-party `.glb` models or copyrighted MP3s, the island, Vice sports coupe, art-deco buildings, neon billboards, and synthwave radio are synthesized in TypeScript + Three.js + Web Audio API.
3. **Pure simulation layer (`src/sim/physics.ts`, `src/sim/cityAI.ts`):** Physics, ramp jumps, AABB collisions, and traffic AI are kept independent of Three.js and the DOM so they are fast, deterministic, and unit-tested with Vitest.
4. **Always-available Classic View:** 3D exploration is memorable, while hiring managers and mobile visitors often want instant scannability. Both the title screen and live HUD offer 1-click access to the full HTML portfolio.
