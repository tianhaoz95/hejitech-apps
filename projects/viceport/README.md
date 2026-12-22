# Viceport

A GTA6 / Vice City-inspired Three.js 3D interactive personal portfolio for **Tianhao Zhou (HEJI TECH LLC)** — featuring a drivable neon coastal island, on-foot exploration, stunt ramps, AI traffic & Vice Patrol, procedural Web Audio synthwave radio, an in-game fast-travel smartphone, and a 1-click **Classic Portfolio (2D)** recruiter view.

## Features

- **Viceport 3D Island (Three.js + UnrealBloomPass):** Animated ocean shader, golden Miami Beach, Ocean Drive boardwalk, instanced palm trees, art-deco pastel hotels, neon-ribbed skyscrapers, 3D billboards, and 4 live time-of-day skies (Miami Sunset, Neon Night, Leonida Noon, Pastel Dawn).
- **Arcade Driving & On-Foot Mode:** Drive a neon-underglow 80s Vice sports coupe with nitro boost (`Shift`), handbrake drift (`Space`), stunt ramps with air-time bonuses, and seamless car exit/enter (`F`) to explore on foot.
- **Living City:** Road-loop AI traffic, strolling boardwalk pedestrians, 8 collectible Golden MCP Chips, and a 1–5 star Wanted/Vibe system with a pursuing Vice Patrol cruiser.
- **Procedural Web Audio:** Zero-asset Web Audio synthesizer powering *VICE FM 98.6* (80s Outrun synthwave), *LEONIDA LO-FI* (sunset chill), dynamic engine hum, car horn (`H`), and stunt/collectible chimes.
- **Portfolio-First UX:** 12 glowing mission rings covering Tianhao's bio, flagship HEJI apps, tech stack, journey, and Bayfront contact payphone — plus an in-game fast-travel smartphone (`P`) and 1-click **Classic View** (`Tab`) with semantic HTML.

## Commands (from repo root)

```sh
npm run dev:viceport         # Vite dev server on http://127.0.0.1:3015
npm run typecheck:viceport   # TypeScript check (web + Cloudflare Worker)
npm run test:viceport        # Vitest unit tests (physics, world config, city AI)
npm run build:viceport       # Production build (dist/)
npm run deploy -w @viceport/web  # Deploy to Cloudflare Workers
```
