package com.example.ui

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SatelliteAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.Channel
import com.example.data.ChannelStreamStatus
import com.example.data.StreamHealthEntity
import com.example.data.StreamQualityScorer
import com.example.ui.theme.*
import com.example.utils.SharedPlayerController
import com.example.utils.computeProportionalResizeMode
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PlayerSideSheet {
    NONE,
    CHANNELS,
    SOURCES,
    TRACKS
}

@OptIn(UnstableApi::class)
@Composable
fun IPTVPlayerView(
    channel: Channel,
    viewModel: MainViewModel,
    playerController: SharedPlayerController,
    isInPipMode: Boolean = false,
    isSplashVisible: Boolean = false,
    canEnterPip: Boolean = false,
    onEnterPip: () -> Unit = {},
    onBack: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val allChannels by viewModel.allChannels.collectAsState()
    val favorites by viewModel.favoriteChannels.collectAsState()
    val recentChannels by viewModel.recentChannels.collectAsState()
    val activeCategoryTab by viewModel.activeCategoryTab.collectAsState()
    val isParentalUnlocked = viewModel.isParentalUnlocked.value
    val pinHash by viewModel.pinHash.collectAsState()
    val isHideDeadFeedsEnabled by viewModel.isHideDeadFeedsEnabled.collectAsState()
    val dataSaver by viewModel.isDataSaverEnabled.collectAsState()
    val aspectRatioMode by viewModel.aspectRatio.collectAsState()
    val numericBuffer = viewModel.numericBuffer.value

    val isVodEnabled by viewModel.isVodEnabled.collectAsState()
    val streamHealthMap by viewModel.streamHealthMap.collectAsState()
    val customChannelOrder by viewModel.customChannelOrder.collectAsState()
    val hapticEnabled by viewModel.hapticFeedbackEnabled.collectAsState()
    val isNetworkOnline by viewModel.isNetworkOnline.collectAsState()
    val audioVolumePercent by viewModel.audioVolumePercent.collectAsState()
    val screenBrightnessPercent by viewModel.screenBrightnessPercent.collectAsState()
    val sleepTimerRemainingSecs by viewModel.sleepTimerRemainingSeconds
    val context = LocalContext.current
    val effectiveStatus = viewModel.resolveEffectiveStreamStatus(channel)

    val favGate = if (activeCategoryTab == SmartCategoryTab.FAVORITES) favorites else Unit
    val recentGate = if (activeCategoryTab == SmartCategoryTab.RECENT) recentChannels else Unit
    val tvSections = remember(
        allChannels, favGate, recentGate, activeCategoryTab,
        isHideDeadFeedsEnabled, isParentalUnlocked, pinHash, customChannelOrder
    ) {
        viewModel.getTvOrderedSections(activeCategoryTab)
    }

    val overlayChannels = remember(tvSections, activeCategoryTab) {
        if (activeCategoryTab == SmartCategoryTab.ALL || activeCategoryTab == SmartCategoryTab.GENEL) {
            tvSections.combined
        } else {
            tvSections.primaryChannels.ifEmpty { tvSections.combined }
        }
    }

    val overlayCategoryTabs = remember(isVodEnabled) {
        SmartCategoryTab.entries.filter { tab ->
            tab != SmartCategoryTab.EPG && (isVodEnabled || tab != SmartCategoryTab.VOD)
        }
    }

    val streamUrls = playerController.streamUrls
    val currentSourceIndex = playerController.currentSourceIndex
    val isBuffering = playerController.isBuffering
    val playbackError = playerController.playbackError
    val realResolution = playerController.realResolutionLabel
    val realCodec = playerController.realCodecLabel
    val realBitrateKbps = playerController.realBitrateKbps
    val playbackStatus = playerController.playbackStatusLabel
    val healthMap = playerController.healthMap
    val audioTracks = playerController.audioTracks
    val subtitleTracks = playerController.subtitleTracks
    val isPlaying = viewModel.isPlayerPlaying

    var showOsd by remember { mutableStateOf(true) }
    var activeSheet by remember { mutableStateOf(PlayerSideSheet.NONE) }
    var reorderTargetChannel by remember { mutableStateOf<Channel?>(null) }
    var sheetInteractionNonce by remember { mutableIntStateOf(0) }
    var osdInteractionNonce by remember { mutableIntStateOf(0) }
    var autoCloseRemainingSec by remember { mutableIntStateOf(7) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudPercent by remember { mutableIntStateOf(0) }
    var gestureHudIsVolume by remember { mutableStateOf(true) }
    var gestureHudNonce by remember { mutableIntStateOf(0) }
    var zapHudDirection by remember { mutableStateOf<String?>(null) }
    var zapHudNonce by remember { mutableIntStateOf(0) }
    val playPauseFocusRequester = remember { FocusRequester() }
    val categoryPaneFocusRequester = remember { FocusRequester() }
    val satellitePaneFocusRequester = remember { FocusRequester() }

    LaunchedEffect(gestureHudNonce) {
        if (gestureHudLabel != null) {
            delay(1100L)
            gestureHudLabel = null
        }
    }

    LaunchedEffect(zapHudNonce) {
        if (zapHudDirection != null) {
            delay(950L)
            zapHudDirection = null
        }
    }

    fun triggerQuickZap(next: Boolean, revealOsd: Boolean = true) {
        if (next) {
            viewModel.selectNextChannel()
            zapHudDirection = "Sonraki Kanal"
        } else {
            viewModel.selectPreviousChannel()
            zapHudDirection = "Önceki Kanal"
        }
        zapHudNonce++
        if (revealOsd && activeSheet == PlayerSideSheet.NONE) {
            showOsd = true
            osdInteractionNonce++
        }
    }

    fun openSheet(target: PlayerSideSheet) {
        activeSheet = if (activeSheet == target) {
            PlayerSideSheet.NONE
        } else {
            showOsd = false
            sheetInteractionNonce++
            autoCloseRemainingSec = 7
            target
        }
    }

    val activeDisplayNumber = remember(overlayChannels, channel.id) {
        val idx = overlayChannels.indexOfFirst { it.id == channel.id }
        if (idx >= 0) idx + 1 else channel.channelNumber
    }

    LaunchedEffect(showOsd, channel.id, activeSheet, isSplashVisible, osdInteractionNonce) {
        if (showOsd && !isSplashVisible && activeSheet == PlayerSideSheet.NONE) {
            delay(4500)
            showOsd = false
        }
    }

    LaunchedEffect(numericBuffer) {
        if (numericBuffer.isNotEmpty()) {
            showOsd = false
        }
    }

    LaunchedEffect(channel.id, channel.url, channel.backupUrls, dataSaver) {
        playerController.bindChannel(channel, viewModel.isPlayerPlaying, dataSaverEnabled = dataSaver)
    }

    LaunchedEffect(isPlaying) {
        playerController.setPlaying(isPlaying)
    }

    BackHandler(enabled = activeSheet != PlayerSideSheet.NONE) {
        activeSheet = PlayerSideSheet.NONE
    }

    BoxWithConstraints(
        modifier = Modifier
            .testTag("player_root")
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.ChannelUp -> {
                            triggerQuickZap(next = true, revealOsd = true)
                            true
                        }
                        Key.ChannelDown -> {
                            triggerQuickZap(next = false, revealOsd = true)
                            true
                        }
                        Key.DirectionUp -> {
                            if (activeSheet == PlayerSideSheet.NONE && !showOsd) {
                                triggerQuickZap(next = true, revealOsd = true)
                                true
                            } else false
                        }
                        Key.DirectionDown -> {
                            if (activeSheet == PlayerSideSheet.NONE && !showOsd) {
                                triggerQuickZap(next = false, revealOsd = true)
                                true
                            } else false
                        }
                        Key.DirectionLeft -> {
                            if (activeSheet == PlayerSideSheet.NONE && !showOsd) {
                                triggerQuickZap(next = false, revealOsd = true)
                                true
                            } else false
                        }
                        Key.DirectionRight -> {
                            if (activeSheet == PlayerSideSheet.NONE && !showOsd) {
                                triggerQuickZap(next = true, revealOsd = true)
                                true
                            } else false
                        }
                        Key.DirectionCenter, Key.Enter -> {
                            if (activeSheet == PlayerSideSheet.NONE && !showOsd) {
                                showOsd = true
                                true
                            } else false
                        }
                        Key.Menu -> {
                            openSheet(PlayerSideSheet.CHANNELS)
                            true
                        }
                        Key.Back, Key.Escape -> {
                            if (activeSheet != PlayerSideSheet.NONE) {
                                activeSheet = PlayerSideSheet.NONE
                                true
                            } else false
                        }
                        Key.Zero, Key.NumPad0 -> { viewModel.inputZappingDigit('0'); true }
                        Key.One, Key.NumPad1 -> { viewModel.inputZappingDigit('1'); true }
                        Key.Two, Key.NumPad2 -> { viewModel.inputZappingDigit('2'); true }
                        Key.Three, Key.NumPad3 -> { viewModel.inputZappingDigit('3'); true }
                        Key.Four, Key.NumPad4 -> { viewModel.inputZappingDigit('4'); true }
                        Key.Five, Key.NumPad5 -> { viewModel.inputZappingDigit('5'); true }
                        Key.Six, Key.NumPad6 -> { viewModel.inputZappingDigit('6'); true }
                        Key.Seven, Key.NumPad7 -> { viewModel.inputZappingDigit('7'); true }
                        Key.Eight, Key.NumPad8 -> { viewModel.inputZappingDigit('8'); true }
                        Key.Nine, Key.NumPad9 -> { viewModel.inputZappingDigit('9'); true }
                        else -> {
                            if (activeSheet == PlayerSideSheet.CHANNELS) {
                                sheetInteractionNonce++
                            }
                            false
                        }
                    }
                } else false
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (activeSheet != PlayerSideSheet.NONE) {
                    activeSheet = PlayerSideSheet.NONE
                } else {
                    showOsd = !showOsd
                }
            }
    ) {
        val resizeMode = computeProportionalResizeMode(
            aspectMode = aspectRatioMode,
            containerWidth = constraints.maxWidth.toFloat(),
            containerHeight = constraints.maxHeight.toFloat(),
            videoWidth = playerController.videoWidth,
            videoHeight = playerController.videoHeight
        )
        // LAYER 0: Hardware TextureView video surface (eliminates SurfaceView hole-punch overlap/tearing)
        var fullscreenPlayerView by remember { mutableStateOf<PlayerView?>(null) }
        DisposableEffect(playerController) {
            onDispose {
                fullscreenPlayerView?.let { playerController.detachPlayerView(it) }
            }
        }
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.player_texture_view, null, false) as PlayerView).apply {
                    useController = false
                    this.resizeMode = resizeMode
                    this.keepScreenOn = isPlaying && !isInPipMode
                    setBackgroundColor(android.graphics.Color.BLACK)
                    fullscreenPlayerView = this
                    playerController.attachPlayerView(this)
                }
            },
            update = { view ->
                if (fullscreenPlayerView !== view || view.player !== playerController.exoPlayer) {
                    fullscreenPlayerView = view
                    playerController.attachPlayerView(view)
                }
                if (view.resizeMode != resizeMode) {
                    view.resizeMode = resizeMode
                }
                val shouldKeepOn = isPlaying && !isInPipMode
                if (view.keepScreenOn != shouldKeepOn) {
                    view.keepScreenOn = shouldKeepOn
                }
            },
            onRelease = { view ->
                playerController.detachPlayerView(view)
            },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
        )

        AnimatedVisibility(
            visible = !isSplashVisible &&
                !playerController.hasRenderedCurrentChannelFrame &&
                isBuffering &&
                channel.contentType != "RADIO" &&
                playbackError == null &&
                streamUrls.isNotEmpty(),
            enter = fadeIn(animationSpec = androidx.compose.animation.core.tween(100)),
            exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(180)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0.5f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF060B14))
            )
        }

        // LAYER 0.7: Mobile/Tablet Unified Gestures (Vertical = Volume/Brightness, Horizontal = Channel Zap)
        if (!playerController.deviceProfile.isTvDevice &&
            !isInPipMode &&
            !isSplashVisible &&
            activeSheet == PlayerSideSheet.NONE
        ) {
            val containerWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val density = LocalDensity.current
            val swipeZapThresholdPx = with(density) { 56.dp.toPx() }
            val currentVolState by rememberUpdatedState(audioVolumePercent)
            val currentBrightState by rememberUpdatedState(screenBrightnessPercent)
            val currentPlaybackErr by rememberUpdatedState(playbackError)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(0.7f)
                    .pointerInput(containerWidthPx, containerHeightPx, swipeZapThresholdPx) {
                        var isLeftSide = true
                        var accumVal = 0f
                        var lockedAxis = 0 // 0 = undecided, 1 = vertical, 2 = horizontal
                        var totalDx = 0f
                        var totalDy = 0f
                        val lockThreshold = 14f
                        detectDragGestures(
                            onDragStart = { offset ->
                                isLeftSide = offset.x < containerWidthPx * 0.5f
                                lockedAxis = 0
                                totalDx = 0f
                                totalDy = 0f
                                accumVal = if (isLeftSide) {
                                    currentVolState.toFloat()
                                } else {
                                    (if (currentBrightState <= 0) 60 else currentBrightState).toFloat()
                                }
                            },
                            onDragEnd = {
                                if (lockedAxis == 2 && abs(totalDx) >= swipeZapThresholdPx) {
                                    triggerQuickZap(next = totalDx < 0f, revealOsd = true)
                                }
                                lockedAxis = 0
                                totalDx = 0f
                                totalDy = 0f
                            },
                            onDragCancel = {
                                lockedAxis = 0
                                totalDx = 0f
                                totalDy = 0f
                            },
                            onDrag = { change, dragAmount ->
                                totalDx += dragAmount.x
                                totalDy += dragAmount.y
                                if (lockedAxis == 0) {
                                    if (abs(totalDx) > lockThreshold || abs(totalDy) > lockThreshold) {
                                        lockedAxis = if (abs(totalDx) > abs(totalDy) * 1.15f) 2 else 1
                                    }
                                }
                                if (lockedAxis == 1 && currentPlaybackErr == null) {
                                    change.consume()
                                    val deltaPct = (-dragAmount.y / (containerHeightPx * 0.65f)) * 100f
                                    accumVal = (accumVal + deltaPct).coerceIn(if (isLeftSide) 0f else 10f, 100f)
                                    val rounded = accumVal.roundToInt()
                                    if (isLeftSide) {
                                        viewModel.setAudioVolumePercent(rounded)
                                        if (rounded > 0 && playerController.isMuted) {
                                            playerController.setMuted(false)
                                        }
                                        gestureHudIsVolume = true
                                        gestureHudPercent = rounded
                                        gestureHudLabel = if (rounded == 0) "Sessiz" else "Ses"
                                    } else {
                                        viewModel.setScreenBrightnessPercent(rounded)
                                        gestureHudIsVolume = false
                                        gestureHudPercent = rounded
                                        gestureHudLabel = "Parlaklık"
                                    }
                                    gestureHudNonce++
                                } else if (lockedAxis == 2) {
                                    change.consume()
                                }
                            }
                        )
                    }
            )
        }

        // LAYER 1: Buffering & Error Overlays
        if (isBuffering && !isInPipMode && !isSplashVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .background(Color.Black.copy(alpha = 0.36f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .claymorphicCard(
                            cornerRadius = 18.dp,
                            elevation = 8.dp,
                            surfaceColor = Color(0xCC111827)
                        )
                        .padding(horizontal = 22.dp, vertical = 16.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(38.dp),
                        color = NeonCyan,
                        strokeWidth = 3.dp
                    )
                    if (streamUrls.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "$playbackStatus (${currentSourceIndex + 1}/${streamUrls.size})",
                            color = SignalGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if ((playbackError != null || streamUrls.isEmpty()) && !isInPipMode && !isSplashVisible) {
            val statusMessage = playbackError ?: when {
                streamUrls.size > 1 ->
                    "Bu yayın akışı şu anda kullanılamıyor. Yeniden deneyebilir veya başka bir kaynak seçebilirsiniz."
                else ->
                    "Bu kanal için aktif yayın kaynağı bulunamadı."
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .widthIn(max = 390.dp)
                        .claymorphicCard(
                            cornerRadius = 20.dp,
                            elevation = 10.dp,
                            surfaceColor = Color(0xFF151D2C)
                        )
                        .padding(horizontal = 24.dp, vertical = 20.dp)
                ) {
                    val errorBadgeLabel = when {
                        streamUrls.isEmpty() -> "YAYIN YOK"
                        playbackError != null -> when {
                            playbackError.contains("401") || playbackError.contains("403") || playbackError.contains("407") ||
                                playbackError.contains("yetki", ignoreCase = true) ||
                                playbackError.contains("bölge", ignoreCase = true) -> "BÖLGE / YETKİ"
                            playbackError.contains("404") || playbackError.contains("410") ||
                                playbackError.contains("bulunamadı", ignoreCase = true) -> "YAYIN YOK"
                            else -> "ERİŞİM YOK"
                        }
                        else -> ChannelStreamStatus.shortBadgeTr(effectiveStatus)
                    }
                    Box(
                        modifier = Modifier
                            .testTag("player_error_status_badge")
                            .clip(RoundedCornerShape(6.dp))
                            .background(SignalGold.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = errorBadgeLabel,
                            color = SignalGold,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = statusMessage,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (streamUrls.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .claymorphicCard(
                                        cornerRadius = 12.dp,
                                        elevation = 5.dp,
                                        surfaceColor = Color(0xFF232B3A),
                                        accentTint = NeonCyan
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { playerController.retry() }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Yeniden Başlat", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        if (streamUrls.size > 1) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .claymorphicCard(
                                        cornerRadius = 12.dp,
                                        elevation = 5.dp,
                                        surfaceColor = Color(0xFF232B3A),
                                        accentTint = SignalGold
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { openSheet(PlayerSideSheet.SOURCES) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Kaynak Seç", color = SignalGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // LAYER 2: Sleek Non-Overlapping Top OSD Bar (respects cutouts & system navigation bar)
        AnimatedVisibility(
            visible = showOsd && !isSplashVisible && numericBuffer.isEmpty() && activeSheet == PlayerSideSheet.NONE && !isInPipMode,
            enter = fadeIn(tween(140)) + slideInVertically(tween(150)) { -it },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(2f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.35f), Color.Transparent)
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    var backFocused by remember { mutableStateOf(false) }
                    val backInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .testTag("player_back_button")
                            .size(38.dp)
                            .tactilePressScale(backInteraction, pressedScale = 0.90f)
                            .tvFocusGlow(isFocused = backFocused, cornerRadius = 19.dp, focusedScale = 1.08f, borderWidth = 2.dp)
                            .liquidGlassSurface(
                                cornerRadius = 19.dp,
                                elevation = 4.dp,
                                surfaceColor = Color(0xBD101928),
                                accentTint = if (backFocused) palette.focusRingPrimary else NeonCyan.copy(alpha = 0.25f),
                                borderWidth = 0.85.dp
                            )
                            .clip(CircleShape)
                            .onFocusChanged { backFocused = it.isFocused }
                            .clickable(
                                interactionSource = backInteraction,
                                indication = LocalIndication.current,
                                onClick = onBack
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri / Küçült",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Tapping the channel name pill directly opens the left channel & category list
                    var channelNameFocused by remember { mutableStateOf(false) }
                    val channelNameInteraction = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .testTag("player_channels_button")
                            .semantics { contentDescription = "Kanallar" }
                            .defaultMinSize(minHeight = 40.dp)
                            .tactilePressScale(channelNameInteraction, pressedScale = 0.96f)
                            .tvFocusGlow(
                                isFocused = channelNameFocused,
                                cornerRadius = 11.dp,
                                focusedScale = 1.04f,
                                borderWidth = 2.dp
                            )
                            .liquidGlassSurface(
                                cornerRadius = 11.dp,
                                elevation = 4.dp,
                                surfaceColor = if (channelNameFocused) Color(0xCC163252) else Color(0xBA0B1322),
                                accentTint = when {
                                    channelNameFocused -> SignalGold
                                    effectiveStatus == ChannelStreamStatus.WORKING -> NeonCyan.copy(alpha = 0.35f)
                                    else -> SignalGold.copy(alpha = 0.30f)
                                },
                                borderWidth = 0.9.dp
                            )
                            .clip(RoundedCornerShape(11.dp))
                            .onFocusChanged { channelNameFocused = it.isFocused }
                            .clickable(
                                interactionSource = channelNameInteraction,
                                indication = LocalIndication.current
                            ) { openSheet(PlayerSideSheet.CHANNELS) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        SkeuomorphicLedDot(
                            color = if (effectiveStatus == ChannelStreamStatus.WORKING) RoseLive else SignalGold,
                            isActive = isPlaying,
                            size = 6.5.dp
                        )
                        Text(
                            text = String.format("%02d", activeDisplayNumber),
                            color = SignalGold,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = channel.name,
                            color = if (channelNameFocused) SignalGold else Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp)
                        )
                        val cleanQuality = realResolution.takeIf { it.isNotBlank() }?.let {
                            when {
                                it.contains("2160") -> "4K"
                                it.contains("1080") -> "FHD"
                                it.contains("720") -> "HD"
                                else -> null
                            }
                        } ?: channel.quality.replace(" FHD", "").replace(" HD", "").takeIf { it.isNotBlank() }
                        if (!cleanQuality.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(NeonCyan.copy(alpha = 0.18f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = cleanQuality,
                                    color = NeonCyan,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = if (channelNameFocused) SignalGold else NeonCyan.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    if (!isNetworkOnline) {
                        Row(
                            modifier = Modifier
                                .testTag("player_offline_badge")
                                .clip(RoundedCornerShape(8.dp))
                                .background(SignalGold.copy(alpha = 0.18f))
                                .border(0.7.dp, SignalGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiOff,
                                contentDescription = "Çevrimdışı",
                                tint = SignalGold,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Çevrimdışı",
                                color = SignalGold,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (streamUrls.size > 1) {
                        var srcFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .testTag("player_source_picker_button")
                                .height(32.dp)
                                .tvFocusGlow(isFocused = srcFocused, cornerRadius = 10.dp, focusedScale = 1.07f, borderWidth = 2.dp)
                                .claymorphicCard(cornerRadius = 10.dp, elevation = 4.dp, surfaceColor = Color(0xD9111927))
                                .clip(RoundedCornerShape(10.dp))
                                .border(0.8.dp, SignalGold.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                .onFocusChanged { srcFocused = it.isFocused }
                                .clickable { openSheet(PlayerSideSheet.SOURCES) }
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Kaynak ${currentSourceIndex + 1}/${streamUrls.size}",
                                color = SignalGold,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    if (audioTracks.isNotEmpty() || subtitleTracks.isNotEmpty()) {
                        OsdCircleActionButton(
                            icon = Icons.Default.Subtitles,
                            contentDescription = "Ses ve Altyazı",
                            tint = SignalGold,
                            onClick = { openSheet(PlayerSideSheet.TRACKS) }
                        )
                    }

                    OsdCircleActionButton(
                        icon = if (playerController.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (playerController.isMuted) "Sesi Aç" else "Sessize Al",
                        tint = if (playerController.isMuted) RoseLive else Color.White,
                        modifier = Modifier.testTag("player_mute_button"),
                        onClick = {
                            osdInteractionNonce++
                            playerController.setMuted(!playerController.isMuted)
                        }
                    )

                    OsdCircleActionButton(
                        icon = if (channel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favori",
                        tint = if (channel.isFavorite) RoseLive else Color.White,
                        modifier = Modifier.testTag("player_favorite_button"),
                        onClick = {
                            osdInteractionNonce++
                            viewModel.toggleFavorite(channel)
                        }
                    )

                    if (canEnterPip) {
                        OsdCircleActionButton(
                            icon = Icons.Default.PictureInPictureAlt,
                            contentDescription = "Resim İçinde Resim",
                            tint = NeonCyan,
                            onClick = onEnterPip
                        )
                    }

                    // Single smart auto-sizing option in top-right (auto-detects ratio proportionally)
                    var aspectFocused by remember { mutableStateOf(false) }
                    val aspectInteraction = remember { MutableInteractionSource() }
                    val isAutoSizing = aspectRatioMode == 0
                    Row(
                        modifier = Modifier
                            .testTag("player_aspect_button")
                            .semantics { contentDescription = "Otomatik Boyutlandırma" }
                            .height(36.dp)
                            .tactilePressScale(aspectInteraction, pressedScale = 0.93f)
                            .tvFocusGlow(isFocused = aspectFocused, cornerRadius = 10.dp, focusedScale = 1.06f, borderWidth = 2.dp)
                            .liquidGlassSurface(
                                cornerRadius = 10.dp,
                                elevation = 4.dp,
                                surfaceColor = if (isAutoSizing) Color(0xCC0D2338) else Color(0xCC111927),
                                accentTint = if (aspectFocused) SignalGold else if (isAutoSizing) NeonCyan.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.25f),
                                borderWidth = 0.85.dp
                            )
                            .clip(RoundedCornerShape(10.dp))
                            .onFocusChanged { aspectFocused = it.isFocused }
                            .clickable(
                                interactionSource = aspectInteraction,
                                indication = LocalIndication.current
                            ) {
                                osdInteractionNonce++
                                viewModel.cycleAspectRatio()
                            }
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AspectRatio,
                            contentDescription = null,
                            tint = if (aspectFocused) SignalGold else if (isAutoSizing) NeonCyan else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = viewModel.aspectRatioModeLabel(aspectRatioMode),
                            color = if (aspectFocused) SignalGold else if (isAutoSizing) NeonCyan else Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }

                    var exitFocused by remember { mutableStateOf(false) }
                    val exitInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .testTag("player_fullscreen_exit_button")
                            .size(38.dp)
                            .tactilePressScale(exitInteraction, pressedScale = 0.90f)
                            .tvFocusGlow(isFocused = exitFocused, cornerRadius = 19.dp, focusedScale = 1.08f, borderWidth = 2.dp)
                            .liquidGlassSurface(
                                cornerRadius = 19.dp,
                                elevation = 4.dp,
                                surfaceColor = Color(0xCC0E2A40),
                                accentTint = NeonCyan,
                                borderWidth = 0.9.dp
                            )
                            .clip(CircleShape)
                            .onFocusChanged { exitFocused = it.isFocused }
                            .clickable(
                                interactionSource = exitInteraction,
                                indication = LocalIndication.current,
                                onClick = onBack
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FullscreenExit,
                            contentDescription = "Küçült",
                            tint = NeonCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // LAYER 1.9: Subtle Edge Quick-Zap Buttons for Touch Screens (Tablets & Phones)
        if (!playerController.deviceProfile.isTvDevice &&
            showOsd &&
            !isSplashVisible &&
            activeSheet == PlayerSideSheet.NONE &&
            !isInPipMode
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .zIndex(2f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Left))
                    .padding(start = 10.dp)
                    .testTag("player_quick_zap_prev")
                    .size(48.dp)
                    .liquidGlassSurface(
                        cornerRadius = 24.dp,
                        elevation = 6.dp,
                        surfaceColor = Color(0x7A091220),
                        accentTint = NeonCyan.copy(alpha = 0.28f),
                        borderWidth = 0.8.dp
                    )
                    .clip(CircleShape)
                    .clickable { triggerQuickZap(next = false, revealOsd = true) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = "Önceki Kanal",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .zIndex(2f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Right))
                    .padding(end = 10.dp)
                    .testTag("player_quick_zap_next")
                    .size(48.dp)
                    .liquidGlassSurface(
                        cornerRadius = 24.dp,
                        elevation = 6.dp,
                        surfaceColor = Color(0x7A091220),
                        accentTint = NeonCyan.copy(alpha = 0.28f),
                        borderWidth = 0.8.dp
                    )
                    .clip(CircleShape)
                    .clickable { triggerQuickZap(next = true, revealOsd = true) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Sonraki Kanal",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        // LAYER 2: Sleek Upgraded 3-Zone Bottom Transport Ribbon
        AnimatedVisibility(
            visible = showOsd && !isSplashVisible && numericBuffer.isEmpty() && activeSheet == PlayerSideSheet.NONE && !isInPipMode,
            enter = fadeIn(tween(140)) + slideInVertically(tween(150)) { it },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(2f)
        ) {
            val curProg = viewModel.currentPrograms[channel.id]
            val nextProg = viewModel.nextPrograms[channel.id]
            LaunchedEffect(showOsd, activeSheet, isSplashVisible) {
                if (playerController.deviceProfile.isTvDevice && showOsd && !isSplashVisible && activeSheet == PlayerSideSheet.NONE) {
                    runCatching { playPauseFocusRequester.requestFocus() }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xAD05080F), Color(0xF005080F))
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // LEFT SLOT: Concise EPG title + live progress bar + remaining min + next program hint
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { openSheet(PlayerSideSheet.CHANNELS) }
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val nowMs = System.currentTimeMillis()
                    if (curProg != null) {
                        val totalDur = (curProg.endTime - curProg.startTime).coerceAtLeast(1L)
                        val progress = ((nowMs - curProg.startTime).toFloat() / totalDur.toFloat()).coerceIn(0f, 1f)
                        val remMin = ((curProg.endTime - nowMs) / 60_000L).coerceAtLeast(1L)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = curProg.title,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "${remMin} dk",
                                color = SignalGold,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progress)
                                    .background(Brush.horizontalGradient(listOf(NeonCyan, SignalGold)))
                            )
                        }
                    } else {
                        Text(
                            text = "$activeDisplayNumber  ${channel.name}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = nextProg?.let { "Sonraki: ${it.title}" } ?: "${channel.groupName} • Listeyi aç",
                        color = NeonCyan.copy(alpha = 0.90f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // CENTER SLOT: Balanced Spatial Liquid Glass Transport Dock
                Row(
                    modifier = Modifier
                        .liquidGlassSurface(
                            cornerRadius = 28.dp,
                            elevation = 10.dp,
                            surfaceColor = Color(0xD40D1626),
                            accentTint = NeonCyan.copy(alpha = 0.40f),
                            borderWidth = 0.95.dp
                        )
                        .clip(RoundedCornerShape(28.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var prevFocused by remember { mutableStateOf(false) }
                    val prevInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .testTag("player_prev_button")
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .tactilePressScale(prevInteraction, pressedScale = 0.90f)
                            .tvFocusGlow(isFocused = prevFocused, cornerRadius = 20.dp, focusedScale = 1.10f, borderWidth = 2.dp)
                            .liquidGlassSurface(
                                cornerRadius = 20.dp,
                                elevation = 3.dp,
                                surfaceColor = Color(0xA619263D),
                                accentTint = if (prevFocused) SignalGold else null,
                                borderWidth = 0.8.dp
                            )
                            .clip(CircleShape)
                            .onFocusChanged { prevFocused = it.isFocused }
                            .clickable(
                                interactionSource = prevInteraction,
                                indication = LocalIndication.current
                            ) { triggerQuickZap(next = false, revealOsd = true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Önceki Kanal",
                            tint = if (prevFocused) SignalGold else Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    var playFocused by remember { mutableStateOf(false) }
                    val playInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .testTag("player_play_pause_button")
                            .focusRequester(playPauseFocusRequester)
                            .size(48.dp)
                            .tactilePressScale(playInteraction, pressedScale = 0.90f)
                            .tvFocusGlow(isFocused = playFocused, cornerRadius = 24.dp, focusedScale = 1.10f, borderWidth = 2.2.dp)
                            .liquidGlassSurface(
                                cornerRadius = 24.dp,
                                elevation = 7.dp,
                                surfaceColor = NeonCyan.copy(alpha = 0.92f),
                                accentTint = Color.White,
                                borderWidth = 1.dp
                            )
                            .clip(CircleShape)
                            .onFocusChanged { playFocused = it.isFocused }
                            .clickable(
                                interactionSource = playInteraction,
                                indication = LocalIndication.current
                            ) {
                                osdInteractionNonce++
                                viewModel.togglePlayPause()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                            tint = Color(0xFF040810),
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    var nextFocused by remember { mutableStateOf(false) }
                    val nextInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .testTag("player_next_button")
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .tactilePressScale(nextInteraction, pressedScale = 0.90f)
                            .tvFocusGlow(isFocused = nextFocused, cornerRadius = 20.dp, focusedScale = 1.10f, borderWidth = 2.dp)
                            .liquidGlassSurface(
                                cornerRadius = 20.dp,
                                elevation = 3.dp,
                                surfaceColor = Color(0xA619263D),
                                accentTint = if (nextFocused) SignalGold else null,
                                borderWidth = 0.8.dp
                            )
                            .clip(CircleShape)
                            .onFocusChanged { nextFocused = it.isFocused }
                            .clickable(
                                interactionSource = nextInteraction,
                                indication = LocalIndication.current
                            ) { triggerQuickZap(next = true, revealOsd = true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Sonraki Kanal",
                            tint = if (nextFocused) SignalGold else Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                // RIGHT SLOT: Quick controls (Backup Source, Aspect Ratio, Mute, Channels) + Sleep Timer & Resolution
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (streamUrls.size > 1) {
                            Box(
                                modifier = Modifier
                                    .testTag("player_bottom_source_chip")
                                    .minimumInteractiveComponentSize()
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(SignalGold.copy(alpha = 0.18f))
                                    .border(0.75.dp, SignalGold.copy(alpha = 0.60f), RoundedCornerShape(9.dp))
                                    .clickable {
                                        osdInteractionNonce++
                                        openSheet(PlayerSideSheet.SOURCES)
                                    }
                                    .padding(horizontal = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = "Yedek Kaynak",
                                        tint = SignalGold,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "${currentSourceIndex + 1}/${streamUrls.size}",
                                        color = SignalGold,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }

                        var bottomAspectFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .testTag("player_bottom_aspect_button")
                                .minimumInteractiveComponentSize()
                                .size(32.dp)
                                .tvFocusGlow(isFocused = bottomAspectFocused, cornerRadius = 16.dp, focusedScale = 1.1f, borderWidth = 1.6.dp)
                                .liquidGlassSurface(
                                    cornerRadius = 16.dp,
                                    elevation = 2.dp,
                                    surfaceColor = Color(0xA6121C2E),
                                    accentTint = if (aspectRatioMode == 0) NeonCyan.copy(alpha = 0.4f) else null,
                                    borderWidth = 0.75.dp
                                )
                                .clip(CircleShape)
                                .onFocusChanged { bottomAspectFocused = it.isFocused }
                                .clickable {
                                    osdInteractionNonce++
                                    viewModel.cycleAspectRatio()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AspectRatio,
                                contentDescription = "Ekran Boyutu",
                                tint = if (aspectRatioMode == 0) NeonCyan else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        var bottomMuteFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .testTag("player_bottom_mute_button")
                                .minimumInteractiveComponentSize()
                                .size(32.dp)
                                .tvFocusGlow(isFocused = bottomMuteFocused, cornerRadius = 16.dp, focusedScale = 1.1f, borderWidth = 1.6.dp)
                                .liquidGlassSurface(
                                    cornerRadius = 16.dp,
                                    elevation = 2.dp,
                                    surfaceColor = Color(0xA6121C2E),
                                    accentTint = if (playerController.isMuted) RoseLive.copy(alpha = 0.45f) else null,
                                    borderWidth = 0.75.dp
                                )
                                .clip(CircleShape)
                                .onFocusChanged { bottomMuteFocused = it.isFocused }
                                .clickable {
                                    osdInteractionNonce++
                                    playerController.setMuted(!playerController.isMuted)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (playerController.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (playerController.isMuted) "Sesi Aç" else "Sessize Al",
                                tint = if (playerController.isMuted) RoseLive else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        var bottomChannelsFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .testTag("player_bottom_channels_button")
                                .minimumInteractiveComponentSize()
                                .size(32.dp)
                                .tvFocusGlow(isFocused = bottomChannelsFocused, cornerRadius = 16.dp, focusedScale = 1.1f, borderWidth = 1.6.dp)
                                .liquidGlassSurface(
                                    cornerRadius = 16.dp,
                                    elevation = 2.dp,
                                    surfaceColor = Color(0xA6121C2E),
                                    accentTint = NeonCyan.copy(alpha = 0.35f),
                                    borderWidth = 0.75.dp
                                )
                                .clip(CircleShape)
                                .onFocusChanged { bottomChannelsFocused = it.isFocused }
                                .clickable { openSheet(PlayerSideSheet.CHANNELS) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                contentDescription = "Kanal Listesi",
                                tint = NeonCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        sleepTimerRemainingSecs?.let { secs ->
                            Row(
                                modifier = Modifier
                                    .testTag("player_sleep_timer_badge")
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(SignalGold.copy(alpha = 0.20f))
                                    .border(0.7.dp, SignalGold.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                                    .clickable { viewModel.setSleepTimer(0) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = "Uyku Zamanlayıcısı",
                                    tint = SignalGold,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = String.format("%02d:%02d", secs / 60, secs % 60),
                                    color = SignalGold,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        if (realResolution.isNotBlank()) {
                            Text(
                                text = realResolution,
                                color = NeonCyan.copy(alpha = 0.85f),
                                fontSize = 9.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // LAYER 3B: Transient Liquid Glass Touch Gesture HUD (Volume / Brightness)
        AnimatedVisibility(
            visible = gestureHudLabel != null && !isInPipMode,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.Center)
                .zIndex(3.5f)
        ) {
            Row(
                modifier = Modifier
                    .testTag("player_gesture_hud")
                    .liquidGlassSurface(
                        cornerRadius = 16.dp,
                        elevation = 8.dp,
                        surfaceColor = Color(0xD40A1220),
                        accentTint = if (gestureHudIsVolume) NeonCyan else SignalGold,
                        borderWidth = 1.dp
                    )
                    .clip(RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = when {
                        !gestureHudIsVolume -> Icons.Rounded.BrightnessHigh
                        gestureHudPercent == 0 -> Icons.AutoMirrored.Rounded.VolumeOff
                        else -> Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = gestureHudLabel ?: "",
                    tint = if (gestureHudIsVolume) NeonCyan else SignalGold,
                    modifier = Modifier.size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${gestureHudLabel ?: ""} %$gestureHudPercent",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Box(
                        modifier = Modifier
                            .width(104.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.18f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((gestureHudPercent / 100f).coerceIn(0f, 1f))
                                .background(if (gestureHudIsVolume) NeonCyan else SignalGold)
                        )
                    }
                }
            }
        }

        // LAYER 3C: Transient Channel Zap HUD (Swipe / D-pad Left-Right Feedback)
        AnimatedVisibility(
            visible = zapHudDirection != null && !isInPipMode,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 62.dp)
                .zIndex(3.6f)
        ) {
            Row(
                modifier = Modifier
                    .testTag("player_zap_hud")
                    .liquidGlassSurface(
                        cornerRadius = 18.dp,
                        elevation = 8.dp,
                        surfaceColor = Color(0xD90A1220),
                        accentTint = SignalGold,
                        borderWidth = 0.95.dp
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = zapHudDirection ?: "Kanal Geçişi",
                    tint = SignalGold,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${zapHudDirection ?: ""} • $activeDisplayNumber ${channel.name}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // LAYER 3: Clean Translucent Numeric Zapping HUD
        if (numericBuffer.isNotEmpty() && !isInPipMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(3f)
                    .statusBarsPadding()
                    .padding(20.dp)
                    .claymorphicCard(
                        cornerRadius = 14.dp,
                        elevation = 8.dp,
                        surfaceColor = Color(0xD90A0E14)
                    )
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 20.dp, vertical = 9.dp)
            ) {
                Text(
                    text = numericBuffer,
                    color = SignalGold,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp
                )
            }
        }

        // LAYER 4: Subtle scrim (keeps live playback clearly visible while Satellite/Category OSD is open)
        AnimatedVisibility(
            visible = activeSheet != PlayerSideSheet.NONE && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(4f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.Black.copy(
                            alpha = if (activeSheet == PlayerSideSheet.CHANNELS) 0.24f else 0.48f
                        )
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { activeSheet = PlayerSideSheet.NONE }
            )
        }

        // LAYER 5A: Track Picker Side Sheet (Right, exclusive)
        AnimatedVisibility(
            visible = activeSheet == PlayerSideSheet.TRACKS && !isInPipMode,
            enter = fadeIn() + slideInHorizontally { it },
            exit = fadeOut() + slideOutHorizontally { it },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .zIndex(5f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(296.dp)
                    .claymorphicCard(
                        cornerRadius = 20.dp,
                        elevation = 12.dp,
                        surfaceColor = palette.surface.copy(alpha = 0.98f)
                    )
                    .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(14.dp)
                ) {
                    SheetHeaderBar(
                        title = "Ses ve Altyazı Seçimi",
                        accent = palette.accentPrimary,
                        onClose = { activeSheet = PlayerSideSheet.NONE }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        if (audioTracks.isNotEmpty()) {
                            item {
                                Text(
                                    text = "SES PARÇALARI",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = palette.accentSecondary
                                )
                            }
                            itemsIndexed(audioTracks) { _, track ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .claymorphicCard(
                                            cornerRadius = 11.dp,
                                            elevation = 3.dp,
                                            surfaceColor = if (track.isSelected) palette.pressed else palette.surface,
                                            isPressed = track.isSelected,
                                            accentTint = if (track.isSelected) palette.accentPrimary else null
                                        )
                                        .clip(RoundedCornerShape(11.dp))
                                        .clickable {
                                            playerController.selectAudioTrack(track)
                                            activeSheet = PlayerSideSheet.NONE
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SkeuomorphicLedDot(
                                        color = if (track.isSelected) palette.accentPrimary else palette.accentSecondary,
                                        isActive = track.isSelected,
                                        size = 8.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = track.label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (track.isSelected) palette.accentPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (subtitleTracks.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "ALTYAZILAR",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = palette.accentSecondary
                                )
                            }
                            item {
                                val noneSelected = subtitleTracks.none { it.isSelected }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .claymorphicCard(
                                            cornerRadius = 11.dp,
                                            elevation = 3.dp,
                                            surfaceColor = if (noneSelected) palette.pressed else palette.surface,
                                            isPressed = noneSelected
                                        )
                                        .clip(RoundedCornerShape(11.dp))
                                        .clickable {
                                            playerController.selectSubtitleTrack(null)
                                            activeSheet = PlayerSideSheet.NONE
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SkeuomorphicLedDot(color = palette.accentSecondary, isActive = noneSelected, size = 8.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Altyazı Kapalı", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            itemsIndexed(subtitleTracks) { _, sub ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .claymorphicCard(
                                            cornerRadius = 11.dp,
                                            elevation = 3.dp,
                                            surfaceColor = if (sub.isSelected) palette.pressed else palette.surface,
                                            isPressed = sub.isSelected,
                                            accentTint = if (sub.isSelected) palette.accentPrimary else null
                                        )
                                        .clip(RoundedCornerShape(11.dp))
                                        .clickable {
                                            playerController.selectSubtitleTrack(sub)
                                            activeSheet = PlayerSideSheet.NONE
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SkeuomorphicLedDot(color = palette.accentPrimary, isActive = sub.isSelected, size = 8.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = sub.label,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (sub.isSelected) palette.accentPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // LAYER 5B: Source Picker Side Sheet (Right, exclusive)
        AnimatedVisibility(
            visible = activeSheet == PlayerSideSheet.SOURCES && !isInPipMode,
            enter = fadeIn() + slideInHorizontally { it },
            exit = fadeOut() + slideOutHorizontally { it },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .zIndex(5f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(300.dp)
                    .claymorphicCard(
                        cornerRadius = 20.dp,
                        elevation = 12.dp,
                        surfaceColor = palette.surface.copy(alpha = 0.98f)
                    )
                    .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(14.dp)
                ) {
                    SheetHeaderBar(
                        title = "Manuel Kaynak Seçimi (${streamUrls.size})",
                        accent = palette.accentSecondary,
                        onClose = { activeSheet = PlayerSideSheet.NONE }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(streamUrls) { idx, srcUrl ->
                            val isActive = idx == currentSourceIndex
                            val health = healthMap[srcUrl]
                            val score = health?.qualityScore ?: StreamQualityScorer.computeScore(health, srcUrl)
                            val isOpen = StreamQualityScorer.isCircuitOpen(health)
                            var srcRowFocused by remember { mutableStateOf(false) }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusGlow(isFocused = srcRowFocused, cornerRadius = 11.dp, focusedScale = 1.03f, borderWidth = 2.dp)
                                    .claymorphicCard(
                                        cornerRadius = 11.dp,
                                        elevation = 3.dp,
                                        surfaceColor = when {
                                            srcRowFocused -> palette.raised
                                            isActive -> palette.pressed
                                            else -> palette.surface
                                        },
                                        isPressed = isActive && !srcRowFocused,
                                        accentTint = if (isActive) palette.accentPrimary else null
                                    )
                                    .clip(RoundedCornerShape(11.dp))
                                    .onFocusChanged { srcRowFocused = it.isFocused }
                                    .clickable {
                                        playerController.switchToSource(idx)
                                        activeSheet = PlayerSideSheet.NONE
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SkeuomorphicLedDot(
                                    color = when {
                                        isActive -> palette.accentPrimary
                                        isOpen -> palette.accentDanger
                                        score >= 70f -> palette.accentSuccess
                                        else -> palette.accentSecondary
                                    },
                                    isActive = true,
                                    size = 8.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Kaynak ${idx + 1} • Skor ${score.toInt()}/100",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (srcRowFocused) palette.focusRingPrimary else if (isActive) palette.accentPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = srcUrl,
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // LAYER 5C: Dual-Layer Fullscreen Satellite + Categories OSD (Left, stays open on zap & auto-closes after 7s)
        AnimatedVisibility(
            visible = activeSheet == PlayerSideSheet.CHANNELS && !isInPipMode,
            enter = fadeIn(tween(140)) + slideInHorizontally(tween(160)) { -it },
            exit = fadeOut(tween(120)) + slideOutHorizontally(tween(130)) { -it },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .zIndex(5f)
        ) {
            val channelListState = rememberLazyListState()
            val categoryListState = rememberLazyListState()
            val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
            var focusedChannelInSheet by remember { mutableStateOf<Channel?>(null) }
            val activeEpgChannel = focusedChannelInSheet ?: channel

            // Reset 7-second auto-close timer whenever user interacts, scrolls, or opens reorder modal
            LaunchedEffect(
                activeSheet,
                sheetInteractionNonce,
                channelListState.isScrollInProgress,
                categoryListState.isScrollInProgress,
                reorderTargetChannel
            ) {
                if (activeSheet == PlayerSideSheet.CHANNELS &&
                    !channelListState.isScrollInProgress &&
                    !categoryListState.isScrollInProgress &&
                    reorderTargetChannel == null
                ) {
                    for (sec in 7 downTo 1) {
                        autoCloseRemainingSec = sec
                        delay(1000L)
                    }
                    activeSheet = PlayerSideSheet.NONE
                } else {
                    autoCloseRemainingSec = 7
                }
            }

            // Scroll to current channel or active category cleanly on open / category switch
            LaunchedEffect(activeCategoryTab, overlayChannels.size) {
                val idx = overlayChannels.indexOfFirst { it.id == channel.id }
                if (idx >= 0) {
                    channelListState.scrollToItem((idx - 2).coerceAtLeast(0))
                }
            }
            LaunchedEffect(activeCategoryTab) {
                val catIdx = overlayCategoryTabs.indexOf(activeCategoryTab)
                if (catIdx >= 0) {
                    categoryListState.scrollToItem((catIdx - 2).coerceAtLeast(0))
                }
            }

            Row(
                modifier = Modifier
                    .testTag("fullscreen_uydu_overlay")
                    .fillMaxHeight()
                    .widthIn(max = 436.dp)
                    .fillMaxWidth(0.92f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            sheetInteractionNonce++
                        }
                        false
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // BACK LAYER: Spatial Liquid Glass Categories Strip
                Column(
                    modifier = Modifier
                        .testTag("fullscreen_category_pane")
                        .focusRequester(categoryPaneFocusRequester)
                        .focusProperties { right = satellitePaneFocusRequester }
                        .fillMaxHeight()
                        .padding(vertical = 8.dp)
                        .width(108.dp)
                        .liquidGlassSurface(
                            cornerRadius = 16.dp,
                            elevation = 8.dp,
                            surfaceColor = Color(0xC2060B15),
                            accentTint = activeCategoryTab.genreAccent().copy(alpha = 0.28f),
                            borderWidth = 0.9.dp
                        )
                        .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                        .clickable(enabled = false) {}
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "KATEGORİLER",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SignalGold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                    )
                    LazyColumn(
                        state = categoryListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        contentPadding = PaddingValues(vertical = 3.dp)
                    ) {
                        itemsIndexed(
                            items = overlayCategoryTabs,
                            key = { _, t -> "fs_cat_${t.name}" }
                        ) { _, tab ->
                            val isSelectedCat = tab == activeCategoryTab
                            val accent = tab.genreAccent()
                            var catFocused by remember { mutableStateOf(false) }

                            Row(
                                modifier = Modifier
                                    .testTag("fs_category_${tab.name}")
                                    .fillMaxWidth()
                                    .height(35.dp)
                                    .tvFocusGlow(
                                        isFocused = catFocused,
                                        cornerRadius = 10.dp,
                                        focusedScale = 1.05f,
                                        borderWidth = 2.dp,
                                        glowColorPrimary = SignalGold,
                                        glowColorSecondary = accent
                                    )
                                    .liquidGlassSurface(
                                        cornerRadius = 10.dp,
                                        elevation = if (isSelectedCat || catFocused) 4.dp else 1.5.dp,
                                        surfaceColor = when {
                                            catFocused -> accent.copy(alpha = 0.34f)
                                            isSelectedCat -> accent.copy(alpha = 0.22f)
                                            else -> Color(0x9E0E1729)
                                        },
                                        isPressed = isSelectedCat && !catFocused,
                                        accentTint = if (isSelectedCat || catFocused) accent else null,
                                        borderWidth = if (isSelectedCat || catFocused) 0.95.dp else 0.6.dp
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .onFocusChanged {
                                        catFocused = it.isFocused
                                        if (it.isFocused) sheetInteractionNonce++
                                    }
                                    .clickable {
                                        viewModel.setActiveCategory(tab)
                                        sheetInteractionNonce++
                                    }
                                    .padding(horizontal = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                LiquidGlassIconOrb(
                                    icon = tab.icon(active = isSelectedCat || catFocused),
                                    contentDescription = tab.label,
                                    accentColor = accent,
                                    isActive = isSelectedCat,
                                    isFocused = catFocused,
                                    orbSize = 18.dp,
                                    iconSize = 10.5.dp,
                                    cornerRadius = 6.dp
                                )
                                Text(
                                    text = tab.shortRailLabel(),
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelectedCat || catFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (catFocused) Color.White else if (isSelectedCat) accent else Color(0xFFD6E1F0),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // FRONT LAYER: Spatial Liquid Glass Satellite Channel List
                Column(
                    modifier = Modifier
                        .testTag("fullscreen_satellite_pane")
                        .focusRequester(satellitePaneFocusRequester)
                        .focusProperties { left = categoryPaneFocusRequester }
                        .weight(1f)
                        .fillMaxHeight()
                        .liquidGlassSurface(
                            cornerRadius = 16.dp,
                            elevation = 12.dp,
                            surfaceColor = Color(0xDB08101E),
                            accentTint = NeonCyan.copy(alpha = 0.28f),
                            borderWidth = 1.dp
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = false) {}
                ) {
                    // Uydu OSD Top Header Ribbon + 5-second countdown indicator
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF0E2140), Color(0xFF091529))
                                )
                            )
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SatelliteAlt,
                                contentDescription = "Uydu",
                                tint = SignalGold,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "TÜRKSAT • ${activeCategoryTab.label.uppercase(Locale("tr", "TR"))}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .testTag("fullscreen_autoclose_badge")
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFF13294B))
                                    .border(0.6.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                            ) {
                                Text(
                                    text = "${autoCloseRemainingSec}sn",
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = NeonCyan
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF16233B))
                                    .clickable { activeSheet = PlayerSideSheet.NONE },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Kapat",
                                    tint = Color(0xFFCBD5E1),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }

                    // Slim animated 7s progress filament
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(Color(0xFF10203A))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((autoCloseRemainingSec / 7f).coerceIn(0f, 1f))
                                .background(Brush.horizontalGradient(listOf(NeonCyan, SignalGold)))
                        )
                    }

                    // Uydu Numbered Channel Rows (selecting a channel keeps the list open and resets 7s timer!)
                    val fsKeys = remember(overlayChannels) {
                        val seen = HashSet<String>(overlayChannels.size)
                        overlayChannels.mapIndexed { idx, ch ->
                            if (seen.add(ch.id)) ch.id else "${ch.id}#$idx"
                        }
                    }
                    LazyColumn(
                        state = channelListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        itemsIndexed(
                            items = overlayChannels,
                            key = { idx, ch -> "fs_uydu_${fsKeys.getOrElse(idx) { ch.id }}" },
                            contentType = { _, _ -> "fs_uydu_row" }
                        ) { index, item ->
                            FullscreenUyduRow(
                                index = index,
                                item = item,
                                isItemActive = item.id == channel.id,
                                streamHealth = streamHealthMap[item.url],
                                onFocusGained = {
                                    focusedChannelInSheet = item
                                    sheetInteractionNonce++
                                },
                                onSelect = {
                                    viewModel.selectChannel(item)
                                    // Keep list open! Only reset 5-second auto-close timer.
                                    sheetInteractionNonce++
                                },
                                onToggleFavorite = {
                                    viewModel.toggleFavorite(item)
                                    sheetInteractionNonce++
                                },
                                onLongPress = {
                                    reorderTargetChannel = item
                                    sheetInteractionNonce++
                                }
                            )
                        }
                    }

                    // Bottom Satellite Now / Next EPG Info Bar (only rendered when real EPG data exists)
                    val curProg = viewModel.currentPrograms[activeEpgChannel.id]
                    val nextProg = viewModel.nextPrograms[activeEpgChannel.id]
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
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(1.5.dp)
                        ) {
                            if (curProg != null) {
                                Text(
                                    text = "ŞİMDİ [${timeFmt.format(Date(curProg.startTime))}]: ${curProg.title}",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFDE047),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (nextProg != null) {
                                Text(
                                    text = "SONRAKİ [${timeFmt.format(Date(nextProg.startTime))}]: ${nextProg.title}",
                                    fontSize = 8.5.sp,
                                    color = Color(0xFF94A3B8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0A1426))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "İpucu: Sıralamak veya favoriye eklemek için kanala basılı tutun",
                                fontSize = 8.5.sp,
                                color = Color(0xFF94A3B8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        reorderTargetChannel?.let { target ->
            val currentPos = overlayChannels.indexOfFirst { it.id == target.id }.let { if (it >= 0) it + 1 else 1 }
            ChannelReorderActionDialog(
                channel = target,
                currentPosition = currentPos,
                totalCount = overlayChannels.size.coerceAtLeast(1),
                hasCustomOrder = customChannelOrder.isNotEmpty(),
                hapticEnabled = hapticEnabled,
                onMove = { dir ->
                    viewModel.moveChannelInCategory(target.id, activeCategoryTab, dir)
                    sheetInteractionNonce++
                },
                onToggleFavorite = {
                    viewModel.toggleFavorite(target)
                    sheetInteractionNonce++
                },
                onResetOrder = {
                    viewModel.resetCustomChannelOrder()
                    sheetInteractionNonce++
                },
                onDismiss = {
                    reorderTargetChannel = null
                    sheetInteractionNonce++
                }
            )
        }
    }
}

@Composable
private fun OsdCircleActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(36.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.90f)
            .tvFocusGlow(isFocused = focused, cornerRadius = 18.dp, focusedScale = 1.08f, borderWidth = 2.dp)
            .liquidGlassSurface(
                cornerRadius = 18.dp,
                elevation = 4.dp,
                surfaceColor = Color(0xBD101928),
                accentTint = if (focused) SignalGold else tint.copy(alpha = 0.40f),
                borderWidth = 0.85.dp
            )
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) SignalGold else tint,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun SheetHeaderBar(
    title: String,
    accent: Color,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicInset(cornerRadius = 10.dp, depth = 2.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.sp,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(26.dp)
                .claymorphicCard(cornerRadius = 13.dp, elevation = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Kapat",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

private val FsUyduFocusBrush = Brush.horizontalGradient(listOf(Color(0xFF0E4A7A), Color(0xFF14355E)))
private val FsUyduActiveBrush = Brush.horizontalGradient(listOf(Color(0xFF103258), Color(0xFF0C2240)))
private val FsUyduEvenColor = Color(0xFF0B1322)
private val FsUyduOddColor = Color(0xFF080F1C)

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullscreenUyduRow(
    index: Int,
    item: Channel,
    isItemActive: Boolean,
    streamHealth: StreamHealthEntity?,
    onFocusGained: () -> Unit,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLongPress: () -> Unit = onToggleFavorite
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    var rowFocused by remember { mutableStateOf(false) }

    val isHealthVerified = streamHealth != null &&
        streamHealth.successCount > 0 &&
        !StreamQualityScorer.isKnownInactive(streamHealth)

    val rowBgModifier = when {
        rowFocused -> Modifier.background(FsUyduFocusBrush)
        isItemActive -> Modifier.background(FsUyduActiveBrush)
        index % 2 == 0 -> Modifier.background(FsUyduEvenColor)
        else -> Modifier.background(FsUyduOddColor)
    }

    Row(
        modifier = Modifier
            .testTag("fs_uydu_row_${item.id}")
            .fillMaxWidth()
            .height(40.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.985f)
            .then(rowBgModifier)
            .then(
                when {
                    rowFocused -> Modifier.border(1.1.dp, SignalGold)
                    isItemActive -> Modifier.border(0.8.dp, NeonCyan.copy(alpha = 0.6f))
                    else -> Modifier
                }
            )
            .onFocusChanged {
                rowFocused = it.isFocused
                if (it.isFocused) onFocusGained()
            }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Menu) {
                    onLongPress()
                    true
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
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(
                    when {
                        rowFocused -> SignalGold
                        isItemActive -> NeonCyan
                        else -> Color.Transparent
                    }
                )
        )

        Spacer(modifier = Modifier.width(5.dp))

        Text(
            text = "${index + 1}",
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            color = when {
                rowFocused -> SignalGold
                isItemActive -> NeonCyan
                else -> Color(0xFF94A3B8)
            },
            modifier = Modifier.widthIn(min = 22.dp)
        )

        Spacer(modifier = Modifier.width(6.dp))

        ChannelLogoBadge(
            channel = item,
            cornerRadius = 5.dp,
            modifier = Modifier
                .width(32.dp)
                .height(21.dp)
        )

        Spacer(modifier = Modifier.width(6.dp))

        Text(
            text = item.name,
            fontSize = 11.sp,
            fontWeight = if (isItemActive || rowFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (rowFocused) Color.White else if (isItemActive) NeonCyan else Color(0xFFE2E8F0),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (isHealthVerified) {
            Box(
                modifier = Modifier
                    .size(4.5.dp)
                    .clip(CircleShape)
                    .background(palette.accentSuccess)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }

        val favInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(30.dp)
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
                imageVector = if (item.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = "Favori",
                tint = if (item.isFavorite) SignalGold else Color(0xFF64748B),
                modifier = Modifier.size(12.5.dp)
            )
        }
    }
}
