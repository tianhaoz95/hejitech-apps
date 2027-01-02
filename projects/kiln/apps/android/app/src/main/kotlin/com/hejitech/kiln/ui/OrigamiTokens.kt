// AUTO-GENERATED from projects/kiln/packages/design-system/tokens.json — DO NOT EDIT DIRECTLY
// Run: npm run tokens -w @kiln/design-system
package com.hejitech.kiln.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Origami's selectable contemporary color moods (shared 1:1 with @kiln/design-system). */
enum class OrigamiMood(val id: String, val label: String) {
    Mono("mono", "Monochrome"),
    Cobalt("cobalt", "Cobalt"),
    Jade("jade", "Jade");

    companion object {
        fun of(id: String?): OrigamiMood = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: Mono
    }
}

/** Generated architectural paper tokens from @kiln/design-system/tokens.json. */
object OrigamiTokens {
    object Radii {
        val xs = 6.dp
        val sm = 8.dp
        val md = 12.dp
        val lg = 16.dp
        val xl = 22.dp
    }

    object Motion {
        const val fastMs = 170
        const val foldMs = 360
        const val unfoldMs = 440
        const val springDamping = 0.84f
        const val springStiffness = 420f
        const val gentleFoldMs = 540
        const val gentleUnfoldMs = 640
    }

    object Light {
        val canvas = Color(0xFFF5F5F7)
        val recessed = Color(0xFFEDEDF0)
        val sheet = Color(0xFFFFFFFF)
        val lifted = Color(0xFFFFFFFF)
        val overlay = Color(0xFFFFFFFF)
        val ink = Color(0xFF09090B)
        val inkSecondary = Color(0xFF52525B)
        val inkMuted = Color(0xFF71717A)
        val inkFaint = Color(0xFFA1A1AA)
        val crease = Color(0xFFE4E4E7)
        val creaseStrong = Color(0xFFD4D4D8)
        val foldShade = Color(0xFFDFDFE4)
        val ok = Color(0xFF16A34A)
        val bad = Color(0xFFDC2626)
        val warn = Color(0xFFD97706)
    }

    object Dark {
        val canvas = Color(0xFF09090B)
        val recessed = Color(0xFF111114)
        val sheet = Color(0xFF141418)
        val lifted = Color(0xFF1B1B20)
        val overlay = Color(0xFF202026)
        val ink = Color(0xFFFAFAFA)
        val inkSecondary = Color(0xFFA1A1AA)
        val inkMuted = Color(0xFF71717A)
        val inkFaint = Color(0xFF52525B)
        val crease = Color(0xFF27272D)
        val creaseStrong = Color(0xFF36363F)
        val foldShade = Color(0xFF040406)
        val ok = Color(0xFF4ADE80)
        val bad = Color(0xFFF87171)
        val warn = Color(0xFFFBBF24)
    }

    fun palette(dark: Boolean, mood: OrigamiMood = OrigamiMood.Mono): Palette {
        return if (dark) {
            val (accent, accentSoft, onAccent, signal) = when (mood) {
                OrigamiMood.Mono -> Quad(Color(0xFFFF5B3D), Color(0x29FF5B3D), Color(0xFF09090B), Color(0xFFFF5B3D))
                OrigamiMood.Cobalt -> Quad(Color(0xFF3B82F6), Color(0x293B82F6), Color(0xFFFFFFFF), Color(0xFF60A5FA))
                OrigamiMood.Jade -> Quad(Color(0xFF14B8A6), Color(0x2914B8A6), Color(0xFF042F2E), Color(0xFF2DD4BF))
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
                OrigamiMood.Mono -> Hex6(Color(0xFFF5F5F7), Color(0xFFEDEDF0), Color(0xFFFF4526), Color(0x1FFF4526), Color(0xFFFFFFFF), Color(0xFFFF4526))
                OrigamiMood.Cobalt -> Hex6(Color(0xFFF4F6FA), Color(0xFFEAEDF4), Color(0xFF2563EB), Color(0x1F2563EB), Color(0xFFFFFFFF), Color(0xFF2563EB))
                OrigamiMood.Jade -> Hex6(Color(0xFFF4F6F5), Color(0xFFEAEEEC), Color(0xFF0F766E), Color(0x1F0F766E), Color(0xFFFFFFFF), Color(0xFF0D9488))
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
