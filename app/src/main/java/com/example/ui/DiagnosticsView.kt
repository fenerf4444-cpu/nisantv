package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ChannelAliasEntity
import com.example.data.ChannelStreamStatus
import com.example.data.DeviceProfileEntity
import com.example.data.PlaybackErrorEntity
import com.example.data.PlaybackSessionEntity
import com.example.data.RegionalAvailabilityEntity
import com.example.data.SourceCacheEntity
import com.example.data.SourceRegistryEntity
import com.example.data.SourceSyncHistoryEntity
import com.example.data.StreamHealthEntity
import com.example.data.StreamPlaybackTestEntity
import com.example.data.StreamQualityScorer
import com.example.ui.theme.LocalNeumorphicPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DiagnosticsSectionTab(val label: String) {
    ALL("Tümü"),
    DEVICE_AND_SOURCES("Cihaz & Kaynaklar"),
    SESSIONS_AND_ERRORS("Oturumlar & Testler"),
    SCORES("Kalite Skorları")
}

@Composable
fun DiagnosticsView(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val healthList by viewModel.allStreamHealth.collectAsState()
    val sourceCaches by viewModel.allSourceCaches.collectAsState()
    val sourceRegistry by viewModel.sourceRegistry.collectAsState()
    val recentSessions by viewModel.recentPlaybackSessions.collectAsState()
    val recentErrors by viewModel.recentPlaybackErrors.collectAsState()
    val deviceProfile by viewModel.deviceProfile.collectAsState()
    val channels by viewModel.allChannels.collectAsState()
    val isSyncing by viewModel.isSyncingSources.collectAsState()
    val syncHistory by viewModel.syncHistory.collectAsState()
    val regionalAvailability by viewModel.regionalAvailability.collectAsState()
    val recentPlaybackTests by viewModel.recentPlaybackTests.collectAsState()
    val ambiguousAliases by viewModel.ambiguousAliases.collectAsState()

    var selectedTab by remember { mutableStateOf(DiagnosticsSectionTab.ALL) }

    val channelNameMap = remember(channels) {
        channels.associate { it.id to it.name }
    }

    val totalCount = channels.size
    val trCount = remember(channels) { channels.count { it.country.equals("TR", ignoreCase = true) } }
    val workingCount = remember(channels, healthList) {
        channels.count { viewModel.resolveEffectiveStreamStatus(it) == ChannelStreamStatus.WORKING }
    }
    val degradedOrGeoCount = remember(channels, healthList) {
        channels.count {
            val s = viewModel.resolveEffectiveStreamStatus(it)
            s == ChannelStreamStatus.TEMPORARILY_UNREACHABLE ||
                s == ChannelStreamStatus.REGIONAL_RESTRICTION ||
                s == ChannelStreamStatus.PERMANENTLY_UNAVAILABLE
        }
    }
    val newDiscoveryCount = remember(channels) { channels.count { it.isNewDiscovery } }
    val missingLogoCount = remember(channels) { channels.count { it.logoUrl.isNullOrBlank() } }
    val epgMatchPct = remember(channels, viewModel.currentPrograms.size, viewModel.nextPrograms.size) {
        if (channels.isEmpty()) 0
        else (channels.count { viewModel.currentPrograms[it.id] != null || viewModel.nextPrograms[it.id] != null } * 100) / channels.size
    }
    val lastSyncTimeLabel = remember(syncHistory) {
        syncHistory.firstOrNull()?.syncedAt?.let { formatTimestamp(it) } ?: "Henüz yok"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .spatialAmbientBackdrop(ambientAccent = palette.accentPrimary)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 980.dp)
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    var backFocused by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .testTag("diagnostics_back_button")
                            .size(48.dp)
                            .tvFocusGlow(isFocused = backFocused, cornerRadius = 12.dp, focusedScale = 1.08f)
                            .neumorphicExtruded(
                                cornerRadius = 12.dp,
                                shadowElevation = 4.dp,
                                surfaceColor = if (backFocused) palette.raised else palette.surface
                            )
                            .onFocusChanged { backFocused = it.isFocused }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
                            tint = if (backFocused) palette.focusRingPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Veri Kaynakları ve Kanal Sağlığı",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$totalCount Kanal ($trCount TR) • $workingCount Çalışıyor • ${sourceRegistry.size.coerceAtLeast(sourceCaches.size)} Kaynak • Son: $lastSyncTimeLabel",
                            fontSize = 11.sp,
                            color = palette.accentPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                var scanFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .testTag("diagnostics_scan_button")
                        .heightIn(min = 48.dp)
                        .tvFocusGlow(isFocused = scanFocused, cornerRadius = 12.dp, focusedScale = 1.06f)
                        .neumorphicExtruded(
                            cornerRadius = 12.dp,
                            shadowElevation = 4.dp,
                            surfaceColor = if (scanFocused) palette.raised else palette.surface,
                            accentTint = palette.accentPrimary
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .onFocusChanged { scanFocused = it.isFocused }
                        .clickable { viewModel.triggerChannelHealthRefresh() }
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Sağlık Taraması",
                            tint = if (scanFocused) palette.focusRingPrimary else palette.accentPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isSyncing) "Taranıyor..." else "Sağlık Taraması",
                            color = if (scanFocused) palette.focusRingPrimary else palette.accentPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Claymorphic Segmented Filter Tabs (TV D-Pad & Touch friendly)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(DiagnosticsSectionTab.entries) { tab ->
                    val isSelected = selectedTab == tab
                    var isFocused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .testTag("diagnostics_tab_${tab.name.lowercase()}")
                            .heightIn(min = 48.dp)
                            .tvFocusGlow(isFocused = isFocused, cornerRadius = 12.dp, focusedScale = 1.05f)
                            .then(
                                if (isSelected) {
                                    Modifier.neumorphicExtruded(
                                        cornerRadius = 12.dp,
                                        shadowElevation = 4.dp,
                                        surfaceColor = palette.raised,
                                        accentTint = palette.accentPrimary
                                    )
                                } else {
                                    Modifier.neumorphicInset(cornerRadius = 12.dp, depth = 2.dp)
                                }
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .onFocusChanged { isFocused = it.isFocused }
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = when {
                                isFocused -> palette.focusRingPrimary
                                isSelected -> palette.accentPrimary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val showDeviceAndSources = selectedTab == DiagnosticsSectionTab.ALL || selectedTab == DiagnosticsSectionTab.DEVICE_AND_SOURCES
            val showSessionsAndErrors = selectedTab == DiagnosticsSectionTab.ALL || selectedTab == DiagnosticsSectionTab.SESSIONS_AND_ERRORS
            val showScores = selectedTab == DiagnosticsSectionTab.ALL || selectedTab == DiagnosticsSectionTab.SCORES

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
            ) {
                if (selectedTab == DiagnosticsSectionTab.ALL) {
                    item {
                        SectionHeaderLabel(
                            title = "AĞ VE SAĞLIK ÖZETİ",
                            color = palette.accentPrimary
                        )
                    }
                    item {
                        NetworkHealthSummaryGrid(
                            totalCount = totalCount,
                            trCount = trCount,
                            workingCount = workingCount,
                            degradedOrGeoCount = degradedOrGeoCount,
                            newDiscoveryCount = newDiscoveryCount,
                            missingLogoCount = missingLogoCount,
                            epgMatchPct = epgMatchPct,
                            lastSyncLabel = lastSyncTimeLabel,
                            ambiguousCount = ambiguousAliases.size
                        )
                    }
                }

                if (showDeviceAndSources) {
                    item {
                        SectionHeaderLabel(
                            title = "CİHAZ PROFİLİ VE DONANIM KODECİ",
                            color = palette.accentPrimary
                        )
                    }
                    item {
                        DeviceProfileCard(profile = deviceProfile)
                    }

                    if (sourceRegistry.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(2.dp))
                            SectionHeaderLabel(
                                title = "KAYNAK KAYIT DEFTERİ (${sourceRegistry.size})",
                                color = palette.accentSecondary
                            )
                        }
                        items(sourceRegistry, key = { "reg_${it.sourceId}" }) { source ->
                            SourceRegistryDiagnosticCard(source = source)
                        }
                    }

                    if (syncHistory.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(2.dp))
                            SectionHeaderLabel(
                                title = "SENKRONİZASYON GEÇMİŞİ (${syncHistory.size})",
                                color = palette.accentPrimary
                            )
                        }
                        items(syncHistory.take(10), key = { "sync_${it.id}" }) { syncEntry ->
                            SourceSyncHistoryCard(entry = syncEntry)
                        }
                    }

                    if (regionalAvailability.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(2.dp))
                            SectionHeaderLabel(
                                title = "BÖLGESEL ERİŞİLEBİLİRLİK (${regionalAvailability.size})",
                                color = palette.accentSecondary
                            )
                        }
                        item {
                            RegionalSummaryCard(entries = regionalAvailability)
                        }
                    }

                    if (ambiguousAliases.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(2.dp))
                            SectionHeaderLabel(
                                title = "ŞÜPHELİ KANAL EŞLEŞMELERİ (${ambiguousAliases.size})",
                                color = palette.accentDanger
                            )
                        }
                        items(ambiguousAliases.take(10), key = { "amb_${it.aliasKey}" }) { alias ->
                            AmbiguousAliasCard(alias = alias)
                        }
                    }

                    if (sourceCaches.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(2.dp))
                            SectionHeaderLabel(
                                title = "HTTP ÖNBELLEK VE ETAG DURUMU (${sourceCaches.size})",
                                color = palette.accentSecondary
                            )
                        }
                        items(sourceCaches, key = { "cache_${it.url}" }) { cache ->
                            SourceCacheDiagnosticCard(cache = cache)
                        }
                    }
                }

                if (showSessionsAndErrors) {
                    item {
                        Spacer(modifier = Modifier.height(2.dp))
                        SectionHeaderLabel(
                            title = "7 AŞAMALI YAYIN DOĞRULAMA TESTLERİ (${recentPlaybackTests.size})",
                            color = palette.accentPrimary
                        )
                    }
                    if (recentPlaybackTests.isEmpty()) {
                        item {
                            EmptyDiagnosticNotice(
                                icon = Icons.Default.Analytics,
                                message = "Henüz 7 aşamalı yayın testi kaydedilmedi. 'Sağlık Taraması' başlattığınızda aşama bazlı sonuçlar burada görünür."
                            )
                        }
                    } else {
                        items(recentPlaybackTests.take(15), key = { "pbtest_${it.id}" }) { test ->
                            PlaybackTestStageCard(
                                channelName = channelNameMap[test.channelId] ?: test.channelId,
                                test = test
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(2.dp))
                        SectionHeaderLabel(
                            title = "SON OYNATMA OTURUMLARI (${recentSessions.size})",
                            color = palette.accentSuccess
                        )
                    }
                    if (recentSessions.isEmpty()) {
                        item {
                            EmptyDiagnosticNotice(
                                icon = Icons.Default.History,
                                message = "Henüz tamamlanmış oynatma oturumu kaydedilmedi. Kanal izledikçe ilk kare süresi ve tamponlama telemetrisi burada görünür."
                            )
                        }
                    } else {
                        items(recentSessions.take(15), key = { "sess_${it.id}" }) { session ->
                            PlaybackSessionDiagnosticCard(
                                channelName = channelNameMap[session.channelId] ?: session.channelId,
                                session = session
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(2.dp))
                        SectionHeaderLabel(
                            title = "SON OYNATMA HATALARI (${recentErrors.size})",
                            color = palette.accentDanger
                        )
                    }
                    if (recentErrors.isEmpty()) {
                        item {
                            EmptyDiagnosticNotice(
                                icon = Icons.Default.ErrorOutline,
                                message = "Kayıtlı oynatma hatası yok."
                            )
                        }
                    } else {
                        items(recentErrors.take(15), key = { "err_${it.id}" }) { error ->
                            PlaybackErrorDiagnosticCard(
                                channelName = channelNameMap[error.channelId] ?: error.channelId,
                                error = error
                            )
                        }
                    }
                }

                if (showScores) {
                    item {
                        Spacer(modifier = Modifier.height(2.dp))
                        SectionHeaderLabel(
                            title = "YAYIN KALİTE PUANLARI (0–100 SKOR)",
                            color = palette.accentPrimary
                        )
                    }
                    if (healthList.isEmpty()) {
                        item {
                            EmptyDiagnosticNotice(
                                icon = Icons.Default.Analytics,
                                message = "Henüz yayın ölçümü yok. Kanalları oynattıkça veya 'Sağlık Taraması' başlattıkça her kaynağın 0-100 puanı burada görünecektir."
                            )
                        }
                    } else {
                        items(healthList, key = { "health_${it.url}" }) { health ->
                            StreamHealthDiagnosticCard(
                                channelName = channelNameMap[health.channelId] ?: health.channelId,
                                health = health
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderLabel(title: String, color: Color) {
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        color = color,
        letterSpacing = 0.8.sp
    )
}

@Composable
private fun EmptyDiagnosticNotice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String
) {
    val palette = LocalNeumorphicPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicInset(cornerRadius = 12.dp, depth = 2.dp)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LiquidGlassIconOrb(
                icon = icon,
                contentDescription = null,
                accentColor = palette.accentPrimary,
                isActive = true,
                orbSize = 38.dp,
                iconSize = 20.dp,
                cornerRadius = 12.dp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun DeviceProfileCard(profile: DeviceProfileEntity?) {
    val palette = LocalNeumorphicPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 14.dp,
                shadowElevation = 4.dp,
                surfaceColor = palette.surface,
                accentTint = palette.accentPrimary
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidGlassIconOrb(
                    icon = Icons.Default.DeveloperBoard,
                    contentDescription = null,
                    accentColor = palette.accentPrimary,
                    isActive = true,
                    orbSize = 36.dp,
                    iconSize = 18.dp,
                    cornerRadius = 10.dp
                )
                Column {
                    Text(
                        text = if (profile != null) "Form Faktörü: ${profile.formFactor}" else "Cihaz Profili Yükleniyor",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (profile != null) {
                            "Android API ${profile.sdkInt} • ${profile.totalRamMb} MB RAM • ${profile.screenResolution} • Ağ: ${profile.networkType}"
                        } else {
                            "Donanım ve kodek yetenekleri taranıyor..."
                        },
                        fontSize = 11.sp,
                        color = palette.accentPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (profile != null) {
                StatusPill(label = profile.formFactor, color = palette.accentPrimary)
            }
        }

        if (profile != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .neumorphicInset(cornerRadius = 10.dp, depth = 2.dp)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "DONANIM KODEKLERİ",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.accentSuccess
                    )
                    Text(
                        text = profile.hardwareCodecs.ifBlank { "Standart AVC/HEVC" },
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .neumorphicInset(cornerRadius = 10.dp, depth = 2.dp)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "YAZILIM KODEKLERİ",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.accentSecondary
                    )
                    Text(
                        text = profile.softwareCodecs.ifBlank { "Sistem varsayılanı" },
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

@Composable
private fun SourceRegistryDiagnosticCard(source: SourceRegistryEntity) {
    val palette = LocalNeumorphicPalette.current
    val isHealthy = source.lastStatusCode in 200..399 && source.lastError.isBlank()
    val statusColor = when {
        !source.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
        source.lastStatusCode == 0 -> palette.accentSecondary
        isHealthy -> palette.accentSuccess
        else -> palette.accentDanger
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 12.dp,
                shadowElevation = 3.dp,
                surfaceColor = palette.surface
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiquidGlassIconOrb(
            icon = Icons.Default.Storage,
            contentDescription = null,
            accentColor = statusColor,
            isActive = isHealthy,
            orbSize = 36.dp,
            iconSize = 17.dp,
            cornerRadius = 10.dp
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = source.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusPill(label = source.kind, color = palette.accentSecondary)
                if (source.isGlobalPool) {
                    StatusPill(label = "GLOBAL", color = palette.accentPrimary)
                }
            }
            Text(
                text = source.url,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val errPart = if (source.lastError.isNotBlank()) " • Hata: ${source.lastError}" else ""
            Text(
                text = "Öncelik #${source.priority} • Güven ${(source.reliability * 100).toInt()}% • HTTP ${source.lastStatusCode} • ${source.itemCount} öğe$errPart",
                fontSize = 10.sp,
                color = statusColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = formatTimestamp(source.lastSyncAt),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SourceCacheDiagnosticCard(cache: SourceCacheEntity) {
    val palette = LocalNeumorphicPalette.current
    val statusColor = if (cache.isHealthy) palette.accentSuccess else palette.accentDanger
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 11.dp,
                shadowElevation = 2.5.dp,
                surfaceColor = palette.surface
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeuomorphicLedDot(color = statusColor, isActive = true, size = 8.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = cache.sourceName,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = cache.url,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val etagInfo = cache.etag?.let { "ETag: ${it.take(12)}..." } ?: "Önbellek yok"
            Text(
                text = "HTTP ${cache.lastStatusCode} • ${cache.itemCount} kayıt • $etagInfo",
                fontSize = 10.sp,
                color = if (cache.isHealthy) palette.accentPrimary else palette.accentDanger,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = formatTimestamp(cache.lastFetchedAt),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlaybackSessionDiagnosticCard(
    channelName: String,
    session: PlaybackSessionEntity
) {
    val palette = LocalNeumorphicPalette.current
    val statusColor = if (session.endedCleanly) palette.accentSuccess else palette.accentDanger
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 12.dp,
                shadowElevation = 3.dp,
                surfaceColor = palette.surface
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeuomorphicLedDot(color = statusColor, isActive = true, size = 8.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = channelName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusPill(label = session.deviceFormFactor, color = palette.accentPrimary)
                if (!session.endedCleanly) {
                    StatusPill(label = "KESİNTİ", color = palette.accentDanger)
                }
            }
            val durationSec = if (session.endedAt > session.startedAt) {
                "${(session.endedAt - session.startedAt) / 1000L}sn"
            } else {
                "Aktif"
            }
            val firstFramePart = if (session.firstFrameMs > 0L) "İlk kare: ${session.firstFrameMs}ms" else "İlk kare: —"
            val bitratePart = if (session.bitrateBps > 0L) "${session.bitrateBps / 1000L} kbps" else ""
            val details = listOfNotNull(
                durationSec,
                firstFramePart,
                "Tampon: ${session.bufferingCount}x (${session.totalBufferingMs}ms)",
                session.resolution.ifBlank { null },
                bitratePart.ifBlank { null }
            ).joinToString(" • ")
            Text(
                text = details,
                fontSize = 10.sp,
                color = palette.accentPrimary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatTimestamp(session.startedAt),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlaybackErrorDiagnosticCard(
    channelName: String,
    error: PlaybackErrorEntity
) {
    val palette = LocalNeumorphicPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 12.dp,
                shadowElevation = 3.dp,
                surfaceColor = palette.surface,
                accentTint = palette.accentDanger
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeuomorphicLedDot(color = palette.accentDanger, isActive = true, size = 8.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = channelName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusPill(label = error.errorCategory, color = palette.accentDanger)
                if (error.httpStatus > 0) {
                    StatusPill(label = "HTTP ${error.httpStatus}", color = palette.accentSecondary)
                }
            }
            Text(
                text = error.message.ifBlank { "Kod: ${error.errorCode}" },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = error.streamUrl,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatTimestamp(error.occurredAt),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StreamHealthDiagnosticCard(
    channelName: String,
    health: StreamHealthEntity
) {
    val palette = LocalNeumorphicPalette.current
    val isCircuitOpen = StreamQualityScorer.isCircuitOpen(health)
    val resolvedState = health.healthState.takeIf { it.isNotBlank() && it != "UNKNOWN" }
        ?: StreamQualityScorer.classifyHealthState(health)

    val stateColor = when (resolvedState) {
        "HEALTHY" -> palette.accentSuccess
        "DEGRADED" -> palette.accentSecondary
        "GEO_BLOCKED", "UNSUPPORTED_FORMAT", "UNHEALTHY" -> palette.accentDanger
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val scoreColor = when {
        isCircuitOpen -> palette.accentDanger
        health.qualityScore >= 75f -> palette.accentSuccess
        health.qualityScore >= 50f -> palette.accentSecondary
        else -> palette.accentDanger
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 12.dp,
                shadowElevation = 3.dp,
                surfaceColor = palette.surface
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .neumorphicInset(cornerRadius = 11.dp, depth = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${health.qualityScore.toInt()}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = scoreColor
                )
                Text(
                    text = "PUAN",
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = channelName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusPill(label = resolvedState, color = stateColor)
                if (isCircuitOpen) {
                    StatusPill(label = "DEVRE AÇIK", color = palette.accentDanger)
                }
            }

            Text(
                text = health.url,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            val resInfo = health.resolution.ifBlank { "Çözünürlük bekliyor" }
            val codecInfo = listOf(health.videoCodec, health.audioCodec).filter { it.isNotBlank() }.joinToString("/")
            val bitrateInfo = if (health.bitrateBps > 0) "${health.bitrateBps / 1000} kbps" else ""
            val metricsLine = listOfNotNull(
                "Başarı: ${health.successCount}/${health.successCount + health.failureCount}",
                if (health.firstFrameTimeMs > 0) "${health.firstFrameTimeMs}ms" else null,
                resInfo,
                codecInfo.ifBlank { null },
                bitrateInfo.ifBlank { null }
            ).joinToString(" • ")

            Text(
                text = metricsLine,
                fontSize = 10.sp,
                color = palette.accentPrimary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val checkLabel = if (health.lastSuccessAt > 0L) {
                "Son başarılı: ${formatTimestamp(health.lastSuccessAt)}"
            } else {
                "Son hata: ${health.lastErrorReason.ifBlank { "Doğrulanmadı" }}"
            }
            Text(
                text = "$checkLabel • Kaynak: ${health.sourceName}",
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NetworkHealthSummaryGrid(
    totalCount: Int,
    trCount: Int,
    workingCount: Int,
    degradedOrGeoCount: Int,
    newDiscoveryCount: Int,
    missingLogoCount: Int,
    epgMatchPct: Int,
    lastSyncLabel: String,
    ambiguousCount: Int
) {
    val palette = LocalNeumorphicPalette.current
    Column(
        modifier = Modifier
            .testTag("diagnostics_kpi_grid")
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 14.dp,
                shadowElevation = 4.dp,
                surfaceColor = palette.surface,
                accentTint = palette.accentPrimary
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiStatTile("Toplam Kanal", "$totalCount", palette.accentPrimary, Modifier.weight(1f))
            KpiStatTile("Türkiye Kanalı", "$trCount", palette.accentSecondary, Modifier.weight(1f))
            KpiStatTile("Çalışan Yayın", "$workingCount", palette.accentSuccess, Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiStatTile("Erişim/Bölge Sorunu", "$degradedOrGeoCount", palette.accentDanger, Modifier.weight(1f))
            KpiStatTile("Yeni Keşif", "$newDiscoveryCount", palette.accentPrimary, Modifier.weight(1f))
            KpiStatTile("Logosu Eksik", "$missingLogoCount", palette.accentSecondary, Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiStatTile("EPG Eşleşme", "%$epgMatchPct", palette.accentSuccess, Modifier.weight(1f))
            KpiStatTile("Son Güncelleme", lastSyncLabel, palette.accentPrimary, Modifier.weight(1f))
            KpiStatTile("Şüpheli Eşleşme", "$ambiguousCount", if (ambiguousCount > 0) palette.accentDanger else palette.accentSuccess, Modifier.weight(1f))
        }
    }
}

@Composable
private fun KpiStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .neumorphicInset(cornerRadius = 10.dp, depth = 2.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SourceSyncHistoryCard(entry: SourceSyncHistoryEntity) {
    val palette = LocalNeumorphicPalette.current
    val statusColor = if (entry.succeeded) palette.accentSuccess else palette.accentDanger
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(cornerRadius = 12.dp, shadowElevation = 3.dp, surfaceColor = palette.surface)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeuomorphicLedDot(color = statusColor, isActive = true, size = 8.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = entry.sourceName,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusPill(label = "HTTP ${entry.httpStatus}", color = statusColor)
                if (entry.newlyDiscovered > 0) {
                    StatusPill(label = "+${entry.newlyDiscovered} YENİ", color = palette.accentPrimary)
                }
            }
            val errTxt = if (entry.errorMessage.isNotBlank()) " • Hata: ${entry.errorMessage}" else ""
            val genTxt = if (entry.generatedAt.isNotBlank()) " • İndeks: ${entry.generatedAt}" else ""
            Text(
                text = "${entry.channelsTotal} kanal • ${entry.updatedCount} güncellendi • ${entry.durationMs}ms$genTxt$errTxt",
                fontSize = 10.sp,
                color = statusColor,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = formatTimestamp(entry.syncedAt),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RegionalSummaryCard(entries: List<RegionalAvailabilityEntity>) {
    val palette = LocalNeumorphicPalette.current
    val blocked = entries.count { it.isGeoBlocked }
    val accessible = entries.size - blocked
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(cornerRadius = 12.dp, shadowElevation = 3.dp, surfaceColor = palette.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Bölgesel Erişim Kısıtlaması Analizi",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$accessible kanal bölgede erişilebilir • $blocked kanal coğrafi kısıtlı",
                fontSize = 10.5.sp,
                color = if (blocked > 0) palette.accentSecondary else palette.accentSuccess,
                fontWeight = FontWeight.SemiBold
            )
        }
        StatusPill(label = "$blocked KISITLI", color = if (blocked > 0) palette.accentDanger else palette.accentSuccess)
    }
}

@Composable
private fun AmbiguousAliasCard(alias: ChannelAliasEntity) {
    val palette = LocalNeumorphicPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(
                cornerRadius = 11.dp,
                shadowElevation = 2.dp,
                surfaceColor = palette.surface,
                accentTint = palette.accentDanger
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeuomorphicLedDot(color = palette.accentDanger, isActive = true, size = 7.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${alias.displayName} (${alias.aliasKey}) -> ${alias.canonicalChannelId}",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Güven: ${(alias.confidence * 100).toInt()}% • Manuel doğrulama önerilir",
                fontSize = 9.5.sp,
                color = palette.accentDanger
            )
        }
    }
}

@Composable
private fun PlaybackTestStageCard(
    channelName: String,
    test: StreamPlaybackTestEntity
) {
    val palette = LocalNeumorphicPalette.current
    val statusColor = if (test.succeeded) palette.accentSuccess else palette.accentDanger
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicExtruded(cornerRadius = 12.dp, shadowElevation = 3.dp, surfaceColor = palette.surface)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeuomorphicLedDot(color = statusColor, isActive = true, size = 8.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = channelName,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusPill(label = "AŞAMA ${test.stageReached}/7: ${test.stageName}", color = statusColor)
                if (test.httpStatus > 0) {
                    StatusPill(label = "HTTP ${test.httpStatus}", color = palette.accentPrimary)
                }
            }
            val details = listOfNotNull(
                if (test.dnsResolved) "DNS OK" else "DNS Hata",
                if (test.manifestValid) "Manifest OK" else null,
                if (test.segmentBytesRead > 0) "${test.segmentBytesRead}B segment" else null,
                test.resolution.ifBlank { null },
                if (test.firstFrameMs > 0L) "${test.firstFrameMs}ms" else null,
                test.errorReason.ifBlank { null }
            ).joinToString(" • ")
            Text(
                text = details,
                fontSize = 10.sp,
                color = statusColor,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = formatTimestamp(test.lastUpdated),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 8.sp,
            fontWeight = FontWeight.ExtraBold,
            color = color,
            maxLines = 1
        )
    }
}

private fun formatTimestamp(ms: Long): String {
    if (ms <= 0L) return "—"
    return try {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
    } catch (_: Exception) {
        "—"
    }
}
