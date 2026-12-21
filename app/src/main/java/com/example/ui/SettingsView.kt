package com.example.ui

import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewQuilt
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.Channel
import com.example.data.UiDesignStyle
import com.example.ui.theme.IndustrialOrange
import com.example.ui.theme.LocalNeumorphicPalette
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoseLive
import com.example.ui.theme.SignalGold
import com.example.utils.SharedPlayerController
import com.example.utils.computeProportionalResizeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
@Composable
fun SettingsView(
    viewModel: MainViewModel,
    playerController: SharedPlayerController? = null,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {}
) {
    val palette = LocalNeumorphicPalette.current
    val dataSaver by viewModel.isDataSaverEnabled.collectAsState()
    val hideDead by viewModel.isHideDeadFeedsEnabled.collectAsState()
    val darkMode by viewModel.isDarkMode.collectAsState()
    val hasPin by viewModel.pinHash.collectAsState()
    val internationalEnabled by viewModel.isInternationalEnabled.collectAsState()
    val vodEnabled by viewModel.isVodEnabled.collectAsState()
    val autoSyncEnabled by viewModel.isAutoSyncEnabled.collectAsState()
    val channelBrowseMode by viewModel.channelBrowseMode.collectAsState()
    val syncIntervalHours by viewModel.syncIntervalHours.collectAsState()
    val aspectRatioMode by viewModel.aspectRatio.collectAsState()
    val sleepTimerMinutes by viewModel.sleepTimerMinutes.collectAsState()
    val sleepRemainingSecs by viewModel.sleepTimerRemainingSeconds
    val isSyncing by viewModel.isSyncingSources.collectAsState()
    val selectedChannel by viewModel.selectedChannel.collectAsState()
    val uiDesignStyle by viewModel.uiDesignStyle.collectAsState()
    val audioVolumePercent by viewModel.audioVolumePercent.collectAsState()
    val audioProfile by viewModel.audioProfile.collectAsState()
    val screenBrightnessPercent by viewModel.screenBrightnessPercent.collectAsState()
    val autoPipEnabled by viewModel.autoPipEnabled.collectAsState()
    val autoResumeFullscreen by viewModel.autoResumeFullscreen.collectAsState()
    val zappingDelayMs by viewModel.zappingDelayMs.collectAsState()
    val hapticFeedbackEnabled by viewModel.hapticFeedbackEnabled.collectAsState()
    val bufferProfile by viewModel.bufferProfile.collectAsState()
    val dnsMode by viewModel.dnsMode.collectAsState()
    val customChannelOrder by viewModel.customChannelOrder.collectAsState()
    val isNetworkOnline by viewModel.isNetworkOnline.collectAsState()
    val networkTypeLabel by viewModel.networkTypeLabel.collectAsState()
    val liveSourcesStatus by viewModel.liveSourcesStatus.collectAsState()
    val customM3uUrl by viewModel.customM3uUrl.collectAsState()
    val customM3uSources by viewModel.customM3uSources.collectAsState()
    val disabledSourceIds by viewModel.disabledSourceIds.collectAsState()
    val programReminders by viewModel.programReminders.collectAsState()
    val allChannels by viewModel.allChannels.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var showPinSetupDialog by remember { mutableStateOf(false) }
    var setupPinText by remember { mutableStateOf("") }
    var setupPinError by remember { mutableStateOf<String?>(null) }
    var showCustomM3uDialog by remember { mutableStateOf(false) }
    var customM3uInput by remember { mutableStateOf("") }
    var customM3uError by remember { mutableStateOf<String?>(null) }
    var showSourcesManagerDialog by remember { mutableStateOf(false) }
    var newSourceName by remember { mutableStateOf("") }
    var newSourceUrl by remember { mutableStateOf("") }
    var newSourceError by remember { mutableStateOf<String?>(null) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    val localM3uLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val importedCount = withContext(Dispatchers.IO) {
                    runCatching {
                        val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                        val displayName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Yerel M3U"
                        if (content.contains("#EXTINF", ignoreCase = true)) {
                            viewModel.importLocalM3uContent(displayName, content)
                        } else 0
                    }.getOrDefault(0)
                }
                actionFeedback = if (importedCount > 0) {
                    "$importedCount kanal yerel M3U dosyasından içe aktarıldı"
                } else {
                    "Geçerli M3U içeriği bulunamadı"
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = viewModel.exportBackupJson()
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(payload)
                        }
                        true
                    }.getOrDefault(false)
                }
                actionFeedback = if (ok) "Yedek dosyası kaydedildi" else "Yedek oluşturulamadı"
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                        raw.isNotBlank() && viewModel.importBackupJson(raw)
                    }.getOrDefault(false)
                }
                actionFeedback = if (ok) "Yedek başarıyla geri yüklendi" else "Geçersiz yedek dosyası"
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .spatialAmbientBackdrop(ambientAccent = palette.accentPrimary)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val isWideLayout = maxWidth >= 620.dp && maxWidth > maxHeight
        val borderCol = if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFBBD0E6)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isWideLayout) 16.dp else 12.dp, vertical = 8.dp)
        ) {
            // Compact Header Ribbon
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                var isBackFocused by remember { mutableStateOf(false) }
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .testTag("settings_back_button")
                        .size(48.dp)
                        .tvFocusGlow(isFocused = isBackFocused, cornerRadius = 12.dp, focusedScale = 1.07f, borderWidth = 2.dp)
                        .neumorphicExtruded(
                            cornerRadius = 11.dp,
                            shadowElevation = 3.dp,
                            surfaceColor = if (isBackFocused) palette.raised else palette.surface
                        )
                        .onFocusChanged { isBackFocused = it.isFocused }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Geri",
                        tint = if (isBackFocused) palette.focusRingPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nisan TV Kontrol Merkezi",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = actionFeedback ?: when {
                            isSyncing -> "Kaynaklar arka planda güncelleniyor..."
                            selectedChannel != null -> "Canlı yayın kesintisiz devam ediyor • Ayarları anlık uygulayın"
                            else -> "Kumanda yön tuşlarıyla gezinip OK ile değiştirin"
                        },
                        fontSize = 10.5.sp,
                        color = palette.accentPrimary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (selectedChannel != null && playerController != null) {
                    var fsBtnFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .testTag("settings_return_fullscreen_button")
                            .defaultMinSize(minHeight = 36.dp)
                            .tvFocusGlow(isFocused = fsBtnFocused, cornerRadius = 10.dp, focusedScale = 1.05f, borderWidth = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentPrimary)
                            .onFocusChanged { fsBtnFocused = it.isFocused }
                            .clickable(onClick = onOpenPlayer)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Tam Ekrana Dön",
                            tint = Color(0xFF040810),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Tam Ekran",
                            color = Color(0xFF040810),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            val settingsListContent: @Composable (Modifier) -> Unit = { listModifier ->
                LazyColumn(
                    modifier = listModifier.testTag("settings_list"),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
                ) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(118.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF060D1F))
                                .border(
                                    width = 1.dp,
                                    brush = Brush.linearGradient(
                                        listOf(
                                            SignalGold.copy(alpha = 0.55f),
                                            Color.White.copy(alpha = 0.14f),
                                            NeonCyan.copy(alpha = 0.5f)
                                        )
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .testTag("nisantv_3d_logo_banner"),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_nisantv_logo_banner),
                                contentDescription = "NİSANTV 3D Logo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    item {
                        SettingsSectionHeader("ARAYÜZ TASARIM DİLİ")
                    }

                    item {
                        SettingsPanelCard(
                            title = "Arayüz Tasarım Stili",
                            subtitle = "Liquid Glass veya Braun / Teenage Engineering ilhamlı Dokunsal Endüstriyel 2.0 arasında seçin",
                            icon = Icons.Rounded.Palette
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DesignStyleOptionCard(
                                    title = "Liquid Glass UI",
                                    subtitle = "Uzamsal buzlu cam ve yumuşak ışık",
                                    icon = Icons.Rounded.AutoAwesome,
                                    accent = NeonCyan,
                                    selected = uiDesignStyle == UiDesignStyle.LIQUID_GLASS,
                                    testTag = "design_style_liquid_glass",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.setUiDesignStyle(UiDesignStyle.LIQUID_GLASS)
                                        actionFeedback = "Arayüz: Liquid Glass UI aktif"
                                    }
                                )
                                DesignStyleOptionCard(
                                    title = "Tactile Skeuomorphism 2.0",
                                    subtitle = "Mat plastik tuşlar, döner kadran",
                                    icon = Icons.Rounded.Tune,
                                    accent = IndustrialOrange,
                                    selected = uiDesignStyle == UiDesignStyle.TACTILE_INDUSTRIAL,
                                    testTag = "design_style_tactile_industrial",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.setUiDesignStyle(UiDesignStyle.TACTILE_INDUSTRIAL)
                                        actionFeedback = "Arayüz: Dokunsal Endüstriyel 2.0 aktif"
                                    }
                                )
                            }
                        }
                    }

                    item {
                        SettingsSectionHeader("SES MOTORU (DOKUNSAL KADRAN)")
                    }

                    item {
                        val audioProfiles = listOf("Standart", "Sinema", "Konuşma", "Gece")
                        SettingsPanelCard(
                            title = "Ses Seviyesi ve Akustik Profil",
                            subtitle = "Döner kadranla çıkış kazancını ayarlayın, profil seçimi kalıcı olarak saklanır",
                            icon = Icons.AutoMirrored.Rounded.VolumeUp
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TactileRotaryKnob(
                                    label = "Ses Kazancı",
                                    value = audioVolumePercent,
                                    valueRange = 0..100,
                                    step = 5,
                                    valueLabel = "%$audioVolumePercent",
                                    accentColor = if (palette.isIndustrial) IndustrialOrange else NeonCyan,
                                    hapticEnabled = hapticFeedbackEnabled,
                                    testTag = "knob_audio_volume",
                                    onValueChange = { pct ->
                                        viewModel.setAudioVolumePercent(pct)
                                        actionFeedback = "Ses kazancı: %$pct"
                                    }
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "AKUSTİK PROFİL",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.6.sp,
                                        color = palette.accentSecondary
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(audioProfiles) { prof ->
                                            SettingsOptionChip(
                                                label = prof,
                                                selected = audioProfile == prof,
                                                accent = if (palette.isIndustrial) IndustrialOrange else NeonCyan,
                                                testTag = "audio_profile_$prof",
                                                onClick = {
                                                    viewModel.setAudioProfile(prof)
                                                    actionFeedback = "Ses profili: $prof"
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (playerController != null) {
                        item {
                            val isMuted = playerController.isMuted
                            SettingsRow(
                                title = if (isMuted) "Ses Çıkışı: Sessizde" else "Ses Çıkışı: Açık",
                                subtitle = "Ayarları düzenlerken canlı yayının sesini anında açıp kapatın",
                                icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                actionContent = {
                                    SkeuomorphicTactileSwitch(
                                        checked = !isMuted,
                                        onCheckedChange = { enabled ->
                                            playerController.setMuted(!enabled)
                                            actionFeedback = if (enabled) "Ses açıldı" else "Ses kapatıldı"
                                        },
                                        focusable = false
                                    )
                                },
                                onClick = {
                                    val nextMuted = !isMuted
                                    playerController.setMuted(nextMuted)
                                    actionFeedback = if (nextMuted) "Ses kapatıldı" else "Ses açıldı"
                                }
                            )
                        }
                    }

                    item {
                        SettingsSectionHeader("KAMERA, GÖRÜNTÜ VE KADRAJ KONTROLÜ")
                    }

                    item {
                        SettingsPanelCard(
                            title = "Kadraj ve Parlaklık Kalibrasyonu",
                            subtitle = "Kadran ile parlaklığı ayarlayın (${if (screenBrightnessPercent == 0) "Oto" else "%$screenBrightnessPercent"}), boyutlandırma: ${viewModel.aspectRatioModeLabel(aspectRatioMode)}",
                            icon = Icons.Rounded.CameraEnhance
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TactileRotaryKnob(
                                    label = "Parlaklık",
                                    value = screenBrightnessPercent,
                                    valueRange = 0..100,
                                    step = 5,
                                    valueLabel = if (screenBrightnessPercent == 0) "Oto" else "%$screenBrightnessPercent",
                                    accentColor = SignalGold,
                                    hapticEnabled = hapticFeedbackEnabled,
                                    testTag = "knob_screen_brightness",
                                    onValueChange = { pct ->
                                        viewModel.setScreenBrightnessPercent(pct)
                                        actionFeedback = if (pct == 0) "Parlaklık: Otomatik" else "Parlaklık: %$pct"
                                    }
                                )
                                val isAutoSize = aspectRatioMode == 0
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "AKILLI EKRAN BOYUTLANDIRMA",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.6.sp,
                                        color = palette.accentSecondary
                                    )
                                    SettingsOptionChip(
                                        label = if (isAutoSize) "Otomatik Oran Algılama: AÇIK" else "Tam Doldur Aktif • Otomatiğe Geç",
                                        selected = isAutoSize,
                                        accent = NeonCyan,
                                        testTag = "aspect_auto_chip",
                                        onClick = {
                                            viewModel.cycleAspectRatio()
                                            val nextLabel = if (isAutoSize) "Tam Doldur" else "Oto Boyut (Otomatik Algılama)"
                                            actionFeedback = "Ekran uyumu: $nextLabel"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        SettingsRow(
                            title = "Otomatik PiP (Pencere İçi Pencere)",
                            subtitle = "Tam ekranda Ana Tuş ile çıkıldığında yayını küçük pencerede açık tutar",
                            icon = Icons.Rounded.PictureInPictureAlt,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = autoPipEnabled,
                                    onCheckedChange = {
                                        viewModel.setAutoPipEnabled(it)
                                        actionFeedback = if (it) "Otomatik PiP açık" else "Otomatik PiP kapalı"
                                    },
                                    focusable = false,
                                    modifier = Modifier.testTag("auto_pip_switch")
                                )
                            },
                            onClick = {
                                val next = !autoPipEnabled
                                viewModel.setAutoPipEnabled(next)
                                actionFeedback = if (next) "Otomatik PiP açık" else "Otomatik PiP kapalı"
                            }
                        )
                    }

                    item {
                        SettingsSectionHeader("ÜRETKENLİK VE HIZLI ERİŞİM")
                    }

                    item {
                        SettingsPanelCard(
                            title = "Rakamla Kanal Geçiş Gecikmesi (Zapping)",
                            subtitle = "Kumandadan kanal numarası tuşlandıktan sonra otomatik geçiş bekleme süresi",
                            icon = Icons.Rounded.Bolt
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TactileRotaryKnob(
                                    label = "Geçiş Hızı",
                                    value = zappingDelayMs,
                                    valueRange = 800..2400,
                                    step = 200,
                                    valueLabel = "${zappingDelayMs}ms",
                                    accentColor = palette.accentPrimary,
                                    hapticEnabled = hapticFeedbackEnabled,
                                    testTag = "knob_zapping_delay",
                                    onValueChange = { ms ->
                                        viewModel.setZappingDelayMs(ms)
                                        actionFeedback = "Kanal geçiş gecikmesi: ${ms}ms"
                                    }
                                )
                                Text(
                                    text = "Düşük değer (800ms) seri kanal değiştirme hızı sağlar, yüksek değer (2400ms) 3 haneli kanal girişinde rahatlık sunar.",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    item {
                        SettingsRow(
                            title = "Açılışta Son Kanalı Tam Ekran Başlat",
                            subtitle = "Uygulama her açıldığında son bıraktığınız kanalı ve ayarları birebir sürdürür",
                            icon = Icons.Rounded.PlayCircleOutline,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = autoResumeFullscreen,
                                    onCheckedChange = {
                                        viewModel.setAutoResumeFullscreen(it)
                                        actionFeedback = if (it) "Açılışta son kanal tam ekran açılacak" else "Açılışta ana menü açılacak"
                                    },
                                    focusable = false,
                                    modifier = Modifier.testTag("auto_resume_fullscreen_switch")
                                )
                            },
                            onClick = {
                                val next = !autoResumeFullscreen
                                viewModel.setAutoResumeFullscreen(next)
                                actionFeedback = if (next) "Açılışta son kanal tam ekran açılacak" else "Açılışta ana menü açılacak"
                            }
                        )
                    }

                    item {
                        SettingsSectionHeader("DONANIM VE SİSTEM KONTROLÜ")
                    }

                    item {
                        SettingsRow(
                            title = "Dokunsal Titreşim (Haptic Feedback)",
                            subtitle = "Kadran dönüşü, fiziksel anahtar ve kanal sıralamada dokunsal titreşim verir",
                            icon = Icons.Rounded.Vibration,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = hapticFeedbackEnabled,
                                    onCheckedChange = {
                                        viewModel.setHapticFeedbackEnabled(it)
                                        actionFeedback = if (it) "Dokunsal titreşim açık" else "Dokunsal titreşim kapalı"
                                    },
                                    focusable = false,
                                    modifier = Modifier.testTag("haptic_feedback_switch")
                                )
                            },
                            onClick = {
                                val next = !hapticFeedbackEnabled
                                viewModel.setHapticFeedbackEnabled(next)
                                actionFeedback = if (next) "Dokunsal titreşim açık" else "Dokunsal titreşim kapalı"
                            }
                        )
                    }

                    item {
                        val bufferProfiles = listOf("Hızlı", "Dengeli", "Kararlı")
                        SettingsPanelCard(
                            title = "Akış Tampon Profili: $bufferProfile",
                            subtitle = "Hızlı mod kanal açılışını kısaltır; Kararlı mod dalgalı bağlantılarda donmayı önler",
                            icon = Icons.Rounded.Memory
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                bufferProfiles.forEach { prof ->
                                    SettingsOptionChip(
                                        label = prof,
                                        selected = bufferProfile == prof,
                                        accent = SignalGold,
                                        testTag = "buffer_profile_$prof",
                                        onClick = {
                                            viewModel.setBufferProfile(prof)
                                            actionFeedback = "Tampon profili: $prof"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        val activeDns = com.example.utils.DnsProtectionMode.fromKey(dnsMode)
                        SettingsPanelCard(
                            title = "Ağ ve DNS Koruması: ${activeDns.labelTr}",
                            subtitle = "${activeDns.descriptionTr} VPN kurulumu gerekmez; bölge kısıtlı (geo-block) yayınlar hariç bağlantı kopmalarını azaltır.",
                            icon = Icons.Rounded.Dns
                        ) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(com.example.utils.DnsProtectionMode.entries) { mode ->
                                    SettingsOptionChip(
                                        label = mode.shortTr,
                                        selected = activeDns == mode,
                                        accent = NeonCyan,
                                        testTag = "dns_mode_${mode.key}",
                                        onClick = {
                                            viewModel.setDnsMode(mode.key)
                                            playerController?.retry()
                                            actionFeedback = "DNS modu: ${mode.labelTr}"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (customChannelOrder.isNotEmpty()) {
                        item {
                            SettingsRow(
                                title = "Özel Kanal Sıralamasını Sıfırla",
                                subtitle = "Basılı tutarak özelleştirdiğiniz ${customChannelOrder.size} kayıtlı sıra tercihini temizler",
                                icon = Icons.Rounded.RestartAlt,
                                actionContent = {
                                    TactileActionPill(
                                        text = "Sıfırla",
                                        accentColor = palette.accentDanger
                                    )
                                },
                                onClick = {
                                    viewModel.resetCustomChannelOrder()
                                    actionFeedback = "Özel kanal sıralaması varsayılana sıfırlandı"
                                }
                            )
                        }
                    }

                    item {
                        SettingsRow(
                            title = "Veri Tasarrufu Modu",
                            subtitle = "Akışı 720p / 1.5 Mbps ile sınırlar, zayıf ağlarda donmayı azaltır",
                            icon = Icons.Default.Speed,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = dataSaver,
                                    onCheckedChange = {
                                        viewModel.setDataSaverEnabled(it)
                                        actionFeedback = if (it) "Veri tasarrufu açıldı" else "Tam kalite aktif"
                                    },
                                    focusable = false
                                )
                            },
                            onClick = {
                                val next = !dataSaver
                                viewModel.setDataSaverEnabled(next)
                                actionFeedback = if (next) "Veri tasarrufu açıldı" else "Tam kalite aktif"
                            }
                        )
                    }

                    item {
                        SettingsSectionHeader("AĞ VE KAYNAK SAĞLIĞI")
                    }

                    item {
                        SettingsRow(
                            title = "Çalışmayan Kanalları Gizle",
                            subtitle = "Sağlık taramasında açılmayan yayınları listeden gizler",
                            icon = Icons.Default.VisibilityOff,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = hideDead,
                                    onCheckedChange = { viewModel.setHideDeadFeeds(it) },
                                    focusable = false
                                )
                            },
                            onClick = { viewModel.setHideDeadFeeds(!hideDead) }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Otomatik Sağlık Kontrolü",
                            subtitle = "Arka planda yayınları test edip en hızlı çalışan kaynağı öne alır",
                            icon = Icons.Default.Sync,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = autoSyncEnabled,
                                    onCheckedChange = { viewModel.setAutoSyncEnabled(it) },
                                    focusable = false
                                )
                            },
                            onClick = { viewModel.setAutoSyncEnabled(!autoSyncEnabled) }
                        )
                    }

                    item {
                        val options = listOf(6, 12, 24)
                        val nextInterval = options[(options.indexOf(syncIntervalHours).let { if (it < 0) 1 else it } + 1) % options.size]
                        SettingsRow(
                            title = "Senkronizasyon Sıklığı: $syncIntervalHours Saat",
                            subtitle = "IPTV Nexus ve kanal listeleri için yenileme aralığı",
                            icon = Icons.Default.Schedule,
                            actionContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    options.forEach { hrs ->
                                        SettingsOptionChip(
                                            label = "${hrs}sa",
                                            selected = syncIntervalHours == hrs,
                                            accent = palette.accentPrimary,
                                            testTag = "sync_interval_$hrs",
                                            onClick = {
                                                viewModel.setSyncIntervalHours(hrs)
                                                actionFeedback = "Senkronizasyon sıklığı: $hrs saat"
                                            }
                                        )
                                    }
                                }
                            },
                            onClick = {
                                viewModel.setSyncIntervalHours(nextInterval)
                                actionFeedback = "Senkronizasyon sıklığı: $nextInterval saat"
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Aktif Grubu Şimdi Tara ve Hızlandır",
                            subtitle = "Bulunduğunuz kategorideki kanalları hemen test edip en iyi bağlantıları hazırlar",
                            icon = Icons.Default.NetworkCheck,
                            actionContent = {
                                TactileActionPill(
                                    text = "Tara",
                                    accentColor = palette.accentPrimary
                                )
                            },
                            onClick = {
                                viewModel.triggerChannelHealthRefresh()
                                actionFeedback = "Aktif kategori bağlantıları taranıyor"
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Listeleri ve EPG Rehberini Güncelle",
                            subtitle = "Tüm M3U/JSON kaynaklarını ve yayın rehberini yenile",
                            icon = Icons.Default.Refresh,
                            actionContent = {
                                TactileActionPill(
                                    text = if (isSyncing) "Aktif" else "Yenile",
                                    accentColor = palette.accentSecondary
                                )
                            },
                            onClick = {
                                viewModel.loadPlaylist(force = true)
                                actionFeedback = "Kaynak senkronizasyonu başlatıldı"
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Yayın Kalite ve Kaynak Tanılama",
                            subtitle = "0–100 skorları, çözünürlük, codec ve kaynak hızlarını incele",
                            icon = Icons.Default.Analytics,
                            actionContent = {
                                TactileActionPill(
                                    text = "Aç",
                                    accentColor = palette.accentSuccess
                                )
                            },
                            onClick = onOpenDiagnostics
                        )
                    }

                    item {
                        SettingsSectionHeader("KATALOG VE ARAYÜZ")
                    }

                    item {
                        SettingsPanelCard(
                            title = "Varsayılan Kanal Görünümü: ${channelBrowseMode.label}",
                            subtitle = "Klasik Uydu, Kompakt Kartlar veya Satır düzenini doğrudan seçin",
                            icon = Icons.AutoMirrored.Filled.ViewQuilt
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ChannelBrowseMode.entries.forEach { mode ->
                                    SettingsOptionChip(
                                        label = mode.label,
                                        selected = channelBrowseMode == mode,
                                        accent = if (mode == ChannelBrowseMode.UYDU) SignalGold else palette.accentPrimary,
                                        testTag = "settings_browse_mode_${mode.name.lowercase()}",
                                        onClick = {
                                            viewModel.setChannelBrowseMode(mode)
                                            actionFeedback = "Görünüm: ${mode.label}"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        SettingsRow(
                            title = "Uluslararası Dünya Kanalları",
                            subtitle = "Global yasal IPTV kanallarını tüm alt kategorileriyle etkinleştirir",
                            icon = Icons.Default.Public,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = internationalEnabled,
                                    onCheckedChange = { viewModel.setInternationalEnabled(it) },
                                    focusable = false
                                )
                            },
                            onClick = { viewModel.setInternationalEnabled(!internationalEnabled) }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "VOD Film & Dizi Sekmesi",
                            subtitle = "İsteğe bağlı film/dizi içeriklerini canlı kanallardan ayrı gösterir",
                            icon = Icons.Default.Movie,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = vodEnabled,
                                    onCheckedChange = { viewModel.setVodEnabled(it) },
                                    focusable = false
                                )
                            },
                            onClick = { viewModel.setVodEnabled(!vodEnabled) }
                        )
                    }

                    item {
                        SettingsRow(
                            title = if (darkMode) "Tema: Karanlık Sinema Modu" else "Tema: Açık Gündüz Modu",
                            subtitle = "Yüksek kontrastlı gece/gündüz paleti arasında geçiş yapın",
                            icon = if (darkMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                            actionContent = {
                                SkeuomorphicTactileSwitch(
                                    checked = darkMode,
                                    onCheckedChange = { viewModel.toggleDarkMode(it) },
                                    activeLedColor = palette.accentSecondary,
                                    focusable = false
                                )
                            },
                            onClick = { viewModel.toggleDarkMode(!darkMode) }
                        )
                    }

                    item {
                        SettingsSectionHeader("UYKU ZAMANLAYICISI VE GÜVENLİK")
                    }

                    item {
                        val timerOptions = listOf(0 to "Kapalı", 15 to "15 dk", 30 to "30 dk", 60 to "60 dk", 90 to "90 dk")
                        val remainingLabel = sleepRemainingSecs?.let { secs ->
                            String.format(" • Kalan %02d:%02d", secs / 60, secs % 60)
                        } ?: ""
                        SettingsPanelCard(
                            title = "Uyku Zamanlayıcısı${remainingLabel}",
                            subtitle = "Süre dolduğunda aktif yayını otomatik duraklatır",
                            icon = Icons.Rounded.Bedtime
                        ) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(timerOptions) { (mins, label) ->
                                    SettingsOptionChip(
                                        label = label,
                                        selected = sleepTimerMinutes == mins,
                                        accent = SignalGold,
                                        testTag = "sleep_timer_$mins",
                                        onClick = {
                                            viewModel.setSleepTimer(mins)
                                            actionFeedback = if (mins == 0) "Uyku zamanlayıcısı kapatıldı" else "Uyku zamanlayıcısı: $mins dk"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        val message = if (hasPin != null) "PIN koruması aktif (Kaldırmak için tıklayın)" else "4 haneli Ebeveyn PIN kodu belirle"
                        SettingsRow(
                            title = "Ebeveyn Kilidi",
                            subtitle = message,
                            icon = Icons.Default.Lock,
                            actionContent = {
                                TactileActionPill(
                                    text = if (hasPin != null) "Kaldır" else "PIN Kur",
                                    accentColor = if (hasPin != null) palette.accentDanger else palette.accentPrimary
                                )
                            },
                            onClick = {
                                if (hasPin != null) {
                                    viewModel.removeParentalPin()
                                    actionFeedback = "Ebeveyn kilidi kaldırıldı"
                                } else {
                                    showPinSetupDialog = true
                                }
                            }
                        )
                    }

                    item {
                        SettingsSectionHeader("ÖZEL M3U, AĞ VE VERİ YÖNETİMİ")
                    }

                    item {
                        SettingsRow(
                            title = "Ağ ve Katalog: $networkTypeLabel • ${allChannels.size} Kanal",
                            subtitle = liveSourcesStatus
                                ?: if (isNetworkOnline) "Bağlantı aktif • canlı yayın ve yedek kaynaklar hazır"
                                else "Çevrimdışı mod • önbellekteki kanallar kullanılıyor",
                            icon = if (isNetworkOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            modifier = Modifier.testTag("settings_network_status_row"),
                            actionContent = {
                                TactileActionPill(
                                    text = if (isSyncing) "Taranıyor" else "Senkronize Et",
                                    accentColor = if (isNetworkOnline) palette.accentSuccess else palette.accentDanger
                                )
                            },
                            onClick = {
                                viewModel.syncLiveSourcesInBackground()
                                actionFeedback = if (isNetworkOnline) {
                                    "Kaynak senkronizasyonu başlatıldı"
                                } else {
                                    "Çevrimdışı • önbellek korunuyor"
                                }
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Özel M3U / M3U8 Kaynağı",
                            subtitle = if (customM3uUrl.isNotBlank()) {
                                "Aktif: $customM3uUrl"
                            } else {
                                "Kendi yasal HTTPS M3U veya M3U8 listenizi ekleyin"
                            },
                            icon = Icons.Rounded.Link,
                            modifier = Modifier.testTag("settings_custom_m3u_row"),
                            actionContent = {
                                TactileActionPill(
                                    text = if (customM3uUrl.isNotBlank()) "Düzenle" else "Ekle",
                                    accentColor = palette.accentPrimary
                                )
                            },
                            onClick = {
                                customM3uInput = customM3uUrl
                                customM3uError = null
                                showCustomM3uDialog = true
                            }
                        )
                    }

                    item {
                        val totalSources = viewModel.availableBuiltInSources.size
                        val enabledCount = (totalSources - disabledSourceIds.size).coerceAtLeast(0)
                        SettingsRow(
                            title = "Kaynak Yönetimi ve Çoklu M3U",
                            subtitle = "$enabledCount/$totalSources yerleşik kaynak aktif • ${customM3uSources.size} özel liste • ${programReminders.size} hatırlatıcı",
                            icon = Icons.Rounded.Tune,
                            modifier = Modifier.testTag("settings_sources_manager_row"),
                            actionContent = {
                                TactileActionPill(
                                    text = "Yönet",
                                    accentColor = palette.accentSecondary
                                )
                            },
                            onClick = {
                                newSourceError = null
                                showSourcesManagerDialog = true
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Yerel M3U Dosyasından İçe Aktar",
                            subtitle = "Cihazınızdaki .m3u / .m3u8 çalma listesini izin istemeden seçin",
                            icon = Icons.Rounded.FolderOpen,
                            modifier = Modifier.testTag("settings_import_local_m3u_row"),
                            actionContent = {
                                TactileActionPill(
                                    text = "Dosya Seç",
                                    accentColor = palette.accentPrimary
                                )
                            },
                            onClick = {
                                localM3uLauncher.launch(arrayOf("*/*"))
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Favori ve Ayarları Yedekle / Geri Yükle",
                            subtitle = "Kanal sıralaması, favoriler, kaynak tercihleri ve özel listeler (JSON)",
                            icon = Icons.Rounded.CloudDone,
                            modifier = Modifier.testTag("settings_backup_row"),
                            actionContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SettingsOptionChip(
                                        label = "Dışa Aktar",
                                        selected = true,
                                        accent = palette.accentSuccess,
                                        testTag = "settings_export_backup_button",
                                        onClick = {
                                            exportBackupLauncher.launch("nisantv_yedek.json")
                                        }
                                    )
                                    SettingsOptionChip(
                                        label = "İçe Aktar",
                                        selected = false,
                                        accent = palette.accentPrimary,
                                        testTag = "settings_import_backup_button",
                                        onClick = {
                                            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                                        }
                                    )
                                }
                            },
                            onClick = {
                                exportBackupLauncher.launch("nisantv_yedek.json")
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "İzleme Geçmişini Temizle",
                            subtitle = "Son izlenenler sekmesini ve yerel izleme geçmişi kayıtlarını temizler",
                            icon = Icons.Rounded.History,
                            modifier = Modifier.testTag("settings_clear_history_row"),
                            actionContent = {
                                TactileActionPill(
                                    text = "Temizle",
                                    accentColor = SignalGold
                                )
                            },
                            onClick = {
                                viewModel.clearWatchHistory()
                                actionFeedback = "İzleme geçmişi temizlendi"
                            }
                        )
                    }

                    item {
                        SettingsRow(
                            title = "Tüm Ayarları Varsayılana Sıfırla",
                            subtitle = "Tasarım, ses, parlaklık, tampon ve kanal sıralama tercihlerini sıfırlar",
                            icon = Icons.Rounded.SettingsBackupRestore,
                            modifier = Modifier.testTag("settings_reset_defaults_row"),
                            actionContent = {
                                TactileActionPill(
                                    text = "Sıfırla",
                                    accentColor = palette.accentDanger
                                )
                            },
                            onClick = {
                                showResetConfirmDialog = true
                            }
                        )
                    }
                }
            }

            if (isWideLayout && selectedChannel != null && playerController != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingsLivePreviewPane(
                        channel = selectedChannel!!,
                        viewModel = viewModel,
                        playerController = playerController,
                        aspectRatioMode = aspectRatioMode,
                        borderCol = borderCol,
                        onOpenPlayer = onOpenPlayer,
                        modifier = Modifier
                            .weight(0.37f)
                            .fillMaxHeight()
                    )
                    settingsListContent(
                        Modifier
                            .weight(0.63f)
                            .fillMaxHeight()
                    )
                }
            } else {
                if (selectedChannel != null && playerController != null) {
                    SettingsLivePreviewStrip(
                        channel = selectedChannel!!,
                        viewModel = viewModel,
                        playerController = playerController,
                        aspectRatioMode = aspectRatioMode,
                        borderCol = borderCol,
                        onOpenPlayer = onOpenPlayer
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                settingsListContent(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }

        if (showPinSetupDialog) {
            Dialog(onDismissRequest = { showPinSetupDialog = false; setupPinText = "" }) {
                Box(
                    modifier = Modifier
                        .width(340.dp)
                        .liquidGlassSurface(
                            cornerRadius = 18.dp,
                            elevation = 10.dp,
                            surfaceColor = palette.surface,
                            accentTint = palette.accentPrimary.copy(alpha = 0.25f)
                        )
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Ebeveyn PIN Oluştur",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Kilitli kategoriler için 4 haneli PIN kodu giriniz.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .neumorphicInset(cornerRadius = 12.dp, depth = 2.dp)
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (i in 0 until 4) {
                                SkeuomorphicLedDot(
                                    color = palette.accentPrimary,
                                    isActive = i < setupPinText.length,
                                    size = 12.dp
                                )
                            }
                        }

                        if (setupPinError != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = setupPinError ?: "",
                                color = palette.accentDanger,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        val buttons = listOf(
                            listOf("1", "2", "3"),
                            listOf("4", "5", "6"),
                            listOf("7", "8", "9"),
                            listOf("Sil", "0", "Kaydet")
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            buttons.forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { char ->
                                        PinButton(
                                            char = char,
                                            onClick = {
                                                when (char) {
                                                    "Sil" -> {
                                                        if (setupPinText.isNotEmpty()) {
                                                            setupPinText = setupPinText.dropLast(1)
                                                            setupPinError = null
                                                        }
                                                    }
                                                    "Kaydet" -> {
                                                        if (setupPinText.length == 4) {
                                                            viewModel.setParentalPin(setupPinText)
                                                            showPinSetupDialog = false
                                                            setupPinText = ""
                                                            actionFeedback = "Ebeveyn PIN kaydedildi"
                                                        } else {
                                                            setupPinError = "PIN kodu 4 haneli olmalıdır."
                                                        }
                                                    }
                                                    else -> {
                                                        if (setupPinText.length < 4) {
                                                            setupPinText += char
                                                            setupPinError = null
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        TextButton(
                            onClick = {
                                showPinSetupDialog = false
                                setupPinText = ""
                                setupPinError = null
                            }
                        ) {
                            Text("İptal", color = palette.accentPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (showCustomM3uDialog) {
            Dialog(onDismissRequest = { showCustomM3uDialog = false; customM3uError = null }) {
                Box(
                    modifier = Modifier
                        .testTag("custom_m3u_dialog")
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            cornerRadius = 18.dp,
                            elevation = 10.dp,
                            surfaceColor = palette.surface,
                            accentTint = palette.accentPrimary.copy(alpha = 0.25f)
                        )
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Özel M3U Kaynağı Ekle",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Güvenli HTTPS M3U / M3U8 adresini girin. Eklenen liste senkronizasyonda en yüksek öncelikle taranır.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = customM3uInput,
                            onValueChange = {
                                customM3uInput = it
                                customM3uError = null
                            },
                            singleLine = true,
                            placeholder = { Text("https://ornek.com/liste.m3u8") },
                            isError = customM3uError != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_m3u_input")
                        )
                        if (customM3uError != null) {
                            Text(
                                text = customM3uError ?: "",
                                color = palette.accentDanger,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("custom_m3u_error")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (customM3uUrl.isNotBlank() || customM3uInput.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        viewModel.setCustomM3uUrl("")
                                        customM3uInput = ""
                                        customM3uError = null
                                        showCustomM3uDialog = false
                                        actionFeedback = "Özel M3U kaynağı kaldırıldı"
                                    },
                                    modifier = Modifier.testTag("custom_m3u_clear_button")
                                ) {
                                    Text("Temizle", color = palette.accentDanger, fontWeight = FontWeight.Bold)
                                }
                            }
                            TextButton(
                                onClick = {
                                    showCustomM3uDialog = false
                                    customM3uError = null
                                },
                                modifier = Modifier.testTag("custom_m3u_cancel_button")
                            ) {
                                Text("İptal", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Button(
                                onClick = {
                                    val trimmed = customM3uInput.trim()
                                    if (trimmed.isEmpty()) {
                                        viewModel.setCustomM3uUrl("")
                                        showCustomM3uDialog = false
                                        actionFeedback = "Özel M3U kaynağı kaldırıldı"
                                    } else if (viewModel.setCustomM3uUrl(trimmed)) {
                                        customM3uError = null
                                        showCustomM3uDialog = false
                                        actionFeedback = "Özel M3U kaynağı kaydedildi ve taranıyor"
                                    } else {
                                        customM3uError = "Geçerli bir HTTPS M3U/M3U8 bağlantısı girin."
                                    }
                                },
                                modifier = Modifier.testTag("custom_m3u_save_button")
                            ) {
                                Text("Kaydet", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }
        }

        if (showResetConfirmDialog) {
            Dialog(onDismissRequest = { showResetConfirmDialog = false }) {
                Box(
                    modifier = Modifier
                        .testTag("reset_defaults_confirm_dialog")
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            cornerRadius = 18.dp,
                            elevation = 10.dp,
                            surfaceColor = palette.surface,
                            accentTint = palette.accentDanger.copy(alpha = 0.25f)
                        )
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Varsayılan Ayarlara Dön",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Tasarım stili, tema, ses kazancı, parlaklık, tampon profili ve özel kanal sıralamanız varsayılan değerlere dönecektir. Ebeveyn PIN ve özel M3U korunur.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { showResetConfirmDialog = false },
                                modifier = Modifier.testTag("reset_defaults_cancel_button")
                            ) {
                                Text("Vazgeç", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    viewModel.resetPreferencesToDefaults()
                                    showResetConfirmDialog = false
                                    actionFeedback = "Ayarlar varsayılana sıfırlandı"
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accentDanger),
                                modifier = Modifier.testTag("reset_defaults_confirm_button")
                            ) {
                                Text("Sıfırla", color = Color.White, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }
        }

        if (showSourcesManagerDialog) {
            Dialog(onDismissRequest = { showSourcesManagerDialog = false }) {
                Box(
                    modifier = Modifier
                        .testTag("sources_manager_dialog")
                        .widthIn(min = 320.dp, max = 520.dp)
                        .fillMaxWidth()
                        .height(500.dp)
                        .liquidGlassSurface(
                            cornerRadius = 18.dp,
                            elevation = 10.dp,
                            surfaceColor = palette.surface,
                            accentTint = palette.accentSecondary.copy(alpha = 0.25f)
                        )
                        .padding(16.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Yayın Kaynakları ve Çoklu M3U",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Kaynakları tek tek açıp kapatabilir veya yeni liste ekleyebilirsiniz",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { showSourcesManagerDialog = false },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = MaterialTheme.colorScheme.onSurface)
                            }
                        }

                        // Add new custom M3U source inline
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicInset(cornerRadius = 12.dp, depth = 1.5.dp)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = newSourceName,
                                onValueChange = { newSourceName = it },
                                label = { Text("Liste Adı (opsiyonel)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("multi_m3u_name_input")
                            )
                            OutlinedTextField(
                                value = newSourceUrl,
                                onValueChange = {
                                    newSourceUrl = it
                                    newSourceError = null
                                },
                                label = { Text("HTTPS M3U / M3U8 Bağlantısı", fontSize = 11.sp) },
                                singleLine = true,
                                isError = newSourceError != null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("multi_m3u_url_input")
                            )
                            newSourceError?.let { err ->
                                Text(err, fontSize = 10.sp, color = palette.accentDanger)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { localM3uLauncher.launch(arrayOf("*/*")) }) {
                                    Text("Dosyadan Al", color = palette.accentSecondary, fontSize = 11.sp)
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Button(
                                    onClick = {
                                        if (viewModel.addCustomM3uSource(newSourceName, newSourceUrl)) {
                                            newSourceName = ""
                                            newSourceUrl = ""
                                            newSourceError = null
                                            actionFeedback = "Özel M3U listesi eklendi"
                                        } else {
                                            newSourceError = "Geçerli bir HTTPS M3U adresi girin."
                                        }
                                    },
                                    modifier = Modifier.testTag("multi_m3u_add_button")
                                ) {
                                    Text("Ekle", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (customM3uSources.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "ÖZEL LİSTELERİM (${customM3uSources.size})",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = palette.accentPrimary
                                    )
                                }
                                items(customM3uSources, key = { "custom_${it.id}" }) { src ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .neumorphicInset(cornerRadius = 10.dp, depth = 1.dp)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(src.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(src.url, fontSize = 9.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(
                                            onClick = { viewModel.removeCustomM3uSource(src.id) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Sil", tint = palette.accentDanger, modifier = Modifier.size(18.dp))
                                        }
                                        SkeuomorphicTactileSwitch(
                                            checked = src.isEnabled,
                                            onCheckedChange = { viewModel.toggleCustomM3uSource(src.id, it) },
                                            focusable = false
                                        )
                                    }
                                }
                            }

                            item {
                                Text(
                                    text = "YERLEŞİK KAYNAKLAR (${viewModel.availableBuiltInSources.size})",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = SignalGold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            items(viewModel.availableBuiltInSources, key = { "builtin_${it.sourceId}" }) { spec ->
                                val isEnabled = !disabledSourceIds.contains(spec.sourceId)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("source_toggle_row_${spec.sourceId}")
                                        .neumorphicInset(cornerRadius = 10.dp, depth = 1.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            viewModel.toggleBuiltInSourceEnabled(spec.sourceId, !isEnabled)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = spec.name,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = if (isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "Öncelik P${spec.priority} • Güven %${(spec.reliability * 100).toInt()}" +
                                                if (spec.isGlobalPool) " • Global" else " • TR",
                                            fontSize = 9.5.sp,
                                            color = if (spec.priority <= 2) palette.accentSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    SkeuomorphicTactileSwitch(
                                        checked = isEnabled,
                                        onCheckedChange = { enabled ->
                                            viewModel.toggleBuiltInSourceEnabled(spec.sourceId, enabled)
                                        },
                                        focusable = false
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

@OptIn(UnstableApi::class)
@Composable
private fun SettingsLivePreviewPane(
    channel: Channel,
    viewModel: MainViewModel,
    playerController: SharedPlayerController,
    aspectRatioMode: Int,
    borderCol: Color,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val isPlaying = viewModel.isPlayerPlaying
    val isMuted = playerController.isMuted
    val streamUrls = playerController.streamUrls
    val currentSourceIndex = playerController.currentSourceIndex
    val realResolution = playerController.realResolutionLabel
    val curProg = viewModel.currentPrograms[channel.id]

    Column(
        modifier = modifier
            .claymorphicCard(cornerRadius = 16.dp, elevation = 5.dp, surfaceColor = palette.surface)
            .clip(RoundedCornerShape(16.dp))
            .border(0.8.dp, borderCol, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CompactPlayerView(
            channel = channel,
            viewModel = viewModel,
            playerController = playerController,
            onExpandFullscreen = onOpenPlayer,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChannelLogoBadge(
                channel = channel,
                cornerRadius = 8.dp,
                modifier = Modifier
                    .width(42.dp)
                    .height(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = curProg?.title ?: "${channel.groupName} • ${viewModel.aspectRatioModeLabel(aspectRatioMode)}",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (realResolution.isNotBlank()) {
                Text(
                    text = realResolution,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = NeonCyan
                )
            }
        }

        // Centered transport + Mute + Source controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .neumorphicInset(cornerRadius = 14.dp, depth = 2.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SettingsMiniActionButton(
                icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (isMuted) "Sesi Aç" else "Sessize Al",
                tint = if (isMuted) RoseLive else NeonCyan,
                onClick = { playerController.setMuted(!isMuted) }
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsMiniActionButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Önceki Kanal",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = { viewModel.selectPreviousChannel() }
                )
                SettingsMiniActionButton(
                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                    tint = Color(0xFF040810),
                    fill = palette.accentPrimary,
                    onClick = { viewModel.togglePlayPause() }
                )
                SettingsMiniActionButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Sonraki Kanal",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = { viewModel.selectNextChannel() }
                )
            }

            if (streamUrls.size > 1) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surface)
                        .border(0.7.dp, SignalGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .clickable { playerController.switchToNextSource() }
                        .padding(horizontal = 7.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "${currentSourceIndex + 1}/${streamUrls.size}",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SignalGold
                    )
                }
            } else {
                SettingsMiniActionButton(
                    icon = Icons.Rounded.Fullscreen,
                    contentDescription = "Tam Ekran",
                    tint = NeonCyan,
                    onClick = onOpenPlayer
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun SettingsLivePreviewStrip(
    channel: Channel,
    viewModel: MainViewModel,
    playerController: SharedPlayerController,
    aspectRatioMode: Int,
    borderCol: Color,
    onOpenPlayer: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val isPlaying = viewModel.isPlayerPlaying
    val isMuted = playerController.isMuted
    val dataSaver by viewModel.isDataSaverEnabled.collectAsState()

    LaunchedEffect(channel.id, channel.url, channel.backupUrls, dataSaver) {
        playerController.bindChannel(channel, viewModel.isPlayerPlaying, dataSaverEnabled = dataSaver)
    }

    LaunchedEffect(isPlaying) {
        playerController.setPlaying(isPlaying)
    }

    Row(
        modifier = Modifier
            .testTag("settings_live_preview_strip")
            .fillMaxWidth()
            .height(94.dp)
            .claymorphicCard(cornerRadius = 14.dp, elevation = 4.dp, surfaceColor = palette.surface)
            .clip(RoundedCornerShape(14.dp))
            .border(0.8.dp, borderCol, RoundedCornerShape(14.dp))
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .width(136.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .clickable(onClick = onOpenPlayer)
        ) {
            val dynamicResize = computeProportionalResizeMode(
                aspectMode = aspectRatioMode,
                containerWidth = constraints.maxWidth.toFloat(),
                containerHeight = constraints.maxHeight.toFloat(),
                videoWidth = playerController.videoWidth,
                videoHeight = playerController.videoHeight
            )
            var stripPlayerView by remember { mutableStateOf<PlayerView?>(null) }
            DisposableEffect(playerController) {
                onDispose { stripPlayerView?.let { playerController.detachPlayerView(it) } }
            }
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.player_texture_view, null, false) as PlayerView).apply {
                        useController = false
                        resizeMode = dynamicResize
                        setBackgroundColor(android.graphics.Color.BLACK)
                        stripPlayerView = this
                        playerController.attachPlayerView(this)
                    }
                },
                update = { view ->
                    if (stripPlayerView !== view || view.player !== playerController.exoPlayer) {
                        stripPlayerView = view
                        playerController.attachPlayerView(view)
                    }
                    if (view.resizeMode != dynamicResize) {
                        view.resizeMode = dynamicResize
                    }
                },
                onRelease = { view -> playerController.detachPlayerView(view) },
                modifier = Modifier.fillMaxSize()
            )
            if (!playerController.hasRenderedCurrentChannelFrame &&
                playerController.isBuffering &&
                channel.contentType != "RADIO" &&
                playerController.playbackError == null
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF060B14)))
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = channel.name,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${channel.groupName} • ${viewModel.aspectRatioModeLabel(aspectRatioMode)}",
                fontSize = 10.sp,
                color = palette.accentPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SettingsMiniActionButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Önceki",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = { viewModel.selectPreviousChannel() }
                )
                SettingsMiniActionButton(
                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                    tint = Color(0xFF040810),
                    fill = palette.accentPrimary,
                    onClick = { viewModel.togglePlayPause() }
                )
                SettingsMiniActionButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Sonraki",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = { viewModel.selectNextChannel() }
                )
                SettingsMiniActionButton(
                    icon = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Ses",
                    tint = if (isMuted) RoseLive else NeonCyan,
                    onClick = { playerController.setMuted(!isMuted) }
                )
            }
        }
    }
}

@Composable
private fun SettingsMiniActionButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    fill: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(29.dp)
            .tvFocusGlow(isFocused = focused, cornerRadius = 15.dp, focusedScale = 1.08f, borderWidth = 1.5.dp)
            .liquidGlassSurface(
                cornerRadius = 15.dp,
                elevation = if (fill != null || focused) 4.dp else 2.dp,
                surfaceColor = fill ?: palette.surface,
                accentTint = fill ?: tint.copy(alpha = 0.4f),
                borderWidth = 0.85.dp
            )
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun SettingsPanelCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                cornerRadius = 14.dp,
                elevation = 3.dp,
                surfaceColor = palette.surface,
                accentTint = palette.accentPrimary.copy(alpha = 0.22f)
            )
            .clip(RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiquidGlassIconOrb(
                icon = icon,
                contentDescription = title,
                accentColor = palette.accentPrimary,
                isActive = true,
                orbSize = 27.dp,
                iconSize = 14.dp,
                cornerRadius = 8.5.dp
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        content()
    }
}

@Composable
private fun SettingsOptionChip(
    label: String,
    selected: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .testTag(testTag)
            .defaultMinSize(minHeight = 34.dp)
            .tvFocusGlow(isFocused = focused, cornerRadius = 9.dp, focusedScale = 1.05f, borderWidth = 1.8.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else palette.pressed)
            .border(
                width = if (selected) 1.dp else 0.6.dp,
                color = if (selected) accent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(9.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (focused) palette.focusRingPrimary else if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    val palette = LocalNeumorphicPalette.current
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        color = palette.accentSecondary,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
    )
}

@Composable
private fun TactileActionPill(
    text: String,
    accentColor: Color
) {
    val palette = LocalNeumorphicPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.pressed)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = accentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
fun SettingsRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    actionContent: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInteraction by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isFocused = isFocusedByInteraction || hasFocus

    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusGlow(
                isFocused = isFocused,
                cornerRadius = 14.dp,
                focusedScale = 1.015f,
                borderWidth = 2.dp
            )
            .liquidGlassSurface(
                cornerRadius = 14.dp,
                elevation = if (isFocused) 5.dp else 2.5.dp,
                surfaceColor = if (isFocused) palette.raised else palette.surface,
                accentTint = if (isFocused) palette.focusRingPrimary else null
            )
            .clip(RoundedCornerShape(14.dp))
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiquidGlassIconOrb(
            icon = icon,
            contentDescription = title,
            accentColor = if (isFocused) palette.focusRingPrimary else palette.accentPrimary,
            isActive = isFocused,
            isFocused = isFocused,
            orbSize = 27.dp,
            iconSize = 14.dp,
            cornerRadius = 8.5.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (isFocused) palette.focusRingPrimary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        actionContent()
    }
}

@Composable
private fun DesignStyleOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalNeumorphicPalette.current
    var focused by remember { mutableStateOf(false) }
    val corner = if (palette.isIndustrial) 8.dp else 13.dp

    Column(
        modifier = modifier
            .testTag(testTag)
            .defaultMinSize(minHeight = 68.dp)
            .tvFocusGlow(isFocused = focused, cornerRadius = corner, focusedScale = 1.03f, borderWidth = 2.dp)
            .liquidGlassSurface(
                cornerRadius = corner,
                elevation = if (selected || focused) 5.dp else 2.dp,
                surfaceColor = if (selected) accent.copy(alpha = 0.16f) else palette.pressed,
                isPressed = selected && !focused,
                accentTint = if (selected || focused) accent else null,
                borderWidth = if (selected) 1.2.dp else 0.75.dp
            )
            .clip(RoundedCornerShape(corner))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LiquidGlassIconOrb(
                icon = icon,
                contentDescription = title,
                accentColor = accent,
                isActive = selected,
                isFocused = focused,
                orbSize = 22.dp,
                iconSize = 12.dp,
                cornerRadius = if (palette.isIndustrial) 5.5.dp else 7.5.dp
            )
            SkeuomorphicLedDot(
                color = accent,
                isActive = selected,
                size = 8.dp
            )
        }
        Text(
            text = title,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
