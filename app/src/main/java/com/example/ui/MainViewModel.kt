package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.*
import com.example.utils.PinHasher
import com.example.utils.PlaybackTelemetryEvent
import com.example.utils.ProgramReminderWorker
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.CollationKey
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object ChannelSmartSorter {
    private val turkishCollator: Collator = Collator.getInstance(Locale("tr", "TR")).apply {
        strength = Collator.PRIMARY
    }

    private data class PrecomputedMeta(
        val isTr: Int,
        val popularityRank: Int,
        val nominalRes: Int,
        val collationKey: CollationKey
    )

    private val metaCache = ConcurrentHashMap<String, PrecomputedMeta>(256)

    private fun parseNominalResolution(quality: String): Int {
        val q = quality.lowercase(Locale.ROOT)
        return when {
            q.contains("4k") || q.contains("2160") || q.contains("uhd") -> 2160
            q.contains("1080") || q.contains("fhd") -> 1080
            q.contains("720") -> 720
            q.contains("576") -> 576
            q.contains("480") -> 480
            q.contains("hd") -> 720
            else -> 480
        }
    }

    private fun effectiveHealthTier(
        ch: Channel,
        healthMap: Map<String, StreamHealthEntity>,
        nowMs: Long
    ): Int {
        val urls = ch.getAllStreamUrls()
        if (urls.isEmpty()) {
            return if (ch.officialWebUrl.isNotBlank()) 2 else 3
        }
        val urlHealths = urls.mapNotNull { healthMap[it] }
        val anyLiveHealthy = urlHealths.any {
            it.successCount > 0 && !StreamQualityScorer.isKnownInactive(it, nowMs)
        }
        if (anyLiveHealthy) return 0

        val anyCandidatePlayable = urls.any { url ->
            val h = healthMap[url]
            h == null || !StreamQualityScorer.isKnownInactive(h, nowMs)
        }
        if (ch.streamStatus == ChannelStreamStatus.WORKING && anyCandidatePlayable) return 0
        if (anyCandidatePlayable &&
            ch.streamStatus != ChannelStreamStatus.REGIONAL_RESTRICTION &&
            ch.streamStatus != ChannelStreamStatus.TEMPORARILY_UNREACHABLE
        ) {
            return 1
        }
        return 2
    }

    private fun isTurkishOrigin(ch: Channel): Boolean {
        if (ch.country.equals("TR", ignoreCase = true)) return true
        if (ch.language.equals("TR", ignoreCase = true)) return true
        if (ch.id.endsWith(".tr", ignoreCase = true)) return true
        if (ch.id.endsWith(".radio", ignoreCase = true) && ch.language.equals("TR", ignoreCase = true)) return true
        return false
    }

    private fun turkishPopularityRank(ch: Channel): Int {
        val rawId = M3uParser.foldTurkishChars(ch.id.lowercase(Locale.ROOT))
        val rawName = M3uParser.foldTurkishChars(ch.name.lowercase(Locale("tr", "TR")))
            .replace(" hd", "")
            .replace(" fhd", "")
            .replace(" 4k", "")
            .replace(" uhd", "")
            .replace(" canli", "")
            .replace(" turkiye", "")
            .replace(" tv", "tv")
            .trim()
        val combined = "$rawId $rawName"

        return when {
            // 1. Türkiye En Çok İzlenen Ulusal Kanallar
            rawId.startsWith("trt1") || combined.contains("trt 1") || rawName == "trt1" -> 1
            rawId.startsWith("kanald") || combined.contains("kanal d") -> 2
            rawId.startsWith("atv") || rawName == "atv" -> 3
            rawId.startsWith("showtv") || combined.contains("show tv") || rawName == "showtv" -> 4
            rawId.startsWith("startv") || combined.contains("star tv") || rawName == "startv" -> 5
            rawId.startsWith("nowtv") || combined.contains("now tv") || combined.contains("nowtv") || combined.contains("fox tv") -> 6
            rawId == "tv8.tr" || rawName == "tv8" || rawName == "tv 8" -> 7
            rawId.startsWith("tv85") || combined.contains("tv8,5") || combined.contains("tv8.5") -> 8
            rawId.startsWith("kanal7") || combined.contains("kanal 7") -> 9
            rawId.startsWith("beyaztv") || combined.contains("beyaz tv") || rawName == "beyaztv" -> 10
            rawId.startsWith("teve2") || combined.contains("teve2") || combined.contains("teve 2") -> 11
            rawId.startsWith("360") || combined.contains("360 tv") || combined.contains("tv 360") -> 12
            rawId.startsWith("a2") || combined.contains("a2tv") || rawName == "a2" -> 13
            rawId.startsWith("dmax") || combined.contains("dmax") -> 14
            rawId.startsWith("tlc") || rawName == "tlc" -> 15
            rawId.startsWith("trt2") || combined.contains("trt 2") -> 16
            rawId.startsWith("trtturk") || combined.contains("trt turk") -> 17
            rawId.startsWith("trtavaz") || combined.contains("trt avaz") -> 18
            rawId.startsWith("trtkurdi") || combined.contains("trt kurdi") -> 19
            rawId.startsWith("tv4") || rawName == "tv4" -> 20
            rawId.startsWith("tvnet") || combined.contains("tvnet") -> 21

            // 2. Türkiye En Çok İzlenen Haber & Ekonomi Kanalları
            rawId.startsWith("trthaber") || combined.contains("trt haber") -> 30
            rawId.startsWith("ntv") || rawName == "ntv" -> 31
            rawId.startsWith("cnnturk") || combined.contains("cnn turk") -> 32
            rawId.startsWith("haberturk") || combined.contains("haberturk") -> 33
            rawId.startsWith("sozcutv") || combined.contains("sozcu") -> 34
            rawId.startsWith("halktv") || combined.contains("halk tv") || rawName == "halktv" -> 35
            rawId.startsWith("ahaber") || combined.contains("a haber") -> 36
            rawId.startsWith("haberglobal") || combined.contains("haber global") -> 37
            rawId.startsWith("bloomberght") || combined.contains("bloomberg ht") -> 38
            rawId.startsWith("tv24") || combined.contains("24 tv") || combined.contains("kanal 24") -> 39
            rawId.startsWith("tgrthaber") || combined.contains("tgrt haber") -> 40
            rawId.startsWith("tele1") || combined.contains("tele1") || combined.contains("tele 1") -> 41
            rawId.startsWith("ulketv") || combined.contains("ulke tv") || rawName == "ulketv" -> 42
            rawId.startsWith("apara") || combined.contains("a para") -> 43
            rawId.startsWith("ekoturk") || combined.contains("ekoturk") -> 44

            // 3. Türkiye En Çok İzlenen Spor Kanalları
            rawId == "trtspor.tr" || combined.contains("trt spor") && !combined.contains("yildiz") && !combined.contains("2") -> 60
            rawId.startsWith("aspor") || combined.contains("a spor") -> 61
            rawId.startsWith("trtspor2") || combined.contains("trt spor yildiz") || combined.contains("trt spor 2") -> 62
            rawId.startsWith("tv85") || combined.contains("tv8,5") || combined.contains("tv8.5") || combined.contains("tv 8.5") -> 63
            rawId.startsWith("htspor") || combined.contains("ht spor") -> 64
            rawId.startsWith("fbtv") || combined.contains("fenerbahce") || combined.contains("fb tv") -> 65
            combined.contains("ekol sport") -> 66
            combined.contains("bein sports haber") -> 67
            combined.contains("tivibu spor") -> 68
            rawId.startsWith("sportstv") || combined.contains("sports tv") -> 69
            combined.contains("galatasaray") || combined.contains("gs tv") -> 70
            rawId.startsWith("tjktv") || combined.contains("tjk tv") -> 71

            // 4. Türkiye En Çok İzlenen Tematik / Belgesel Kanalları
            rawId.startsWith("trtbelgesel") || combined.contains("trt belgesel") -> 80
            rawId.startsWith("yabantv") || combined.contains("yaban tv") || rawName == "yabantv" -> 81
            rawId.startsWith("ciftcitv") || combined.contains("ciftci tv") || rawName == "ciftcitv" -> 82
            rawId.startsWith("nasatv") || combined.contains("nasa tv") -> 85

            // 5. Türkiye En Çok İzlenen Müzik Kanalları
            rawId.startsWith("trtmuzik") || combined.contains("trt muzik") -> 100
            rawId.startsWith("kralpop") || combined.contains("kral pop") -> 101
            combined.contains("kral tv") -> 102
            rawId.startsWith("powerturk") || combined.contains("powerturk") -> 103
            rawId.startsWith("powertv") || combined.contains("power tv") || rawName == "powertv" -> 104
            rawId.startsWith("dreamturk") || combined.contains("dream turk") -> 105
            rawId.startsWith("number1") || combined.contains("number1") || combined.contains("number 1") -> 106

            // 6. Türkiye En Çok İzlenen Çocuk Kanalları
            rawId.startsWith("trtcocuk") || combined.contains("trt cocuk") -> 120
            rawId.startsWith("cartoonnetwork") || combined.contains("cartoon network") -> 121
            rawId.startsWith("minikacocuk") || combined.contains("minika cocuk") -> 122
            rawId.startsWith("minikago") || combined.contains("minika go") -> 123
            rawId.startsWith("trtdiyanetcocuk") || combined.contains("diyanet cocuk") -> 124

            // 7. Dizi & Sinema & Dünya TR
            rawId.startsWith("dizi_a2") -> 140
            rawId.startsWith("dizi_teve2") -> 141
            rawId.startsWith("sinema_aksiyon") -> 142
            rawId.startsWith("sinema_animasyon") -> 143
            rawId.startsWith("sinema_aile") -> 144
            rawId.startsWith("sinema_yesilcam") -> 145
            rawId.startsWith("euronews.tr") || combined.contains("euronews turk") -> 160
            rawId.startsWith("trtworld") || combined.contains("trt world") -> 161

            else -> 10_000
        }
    }

    private data class SortKey(
        val channel: Channel,
        val tier: Int,
        val isTr: Int,
        val popularityRank: Int,
        val bucketScore: Int,
        val maxRes: Int,
        val minLatency: Long,
        val urlCount: Int,
        val collationKey: CollationKey
    )

    private fun getOrComputeMeta(ch: Channel): PrecomputedMeta {
        val key = "${ch.id}|${ch.name}|${ch.quality}|${ch.country}|${ch.language}"
        metaCache[key]?.let { return it }
        val meta = PrecomputedMeta(
            isTr = if (isTurkishOrigin(ch)) 0 else 1,
            popularityRank = turkishPopularityRank(ch),
            nominalRes = parseNominalResolution(ch.quality),
            collationKey = turkishCollator.getCollationKey(ch.name)
        )
        if (metaCache.size > 4000) metaCache.clear()
        metaCache[key] = meta
        return meta
    }

    fun sort(
        channels: List<Channel>,
        healthMap: Map<String, StreamHealthEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Channel> {
        if (channels.size <= 1) return channels
        val hasHealth = healthMap.isNotEmpty()
        val keyed = channels.map { ch ->
            val meta = getOrComputeMeta(ch)
            val urls = ch.getAllStreamUrls()
            val healths = if (urls.isEmpty() || !hasHealth) emptyList() else urls.mapNotNull { healthMap[it] }
            val tier = when {
                urls.isEmpty() -> if (ch.officialWebUrl.isNotBlank()) 2 else 3
                healths.any { it.successCount > 0 && !StreamQualityScorer.isKnownInactive(it, nowMs) } -> 0
                else -> {
                    val anyPlayable = if (!hasHealth) {
                        true
                    } else {
                        urls.any { u ->
                            val h = healthMap[u]
                            h == null || !StreamQualityScorer.isKnownInactive(h, nowMs)
                        }
                    }
                    when {
                        ch.streamStatus == ChannelStreamStatus.WORKING && anyPlayable -> 0
                        anyPlayable &&
                            ch.streamStatus != ChannelStreamStatus.REGIONAL_RESTRICTION &&
                            ch.streamStatus != ChannelStreamStatus.TEMPORARILY_UNREACHABLE -> 1
                        else -> 2
                    }
                }
            }
            val score = (healths.maxOfOrNull { it.qualityScore } ?: ch.qualityScore).toInt()
            val maxRes = maxOf(healths.maxOfOrNull { it.height } ?: 0, meta.nominalRes)
            val minLatency = healths.filter { it.firstFrameTimeMs > 0L }.minOfOrNull { it.firstFrameTimeMs } ?: Long.MAX_VALUE
            SortKey(
                channel = ch,
                tier = tier,
                isTr = meta.isTr,
                popularityRank = meta.popularityRank,
                bucketScore = score / 5,
                maxRes = maxRes,
                minLatency = minLatency,
                urlCount = urls.size,
                collationKey = meta.collationKey
            )
        }
        return keyed.sortedWith { a, b ->
            if (a.tier != b.tier) return@sortedWith a.tier.compareTo(b.tier)
            if (a.isTr != b.isTr) return@sortedWith a.isTr.compareTo(b.isTr)
            if (a.popularityRank != b.popularityRank) return@sortedWith a.popularityRank.compareTo(b.popularityRank)
            if (a.bucketScore != b.bucketScore) return@sortedWith b.bucketScore.compareTo(a.bucketScore)
            if (a.maxRes != b.maxRes) return@sortedWith b.maxRes.compareTo(a.maxRes)
            if (a.minLatency != b.minLatency) return@sortedWith a.minLatency.compareTo(b.minLatency)
            if (a.urlCount != b.urlCount) return@sortedWith b.urlCount.compareTo(a.urlCount)
            val nameCmp = a.collationKey.compareTo(b.collationKey)
            if (nameCmp != 0) nameCmp else a.channel.channelNumber.compareTo(b.channel.channelNumber)
        }.map { it.channel }
    }
}

enum class SmartCategoryTab(val label: String) {
    ALL("Canlı"),
    FAVORITES("Favoriler"),
    RECENT("Son"),
    GENEL("Ulusal"),
    SPOR("Spor"),
    HABER("Haber"),
    SINEMA("Sinema"),
    DIZI("Dizi"),
    BELGESEL("Belgesel"),
    COCUK("Çocuk"),
    MUZIK("Müzik"),
    YEREL("Yerel"),
    DUNYA("Dünya"),
    RADYO("Radyo"),
    VOD("VOD"),
    EPG("Rehber")
}

enum class ChannelBrowseMode(val label: String) {
    UYDU("Uydu"),
    GRID("Kartlar"),
    ROW("Satır");

    companion object {
        fun fromStored(raw: String?): ChannelBrowseMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UYDU
    }
}

enum class ChannelMoveDirection {
    UP,
    DOWN,
    TOP,
    BOTTOM
}

data class TvChannelSections(
    val primaryLabel: String,
    val primaryChannels: List<Channel>,
    val generalLabel: String,
    val generalChannels: List<Channel>
) {
    val combined: List<Channel>
        get() = when {
            generalChannels.isEmpty() -> primaryChannels
            primaryChannels.isEmpty() -> generalChannels
            else -> primaryChannels + generalChannels
        }
}

sealed interface PlaylistUiState {
    object Idle : PlaylistUiState
    object Loading : PlaylistUiState
    object Success : PlaylistUiState
    data class Error(val message: String) : PlaylistUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val vmErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("MainViewModel", "Recovered coroutine error: ${throwable.message}", throwable)
    }
    private val syncMutex = Mutex()
    private val database = AppDatabase.getDatabase(application)
    private val settingsManager = SettingsManager(application)
    private val repository = ChannelRepository(
        context = application,
        channelDao = database.channelDao(),
        epgDao = database.epgDao(),
        streamHealthDao = database.streamHealthDao(),
        sourceCacheDao = database.sourceCacheDao(),
        v2CatalogDao = database.v2CatalogDao(),
        v2TelemetryDao = database.v2TelemetryDao(),
        logoRegistryDao = database.logoRegistryDao(),
        v3SyncDao = database.v3SyncDao()
    )

    // UI Configuration States
    val isDataSaverEnabled = settingsManager.isDataSaverEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, false
    )
    val isHideDeadFeedsEnabled = settingsManager.isHideDeadFeedsEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, false
    )
    val isDarkMode = settingsManager.isDarkMode.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val uiDesignStyle: StateFlow<UiDesignStyle> = settingsManager.uiDesignStyle.stateIn(
        viewModelScope, SharingStarted.Eagerly, UiDesignStyle.LIQUID_GLASS
    )
    val pinHash = settingsManager.pinHash.stateIn(
        viewModelScope, SharingStarted.Eagerly, null
    )
    val aspectRatio = settingsManager.aspectRatio.stateIn(
        viewModelScope, SharingStarted.Eagerly, 0
    )
    val sleepTimerMinutes = settingsManager.sleepTimer.stateIn(
        viewModelScope, SharingStarted.Eagerly, 0
    )
    val isInternationalEnabled = settingsManager.isInternationalEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, false
    )
    val isVodEnabled = settingsManager.isVodEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val preferredCountry = settingsManager.preferredCountry.stateIn(
        viewModelScope, SharingStarted.Eagerly, "ALL"
    )
    val preferredLanguage = settingsManager.preferredLanguage.stateIn(
        viewModelScope, SharingStarted.Eagerly, "ALL"
    )
    val isAutoSyncEnabled = settingsManager.isAutoSyncEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    private val _channelBrowseMode = MutableStateFlow(ChannelBrowseMode.UYDU)
    val channelBrowseMode: StateFlow<ChannelBrowseMode> = _channelBrowseMode.asStateFlow()
    val worldSubFilter: StateFlow<String> = settingsManager.lastWorldSubFilter.stateIn(
        viewModelScope, SharingStarted.Eagerly, "Tümü"
    )
    val intlLangFilter: StateFlow<String> = settingsManager.lastIntlLangFilter.stateIn(
        viewModelScope, SharingStarted.Eagerly, "Tümü"
    )
    val intlQualityFilter: StateFlow<String> = settingsManager.lastIntlQualityFilter.stateIn(
        viewModelScope, SharingStarted.Eagerly, "Tümü"
    )
    val syncIntervalHours: StateFlow<Int> = settingsManager.syncIntervalHours.stateIn(
        viewModelScope, SharingStarted.Eagerly, 12
    )
    val audioVolumePercent: StateFlow<Int> = settingsManager.audioVolumePercent.stateIn(
        viewModelScope, SharingStarted.Eagerly, 100
    )
    val audioProfile: StateFlow<String> = settingsManager.audioProfile.stateIn(
        viewModelScope, SharingStarted.Eagerly, "Standart"
    )
    val screenBrightnessPercent: StateFlow<Int> = settingsManager.screenBrightnessPercent.stateIn(
        viewModelScope, SharingStarted.Eagerly, 0
    )
    val autoPipEnabled: StateFlow<Boolean> = settingsManager.autoPipEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val autoResumeFullscreen: StateFlow<Boolean> = settingsManager.autoResumeFullscreen.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val zappingDelayMs: StateFlow<Int> = settingsManager.zappingDelayMs.stateIn(
        viewModelScope, SharingStarted.Eagerly, 1800
    )
    val hapticFeedbackEnabled: StateFlow<Boolean> = settingsManager.hapticFeedbackEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val bufferProfile: StateFlow<String> = settingsManager.bufferProfile.stateIn(
        viewModelScope, SharingStarted.Eagerly, "Dengeli"
    )
    private val _dnsMode = MutableStateFlow(com.example.utils.SmartDnsResolver.activeMode.key)
    val dnsMode: StateFlow<String> = _dnsMode.asStateFlow()
    @Volatile private var dnsModeMutatedInSession = false

    init {
        viewModelScope.launch {
            settingsManager.dnsMode.collect { stored ->
                if (!dnsModeMutatedInSession) {
                    val normalized = com.example.utils.DnsProtectionMode.fromKey(stored).key
                    _dnsMode.value = normalized
                    com.example.utils.SmartDnsResolver.setModeByKey(normalized)
                }
            }
        }
    }
    val customM3uUrl: StateFlow<String> = settingsManager.customM3uUrl.stateIn(
        viewModelScope, SharingStarted.Eagerly, ""
    )
    private val _customM3uSources = MutableStateFlow<List<CustomM3uSource>>(emptyList())
    val customM3uSources: StateFlow<List<CustomM3uSource>> = _customM3uSources.asStateFlow()
    @Volatile private var customM3uSourcesMutatedInSession = false

    private val _disabledSourceIds = MutableStateFlow<Set<String>>(emptySet())
    val disabledSourceIds: StateFlow<Set<String>> = _disabledSourceIds.asStateFlow()
    @Volatile private var disabledSourceIdsMutatedInSession = false

    private val _programReminders = MutableStateFlow<List<ProgramReminder>>(emptyList())
    val programReminders: StateFlow<List<ProgramReminder>> = _programReminders.asStateFlow()
    @Volatile private var programRemindersMutatedInSession = false

    val availableBuiltInSources: List<PlaylistSourceSpec> by lazy {
        repository.getCatalogSourceSpecs(includeInternational = true)
    }

    private val _customChannelOrder = MutableStateFlow<List<String>>(emptyList())
    val customChannelOrder: StateFlow<List<String>> = _customChannelOrder.asStateFlow()

    // Reactive Network Connectivity State
    private val connectivityManager =
        application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val _isNetworkOnline = MutableStateFlow(checkCurrentNetworkOnline())
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()
    private val _networkTypeLabel = MutableStateFlow(resolveNetworkTypeLabel())
    val networkTypeLabel: StateFlow<String> = _networkTypeLabel.asStateFlow()
    private var networkCallbackRegistered = false
    @Volatile
    private var hasCompletedOnlineSync = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasOffline = !_isNetworkOnline.value
            val online = checkCurrentNetworkOnline()
            _isNetworkOnline.value = online
            _networkTypeLabel.value = resolveNetworkTypeLabel()
            if (wasOffline && online && !hasCompletedOnlineSync && !skipBackgroundStartupForTests) {
                syncLiveSourcesInBackground()
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val online = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            _isNetworkOnline.value = online
            _networkTypeLabel.value = resolveNetworkTypeLabel(networkCapabilities)
        }

        override fun onLost(network: Network) {
            val online = checkCurrentNetworkOnline()
            _isNetworkOnline.value = online
            _networkTypeLabel.value = resolveNetworkTypeLabel()
        }
    }

    // Master Playlist Fetch State
    private val _playlistState = MutableStateFlow<PlaylistUiState>(PlaylistUiState.Success)
    val playlistState: StateFlow<PlaylistUiState> = _playlistState.asStateFlow()

    private val _isCatalogReady = MutableStateFlow(
        skipBackgroundStartupForTests && EnrichedChannelsData.ENRICHED_CHANNELS.isNotEmpty()
    )
    val isCatalogReady: StateFlow<Boolean> = _isCatalogReady.asStateFlow()

    // Live Repo Sync Status
    private val _isSyncingSources = MutableStateFlow(false)
    val isSyncingSources: StateFlow<Boolean> = _isSyncingSources.asStateFlow()

    private val _liveSourcesStatus = MutableStateFlow<String?>(null)
    val liveSourcesStatus: StateFlow<String?> = _liveSourcesStatus.asStateFlow()

    // Loaded Channel & Diagnostics State Pools
    val allChannels: StateFlow<List<Channel>> = repository.allChannels.stateIn(
        viewModelScope, SharingStarted.Eagerly, EnrichedChannelsData.ENRICHED_CHANNELS
    )
    val favoriteChannels = repository.favoriteChannels.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )
    val allStreamHealth: StateFlow<List<StreamHealthEntity>> = repository.allStreamHealth.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList()
    )
    val streamHealthMap: StateFlow<Map<String, StreamHealthEntity>> = repository.streamHealthMap.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyMap()
    )
    val prefetchStatus: StateFlow<PrefetchStatus> = repository.prefetchEngine.status
    val allSourceCaches: StateFlow<List<SourceCacheEntity>> = repository.allSourceCaches.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    val sourceRegistry: StateFlow<List<SourceRegistryEntity>> =
        (repository.sourceRegistry ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )
    val recentPlaybackSessions: StateFlow<List<PlaybackSessionEntity>> =
        (repository.recentSessions ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )
    val recentPlaybackErrors: StateFlow<List<PlaybackErrorEntity>> =
        (repository.recentErrors ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )
    val deviceProfile: StateFlow<DeviceProfileEntity?> =
        (repository.deviceProfile ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), null
        )
    val syncHistory: StateFlow<List<SourceSyncHistoryEntity>> =
        (repository.syncHistory ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )
    val regionalAvailability: StateFlow<List<RegionalAvailabilityEntity>> =
        (repository.regionalAvailability ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )
    val recentPlaybackTests: StateFlow<List<StreamPlaybackTestEntity>> =
        (repository.recentPlaybackTests ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )
    val ambiguousAliases: StateFlow<List<ChannelAliasEntity>> =
        (repository.ambiguousAliases ?: emptyFlow()).stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
        )

    private val _remoteSearchResults = MutableStateFlow<List<NexusSearchHit>>(emptyList())
    val remoteSearchResults: StateFlow<List<NexusSearchHit>> = _remoteSearchResults.asStateFlow()

    private val _isRemoteSearching = MutableStateFlow(false)
    val isRemoteSearching: StateFlow<Boolean> = _isRemoteSearching.asStateFlow()

    // Recent Channels
    val recentChannels: StateFlow<List<Channel>> = combine(
        allChannels,
        settingsManager.recentChannelIds
    ) { channels, ids ->
        if (ids.isEmpty() || channels.isEmpty()) {
            emptyList()
        } else {
            val map = channels.associateBy { it.id }
            ids.distinct().mapNotNull { map[it] }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Active Category Navigation State
    private val _activeCategoryTab = MutableStateFlow(SmartCategoryTab.ALL)
    val activeCategoryTab: StateFlow<SmartCategoryTab> = _activeCategoryTab.asStateFlow()

    // Search Query State
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    // PIN lock visibility states
    val isParentalUnlocked = mutableStateOf(false)

    // Active Playback states (starts null so lastChannelId is restored cleanly on launch)
    private val _selectedChannel = MutableStateFlow<Channel?>(null)
    val selectedChannel: StateFlow<Channel?> = _selectedChannel.asStateFlow()

    // Compact Player Play/Pause state
    var isPlayerPlaying by mutableStateOf(true)

    // EPG State Pools
    val currentPrograms = mutableStateMapOf<String, EpgProgram?>()
    val nextPrograms = mutableStateMapOf<String, EpgProgram?>()

    // Numeric Zapping states
    val numericBuffer = mutableStateOf("")
    private var zappingJob: Job? = null

    // Sleep Timer countdown
    private var sleepTimerJob: Job? = null
    val sleepTimerRemainingSeconds = mutableStateOf<Int?>(null)

    @Volatile
    private var pendingRestoreChannelId: String? = null

    init {
        if (skipBackgroundStartupForTests && _selectedChannel.value == null) {
            _selectedChannel.value = EnrichedChannelsData.ENRICHED_CHANNELS.firstOrNull()
        }
        viewModelScope.launch(vmErrorHandler) {
            settingsManager.customChannelOrder.collect { savedOrder ->
                if (_customChannelOrder.value != savedOrder) {
                    _customChannelOrder.value = savedOrder
                    categoryCache.clear()
                }
            }
        }
        viewModelScope.launch(vmErrorHandler) {
            settingsManager.customM3uSources.collect {
                if (!customM3uSourcesMutatedInSession) _customM3uSources.value = it
            }
        }
        viewModelScope.launch(vmErrorHandler) {
            settingsManager.disabledSourceIds.collect {
                if (!disabledSourceIdsMutatedInSession) _disabledSourceIds.value = it
            }
        }
        viewModelScope.launch(vmErrorHandler) {
            settingsManager.programReminders.collect {
                if (!programRemindersMutatedInSession) _programReminders.value = it
            }
        }
        viewModelScope.launch(vmErrorHandler) {
            settingsManager.channelBrowseMode.collect { storedMode ->
                val resolved = ChannelBrowseMode.fromStored(storedMode)
                if (_channelBrowseMode.value != resolved) {
                    _channelBrowseMode.value = resolved
                }
            }
        }
        viewModelScope.launch(vmErrorHandler) {
            LogoResolutionCache.outcomeListener = { channelId, url, succeeded ->
                viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
                    repository.recordLogoUiOutcome(channelId, url, succeeded)
                }
            }
            if (!skipBackgroundStartupForTests) {
                registerNetworkObserver()
                launch(Dispatchers.IO + vmErrorHandler) {
                    val profile = com.example.utils.DeviceProfileProvider.collect(getApplication())
                    repository.saveDeviceProfile(profile)
                }
            }

            // Restore exact last category tab & channel immediately without clobbering Room-synced channel IDs
            val savedTabName = try {
                settingsManager.lastCategoryTab.first()
            } catch (_: Exception) {
                null
            }
            val restoredTab = SmartCategoryTab.entries.firstOrNull { it.name == savedTabName }
            if (restoredTab != null) {
                _activeCategoryTab.value = restoredTab
            }

            val savedLastId = try {
                settingsManager.lastChannelId.first()
            } catch (_: Exception) {
                null
            }
            val initialChannels = allChannels.value
            val dbSavedChannel = if (!savedLastId.isNullOrBlank()) {
                withContext(Dispatchers.IO) {
                    runCatching { database.channelDao().getChannelById(savedLastId) }.getOrNull()
                }
            } else {
                null
            }

            if (dbSavedChannel != null) {
                pendingRestoreChannelId = null
                selectChannel(dbSavedChannel, persistSelection = false)
            } else {
                val seedMatch = if (!savedLastId.isNullOrBlank()) {
                    initialChannels.find { it.id == savedLastId }
                } else {
                    null
                }
                if (seedMatch != null) {
                    pendingRestoreChannelId = null
                    selectChannel(seedMatch, persistSelection = false)
                } else if (_selectedChannel.value == null && initialChannels.isNotEmpty()) {
                    pendingRestoreChannelId = savedLastId
                    // Preview first seed channel without overwriting user's saved LAST_CHANNEL_ID
                    selectChannel(initialChannels.first(), persistSelection = false)
                } else {
                    pendingRestoreChannelId = savedLastId
                }
            }

            _playlistState.value = PlaylistUiState.Success
            _isCatalogReady.value = true
            repository.ensureInitialSeed()
            if (!skipBackgroundStartupForTests) {
                preloadEpgSnapshot()
                // Pre-warm category sort caches off the main thread so tab taps feel instant
                launch(Dispatchers.Default + vmErrorHandler) {
                    listOf(
                        _activeCategoryTab.value,
                        SmartCategoryTab.ALL,
                        SmartCategoryTab.GENEL,
                        SmartCategoryTab.SPOR,
                        SmartCategoryTab.HABER,
                        SmartCategoryTab.SINEMA,
                        SmartCategoryTab.DIZI,
                        SmartCategoryTab.MUZIK
                    ).distinct().forEach { tab -> getChannelsForCategory(tab) }
                }
                // Start Coroutine + Flow background stream health pre-fetching for <1s transitions
                val visibleFlow = combine(allChannels, _activeCategoryTab) { _, tab ->
                    tab
                }.mapLatest { tab ->
                    withContext(Dispatchers.Default) { getChannelsForCategory(tab) }
                }
                repository.prefetchEngine.startContinuousPrefetch(
                    scope = viewModelScope,
                    selectedChannelFlow = selectedChannel,
                    visibleChannelsFlow = visibleFlow
                )
                // Stagger heavy remote playlist/logo sync cleanly so first channel settles smoothly
                delay(4500)
                syncLiveSourcesInBackground()
                schedulePeriodicHealthChecks()
            }
        }

        viewModelScope.launch(vmErrorHandler) {
            allChannels.collect { list ->
                if (list.isNotEmpty()) {
                    val restoreId = pendingRestoreChannelId
                    if (!restoreId.isNullOrBlank()) {
                        val restoredFromList = list.find { it.id == restoreId }
                        if (restoredFromList != null) {
                            pendingRestoreChannelId = null
                            selectChannel(restoredFromList, persistSelection = false)
                            return@collect
                        }
                    }

                    val currentSelected = _selectedChannel.value
                    if (currentSelected == null) {
                        val lastId = runCatching { settingsManager.lastChannelId.first() }.getOrNull()
                        val target = if (lastId != null) list.find { it.id == lastId } ?: list.first() else list.first()
                        selectChannel(target, persistSelection = (lastId == null || target.id == lastId))
                    } else {
                        val updated = list.find { it.id == currentSelected.id }
                        if (updated != null && (
                                updated.isFavorite != currentSelected.isFavorite ||
                                    updated.name != currentSelected.name ||
                                    updated.logoUrl != currentSelected.logoUrl ||
                                    updated.url != currentSelected.url ||
                                    updated.backupUrls != currentSelected.backupUrls
                                )
                        ) {
                            _selectedChannel.value = updated
                        }
                    }
                }
            }
        }
    }

    fun loadPlaylist(force: Boolean = false) {
        viewModelScope.launch(vmErrorHandler) {
            repository.ensureInitialSeed()
            _playlistState.value = PlaylistUiState.Success
            preloadEpgSnapshot()
            if (force) {
                syncLiveSourcesInBackground()
            }
        }
    }

    fun syncLiveSourcesInBackground() {
        if (skipBackgroundStartupForTests) return
        if (_isSyncingSources.value) return
        if (!skipBackgroundStartupForTests && !_isNetworkOnline.value && !checkCurrentNetworkOnline()) {
            _isNetworkOnline.value = false
            _networkTypeLabel.value = "Çevrimdışı"
            _liveSourcesStatus.value = "Çevrimdışı • önbellek aktif"
            return
        }
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            syncMutex.withLock {
                if (_isSyncingSources.value) return@withLock
                _isSyncingSources.value = true
                try {
                    val enabledCustomSpecs = _customM3uSources.value
                        .filter { it.isEnabled }
                        .mapIndexed { idx, src ->
                            PlaylistSourceSpec(
                                name = src.name,
                                url = src.url,
                                priority = 0,
                                isGlobalPool = false,
                                reliability = 0.96f,
                                sourceId = src.id.ifBlank { "custom_m3u_$idx" }
                            )
                        }
                    val result = repository.syncLivePlaylists(
                        includeInternational = isInternationalEnabled.value,
                        customM3uUrl = customM3uUrl.value,
                        customM3uSources = enabledCustomSpecs,
                        disabledSourceIds = _disabledSourceIds.value
                    )
                    result.onSuccess { merged ->
                        if (merged.activeSourceCount > 0) {
                            hasCompletedOnlineSync = true
                            _liveSourcesStatus.value = "${merged.activeSourceCount} kaynak aktif"
                        } else {
                            _liveSourcesStatus.value = "Önbellekteki kanallar gösteriliyor"
                        }
                        preloadEpgSnapshot()
                    }.onFailure {
                        _liveSourcesStatus.value = if (_isNetworkOnline.value) {
                            "Kaynaklara erişilemedi • önbellek aktif"
                        } else {
                            "Çevrimdışı • önbellek aktif"
                        }
                    }
                    // Run logo sync strictly AFTER playlist sync so both don't download multi-MB JSONs simultaneously
                    repository.syncSmartLogos(
                        includeInternational = isInternationalEnabled.value,
                        forceRefresh = false
                    )
                } finally {
                    _isSyncingSources.value = false
                }
            }
        }
    }

    fun recordPlaybackTelemetry(event: PlaybackTelemetryEvent) {
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            repository.recordPlaybackTelemetry(
                channelId = event.channelId,
                url = event.url,
                sourceName = event.sourceName,
                succeeded = event.succeeded,
                httpStatus = event.httpStatus,
                firstFrameMs = event.firstFrameMs,
                bufferingMs = event.bufferingMs,
                width = event.width,
                height = event.height,
                videoCodec = event.videoCodec,
                audioCodec = event.audioCodec,
                bitrateBps = event.bitrateBps,
                errorReason = event.errorReason
            )
        }
    }

    fun recordPlaybackSession(session: PlaybackSessionEntity) {
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            repository.recordPlaybackSession(session)
        }
    }

    fun recordPlaybackError(error: PlaybackErrorEntity) {
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            repository.recordPlaybackError(error)
        }
    }

    fun setActiveCategory(tab: SmartCategoryTab) {
        if (_activeCategoryTab.value == tab) return
        _activeCategoryTab.value = tab
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            settingsManager.setLastCategoryTab(tab.name)
            if (!skipBackgroundStartupForTests && tab != SmartCategoryTab.EPG) {
                val tabChannels = withContext(Dispatchers.Default) { getChannelsForCategory(tab) }
                repository.prefetchEngine.triggerPriorityPrefetch(
                    scope = viewModelScope,
                    focusChannel = tabChannels.firstOrNull() ?: _selectedChannel.value,
                    orderedChannels = tabChannels
                )
            }
        }
    }

    fun prewarmChannels(channels: List<Channel>, focusChannel: Channel? = _selectedChannel.value) {
        if (channels.isEmpty()) return
        repository.prefetchEngine.triggerPriorityPrefetch(
            scope = viewModelScope,
            focusChannel = focusChannel ?: channels.firstOrNull(),
            orderedChannels = channels
        )
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        if (query.isBlank()) {
            _remoteSearchResults.value = emptyList()
        }
    }

    fun searchRemoteChannels(query: String = _searchQuery.value) {
        if (query.trim().length < 2) {
            _remoteSearchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isRemoteSearching.value = true
            try {
                _remoteSearchResults.value = repository.searchRemoteChannels(query)
            } catch (_: Exception) {
                _remoteSearchResults.value = emptyList()
            } finally {
                _isRemoteSearching.value = false
            }
        }
    }

    fun importAndSelectRemoteChannel(hit: NexusSearchHit, onLoaded: (Channel) -> Unit = {}) {
        viewModelScope.launch {
            val imported = repository.importRemoteChannel(hit.id)
                ?: Channel(
                    id = hit.id,
                    name = hit.name,
                    groupName = hit.groupName,
                    url = hit.streamUrl,
                    logoUrl = hit.logoUrl,
                    isWorking = false,
                    country = hit.country,
                    streamStatus = if (hit.streamUrl.isNotBlank()) ChannelStreamStatus.VERIFYING
                    else if (hit.officialWebUrl.isNotBlank()) ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                    else ChannelStreamStatus.NO_STREAM,
                    officialWebUrl = hit.officialWebUrl,
                    isNewDiscovery = true
                )
            selectChannel(imported)
            onLoaded(imported)
        }
    }

    fun resolveEffectiveStreamStatus(channel: Channel): String {
        val urls = channel.getAllStreamUrls()
        if (urls.isEmpty()) {
            return if (channel.officialWebUrl.isNotBlank()) {
                ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
            } else {
                ChannelStreamStatus.NO_STREAM
            }
        }
        val healthMap = streamHealthMap.value
        val now = System.currentTimeMillis()
        val urlHealths = urls.mapNotNull { healthMap[it] }
        if (urlHealths.isEmpty()) return channel.streamStatus

        val anyWorking = urlHealths.any { it.successCount > 0 && !StreamQualityScorer.isKnownInactive(it, now) }
        if (anyWorking) return ChannelStreamStatus.WORKING

        val allDead = urlHealths.size == urls.size && urlHealths.all { StreamQualityScorer.isKnownInactive(it, now) }
        if (allDead) {
            val anyGeo = urlHealths.any { it.geoStatus == "GEO_BLOCKED" || it.lastHttpStatus in listOf(403, 451) }
            return when {
                anyGeo -> ChannelStreamStatus.REGIONAL_RESTRICTION
                channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                else -> ChannelStreamStatus.TEMPORARILY_UNREACHABLE
            }
        }
        return channel.streamStatus
    }

    fun selectChannel(channel: Channel, persistSelection: Boolean = true) {
        if (persistSelection) {
            pendingRestoreChannelId = null
        }
        // Re-order candidate URLs dynamically in memory using latest pre-checked stream_health snapshot
        val healthMap = streamHealthMap.value
        val rankedUrls = StreamQualityScorer.rankUrls(
            urls = channel.getAllStreamUrls(),
            healthByUrl = healthMap
        )
        val optimizedChannel = if (rankedUrls.isNotEmpty() && rankedUrls.first() != channel.url) {
            channel.copy(
                url = rankedUrls.first(),
                backupUrls = if (rankedUrls.size > 1) rankedUrls.drop(1).joinToString("|") else ""
            )
        } else {
            channel
        }

        _selectedChannel.value = optimizedChannel
        isPlayerPlaying = true
        sessionWatchCounts[optimizedChannel.id] = (sessionWatchCounts[optimizedChannel.id] ?: 0) + 1
        if (optimizedChannel.groupName.equals("Spor", ignoreCase = true)) {
            categoryCache.keys.removeAll { it.tab == SmartCategoryTab.SPOR }
        }
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            if (!skipBackgroundStartupForTests) {
                val ordered = withContext(Dispatchers.Default) {
                    getChannelsForCategory(_activeCategoryTab.value)
                }
                repository.prefetchEngine.triggerPriorityPrefetch(
                    scope = viewModelScope,
                    focusChannel = optimizedChannel,
                    orderedChannels = ordered
                )
            }
            if (persistSelection) {
                settingsManager.setLastChannelId(optimizedChannel.id)
                settingsManager.addRecentChannelId(optimizedChannel.id)
            }
            repository.recordWatchHistory(optimizedChannel)
            fetchEpgForChannel(optimizedChannel.id)
        }
    }

    fun togglePlayPause() {
        isPlayerPlaying = !isPlayerPlaying
    }

    fun selectNextChannel() {
        val currentList = getChannelsForCategory(_activeCategoryTab.value)
            .ifEmpty { getTvOrderedSections().combined }
            .ifEmpty { getFilteredChannels() }
            .ifEmpty { allChannels.value }
        if (currentList.isEmpty()) return
        val index = currentList.indexOfFirst { it.id == _selectedChannel.value?.id }
        val start = if (index >= 0) (index + 1) % currentList.size else 0
        var chosen = start
        for (offset in currentList.indices) {
            val candidateIdx = (start + offset) % currentList.size
            val candidate = currentList[candidateIdx]
            if (candidate.getAllStreamUrls().isNotEmpty() || candidate.officialWebUrl.isNotBlank()) {
                chosen = candidateIdx
                break
            }
        }
        selectChannel(currentList[chosen])
    }

    fun selectPreviousChannel() {
        val currentList = getChannelsForCategory(_activeCategoryTab.value)
            .ifEmpty { getTvOrderedSections().combined }
            .ifEmpty { getFilteredChannels() }
            .ifEmpty { allChannels.value }
        if (currentList.isEmpty()) return
        val index = currentList.indexOfFirst { it.id == _selectedChannel.value?.id }
        val start = if (index > 0) index - 1 else currentList.lastIndex
        var chosen = start
        for (offset in currentList.indices) {
            val candidateIdx = ((start - offset) % currentList.size + currentList.size) % currentList.size
            val candidate = currentList[candidateIdx]
            if (candidate.getAllStreamUrls().isNotEmpty() || candidate.officialWebUrl.isNotBlank()) {
                chosen = candidateIdx
                break
            }
        }
        selectChannel(currentList[chosen])
    }

    private data class CategoryCacheKey(
        val tab: SmartCategoryTab,
        val channelsIdentity: Int,
        val favoritesIdentity: Int,
        val recentIdentity: Int,
        val healthIdentity: Int,
        val customOrderIdentity: Int,
        val hideDead: Boolean,
        val showAdult: Boolean,
        val includeVod: Boolean,
        val intlEnabled: Boolean
    )

    private val categoryCache = ConcurrentHashMap<CategoryCacheKey, List<Channel>>(24)
    private val sessionWatchCounts = ConcurrentHashMap<String, Int>(64)

    private fun applyCustomChannelOrder(sorted: List<Channel>, customOrder: List<String>): List<Channel> {
        if (customOrder.isEmpty() || sorted.size <= 1) return sorted
        val rankById = HashMap<String, Int>(customOrder.size * 2)
        customOrder.forEachIndexed { idx, id -> rankById[id] = idx }
        return sorted.sortedBy { rankById[it.id] ?: Int.MAX_VALUE }
    }

    fun getChannelsForCategory(tab: SmartCategoryTab): List<Channel> {
        val hideDead = isHideDeadFeedsEnabled.value
        val showAdult = isParentalUnlocked.value || pinHash.value == null
        val includeVod = isVodEnabled.value
        val intlEnabled = isInternationalEnabled.value
        val channels = allChannels.value
        val favs = favoriteChannels.value
        val recents = recentChannels.value
        val healthMap = streamHealthMap.value
        val customOrder = _customChannelOrder.value

        val cacheKey = CategoryCacheKey(
            tab = tab,
            channelsIdentity = System.identityHashCode(channels),
            favoritesIdentity = if (tab == SmartCategoryTab.FAVORITES) System.identityHashCode(favs) else 0,
            recentIdentity = if (tab == SmartCategoryTab.RECENT) System.identityHashCode(recents) else 0,
            healthIdentity = System.identityHashCode(healthMap),
            customOrderIdentity = System.identityHashCode(customOrder),
            hideDead = hideDead,
            showAdult = showAdult,
            includeVod = includeVod,
            intlEnabled = intlEnabled
        )
        categoryCache[cacheKey]?.let { return it }

        val raw = when (tab) {
            SmartCategoryTab.ALL -> channels.filter { it.contentType != "VOD" && (intlEnabled || it.country == "TR" || it.groupName == "Dünya") }
            SmartCategoryTab.FAVORITES -> favs
            SmartCategoryTab.RECENT -> recents
            SmartCategoryTab.GENEL -> channels.filter { it.groupName == "Genel" && it.contentType == "LIVE" }
            SmartCategoryTab.SPOR -> channels.filter { it.groupName == "Spor" }
            SmartCategoryTab.HABER -> channels.filter { it.groupName == "Haber" }
            SmartCategoryTab.SINEMA -> channels.filter { it.groupName == "Sinema" && (includeVod || it.contentType != "VOD") }
            SmartCategoryTab.DIZI -> channels.filter { it.groupName == "Dizi" && (includeVod || it.contentType != "VOD") }
            SmartCategoryTab.BELGESEL -> channels.filter { it.groupName == "Belgesel" }
            SmartCategoryTab.COCUK -> channels.filter { it.groupName == "Çocuk" }
            SmartCategoryTab.MUZIK -> channels.filter { it.groupName == "Müzik" }
            SmartCategoryTab.YEREL -> channels.filter { it.groupName == "Yerel" }
            SmartCategoryTab.DUNYA -> channels.filter { ch ->
                ch.groupName != "Yetişkin" && (
                    ch.groupName == "Dünya" ||
                        !ch.country.equals("TR", ignoreCase = true) ||
                        ch.id in WORLD_BRIDGE_CHANNEL_IDS ||
                        (intlEnabled && !ch.language.equals("TR", ignoreCase = true))
                    )
            }
            SmartCategoryTab.RADYO -> channels.filter { it.groupName == "Radyo" || it.contentType == "RADIO" }
            SmartCategoryTab.VOD -> channels.filter { it.contentType == "VOD" }
            SmartCategoryTab.EPG -> channels.filter { it.contentType == "LIVE" }
        }
        val filtered = raw
            .distinctBy { it.id }
            .filter { ch ->
                (!hideDead || !ChannelStreamStatus.isDeadForFilter(ch.streamStatus)) && (showAdult || ch.groupName != "Yetişkin")
            }
        val smartSorted = ChannelSmartSorter.sort(filtered, healthMap)
        val tabSorted = if (tab == SmartCategoryTab.SPOR && smartSorted.size > 1) {
            val recentRank = HashMap<String, Int>(recents.size * 2)
            recents.forEachIndexed { i, r -> recentRank.putIfAbsent(r.id, i) }
            smartSorted.sortedWith(
                compareByDescending<Channel> { sessionWatchCounts[it.id] ?: 0 }
                    .thenBy { recentRank[it.id] ?: Int.MAX_VALUE }
            )
        } else {
            smartSorted
        }
        val sorted = applyCustomChannelOrder(tabSorted, customOrder)
        if (categoryCache.size > 32) categoryCache.clear()
        categoryCache[cacheKey] = sorted
        return sorted
    }

    fun moveChannelInCategory(
        channelId: String,
        tab: SmartCategoryTab = _activeCategoryTab.value,
        direction: ChannelMoveDirection
    ): Boolean {
        val currentCatIds = getChannelsForCategory(tab).map { it.id }.toMutableList()
        val idx = currentCatIds.indexOf(channelId)
        if (idx < 0 || currentCatIds.size <= 1) return false

        val targetIdx = when (direction) {
            ChannelMoveDirection.UP -> (idx - 1).coerceAtLeast(0)
            ChannelMoveDirection.DOWN -> (idx + 1).coerceAtMost(currentCatIds.lastIndex)
            ChannelMoveDirection.TOP -> 0
            ChannelMoveDirection.BOTTOM -> currentCatIds.lastIndex
        }
        if (targetIdx == idx) return false

        val moved = currentCatIds.removeAt(idx)
        currentCatIds.add(targetIdx, moved)

        val currentGlobal = _customChannelOrder.value
        val smartAllIds = ChannelSmartSorter.sort(
            allChannels.value.distinctBy { it.id },
            streamHealthMap.value
        ).map { it.id }
        val baseOrder = (currentGlobal + smartAllIds + currentCatIds).distinct().toMutableList()

        val catIdSet = currentCatIds.toHashSet()
        val slotIndices = baseOrder.indices.filter { baseOrder[it] in catIdSet }
        if (slotIndices.size == currentCatIds.size) {
            slotIndices.forEachIndexed { pos, globalSlot ->
                baseOrder[globalSlot] = currentCatIds[pos]
            }
        } else {
            val remaining = baseOrder.filter { it !in catIdSet }
            baseOrder.clear()
            baseOrder.addAll(currentCatIds)
            baseOrder.addAll(remaining)
        }

        val finalOrder = baseOrder.distinct()
        _customChannelOrder.value = finalOrder
        categoryCache.clear()
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            settingsManager.setCustomChannelOrder(finalOrder)
        }
        return true
    }

    /**
     * Reorders a channel directly to [targetIndex] within [tab] (used by touch long-press drag-and-drop).
     */
    fun reorderChannelToPosition(
        channelId: String,
        tab: SmartCategoryTab = _activeCategoryTab.value,
        targetIndex: Int
    ): Boolean {
        val currentCatIds = getChannelsForCategory(tab).map { it.id }.toMutableList()
        val fromIdx = currentCatIds.indexOf(channelId)
        if (fromIdx < 0 || currentCatIds.size <= 1) return false
        val clampedTo = targetIndex.coerceIn(0, currentCatIds.lastIndex)
        if (clampedTo == fromIdx) return false

        val moved = currentCatIds.removeAt(fromIdx)
        currentCatIds.add(clampedTo, moved)

        val currentGlobal = _customChannelOrder.value
        val smartAllIds = ChannelSmartSorter.sort(
            allChannels.value.distinctBy { it.id },
            streamHealthMap.value
        ).map { it.id }
        val baseOrder = (currentGlobal + smartAllIds + currentCatIds).distinct().toMutableList()

        val catIdSet = currentCatIds.toHashSet()
        val slotIndices = baseOrder.indices.filter { baseOrder[it] in catIdSet }
        if (slotIndices.size == currentCatIds.size) {
            slotIndices.forEachIndexed { pos, globalSlot ->
                baseOrder[globalSlot] = currentCatIds[pos]
            }
        } else {
            val remaining = baseOrder.filter { it !in catIdSet }
            baseOrder.clear()
            baseOrder.addAll(currentCatIds)
            baseOrder.addAll(remaining)
        }

        val finalOrder = baseOrder.distinct()
        _customChannelOrder.value = finalOrder
        categoryCache.clear()
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            settingsManager.setCustomChannelOrder(finalOrder)
        }
        return true
    }

    fun resetCustomChannelOrder() {
        _customChannelOrder.value = emptyList()
        categoryCache.clear()
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            settingsManager.setCustomChannelOrder(emptyList())
        }
    }

    fun resolveWorldSubCategory(channel: Channel): String {
        val group = M3uParser.foldTurkishChars(channel.groupName.lowercase(Locale("tr", "TR")))
        val title = M3uParser.foldTurkishChars(channel.name.lowercase(Locale("tr", "TR")))
        val idLower = M3uParser.foldTurkishChars(channel.id.lowercase(Locale.ROOT))
        val combined = "$group $title $idLower"

        return when {
            group == "radyo" || channel.contentType == "RADIO" ||
                combined.contains("radyo") || combined.contains("radio") ||
                title.contains(" fm") -> "Radyo"

            group == "spor" || combined.contains("spor") || combined.contains("sport") ||
                combined.contains("red bull") || combined.contains("redbull") ||
                combined.contains("espn") || combined.contains("eurosport") ||
                combined.contains("fifa") || combined.contains("nba") ||
                combined.contains("dazn") || combined.contains("ufc") ||
                combined.contains("golf") || combined.contains("motorsport") ||
                combined.contains("f1") || combined.contains("bein") -> "Spor"

            group == "belgesel" || combined.contains("nasa") || combined.contains("belgesel") ||
                combined.contains("documentary") || combined.contains(" doc") ||
                combined.contains("discovery") || combined.contains("nat geo") ||
                combined.contains("national geographic") || combined.contains("history") ||
                combined.contains("science") || combined.contains("animal") ||
                combined.contains("wild") || combined.contains("smithsonian") ||
                combined.contains("curiosity") -> "Belgesel"

            group == "muzik" || combined.contains("music") || combined.contains("muzik") ||
                combined.contains("mtv") || combined.contains("vh1") ||
                combined.contains("mezzo") || combined.contains("trace") ||
                combined.contains("vevo") || combined.contains("deluxe") ||
                combined.contains("hits") || combined.contains("rock tv") -> "Müzik"

            group == "cocuk" || combined.contains("cocuk") || combined.contains("kids") ||
                combined.contains("cartoon") || combined.contains("disney") ||
                combined.contains("nick") || combined.contains("baby") ||
                combined.contains("boomerang") || combined.contains("cbeebies") ||
                combined.contains("anime") || combined.contains("boing") -> "Çocuk"

            group == "ekonomi" || combined.contains("ekonomi") || combined.contains("economy") ||
                combined.contains("finance") || combined.contains("business") ||
                combined.contains("cnbc") || combined.contains("bloomberg") ||
                combined.contains("borsa") || combined.contains("market") ||
                combined.contains("financial") || combined.contains("apara") ||
                combined.contains("ekoturk") -> "Ekonomi"

            group == "egitim" || combined.contains("egitim") || combined.contains("education") ||
                combined.contains("akademi") || combined.contains("academy") ||
                combined.contains("university") || combined.contains("universite") ||
                combined.contains("learn") || combined.contains("eba") -> "Eğitim"

            group == "sinema" || combined.contains("sinema") || combined.contains("cinema") ||
                combined.contains("movie") || combined.contains("film") ||
                combined.contains("hbo") || combined.contains("paramount") ||
                combined.contains("tcm") || combined.contains("action tv") -> "Sinema"

            group == "dizi" || combined.contains("dizi") || combined.contains("series") ||
                combined.contains("drama") || combined.contains("sitcom") ||
                combined.contains("telenovela") || combined.contains("novela") -> "Dizi"

            group == "yasam" || combined.contains("yasam") || combined.contains("lifestyle") ||
                combined.contains("cooking") || combined.contains("food") ||
                combined.contains("kitchen") || combined.contains("fashion") ||
                combined.contains("travel") || combined.contains("gezi") ||
                combined.contains("culture") || combined.contains("arte") -> "Yaşam"

            group == "yerel" || combined.contains("yerel") || combined.contains("local") ||
                combined.contains("regional") || combined.contains("city") -> "Yerel"

            group == "haber" || combined.contains("haber") || combined.contains("news") ||
                combined.contains("euronews") || combined.contains("france 24") ||
                combined.contains("france24") || combined.contains("dw") ||
                combined.contains("deutsche welle") || combined.contains("aljazeera") ||
                combined.contains("al jazeera") || combined.contains("bbc") ||
                combined.contains("cnn") || combined.contains("trtworld") ||
                combined.contains("trt world") || combined.contains("msnbc") ||
                combined.contains("nhk world") || combined.contains("sky news") -> "Haber"

            else -> "Ulusal"
        }
    }

    companion object {
        @Volatile
        internal var skipBackgroundStartupForTests: Boolean = false

        private val WORLD_BRIDGE_CHANNEL_IDS = setOf(
            "redbulltv.sports",
            "nasatv.doc",
            "trtturk.tr",
            "trtavaz.tr"
        )
    }

    @Suppress("DEPRECATION")
    private fun checkCurrentNetworkOnline(): Boolean {
        val cm = connectivityManager ?: return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                cm.activeNetworkInfo?.isConnected == true
            }
        } catch (_: Exception) {
            true
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNetworkTypeLabel(capsOverride: NetworkCapabilities? = null): String {
        val cm = connectivityManager ?: return "Çevrimiçi"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val caps = capsOverride ?: cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                    ?: return "Çevrimdışı"
                when {
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "Çevrimdışı"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Hücresel"
                    else -> "Çevrimiçi"
                }
            } else {
                if (cm.activeNetworkInfo?.isConnected == true) "Çevrimiçi" else "Çevrimdışı"
            }
        } catch (_: Exception) {
            "Çevrimiçi"
        }
    }

    private fun registerNetworkObserver() {
        if (networkCallbackRegistered) return
        val cm = connectivityManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(networkCallback)
            } else {
                val req = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(req, networkCallback)
            }
            networkCallbackRegistered = true
        } catch (_: Exception) {
            networkCallbackRegistered = false
        }
    }

    override fun onCleared() {
        if (networkCallbackRegistered) {
            try {
                connectivityManager?.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
        super.onCleared()
    }

    internal fun setNetworkStatusForTests(online: Boolean, label: String = if (online) "Wi-Fi" else "Çevrimdışı") {
        _isNetworkOnline.value = online
        _networkTypeLabel.value = label
    }

    internal fun clearForTests() {
        onCleared()
    }

    fun getTvOrderedSections(tab: SmartCategoryTab = _activeCategoryTab.value): TvChannelSections {
        val primary = getChannelsForCategory(tab)
        if (tab == SmartCategoryTab.GENEL) {
            return TvChannelSections(
                primaryLabel = "Ulusal / Genel",
                primaryChannels = primary,
                generalLabel = "",
                generalChannels = emptyList()
            )
        }

        val topGenel = getChannelsForCategory(SmartCategoryTab.GENEL)
        val topIds = topGenel.mapTo(HashSet(topGenel.size * 2)) { it.id }

        // If All or Epg is selected, keep Genel at top and other live channels behind
        return if (tab == SmartCategoryTab.ALL || tab == SmartCategoryTab.EPG) {
            val rest = primary.filter { !topIds.contains(it.id) }
            TvChannelSections(
                primaryLabel = "Ulusal / Genel",
                primaryChannels = topGenel,
                generalLabel = if (rest.isNotEmpty()) "Diğer Kanallar" else "",
                generalChannels = rest
            )
        } else {
            val primaryIds = primary.mapTo(HashSet(primary.size * 2)) { it.id }
            val remainingGenel = topGenel.filter { !primaryIds.contains(it.id) }
            TvChannelSections(
                primaryLabel = tab.label,
                primaryChannels = primary,
                generalLabel = "Ulusal / Genel",
                generalChannels = remainingGenel
            )
        }
    }

    fun getFilteredChannels(): List<Channel> {
        val hideDead = isHideDeadFeedsEnabled.value
        val showAdult = isParentalUnlocked.value || pinHash.value == null
        val includeVod = isVodEnabled.value
        val query = _searchQuery.value.trim().lowercase()

        val filtered = allChannels.value
            .distinctBy { it.id }
            .filter { channel ->
                val matchesDead = !hideDead || !ChannelStreamStatus.isDeadForFilter(channel.streamStatus)
                val matchesAdult = showAdult || channel.groupName != "Yetişkin"
                val matchesVod = includeVod || channel.contentType != "VOD"
                val matchesQuery = if (query.isEmpty()) {
                    true
                } else {
                    channel.name.lowercase().contains(query) ||
                        channel.groupName.lowercase().contains(query) ||
                        channel.channelNumber.toString().contains(query)
                }
                matchesDead && matchesAdult && matchesVod && matchesQuery
            }
        return ChannelSmartSorter.sort(filtered, streamHealthMap.value)
    }

    fun toggleFavorite(channel: Channel) {
        viewModelScope.launch {
            repository.updateFavorite(channel.id, !channel.isFavorite)
        }
    }

    fun preloadEpgSnapshot() {
        viewModelScope.launch(vmErrorHandler) {
            try {
                val (currentMap, nextMap) = repository.getBatchedCurrentAndNextPrograms()
                currentMap.forEach { (k, v) ->
                    if (currentPrograms[k] != v) currentPrograms[k] = v
                }
                nextMap.forEach { (k, v) ->
                    if (nextPrograms[k] != v) nextPrograms[k] = v
                }
            } catch (_: Exception) {
            }
        }
    }

    fun fetchEpgForChannel(channelId: String) {
        viewModelScope.launch {
            val current = repository.getCurrentProgram(channelId)
            currentPrograms[channelId] = current
            val next = repository.getNextProgram(channelId)
            nextPrograms[channelId] = next
        }
    }

    suspend fun getDailyEpgForChannel(channelId: String): List<EpgProgram> {
        return repository.getProgramsForChannel(channelId)
    }

    fun inputZappingDigit(digit: Char) {
        if (numericBuffer.value.length < 3) {
            numericBuffer.value += digit
            zappingJob?.cancel()
            val delayMs = zappingDelayMs.value.toLong().coerceIn(800L, 2400L)
            zappingJob = viewModelScope.launch {
                delay(delayMs)
                executeZappingJump()
            }
        }
    }

    private fun executeZappingJump() {
        val num = numericBuffer.value.toIntOrNull()
        if (num != null && num > 0) {
            viewModelScope.launch {
                val activeList = getChannelsForCategory(_activeCategoryTab.value)
                val match = activeList.getOrNull(num - 1)
                    ?: getTvOrderedSections().combined.getOrNull(num - 1)
                    ?: repository.getChannelByNumber(num)
                if (match != null) {
                    val hideDead = isHideDeadFeedsEnabled.value
                    if (!hideDead || !ChannelStreamStatus.isDeadForFilter(match.streamStatus)) {
                        if (match.groupName == "Yetişkin" && !isParentalUnlocked.value && pinHash.value != null) {
                            Log.d("MainViewModel", "Jump blocked by PIN")
                        } else {
                            selectChannel(match)
                        }
                    }
                }
                numericBuffer.value = ""
            }
        } else {
            numericBuffer.value = ""
        }
    }

    fun clearZappingBuffer() {
        zappingJob?.cancel()
        numericBuffer.value = ""
    }

    fun verifyPinAndUnlock(enteredPin: String): Boolean {
        val currentHash = pinHash.value
        return if (currentHash == null) {
            false
        } else {
            val enteredHash = PinHasher.hashPin(enteredPin)
            if (enteredHash == currentHash) {
                isParentalUnlocked.value = true
                true
            } else {
                false
            }
        }
    }

    fun setParentalPin(newPin: String) {
        viewModelScope.launch {
            val hashed = PinHasher.hashPin(newPin)
            settingsManager.setPinHash(hashed)
            isParentalUnlocked.value = false
        }
    }

    fun removeParentalPin() {
        viewModelScope.launch {
            settingsManager.setPinHash(null)
            isParentalUnlocked.value = false
        }
    }

    fun setDataSaverEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setDataSaver(enabled)
            schedulePeriodicHealthChecks(forceUpdate = true)
        }
    }

    fun setHideDeadFeeds(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setHideDeadFeeds(enabled)
        }
    }

    fun toggleDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setDarkMode(enabled)
        }
    }

    fun setUiDesignStyle(style: UiDesignStyle) {
        viewModelScope.launch {
            settingsManager.setUiDesignStyle(style)
        }
    }

    fun setAudioVolumePercent(percent: Int) {
        viewModelScope.launch {
            settingsManager.setAudioVolumePercent(percent)
        }
    }

    fun setAudioProfile(profile: String) {
        viewModelScope.launch {
            settingsManager.setAudioProfile(profile)
        }
    }

    fun setScreenBrightnessPercent(percent: Int) {
        viewModelScope.launch {
            settingsManager.setScreenBrightnessPercent(percent)
        }
    }

    fun setAutoPipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setAutoPipEnabled(enabled)
        }
    }

    fun setAutoResumeFullscreen(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setAutoResumeFullscreen(enabled)
        }
    }

    fun setZappingDelayMs(delayMs: Int) {
        viewModelScope.launch {
            settingsManager.setZappingDelayMs(delayMs)
        }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setHapticFeedbackEnabled(enabled)
        }
    }

    fun setBufferProfile(profile: String) {
        viewModelScope.launch {
            settingsManager.setBufferProfile(profile)
        }
    }

    fun setDnsMode(modeKey: String) {
        val resolved = com.example.utils.DnsProtectionMode.fromKey(modeKey)
        dnsModeMutatedInSession = true
        _dnsMode.value = resolved.key
        com.example.utils.SmartDnsResolver.setMode(resolved)
        com.example.utils.SmartDnsResolver.clearCache()
        viewModelScope.launch {
            settingsManager.setDnsMode(resolved.key)
        }
    }

    fun setCustomM3uUrl(rawUrl: String): Boolean {
        val clean = UrlSecurityValidator.preferHttps(rawUrl.trim())
        if (clean.isNotEmpty() && !UrlSecurityValidator.isSafePlaylistUrl(clean)) {
            return false
        }
        viewModelScope.launch {
            settingsManager.setCustomM3uUrl(clean)
            if (clean.isNotEmpty()) {
                syncLiveSourcesInBackground()
            } else {
                loadPlaylist(force = true)
            }
        }
        return true
    }

    fun addCustomM3uSource(name: String, rawUrl: String): Boolean {
        val cleanUrl = UrlSecurityValidator.preferHttps(rawUrl.trim())
        if (cleanUrl.isBlank() || !UrlSecurityValidator.isSafePlaylistUrl(cleanUrl)) {
            return false
        }
        val current = _customM3uSources.value
        val cleanName = name.trim().ifBlank { "Özel Liste #${current.size + 1}" }
        val newId = "user_m3u_${UUID.randomUUID().toString().take(8)}"
        val updated = (current.filterNot { it.url.equals(cleanUrl, ignoreCase = true) } +
            CustomM3uSource(id = newId, name = cleanName, url = cleanUrl, isEnabled = true))
        customM3uSourcesMutatedInSession = true
        _customM3uSources.value = updated
        viewModelScope.launch {
            settingsManager.setCustomM3uSources(updated)
            syncLiveSourcesInBackground()
        }
        return true
    }

    fun toggleCustomM3uSource(sourceId: String, enabled: Boolean) {
        val updated = _customM3uSources.value.map {
            if (it.id == sourceId) it.copy(isEnabled = enabled) else it
        }
        customM3uSourcesMutatedInSession = true
        _customM3uSources.value = updated
        viewModelScope.launch {
            settingsManager.setCustomM3uSources(updated)
            syncLiveSourcesInBackground()
        }
    }

    fun removeCustomM3uSource(sourceId: String) {
        val updated = _customM3uSources.value.filterNot { it.id == sourceId }
        customM3uSourcesMutatedInSession = true
        _customM3uSources.value = updated
        viewModelScope.launch {
            settingsManager.setCustomM3uSources(updated)
            syncLiveSourcesInBackground()
        }
    }

    fun toggleBuiltInSourceEnabled(sourceId: String, enabled: Boolean) {
        val updated = if (enabled) {
            _disabledSourceIds.value - sourceId
        } else {
            _disabledSourceIds.value + sourceId
        }
        disabledSourceIdsMutatedInSession = true
        _disabledSourceIds.value = updated
        viewModelScope.launch {
            settingsManager.setDisabledSourceIds(updated)
            syncLiveSourcesInBackground()
        }
    }

    suspend fun importLocalM3uContent(sourceName: String, content: String): Int {
        val count = repository.importLocalM3uContent(sourceName, content)
        if (count > 0) {
            categoryCache.clear()
        }
        return count
    }

    fun isReminderSet(channelId: String, startTimeMs: Long): Boolean {
        val id = "${channelId}_$startTimeMs"
        return _programReminders.value.any { it.id == id }
    }

    fun toggleProgramReminder(channel: Channel, program: EpgProgram): Boolean {
        val id = "${channel.id}_${program.startTime}"
        val existing = _programReminders.value.firstOrNull { it.id == id }
        val workName = "epg_reminder_$id"
        return if (existing != null) {
            val updated = _programReminders.value.filterNot { it.id == id }
            programRemindersMutatedInSession = true
            _programReminders.value = updated
            runCatching { WorkManager.getInstance(getApplication()).cancelUniqueWork(workName) }
            viewModelScope.launch { settingsManager.setProgramReminders(updated) }
            false
        } else {
            val rem = ProgramReminder(
                id = id,
                channelId = channel.id,
                channelName = channel.name,
                title = program.title,
                startTimeMs = program.startTime,
                endTimeMs = program.endTime
            )
            val updated = (_programReminders.value.filterNot { it.id == id } + rem)
                .sortedBy { it.startTimeMs }
                .take(50)
            programRemindersMutatedInSession = true
            _programReminders.value = updated
            val triggerAtMs = (program.startTime - 2 * 60_000L).coerceAtLeast(System.currentTimeMillis() + 5_000L)
            val delayMs = (triggerAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
            runCatching {
                val req = OneTimeWorkRequestBuilder<ProgramReminderWorker>()
                    .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    .setInputData(
                        Data.Builder()
                            .putString(ProgramReminderWorker.KEY_REMINDER_ID, id)
                            .putString(ProgramReminderWorker.KEY_CHANNEL_ID, channel.id)
                            .putString(ProgramReminderWorker.KEY_CHANNEL_NAME, channel.name)
                            .putString(ProgramReminderWorker.KEY_PROGRAM_TITLE, program.title)
                            .build()
                    )
                    .build()
                WorkManager.getInstance(getApplication())
                    .enqueueUniqueWork(workName, ExistingWorkPolicy.REPLACE, req)
            }
            viewModelScope.launch { settingsManager.setProgramReminders(updated) }
            true
        }
    }

    fun exportBackupJson(): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("darkMode", isDarkMode.value)
        root.put("uiDesignStyle", uiDesignStyle.value.name)
        root.put("channelBrowseMode", _channelBrowseMode.value.name)
        root.put("audioVolumePercent", audioVolumePercent.value)
        root.put("audioProfile", audioProfile.value)
        root.put("bufferProfile", bufferProfile.value)
        root.put("aspectRatio", aspectRatio.value)
        root.put("internationalEnabled", isInternationalEnabled.value)
        root.put("vodEnabled", isVodEnabled.value)
        root.put("hideDeadFeeds", isHideDeadFeedsEnabled.value)
        root.put("dataSaver", isDataSaverEnabled.value)
        root.put("customM3uUrl", customM3uUrl.value)

        val favArr = JSONArray()
        allChannels.value.filter { it.isFavorite }.forEach { favArr.put(it.id) }
        root.put("favorites", favArr)

        val orderArr = JSONArray()
        _customChannelOrder.value.forEach { orderArr.put(it) }
        root.put("customChannelOrder", orderArr)

        val disabledArr = JSONArray()
        _disabledSourceIds.value.sorted().forEach { disabledArr.put(it) }
        root.put("disabledSourceIds", disabledArr)

        val customArr = JSONArray()
        _customM3uSources.value.forEach { src ->
            customArr.put(
                JSONObject().apply {
                    put("id", src.id)
                    put("name", src.name)
                    put("url", src.url)
                    put("enabled", src.isEnabled)
                }
            )
        }
        root.put("customM3uSources", customArr)
        return root.toString(2)
    }

    fun importBackupJson(rawJson: String): Boolean {
        return try {
            val root = JSONObject(rawJson)
            val favs = buildSet {
                val arr = root.optJSONArray("favorites")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            val order = buildList {
                val arr = root.optJSONArray("customChannelOrder")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            val disabled = buildSet {
                val arr = root.optJSONArray("disabledSourceIds")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            val customList = buildList {
                val arr = root.optJSONArray("customM3uSources")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val url = UrlSecurityValidator.preferHttps(obj.optString("url", "").trim())
                        if (url.isNotBlank() && UrlSecurityValidator.isSafePlaylistUrl(url)) {
                            add(
                                CustomM3uSource(
                                    id = obj.optString("id", "user_m3u_$i").ifBlank { "user_m3u_$i" },
                                    name = obj.optString("name", "Özel Liste #${i + 1}"),
                                    url = url,
                                    isEnabled = obj.optBoolean("enabled", true)
                                )
                            )
                        }
                    }
                }
            }

            _customChannelOrder.value = order
            disabledSourceIdsMutatedInSession = true
            customM3uSourcesMutatedInSession = true
            _disabledSourceIds.value = disabled
            _customM3uSources.value = customList
            categoryCache.clear()

            viewModelScope.launch {
                if (root.has("darkMode")) settingsManager.setDarkMode(root.optBoolean("darkMode", true))
                if (root.has("uiDesignStyle")) {
                    settingsManager.setUiDesignStyle(UiDesignStyle.fromStored(root.optString("uiDesignStyle")))
                }
                if (root.has("channelBrowseMode")) {
                    val mode = ChannelBrowseMode.entries.firstOrNull {
                        it.name.equals(root.optString("channelBrowseMode"), ignoreCase = true)
                    } ?: ChannelBrowseMode.UYDU
                    _channelBrowseMode.value = mode
                    settingsManager.setChannelBrowseMode(mode.name)
                }
                if (root.has("audioVolumePercent")) settingsManager.setAudioVolumePercent(root.optInt("audioVolumePercent", 100))
                if (root.has("audioProfile")) settingsManager.setAudioProfile(root.optString("audioProfile", "Standart"))
                if (root.has("bufferProfile")) settingsManager.setBufferProfile(root.optString("bufferProfile", "Dengeli"))
                if (root.has("aspectRatio")) settingsManager.setAspectRatio(root.optInt("aspectRatio", 0))
                if (root.has("internationalEnabled")) settingsManager.setInternationalEnabled(root.optBoolean("internationalEnabled", false))
                if (root.has("vodEnabled")) settingsManager.setVodEnabled(root.optBoolean("vodEnabled", true))
                if (root.has("hideDeadFeeds")) settingsManager.setHideDeadFeeds(root.optBoolean("hideDeadFeeds", false))
                if (root.has("dataSaver")) settingsManager.setDataSaver(root.optBoolean("dataSaver", false))
                if (root.has("customM3uUrl")) {
                    val legacy = UrlSecurityValidator.preferHttps(root.optString("customM3uUrl", "").trim())
                    if (legacy.isEmpty() || UrlSecurityValidator.isSafePlaylistUrl(legacy)) {
                        settingsManager.setCustomM3uUrl(legacy)
                    }
                }
                settingsManager.setCustomChannelOrder(order)
                settingsManager.setDisabledSourceIds(disabled)
                settingsManager.setCustomM3uSources(customList)
                if (favs.isNotEmpty()) {
                    allChannels.value.forEach { ch ->
                        val want = favs.contains(ch.id)
                        if (ch.isFavorite != want) {
                            repository.updateFavorite(ch.id, want)
                        }
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearWatchHistory() {
        viewModelScope.launch(Dispatchers.IO + vmErrorHandler) {
            settingsManager.clearRecentChannelIds()
            repository.clearWatchHistory()
            categoryCache.clear()
        }
    }

    fun resetPreferencesToDefaults() {
        viewModelScope.launch {
            sleepTimerJob?.cancel()
            sleepTimerRemainingSeconds.value = null
            _customChannelOrder.value = emptyList()
            categoryCache.clear()
            settingsManager.resetPreferencesToDefaults()
        }
    }

    fun setInternationalEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setInternationalEnabled(enabled)
            syncLiveSourcesInBackground()
        }
    }

    fun setVodEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setVodEnabled(enabled)
        }
    }

    fun setPreferredCountry(country: String) {
        viewModelScope.launch {
            settingsManager.setPreferredCountry(country)
        }
    }

    fun setPreferredLanguage(language: String) {
        viewModelScope.launch {
            settingsManager.setPreferredLanguage(language)
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsManager.setAutoSyncEnabled(enabled)
            if (enabled) {
                schedulePeriodicHealthChecks()
            } else {
                try {
                    WorkManager.getInstance(getApplication()).cancelUniqueWork("atlas_periodic_health_check")
                } catch (_: Exception) {
                }
            }
        }
    }

    fun setChannelBrowseMode(mode: ChannelBrowseMode) {
        if (_channelBrowseMode.value != mode) {
            _channelBrowseMode.value = mode
        }
        viewModelScope.launch {
            settingsManager.setChannelBrowseMode(mode.name)
        }
    }

    fun setWorldFilters(
        subFilter: String = worldSubFilter.value,
        langFilter: String = intlLangFilter.value,
        qualityFilter: String = intlQualityFilter.value
    ) {
        viewModelScope.launch {
            settingsManager.setWorldFilters(subFilter, langFilter, qualityFilter)
        }
    }

    fun cycleAspectRatio() {
        val next = if (aspectRatio.value == 0) 1 else 0
        setAspectRatioMode(next)
    }

    fun setAspectRatioMode(mode: Int) {
        val valid = mode.coerceIn(0, 4)
        viewModelScope.launch {
            settingsManager.setAspectRatio(valid)
        }
    }

    fun aspectRatioModeLabel(mode: Int = aspectRatio.value): String = when (mode) {
        0 -> "Oto Boyut"
        1 -> "Tam Doldur"
        2 -> "Orijinal"
        3 -> "Genişlik"
        4 -> "Yükseklik"
        else -> "Oto Boyut"
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes > 0) {
            var totalSecs = minutes * 60
            sleepTimerRemainingSeconds.value = totalSecs
            sleepTimerJob = viewModelScope.launch {
                while (totalSecs > 0) {
                    delay(1000)
                    totalSecs--
                    sleepTimerRemainingSeconds.value = totalSecs
                }
                sleepTimerRemainingSeconds.value = null
                isPlayerPlaying = false
            }
        } else {
            sleepTimerRemainingSeconds.value = null
        }
        viewModelScope.launch {
            settingsManager.setSleepTimer(minutes)
        }
    }

    fun setSyncIntervalHours(hours: Int) {
        viewModelScope.launch {
            settingsManager.setSyncIntervalHours(hours)
            schedulePeriodicHealthChecks(forceUpdate = true)
        }
    }

    fun triggerChannelHealthRefresh() {
        viewModelScope.launch {
            try {
                val activeList = getChannelsForCategory(_activeCategoryTab.value).take(30)
                if (activeList.isNotEmpty()) {
                    repository.prefetchEngine.prefetchChannels(activeList, maxUrlsPerChannel = 3)
                }
                val task = OneTimeWorkRequestBuilder<StreamHealthChecker>().build()
                WorkManager.getInstance(getApplication()).enqueue(task)
            } catch (_: Exception) {
            }
        }
    }

    private fun schedulePeriodicHealthChecks(forceUpdate: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (!settingsManager.isAutoSyncEnabled.first()) return@launch
                val intervalHours = settingsManager.syncIntervalHours.first().toLong().coerceIn(6L, 24L)
                val dataSaver = settingsManager.isDataSaverEnabled.first()
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(if (dataSaver) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
                val periodicRequest = PeriodicWorkRequestBuilder<StreamHealthChecker>(intervalHours, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(getApplication()).enqueueUniquePeriodicWork(
                    "atlas_periodic_health_check",
                    if (forceUpdate) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                    periodicRequest
                )
            } catch (_: Exception) {
            }
        }
    }
}
