@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.ui

import kotlinx.coroutines.withContext

import kotlinx.coroutines.Dispatchers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.Channel
import com.example.data.ChannelStreamStatus
import com.example.data.EpgProgram
import com.example.data.NexusSearchHit
import com.example.ui.theme.LavenderViolet
import com.example.ui.theme.LocalNeumorphicPalette
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoseLive
import com.example.ui.theme.SignalGold
import com.example.utils.DeviceProfileData
import com.example.utils.SharedPlayerController
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun SmartCategoryTab.icon(active: Boolean = true): ImageVector = when (this) {
    SmartCategoryTab.ALL -> if (active) Icons.Rounded.LiveTv else Icons.Outlined.LiveTv
    SmartCategoryTab.FAVORITES -> if (active) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder
    SmartCategoryTab.RECENT -> if (active) Icons.Rounded.History else Icons.Outlined.History
    SmartCategoryTab.GENEL -> if (active) Icons.Rounded.Tv else Icons.Outlined.Tv
    SmartCategoryTab.SPOR -> if (active) Icons.Rounded.SportsSoccer else Icons.Outlined.SportsSoccer
    SmartCategoryTab.HABER -> if (active) Icons.Rounded.Newspaper else Icons.Outlined.Newspaper
    SmartCategoryTab.SINEMA -> if (active) Icons.Rounded.Theaters else Icons.Outlined.Theaters
    SmartCategoryTab.DIZI -> if (active) Icons.Rounded.LocalMovies else Icons.Outlined.LocalMovies
    SmartCategoryTab.BELGESEL -> if (active) Icons.Rounded.Explore else Icons.Outlined.Explore
    SmartCategoryTab.COCUK -> if (active) Icons.Rounded.ChildCare else Icons.Outlined.ChildCare
    SmartCategoryTab.MUZIK -> if (active) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic
    SmartCategoryTab.YEREL -> if (active) Icons.Rounded.LocationOn else Icons.Outlined.LocationOn
    SmartCategoryTab.DUNYA -> if (active) Icons.Rounded.Public else Icons.Outlined.Public
    SmartCategoryTab.RADYO -> if (active) Icons.Rounded.Radio else Icons.Outlined.Radio
    SmartCategoryTab.VOD -> if (active) Icons.Rounded.VideoLibrary else Icons.Outlined.VideoLibrary
    SmartCategoryTab.EPG -> if (active) Icons.AutoMirrored.Rounded.EventNote else Icons.AutoMirrored.Outlined.EventNote
}

internal fun SmartCategoryTab.genreAccent(): Color = when (this) {
    SmartCategoryTab.ALL -> NeonCyan
    SmartCategoryTab.FAVORITES -> RoseLive
    SmartCategoryTab.RECENT -> Color(0xFF38BDF8)
    SmartCategoryTab.GENEL -> Color(0xFF38BDF8)
    SmartCategoryTab.SPOR -> Color(0xFF22C55E)
    SmartCategoryTab.HABER -> Color(0xFFFB923C)
    SmartCategoryTab.SINEMA -> LavenderViolet
    SmartCategoryTab.DIZI -> Color(0xFFF472B6)
    SmartCategoryTab.BELGESEL -> Color(0xFF2DD4BF)
    SmartCategoryTab.COCUK -> SignalGold
    SmartCategoryTab.MUZIK -> Color(0xFFE879F9)
    SmartCategoryTab.YEREL -> Color(0xFF34D399)
    SmartCategoryTab.DUNYA -> Color(0xFF06B6D4)
    SmartCategoryTab.RADYO -> Color(0xFFA78BFA)
    SmartCategoryTab.VOD -> Color(0xFFFB7185)
    SmartCategoryTab.EPG -> Color(0xFF2DD4BF)
}

internal fun SmartCategoryTab.shortRailLabel(): String = when (this) {
    SmartCategoryTab.ALL -> "Canlı"
    SmartCategoryTab.FAVORITES -> "Favori"
    SmartCategoryTab.RECENT -> "Son"
    SmartCategoryTab.GENEL -> "Ulusal"
    SmartCategoryTab.SPOR -> "Spor"
    SmartCategoryTab.HABER -> "Haber"
    SmartCategoryTab.SINEMA -> "Sinema"
    SmartCategoryTab.DIZI -> "Dizi"
    SmartCategoryTab.BELGESEL -> "Belge"
    SmartCategoryTab.COCUK -> "Çocuk"
    SmartCategoryTab.MUZIK -> "Müzik"
    SmartCategoryTab.YEREL -> "Yerel"
    SmartCategoryTab.DUNYA -> "Yabancı"
    SmartCategoryTab.RADYO -> "Radyo"
    SmartCategoryTab.VOD -> "VOD"
    SmartCategoryTab.EPG -> "Rehber"
}

