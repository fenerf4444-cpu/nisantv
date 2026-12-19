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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.focusRequester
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
 * High-visibility Android TV / D-pad focus ring.
 *
 * Performance notes (low-end TV boxes): the modifier chain keeps the same shape whether or not
 * the item is focused (adding/removing modifiers on focus change re-created the following nodes
 * and could make focus jump), and the ring is static: the previous infinite pulse + shimmer
 * animation redrew the screen every frame for as long as anything was focused, which on a TV is
 * always, and competed with video decoding.
 */
fun Modifier.tvFocusGlow(
    isFocused: Boolean,
    cornerRadius: Dp = 10.dp,
    focusedScale: Float = 1.06f,
    borderWidth: Dp = 2.5.dp,
    glowColorPrimary: Color = Color.Unspecified,
    glowColorSecondary: Color = Color.Unspecified
): Modifier = composed {
    val palette = LocalNeumorphicPalette.current
    val primaryColor = if (glowColorPrimary == Color.Unspecified) palette.focusRingPrimary else glowColorPrimary
    val secondaryColor = if (glowColorSecondary == Color.Unspecified) palette.focusRingSecondary else glowColorSecondary
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 700f),
        label = "TvFocusScale"
    )

    this
        .zIndex(if (isFocused) 14f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (!isFocused) return@drawWithContent
            val radiusPx = cornerRadius.toPx()
            val strokePx = borderWidth.toPx().coerceAtLeast(2.dp.toPx())
            val outset = 1.8.dp.toPx()
            drawRoundRect(
                color = primaryColor.copy(alpha = if (palette.isDark) 0.14f else 0.12f),
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
            drawRoundRect(
                color = secondaryColor.copy(alpha = 0.45f),
                topLeft = Offset(-outset, -outset),
                size = Size(size.width + outset * 2f, size.height + outset * 2f),
                cornerRadius = CornerRadius(radiusPx + outset, radiusPx + outset),
                style = Stroke(width = (borderWidth + 3.dp).toPx())
            )
            drawRoundRect(
                color = primaryColor,
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = strokePx)
            )
        }
}

/**
 * Lets a channel list hand the D-pad cursor to its FIRST item whenever focus enters the list
 * (e.g. pressing RIGHT from the category rail), instead of whatever item is nearest on screen.
 */
class FirstItemFocus {
    val requester = androidx.compose.ui.focus.FocusRequester()
    var isAttached by androidx.compose.runtime.mutableStateOf(false)
        internal set
}

fun Modifier.firstItemFocus(holder: FirstItemFocus?, index: Int): Modifier =
    if (holder == null || index != 0) this else composed {
        androidx.compose.runtime.DisposableEffect(holder) {
            holder.isAttached = true
            onDispose { holder.isAttached = false }
        }
        this.focusRequester(holder.requester)
    }
