# `@kiln/design-system` (Origami Design System)

Owned design system for **Origami** (`projects/kiln`), spanning all three surfaces from one source of truth (`tokens.json`):

1. **Web / React Components (`src/`)** — Owned, styled Origami wrappers over headless `@base-ui/react` primitives + 3D crease folding motion (`OrigamiBifoldCard`, `OrigamiFlipCard`, `OrigamiFanDeck`, `OrigamiDialog.SideContent`, etc.).
2. **Android Jetpack Compose (`OrigamiTokens.kt`)** — Generated Kotlin tokens (`OrigamiMood`, `OrigamiTokens.Light/Dark`, radii, motion specs) powering `Theme.kt` and `OrigamiMotion.kt`.
3. **Plugin Web UI Kit & Website** — Same architectural paper palette (`#F5F5F7` / `#FFFFFF` Studio Light, `#09090B` / `#141418` Obsidian Dark, Monochrome / Cobalt / Jade moods) shared by `assets/kit/origami.css` and `projects/kiln/site/`.

## Commands

```sh
npm run tokens -w @kiln/design-system          # Regenerate tokens.css + Android OrigamiTokens.kt
npm run typecheck -w @kiln/design-system       # TypeScript check
npm run build:showcase -w @kiln/design-system  # Build static GitHub Pages showcase to dist-showcase/
npm run dev -w @kiln/design-system             # Interactive local showcase dev server
```