@Composable
fun BrowseView(
    viewModel: MainViewModel,
    playerController: SharedPlayerController,
    deviceProfile: DeviceProfileData = playerController.deviceProfile,
    isSplashVisible: Boolean = false,
    onSelectChannel: (Channel) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit = {}
) {
    val palette = LocalNeumorphicPalette.current
    val allChannels by viewModel.allChannels.collectAsState()
    val favorites by viewModel.favoriteChannels.collectAsState()
    val recentChannels by viewModel.recentChannels.collectAsState()
    val selectedChannel by viewModel.selectedChannel.collectAsState()
    val selectedTab by viewModel.activeCategoryTab.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val pinHash by viewModel.pinHash.collectAsState()
    val isSyncingSources by viewModel.isSyncingSources.collectAsState()
    val liveSourcesStatus by viewModel.liveSourcesStatus.collectAsState()
    val streamHealthMap by viewModel.streamHealthMap.collectAsState()
    val prefetchStatus by viewModel.prefetchStatus.collectAsState()
    val isInternationalEnabled by viewModel.isInternationalEnabled.collectAsState()
    val isVodEnabled by viewModel.isVodEnabled.collectAsState()
    val isHideDeadEnabled by viewModel.isHideDeadFeedsEnabled.collectAsState()
    val channelBrowseMode by viewModel.channelBrowseMode.collectAsState()
    val worldSubFilter by viewModel.worldSubFilter.collectAsState()
    val intlLangFilter by viewModel.intlLangFilter.collectAsState()
    val intlQualityFilter by viewModel.intlQualityFilter.collectAsState()
    val remoteSearchResults by viewModel.remoteSearchResults.collectAsState()
    val isRemoteSearching by viewModel.isRemoteSearching.collectAsState()
    val customChannelOrder by viewModel.customChannelOrder.collectAsState()
    val hapticEnabled by viewModel.hapticFeedbackEnabled.collectAsState()
    val isNetworkOnline by viewModel.isNetworkOnline.collectAsState()
    val isParentalUnlocked = viewModel.isParentalUnlocked.value
    val context = LocalContext.current

    val openOfficialWeb: (String) -> Unit = remember(context) {
        { targetUrl ->
            if (targetUrl.isNotBlank()) {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    var showPinDialogToUnlockAdult by remember { mutableStateOf(false) }
    var epgDetailChannel by remember { mutableStateOf<Channel?>(null) }
    var reorderChannelTarget by remember { mutableStateOf<Channel?>(null) }

    val railListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val railFocusRequester = remember { FocusRequester() }
    val previewFocusRequester = remember { FocusRequester() }
    val channelAreaFocusRequester = remember { FocusRequester() }
    val firstChannelFocus = remember { FirstItemFocus() }

    val currentActiveChannel = selectedChannel

    LaunchedEffect(allChannels.size) {
        viewModel.preloadEpgSnapshot()
    }

    val visibleTabs = remember(isVodEnabled) {
        SmartCategoryTab.values().filter { tab ->
            isVodEnabled || tab != SmartCategoryTab.VOD
        }
    }

    LaunchedEffect(selectedTab, visibleTabs.size) {
        val idx = visibleTabs.indexOf(selectedTab)
        if (idx >= 0) {
            railListState.scrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    val foreignCountry by viewModel.foreignCountry.collectAsState()
    val foreignGenre by viewModel.foreignGenre.collectAsState()
    val healthSortBucket = streamHealthMap.size / 20
    // Sorting/filtering hundreds of channels used to run on the main thread during composition,
    // which caused visible jank on TV boxes. It now runs on a background dispatcher; the previous
    // list stays on screen until the new one is ready.
    val initialDisplayChannels = remember { viewModel.getChannelsForCategory(selectedTab) }
    val displayChannels by produceState(
        initialValue = initialDisplayChannels,
        allChannels, favorites, recentChannels, selectedTab, searchQuery,
        isParentalUnlocked, pinHash, isInternationalEnabled, isVodEnabled,
        isHideDeadEnabled, foreignCountry, foreignGenre,
        healthSortBucket, customChannelOrder
    ) {
        value = withContext(Dispatchers.Default) {
            val baseList = viewModel.getChannelsForCategory(selectedTab)
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) {
                baseList
            } else {
                baseList.filter {
                    it.name.lowercase().contains(q) ||
                        it.channelNumber.toString().contains(q) ||
                        it.groupName.lowercase().contains(q) ||
                        it.country.lowercase().contains(q)
                }
            }
        }
    }

    val activeDisplayNumber = remember(displayChannels, currentActiveChannel?.id) {
        val idx = displayChannels.indexOfFirst { it.id == currentActiveChannel?.id }
        if (idx >= 0) idx + 1 else (currentActiveChannel?.channelNumber ?: 1)
    }


    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .spatialAmbientBackdrop(ambientAccent = selectedTab.genreAccent())
    ) {
        val isTv = deviceProfile.isTvDevice
        val isLandscape = maxWidth >= 560.dp && maxWidth > maxHeight
        val isTablet = !isTv && (deviceProfile.formFactor == "TABLET" || minOf(maxWidth, maxHeight) >= 600.dp)
        val useMultiPaneLandscape = isTv || isLandscape
        val isTabletPortrait = isTablet && !isLandscape
        val isPhonePortrait = !isTv && !isTablet && !isLandscape

        LaunchedEffect(isTv, isSplashVisible, visibleTabs.isNotEmpty()) {
            if (isTv && !isSplashVisible && visibleTabs.isNotEmpty()) {
                try {
                    railFocusRequester.requestFocus()
                } catch (_: Exception) {
                }
            }
        }

        if (useMultiPaneLandscape) {
            // ==================== TV / LANDSCAPE: FULL-SCREEN SPATIAL WIDESCREEN SPLIT-PANE ====================
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(
                        horizontal = if (isTv) 14.dp else 10.dp,
                        vertical = if (isTv) 9.dp else 6.dp
                    )
            ) {
                // Full-width top studio header bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        NisanTvLogoMark(size = 23.dp)
                        Text(
                            text = "NİSAN TV",
                            fontSize = if (isTv) 15.sp else 13.5.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onBackground,
                            letterSpacing = 0.7.sp,
                            maxLines = 1
                        )
                        DeviceModeBadge(isTv = isTv, isTablet = isTablet)
                        Row(
                            modifier = Modifier
                                .liquidGlassSurface(
                                    cornerRadius = 9.dp,
                                    elevation = 2.dp,
                                    surfaceColor = selectedTab.genreAccent().copy(alpha = 0.14f),
                                    accentTint = selectedTab.genreAccent().copy(alpha = 0.45f),
                                    borderWidth = 0.75.dp
                                )
                                .clip(RoundedCornerShape(9.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = selectedTab.icon(active = true),
                                contentDescription = null,
                                tint = selectedTab.genreAccent(),
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "${selectedTab.label} • ${displayChannels.size}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (palette.isDark) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactSearchField(
                            searchQuery = searchQuery,
                            onQueryChange = { viewModel.setSearchQuery(it) },
                            width = if (isTv) 210.dp else 144.dp
                        )
                        HeaderActionButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Kaynakları Güncelle",
                            tint = palette.accentPrimary,
                            isLoading = isSyncingSources,
                            modifier = Modifier.testTag("refresh_sources_button"),
                            onClick = { viewModel.syncLiveSourcesInBackground() }
                        )
                        HeaderActionButton(
                            icon = Icons.Rounded.Analytics,
                            contentDescription = "Tanılama",
                            tint = palette.accentSuccess,
                            modifier = Modifier.testTag("open_diagnostics_button"),
                            onClick = onOpenDiagnostics
                        )
                        HeaderActionButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "Ayarlar",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("open_settings_button"),
                            onClick = onOpenSettings
                        )
                    }
                }

                if (!isNetworkOnline) {
                    Spacer(modifier = Modifier.height(5.dp))
                    OfflineStatusBanner(
                        isSyncing = isSyncingSources,
                        onRetry = { viewModel.syncLiveSourcesInBackground() }
                    )
                }

                Spacer(modifier = Modifier.height(if (isTv) 8.dp else 6.dp))

                // Main Full-Screen Split Pane: Wide Left Channel Browser + Right Live Cinema Deck
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 8.dp)
                ) {
                    // LEFT PANE: Category Rail + Channel List on the left side
                    val panelSurface = if (palette.isDark) {
                        Color(0xBA091120)
                    } else {
                        Color(0xE0F5F9FF)
                    }
                    Row(
                        modifier = Modifier
                            .testTag("tv_left_channel_panel")
                            .weight(if (isTv) 0.56f else 0.53f)
                            .fillMaxHeight()
                            .liquidGlassSurface(
                                cornerRadius = 18.dp,
                                elevation = 8.dp,
                                surfaceColor = panelSurface,
                                accentTint = selectedTab.genreAccent().copy(alpha = 0.25f),
                                borderWidth = 0.95.dp
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VerticalCategoryNavRail(
                            tabs = visibleTabs,
                            selectedTab = selectedTab,
                            railWidth = if (isTv) 94.dp else 78.dp,
                            itemHeight = if (isTv) 59.dp else 56.dp,
                            listState = railListState,
                            onFocusTab = { idx ->
                                coroutineScope.launch { railListState.animateScrollToItem(idx) }
                            },
                            onSelectTab = { viewModel.setActiveCategory(it) },
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier
                                .fillMaxHeight()
                                .focusGroup()
                                .focusRequester(railFocusRequester)
                                .focusProperties { right = channelAreaFocusRequester }
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .focusGroup()
                                .focusRequester(channelAreaFocusRequester)
                                .focusProperties {
                                    left = railFocusRequester
                                    right = previewFocusRequester
                                    // Entering the channel list always starts at the first channel.
                                    enter = {
                                        if (firstChannelFocus.isAttached) firstChannelFocus.requester else FocusRequester.Default
                                    }
                                }
                        ) {
                            CategoryHeaderAndFilters(
                                selectedTab = selectedTab,
                                channelCount = displayChannels.size,
                                browseMode = channelBrowseMode,
                                onBrowseModeChange = { viewModel.setChannelBrowseMode(it) },
                                worldSubFilter = worldSubFilter,
                                intlLangFilter = intlLangFilter,
                                intlQualityFilter = intlQualityFilter,
                                isInternationalEnabled = isInternationalEnabled,
                                onWorldSubFilterChange = { sub ->
                                    viewModel.setWorldFilters(subFilter = sub)
                                },
                                onLangFilterChange = { viewModel.setWorldFilters(langFilter = it) },
                                onQualityFilterToggle = {
                                    val nextQ = if (intlQualityFilter == "1080p+") "Tümü" else "1080p+"
                                    viewModel.setWorldFilters(qualityFilter = nextQ)
                                },
                                onEnableInternational = { viewModel.setInternationalEnabled(true) }
                            )

                            Spacer(modifier = Modifier.height(5.dp))

                            ChannelsBrowserArea(
                                selectedTab = selectedTab,
                                browseMode = channelBrowseMode,
                                displayChannels = displayChannels,
                                currentActiveChannel = currentActiveChannel,
                                streamHealthMap = streamHealthMap,
                                viewModel = viewModel,
                                searchQuery = searchQuery,
                                isHideDeadEnabled = isHideDeadEnabled,
                                isNetworkOnline = isNetworkOnline,
                                remoteSearchResults = remoteSearchResults,
                                isRemoteSearching = isRemoteSearching,
                                onSearchRemote = { viewModel.searchRemoteChannels(searchQuery) },
                                onSelectRemoteHit = { hit -> viewModel.importAndSelectRemoteChannel(hit) },
                                onSelectChannel = { ch -> viewModel.selectChannel(ch) },
                                onLongPressChannel = { ch -> reorderChannelTarget = ch },
                                onOpenEpgModal = { ch -> epgDetailChannel = ch },
                                firstItemFocus = firstChannelFocus,
                                minCardWidth = if (isTv) 114.dp else 94.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }
                    }

                    // RIGHT PANE: Uninterrupted Live Cinema Monitor + Spatial Control Deck
                    Column(
                        modifier = Modifier
                            .weight(if (isTv) 0.44f else 0.47f)
                            .fillMaxHeight()
                            .focusGroup()
                            .focusRequester(previewFocusRequester)
                            .focusProperties { left = channelAreaFocusRequester },
                        verticalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 7.dp)
                    ) {
                        if (currentActiveChannel != null) {
                            CompactPlayerView(
                                channel = currentActiveChannel,
                                viewModel = viewModel,
                                playerController = playerController,
                                onExpandFullscreen = { onSelectChannel(currentActiveChannel) },
                                isFullBleedBackdrop = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                            )

                            ActivePreviewInfoDeck(
                                channel = currentActiveChannel,
                                displayNumber = activeDisplayNumber,
                                effectiveStatus = viewModel.resolveEffectiveStreamStatus(currentActiveChannel),
                                currentProgram = viewModel.currentPrograms[currentActiveChannel.id],
                                nextProgram = viewModel.nextPrograms[currentActiveChannel.id],
                                isPlaying = viewModel.isPlayerPlaying,
                                streamCount = playerController.streamUrls.size,
                                currentSourceIndex = playerController.currentSourceIndex,
                                realResolution = playerController.realResolutionLabel,
                                adaptiveQualityLabel = playerController.adaptiveQualityStageLabel,
                                onPreviousChannel = { viewModel.selectPreviousChannel() },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onNextChannel = { viewModel.selectNextChannel() },
                                onSwitchSource = { playerController.switchToNextSource() },
                                onOpenFullscreen = { onSelectChannel(currentActiveChannel) },
                                onToggleFavorite = { viewModel.toggleFavorite(currentActiveChannel) },
                                onOpenOfficialWeb = { openOfficialWeb(currentActiveChannel.officialWebUrl) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .liquidGlassSurface(cornerRadius = 18.dp, elevation = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "İzlemek için soldan bir kanal seçin",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // ==================== PORTRAIT (TABLET / PHONE) SYMMETRICAL SPATIAL GLASS LAYOUT ====================
            val maxPlayerHeight = (maxHeight * 0.285f).coerceIn(164.dp, 222.dp)
            val availPlayerWidth = (maxWidth - 16.dp).coerceAtLeast(240.dp)
            val symmetricPlayerWidth = minOf(availPlayerWidth, maxPlayerHeight * (16f / 9f))
            val symmetricPlayerHeight = symmetricPlayerWidth * (9f / 16f)
            val tabletDeckHeight = (((maxWidth - 24.dp) * 0.54f) * (9f / 16f)).coerceIn(170.dp, 214.dp)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                // Compact single-line top ribbon
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        NisanTvLogoMark(size = 22.dp)
                        Text(
                            text = "NİSAN TV",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onBackground,
                            letterSpacing = 0.6.sp,
                            maxLines = 1
                        )
                        DeviceModeBadge(isTv = false, isTablet = isTablet)
                        if (!isPhonePortrait) {
                            Text(
                                text = "${selectedTab.shortRailLabel()} ${displayChannels.size}",
                                fontSize = 10.sp,
                                color = palette.accentPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactSearchField(
                            searchQuery = searchQuery,
                            onQueryChange = { viewModel.setSearchQuery(it) },
                            width = if (isTablet) 146.dp else 94.dp
                        )
                        HeaderActionButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Kaynakları Güncelle",
                            tint = palette.accentPrimary,
                            isLoading = isSyncingSources,
                            modifier = Modifier.testTag("refresh_sources_button"),
                            onClick = { viewModel.syncLiveSourcesInBackground() }
                        )
                        HeaderActionButton(
                            icon = Icons.Rounded.Analytics,
                            contentDescription = "Tanılama",
                            tint = palette.accentSuccess,
                            modifier = Modifier.testTag("open_diagnostics_button"),
                            onClick = onOpenDiagnostics
                        )
                        HeaderActionButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "Ayarlar",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("open_settings_button"),
                            onClick = onOpenSettings
                        )
                    }
                }

                if (!isNetworkOnline) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OfflineStatusBanner(
                        isSyncing = isSyncingSources,
                        onRetry = { viewModel.syncLiveSourcesInBackground() }
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))

                if (isTabletPortrait) {
                    if (currentActiveChannel != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(tabletDeckHeight),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompactPlayerView(
                                channel = currentActiveChannel,
                                viewModel = viewModel,
                                playerController = playerController,
                                onExpandFullscreen = { onSelectChannel(currentActiveChannel) },
                                modifier = Modifier
                                    .weight(0.54f)
                                    .fillMaxHeight()
                            )

                            ActivePreviewInfoDeck(
                                channel = currentActiveChannel,
                                displayNumber = activeDisplayNumber,
                                effectiveStatus = viewModel.resolveEffectiveStreamStatus(currentActiveChannel),
                                currentProgram = viewModel.currentPrograms[currentActiveChannel.id],
                                nextProgram = viewModel.nextPrograms[currentActiveChannel.id],
                                isPlaying = viewModel.isPlayerPlaying,
                                streamCount = playerController.streamUrls.size,
                                currentSourceIndex = playerController.currentSourceIndex,
                                realResolution = playerController.realResolutionLabel,
                                onPreviousChannel = { viewModel.selectPreviousChannel() },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onNextChannel = { viewModel.selectNextChannel() },
                                onSwitchSource = { playerController.switchToNextSource() },
                                onOpenFullscreen = { onSelectChannel(currentActiveChannel) },
                                onToggleFavorite = { viewModel.toggleFavorite(currentActiveChannel) },
                                onOpenOfficialWeb = { openOfficialWeb(currentActiveChannel.officialWebUrl) },
                                modifier = Modifier
                                    .weight(0.46f)
                                    .fillMaxHeight()
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                } else {
                    if (currentActiveChannel != null) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            CompactPlayerView(
                                channel = currentActiveChannel,
                                viewModel = viewModel,
                                playerController = playerController,
                                onExpandFullscreen = { onSelectChannel(currentActiveChannel) },
                                modifier = Modifier
                                    .width(symmetricPlayerWidth)
                                    .height(symmetricPlayerHeight)
                            )
                        }

                        Spacer(modifier = Modifier.height(5.dp))

                        PortraitQuickControlStrip(
                            channel = currentActiveChannel,
                            displayNumber = activeDisplayNumber,
                            effectiveStatus = viewModel.resolveEffectiveStreamStatus(currentActiveChannel),
                            currentProgram = viewModel.currentPrograms[currentActiveChannel.id],
                            isPlaying = viewModel.isPlayerPlaying,
                            isMuted = playerController.isMuted,
                            streamCount = playerController.streamUrls.size,
                            currentSourceIndex = playerController.currentSourceIndex,
                            onPreviousChannel = { viewModel.selectPreviousChannel() },
                            onTogglePlayPause = { viewModel.togglePlayPause() },
                            onNextChannel = { viewModel.selectNextChannel() },
                            onToggleMute = { playerController.setMuted(!playerController.isMuted) },
                            onSwitchSource = { playerController.switchToNextSource() },
                            onToggleFavorite = { viewModel.toggleFavorite(currentActiveChannel) },
                            onOpenOfficialWeb = { openOfficialWeb(currentActiveChannel.officialWebUrl) },
                            onExpandFullscreen = { onSelectChannel(currentActiveChannel) }
                        )

                        Spacer(modifier = Modifier.height(5.dp))
                    }
                }

                HorizontalCategoryChipRow(
                    tabs = visibleTabs,
                    selectedTab = selectedTab,
                    listState = railListState,
                    onSelectTab = { viewModel.setActiveCategory(it) }
                )

                Spacer(modifier = Modifier.height(5.dp))

                CategoryHeaderAndFilters(
                    selectedTab = selectedTab,
                    channelCount = displayChannels.size,
                    browseMode = channelBrowseMode,
                    onBrowseModeChange = { viewModel.setChannelBrowseMode(it) },
                    worldSubFilter = worldSubFilter,
                    intlLangFilter = intlLangFilter,
                    intlQualityFilter = intlQualityFilter,
                    isInternationalEnabled = isInternationalEnabled,
                    onWorldSubFilterChange = { sub ->
                        viewModel.setWorldFilters(subFilter = sub)
                    },
                    onLangFilterChange = { viewModel.setWorldFilters(langFilter = it) },
                    onQualityFilterToggle = {
                        val nextQ = if (intlQualityFilter == "1080p+") "Tümü" else "1080p+"
                        viewModel.setWorldFilters(qualityFilter = nextQ)
                    },
                    onEnableInternational = { viewModel.setInternationalEnabled(true) }
                )

                Spacer(modifier = Modifier.height(4.dp))

                ChannelsBrowserArea(
                    selectedTab = selectedTab,
                    browseMode = channelBrowseMode,
                    displayChannels = displayChannels,
                    currentActiveChannel = currentActiveChannel,
                    streamHealthMap = streamHealthMap,
                    viewModel = viewModel,
                    searchQuery = searchQuery,
                    isHideDeadEnabled = isHideDeadEnabled,
                    isNetworkOnline = isNetworkOnline,
                    remoteSearchResults = remoteSearchResults,
                    isRemoteSearching = isRemoteSearching,
                    onSearchRemote = { viewModel.searchRemoteChannels(searchQuery) },
                    onSelectRemoteHit = { hit -> viewModel.importAndSelectRemoteChannel(hit) },
                    onSelectChannel = { ch -> viewModel.selectChannel(ch) },
                    onLongPressChannel = { ch -> reorderChannelTarget = ch },
                    onOpenEpgModal = { ch -> epgDetailChannel = ch },
                    firstItemFocus = firstChannelFocus,
                    minCardWidth = if (isTabletPortrait) 102.dp else 94.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }

    reorderChannelTarget?.let { target ->
        val currentPos = displayChannels.indexOfFirst { it.id == target.id }.let { if (it >= 0) it + 1 else 1 }
        ChannelReorderActionDialog(
            channel = target,
            currentPosition = currentPos,
            totalCount = displayChannels.size.coerceAtLeast(1),
            hasCustomOrder = customChannelOrder.isNotEmpty(),
            hapticEnabled = hapticEnabled,
            onMove = { dir -> viewModel.moveChannelInCategory(target.id, selectedTab, dir) },
            onToggleFavorite = { viewModel.toggleFavorite(target) },
            onResetOrder = { viewModel.resetCustomChannelOrder() },
            onDismiss = { reorderChannelTarget = null }
        )
    }

    epgDetailChannel?.let { targetCh ->
        DailyEpgModal(
            channel = targetCh,
            viewModel = viewModel,
            onWatch = {
                epgDetailChannel = null
                onSelectChannel(targetCh)
            },
            onDismiss = { epgDetailChannel = null }
        )
    }

    if (showPinDialogToUnlockAdult) {
        ParentalPinDialog(
            onDismiss = { showPinDialogToUnlockAdult = false },
            onSuccess = {
                showPinDialogToUnlockAdult = false
                viewModel.isParentalUnlocked.value = true
            },
            viewModel = viewModel
        )
    }
}

@Composable
private fun CompactSearchField(
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    width: Dp
) {
    val palette = LocalNeumorphicPalette.current
    var isSearchFocused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .width(width)
            .height(36.dp)
            .tvFocusGlow(
                isFocused = isSearchFocused,
                cornerRadius = 10.dp,
                focusedScale = 1.03f,
                borderWidth = 1.8.dp
            )
            .liquidGlassSurface(
                cornerRadius = 10.dp,
                elevation = 2.dp,
                surfaceColor = palette.surface.copy(alpha = 0.72f),
                isPressed = true,
                accentTint = if (isSearchFocused) palette.focusRingPrimary else palette.accentPrimary.copy(alpha = 0.25f),
                borderWidth = 0.75.dp
            )
            .clip(RoundedCornerShape(10.dp))
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = "Ara",
            tint = if (isSearchFocused) palette.focusRingPrimary else palette.accentPrimary,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (searchQuery.isEmpty()) {
                Text(
                    text = "Ara...",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            BasicTextField(
                value = searchQuery,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                cursorBrush = SolidColor(palette.accentPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isSearchFocused = it.isFocused }
            )
        }
        if (searchQuery.isNotEmpty()) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Temizle",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(13.dp)
                    .focusProperties { canFocus = false }
                    .clickable { onQueryChange("") }
            )
        }
    }
}


@Composable
private fun DeviceModeBadge(
    isTv: Boolean,
    isTablet: Boolean
) {
    val palette = LocalNeumorphicPalette.current
    val (icon, label, tint) = when {
        isTv -> Triple(Icons.Rounded.Tv, "TV", SignalGold)
        isTablet -> Triple(Icons.Rounded.TabletAndroid, "TABLET", LavenderViolet)
        else -> Triple(Icons.Rounded.Smartphone, "MOBİL", NeonCyan)
    }
    Row(
        modifier = Modifier
            .testTag("device_mode_badge")
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(0.7.dp, tint.copy(alpha = 0.48f), RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = label,
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (palette.isDark) tint else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun HorizontalCategoryChipRow(
    tabs: List<SmartCategoryTab>,
    selectedTab: SmartCategoryTab,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onSelectTab: (SmartCategoryTab) -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 2.dp)
    ) {
        items(tabs, key = { it.name }) { tab ->
            val selected = tab == selectedTab
            val accent = tab.genreAccent()
            val interactionSource = remember { MutableInteractionSource() }
            val isFocusedByInt by interactionSource.collectIsFocusedAsState()
            var hasFocus by remember { mutableStateOf(false) }
            val isFocused = hasFocus || isFocusedByInt

            Row(
                modifier = Modifier
                    .testTag("tab_${tab.name}")
                    .height(38.dp)
                    .tactilePressScale(interactionSource, pressedScale = 0.94f)
                    .tvFocusGlow(
                        isFocused = isFocused,
                        cornerRadius = 10.dp,
                        focusedScale = 1.05f,
                        borderWidth = 2.dp,
                        glowColorPrimary = SignalGold,
                        glowColorSecondary = accent
                    )
                    .liquidGlassSurface(
                        cornerRadius = 10.dp,
                        elevation = if (selected) 4.dp else 2.dp,
                        surfaceColor = when {
                            isFocused -> Color(0xCC1F3352)
                            selected -> accent.copy(alpha = 0.24f)
                            else -> palette.surface
                        },
                        isPressed = selected && !isFocused,
                        accentTint = if (selected || isFocused) accent else null,
                        borderWidth = if (selected || isFocused) 1.dp else 0.75.dp
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .onFocusChanged { hasFocus = it.isFocused }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = { onSelectTab(tab) }
                    )
                    .padding(start = 5.dp, end = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                LiquidGlassIconOrb(
                    icon = tab.icon(active = selected),
                    contentDescription = tab.label,
                    accentColor = accent,
                    isActive = selected,
                    isFocused = isFocused,
                    orbSize = 19.dp,
                    iconSize = 11.dp,
                    cornerRadius = 6.5.dp
                )
                Text(
                    text = tab.shortRailLabel(),
                    fontSize = 11.sp,
                    fontWeight = if (selected || isFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = when {
                        isFocused -> Color.White
                        selected -> accent
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }
}

@Composable
private fun CategoryTactileIconBadge(
    icon: ImageVector,
    accentColor: Color,
    isSelected: Boolean,
    isFocused: Boolean,
    contentDescription: String?,
    badgeSize: Dp = 26.dp,
    iconSize: Dp = 15.dp
) {
    LiquidGlassIconOrb(
        icon = icon,
        contentDescription = contentDescription,
        accentColor = accentColor,
        isActive = isSelected,
        isFocused = isFocused,
        orbSize = badgeSize,
        iconSize = iconSize,
        cornerRadius = badgeSize * 0.34f
    )
}

@Composable
private fun VerticalCategoryNavRail(
    tabs: List<SmartCategoryTab>,
    selectedTab: SmartCategoryTab,
    railWidth: Dp,
    itemHeight: Dp = 56.dp,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onFocusTab: (Int) -> Unit,
    onSelectTab: (SmartCategoryTab) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val dividerColor = if (palette.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.10f)

    Row(modifier = modifier.width(railWidth)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(vertical = 3.dp, horizontal = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                contentPadding = PaddingValues(vertical = 3.dp)
            ) {
                itemsIndexed(tabs, key = { _, tab -> tab.name }) { index, tab ->
                    val active = tab == selectedTab
                    SlimRailItem(
                        label = tab.shortRailLabel(),
                        activeIcon = tab.icon(active = true),
                        inactiveIcon = tab.icon(active = false),
                        isSelected = active,
                        accentColor = tab.genreAccent(),
                        itemHeight = itemHeight,
                        modifier = Modifier.testTag("tab_${tab.name}"),
                        onFocus = { onFocusTab(index) },
                        onClick = { onSelectTab(tab) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .height(0.75.dp)
                    .background(dividerColor)
            )

            SlimRailItem(
                label = "Ayarlar",
                activeIcon = Icons.Rounded.Settings,
                inactiveIcon = Icons.Outlined.Settings,
                isSelected = false,
                accentColor = palette.accentSecondary,
                itemHeight = itemHeight,
                modifier = Modifier.testTag("rail_settings_button"),
                onFocus = {},
                onClick = onOpenSettings
            )
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = 6.dp)
                .width(0.75.dp)
                .background(dividerColor)
        )
    }
}

@Composable
private fun SlimRailItem(
    label: String,
    activeIcon: ImageVector,
    inactiveIcon: ImageVector,
    isSelected: Boolean,
    accentColor: Color,
    itemHeight: Dp = 56.dp,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInteraction by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isCursorFocused = hasFocus || isFocusedByInteraction

    val pillSurface = when {
        isCursorFocused -> if (palette.isDark) Color(0xFF1F3558) else palette.raised
        isSelected -> if (palette.isDark) accentColor.copy(alpha = 0.22f) else accentColor.copy(alpha = 0.16f)
        else -> Color.Transparent
    }

    val selectedBorder = if (isSelected && !isCursorFocused) {
        Modifier.border(
            width = 1.dp,
            color = accentColor.copy(alpha = 0.65f),
            shape = RoundedCornerShape(if (palette.isIndustrial) 7.dp else 12.dp)
        )
    } else {
        Modifier
    }

    val itemCorner = if (palette.isIndustrial) 7.dp else 12.dp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = itemHeight)
            .tactilePressScale(interactionSource, pressedScale = 0.94f)
            .tvFocusGlow(
                isFocused = isCursorFocused,
                cornerRadius = itemCorner,
                focusedScale = 1.05f,
                borderWidth = 2.2.dp,
                glowColorPrimary = SignalGold,
                glowColorSecondary = accentColor
            )
            .then(
                if (isSelected || isCursorFocused) {
                    Modifier.claymorphicCard(
                        cornerRadius = itemCorner,
                        elevation = if (isCursorFocused) 5.dp else 2.5.dp,
                        surfaceColor = pillSurface,
                        isPressed = isSelected && !isCursorFocused,
                        accentTint = accentColor
                    )
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(itemCorner))
            .background(pillSurface)
            .then(selectedBorder)
            .onFocusChanged {
                hasFocus = it.isFocused
                if (it.isFocused) onFocus()
            }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isSelected || isCursorFocused) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.5.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (isCursorFocused) palette.focusRingPrimary else accentColor)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 3.dp, vertical = 1.dp)
        ) {
            CategoryTactileIconBadge(
                icon = if (isSelected || isCursorFocused) activeIcon else inactiveIcon,
                accentColor = accentColor,
                isSelected = isSelected,
                isFocused = isCursorFocused,
                contentDescription = label,
                badgeSize = 20.dp,
                iconSize = 11.5.dp
            )
            Text(
                text = label,
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = if (isSelected || isCursorFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = when {
                    isCursorFocused -> if (palette.isDark) Color.White else MaterialTheme.colorScheme.onSurface
                    isSelected -> if (palette.isDark) Color.White else accentColor
                    palette.isDark -> Color(0xFFB5C4D9)
                    else -> Color(0xFF334155)
                },
                style = TextStyle(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ActivePreviewInfoDeck(
    channel: Channel,
    displayNumber: Int = channel.channelNumber,
    effectiveStatus: String,
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    isPlaying: Boolean,
    streamCount: Int,
    currentSourceIndex: Int,
    realResolution: String,
    adaptiveQualityLabel: String = "",
    onPreviousChannel: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextChannel: () -> Unit,
    onSwitchSource: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenOfficialWeb: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val borderCol = if (palette.isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFCBD5E1)
    val statusColor = when (effectiveStatus) {
        ChannelStreamStatus.WORKING -> palette.accentSuccess
        ChannelStreamStatus.VERIFYING -> palette.accentSecondary
        ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE -> NeonCyan
        ChannelStreamStatus.REGIONAL_RESTRICTION -> SignalGold
        else -> palette.accentDanger
    }

    Box(
        modifier = modifier
            .claymorphicCard(
                cornerRadius = 15.dp,
                elevation = 5.dp,
                surfaceColor = palette.surface
            )
            .clip(RoundedCornerShape(15.dp))
            .border(0.75.dp, borderCol, RoundedCornerShape(15.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top info row: Channel logo + 1-line title + honest EPG + status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChannelLogoBadge(
                    channel = channel,
                    cornerRadius = 8.dp,
                    modifier = Modifier
                        .width(40.dp)
                        .height(28.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$displayNumber  ${channel.name}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val qualitySuffix = realResolution.takeIf { it.isNotBlank() } ?: adaptiveQualityLabel.takeIf { it.isNotBlank() }
                    val infoLine = listOfNotNull(
                        currentProgram?.title
                            ?: nextProgram?.let { "Sonraki: ${it.title}" }
                            ?: channel.groupName,
                        qualitySuffix
                    ).joinToString(" • ")
                    Text(
                        text = infoLine,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    modifier = Modifier
                        .testTag("preview_status_badge")
                        .clip(RoundedCornerShape(7.dp))
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(0.7.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = ChannelStreamStatus.shortBadgeTr(effectiveStatus),
                        color = statusColor,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            if (false) { // official website redirect removed (user request)
                var webFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .testTag("official_web_fallback_button")
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 32.dp)
                        .tvFocusGlow(isFocused = webFocused, cornerRadius = 9.dp, focusedScale = 1.03f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(NeonCyan.copy(alpha = 0.16f))
                        .border(0.8.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                        .onFocusChanged { webFocused = it.isFocused }
                        .clickable(onClick = onOpenOfficialWeb)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = "Resmî Web Sitesinde İzle",
                        tint = NeonCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Resmî Web Sitesinde İzle",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NeonCyan
                    )
                }
            }

            // Bottom tactile control deck with Prev | Play/Pause DEAD CENTER | Next
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.align(Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DeckCircleAction(
                        icon = if (channel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favori",
                        tint = if (channel.isFavorite) palette.accentDanger else MaterialTheme.colorScheme.onSurface,
                        onClick = onToggleFavorite
                    )
                    if (streamCount > 1) {
                        var srcFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .height(30.dp)
                                .tvFocusGlow(isFocused = srcFocused, cornerRadius = 9.dp, focusedScale = 1.06f)
                                .claymorphicCard(cornerRadius = 9.dp, elevation = 3.dp, surfaceColor = palette.surface)
                                .clip(RoundedCornerShape(9.dp))
                                .border(0.75.dp, borderCol, RoundedCornerShape(9.dp))
                                .onFocusChanged { srcFocused = it.isFocused }
                                .clickable(onClick = onSwitchSource)
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${currentSourceIndex + 1}/$streamCount",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = SignalGold
                            )
                        }
                    }
                }

                // DEAD-CENTER Media Transport Pill
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .neumorphicInset(cornerRadius = 18.dp, depth = 2.dp)
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DeckCircleAction(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = "Önceki Kanal",
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onPreviousChannel
                    )
                    DeckCircleAction(
                        icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                        tint = Color(0xFF040810),
                        highlighted = true,
                        highlightedFill = palette.accentPrimary,
                        buttonSize = 34.dp,
                        onClick = onTogglePlayPause
                    )
                    DeckCircleAction(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = "Sonraki Kanal",
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onNextChannel
                    )
                }

                var fsFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .height(32.dp)
                        .tvFocusGlow(isFocused = fsFocused, cornerRadius = 10.dp, focusedScale = 1.06f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentPrimary)
                        .onFocusChanged { fsFocused = it.isFocused }
                        .clickable(onClick = onOpenFullscreen)
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Tam Ekran",
                            tint = if (palette.isDark) Color.Black else Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        if (streamCount <= 1) {
                            Text(
                                text = "Tam Ekran",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (palette.isDark) Color.Black else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineStatusBanner(
    isSyncing: Boolean,
    onRetry: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    Row(
        modifier = Modifier
            .testTag("offline_status_banner")
            .fillMaxWidth()
            .liquidGlassSurface(
                cornerRadius = 11.dp,
                elevation = 2.dp,
                surfaceColor = SignalGold.copy(alpha = 0.14f),
                accentTint = SignalGold.copy(alpha = 0.45f),
                borderWidth = 0.8.dp
            )
            .clip(RoundedCornerShape(11.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = "Çevrimdışı",
                tint = SignalGold,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "Çevrimdışı Mod • Önbellekteki kanallar aktif",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (palette.isDark) Color(0xFFFEF08A) else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .testTag("offline_retry_button")
                .clip(RoundedCornerShape(8.dp))
                .background(SignalGold.copy(alpha = 0.22f))
                .border(0.75.dp, SignalGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .clickable(enabled = !isSyncing, onClick = onRetry)
                .padding(horizontal = 9.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isSyncing) "Deneniyor..." else "Tekrar Dene",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = SignalGold
            )
        }
    }
}

@Composable
private fun PortraitQuickControlStrip(
    channel: Channel,
    displayNumber: Int = channel.channelNumber,
    effectiveStatus: String,
    currentProgram: EpgProgram?,
    isPlaying: Boolean,
    isMuted: Boolean = false,
    streamCount: Int = 1,
    currentSourceIndex: Int = 0,
    onPreviousChannel: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextChannel: () -> Unit,
    onToggleMute: () -> Unit = {},
    onSwitchSource: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onOpenOfficialWeb: () -> Unit,
    onExpandFullscreen: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                cornerRadius = 13.dp,
                elevation = 4.dp,
                surfaceColor = palette.surface,
                accentTint = palette.accentPrimary.copy(alpha = 0.22f),
                borderWidth = 0.85.dp
            )
            .clip(RoundedCornerShape(13.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            ChannelLogoBadge(
                channel = channel,
                cornerRadius = 7.dp,
                modifier = Modifier
                    .width(34.dp)
                    .height(23.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Column {
                Text(
                    text = "$displayNumber  ${channel.name}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = currentProgram?.title ?: channel.groupName,
                    fontSize = 9.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (false) { // official website redirect removed (user request)
                DeckCircleAction(
                    icon = Icons.Rounded.Language,
                    contentDescription = "Resmî Web Sitesinde İzle",
                    tint = NeonCyan,
                    buttonSize = 30.dp,
                    onClick = onOpenOfficialWeb
                )
            }
            if (streamCount > 1) {
                Box(
                    modifier = Modifier
                        .testTag("portrait_source_switch_chip")
                        .height(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(SignalGold.copy(alpha = 0.16f))
                        .border(0.75.dp, SignalGold.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                        .clickable(onClick = onSwitchSource)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${currentSourceIndex + 1}/$streamCount",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SignalGold
                    )
                }
            }
            DeckCircleAction(
                icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (isMuted) "Sesi Aç" else "Sessize Al",
                tint = if (isMuted) RoseLive else MaterialTheme.colorScheme.onSurface,
                buttonSize = 30.dp,
                modifier = Modifier.testTag("portrait_mute_button"),
                onClick = onToggleMute
            )
            Row(
                modifier = Modifier
                    .neumorphicInset(cornerRadius = 18.dp, depth = 1.5.dp)
                    .padding(horizontal = 3.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                DeckCircleAction(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Önceki Kanal",
                    tint = MaterialTheme.colorScheme.onSurface,
                    buttonSize = 30.dp,
                    onClick = onPreviousChannel
                )
                DeckCircleAction(
                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Oynat/Duraklat",
                    tint = Color(0xFF040810),
                    highlighted = true,
                    highlightedFill = palette.accentPrimary,
                    buttonSize = 34.dp,
                    onClick = onTogglePlayPause
                )
                DeckCircleAction(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Sonraki Kanal",
                    tint = MaterialTheme.colorScheme.onSurface,
                    buttonSize = 30.dp,
                    onClick = onNextChannel
                )
            }
            DeckCircleAction(
                icon = if (channel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favori",
                tint = if (channel.isFavorite) palette.accentDanger else MaterialTheme.colorScheme.onSurface,
                buttonSize = 30.dp,
                onClick = onToggleFavorite
            )
            DeckCircleAction(
                icon = Icons.Rounded.Fullscreen,
                contentDescription = "Tam Ekran",
                tint = Color(0xFF040810),
                highlighted = true,
                highlightedFill = palette.accentPrimary,
                buttonSize = 30.dp,
                onClick = onExpandFullscreen
            )
        }
    }
}

@Composable
private fun DeckCircleAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    highlighted: Boolean = false,
    highlightedFill: Color? = null,
    buttonSize: Dp = 32.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    var isFocused by remember { mutableStateOf(false) }
    val orbFill = highlightedFill
        ?: if (highlighted) palette.accentPrimary.copy(alpha = 0.25f) else palette.surface

    Box(
        modifier = modifier
            .size(buttonSize)
            .tactilePressScale(interactionSource, pressedScale = 0.90f)
            .tvFocusGlow(isFocused = isFocused, cornerRadius = buttonSize * 0.5f, focusedScale = 1.10f, borderWidth = 2.dp)
            .liquidGlassSurface(
                cornerRadius = buttonSize * 0.5f,
                elevation = if (highlighted || isFocused) 4.dp else 1.5.dp,
                surfaceColor = orbFill,
                accentTint = highlightedFill ?: if (highlighted) palette.accentPrimary else null,
                borderWidth = if (highlightedFill != null) 1.dp else 0.75.dp
            )
            .clip(CircleShape)
            .onFocusChanged { isFocused = it.isFocused }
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
            tint = if (isFocused && highlightedFill == null) palette.focusRingPrimary else tint,
            modifier = Modifier.size((buttonSize * 0.48f).coerceAtLeast(13.dp))
        )
    }
}

@Composable
private fun CategoryHeaderAndFilters(
    selectedTab: SmartCategoryTab,
    channelCount: Int,
    browseMode: ChannelBrowseMode,
    onBrowseModeChange: (ChannelBrowseMode) -> Unit,
    worldSubFilter: String,
    intlLangFilter: String,
    intlQualityFilter: String,
    isInternationalEnabled: Boolean,
    onWorldSubFilterChange: (String) -> Unit,
    onLangFilterChange: (String) -> Unit,
    onQualityFilterToggle: () -> Unit,
    onEnableInternational: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val accent = selectedTab.genreAccent()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                CategoryTactileIconBadge(
                    icon = selectedTab.icon(),
                    accentColor = accent,
                    isSelected = true,
                    isFocused = false,
                    contentDescription = null,
                    badgeSize = 19.dp,
                    iconSize = 11.dp
                )
                Text(
                    text = selectedTab.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$channelCount",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }

            if (selectedTab != SmartCategoryTab.EPG) {
                BrowseModeSegmentedBar(
                    currentMode = browseMode,
                    onSelectMode = onBrowseModeChange
                )
            }
        }

    }
}

@Composable
private fun BrowseModeSegmentedBar(
    currentMode: ChannelBrowseMode,
    onSelectMode: (ChannelBrowseMode) -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val borderCol = if (palette.isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFCBD5E1)
    Row(
        modifier = Modifier
            .neumorphicInset(cornerRadius = 9.dp, depth = 1.5.dp, wellColor = palette.pressed.copy(alpha = 0.85f))
            .clip(RoundedCornerShape(9.dp))
            .border(0.6.dp, borderCol, RoundedCornerShape(9.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Uydu MUST be first
        val items = listOf(
            Triple(ChannelBrowseMode.UYDU, Icons.Rounded.SatelliteAlt, "Uydu"),
            Triple(ChannelBrowseMode.GRID, Icons.Rounded.GridView, "Kartlar"),
            Triple(ChannelBrowseMode.ROW, Icons.Rounded.ViewAgenda, "Satır")
        )
        items.forEach { (mode, icon, label) ->
            val selected = currentMode == mode
            val interactionSource = remember { MutableInteractionSource() }
            val isFocusedByInt by interactionSource.collectIsFocusedAsState()
            var hasFocus by remember { mutableStateOf(false) }
            val isFocused = hasFocus || isFocusedByInt
            val activeAccent = if (mode == ChannelBrowseMode.UYDU) SignalGold else palette.accentPrimary

            Row(
                modifier = Modifier
                    .testTag("browse_mode_${mode.name.lowercase()}")
                    .height(28.dp)
                    .tactilePressScale(interactionSource, pressedScale = 0.93f)
                    .tvFocusGlow(isFocused = isFocused, cornerRadius = 7.dp, focusedScale = 1.05f, borderWidth = 1.5.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(
                        when {
                            selected -> activeAccent.copy(alpha = 0.22f)
                            isFocused -> palette.raised
                            else -> Color.Transparent
                        }
                    )
                    .then(
                        if (selected) {
                            Modifier.border(0.8.dp, activeAccent.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                        } else {
                            Modifier
                        }
                    )
                    .onFocusChanged { hasFocus = it.isFocused }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = { onSelectMode(mode) }
                    )
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = when {
                        isFocused -> palette.focusRingPrimary
                        selected -> activeAccent
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = label,
                    fontSize = 8.5.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = when {
                        isFocused -> palette.focusRingPrimary
                        selected -> activeAccent
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun ChannelsBrowserArea(
    selectedTab: SmartCategoryTab,
    browseMode: ChannelBrowseMode,
    displayChannels: List<Channel>,
    currentActiveChannel: Channel?,
    streamHealthMap: Map<String, com.example.data.StreamHealthEntity>,
    viewModel: MainViewModel,
    searchQuery: String,
    isHideDeadEnabled: Boolean,
    isNetworkOnline: Boolean,
    remoteSearchResults: List<NexusSearchHit>,
    isRemoteSearching: Boolean,
    onSearchRemote: () -> Unit,
    onSelectRemoteHit: (NexusSearchHit) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onLongPressChannel: (Channel) -> Unit = {},
    onOpenEpgModal: (Channel) -> Unit,
    minCardWidth: Dp,
    modifier: Modifier = Modifier,
    firstItemFocus: FirstItemFocus? = null
) {
    if (selectedTab == SmartCategoryTab.DUNYA && searchQuery.isBlank()) {
        ForeignChannelsBrowser(viewModel = viewModel, modifier = modifier) { contentModifier ->
            ChannelsBrowserAreaContent(
                selectedTab, browseMode, displayChannels, currentActiveChannel, streamHealthMap,
                viewModel, searchQuery, isHideDeadEnabled, isNetworkOnline, remoteSearchResults,
                isRemoteSearching, onSearchRemote, onSelectRemoteHit, onSelectChannel,
                onLongPressChannel, onOpenEpgModal, minCardWidth, contentModifier, firstItemFocus
            )
        }
    } else {
        ChannelsBrowserAreaContent(
            selectedTab, browseMode, displayChannels, currentActiveChannel, streamHealthMap,
            viewModel, searchQuery, isHideDeadEnabled, isNetworkOnline, remoteSearchResults,
            isRemoteSearching, onSearchRemote, onSelectRemoteHit, onSelectChannel,
            onLongPressChannel, onOpenEpgModal, minCardWidth, modifier, firstItemFocus
        )
    }
}

@Composable
private fun ChannelsBrowserAreaContent(
    selectedTab: SmartCategoryTab,
    browseMode: ChannelBrowseMode,
    displayChannels: List<Channel>,
    currentActiveChannel: Channel?,
    streamHealthMap: Map<String, com.example.data.StreamHealthEntity>,
    viewModel: MainViewModel,
    searchQuery: String,
    isHideDeadEnabled: Boolean,
    isNetworkOnline: Boolean,
    remoteSearchResults: List<NexusSearchHit>,
    isRemoteSearching: Boolean,
    onSearchRemote: () -> Unit,
    onSelectRemoteHit: (NexusSearchHit) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onLongPressChannel: (Channel) -> Unit = {},
    onOpenEpgModal: (Channel) -> Unit,
    minCardWidth: Dp,
    modifier: Modifier = Modifier,
    firstItemFocus: FirstItemFocus? = null
) {
    val palette = LocalNeumorphicPalette.current
    Column(modifier = modifier) {
        if (searchQuery.trim().length >= 2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .testTag("remote_nexus_search_button")
                        .defaultMinSize(minHeight = 32.dp)
                        .claymorphicCard(
                            cornerRadius = 9.dp,
                            elevation = 3.dp,
                            surfaceColor = palette.surface,
                            accentTint = palette.accentPrimary
                        )
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(onClick = onSearchRemote)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isRemoteSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                color = palette.accentPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.TravelExplore,
                                contentDescription = "IPTV Nexus Ağında Ara",
                                tint = palette.accentPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (isRemoteSearching) "Ağda Aranıyor..." else "IPTV Nexus Ağında Ara",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = palette.accentPrimary
                        )
                    }
                }

                if (remoteSearchResults.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(remoteSearchResults.take(10), key = { "remote_${it.id}" }) { hit ->
                            Box(
                                modifier = Modifier
                                    .testTag("remote_hit_${hit.id}")
                                    .defaultMinSize(minHeight = 32.dp)
                                    .claymorphicCard(
                                        cornerRadius = 9.dp,
                                        elevation = 3.dp,
                                        surfaceColor = palette.raised,
                                        accentTint = SignalGold
                                    )
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable { onSelectRemoteHit(hit) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${hit.name} (${hit.country})",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SignalGold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        val contentModifier = Modifier
            .fillMaxWidth()
            .weight(1f)

        val stableKeys = remember(displayChannels) {
            val seen = HashSet<String>(displayChannels.size)
            displayChannels.mapIndexed { idx, ch ->
                if (seen.add(ch.id)) ch.id else "${ch.id}#$idx"
            }
        }

        val gridState = rememberLazyGridState()
        val rowListState = rememberLazyListState()
        val epgListState = rememberLazyListState()

        // Every category opens at its first channel.
        LaunchedEffect(selectedTab, browseMode) {
            runCatching {
                gridState.scrollToItem(0)
                rowListState.scrollToItem(0)
                epgListState.scrollToItem(0)
            }
        }
        // Follow the playing channel only when it actually changes (zapping), not when a category opens.
        var lastFollowedChannelId by remember { mutableStateOf(currentActiveChannel?.id) }
        LaunchedEffect(currentActiveChannel?.id) {
            val activeId = currentActiveChannel?.id ?: return@LaunchedEffect
            if (activeId == lastFollowedChannelId) return@LaunchedEffect
            lastFollowedChannelId = activeId
            val idx = displayChannels.indexOfFirst { it.id == activeId }
            if (idx >= 0) {
                when {
                    selectedTab == SmartCategoryTab.EPG -> {
                        val visible = epgListState.layoutInfo.visibleItemsInfo.any { it.index == idx }
                        if (!visible) epgListState.scrollToItem((idx - 1).coerceAtLeast(0))
                    }
                    browseMode == ChannelBrowseMode.GRID -> {
                        val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == idx }
                        if (!visible) gridState.scrollToItem((idx - 2).coerceAtLeast(0))
                    }
                    browseMode == ChannelBrowseMode.ROW -> {
                        val visible = rowListState.layoutInfo.visibleItemsInfo.any { it.index == idx }
                        if (!visible) rowListState.scrollToItem((idx - 2).coerceAtLeast(0))
                    }
                    else -> Unit
                }
            }
        }

        if (selectedTab == SmartCategoryTab.EPG) {
            if (displayChannels.isEmpty()) {
                ActionableEmptyStateCard(
                    selectedTab = selectedTab,
                    searchQuery = searchQuery,
                    isHideDeadEnabled = isHideDeadEnabled,
                    isNetworkOnline = isNetworkOnline,
                    onClearSearch = { viewModel.setSearchQuery("") },
                    onShowAllChannels = { viewModel.setHideDeadFeeds(false) },
                    onSwitchToAll = { viewModel.setActiveCategory(SmartCategoryTab.ALL) },
                    modifier = contentModifier
                )
            } else {
                LazyColumn(
                    state = epgListState,
                    modifier = contentModifier,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    itemsIndexed(
                        items = displayChannels,
                        key = { idx, ch -> "epg_${stableKeys.getOrElse(idx) { ch.id }}" },
                        contentType = { _, _ -> "epg_row" }
                    ) { _, channel ->
                        CleanEpgRow(
                            channel = channel,
                            curProg = viewModel.currentPrograms[channel.id],
                            nextProg = viewModel.nextPrograms[channel.id],
                            isSelected = currentActiveChannel?.id == channel.id,
                            onSelect = {
                                onSelectChannel(channel)
                                onOpenEpgModal(channel)
                            }
                        )
                    }
                }
            }
        } else if (displayChannels.isEmpty()) {
            ActionableEmptyStateCard(
                selectedTab = selectedTab,
                searchQuery = searchQuery,
                isHideDeadEnabled = isHideDeadEnabled,
                isNetworkOnline = isNetworkOnline,
                onClearSearch = { viewModel.setSearchQuery("") },
                onShowAllChannels = { viewModel.setHideDeadFeeds(false) },
                onSwitchToAll = { viewModel.setActiveCategory(SmartCategoryTab.ALL) },
                modifier = contentModifier
            )
        } else {
            when (browseMode) {
                ChannelBrowseMode.GRID -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = minCardWidth),
                        modifier = contentModifier,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp)
                    ) {
                        itemsIndexed(
                            items = displayChannels,
                            key = { idx, ch -> "grid_${stableKeys.getOrElse(idx) { ch.id }}" },
                            contentType = { _, _ -> "channel_card" }
                        ) { index, channel ->
                            ChannelCard(
                                modifier = Modifier.firstItemFocus(firstItemFocus, index),
                                channel = channel,
                                currentProgram = viewModel.currentPrograms[channel.id],
                                isSelected = currentActiveChannel?.id == channel.id,
                                streamHealth = streamHealthMap[channel.url],
                                displayNumber = index + 1,
                                onSelect = { onSelectChannel(channel) },
                                onFavoriteToggle = { viewModel.toggleFavorite(channel) },
                                onLongPressMenu = { onLongPressChannel(channel) }
                            )
                        }
                    }
                }
                ChannelBrowseMode.ROW -> {
                    LazyColumn(
                        state = rowListState,
                        modifier = contentModifier,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp)
                    ) {
                        itemsIndexed(
                            items = displayChannels,
                            key = { idx, ch -> "row_${stableKeys.getOrElse(idx) { ch.id }}" },
                            contentType = { _, _ -> "channel_row" }
                        ) { index, channel ->
                            ChannelRowItem(
                                modifier = Modifier.firstItemFocus(firstItemFocus, index),
                                channel = channel,
                                currentProgram = viewModel.currentPrograms[channel.id],
                                isSelected = currentActiveChannel?.id == channel.id,
                                streamHealth = streamHealthMap[channel.url],
                                displayNumber = index + 1,
                                onSelect = { onSelectChannel(channel) },
                                onFavoriteToggle = { viewModel.toggleFavorite(channel) },
                                onLongPressMenu = { onLongPressChannel(channel) }
                            )
                        }
                    }
                }
                ChannelBrowseMode.UYDU -> {
                    ClassicUyduChannelList(
                        channels = displayChannels,
                        selectedChannel = currentActiveChannel,
                        categoryLabel = selectedTab.label,
                        streamHealthMap = streamHealthMap,
                        currentPrograms = viewModel.currentPrograms,
                        nextPrograms = viewModel.nextPrograms,
                        onSelectChannel = onSelectChannel,
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onLongPressChannel = onLongPressChannel,
                        firstItemFocus = firstItemFocus,
                        modifier = contentModifier
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionableEmptyStateCard(
    selectedTab: SmartCategoryTab,
    searchQuery: String,
    isHideDeadEnabled: Boolean,
    isNetworkOnline: Boolean,
    onClearSearch: () -> Unit,
    onShowAllChannels: () -> Unit,
    onSwitchToAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val isSearchEmpty = searchQuery.isNotBlank()
    val (icon, title, subtitle, actionLabel, onAction) = when {
        isSearchEmpty -> Tuple5(
            Icons.Rounded.SearchOff,
            "\"${searchQuery.trim()}\" için eşleşme yok",
            if (isNetworkOnline) "Arama filtresini temizleyebilir veya yukarıdan IPTV Nexus ağında arayabilirsiniz." else "Arama filtresini temizleyerek önbellekteki kanallara dönebilirsiniz.",
            "Aramayı Temizle",
            onClearSearch
        )
        selectedTab == SmartCategoryTab.FAVORITES -> Tuple5(
            Icons.Rounded.FavoriteBorder,
            "Henüz favori kanalınız yok",
            "Kanalların üzerindeki kalp simgesine dokunarak veya basılı tutarak favori listenizi oluşturun.",
            "Canlı Kanallara Dön",
            onSwitchToAll
        )
        selectedTab == SmartCategoryTab.RECENT -> Tuple5(
            Icons.Rounded.History,
            "Henüz izleme geçmişiniz yok",
            "İzlediğiniz kanallar hızlı erişim için otomatik olarak burada sıralanır.",
            "Ulusal Kanalları Keşfet",
            onSwitchToAll
        )
        isHideDeadEnabled -> Tuple5(
            Icons.Rounded.VisibilityOff,
            "Aktif filtre nedeniyle liste boş",
            "\"Çalışmayan Kanalları Gizle\" açık olduğu için bu kategoride doğrulanmış yayın görünmüyor.",
            "Tüm Kanalları Göster",
            onShowAllChannels
        )
        else -> Tuple5(
            selectedTab.icon(active = true),
            "${selectedTab.label} kategorisinde kanal yok",
            "Canlı TV listesine dönerek tüm aktif yayınları görüntüleyebilirsiniz.",
            "Canlı Kanallara Dön",
            onSwitchToAll
        )
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .testTag("empty_state_card")
                .widthIn(max = 330.dp)
                .liquidGlassSurface(
                    cornerRadius = 18.dp,
                    elevation = 5.dp,
                    surfaceColor = palette.surface,
                    accentTint = selectedTab.genreAccent().copy(alpha = 0.28f),
                    borderWidth = 0.9.dp
                )
                .clip(RoundedCornerShape(18.dp))
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiquidGlassIconOrb(
                icon = icon,
                contentDescription = title,
                accentColor = selectedTab.genreAccent(),
                isActive = true,
                orbSize = 38.dp,
                iconSize = 20.dp,
                cornerRadius = 12.dp
            )
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                lineHeight = 15.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .testTag("empty_state_action_button")
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.accentPrimary)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionLabel,
                    color = Color(0xFF040810),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

private data class Tuple5<A, B, C, D, E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E
)

@Composable
private fun HeaderActionButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInt by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isFocused = hasFocus || isFocusedByInt

    Box(
        modifier = modifier
            .size(38.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.90f)
            .tvFocusGlow(isFocused = isFocused, cornerRadius = 11.dp, focusedScale = 1.08f, borderWidth = 2.dp)
            .liquidGlassSurface(
                cornerRadius = 11.dp,
                elevation = if (isFocused) 4.dp else 2.dp,
                surfaceColor = if (isFocused) palette.raised else palette.surface,
                accentTint = if (isFocused) palette.focusRingPrimary else tint.copy(alpha = 0.55f),
                borderWidth = 0.85.dp
            )
            .clip(RoundedCornerShape(11.dp))
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                color = palette.accentPrimary,
                strokeWidth = 1.8.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isFocused) palette.focusRingPrimary else tint,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun FilterChipButton(
    label: String,
    active: Boolean,
    accent: Color = LocalNeumorphicPalette.current.accentPrimary,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInt by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isFocused = hasFocus || isFocusedByInt
    val borderCol = when {
        active -> accent.copy(alpha = 0.65f)
        palette.isDark -> Color.White.copy(alpha = 0.08f)
        else -> Color(0xFFCBD5E1)
    }

    Box(
        modifier = Modifier
            .testTag("filter_chip_$label")
            .tvFocusGlow(isFocused = isFocused, cornerRadius = 10.dp, focusedScale = 1.06f, borderWidth = 2.dp)
            .claymorphicCard(
                cornerRadius = 10.dp,
                elevation = if (active) 4.dp else 2.dp,
                surfaceColor = if (active) accent.copy(alpha = 0.16f) else palette.surface.copy(alpha = 0.85f),
                isPressed = active && !isFocused,
                accentTint = if (active) accent else null
            )
            .clip(RoundedCornerShape(10.dp))
            .border(0.75.dp, borderCol, RoundedCornerShape(10.dp))
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                isFocused -> palette.focusRingPrimary
                active -> accent
                else -> MaterialTheme.colorScheme.onSurface
            }
        )
    }
}

@Composable
private fun DailyEpgModal(
    channel: Channel,
    viewModel: MainViewModel,
    onWatch: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    var programs by remember(channel.id) { mutableStateOf<List<EpgProgram>>(emptyList()) }
    LaunchedEffect(channel.id) {
        programs = viewModel.getDailyEpgForChannel(channel.id)
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(380.dp)
                .heightIn(max = 460.dp)
                .claymorphicCard(
                    cornerRadius = 18.dp,
                    elevation = 10.dp,
                    surfaceColor = palette.surface
                )
                .clip(RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${channel.name} • Günlük Rehber",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = palette.accentPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${programs.size} program listeleniyor",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onWatch) {
                        Text("İzle", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    itemsIndexed(
                        items = programs,
                        key = { idx, prog -> "epg_prog_${idx}_${prog.channelTvgId}_${prog.startTime}" }
                    ) { _, prog ->
                        val now = System.currentTimeMillis()
                        val isLive = now in prog.startTime..prog.endTime
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicInset(cornerRadius = 10.dp, depth = 1.5.dp)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${timeFmt.format(Date(prog.startTime))}-${timeFmt.format(Date(prog.endTime))}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isLive) palette.accentPrimary else palette.accentSecondary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = prog.title,
                                    fontSize = 12.sp,
                                    fontWeight = if (isLive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isLive) palette.accentPrimary else MaterialTheme.colorScheme.onSurface
                                )
                                prog.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(
                                        text = desc,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CleanEpgRow(
    channel: Channel,
    curProg: EpgProgram?,
    nextProg: EpgProgram?,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInteraction by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isCursorFocused = hasFocus || isFocusedByInteraction

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusGlow(
                isFocused = isCursorFocused,
                cornerRadius = 13.dp,
                focusedScale = 1.02f,
                borderWidth = 2.5.dp
            )
            .claymorphicCard(
                cornerRadius = 13.dp,
                elevation = if (isCursorFocused) 5.dp else 3.dp,
                surfaceColor = when {
                    isCursorFocused -> palette.raised
                    isSelected -> palette.pressed
                    else -> palette.surface
                },
                isPressed = isSelected && !isCursorFocused,
                accentTint = if (isSelected) palette.accentPrimary else null
            )
            .clip(RoundedCornerShape(13.dp))
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onSelect
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.width(136.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChannelLogoBadge(
                    channel = channel,
                    cornerRadius = 8.dp,
                    modifier = Modifier
                        .width(42.dp)
                        .height(34.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "${channel.channelNumber}  ${channel.groupName}",
                        fontSize = 10.sp,
                        color = if (isCursorFocused) palette.focusRingPrimary else palette.accentSecondary,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = channel.quality.replace(" FHD", "").replace(" HD", ""),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) palette.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = curProg?.let { "ŞİMDİ: ${it.title}" } ?: "Yayın bilgisi yok",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) palette.accentPrimary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (nextProg != null) {
                    Text(
                        text = "SONRAKİ: ${nextProg.title}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
