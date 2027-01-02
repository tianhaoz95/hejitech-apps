package com.hejitech.kiln.ui

import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

/** The person's choice in Settings → Look. */
enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/**
 * Origami's architectural paper palette (generated from @kiln/design-system/tokens.json):
 * pristine studio-white cardstock in light mode, matte obsidian layers in dark mode,
 * crisp 1 dp hairlines, and selectable moods (Monochrome, Cobalt, Jade).
 * `ember` is the primary interactive accent (kept by name for source compatibility across the shell).
 */
data class Palette(
    val dark: Boolean,
    val mood: OrigamiMood = OrigamiMood.Mono,
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val recessed: Color,
    val overlay: Color,
    val line: Color,
    val lineStrong: Color,
    val foldShade: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val ember: Color,
    val emberDim: Color,
    val onEmber: Color,
    val signal: Color,
    val ok: Color,
    val bad: Color,
    val warn: Color,
) {
    companion object {
        val Dark: Palette = OrigamiTokens.palette(dark = true, mood = OrigamiMood.Mono)
        val Light: Palette = OrigamiTokens.palette(dark = false, mood = OrigamiMood.Mono)
        fun of(dark: Boolean, mood: OrigamiMood): Palette = OrigamiTokens.palette(dark, mood)
    }
}

/**
 * Origami's live colors, read from the active palette. Snapshot state ensures every composable
 * reading `K.…` recomposes immediately when Light/Dark or Mood changes.
 */
object K {
    var palette by mutableStateOf(Palette.Dark)
        internal set
    val bg get() = palette.bg
    val panel get() = palette.panel
    val panel2 get() = palette.panel2
    val recessed get() = palette.recessed
    val overlay get() = palette.overlay
    val line get() = palette.line
    val lineStrong get() = palette.lineStrong
    val foldShade get() = palette.foldShade
    val text get() = palette.text
    val dim get() = palette.dim
    val faint get() = palette.faint
    val ember get() = palette.ember
    val emberDim get() = palette.emberDim
    val onEmber get() = palette.onEmber
    val signal get() = palette.signal
    val mood get() = palette.mood
    val ok get() = palette.ok
    val bad get() = palette.bad
    val warn get() = palette.warn
    val scrim get() = if (palette.dark) Color(0xA6000000) else Color(0x4709090B)
    val mono = FontFamily.Monospace
    val monoSmall get() = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = palette.dim)
}

@Composable
fun KilnTheme(
    mode: ThemeMode,
    mood: OrigamiMood = OrigamiMood.Mono,
    onPalette: (Palette) -> Unit = {},
    scaled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val p = Palette.of(dark, mood)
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
