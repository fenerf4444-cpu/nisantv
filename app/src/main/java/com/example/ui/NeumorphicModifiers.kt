package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalNeumorphicPalette

/**
 * Lightweight RenderThread tactile press micro-feedback (zero relayout, crisp ~120Hz feel).
 */
fun Modifier.tactilePressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.94f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 950f),
        label = "TactilePressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Adaptive atmospheric Spatial Glass backdrop that reacts smoothly to the active ambient
 * accent color using drawWithCache so gradients and grids allocate only on size/color changes.
 */
fun Modifier.spatialAmbientBackdrop(
    ambientAccent: Color = Color.Unspecified
): Modifier = composed {
    val palette = LocalNeumorphicPalette.current
    val resolvedAccent = if (ambientAccent == Color.Unspecified) {
        palette.accentPrimary
    } else {
        ambientAccent
    }
    val animatedAccent by animateColorAsState(
        targetValue = resolvedAccent,
        animationSpec = tween(durationMillis = 220),
        label = "SpatialAmbientAccent"
    )

    this.drawWithCache {
        val baseBrush = Brush.verticalGradient(
            colors = listOf(
                palette.base,
                blendOverlay(palette.base, palette.pressed, if (palette.isIndustrial) 0.25f else 0.45f),
                palette.base
            )
        )

        if (palette.isIndustrial) {
            val stepPx = 36.dp.toPx()
            val gridColor = if (palette.isDark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.035f)
            onDrawBehind {
                drawRect(brush = baseBrush)
                var x = stepPx
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.7f)
                    x += stepPx
                }
                var y = stepPx
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.7f)
                    y += stepPx
                }
            }
        } else {
            val topCenter = Offset(size.width * 0.14f, size.height * 0.08f)
            val topRadius = size.maxDimension * 0.62f
            val bottomCenter = Offset(size.width * 0.88f, size.height * 0.86f)
            val bottomRadius = size.maxDimension * 0.58f

            val topOrbBrush = Brush.radialGradient(
                colors = listOf(
                    animatedAccent.copy(alpha = if (palette.isDark) 0.16f else 0.13f),
                    palette.ambientOrbPrimary.copy(alpha = if (palette.isDark) 0.08f else 0.07f),
                    Color.Transparent
                ),
                center = topCenter,
                radius = topRadius
            )
            val bottomOrbBrush = Brush.radialGradient(
                colors = listOf(
                    palette.ambientOrbSecondary.copy(alpha = if (palette.isDark) 0.15f else 0.10f),
                    animatedAccent.copy(alpha = if (palette.isDark) 0.06f else 0.05f),
                    Color.Transparent
                ),
                center = bottomCenter,
                radius = bottomRadius
            )

            onDrawBehind {
                drawRect(brush = baseBrush)
                drawCircle(brush = topOrbBrush, radius = topRadius, center = topCenter)
                drawCircle(brush = bottomOrbBrush, radius = bottomRadius, center = bottomCenter)
            }
        }
    }
}

/**
 * Spatial / Liquid Glass surface (Apple visionOS inspired) cached with drawWithCache
 * so Brushes, CornerRadius, and Stroke objects are created once per size/state instead of every frame.
 */
fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 14.dp,
    elevation: Dp = 6.dp,
    surfaceColor: Color? = null,
    isPressed: Boolean = false,
    accentTint: Color? = null,
    borderWidth: Dp = 0.85.dp
): Modifier = composed {
    val palette = LocalNeumorphicPalette.current
    val fillTop = when {
        surfaceColor != null -> blendOverlay(surfaceColor, palette.glassFillTop, if (isPressed) 0.15f else 0.36f)
        isPressed -> palette.pressed
        else -> palette.glassFillTop
    }
    val fillBottom = when {
        surfaceColor != null -> blendOverlay(surfaceColor, palette.glassFillBottom, if (isPressed) 0.35f else 0.48f)
        isPressed -> blendOverlay(palette.pressed, palette.darkShadow, 0.28f)
        else -> palette.glassFillBottom
    }

    this.drawWithCache {
        if (palette.isIndustrial) {
            val r = minOf(cornerRadius.toPx(), 9.dp.toPx())
            val corner = CornerRadius(r, r)
            val rawSkirt = if (isPressed) 0.6.dp.toPx() else (elevation.toPx() * 0.42f).coerceIn(1.dp.toPx(), 2.6.dp.toPx())
            val skirtPx = minOf(rawSkirt, size.height * 0.08f)
            val shadowColor = palette.darkShadow.copy(alpha = if (palette.isDark) 0.85f else 0.55f)
            val bodyTop = if (surfaceColor != null) {
                blendOverlay(surfaceColor, palette.glassFillTop, 0.25f)
            } else if (isPressed) {
                palette.pressed
            } else {
                palette.glassFillTop
            }
            val bodyBot = if (surfaceColor != null) {
                blendOverlay(surfaceColor, palette.glassFillBottom, 0.35f)
            } else if (isPressed) {
                blendOverlay(palette.pressed, palette.darkShadow, 0.15f)
            } else {
                palette.glassFillBottom
            }
            val bodyBrush = Brush.verticalGradient(colors = listOf(bodyTop, bodyBot))
            val accentColor = accentTint?.copy(alpha = if (palette.isDark) 0.12f else 0.09f)
            val strokePx = borderWidth.toPx().coerceAtLeast(1.dp.toPx())
            val strokeStyle = Stroke(width = strokePx)
            val topRim = if (isPressed) palette.glassRimBottom else (accentTint?.let { blendOverlay(palette.glassRimTop, it, 0.32f) } ?: palette.glassRimTop)
            val botRim = if (isPressed) palette.glassRimTop else palette.glassRimBottom
            val rimBrush = Brush.verticalGradient(colors = listOf(topRim, botRim))
            val rimTopLeft = Offset(strokePx * 0.5f, strokePx * 0.5f)
            val rimSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))

            onDrawWithContent {
                drawRoundRect(color = shadowColor, topLeft = Offset(0f, skirtPx), size = size, cornerRadius = corner)
                drawRoundRect(brush = bodyBrush, cornerRadius = corner)
                if (accentColor != null) {
                    drawRoundRect(color = accentColor, cornerRadius = corner)
                }
                drawContent()
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = rimTopLeft,
                    size = rimSize,
                    cornerRadius = corner,
                    style = strokeStyle
                )
            }
        } else {
            val r = cornerRadius.toPx()
            val corner = CornerRadius(r, r)
            val elevPx = elevation.toPx()
            val bodyBrush = Brush.verticalGradient(
                colors = listOf(fillTop, fillBottom),
                startY = 0f,
                endY = size.height
            )
            val accentBrush = accentTint?.let {
                Brush.radialGradient(
                    colors = listOf(
                        it.copy(alpha = if (palette.isDark) 0.22f else 0.17f),
                        it.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.24f, size.height * 0.18f),
                    radius = size.maxDimension * 0.95f
                )
            }
            val sheenBrush = if (!isPressed) {
                Brush.verticalGradient(
                    colors = listOf(
                        palette.glassSheen.copy(alpha = if (palette.isDark) 0.13f else 0.36f),
                        Color.Transparent
                    ),
                    startY = 0f,
                    endY = size.height * 0.46f
                )
            } else null

            val shadowAlphaBase = if (palette.isDark) 0.38f else 0.18f
            val shadowTopLeft1 = Offset(-(elevPx * 0.12f) * 0.5f, elevPx * 0.55f)
            val shadowSize1 = Size(size.width + elevPx * 0.12f, size.height + elevPx * 0.12f * 0.7f)
            val shadowCorner1 = CornerRadius(r + elevPx * 0.03f, r + elevPx * 0.03f)

            val strokePx = borderWidth.toPx().coerceAtLeast(0.75f)
            val strokeStyle = Stroke(width = strokePx)
            val rimStart = if (isPressed) {
                palette.glassRimBottom
            } else {
                accentTint?.let { blendOverlay(palette.glassRimTop, it, 0.28f) } ?: palette.glassRimTop
            }
            val rimMid = accentTint?.copy(alpha = 0.16f) ?: Color.White.copy(alpha = if (palette.isDark) 0.08f else 0.22f)
            val rimEnd = if (isPressed) palette.glassRimTop.copy(alpha = 0.45f) else palette.glassRimBottom
            val rimBrush = Brush.linearGradient(
                colors = listOf(rimStart, rimMid, rimEnd),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
            val rimTopLeft = Offset(strokePx * 0.5f, strokePx * 0.5f)
            val rimSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))

            onDrawWithContent {
                if (!isPressed && elevPx > 0f) {
                    drawRoundRect(
                        color = palette.darkShadow.copy(alpha = shadowAlphaBase * 0.65f),
                        topLeft = shadowTopLeft1,
                        size = shadowSize1,
                        cornerRadius = shadowCorner1
                    )
                }
                drawRoundRect(brush = bodyBrush, cornerRadius = corner)
                if (accentBrush != null) {
                    drawRoundRect(brush = accentBrush, cornerRadius = corner)
                }
                if (sheenBrush != null) {
                    drawRoundRect(brush = sheenBrush, cornerRadius = corner)
                }
                drawContent()
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = rimTopLeft,
                    size = rimSize,
                    cornerRadius = corner,
                    style = strokeStyle
                )
            }
        }
    }
}

