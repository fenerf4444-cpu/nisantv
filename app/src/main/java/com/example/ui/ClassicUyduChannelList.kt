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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Channel
import com.example.data.ChannelStreamStatus
import com.example.data.EpgProgram
import com.example.data.StreamHealthEntity
import com.example.data.StreamQualityScorer
import com.example.ui.theme.LocalNeumorphicPalette
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SignalGold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Classic Satellite Receiver (Klasik Uydu Alıcısı) channel selector list
 * harmonized with Tactile Dark 3D & Claymorphism.
 */
@Composable
fun ClassicUyduChannelList(
    channels: List<Channel>,
    selectedChannel: Channel?,
    categoryLabel: String,
    streamHealthMap: Map<String, StreamHealthEntity>,
    currentPrograms: Map<String, EpgProgram?>,
    nextPrograms: Map<String, EpgProgram?>,
    onSelectChannel: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onLongPressChannel: (Channel) -> Unit = onToggleFavorite,
    firstItemFocus: FirstItemFocus? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val listState = rememberLazyListState()
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }
    val activeInfoChannel = focusedChannel ?: selectedChannel ?: channels.firstOrNull()
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val selectedIndex = remember(channels, activeInfoChannel?.id) {
        channels.indexOfFirst { it.id == activeInfoChannel?.id }.coerceAtLeast(0)
    }

    // Each category starts at its first channel; afterwards follow the playing channel when it changes.
    LaunchedEffect(categoryLabel) { runCatching { listState.scrollToItem(0) } }
    var lastFollowedId by remember { mutableStateOf(selectedChannel?.id) }
    LaunchedEffect(selectedChannel?.id) {
        val id = selectedChannel?.id ?: return@LaunchedEffect
        if (id == lastFollowedId) return@LaunchedEffect
        lastFollowedId = id
        val idx = channels.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == idx }
            if (!visible) listState.animateScrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    val receiverBg = if (palette.isDark) Color(0xBA070E1C) else Color(0xDE101C32)

    Column(
        modifier = modifier
            .testTag("classic_uydu_panel")
            .liquidGlassSurface(
                cornerRadius = 13.dp,
                elevation = 5.dp,
                surfaceColor = receiverBg,
                accentTint = NeonCyan.copy(alpha = 0.25f),
                borderWidth = 0.85.dp
            )
            .clip(RoundedCornerShape(13.dp))
    ) {
        // 1. Satellite Receiver Top OSD Telemetry Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xCC0F2242), Color(0xB8091428), Color(0xCC0F2342))
                    )
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                LiquidGlassIconOrb(
                    icon = Icons.Rounded.SatelliteAlt,
                    contentDescription = "Uydu",
                    accentColor = SignalGold,
                    isActive = true,
                    orbSize = 20.dp,
                    iconSize = 11.dp,
                    cornerRadius = 6.dp
                )
                Text(
                    text = "TÜRKSAT • ${categoryLabel.uppercase(Locale("tr", "TR"))}",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFF1F5F9),
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Signal quality meter (honest: never fabricates 92% for unverified or dead channels)
                val activeHealth = activeInfoChannel?.let { streamHealthMap[it.url] }
                val activeStatus = activeInfoChannel?.streamStatus ?: ChannelStreamStatus.VERIFYING
                val signalPct = when {
                    activeHealth != null && activeHealth.successCount > 0 && !StreamQualityScorer.isKnownInactive(activeHealth) ->
                        activeHealth.qualityScore.toInt().coerceIn(45, 99)
                    activeStatus == ChannelStreamStatus.WORKING -> 88
                    activeStatus == ChannelStreamStatus.VERIFYING -> 50
                    else -> 0
                }
                val signalBarColor = when {
                    signalPct >= 75 -> Color(0xFF22C55E)
                    signalPct >= 40 -> SignalGold
                    else -> Color(0xFFEF4444)
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp)
                ) {
                    val activeBars = if (signalPct == 0) 0 else (signalPct / 20).coerceIn(1, 5)
                    for (bar in 1..5) {
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .height((4 + bar * 2).dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(
                                    if (bar <= activeBars) signalBarColor else Color(0xFF1E293B)
                                )
                        )
                    }
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (signalPct > 0) "%$signalPct" else ChannelStreamStatus.shortBadgeTr(activeStatus),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = signalBarColor,
                        fontFamily = MonoFontFamily
                    )
                }

                Text(
                    text = "${if (channels.isEmpty()) 0 else selectedIndex + 1}/${channels.size}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = NeonCyan,
                    fontFamily = MonoFontFamily
                )
            }
        }

        // Hairline separator
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(NeonCyan.copy(alpha = 0.25f))
        )

        // 2. Numbered Satellite Channel List Table (duplicate-safe stable keys for instant slot reuse)
        val uyduKeys = remember(channels) {
            val seen = HashSet<String>(channels.size)
            channels.mapIndexed { idx, ch ->
                if (seen.add(ch.id)) ch.id else "${ch.id}#$idx"
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            itemsIndexed(
                items = channels,
                key = { idx, ch -> "uydu_${uyduKeys.getOrElse(idx) { ch.id }}" },
                contentType = { _, _ -> "uydu_row" }
            ) { index, channel ->
                ClassicUyduRow(
                    modifier = Modifier.firstItemFocus(firstItemFocus, index),
                    index = index,
                    channel = channel,
                    isSelected = selectedChannel?.id == channel.id,
                    streamHealth = streamHealthMap[channel.url],
                    onFocusGained = { focusedChannel = channel },
                    onSelect = { onSelectChannel(channel) },
                    onToggleFavorite = { onToggleFavorite(channel) },
                    onLongPress = { onLongPressChannel(channel) }
                )
            }
        }

        // 3. Bottom Classic Receiver Now / Next EPG Info Bar (shown only when real EPG exists)
        if (activeInfoChannel != null) {
            val curProg = currentPrograms[activeInfoChannel.id]
            val nextProg = nextPrograms[activeInfoChannel.id]

            if (curProg != null || nextProg != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(SignalGold.copy(alpha = 0.35f))
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0A1426))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (curProg != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "ŞİMDİ [${timeFmt.format(Date(curProg.startTime))}-${timeFmt.format(Date(curProg.endTime))}]: ${curProg.title}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFDE047),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = activeInfoChannel.quality.replace(" FHD", "").replace(" HD", "").ifBlank { "HD" },
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = NeonCyan
                            )
                        }
                    }

                    if (nextProg != null) {
                        Text(
                            text = "SONRAKİ [${timeFmt.format(Date(nextProg.startTime))}]: ${nextProg.title}",
                            fontSize = 9.5.sp,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private val UyduFocusBrush = Brush.horizontalGradient(
    listOf(Color(0xFF155E99), Color(0xFF1B4578), Color(0xFF0E2F57))
)
private val UyduSelectedBrush = Brush.horizontalGradient(
    listOf(Color(0xFF103258), Color(0xFF0C2240))
)
private val UyduRowEvenColor = Color(0xFF0B1322)
private val UyduRowOddColor = Color(0xFF080F1C)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClassicUyduRow(
    index: Int,
    channel: Channel,
    isSelected: Boolean,
    streamHealth: StreamHealthEntity?,
    onFocusGained: () -> Unit,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLongPress: () -> Unit = onToggleFavorite,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInt by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isCursorFocused = hasFocus || isFocusedByInt

    val isHealthVerified = streamHealth != null &&
        streamHealth.successCount > 0 &&
        !StreamQualityScorer.isKnownInactive(streamHealth)

    val rowBgModifier = when {
        isCursorFocused -> Modifier.background(UyduFocusBrush)
        isSelected -> Modifier.background(UyduSelectedBrush)
        index % 2 == 0 -> Modifier.background(UyduRowEvenColor)
        else -> Modifier.background(UyduRowOddColor)
    }

    Row(
        modifier = modifier
            .testTag("uydu_row_${channel.id}")
            .fillMaxWidth()
            .height(42.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.985f)
            .then(rowBgModifier)
            .then(
                if (isCursorFocused) {
                    Modifier.border(1.8.dp, SignalGold)
                } else if (isSelected) {
                    Modifier.border(0.9.dp, NeonCyan.copy(alpha = 0.55f))
                } else {
                    Modifier
                }
            )
            .onFocusChanged {
                hasFocus = it.isFocused
                if (it.isFocused) onFocusGained()
            }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.Menu -> {
                            onLongPress()
                            true
                        }
                        Key.Bookmark, Key.F -> {
                            onToggleFavorite()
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
                onLongClick = onLongPress
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Classic receiver left active cursor bar
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(
                    when {
                        isCursorFocused -> SignalGold
                        isSelected -> NeonCyan
                        else -> Color.Transparent
                    }
                )
        )

        Spacer(modifier = Modifier.width(6.dp))

        // Borderless sequential per-category channel number
        Text(
            text = "${index + 1}",
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = MonoFontFamily,
            textAlign = TextAlign.End,
            color = when {
                isCursorFocused -> SignalGold
                isSelected -> NeonCyan
                else -> Color(0xFF94A3B8)
            },
            modifier = Modifier.widthIn(min = 24.dp)
        )

        Spacer(modifier = Modifier.width(7.dp))

        // Crisp Fit/Contain official broadcaster logo
        ChannelLogoBadge(
            channel = channel,
            cornerRadius = 5.dp,
            modifier = Modifier
                .width(34.dp)
                .height(22.dp)
        )

        Spacer(modifier = Modifier.width(8.dp))

        // Channel Name
        Text(
            text = channel.name,
            fontSize = 12.sp,
            fontWeight = if (isSelected || isCursorFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (isCursorFocused) Color.White else if (isSelected) NeonCyan else Color(0xFFE2E8F0),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (isHealthVerified) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(palette.accentSuccess)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }

        // Format / Quality pill
        val qTag = when {
            channel.quality.contains("4K", ignoreCase = true) -> "4K"
            channel.quality.contains("1080", ignoreCase = true) || channel.quality.contains("FHD", ignoreCase = true) -> "FHD"
            channel.quality.contains("720", ignoreCase = true) || channel.quality.contains("HD", ignoreCase = true) -> "HD"
            else -> "SD"
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF152540))
                .padding(horizontal = 4.5.dp, vertical = 1.dp)
        ) {
            Text(
                text = qTag,
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (qTag == "4K") SignalGold else Color(0xFF7DD3FC)
            )
        }

        Spacer(modifier = Modifier.width(4.dp))

        // Favorite star toggle with generous 34dp touch target
        val favInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(34.dp)
                .focusProperties { canFocus = false }
                .tactilePressScale(favInteraction, pressedScale = 0.86f)
                .clip(CircleShape)
                .clickable(
                    interactionSource = favInteraction,
                    indication = LocalIndication.current,
                    onClick = onToggleFavorite
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = "Favori",
                tint = if (channel.isFavorite) SignalGold else Color(0xFF64748B),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
