package com.hejitech.kiln.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer

/** Spatial spring matching @kiln/design-system/tokens.json (fold angles, sheets, switches). */
fun <T> origamiSpatialSpring() = spring<T>(
    dampingRatio = OrigamiTokens.Motion.springDamping,
    stiffness = OrigamiTokens.Motion.springStiffness,
)

/** Critically damped effects tween for crease shadow opacity & color transitions (zero overshoot). */
fun <T> origamiEffectsTween(ms: Int = OrigamiTokens.Motion.fastMs) = tween<T>(
    durationMillis = ms,
    easing = FastOutSlowInEasing,
)

/**
 * Pleated 3D top-hinged paper unfold for expandable sections (Agent tool details, thoughts, cards).
 * Pairs a spatial rotateX(-42° → 0°) hinge with a critically damped directional crease shadow.
 */
@Composable
fun OrigamiUnfoldSection(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = origamiSpatialSpring(),
        label = "origami-unfold",
    )
    val shadeAlpha by animateFloatAsState(
        targetValue = if (visible) 0f else 0.45f,
        animationSpec = origamiEffectsTween(OrigamiTokens.Motion.foldMs),
        label = "origami-crease-shade",
    )
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(
            animationSpec = origamiSpatialSpring(),
            expandFrom = Alignment.Top,
        ) + fadeIn(origamiEffectsTween()),
        exit = shrinkVertically(
            animationSpec = origamiSpatialSpring(),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(origamiEffectsTween(130)),
    ) {
        val pc = progress.coerceIn(0f, 1f)
        Box(
            Modifier
                .graphicsLayer {
                    rotationX = -38f * (1f - pc)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    cameraDistance = 14f * density
                }
                .drawWithContent {
                    drawContent()
                    if (shadeAlpha > 0.01f) {
                        drawRect(
                            Brush.verticalGradient(
                                0f to K.foldShade.copy(alpha = shadeAlpha),
                                0.65f to Color.Transparent,
                            ),
                        )
                    }
                },
        ) {
            content()
        }
    }
}

/**
 * Bottom-hinged 3D paper sheet entrance for modal sheets (ApprovalSheet, GlassSheet).
 * Unfolds smoothly into place along its top crease with camera perspective.
 */
@Composable
fun OrigamiSheetUnfold(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var mounted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { mounted = true }
    val p by animateFloatAsState(
        targetValue = if (mounted) 1f else 0f,
        animationSpec = origamiSpatialSpring(),
        label = "origami-sheet-unfold",
    )
    val alpha by animateFloatAsState(
        targetValue = if (mounted) 1f else 0f,
        animationSpec = origamiEffectsTween(OrigamiTokens.Motion.fastMs),
        label = "origami-sheet-alpha",
    )
    val pc = p.coerceIn(0f, 1f)
    Box(
        modifier.graphicsLayer {
            this.alpha = alpha
            rotationX = 14f * (1f - pc)
            translationY = 36f * (1f - pc)
            transformOrigin = TransformOrigin(0.5f, 1f)
            cameraDistance = 16f * density
        },
    ) {
        content()
    }
}

/**
 * Subtle Origami sheet-turn screen transition between Home and shell screens (Settings, Plugins, Activity).
 */
@Composable
fun <S> OrigamiScreenFold(
    targetState: S,
    modifier: Modifier = Modifier,
    content: @Composable (S) -> Unit,
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            ContentTransform(
                targetContentEnter = fadeIn(origamiEffectsTween(200)),
                initialContentExit = fadeOut(origamiEffectsTween(150)),
            )
        },
        label = "origami-screen",
    ) { state ->
        var entered by remember(state) { mutableStateOf(false) }
        LaunchedEffect(state) { entered = true }
        val p by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = origamiSpatialSpring(),
            label = "origami-screen-angle",
        )
        val pc = p.coerceIn(0f, 1f)
        Box(
            Modifier.graphicsLayer {
                rotationX = -6f * (1f - pc)
                scaleX = 0.988f + 0.012f * pc
                scaleY = 0.988f + 0.012f * pc
                transformOrigin = TransformOrigin(0.5f, 0f)
                cameraDistance = 18f * density
            },
        ) {
            content(state)
        }
    }
}
