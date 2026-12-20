package com.example.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Channel
import com.example.data.EpgProgram
import com.example.data.StreamHealthEntity
import com.example.data.StreamQualityScorer
import com.example.ui.theme.LocalNeumorphicPalette
import com.example.ui.theme.MonoFontFamily

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.rounded.DragIndicator
import com.example.ui.theme.SignalGold

/**
 * Spatial Liquid Glass compact channel tile.
 * Balanced symmetrical proportions with crisp optical glass rim, ambient active glow,
 * unobstructed Fit/Contain logo housing, clear 1-line channel name, and bottom liquid progress filament.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelCard(
    channel: Channel,
    currentProgram: EpgProgram?,
    isSelected: Boolean = false,
    streamHealth: StreamHealthEntity? = null,
    displayNumber: Int = channel.channelNumber,
    onSelect: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onLongPressMenu: () -> Unit = onFavoriteToggle,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInteraction by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isCursorFocused = isFocusedByInteraction || hasFocus

    val tileSurface = when {
        isCursorFocused -> palette.raised
        isSelected -> palette.accentPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.16f)
        else -> palette.surface
    }

    val isHealthVerified = streamHealth != null &&
        streamHealth.successCount > 0 &&
        !StreamQualityScorer.isKnownInactive(streamHealth)

    val qTag = when {
        channel.quality.contains("4K", ignoreCase = true) -> "4K"
        channel.quality.contains("1080", ignoreCase = true) || channel.quality.contains("FHD", ignoreCase = true) -> "FHD"
        channel.quality.contains("720", ignoreCase = true) || channel.quality.contains("HD", ignoreCase = true) -> "HD"
        else -> "SD"
    }

    Column(
        modifier = modifier
            .testTag("channel_card_${channel.id}")
            .semantics { contentDescription = channel.name }
            .fillMaxWidth()
            .height(94.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.95f)
            .tvFocusGlow(
                isFocused = isCursorFocused,
                cornerRadius = 13.dp,
                focusedScale = 1.045f,
                borderWidth = 2.dp
            )
            .liquidGlassSurface(
                cornerRadius = 13.dp,
                elevation = if (isSelected || isCursorFocused) 5.dp else 2.dp,
                surfaceColor = tileSurface,
                isPressed = isSelected && !isCursorFocused,
                accentTint = when {
                    isCursorFocused -> palette.focusRingPrimary
                    isSelected -> palette.accentPrimary
                    else -> null
                },
                borderWidth = if (isSelected) 1.2.dp else 0.75.dp
            )
            .clip(RoundedCornerShape(13.dp))
            .onFocusChanged { hasFocus = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.Menu -> {
                            onLongPressMenu()
                            true
                        }
                        Key.Bookmark, Key.F -> {
                            onFavoriteToggle()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onSelect,
                onLongClick = onLongPressMenu
            )
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Clean symmetrical top strip: status dot + number + quality badge | favorite orb
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isSelected || isHealthVerified) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) palette.accentPrimary else palette.accentSuccess)
                    )
                }
                Text(
                    text = "$displayNumber",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = MonoFontFamily,
                    color = if (isSelected || isCursorFocused) palette.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (qTag == "4K") SignalGold.copy(alpha = 0.2f)
                            else palette.badgeBg
                        )
                        .padding(horizontal = 3.5.dp, vertical = 0.5.dp)
                ) {
                    Text(
                        text = qTag,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (qTag == "4K") SignalGold else palette.badgeText
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(22.dp)
                    .focusProperties { canFocus = false }
                    .clip(CircleShape)
                    .background(
                        if (channel.isFavorite) palette.accentDanger.copy(alpha = 0.16f)
                        else Color.Transparent
                    )
                    .clickable(onClick = onFavoriteToggle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (channel.isFavorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "Favori",
                    tint = if (channel.isFavorite) {
                        palette.accentDanger
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.size(10.5.dp)
                )
            }
        }

        // Uniform recessed inner logo well so transparent/white broadcaster logos pop crisply
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (palette.isDark) Color(0xFF0A1424).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center
        ) {
            ChannelLogoBadge(
                channel = channel,
                cornerRadius = 7.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        // Crisp 1-line channel name so cards are always immediately readable
        Text(
            text = channel.name,
            fontSize = 10.sp,
            fontWeight = if (isSelected || isCursorFocused) FontWeight.ExtraBold else FontWeight.Bold,
            color = if (isCursorFocused) palette.focusRingPrimary else if (isSelected) palette.accentPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 1.dp, bottom = 2.dp)
        )

        // Slim Spatial Liquid progress filament at bottom edge
        val progress = if (currentProgram != null) {
            getProgramProgress(currentProgram.startTime, currentProgram.endTime).coerceAtLeast(0.08f)
        } else if (isSelected) {
            1f
        } else {
            0.18f
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(CircleShape)
                .background(palette.pressed.copy(alpha = 0.55f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress)
                    .clip(CircleShape)
                    .background(
                        if (isSelected || isCursorFocused) palette.focusRingPrimary
                        else palette.accentPrimary.copy(alpha = 0.72f)
                    )
            )
        }
    }
}

/**
 * Spatial Liquid Glass horizontal row item for "Satır" browse mode.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelRowItem(
    channel: Channel,
    currentProgram: EpgProgram?,
    isSelected: Boolean = false,
    isDragging: Boolean = false,
    dragOffsetY: Float = 0f,
    enableCombinedLongClick: Boolean = true,
    streamHealth: StreamHealthEntity? = null,
    displayNumber: Int = channel.channelNumber,
    onSelect: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onLongPressMenu: () -> Unit = onFavoriteToggle,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInteraction by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isCursorFocused = isFocusedByInteraction || hasFocus

    val rowSurface = when {
        isDragging -> Color(0xFF142B4D)
        isCursorFocused -> palette.raised
        isSelected -> palette.accentPrimary.copy(alpha = if (palette.isDark) 0.20f else 0.14f)
        else -> palette.surface
    }
    val isHealthVerified = streamHealth != null &&
        streamHealth.successCount > 0 &&
        !StreamQualityScorer.isKnownInactive(streamHealth)

    Row(
        modifier = modifier
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                translationY = if (isDragging) dragOffsetY else 0f
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
            }
            .testTag("channel_row_${channel.id}")
            .semantics { contentDescription = channel.name }
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.985f)
            .tvFocusGlow(
                isFocused = isCursorFocused || isDragging,
                cornerRadius = 12.dp,
                focusedScale = 1.012f,
                borderWidth = if (isDragging) 2.2.dp else 1.8.dp
            )
            .liquidGlassSurface(
                cornerRadius = 12.dp,
                elevation = if (isDragging) 10.dp else if (isSelected || isCursorFocused) 4.dp else 2.dp,
                surfaceColor = rowSurface,
                isPressed = isSelected && !isCursorFocused && !isDragging,
                accentTint = when {
                    isDragging -> SignalGold
                    isCursorFocused -> palette.focusRingPrimary
                    isSelected -> palette.accentPrimary
                    else -> null
                },
                borderWidth = if (isDragging) 1.6.dp else if (isSelected) 1.05.dp else 0.75.dp
            )
            .clip(RoundedCornerShape(12.dp))
            .onFocusChanged { hasFocus = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.Menu -> {
                            onLongPressMenu()
                            true
                        }
                        Key.Bookmark, Key.F -> {
                            onFavoriteToggle()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onSelect,
                onLongClick = if (enableCombinedLongClick) onLongPressMenu else null
            )
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.DragIndicator,
            contentDescription = "Sürükle ve sırala",
            tint = if (isDragging) SignalGold else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.36f),
            modifier = Modifier
                .size(15.dp)
                .padding(end = 2.dp)
        )

        Text(
            text = "$displayNumber",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = MonoFontFamily,
            textAlign = TextAlign.End,
            color = if (isDragging) SignalGold else if (isSelected) palette.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 24.dp)
        )

        Spacer(modifier = Modifier.width(8.dp))

        ChannelLogoBadge(
            channel = channel,
            cornerRadius = 7.dp,
            modifier = Modifier
                .width(48.dp)
                .height(31.dp)
        )

        Spacer(modifier = Modifier.width(9.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isSelected || isHealthVerified) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) palette.accentPrimary else palette.accentSuccess)
                    )
                }
                Text(
                    text = channel.name,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isDragging) SignalGold else if (isSelected || isCursorFocused) palette.accentPrimary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.badgeBg)
                        .border(0.6.dp, palette.glassRimTop.copy(alpha = 0.35f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = channel.quality.replace(" FHD", "").replace(" HD", "").ifBlank { "HD" },
                        fontSize = 8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.badgeText
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = currentProgram?.title ?: channel.groupName,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (currentProgram != null) {
                Spacer(modifier = Modifier.height(3.dp))
                val progress = getProgramProgress(currentProgram.startTime, currentProgram.endTime).coerceAtLeast(0.05f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.2.dp)
                        .clip(CircleShape)
                        .background(palette.pressed.copy(alpha = 0.7f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .clip(CircleShape)
                            .background(palette.accentPrimary)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(7.dp))

        LiquidGlassIconOrb(
            icon = if (channel.isFavorite) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = "Favori",
            accentColor = if (channel.isFavorite) palette.accentDanger else palette.accentPrimary,
            isActive = channel.isFavorite,
            orbSize = 32.dp,
            iconSize = 14.dp,
            cornerRadius = 16.dp,
            iconTint = if (channel.isFavorite) palette.accentDanger else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .focusProperties { canFocus = false }
                .clip(CircleShape)
                .clickable(onClick = onFavoriteToggle)
        )
    }
}

private fun getProgramProgress(start: Long, stop: Long): Float {
    val duration = stop - start
    if (duration <= 0) return 0f
    val current = System.currentTimeMillis() - start
    return (current.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
}
