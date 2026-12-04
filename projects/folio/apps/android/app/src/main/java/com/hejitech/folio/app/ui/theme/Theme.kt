package com.hejitech.folio.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hejitech.folio.app.AppThemeMode

// Folio's Bauhaus palette: warm paper, navy accent, coral and mustard secondary colors.
object FolioColors {
    val PaperLight = Color(0xFFF4F0E8)
    val PaperDark = Color(0xFF15161C)
    val SurfaceLight = Color(0xFFFFFFFF)
    val SurfaceDark = Color(0xFF1E2029)
    val SurfaceVariantLight = Color(0xFFE9E3D7)
    val SurfaceVariantDark = Color(0xFF282B36)
    val Navy = Color(0xFF1E2A78)
    val AccentDark = Color(0xFF8F9BFF)
    val Coral = Color(0xFFF25C3B)
    val Mustard = Color(0xFFF2B630)
    val MustardInkLight = Color(0xFFB07A00)
    val Green = Color(0xFF238636)
    val GreenDark = Color(0xFF3FB950)
    val DiffAddBgLight = Color(0xFFE6FFEC)
    val DiffAddBgDark = Color(0xFF163322)
    val DiffDelBgLight = Color(0xFFFFEBE9)
    val DiffDelBgDark = Color(0xFF3A1B1D)
}

private val LightColors = lightColorScheme(
    primary = FolioColors.Navy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF),
    onPrimaryContainer = FolioColors.Navy,
    secondary = FolioColors.Coral,
    onSecondary = Color.White,
    tertiary = FolioColors.MustardInkLight,
    background = FolioColors.PaperLight,
    onBackground = Color(0xFF1A1B22),
    surface = FolioColors.SurfaceLight,
    onSurface = Color(0xFF1A1B22),
    surfaceVariant = FolioColors.SurfaceVariantLight,
    onSurfaceVariant = Color(0xFF535565),
    outline = Color(0xFFD0C9BC),
    error = Color(0xFFBA1A1A)
)

private val DarkColors = darkColorScheme(
    primary = FolioColors.AccentDark,
    onPrimary = Color(0xFF0E1438),
    primaryContainer = Color(0xFF263063),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = FolioColors.Coral,
    onSecondary = Color.White,
    tertiary = FolioColors.Mustard,
    background = FolioColors.PaperDark,
    onBackground = Color(0xFFF2F2F7),
    surface = FolioColors.SurfaceDark,
    onSurface = Color(0xFFF2F2F7),
    surfaceVariant = FolioColors.SurfaceVariantDark,
    onSurfaceVariant = Color(0xFFA0A4B8),
    outline = Color(0xFF343848),
    error = Color(0xFFFF6B6B)
)

@Composable
fun FolioTheme(
    mode: AppThemeMode = AppThemeMode.DEVICE,
    content: @Composable () -> Unit
) {
    val dark = when (mode) {
        AppThemeMode.DEVICE -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content
    )
}

/** Folio's Bauhaus "F" mark: navy bar, coral quarter circle, mustard dot on warm paper. */
@Composable
fun FolioMark(size: Dp = 72.dp, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF212538) else Color(0xFFF2EDE4)
    val barColor = if (dark) Color(0xFF7D8CFF) else FolioColors.Navy
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(color = bg, cornerRadius = CornerRadius(w * 0.22f, w * 0.22f))
        drawRoundRect(
            color = barColor,
            topLeft = Offset(w * 0.29f, h * 0.22f),
            size = Size(w * 0.16f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.02f, w * 0.02f)
        )
        val qx = w * 0.45f
        val qy = h * 0.22f
        val qr = w * 0.24f
        val quarter = Path().apply {
            moveTo(qx, qy + qr)
            lineTo(qx, qy)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(qx - qr, qy, qx + qr, qy + qr * 2f),
                startAngleDegrees = -90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            close()
        }
        drawPath(quarter, color = FolioColors.Coral)
        drawCircle(
            color = FolioColors.Mustard,
            radius = w * 0.082f,
            center = Offset(w * 0.55f, h * 0.60f)
        )
    }
}
