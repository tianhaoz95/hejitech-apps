package com.hejitech.kiln.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

object K {
    val bg = Color(0xFF0E0F11)
    val panel = Color(0xFF16181B)
    val panel2 = Color(0xFF1D2024)
    val line = Color(0xFF2A2E33)
    val text = Color(0xFFE7E5E1)
    val dim = Color(0xFF8C9096)
    val faint = Color(0xFF5D6166)
    val ember = Color(0xFFE8743B)
    val emberDim = Color(0x33E8743B)
    val ok = Color(0xFF6CC28A)
    val bad = Color(0xFFE5675F)
    val warn = Color(0xFFE6B450)
    val mono = FontFamily.Monospace
    val monoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color(0xFF8C9096))
}

@Composable
fun KilnTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = K.ember, onPrimary = Color.Black, background = K.bg, surface = K.panel,
            onSurface = K.text, onBackground = K.text, surfaceVariant = K.panel2, outline = K.line,
            secondary = K.dim, error = K.bad,
        ),
        content = content,
    )
}
