#!/usr/bin/env node
/**
 * Generates platform token outputs from tokens.json:
 *   1. src/styles/tokens.css (Web / React Base UI components & Showcase)
 *   2. ../../apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/OrigamiTokens.kt (Jetpack Compose)
 *
 * Run: npm run tokens -w @kiln/design-system
 */
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const pkgRoot = join(here, '..');
const kilnRoot = join(pkgRoot, '../..');
const tokens = JSON.parse(readFileSync(join(pkgRoot, 'tokens.json'), 'utf8'));

function hexToComposeColor(hex, alphaHex = 'FF') {
  const clean = hex.replace('#', '').toUpperCase();
  if (clean.length === 8) return `Color(0x${clean})`;
  return `Color(0x${alphaHex}${clean})`;
}

// ---------------------------------------------------------------------------
// 1. Web CSS tokens (src/styles/tokens.css)
// ---------------------------------------------------------------------------
const L = tokens.themes.light;
const D = tokens.themes.dark;
const M = tokens.moods;
const MO = tokens.motion;
const R = tokens.radii;

const tokensCss = `/* AUTO-GENERATED from projects/kiln/packages/design-system/tokens.json — DO NOT EDIT DIRECTLY */
/* Run: npm run tokens -w @kiln/design-system */

:root {
  --ori-font-sans: ${tokens.typography.sans};
  --ori-font-mono: ${tokens.typography.mono};

  --ori-radius-xs: ${R.xs}px;
  --ori-radius-sm: ${R.sm}px;
  --ori-radius-md: ${R.md}px;
  --ori-radius-lg: ${R.lg}px;
  --ori-radius-xl: ${R.xl}px;
  --ori-radius-pill: ${R.pill}px;

  --ori-ease-spatial: ${MO.crisp.easeSpatial};
  --ori-ease-effects: ${MO.crisp.easeEffects};
  --ori-dur-fast: ${MO.crisp.fastMs}ms;
  --ori-dur-fold: ${MO.crisp.foldMs}ms;
  --ori-dur-unfold: ${MO.crisp.unfoldMs}ms;
  --ori-perspective: ${MO.perspectivePx}px;

  /* Studio Light — Default Monochrome */
  --ori-canvas: ${L.canvas};
  --ori-sheet-recessed: ${L.recessed};
  --ori-sheet: ${L.sheet};
  --ori-sheet-lifted: ${L.lifted};
  --ori-sheet-overlay: ${L.overlay};

  --ori-ink: ${L.ink};
  --ori-ink-secondary: ${L.inkSecondary};
  --ori-ink-muted: ${L.inkMuted};
  --ori-ink-faint: ${L.inkFaint};

  --ori-crease: ${L.crease};
  --ori-crease-strong: ${L.creaseStrong};
  --ori-edge-highlight: ${L.edgeHighlight};
  --ori-fold-shadow: ${L.foldShadow};
  --ori-fold-deep: ${L.foldDeep};
  --ori-fold-sheen: ${L.foldSheen};

  --ori-accent: ${M.mono.light.accent};
  --ori-accent-hover: ${M.mono.light.accentHover};
  --ori-accent-soft: ${M.mono.light.accentSoft};
  --ori-accent-border: ${M.mono.light.accentBorder};
  --ori-accent-ink: ${M.mono.light.accentInk};
  --ori-signal: ${M.mono.light.signal};

  --ori-ok: ${L.ok};
  --ori-bad: ${L.bad};
  --ori-warn: ${L.warn};

  --ori-shadow-sheet:
    0 1px 2px rgba(9, 9, 11, 0.03),
    0 4px 12px -4px rgba(9, 9, 11, 0.05),
    inset 0 1px 0 var(--ori-edge-highlight);
  --ori-shadow-lifted:
    0 1px 2px rgba(9, 9, 11, 0.04),
    0 12px 28px -8px rgba(9, 9, 11, 0.09),
    0 2px 6px -2px rgba(9, 9, 11, 0.04),
    inset 0 1px 0 var(--ori-edge-highlight);
  --ori-shadow-overlay:
    0 0 0 1px rgba(9, 9, 11, 0.05),
    0 20px 50px -12px rgba(9, 9, 11, 0.18),
    0 6px 16px -4px rgba(9, 9, 11, 0.08),
    inset 0 1px 0 var(--ori-edge-highlight);
  --ori-shadow-inset: inset 0 1px 2px rgba(9, 9, 11, 0.07);
  --ori-backdrop: ${L.backdrop};
}

[data-mood='cobalt'][data-theme='light'] {
  --ori-canvas: ${M.cobalt.light.canvas};
  --ori-sheet-recessed: ${M.cobalt.light.recessed};
  --ori-accent: ${M.cobalt.light.accent};
  --ori-accent-hover: ${M.cobalt.light.accentHover};
  --ori-accent-soft: ${M.cobalt.light.accentSoft};
  --ori-accent-border: ${M.cobalt.light.accentBorder};
  --ori-accent-ink: ${M.cobalt.light.accentInk};
  --ori-signal: ${M.cobalt.light.signal};
}

[data-mood='jade'][data-theme='light'] {
  --ori-canvas: ${M.jade.light.canvas};
  --ori-sheet-recessed: ${M.jade.light.recessed};
  --ori-accent: ${M.jade.light.accent};
  --ori-accent-hover: ${M.jade.light.accentHover};
  --ori-accent-soft: ${M.jade.light.accentSoft};
  --ori-accent-border: ${M.jade.light.accentBorder};
  --ori-accent-ink: ${M.jade.light.accentInk};
  --ori-signal: ${M.jade.light.signal};
}

[data-theme='dark'] {
  --ori-canvas: ${D.canvas};
  --ori-sheet-recessed: ${D.recessed};
  --ori-sheet: ${D.sheet};
  --ori-sheet-lifted: ${D.lifted};
  --ori-sheet-overlay: ${D.overlay};

  --ori-ink: ${D.ink};
  --ori-ink-secondary: ${D.inkSecondary};
  --ori-ink-muted: ${D.inkMuted};
  --ori-ink-faint: ${D.inkFaint};

  --ori-crease: ${D.crease};
  --ori-crease-strong: ${D.creaseStrong};
  --ori-edge-highlight: ${D.edgeHighlight};
  --ori-fold-shadow: ${D.foldShadow};
  --ori-fold-deep: ${D.foldDeep};
  --ori-fold-sheen: ${D.foldSheen};

  --ori-accent: ${M.mono.dark.accent};
  --ori-accent-hover: ${M.mono.dark.accentHover};
  --ori-accent-soft: ${M.mono.dark.accentSoft};
  --ori-accent-border: ${M.mono.dark.accentBorder};
  --ori-accent-ink: ${M.mono.dark.accentInk};
  --ori-signal: ${M.mono.dark.signal};

  --ori-ok: ${D.ok};
  --ori-bad: ${D.bad};
  --ori-warn: ${D.warn};

  --ori-shadow-sheet:
    0 1px 2px rgba(0, 0, 0, 0.4),
    0 6px 18px -6px rgba(0, 0, 0, 0.55),
    inset 0 1px 0 var(--ori-edge-highlight);
  --ori-shadow-lifted:
    0 2px 4px rgba(0, 0, 0, 0.45),
    0 16px 36px -10px rgba(0, 0, 0, 0.72),
    inset 0 1px 0 var(--ori-edge-highlight);
  --ori-shadow-overlay:
    0 0 0 1px rgba(255, 255, 255, 0.09),
    0 24px 60px -12px rgba(0, 0, 0, 0.85),
    inset 0 1px 0 var(--ori-edge-highlight);
  --ori-shadow-inset: inset 0 1px 3px rgba(0, 0, 0, 0.55);
  --ori-backdrop: ${D.backdrop};
}

[data-mood='cobalt'][data-theme='dark'] {
  --ori-accent: ${M.cobalt.dark.accent};
  --ori-accent-hover: ${M.cobalt.dark.accentHover};
  --ori-accent-soft: ${M.cobalt.dark.accentSoft};
  --ori-accent-border: ${M.cobalt.dark.accentBorder};
  --ori-accent-ink: ${M.cobalt.dark.accentInk};
  --ori-signal: ${M.cobalt.dark.signal};
}

[data-mood='jade'][data-theme='dark'] {
  --ori-accent: ${M.jade.dark.accent};
  --ori-accent-hover: ${M.jade.dark.accentHover};
  --ori-accent-soft: ${M.jade.dark.accentSoft};
  --ori-accent-border: ${M.jade.dark.accentBorder};
  --ori-accent-ink: ${M.jade.dark.accentInk};
  --ori-signal: ${M.jade.dark.signal};
}

[data-motion='gentle'] {
  --ori-ease-spatial: ${MO.gentle.easeSpatial};
  --ori-dur-fast: ${MO.gentle.fastMs}ms;
  --ori-dur-fold: ${MO.gentle.foldMs}ms;
  --ori-dur-unfold: ${MO.gentle.unfoldMs}ms;
}

[data-motion='reduced'] {
  --ori-dur-fast: 1ms;
  --ori-dur-fold: 1ms;
  --ori-dur-unfold: 1ms;
}

@media (prefers-reduced-motion: reduce) {
  :root {
    --ori-dur-fast: 1ms;
    --ori-dur-fold: 1ms;
    --ori-dur-unfold: 1ms;
  }
}
`;