/**
 * Tactile extruded surface unified with Glassmorphism + Spatial Liquid depth.
 */
fun Modifier.neumorphicExtruded(
    cornerRadius: Dp = 14.dp,
    shadowElevation: Dp = 6.dp,
    surfaceColor: Color? = null,
    isPressed: Boolean = false,
    accentTint: Color? = null
): Modifier = liquidGlassSurface(
    cornerRadius = cornerRadius,
    elevation = shadowElevation,
    surfaceColor = surfaceColor,
    isPressed = isPressed,
    accentTint = accentTint
)

/**
 * Unified Spatial Liquid Glass / Frosted Card modifier.
 */
fun Modifier.claymorphicCard(
    cornerRadius: Dp = 16.dp,
    elevation: Dp = 6.dp,
    surfaceColor: Color? = null,
    isPressed: Boolean = false,
    accentTint: Color? = null
): Modifier = liquidGlassSurface(
    cornerRadius = cornerRadius,
    elevation = elevation,
    surfaceColor = surfaceColor,
    isPressed = isPressed,
    accentTint = accentTint
)

/**
 * Frosted Recessed Spatial Glass Well (pill track, segmented bar socket, KPI tile well).
 */
fun Modifier.neumorphicInset(
    cornerRadius: Dp = 10.dp,
    depth: Dp = 3.dp,
    wellColor: Color? = null
): Modifier = composed {
    val palette = LocalNeumorphicPalette.current
    val fill = wellColor ?: palette.pressed

    this.drawWithCache {
        val r = cornerRadius.toPx()
        val corner = CornerRadius(r, r)
        val depthPx = depth.toPx()
        val bodyBrush = Brush.verticalGradient(
            colors = listOf(
                blendOverlay(fill, palette.darkShadow, if (palette.isDark) 0.34f else 0.18f),
                fill,
                blendOverlay(fill, palette.glassRimTop, if (palette.isDark) 0.08f else 0.16f)
            )
        )
        val rimBrush = Brush.linearGradient(
            colors = listOf(
                palette.darkShadow.copy(alpha = if (palette.isDark) 0.65f else 0.34f),
                Color.Transparent,
                palette.glassRimTop.copy(alpha = if (palette.isDark) 0.28f else 0.72f)
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        val rimTopLeft = Offset(depthPx * 0.25f, depthPx * 0.25f)
        val rimSize = Size(
            (size.width - depthPx * 0.5f).coerceAtLeast(1f),
            (size.height - depthPx * 0.5f).coerceAtLeast(1f)
        )
        val strokeStyle = Stroke(width = depthPx.coerceAtLeast(0.8f))

        onDrawBehind {
            drawRoundRect(brush = bodyBrush, cornerRadius = corner)
            drawRoundRect(
                brush = rimBrush,
                topLeft = rimTopLeft,
                size = rimSize,
                cornerRadius = corner,
                style = strokeStyle
            )
        }
    }
}

/**
 * Apple visionOS-inspired Spatial Liquid Glass Icon Orb:
 * Renders a reactive translucent glass capsule/circle behind any icon with specular top sheen,
 * inner radial ambient refraction, and crisp optical rim.
 */
@Composable
fun LiquidGlassIconOrb(
    icon: ImageVector,
    contentDescription: String?,
    accentColor: Color,
    isActive: Boolean = false,
    isFocused: Boolean = false,
    orbSize: Dp = 24.dp,
    iconSize: Dp = 13.dp,
    cornerRadius: Dp? = null,
    iconTint: Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val resolvedCorner = if (palette.isIndustrial) {
        minOf(cornerRadius ?: (orbSize * 0.22f), 6.dp)
    } else {
        cornerRadius ?: (orbSize * 0.36f)
    }
    val glassBase = when {
        palette.isIndustrial && isFocused -> palette.accentPrimary.copy(alpha = 0.28f)
        palette.isIndustrial && isActive -> palette.raised
        palette.isIndustrial -> palette.pressed
        isFocused -> accentColor.copy(alpha = if (palette.isDark) 0.36f else 0.28f)
        isActive -> accentColor.copy(alpha = if (palette.isDark) 0.26f else 0.20f)
        palette.isDark -> Color(0xB3152238)
        else -> Color(0xDBFFFFFF)
    }
    val resolvedIconTint = iconTint ?: when {
        palette.isIndustrial && isFocused -> palette.accentPrimary
        palette.isIndustrial && isActive -> palette.accentPrimary
        isFocused -> Color.White
        isActive -> Color.White.takeIf { palette.isDark } ?: accentColor
        palette.isDark -> accentColor.copy(alpha = 0.94f)
        else -> accentColor
    }

    Box(
        modifier = modifier
            .size(orbSize)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(resolvedCorner))
            .liquidGlassSurface(
                cornerRadius = resolvedCorner,
                elevation = if (isFocused || isActive) 2.5.dp else 1.5.dp,
                surfaceColor = glassBase,
                isPressed = palette.isIndustrial && !isActive && !isFocused,
                accentTint = if (isActive || isFocused) accentColor else accentColor.copy(alpha = 0.35f),
                borderWidth = if (isFocused || isActive) 1.dp else 0.75.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = resolvedIconTint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Spatial Frosted Monitor Bezel Frame for the TV Player Viewport.
 */
fun Modifier.skeuomorphicMonitorBezel(
    cornerRadius: Dp = 18.dp,
    bezelThickness: Dp = 6.dp
): Modifier = composed {
    val palette = LocalNeumorphicPalette.current

    this.drawWithCache {
        val r = cornerRadius.toPx()
        val corner = CornerRadius(r, r)
        val shadowCorner = CornerRadius(r + 2f, r + 2f)
        val bevel = bezelThickness.toPx()
        val shadowColor = palette.darkShadow.copy(alpha = if (palette.isDark) 0.28f else 0.16f)
        val shadowOff = bevel * 0.8f
        val shadowTopLeft = Offset(shadowOff * 0.55f, shadowOff)
        val shadowSize = Size(size.width + shadowOff * 0.18f, size.height + shadowOff * 0.18f)

        val bodyBrush = Brush.linearGradient(
            colors = listOf(
                palette.glassFillTop,
                palette.metalMid,
                palette.glassFillBottom
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        val rimBrush = Brush.linearGradient(
            colors = listOf(palette.glassRimTop, Color.Transparent, palette.glassRimBottom),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        val rimStroke = Stroke(width = 1.1.dp.toPx())

        onDrawBehind {
            drawRoundRect(
                color = shadowColor,
                topLeft = shadowTopLeft,
                size = shadowSize,
                cornerRadius = shadowCorner
            )
            drawRoundRect(brush = bodyBrush, cornerRadius = corner)
            drawRoundRect(brush = rimBrush, cornerRadius = corner, style = rimStroke)
        }
    }
}

/**
 * Physical glass-domed LED indicator with dark bezel socket and specular glint dot.
 */
@Composable
fun SkeuomorphicLedDot(
    color: Color,
    isActive: Boolean = true,
    size: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = this.size.minDimension / 2f

        if (isActive) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.62f), Color.Transparent),
                    center = center,
                    radius = radius * 2.0f
                ),
                radius = radius * 2.0f,
                center = center
            )
        }

        drawCircle(
            color = palette.darkShadow,
            radius = radius,
            center = center
        )

        val coreColor = if (isActive) color else palette.metalBottom.copy(alpha = 0.7f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = if (isActive) {
                    listOf(Color.White, coreColor, coreColor.copy(alpha = 0.80f))
                } else {
                    listOf(palette.metalTop, coreColor, palette.darkShadow)
                },
                center = Offset(center.x - radius * 0.25f, center.y - radius * 0.25f),
                radius = radius * 0.9f
            ),
            radius = radius * 0.78f,
            center = center
        )
    }
}

