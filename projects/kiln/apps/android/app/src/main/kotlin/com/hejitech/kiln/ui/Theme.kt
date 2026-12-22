package com.hejitech.kiln.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

/** The person's choice in Settings → Appearance. */
enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/** One set of Kiln's colors. `onEmber` is the text drawn on the ember accent. */
data class Palette(
    val dark: Boolean,
    val bg: Color, val panel: Color, val panel2: Color, val line: Color,
    val text: Color, val dim: Color, val faint: Color,
    val ember: Color, val emberDim: Color, val onEmber: Color,
    val ok: Color, val bad: Color, val warn: Color,
) {
    companion object {
        val Dark = Palette(
            dark = true,
            bg = Color(0xFF0E0F11), panel = Color(0xFF16181B), panel2 = Color(0xFF1D2024), line = Color(0xFF2A2E33),
            text = Color(0xFFE7E5E1), dim = Color(0xFF8C9096), faint = Color(0xFF5D6166),
            ember = Color(0xFFE8743B), emberDim = Color(0x33E8743B), onEmber = Color.Black,
            ok = Color(0xFF6CC28A), bad = Color(0xFFE5675F), warn = Color(0xFFE6B450),
        )
        val Light = Palette(
            dark = false,
            bg = Color(0xFFF6F4F0), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFECE9E3), line = Color(0xFFDDD9D2),
            text = Color(0xFF1B1C1E), dim = Color(0xFF63666B), faint = Color(0xFF9A9DA2),
            ember = Color(0xFFC9581F), emberDim = Color(0x26C9581F), onEmber = Color.White,
            ok = Color(0xFF2E8B57), bad = Color(0xFFC8423A), warn = Color(0xFFA87510),
        )
    }
}

/**
 * Kiln's colors, read from the palette in force. The palette is snapshot state, so every
 * composable that reads `K.…` redraws when the theme changes.
 */
object K {
    var palette by mutableStateOf(Palette.Dark)
        internal set
    val bg get() = palette.bg
    val panel get() = palette.panel
    val panel2 get() = palette.panel2
    val line get() = palette.line
    val text get() = palette.text
    val dim get() = palette.dim
    val faint get() = palette.faint
    val ember get() = palette.ember
    val emberDim get() = palette.emberDim
    val onEmber get() = palette.onEmber
    val ok get() = palette.ok
    val bad get() = palette.bad
    val warn get() = palette.warn
    val scrim = Color(0xB3000000)
    val mono = FontFamily.Monospace
    val monoSmall get() = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = palette.dim)
}

@Composable
fun KilnTheme(mode: ThemeMode, onPalette: (Palette) -> Unit = {}, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val p = if (dark) Palette.Dark else Palette.Light
    K.palette = p
    SideEffect { onPalette(p) }
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.ember, onPrimary = p.onEmber, background = p.bg, surface = p.panel,
            onSurface = p.text, onBackground = p.text, surfaceVariant = p.panel2, outline = p.line,
            secondary = p.dim, error = p.bad,
        )
    } else {
        lightColorScheme(
            primary = p.ember, onPrimary = p.onEmber, background = p.bg, surface = p.panel,
            onSurface = p.text, onBackground = p.text, surfaceVariant = p.panel2, outline = p.line,
            secondary = p.dim, error = p.bad,
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
