package com.hejitech.kiln.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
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

/**
 * One set of colors: the "paper" look of the Origami paper boat (name review winner 11): white or navy
 * paper on a sky ground, a coral accent. `ember` is the accent (coral; the name is from the Kiln days).
 */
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
            bg = Color(0xFF0F1A30), panel = Color(0xFF1B2A47), panel2 = Color(0xFF22324F), line = Color(0xFF2E3F60),
            text = Color(0xFFEAF0F7), dim = Color(0xFF8FA0B8), faint = Color(0xFF5E6F88),
            ember = Color(0xFFF2735A), emberDim = Color(0x33F2735A), onEmber = Color(0xFF1B1210),
            ok = Color(0xFF6CC28A), bad = Color(0xFFE5675F), warn = Color(0xFFE6B450),
        )
        val Light = Palette(
            dark = false,
            bg = Color(0xFFEAF2FA), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFDDE9F5), line = Color(0xFFCBDAEA),
            text = Color(0xFF1B2638), dim = Color(0xFF5A6A80), faint = Color(0xFF93A2B5),
            ember = Color(0xFFD9543E), emberDim = Color(0x26D9543E), onEmber = Color.White,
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
fun KilnTheme(mode: ThemeMode, onPalette: (Palette) -> Unit = {}, scaled: Boolean = true, content: @Composable () -> Unit) {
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
    // Settings → Look → Size: the whole shell drawn larger or smaller (the keyboard keeps its own size).
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.remember { UiScale.load(ctx) }
    val scale by UiScale.value.collectAsState()
    val base = androidx.compose.ui.platform.LocalDensity.current
    if (!scaled || scale == 1f) MaterialTheme(colorScheme = scheme, content = content)
    else androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density * scale, base.fontScale),
    ) { MaterialTheme(colorScheme = scheme, content = content) }
}

/**
 * Clear status and navigation bars in the palette's ink, as Home has them (#117): without it,
 * Android's three-button bar draws its own white scrim under every other Origami screen.
 */
@Composable
fun ClearSystemBars(activity: androidx.activity.ComponentActivity) {
    val dark = K.palette.dark
    androidx.compose.runtime.LaunchedEffect(dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) androidx.activity.SystemBarStyle.dark(clear) else androidx.activity.SystemBarStyle.light(clear, clear)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}
