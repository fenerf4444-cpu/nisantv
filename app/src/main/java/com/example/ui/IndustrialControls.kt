package com.example.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.Channel
import com.example.ui.theme.LocalNeumorphicPalette
import com.example.ui.theme.MonoFontFamily
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Braun / Teenage Engineering inspired interactive rotary dial control ("Döner Kadran").
 * Supports horizontal/vertical touch drag, tap-to-step, +/- hardware micro buttons,
 * TV D-pad Left/Right stepping, and optional tactile haptic feedback.
 */
@Composable
fun TactileRotaryKnob(
    label: String,
    value: Int,
    valueRange: IntRange,
    step: Int = 5,
    valueLabel: String,
    accentColor: Color,
    hapticEnabled: Boolean = true,
    knobSize: Dp = 62.dp,
    testTag: String,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val haptic = LocalHapticFeedback.current
    var isFocused by remember { mutableStateOf(false) }

    val latestValue by rememberUpdatedState(value)
    val span = (valueRange.last - valueRange.first).coerceAtLeast(1)
    val fraction = ((value - valueRange.first).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    val animatedAngle by animateFloatAsState(
        targetValue = -225f + fraction * 270f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "RotaryAngle"
    )

    fun applyStep(deltaSteps: Int) {
        val next = (latestValue + deltaSteps * step).coerceIn(valueRange.first, valueRange.last)
        if (next != latestValue) {
            if (hapticEnabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onValueChange(next)
        }
    }

    val cardCorner = if (palette.isIndustrial) 8.dp else 13.dp
    Column(
        modifier = modifier
            .testTag(testTag)
            .semantics { contentDescription = "$label: $valueLabel" }
            .tvFocusGlow(isFocused = isFocused, cornerRadius = cardCorner, focusedScale = 1.03f, borderWidth = 2.dp)
            .liquidGlassSurface(
                cornerRadius = cardCorner,
                elevation = if (isFocused) 5.dp else 3.dp,
                surfaceColor = if (isFocused) palette.raised else palette.surface,
                accentTint = if (isFocused) accentColor else null,
                borderWidth = 0.9.dp
            )
            .clip(RoundedCornerShape(cardCorner))
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionLeft, Key.Minus -> {
                            applyStep(-1)
                            true
                        }
                        Key.DirectionRight, Key.Plus, Key.Equals -> {
                            applyStep(1)
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .focusable()
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label.uppercase(),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.7.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RotaryStepButton(
                icon = Icons.Rounded.Remove,
                contentDescription = "$label Azalt",
                accentColor = accentColor,
                onClick = { applyStep(-1) }
            )

            var dragAccum by remember { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .size(knobSize)
                    .pointerInput(valueRange, step) {
                        detectDragGestures(
                            onDragEnd = { dragAccum = 0f },
                            onDragCancel = { dragAccum = 0f },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragAccum += dragAmount.x - dragAmount.y
                                val threshold = 16f
                                if (kotlin.math.abs(dragAccum) >= threshold) {
                                    val steps = (dragAccum / threshold).roundToInt()
                                    if (steps != 0) {
                                        dragAccum -= steps * threshold
                                        applyStep(steps)
                                    }
                                }
                            }
                        )
                    }
                    .clickable {
                        val next = if (latestValue + step > valueRange.last) valueRange.first else latestValue + step
                        if (hapticEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onValueChange(next)
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val outerR = size.minDimension / 2f - 2.dp.toPx()
                    val tickCount = 15
                    for (i in 0 until tickCount) {
                        val tFrac = i.toFloat() / (tickCount - 1)
                        val deg = -225f + tFrac * 270f
                        val rad = Math.toRadians(deg.toDouble())
                        val lit = tFrac <= fraction + 0.01f
                        val r0 = outerR - 4.dp.toPx()
                        val r1 = outerR
                        drawLine(
                            color = if (lit) accentColor else palette.darkShadow.copy(alpha = 0.55f),
                            start = Offset(c.x + (cos(rad) * r0).toFloat(), c.y + (sin(rad) * r0).toFloat()),
                            end = Offset(c.x + (cos(rad) * r1).toFloat(), c.y + (sin(rad) * r1).toFloat()),
                            strokeWidth = if (lit) 2.dp.toPx() else 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    val dialR = outerR - 7.dp.toPx()
                    // Recessed well ring
                    drawCircle(
                        color = palette.darkShadow.copy(alpha = if (palette.isDark) 0.78f else 0.42f),
                        radius = dialR + 2.dp.toPx(),
                        center = Offset(c.x, c.y + 1.5.dp.toPx())
                    )
                    // Knurled matte plastic cap
                    drawCircle(
                        brush = Brush.verticalGradient(
                            colors = listOf(palette.raised, palette.surface, palette.pressed)
                        ),
                        radius = dialR,
                        center = c
                    )
                    drawCircle(
                        color = if (isFocused) accentColor else palette.glassRimTop.copy(alpha = 0.75f),
                        radius = dialR,
                        center = c,
                        style = Stroke(width = 1.2.dp.toPx())
                    )

                    // Precision pointer notch
                    val ptrRad = Math.toRadians(animatedAngle.toDouble())
                    val pStart = Offset(
                        c.x + (cos(ptrRad) * (dialR * 0.25f)).toFloat(),
                        c.y + (sin(ptrRad) * (dialR * 0.25f)).toFloat()
                    )
                    val pEnd = Offset(
                        c.x + (cos(ptrRad) * (dialR * 0.82f)).toFloat(),
                        c.y + (sin(ptrRad) * (dialR * 0.82f)).toFloat()
                    )
                    drawLine(
                        color = accentColor,
                        start = pStart,
                        end = pEnd,
                        strokeWidth = 2.8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            RotaryStepButton(
                icon = Icons.Rounded.Add,
                contentDescription = "$label Artır",
                accentColor = accentColor,
                onClick = { applyStep(1) }
            )
        }

        Box(
            modifier = Modifier
                .neumorphicInset(cornerRadius = 6.dp, depth = 1.5.dp)
                .padding(horizontal = 9.dp, vertical = 3.dp)
        ) {
            Text(
                text = valueLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = MonoFontFamily,
                color = accentColor
            )
        }
    }
}

@Composable
private fun RotaryStepButton(
    icon: ImageVector,
    contentDescription: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val corner = if (palette.isIndustrial) 6.dp else 14.dp
    Box(
        modifier = Modifier
            .size(36.dp)
            .liquidGlassSurface(
                cornerRadius = corner,
                elevation = 2.dp,
                surfaceColor = palette.pressed,
                accentTint = accentColor.copy(alpha = 0.28f),
                borderWidth = 0.8.dp
            )
            .clip(RoundedCornerShape(corner))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * Long-press tactile action & channel reorder modal dialog.
 * Allows moving any channel Up, Down, Top (En Başa), Bottom (En Sona), toggling Favorite,
 * or resetting custom ordering — with persistent storage across app restarts.
 */
@Composable
fun ChannelReorderActionDialog(
    channel: Channel,
    currentPosition: Int,
    totalCount: Int,
    hasCustomOrder: Boolean,
    hapticEnabled: Boolean = true,
    onMove: (ChannelMoveDirection) -> Unit,
    onToggleFavorite: () -> Unit,
    onResetOrder: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val haptic = LocalHapticFeedback.current
    val corner = if (palette.isIndustrial) 10.dp else 18.dp

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .testTag("channel_reorder_dialog")
                .widthIn(min = 290.dp, max = 380.dp)
                .liquidGlassSurface(
                    cornerRadius = corner,
                    elevation = 10.dp,
                    surfaceColor = palette.surface,
                    accentTint = palette.accentPrimary.copy(alpha = 0.3f),
                    borderWidth = 1.dp
                )
                .clip(RoundedCornerShape(corner))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChannelLogoBadge(
                    channel = channel,
                    cornerRadius = 7.dp,
                    modifier = Modifier
                        .width(46.dp)
                        .height(30.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channel.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Sıra #${currentPosition.coerceAtLeast(1)} / ${totalCount.coerceAtLeast(1)} • ${channel.groupName}",
                        fontSize = 11.sp,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accentPrimary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReorderActionTile(
                    label = "En Başa",
                    icon = Icons.Rounded.VerticalAlignTop,
                    accent = palette.accentPrimary,
                    enabled = currentPosition > 1,
                    testTag = "reorder_move_top",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMove(ChannelMoveDirection.TOP)
                    }
                )
                ReorderActionTile(
                    label = "Yukarı",
                    icon = Icons.Rounded.KeyboardArrowUp,
                    accent = palette.accentPrimary,
                    enabled = currentPosition > 1,
                    testTag = "reorder_move_up",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onMove(ChannelMoveDirection.UP)
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReorderActionTile(
                    label = "Aşağı",
                    icon = Icons.Rounded.KeyboardArrowDown,
                    accent = palette.accentSecondary,
                    enabled = currentPosition in 1 until totalCount,
                    testTag = "reorder_move_down",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onMove(ChannelMoveDirection.DOWN)
                    }
                )
                ReorderActionTile(
                    label = "En Sona",
                    icon = Icons.Rounded.VerticalAlignBottom,
                    accent = palette.accentSecondary,
                    enabled = currentPosition in 1 until totalCount,
                    testTag = "reorder_move_bottom",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMove(ChannelMoveDirection.BOTTOM)
                    }
                )
            }

            ReorderActionTile(
                label = if (channel.isFavorite) "Favorilerden Çıkar" else "Favorilere Ekle",
                icon = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                accent = if (channel.isFavorite) palette.accentDanger else palette.accentSuccess,
                enabled = true,
                testTag = "reorder_toggle_favorite",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleFavorite()
                    onDismiss()
                }
            )

            if (hasCustomOrder) {
                ReorderActionTile(
                    label = "Sıralamayı Varsayılana Sıfırla",
                    icon = Icons.Rounded.RestartAlt,
                    accent = palette.accentDanger,
                    enabled = true,
                    testTag = "reorder_reset_order",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        onResetOrder()
                        onDismiss()
                    }
                )
            }

            Box(
                modifier = Modifier
                    .testTag("reorder_close_button")
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(if (palette.isIndustrial) 7.dp else 11.dp))
                    .background(palette.pressed)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tamam / Kapat",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ReorderActionTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    var focused by remember { mutableStateOf(false) }
    val corner = if (palette.isIndustrial) 7.dp else 11.dp

    Row(
        modifier = modifier
            .testTag(testTag)
            .defaultMinSize(minHeight = 48.dp)
            .tvFocusGlow(isFocused = focused, cornerRadius = corner, focusedScale = 1.03f, borderWidth = 2.dp)
            .liquidGlassSurface(
                cornerRadius = corner,
                elevation = if (enabled) 3.dp else 1.dp,
                surfaceColor = if (focused) palette.raised else palette.surface,
                isPressed = !enabled,
                accentTint = if (enabled) accent else null,
                borderWidth = 0.85.dp
            )
            .clip(RoundedCornerShape(corner))
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
