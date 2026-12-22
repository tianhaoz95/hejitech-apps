# Viceport

Three.js 3D interactive personal portfolio for Tianhao Zhou (HEJI TECH LLC), inspired by GTA6 / Vice City. Static site served from Cloudflare Workers (`BACKEND=none`, no database).

## Commands (from repo root)

```sh
npm run dev:viceport             # Vite dev server on http://127.0.0.1:3015
npm run typecheck:viceport       # tsc --noEmit for app + Worker
npm run test:viceport            # Vitest unit tests (services/web/test/)
npm run build:viceport           # Typecheck + Vite production build
npm run deploy -w @viceport/web  # Build + wrangler deploy --env production
```

## Architecture

Everything lives in `services/web/` (`@viceport/web`):

- `src/data/portfolio.ts` — Owner bio, engineering principles, featured HEJI products, tech stack, and timeline. (Never reference other monorepo paths like `projects/<other>/`; use public URLs only so `scripts/check_isolation.mjs` stays green.)
- `src/data/worldConfig.ts` — Island dimensions, road centerlines, 4 city quadrants, buildings, billboards, 12 mission landmarks, 3 stunt ramps, 8 collectibles, and traffic loops.
- `src/world/` — Three.js rendering (`sceneManager.ts` with `UnrealBloomPass` & 4 time-of-day skies, `islandBuilder.ts` ocean shader & roads, `cityBuilder.ts` buildings/palms/billboards/rings, `vehicleMesh.ts`, `characterMesh.ts`).
- `src/sim/` — Pure simulation modules with zero DOM/Three.js coupling (`physics.ts`, `cityAI.ts`) so Vitest tests run directly in Node, plus `audio.ts` (procedural Web Audio synthwave radio & SFX).
- `src/ui/` — GTA HUD + live canvas mini-map (`hud.ts`), in-game fast-travel smartphone (`phone.ts`), and Landmark + Classic 2D Portfolio overlays (`modals.ts`).
- `src/worker/index.ts` — Minimal Cloudflare Worker serving Vite static assets + `/api/health`.

## Decisions & Pitfalls

- **Zero external 3D/audio assets:** All geometry, billboard textures, sky/ocean shaders, and synthwave/lo-fi radio tracks are generated procedurally in code so the entire portfolio loads fast with zero broken CDN links or copyright issues.
- **Coordinate convention:** Forward is `(-sin(yaw), 0, -cos(yaw))`, matching Three.js `rotation.y = yaw`. Turning left increases `yaw`.
- **Recruiter ergonomics:** Always keep the 1-click **Classic View** (`Tab` / top-left HUD / splash screen) and Smartphone Fast Travel (`P`) prominent so visitors who don't want to drive can read everything immediately.

## Releasing

Cut releases with `scripts/cut_release.sh viceport` (`release.env` bumps `services/web/package.json` and tags `viceport-v<version>`). Cloudflare Workers deploys on push.