const cssDest = join(pkgRoot, 'src/styles/tokens.css');
mkdirSync(dirname(cssDest), { recursive: true });
writeFileSync(cssDest, tokensCss);

// ---------------------------------------------------------------------------
// 2. Android Jetpack Compose tokens (OrigamiTokens.kt)
// ---------------------------------------------------------------------------
const kotlinDest = join(
  kilnRoot,
  'apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/OrigamiTokens.kt',
);

const kotlinSource = `// AUTO-GENERATED from projects/kiln/packages/design-system/tokens.json — DO NOT EDIT DIRECTLY
// Run: npm run tokens -w @kiln/design-system
package com.hejitech.kiln.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Origami's selectable contemporary color moods (shared 1:1 with @kiln/design-system). */
enum class OrigamiMood(val id: String, val label: String) {
    Mono("mono", "${M.mono.label}"),
    Cobalt("cobalt", "${M.cobalt.label}"),
    Jade("jade", "${M.jade.label}");

    companion object {
        fun of(id: String?): OrigamiMood = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: Mono
    }
}

/** Generated architectural paper tokens from @kiln/design-system/tokens.json. */
object OrigamiTokens {
    object Radii {
        val xs = ${R.xs}.dp
        val sm = ${R.sm}.dp
        val md = ${R.md}.dp
        val lg = ${R.lg}.dp
        val xl = ${R.xl}.dp
    }

    object Motion {
        const val fastMs = ${MO.crisp.fastMs}
        const val foldMs = ${MO.crisp.foldMs}
        const val unfoldMs = ${MO.crisp.unfoldMs}
        const val springDamping = ${MO.crisp.springDamping}f
        const val springStiffness = ${MO.crisp.springStiffness}f
        const val gentleFoldMs = ${MO.gentle.foldMs}
        const val gentleUnfoldMs = ${MO.gentle.unfoldMs}
    }

    object Light {
        val canvas = ${hexToComposeColor(L.canvas)}
        val recessed = ${hexToComposeColor(L.recessed)}
        val sheet = ${hexToComposeColor(L.sheet)}
        val lifted = ${hexToComposeColor(L.lifted)}
        val overlay = ${hexToComposeColor(L.overlay)}
        val ink = ${hexToComposeColor(L.ink)}
        val inkSecondary = ${hexToComposeColor(L.inkSecondary)}
        val inkMuted = ${hexToComposeColor(L.inkMuted)}
        val inkFaint = ${hexToComposeColor(L.inkFaint)}
        val crease = ${hexToComposeColor(L.creaseHex)}
        val creaseStrong = ${hexToComposeColor(L.creaseStrongHex)}
        val foldShade = ${hexToComposeColor(L.foldShadeHex)}
        val ok = ${hexToComposeColor(L.ok)}
        val bad = ${hexToComposeColor(L.bad)}
        val warn = ${hexToComposeColor(L.warn)}
    }

    object Dark {
        val canvas = ${hexToComposeColor(D.canvas)}
        val recessed = ${hexToComposeColor(D.recessed)}
        val sheet = ${hexToComposeColor(D.sheet)}
        val lifted = ${hexToComposeColor(D.lifted)}
        val overlay = ${hexToComposeColor(D.overlay)}
        val ink = ${hexToComposeColor(D.ink)}
        val inkSecondary = ${hexToComposeColor(D.inkSecondary)}
        val inkMuted = ${hexToComposeColor(D.inkMuted)}
        val inkFaint = ${hexToComposeColor(D.inkFaint)}
        val crease = ${hexToComposeColor(D.creaseHex)}
        val creaseStrong = ${hexToComposeColor(D.creaseStrongHex)}
        val foldShade = ${hexToComposeColor(D.foldShadeHex)}
        val ok = ${hexToComposeColor(D.ok)}
        val bad = ${hexToComposeColor(D.bad)}
        val warn = ${hexToComposeColor(D.warn)}
    }

    fun palette(dark: Boolean, mood: OrigamiMood = OrigamiMood.Mono): Palette {
        return if (dark) {
            val (accent, accentSoft, onAccent, signal) = when (mood) {
                OrigamiMood.Mono -> Quad(${hexToComposeColor(M.mono.dark.signal)}, ${hexToComposeColor(M.mono.dark.signal, '29')}, ${hexToComposeColor(M.mono.dark.accentInk)}, ${hexToComposeColor(M.mono.dark.signal)})
                OrigamiMood.Cobalt -> Quad(${hexToComposeColor(M.cobalt.dark.accent)}, ${hexToComposeColor(M.cobalt.dark.accent, '29')}, ${hexToComposeColor(M.cobalt.dark.accentInk)}, ${hexToComposeColor(M.cobalt.dark.signal)})
                OrigamiMood.Jade -> Quad(${hexToComposeColor(M.jade.dark.accent)}, ${hexToComposeColor(M.jade.dark.accent, '29')}, ${hexToComposeColor(M.jade.dark.accentInk)}, ${hexToComposeColor(M.jade.dark.signal)})
            }
            Palette(
                dark = true,
                mood = mood,
                bg = Dark.canvas,
                panel = Dark.sheet,
                panel2 = Dark.lifted,
                recessed = Dark.recessed,
                overlay = Dark.overlay,
                line = Dark.crease,
                lineStrong = Dark.creaseStrong,
                foldShade = Dark.foldShade,
                text = Dark.ink,
                dim = Dark.inkSecondary,
                faint = Dark.inkMuted,
                ember = accent,
                emberDim = accentSoft,
                onEmber = onAccent,
                signal = signal,
                ok = Dark.ok,
                bad = Dark.bad,
                warn = Dark.warn,
            )
        } else {
            val (bg, recessed, accent, accentSoft, onAccent, signal) = when (mood) {
                OrigamiMood.Mono -> Hex6(${hexToComposeColor(M.mono.light.canvas)}, ${hexToComposeColor(M.mono.light.recessed)}, ${hexToComposeColor(M.mono.light.signal)}, ${hexToComposeColor(M.mono.light.signal, '1F')}, ${hexToComposeColor(M.mono.light.accentInk)}, ${hexToComposeColor(M.mono.light.signal)})
                OrigamiMood.Cobalt -> Hex6(${hexToComposeColor(M.cobalt.light.canvas)}, ${hexToComposeColor(M.cobalt.light.recessed)}, ${hexToComposeColor(M.cobalt.light.accent)}, ${hexToComposeColor(M.cobalt.light.accent, '1F')}, ${hexToComposeColor(M.cobalt.light.accentInk)}, ${hexToComposeColor(M.cobalt.light.signal)})
                OrigamiMood.Jade -> Hex6(${hexToComposeColor(M.jade.light.canvas)}, ${hexToComposeColor(M.jade.light.recessed)}, ${hexToComposeColor(M.jade.light.accent)}, ${hexToComposeColor(M.jade.light.accent, '1F')}, ${hexToComposeColor(M.jade.light.accentInk)}, ${hexToComposeColor(M.jade.light.signal)})
            }
            Palette(
                dark = false,
                mood = mood,
                bg = bg,
                panel = Light.sheet,
                panel2 = recessed,
                recessed = recessed,
                overlay = Light.overlay,
                line = Light.crease,
                lineStrong = Light.creaseStrong,
                foldShade = Light.foldShade,
                text = Light.ink,
                dim = Light.inkSecondary,
                faint = Light.inkMuted,
                ember = accent,
                emberDim = accentSoft,
                onEmber = onAccent,
                signal = signal,
                ok = Light.ok,
                bad = Light.bad,
                warn = Light.warn,
            )
        }
    }

    private data class Quad(val a: Color, val b: Color, val c: Color, val d: Color)
    private data class Hex6(val a: Color, val b: Color, val c: Color, val d: Color, val e: Color, val f: Color)
}
`;

mkdirSync(dirname(kotlinDest), { recursive: true });
writeFileSync(kotlinDest, kotlinSource);
console.log('Generated:\n  - ' + cssDest + '\n  - ' + kotlinDest);