/**
 * Tiny precision hardware screw head accent.
 */
@Composable
fun SkeuomorphicScrewAccent(
    modifier: Modifier = Modifier,
    size: Dp = 7.dp
) {
    val palette = LocalNeumorphicPalette.current
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension / 2f
        drawCircle(color = palette.darkShadow, radius = r, center = c)
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(palette.metalTop, palette.metalBottom),
                start = Offset.Zero,
                end = Offset(this.size.width, this.size.height)
            ),
            radius = r * 0.78f,
            center = c
        )
        drawLine(
            color = palette.darkShadow.copy(alpha = 0.85f),
            start = Offset(c.x - r * 0.45f, c.y - r * 0.45f),
            end = Offset(c.x + r * 0.45f, c.y + r * 0.45f),
            strokeWidth = 1.dp.toPx()
        )
    }
}

/**
 * Translucent Liquid Glass sliding toggle switch inside a frosted recessed well.
 */
@Composable
fun SkeuomorphicTactileSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    activeLedColor: Color = Color.Unspecified,
    focusable: Boolean = false
) {
    val palette = LocalNeumorphicPalette.current
    val resolvedLedColor = if (activeLedColor == Color.Unspecified) palette.accentPrimary else activeLedColor
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "SwitchThumb"
    )
    val trackTint by animateColorAsState(
        targetValue = if (checked) resolvedLedColor.copy(alpha = 0.30f) else palette.pressed,
        label = "SwitchTrack"
    )

    val trackCorner = if (palette.isIndustrial) 6.dp else 12.dp
    val thumbCorner = if (palette.isIndustrial) 4.5.dp else 10.dp

    Box(
        modifier = modifier
            .width(48.dp)
            .height(26.dp)
            .neumorphicInset(
                cornerRadius = trackCorner,
                depth = if (palette.isIndustrial) 2.2.dp else 1.8.dp,
                wellColor = if (palette.isIndustrial) palette.pressed else blendOverlay(palette.pressed, trackTint, 0.60f)
            )
            .clip(if (palette.isIndustrial) androidx.compose.foundation.shape.RoundedCornerShape(6.dp) else CircleShape)
            .then(
                if (focusable) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Switch
                    ) { onCheckedChange(!checked) }
                } else {
                    Modifier
                }
            )
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .liquidGlassSurface(
                    cornerRadius = thumbCorner,
                    elevation = if (palette.isIndustrial) 3.5.dp else 2.5.dp,
                    surfaceColor = if (checked) palette.raised else palette.surface,
                    accentTint = if (checked) resolvedLedColor else null,
                    borderWidth = 0.85.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            SkeuomorphicLedDot(
                color = if (checked) resolvedLedColor else palette.accentSecondary.copy(alpha = 0.35f),
                isActive = checked,
                size = if (palette.isIndustrial) 6.5.dp else 5.5.dp
            )
        }
    }
}

internal fun blendOverlay(base: Color, overlay: Color, factor: Float): Color {
    val inv = 1f - factor
    return Color(
        red = (base.red * inv + overlay.red * factor).coerceIn(0f, 1f),
        green = (base.green * inv + overlay.green * factor).coerceIn(0f, 1f),
        blue = (base.blue * inv + overlay.blue * factor).coerceIn(0f, 1f),
        alpha = base.alpha
    )
}
