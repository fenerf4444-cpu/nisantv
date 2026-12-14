package com.example.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.ui.theme.LocalNeumorphicPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-visibility Android TV / D-Pad cursor glow & crisp double-ring highlight.
 * Zero-overhead fast path when unfocused (no per-card animation coroutine allocation on touch devices).
 */
fun Modifier.tvFocusGlow(
    isFocused: Boolean,
    cornerRadius: Dp = 10.dp,
    focusedScale: Float = 1.06f,
    borderWidth: Dp = 2.5.dp,
    glowColorPrimary: Color = Color.Unspecified,
    glowColorSecondary: Color = Color.Unspecified
): Modifier = if (!isFocused) {
    this
} else {
    composed {
        val palette = LocalNeumorphicPalette.current
        val primaryColor = if (glowColorPrimary == Color.Unspecified) palette.focusRingPrimary else glowColorPrimary
        val secondaryColor = if (glowColorSecondary == Color.Unspecified) palette.focusRingSecondary else glowColorSecondary

        val scaleAnim = remember { Animatable(1f) }
        LaunchedEffect(focusedScale) {
            scaleAnim.animateTo(
                targetValue = focusedScale,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 540f)
            )
        }

        val infiniteTransition = rememberInfiniteTransition(label = "TvFocusGlow")
        val pulseAlpha by infiniteTransition.animateFloat(
            initialValue = 0.55f,
            targetValue = 0.96f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 780, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "TvFocusPulse"
        )
        val shimmerPhase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "TvFocusShimmer"
        )

        this
            .zIndex(14f)
            .graphicsLayer {
                scaleX = scaleAnim.value
                scaleY = scaleAnim.value
            }
            .drawWithContent {
                drawContent()
                val radiusPx = cornerRadius.toPx()
                val strokePx = borderWidth.toPx().coerceAtLeast(2.dp.toPx())
                val outerStrokePx = (borderWidth + 4.dp).toPx()
                val outset = 1.8.dp.toPx()

                drawRoundRect(
                    color = primaryColor.copy(alpha = if (palette.isDark) 0.14f else 0.12f),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )

                drawRoundRect(
                    color = primaryColor.copy(alpha = pulseAlpha * if (palette.isDark) 0.44f else 0.34f),
                    topLeft = Offset(-outset, -outset),
                    size = Size(size.width + outset * 2f, size.height + outset * 2f),
                    cornerRadius = CornerRadius(radiusPx + outset, radiusPx + outset),
                    style = Stroke(width = outerStrokePx)
                )

                val dx = cos(shimmerPhase) * (size.width * 0.65f)
                val dy = sin(shimmerPhase) * (size.height * 0.65f)
                val midColor = Color.White.copy(alpha = 0.96f)
                val shimmerBrush = Brush.linearGradient(
                    colors = listOf(
                        primaryColor,
                        midColor,
                        secondaryColor,
                        primaryColor
                    ),
                    start = Offset(center.x - dx, center.y - dy),
                    end = Offset(center.x + dx, center.y + dy)
                )

                drawRoundRect(
                    brush = shimmerBrush,
                    topLeft = Offset(-outset * 0.25f, -outset * 0.25f),
                    size = Size(size.width + outset * 0.5f, size.height + outset * 0.5f),
                    cornerRadius = CornerRadius(radiusPx + 1.5f, radiusPx + 1.5f),
                    style = Stroke(width = strokePx)
                )
            }
    }
}
