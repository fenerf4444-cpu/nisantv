package com.example.ui

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.Channel
import com.example.ui.theme.LocalNeumorphicPalette
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoseLive
import com.example.ui.theme.SignalGold
import com.example.utils.SharedPlayerController
import com.example.utils.computeProportionalResizeMode
import kotlinx.coroutines.delay

/**
 * Spatial Liquid Glass 16:9 Mini-TV preview monitor.
 * Keeps the broadcast video clear of permanent text bars/descriptions; channel controls and
 * program info live cleanly in the deck below the monitor.
 */
@OptIn(UnstableApi::class)
@Composable
fun CompactPlayerView(
    channel: Channel,
    viewModel: MainViewModel,
    playerController: SharedPlayerController,
    onExpandFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    isFullBleedBackdrop: Boolean = false
) {
    val palette = LocalNeumorphicPalette.current
    var isPlayerFocused by remember { mutableStateOf(false) }
    var showCornerControls by remember { mutableStateOf(true) }

    val isPlaying = viewModel.isPlayerPlaying
    val dataSaver by viewModel.isDataSaverEnabled.collectAsState()
    val streamUrls = playerController.streamUrls
    val currentSourceIndex = playerController.currentSourceIndex
    val isBuffering = playerController.isBuffering
    val playbackError = playerController.playbackError
    val playbackStatus = playerController.playbackStatusLabel

    LaunchedEffect(channel.id, channel.url, channel.backupUrls, dataSaver) {
        playerController.bindChannel(channel, viewModel.isPlayerPlaying, dataSaverEnabled = dataSaver)
        showCornerControls = true
    }

    LaunchedEffect(isPlaying) {
        playerController.setPlaying(isPlaying)
    }

    // Auto-fade corner micro-controls after 2.6s so broadcast stays crystal clear
    LaunchedEffect(showCornerControls, isPlayerFocused, channel.id) {
        if (showCornerControls && !isPlayerFocused) {
            delay(2600)
            showCornerControls = false
        }
    }

    val aspectRatioMode by viewModel.aspectRatio.collectAsState()

    val containerModifier = if (isFullBleedBackdrop) {
        modifier
            .testTag("compact_player_monitor")
            .background(Color.Black)
            .onFocusChanged {
                isPlayerFocused = it.isFocused
                if (it.isFocused) showCornerControls = true
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onExpandFullscreen() }
    } else {
        modifier
            .testTag("compact_player_monitor")
            .tvFocusGlow(
                isFocused = isPlayerFocused,
                cornerRadius = 15.dp,
                focusedScale = 1.012f,
                borderWidth = 1.8.dp
            )
            .clip(RoundedCornerShape(15.dp))
            .background(Color.Black)
            .border(
                width = 0.9.dp,
                brush = Brush.linearGradient(
                    listOf(palette.glassRimTop, Color.White.copy(alpha = 0.12f), palette.glassRimBottom)
                ),
                shape = RoundedCornerShape(15.dp)
            )
            .onFocusChanged {
                isPlayerFocused = it.isFocused
                if (it.isFocused) showCornerControls = true
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current
            ) { onExpandFullscreen() }
    }

    Box(modifier = containerModifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val dynamicResizeMode = computeProportionalResizeMode(
                aspectMode = aspectRatioMode,
                containerWidth = constraints.maxWidth.toFloat(),
                containerHeight = constraints.maxHeight.toFloat(),
                videoWidth = playerController.videoWidth,
                videoHeight = playerController.videoHeight
            )
            var compactPlayerView by remember { mutableStateOf<PlayerView?>(null) }
            DisposableEffect(playerController) {
                onDispose {
                    compactPlayerView?.let { playerController.detachPlayerView(it) }
                }
            }
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.player_texture_view, null, false) as PlayerView).apply {
                        useController = false
                        resizeMode = dynamicResizeMode
                        keepScreenOn = isPlaying
                        setBackgroundColor(android.graphics.Color.BLACK)
                        compactPlayerView = this
                        playerController.attachPlayerView(this)
                    }
                },
                update = { view ->
                    if (compactPlayerView !== view || view.player !== playerController.exoPlayer) {
                        compactPlayerView = view
                        playerController.attachPlayerView(view)
                    }
                    if (view.resizeMode != dynamicResizeMode) {
                        view.resizeMode = dynamicResizeMode
                    }
                    if (view.keepScreenOn != isPlaying) {
                        view.keepScreenOn = isPlaying
                    }
                },
                onRelease = { view ->
                    playerController.detachPlayerView(view)
                },
                modifier = Modifier.fillMaxSize()
            )

            // Smooth channel-switch veil ONLY while actively tuning before first frame
            AnimatedVisibility(
                visible = !playerController.hasRenderedCurrentChannelFrame &&
                    isBuffering &&
                    channel.contentType != "RADIO" &&
                    playbackError == null &&
                    streamUrls.isNotEmpty(),
                enter = fadeIn(animationSpec = tween(100)),
                exit = fadeOut(animationSpec = tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF060B14))
                )
            }

            // Subtle corner Spatial Glass specular reflection
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.055f),
                                    Color.Transparent,
                                    Color.Transparent
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width * 0.48f, size.height * 0.42f)
                            )
                        )
                    }
            )

            if (isBuffering) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.34f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .liquidGlassSurface(
                                cornerRadius = 14.dp,
                                elevation = 6.dp,
                                surfaceColor = Color(0xBA0C1424),
                                accentTint = NeonCyan
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = NeonCyan,
                            strokeWidth = 2.6.dp
                        )
                        if (streamUrls.size > 1) {
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = "$playbackStatus (${currentSourceIndex + 1}/${streamUrls.size})",
                                color = SignalGold,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (playbackError != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .liquidGlassSurface(
                                cornerRadius = 14.dp,
                                elevation = 8.dp,
                                surfaceColor = Color(0xCC111A2B),
                                accentTint = NeonCyan
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = playbackError,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .liquidGlassSurface(
                                    cornerRadius = 10.dp,
                                    elevation = 4.dp,
                                    surfaceColor = Color(0xCC1B2942),
                                    accentTint = NeonCyan
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { playerController.retry() }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Tekrar Dene", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (!isFullBleedBackdrop) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .liquidGlassSurface(
                            cornerRadius = 8.dp,
                            elevation = 3.dp,
                            surfaceColor = Color(0xA60B1220),
                            accentTint = if (isPlaying) RoseLive else SignalGold,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SkeuomorphicLedDot(color = RoseLive, isActive = isPlaying, size = 5.5.dp)
                    Text(
                        text = if (channel.contentType == "VOD") "VOD" else if (channel.contentType == "RADIO") "RADYO" else "CANLI",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        letterSpacing = 0.5.sp
                    )
                }
            }

            // Spatial Liquid Glass auto-fading corner action orbs
            AnimatedVisibility(
                visible = showCornerControls || isPlayerFocused,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (streamUrls.size > 1) {
                        var isSourceFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .tvFocusGlow(
                                    isFocused = isSourceFocused,
                                    cornerRadius = 9.dp,
                                    focusedScale = 1.06f,
                                    borderWidth = 1.5.dp
                                )
                                .liquidGlassSurface(
                                    cornerRadius = 9.dp,
                                    elevation = 3.dp,
                                    surfaceColor = Color(0xB30D1626),
                                    accentTint = SignalGold,
                                    borderWidth = 0.8.dp
                                )
                                .clip(RoundedCornerShape(9.dp))
                                .onFocusChanged { isSourceFocused = it.isFocused }
                                .clickable { playerController.switchToNextSource() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${currentSourceIndex + 1}/${streamUrls.size}",
                                color = SignalGold,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    var isFsFocused by remember { mutableStateOf(false) }
                    LiquidGlassIconOrb(
                        icon = Icons.Rounded.Fullscreen,
                        contentDescription = "Tam Ekran",
                        accentColor = NeonCyan,
                        isActive = true,
                        isFocused = isFsFocused,
                        orbSize = 25.dp,
                        iconSize = 14.dp,
                        cornerRadius = 8.dp,
                        iconTint = Color.White,
                        modifier = Modifier
                            .tvFocusGlow(
                                isFocused = isFsFocused,
                                cornerRadius = 9.dp,
                                focusedScale = 1.10f,
                                borderWidth = 1.5.dp
                            )
                            .clip(RoundedCornerShape(9.dp))
                            .onFocusChanged { isFsFocused = it.isFocused }
                            .clickable(onClick = onExpandFullscreen)
                    )
                }
            }
        }
    }
}
