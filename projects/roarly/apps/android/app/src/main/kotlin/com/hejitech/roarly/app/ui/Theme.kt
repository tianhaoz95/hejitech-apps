package com.hejitech.roarly.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Roarly's look: a storybook at night. Deep indigo sky, a warm lantern glow, serif type.
 */
object RoarlyTheme {
    val Sky = Color(0xFF121233)
    val SkyDeep = Color(0xFF08081C)
    val Lantern = Color(0xFFFFC757)
    val Ember = Color(0xFFFA854D)
    val Moon = Color(0xFFEDE8D9)
    val Ink = Color(0xFFB3B3D9)
    val Card = Color.White.copy(alpha = 0.07f)
    val CardStroke = Color.White.copy(alpha = 0.10f)

    fun title(size: TextUnit = 28.sp) = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = size,
        lineHeight = size * 1.2f,
    )

    fun body(size: TextUnit = 17.sp) = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = size,
        lineHeight = size * 1.35f,
    )

    fun label(size: TextUnit = 15.sp) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = size,
        lineHeight = size * 1.2f,
    )
}

private val RoarlyColorScheme = darkColorScheme(
    primary = RoarlyTheme.Lantern,
    onPrimary = RoarlyTheme.SkyDeep,
    secondary = RoarlyTheme.Ember,
    background = RoarlyTheme.SkyDeep,
    surface = RoarlyTheme.Sky,
    onBackground = RoarlyTheme.Moon,
    onSurface = RoarlyTheme.Moon,
)

@Composable
fun RoarlyAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RoarlyColorScheme, content = content)
}

private data class Star(val xFrac: Float, val yFrac: Float, val radius: Float, val alpha: Float)

@Composable
fun NightSky(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val stars = remember {
        var state = 7UL * 6364136223846793005UL + 1442695040888963407UL
        fun next(): Float {
            state = state * 6364136223846793005UL + 1442695040888963407UL
            return ((state shr 33) % 10_000UL).toFloat() / 10_000f
        }
        List(70) {
            Star(
                xFrac = next(),
                yFrac = next() * 0.75f,
                radius = 1.2f + next() * 2.8f,
                alpha = 0.15f + next() * 0.45f,
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(RoarlyTheme.Sky, RoarlyTheme.SkyDeep))),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (s in stars) {
                drawCircle(
                    color = Color.White.copy(alpha = s.alpha),
                    radius = s.radius,
                    center = Offset(s.xFrac * size.width, s.yFrac * size.height),
                )
            }
        }
        content()
    }
}

@Composable
fun StoryCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = RoarlyTheme.Card,
    borderColor: Color = RoarlyTheme.CardStroke,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, borderColor, shape)
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun LanternButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = RoarlyTheme.Lantern,
            contentColor = RoarlyTheme.SkyDeep,
            disabledContainerColor = RoarlyTheme.Lantern.copy(alpha = 0.4f),
            disabledContentColor = RoarlyTheme.SkyDeep.copy(alpha = 0.6f),
        ),
        contentPadding = PaddingValues(vertical = 15.dp, horizontal = 24.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(text, style = RoarlyTheme.label(17.sp))
    }
}
