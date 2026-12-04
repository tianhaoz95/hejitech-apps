package com.hejitech.folio.wear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Folio's Bauhaus palette adapted for Wear OS OLED displays. */
object WatchPalette {
    val Accent = Color(0xFF8F9BFF)
    val Coral = Color(0xFFF25C3B)
    val Mustard = Color(0xFFF2B630)
    val Green = Color(0xFF30D158)
    val Card = Color(0xFF181A22)
    val CardHighlight = Color(0xFF212538)
    val SubtleText = Color(0xFFA2A6B8)
}

/** Compact Bauhaus "F" mark for the Wear OS signed-out and empty screens. */
@Composable
fun FolioWatchMark(size: Dp = 36.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(color = WatchPalette.CardHighlight, cornerRadius = CornerRadius(w * 0.25f, w * 0.25f))
        drawRoundRect(
            color = WatchPalette.Accent,
            topLeft = Offset(w * 0.22f, h * 0.19f),
            size = Size(w * 0.18f, h * 0.62f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
        )
        val qx = w * 0.46f
        val qy = h * 0.19f
        val qr = w * 0.32f
        val quarter = Path().apply {
            moveTo(qx, qy)
            lineTo(qx + qr, qy)
            arcTo(
                rect = Rect(qx - qr, qy - qr, qx + qr, qy + qr),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            close()
        }
        drawPath(quarter, color = WatchPalette.Coral)
        drawCircle(
            color = WatchPalette.Mustard,
            radius = w * 0.115f,
            center = Offset(w * 0.60f, h * 0.68f)
        )
    }
}
