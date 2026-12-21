package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Collections
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class PlaylistSourceSpec(
    val name: String,
    val url: String,
    val priority: Int,
    val isGlobalPool: Boolean = false,
    val reliability: Float = 0.8f,
    val sourceId: String = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')
)

data class IptvNexusIndex(
    val generatedAt: String = "",
    val totalChannels: Int = 0,
    val onlineChannels: Int = 0,
    val turkeyChannels: Int = 0,
    val endpoints: Map<String, String> = emptyMap()
)

data class NexusSearchHit(
    val id: String,
    val name: String,
    val country: String = "TR",
    val groupName: String = "Genel",
    val logoUrl: String? = null,
    val streamUrl: String = "",
    val officialWebUrl: String = "",
    val isOnlineUpstream: Boolean = false
)

data class MergedPlaylistResult(
    val channels: List<Channel>,
    val activeSourceCount: Int,
    val totalLiveStreamsCollected: Int,
    val blockedCount: Int = 0,
    val aliases: List<ChannelAliasEntity> = emptyList(),
    val channelSources: List<ChannelSourceEntity> = emptyList(),
    val regionalEntries: List<RegionalAvailabilityEntity> = emptyList(),
    val syncHistoryEntries: List<SourceSyncHistoryEntity> = emptyList(),
    val nexusGeneratedAt: String = "",
    val ambiguousCount: Int = 0
)

class PlaylistSourceManager(
    context: Context? = null,
    private val sourceCacheDao: SourceCacheDao? = null,
    private val streamHealthDao: StreamHealthDao? = null,
    private val customClient: OkHttpClient? = null,
    private val v2CatalogDao: V2CatalogDao? = null,
    private val v3SyncDao: V3SyncDao? = null,
    private val nexusBaseUrl: String = "https://dearbulut.github.io/iptv",
    private val iptvOrgApiBaseUrl: String = "https://iptv-org.github.io/api",
    private val famelackDataBaseUrl: String = "https://raw.githubusercontent.com/famelack/famelack-data/main/tv",
    private val famelackM3uBaseUrl: String = "https://raw.githubusercontent.com/DEvmIb/famelack-channels-m3u/main/m3u"
) {

    private val appContext: Context? = context?.applicationContext
    private val hasCustomClient: Boolean = customClient != null

    private val okHttpClient: OkHttpClient by lazy {
        customClient ?: OkHttpClient.Builder()
            .dns(com.example.utils.SmartDnsResolver)
            .connectTimeout(7000, TimeUnit.MILLISECONDS)
            .readTimeout(25000, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(12, 60, TimeUnit.SECONDS))
            .followRedirects(true)
            .followSslRedirects(true)
            .apply {
                appContext?.let { ctx ->
                    cache(Cache(File(ctx.cacheDir, "iptv_http_cache"), 24L * 1024L * 1024L))
                }
            }
            .build()
    }

    private val concurrencySemaphore = Semaphore(permits = 4)
    private val bodyCacheDir: File? by lazy {
        appContext?.let { File(it.cacheDir, "playlist_bodies").apply { mkdirs() } }
    }
    private val memoryBodyCache = ConcurrentHashMap<String, String>()

    // IPTV Nexus endpoints (resolved relative to nexusBaseUrl so local test servers work seamlessly)
    private val nexusIndexUrl get() = "$nexusBaseUrl/api/v1/index.json"
    private val nexusTrJsonUrl get() = "$nexusBaseUrl/api/v1/by-country/tr.json"
    private val nexusOnlineJsonUrl get() = "$nexusBaseUrl/api/v1/channels.online.json"
    private val nexusSearchJsonUrl get() = "$nexusBaseUrl/api/v1/search.json"
    private val nexusChangesJsonUrl get() = "$nexusBaseUrl/api/v1/changes.json"
    private val nexusRegionalJsonUrl get() = "$nexusBaseUrl/api/v1/regional.json"
    private val nexusHealthJsonUrl get() = "$nexusBaseUrl/api/v1/health.json"
    private val nexusTrM3uUrl get() = "$nexusBaseUrl/playlists/country/tr.m3u"
    private val nexusBestM3uUrl get() = "$nexusBaseUrl/playlists/best.m3u"
    private val nexusOnlineM3uUrl get() = "$nexusBaseUrl/playlists/online.m3u"
    private val nexusIndexM3uUrl get() = "$nexusBaseUrl/playlists/index.m3u"

    // IPTV-ORG endpoints
    private val iptvOrgBlocklistUrl get() = "$iptvOrgApiBaseUrl/blocklist.json"
    private val iptvOrgChannelsUrl get() = "$iptvOrgApiBaseUrl/channels.json"
    private val iptvOrgFeedsUrl get() = "$iptvOrgApiBaseUrl/feeds.json"
    private val iptvOrgLogosUrl get() = "$iptvOrgApiBaseUrl/logos.json"
    private val iptvOrgStreamsUrl get() = "$iptvOrgApiBaseUrl/streams.json"
    private val iptvOrgGuidesUrl get() = "$iptvOrgApiBaseUrl/guides.json"

    // Famelack endpoints (resolved relative to configurable base URLs for testability)
    private val famelackDataTrJsonUrl get() = "$famelackDataBaseUrl/countries/tr.json"
    private val famelackDataRawTrJsonUrl get() = "$famelackDataBaseUrl/raw/countries/tr.json"
    private val famelackDataAllJsonUrl get() = "$famelackDataBaseUrl/categories/all.json"
    private val famelackM3uTrUrl get() = "$famelackM3uBaseUrl/tr.m3u"
    private val famelackM3uAllUrl get() = "$famelackM3uBaseUrl/all.m3u"

    private val primaryTurkishPlaylistSources: List<PlaylistSourceSpec>
        get() = listOf(
            // PRIMARY TR (priority 1–2, reliability 0.90–0.95)
            PlaylistSourceSpec(
                name = "IPTV Nexus (TR M3U)",
                url = nexusTrM3uUrl,
                priority = 1,
                isGlobalPool = false,
                reliability = 0.95f,
                sourceId = "iptv_nexus_tr_m3u"
            ),
            PlaylistSourceSpec(
                name = "IPTV Nexus (Best M3U)",
                url = nexusBestM3uUrl,
                priority = 1,
                isGlobalPool = true,
                reliability = 0.93f,
                sourceId = "iptv_nexus_best_m3u"
            ),
            PlaylistSourceSpec(
                name = "IPTV Nexus (Online M3U)",
                url = nexusOnlineM3uUrl,
                priority = 2,
                isGlobalPool = true,
                reliability = 0.91f,
                sourceId = "iptv_nexus_online_m3u"
            ),
            PlaylistSourceSpec(
                name = "Free-TV/IPTV (TR)",
                url = "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_turkey.m3u8",
                priority = 2,
                isGlobalPool = false,
                reliability = 0.93f,
                sourceId = "freetv_tr"
            ),
            PlaylistSourceSpec(
                name = "iptv-org (TR Countries)",
                url = "https://iptv-org.github.io/iptv/countries/tr.m3u",
                priority = 2,
                isGlobalPool = false,
                reliability = 0.92f,
                sourceId = "iptv_org_tr_countries"
            ),
            PlaylistSourceSpec(
                name = "iptv-org (TR Streams)",
                url = "https://raw.githubusercontent.com/iptv-org/iptv/master/streams/tr.m3u",
                priority = 2,
                isGlobalPool = false,
                reliability = 0.91f,
                sourceId = "iptv_org_tr_streams"
            ),
            PlaylistSourceSpec(
                name = "Nexonic Verified",
                url = "https://nexonic-technologies.github.io/nexonic-iptv/playlists/verified.m3u",
                priority = 2,
                isGlobalPool = true,
                reliability = 0.91f,
                sourceId = "nexonic_verified"
            ),
            PlaylistSourceSpec(
                name = "Nexonic (TR M3U)",
                url = "https://nexonic-technologies.github.io/nexonic-iptv/playlists/countries/tr.m3u",
                priority = 2,
                isGlobalPool = false,
                reliability = 0.90f,
                sourceId = "nexonic_tr"
            ),
            PlaylistSourceSpec(
                name = "UzunMuhalefet Legal-IPTV (TR)",
                url = "https://streams.uzunmuhalefet.com/lists/tr.m3u",
                priority = 2,
                isGlobalPool = false,
                reliability = 0.92f,
                sourceId = "uzunmuhalefet_tr"
            ),
            PlaylistSourceSpec(
                name = "alpayaydemir Ücretsiz (TR)",
                url = "https://raw.githubusercontent.com/alpayaydemir-ui/tv-kanal-listesi/main/turkiye-ucretsiz.m3u",
                priority = 2,
                isGlobalPool = false,
                reliability = 0.90f,
                sourceId = "alpay_ucretsiz"
            ),
            PlaylistSourceSpec(
                name = "Famelack Channels (TR M3U)",
                url = famelackM3uTrUrl,
                priority = 2,
                isGlobalPool = false,
                reliability = 0.92f,
                sourceId = "famelack_m3u_tr"
            ),
            // YEDEK TR (priority 3–4, reliability 0.82–0.88)
            PlaylistSourceSpec(
                name = "iptv-org (Türkçe Dil)",
                url = "https://iptv-org.github.io/iptv/languages/tur.m3u",
                priority = 3,
                isGlobalPool = false,
                reliability = 0.88f,
                sourceId = "iptv_org_tur"
            ),
            PlaylistSourceSpec(
                name = "omerdenizhan/IPTV-M3U",
                url = "https://raw.githubusercontent.com/omerdenizhan/IPTV-M3U/refs/heads/main/m3u/turkiye.m3u",
                priority = 3,
                isGlobalPool = false,
                reliability = 0.85f,
                sourceId = "omerdenizhan_tr"
            ),
            PlaylistSourceSpec(
                name = "itasli/TURKTV",
                url = "https://itasli.github.io/TURKTV/index.m3u",
                priority = 3,
                isGlobalPool = false,
                reliability = 0.84f,
                sourceId = "itasli_turktv"
            ),
            PlaylistSourceSpec(
                name = "iptv-turk-tr/iptv",
                url = "https://raw.githubusercontent.com/iptv-turk-tr/iptv/main/list.m3u",
                priority = 3,
                isGlobalPool = false,
                reliability = 0.85f,
                sourceId = "iptv_turk_tr"
            ),
            PlaylistSourceSpec(
                name = "aeborg/repoiptv (TR-EN)",
                url = "https://raw.githubusercontent.com/aeborg/repoiptv/main/playlist.m3u",
                priority = 4,
                isGlobalPool = true,
                reliability = 0.82f,
                sourceId = "aeborg_repoiptv"
            )
        )

    private val internationalSources: List<PlaylistSourceSpec>
        get() = listOf(
            // GLOBAL / BACKUP (priority 6+, isGlobalPool = true)
            PlaylistSourceSpec(
                name = "IPTV Nexus (Global Index M3U)",
                url = nexusIndexM3uUrl,
                priority = 6,
                isGlobalPool = true,
                reliability = 0.88f,
                sourceId = "iptv_nexus_index_m3u"
            ),
            PlaylistSourceSpec(
                name = "Free-TV/IPTV (Global)",
                url = "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
                priority = 6,
                isGlobalPool = true,
                reliability = 0.86f,
                sourceId = "freetv_global"
            ),
            PlaylistSourceSpec(
                name = "Famelack Channels (Global M3U)",
                url = famelackM3uAllUrl,
                priority = 6,
                isGlobalPool = true,
                reliability = 0.87f,
                sourceId = "famelack_m3u_all"
            ),
            PlaylistSourceSpec(
                name = "iptv-org (Global Index)",
                url = "https://iptv-org.github.io/iptv/index.m3u",
                priority = 7,
                isGlobalPool = true,
                reliability = 0.84f,
                sourceId = "iptv_org_global"
            ),
            PlaylistSourceSpec(
                name = "Nexonic (All)",
                url = "https://nexonic-technologies.github.io/nexonic-iptv/playlists/all.m3u",
                priority = 7,
                isGlobalPool = true,
                reliability = 0.82f,
                sourceId = "nexonic_all"
            ),
            PlaylistSourceSpec(
                name = "FreeCastHub Public IPTV",
                url = "https://raw.githubusercontent.com/freecasthub/public-iptv/main/playlist.m3u",
                priority = 8,
                isGlobalPool = true,
                reliability = 0.78f,
                sourceId = "freecasthub_global"
            ),
            PlaylistSourceSpec(
                name = "Biskyt Legal Free IPTV",
                url = "https://biskyt.github.io/legalFreeIPTVplaylist/live.m3u",
                priority = 8,
                isGlobalPool = true,
                reliability = 0.80f,
                sourceId = "biskyt_global"
            )
        )

    companion object {
        const val DEARBULUT_INDEX_JSON = "https://dearbulut.github.io/iptv/api/v1/index.json"
        const val DEARBULUT_BY_COUNTRY_TR_JSON = "https://dearbulut.github.io/iptv/api/v1/by-country/tr.json"
        const val DEARBULUT_ONLINE_JSON = "https://dearbulut.github.io/iptv/api/v1/channels.online.json"
        const val DEARBULUT_SEARCH_JSON = "https://dearbulut.github.io/iptv/api/v1/search.json"
        const val DEARBULUT_CHANGES_JSON = "https://dearbulut.github.io/iptv/api/v1/changes.json"
        const val DEARBULUT_REGIONAL_JSON = "https://dearbulut.github.io/iptv/api/v1/regional.json"
        const val DEARBULUT_HEALTH_JSON = "https://dearbulut.github.io/iptv/api/v1/health.json"
        const val DEARBULUT_TR_EPG_GZ = "https://dearbulut.github.io/iptv/epg/tr.xml.gz"
        const val IPTV_ORG_BLOCKLIST_JSON = "https://iptv-org.github.io/api/blocklist.json"
        const val IPTV_ORG_CHANNELS_JSON = "https://iptv-org.github.io/api/channels.json"
        const val IPTV_ORG_FEEDS_JSON = "https://iptv-org.github.io/api/feeds.json"
        const val IPTV_ORG_LOGOS_JSON = "https://iptv-org.github.io/api/logos.json"
        const val IPTV_ORG_STREAMS_JSON = "https://iptv-org.github.io/api/streams.json"
        const val IPTV_ORG_GUIDES_JSON = "https://iptv-org.github.io/api/guides.json"
        const val FAMELACK_DATA_TR_JSON = "https://raw.githubusercontent.com/famelack/famelack-data/main/tv/countries/tr.json"
        const val FAMELACK_DATA_ALL_JSON = "https://raw.githubusercontent.com/famelack/famelack-data/main/tv/categories/all.json"
        const val FAMELACK_DATA_COUNTRIES_META_JSON = "https://raw.githubusercontent.com/famelack/famelack-data/main/tv/countries_metadata.json"
        const val FAMELACK_M3U_TR = "https://raw.githubusercontent.com/DEvmIb/famelack-channels-m3u/main/m3u/tr.m3u"
        const val FAMELACK_M3U_ALL = "https://raw.githubusercontent.com/DEvmIb/famelack-channels-m3u/main/m3u/all.m3u"
        const val FAMELACK_M3U_CONTENTS_API = "https://api.github.com/repos/DEvmIb/famelack-channels-m3u/contents/m3u"
        private const val MAX_RESPONSE_BYTES = 64 * 1024 * 1024 // 64 MB disk stream guard
        private const val MAX_STRING_BODY_BYTES = 4 * 1024 * 1024 // 4 MB strict heap String guard
    }

    suspend fun fetchNexusIndex(): IptvNexusIndex? = withContext(Dispatchers.IO) {
        val raw = fetchUrlWithConditionalCache(nexusIndexUrl, "IPTV Nexus Index", acceptJson = true)
            ?: return@withContext null
        try {
            val obj = JSONObject(raw)
            val generatedAt = obj.optString("generated_at", "")
            val countsObj = obj.optJSONObject("counts")
            val totalChannels = obj.optInt("total_channels", countsObj?.optInt("channels", 0) ?: 0)
            val onlineChannels = obj.optInt("online_channels", countsObj?.optInt("online", 0) ?: 0)
            val turkeyChannels = obj.optInt("turkey_channels", countsObj?.optInt("tr", 0) ?: 0)
            val endpointsMap = mutableMapOf<String, String>()
            val endpointsObj = obj.optJSONObject("endpoints")
            if (endpointsObj != null) {
                val keys = endpointsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = endpointsObj.optString(k, "")
                    if (v.isNotBlank()) endpointsMap[k] = v
                }
            }
            IptvNexusIndex(
                generatedAt = generatedAt,
                totalChannels = totalChannels,
                onlineChannels = onlineChannels,
                turkeyChannels = turkeyChannels,
                endpoints = endpointsMap
            )
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "index.json corrupted or invalid: ${e.message}")
            null
        }
    }

    fun getCatalogSourceSpecs(includeInternational: Boolean = true): List<PlaylistSourceSpec> = buildList {
        add(
            PlaylistSourceSpec(
                name = "Famelack Data (TR JSON)",
                url = famelackDataTrJsonUrl,
                priority = 1,
                isGlobalPool = false,
                reliability = 0.94f,
                sourceId = "famelack_data_tr_json"
            )
        )
        add(
            PlaylistSourceSpec(
                name = "IPTV Nexus (TR API)",
                url = nexusTrJsonUrl,
                priority = 1,
                isGlobalPool = false,
                reliability = 0.94f,
                sourceId = "iptv_nexus_tr_json"
            )
        )
        add(
            PlaylistSourceSpec(
                name = "IPTV Nexus (Online API)",
                url = nexusOnlineJsonUrl,
                priority = 1,
                isGlobalPool = true,
                reliability = 0.93f,
                sourceId = "iptv_nexus_online_json"
            )
        )
        addAll(primaryTurkishPlaylistSources)
        if (includeInternational) {
            add(
                PlaylistSourceSpec(
                    name = "Famelack Data (Global JSON)",
                    url = famelackDataAllJsonUrl,
                    priority = 6,
                    isGlobalPool = true,
                    reliability = 0.88f,
                    sourceId = "famelack_data_all_json"
                )
            )
            addAll(internationalSources)
        }
    }

    suspend fun fetchAndMergeAllSources(
        existingFavorites: Set<String> = emptySet(),
        includeInternational: Boolean = false,
        customSpecsOverride: List<PlaylistSourceSpec>? = null,
        customM3uUrl: String = "",
        customM3uSources: List<PlaylistSourceSpec> = emptyList(),
        disabledSourceIds: Set<String> = emptySet()
    ): MergedPlaylistResult = withContext(Dispatchers.IO) {
        if (!hasCustomClient && !isOnline()) {
            return@withContext MergedPlaylistResult(
                channels = emptyList(),
                activeSourceCount = 0,
                totalLiveStreamsCollected = 0,
                blockedCount = 0
            )
        }
        val syncStartedMs = System.currentTimeMillis()
        val syncHistoryEntries = Collections.synchronizedList(mutableListOf<SourceSyncHistoryEntity>())

        // Step 1: Read IPTV Nexus index.json manifest FIRST
        val prevIndexCache = sourceCacheDao?.getByUrl(nexusIndexUrl)
        val nexusIndex = fetchNexusIndex()
        val nexusGeneratedAt = nexusIndex?.generatedAt.orEmpty()
        val indexUnchanged = nexusGeneratedAt.isNotBlank() &&
            prevIndexCache?.contentHash == nexusGeneratedAt &&
            !hasCustomClient

        if (nexusIndex != null) {
            sourceCacheDao?.upsert(
                SourceCacheEntity(
                    url = nexusIndexUrl,
                    sourceName = "IPTV Nexus Index",
                    etag = prevIndexCache?.etag,
                    lastModified = prevIndexCache?.lastModified,
                    lastFetchedAt = syncStartedMs,
                    lastStatusCode = 200,
                    itemCount = nexusIndex.totalChannels,
                    contentHash = nexusGeneratedAt,
                    isHealthy = true,
                    lastError = ""
                )
            )
        }

        val metadataMap = ConcurrentHashMap<String, ChannelMetadataEntry>()
        val logoMap = ConcurrentHashMap<String, String>()
        var blocklist: Set<String> = emptySet()
        var regionalEntries: List<RegionalAvailabilityEntity> = emptyList()

        val fetchedLists = mutableListOf<Pair<PlaylistSourceSpec, List<Channel>>>()
        val normalizedCustomM3u = customM3uUrl.trim()
        val sourcesToFetch = customSpecsOverride ?: buildList {
            if (normalizedCustomM3u.isNotBlank() && UrlSecurityValidator.isSafePlaylistUrl(normalizedCustomM3u)) {
                add(
                    PlaylistSourceSpec(
                        name = "Özel M3U Kaynağım",
                        url = normalizedCustomM3u,
                        priority = 0,
                        isGlobalPool = false,
                        reliability = 0.96f,
                        sourceId = "user_custom_m3u"
                    )
                )
            }
            customM3uSources
                .filter { UrlSecurityValidator.isSafePlaylistUrl(it.url) && !disabledSourceIds.contains(it.sourceId) }
                .forEach { add(it) }
            addAll(primaryTurkishPlaylistSources.filterNot { disabledSourceIds.contains(it.sourceId) })
            if (includeInternational) {
                addAll(internationalSources.filterNot { disabledSourceIds.contains(it.sourceId) })
            } else {
                val fallbackGlobal = internationalSources.firstOrNull { it.sourceId == "freetv_global" } ?: internationalSources.first()
                if (!disabledSourceIds.contains(fallbackGlobal.sourceId)) {
                    add(fallbackGlobal)
                }
            }
        }

        supervisorScope {
            val blocklistJob = async { concurrencySemaphore.withPermit { runCatching { fetchBlocklistedChannelIds() }.getOrDefault(emptySet()) } }
            val channelsJob = async { concurrencySemaphore.withPermit { runCatching { fetchChannelsMetadata(metadataMap) } } }
            val feedsJob = async { concurrencySemaphore.withPermit { runCatching { fetchFeedsMetadata(metadataMap) } } }
            val logosJob = async { concurrencySemaphore.withPermit { runCatching { fetchLogosMetadata(logoMap) } } }
            val changesJob = async { concurrencySemaphore.withPermit { runCatching { fetchChangesMetadata() } } }
            val regionalJob = async { concurrencySemaphore.withPermit { runCatching { fetchNexusRegionalAvailability() }.getOrDefault(emptyList()) } }
            val nexusHealthJob = async { concurrencySemaphore.withPermit { runCatching { fetchNexusUpstreamHealthSummary() } } }

            val playlistJobs = sourcesToFetch.map { spec ->
                async {
                    concurrencySemaphore.withPermit {
                        val t0 = System.currentTimeMillis()
                        val filtered = runCatching { fetchAndParseM3uStreaming(spec, includeInternational) }.getOrDefault(emptyList())
                        val dur = System.currentTimeMillis() - t0
                        val cacheInfo = runCatching { sourceCacheDao?.getByUrl(spec.url) }.getOrNull()
                        val statusCode = cacheInfo?.lastStatusCode ?: if (filtered.isNotEmpty()) 200 else 0
                        if (filtered.isNotEmpty()) {
                            syncHistoryEntries.add(
                                SourceSyncHistoryEntity(
                                    sourceId = spec.sourceId,
                                    sourceName = spec.name,
                                    generatedAt = nexusGeneratedAt,
                                    syncedAt = System.currentTimeMillis(),
                                    channelsTotal = filtered.size,
                                    httpStatus = if (statusCode > 0) statusCode else 200,
                                    durationMs = dur,
                                    succeeded = true,
                                    errorMessage = "",
                                    lastUpdated = System.currentTimeMillis()
                                )
                            )
                            spec to filtered
                        } else {
                            syncHistoryEntries.add(
                                SourceSyncHistoryEntity(
                                    sourceId = spec.sourceId,
                                    sourceName = spec.name,
                                    generatedAt = nexusGeneratedAt,
                                    syncedAt = System.currentTimeMillis(),
                                    channelsTotal = 0,
                                    httpStatus = statusCode,
                                    durationMs = dur,
                                    succeeded = false,
                                    errorMessage = cacheInfo?.lastError?.ifBlank { "Kaynak indirilemedi veya M3U geçersiz" }
                                        ?: "Kaynak indirilemedi veya M3U geçersiz",
                                    lastUpdated = System.currentTimeMillis()
                                )
                            )
                            null
                        }
                    }
                }
            }

            val dearbulutTrJob = async {
                if (disabledSourceIds.contains("iptv_nexus_tr_json")) null
                else concurrencySemaphore.withPermit {
                    runCatching { fetchDearbulutJsonChannels(metadataMap) }.getOrNull()
                }
            }

            val dearbulutOnlineJob = async {
                if (disabledSourceIds.contains("iptv_nexus_online_json")) null
                else concurrencySemaphore.withPermit {
                    runCatching { fetchDearbulutOnlineJsonChannels(includeInternational, metadataMap) }.getOrNull()
                }
            }

            val iptvOrgStreamsJob = async {
                runCatching { channelsJob.await() }
                runCatching { feedsJob.await() }
                runCatching { logosJob.await() }
                concurrencySemaphore.withPermit {
                    runCatching { fetchIptvOrgStreamsJson(metadataMap, includeInternational) }.getOrNull()
                }
            }

            val famelackJsonJob = async {
                val allowTr = !disabledSourceIds.contains("famelack_data_tr_json")
                val allowAll = includeInternational && !disabledSourceIds.contains("famelack_data_all_json")
                if (!allowTr && !allowAll) {
                    emptyList()
                } else {
                    concurrencySemaphore.withPermit {
                        runCatching {
                            fetchFamelackJsonChannels(
                                includeInternational = allowAll,
                                fetchTurkey = allowTr,
                                metadataOut = metadataMap,
                                syncHistoryEntries = syncHistoryEntries,
                                generatedAt = nexusGeneratedAt
                            )
                        }.getOrDefault(emptyList())
                    }
                }
            }

            val existingSourceUrls = sourcesToFetch.map { it.url }.toSet()
            val famelackM3uDiscoveryJob = async {
                if (!hasCustomClient && !disabledSourceIds.contains("famelack_m3u_tr")) {
                    runCatching {
                        fetchFamelackM3uDiscovery(
                            includeInternational = includeInternational && !disabledSourceIds.contains("famelack_m3u_all"),
                            alreadyQueuedUrls = existingSourceUrls
                        )
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }

            val ipstreetJob = async {
                if (!indexUnchanged && hasCustomClient.not()) {
                    runCatching { fetchIpStreetTurkishPlaylists() }.getOrDefault(emptyList())
                } else if (hasCustomClient) {
                    emptyList()
                } else {
                    runCatching { fetchIpStreetTurkishPlaylists() }.getOrDefault(emptyList())
                }
            }

            blocklist = blocklistJob.await()
            changesJob.await()
            regionalEntries = regionalJob.await()
            nexusHealthJob.await()

            playlistJobs.awaitAll().filterNotNull().forEach { fetchedLists.add(it) }
            dearbulutTrJob.await()?.let { fetchedLists.add(it) }
            dearbulutOnlineJob.await()?.let { fetchedLists.add(it) }
            iptvOrgStreamsJob.await()?.let { fetchedLists.add(it) }
            fetchedLists.addAll(famelackJsonJob.await())
            fetchedLists.addAll(famelackM3uDiscoveryJob.await())
            fetchedLists.addAll(ipstreetJob.await())
        }

        val sortedFetched = fetchedLists.sortedWith(
            compareBy<Pair<PlaylistSourceSpec, List<Channel>>> { it.first.priority }
                .thenByDescending { it.first.reliability }
        )
        val activeSources = sortedFetched.map { it.first.name }.distinct().size
        val healthMap = streamHealthDao?.getAllSync()?.associateBy { it.url } ?: emptyMap()
        val regionalMap = regionalEntries.associateBy { it.channelId }

        if (v2CatalogDao != null) {
            try {
                val fetchedCounts = sortedFetched.associate { it.first.url to it.second.size }
                val cachesByUrl = sourceCacheDao?.getAllSync()?.associateBy { it.url } ?: emptyMap()
                val now = System.currentTimeMillis()
                val registryRows = (sourcesToFetch + sortedFetched.map { it.first })
                    .distinctBy { it.url }
                    .map { spec ->
                        val cache = cachesByUrl[spec.url]
                        SourceRegistryEntity(
                            sourceId = spec.sourceId.ifBlank { sha256Short(spec.url) },
                            name = spec.name,
                            url = spec.url,
                            kind = if (spec.url.endsWith(".json", ignoreCase = true)) "JSON" else "M3U",
                            priority = spec.priority,
                            reliability = spec.reliability,
                            isEnabled = true,
                            isGlobalPool = spec.isGlobalPool,
                            lastSyncAt = cache?.lastFetchedAt ?: now,
                            lastStatusCode = cache?.lastStatusCode ?: if (fetchedCounts.containsKey(spec.url)) 200 else 0,
                            itemCount = fetchedCounts[spec.url] ?: cache?.itemCount ?: 0,
                            lastError = cache?.lastError ?: ""
                        )
                    }
                v2CatalogDao.upsertSources(registryRows)
            } catch (_: Exception) {
            }
        }

        val mergeReport = ChannelIdentityEngine.mergeAuthorizedCatalogWithReport(
            curated = EnrichedChannelsData.ENRICHED_CHANNELS,
            fetched = sortedFetched.map { it.second },
            blocklistedChannelIds = blocklist,
            metadataMap = metadataMap,
            logoOverrides = logoMap,
            healthByUrl = healthMap,
            existingFavorites = existingFavorites,
            includeInternational = includeInternational,
            regionalMap = regionalMap
        )

        if (nexusIndex != null) {
            syncHistoryEntries.add(
                0,
                SourceSyncHistoryEntity(
                    sourceId = "iptv_nexus_v1",
                    sourceName = "IPTV Nexus Ana Ağ",
                    generatedAt = nexusGeneratedAt,
                    syncedAt = System.currentTimeMillis(),
                    channelsTotal = mergeReport.channels.size,
                    newlyDiscovered = mergeReport.channels.count { it.isNewDiscovery },
                    updatedCount = sortedFetched.sumOf { it.second.size },
                    failedCount = syncHistoryEntries.count { !it.succeeded },
                    httpStatus = 200,
                    durationMs = System.currentTimeMillis() - syncStartedMs,
                    succeeded = activeSources > 0,
                    errorMessage = if (activeSources == 0) "Hiçbir kaynak yanıt vermedi" else "",
                    lastUpdated = System.currentTimeMillis()
                )
            )
        }

        val totalUrls = mergeReport.channels.sumOf { it.getAllStreamUrls().size }
        MergedPlaylistResult(
            channels = mergeReport.channels,
            activeSourceCount = activeSources,
            totalLiveStreamsCollected = totalUrls,
            blockedCount = blocklist.size,
            aliases = mergeReport.aliases,
            channelSources = mergeReport.channelSources,
            regionalEntries = regionalEntries,
            syncHistoryEntries = syncHistoryEntries,
            nexusGeneratedAt = nexusGeneratedAt,
            ambiguousCount = mergeReport.ambiguousCount
        )
    }

    /**
     * Lightweight delta sync for WorkManager (12h default): checks index.json `generated_at`
     * first and only downloads delta changes & TR slice if snapshot changed.
     */
    suspend fun fetchIncrementalNexusChanges(lastKnownGeneratedAt: String?): Pair<String, List<Channel>> =
        withContext(Dispatchers.IO) {
            val index = fetchNexusIndex() ?: return@withContext (lastKnownGeneratedAt.orEmpty() to emptyList())
            if (index.generatedAt.isNotBlank() && index.generatedAt == lastKnownGeneratedAt) {
                return@withContext (index.generatedAt to emptyList())
            }
            val deltaChannels = mutableListOf<Channel>()
            fetchChangesMetadata()?.let { deltaChannels.addAll(it) }
            fetchDearbulutJsonChannels(mutableMapOf())?.second?.let { deltaChannels.addAll(it) }
            index.generatedAt to deltaChannels
        }

    /**
     * Searches IPTV Nexus `search.json` remotely without loading the full global catalog into memory.
     */
    suspend fun searchRemoteNexus(query: String, limit: Int = 25): List<NexusSearchHit> =
        withContext(Dispatchers.IO) {
            val cleanQuery = M3uParser.foldTurkishChars(query.trim().lowercase(Locale.ROOT))
            if (cleanQuery.length < 2) return@withContext emptyList()
            val hits = mutableListOf<NexusSearchHit>()
            try {
                streamUrlReader(nexusSearchJsonUrl, "IPTV Nexus Search API") { reader ->
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        readSearchArray(reader, cleanQuery, hits, limit)
                    } else if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val key = reader.nextName()
                            if ((key == "channels" || key == "items" || key == "results") && reader.peek() == JsonToken.BEGIN_ARRAY) {
                                readSearchArray(reader, cleanQuery, hits, limit)
                            } else {
                                reader.skipValue()
                            }
                        }
                        reader.endObject()
                    }
                }
            } catch (e: Exception) {
                Log.w("PlaylistSourceManager", "Remote search failed: ${e.message}")
            }
            hits
        }

    private fun readSearchArray(
        reader: JsonReader,
        cleanQuery: String,
        out: MutableList<NexusSearchHit>,
        limit: Int
    ) {
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var id = ""
            var name = ""
            var country = "TR"
            var category = ""
            var logo = ""
            var url = ""
            var webUrl = ""
            var isOnline = false
            var altNamesCombined = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id", "channel_id", "tvg_id" -> id = safeNextString(reader)
                    "name", "title" -> name = safeNextString(reader)
                    "country" -> country = safeNextString(reader)
                    "category", "group" -> category = safeNextString(reader)
                    "logo", "tvg_logo" -> logo = safeNextString(reader)
                    "url", "stream_url" -> url = safeNextString(reader)
                    "website", "official_web_url", "web_url" -> webUrl = safeNextString(reader)
                    "online", "is_online" -> isOnline = safeNextBoolean(reader)
                    "alt_names" -> altNamesCombined = readStringArrayJoined(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (out.size < limit && name.isNotBlank()) {
                val folded = M3uParser.foldTurkishChars("$name $id $altNamesCombined".lowercase(Locale.ROOT))
                if (folded.contains(cleanQuery)) {
                    val safeStream = url.takeIf { UrlSecurityValidator.isSafeStreamUrl(UrlSecurityValidator.preferHttps(it)) }
                        ?.let { UrlSecurityValidator.preferHttps(it) }.orEmpty()
                    out.add(
                        NexusSearchHit(
                            id = id.ifBlank { M3uParser.normalizeKey(name) },
                            name = name,
                            country = country.ifBlank { "TR" }.uppercase(Locale.ROOT),
                            groupName = M3uParser.mapGroup(category, name, id),
                            logoUrl = logo.takeIf { UrlSecurityValidator.isSafePlaylistUrl(it) },
                            streamUrl = safeStream,
                            officialWebUrl = webUrl.takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty(),
                            isOnlineUpstream = isOnline
                        )
                    )
                }
            }
        }
        reader.endArray()
    }

    /**
     * Fetches single-channel detail payload from `api/v1/channels/{id}.json`.
     */
    suspend fun fetchRemoteChannelDetail(channelId: String): Channel? = withContext(Dispatchers.IO) {
        val cleanId = channelId.trim().replace(Regex("[^a-zA-Z0-9._@-]"), "")
        if (cleanId.isBlank()) return@withContext null
        val detailUrl = "$nexusBaseUrl/api/v1/channels/$cleanId.json"
        val raw = fetchUrlWithConditionalCache(detailUrl, "IPTV Nexus Detail ($cleanId)", acceptJson = true)
            ?: return@withContext null
        try {
            val obj = JSONObject(raw)
            val id = obj.optString("id", cleanId).ifBlank { cleanId }
            val name = obj.optString("name", obj.optString("title", id))
            val country = obj.optString("country", "TR").ifBlank { "TR" }.uppercase(Locale.ROOT)
            val category = obj.optString("category", obj.optString("group", ""))
            val logo = obj.optString("logo", "").takeIf { UrlSecurityValidator.isSafePlaylistUrl(it) }
            val webUrl = obj.optString("website", obj.optString("official_web_url", ""))
                .takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()

            val streamUrls = mutableListOf<String>()
            val primaryUrl = obj.optString("url", obj.optString("stream_url", ""))
            if (primaryUrl.isNotBlank()) {
                val upgraded = UrlSecurityValidator.preferHttps(primaryUrl)
                if (UrlSecurityValidator.isSafeStreamUrl(upgraded)) streamUrls.add(upgraded)
            }
            val streamsArr = obj.optJSONArray("streams")
            if (streamsArr != null) {
                for (i in 0 until streamsArr.length()) {
                    val sItem = streamsArr.opt(i)
                    val candidate = when (sItem) {
                        is String -> sItem
                        is JSONObject -> sItem.optString("url", sItem.optString("stream_url", ""))
                        else -> ""
                    }
                    val upgraded = UrlSecurityValidator.preferHttps(candidate)
                    if (UrlSecurityValidator.isSafeStreamUrl(upgraded) && !streamUrls.contains(upgraded)) {
                        streamUrls.add(upgraded)
                    }
                }
            }

            val firstStream = streamUrls.firstOrNull().orEmpty()
            val backups = if (streamUrls.size > 1) streamUrls.drop(1).joinToString("|") else ""
            val status = when {
                firstStream.isNotBlank() -> ChannelStreamStatus.VERIFYING
                webUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                else -> ChannelStreamStatus.NO_STREAM
            }

            Channel(
                id = id.substringBefore('@'),
                name = name,
                groupName = M3uParser.mapGroup(category, name, id),
                url = firstStream,
                backupUrls = backups,
                logoUrl = logo,
                isWorking = false,
                country = country,
                language = if (country == "TR") "TR" else "EN",
                feed = id.substringAfter('@', ""),
                sourceName = "IPTV Nexus Detay",
                streamStatus = status,
                officialWebUrl = webUrl,
                sourceId = "iptv_nexus_detail",
                lastUpdated = System.currentTimeMillis(),
                verificationStatus = "UNVERIFIED",
                isNewDiscovery = true
            )
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "Channel detail parse error for $cleanId: ${e.message}")
            null
        }
    }

    private suspend fun fetchBlocklistedChannelIds(): Set<String> {
        val blocked = HashSet<String>()
        try {
            streamUrlReader(iptvOrgBlocklistUrl, "iptv-org Blocklist") { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return@streamUrlReader
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var channelId = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> channelId = safeNextString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (channelId.isNotBlank()) {
                        blocked.add(channelId.lowercase(Locale.ROOT))
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "Blocklist parse error: ${e.message}")
        }
        return blocked
    }

    private suspend fun fetchChannelsMetadata(out: MutableMap<String, ChannelMetadataEntry>) {
        try {
            streamUrlReader(iptvOrgChannelsUrl, "iptv-org Channels API") { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return@streamUrlReader
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var id = ""
                    var name = ""
                    var country = ""
                    var isNsfw = false
                    var website = ""
                    val altNames = mutableListOf<String>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "id" -> id = safeNextString(reader)
                            "name" -> name = safeNextString(reader)
                            "country" -> country = safeNextString(reader)
                            "is_nsfw" -> isNsfw = safeNextBoolean(reader)
                            "website" -> website = safeNextString(reader)
                            "alt_names" -> {
                                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                                    reader.beginArray()
                                    while (reader.hasNext()) {
                                        val alt = safeNextString(reader)
                                        if (alt.isNotBlank()) altNames.add(alt)
                                    }
                                    reader.endArray()
                                } else {
                                    reader.skipValue()
                                }
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (id.isNotBlank() && (country.equals("TR", ignoreCase = true) || isNsfw || out.size < 2000)) {
                        val key = id.lowercase(Locale.ROOT)
                        out[key] = ChannelMetadataEntry(
                            id = id,
                            name = name,
                            country = country.ifBlank { "TR" },
                            isNsfw = isNsfw,
                            altNames = altNames,
                            officialWebUrl = website.takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
                        )
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "Channels metadata error: ${e.message}")
        }
    }

    private suspend fun fetchFeedsMetadata(out: MutableMap<String, ChannelMetadataEntry>) {
        try {
            streamUrlReader(iptvOrgFeedsUrl, "iptv-org Feeds API") { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return@streamUrlReader
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var channelId = ""
                    var feedId = ""
                    var lang = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> channelId = safeNextString(reader)
                            "id" -> feedId = safeNextString(reader)
                            "languages" -> {
                                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                                    reader.beginArray()
                                    if (reader.hasNext()) lang = safeNextString(reader)
                                    while (reader.hasNext()) reader.skipValue()
                                    reader.endArray()
                                } else {
                                    reader.skipValue()
                                }
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    val key = channelId.lowercase(Locale.ROOT)
                    val existing = out[key]
                    if (existing != null) {
                        out[key] = existing.copy(
                            feed = feedId.ifBlank { existing.feed },
                            language = lang.uppercase(Locale.ROOT).ifBlank { existing.language }
                        )
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "Feeds metadata error: ${e.message}")
        }
    }

    private suspend fun fetchLogosMetadata(out: MutableMap<String, String>) {
        try {
            streamUrlReader(iptvOrgLogosUrl, "iptv-org Logos API") { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return@streamUrlReader
                reader.beginArray()
                var nonTrCount = 0
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var channelId = ""
                    var logoUrl = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> channelId = safeNextString(reader)
                            "url" -> logoUrl = safeNextString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    val key = channelId.substringBefore('@').lowercase(Locale.ROOT).trim()
                    val cleanUrl = logoUrl.trim()
                    val isSvg = cleanUrl.substringBefore('?').endsWith(".svg", ignoreCase = true)
                    if (key.isNotBlank() && !isSvg && !out.containsKey(key) && UrlSecurityValidator.isSafePlaylistUrl(cleanUrl)) {
                        if (key.endsWith(".tr")) {
                            out[key] = UrlSecurityValidator.preferHttps(cleanUrl)
                        } else if (nonTrCount < 1500) {
                            out[key] = UrlSecurityValidator.preferHttps(cleanUrl)
                            nonTrCount++
                        }
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "Logos metadata error: ${e.message}")
        }
    }

    private suspend fun fetchChangesMetadata(): List<Channel>? {
        val raw = try {
            fetchUrlWithConditionalCache(nexusChangesJsonUrl, "IPTV Nexus Changes API", acceptJson = true)
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val out = mutableListOf<Channel>()
            val trimmed = raw.trimStart()
            val arr = when {
                trimmed.startsWith("[") -> JSONArray(raw)
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(raw)
                    obj.optJSONArray("added") ?: obj.optJSONArray("changes") ?: obj.optJSONArray("channels")
                }
                else -> null
            } ?: return null
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", obj.optString("channel_id", ""))
                val name = obj.optString("name", obj.optString("title", ""))
                val url = UrlSecurityValidator.preferHttps(obj.optString("url", obj.optString("stream_url", "")))
                val country = obj.optString("country", "TR").ifBlank { "TR" }.uppercase(Locale.ROOT)
                if (name.isNotBlank() && (country == "TR" || id.endsWith(".tr", ignoreCase = true))) {
                    val safeUrl = if (UrlSecurityValidator.isSafeStreamUrl(url)) url else ""
                    out.add(
                        Channel(
                            id = id.substringBefore('@').ifBlank { M3uParser.normalizeKey(name) },
                            name = name,
                            groupName = M3uParser.mapGroup(obj.optString("category", ""), name, id),
                            url = safeUrl,
                            isWorking = false,
                            country = country,
                            feed = id.substringAfter('@', ""),
                            sourceName = "IPTV Nexus Changes",
                            sourceId = "iptv_nexus_changes",
                            streamStatus = if (safeUrl.isNotBlank()) ChannelStreamStatus.VERIFYING else ChannelStreamStatus.NO_STREAM,
                            lastUpdated = System.currentTimeMillis(),
                            verificationStatus = "UNVERIFIED",
                            isNewDiscovery = true
                        )
                    )
                }
            }
            out
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "changes.json parse skipped: ${e.message}")
            null
        }
    }

    private suspend fun fetchNexusRegionalAvailability(): List<RegionalAvailabilityEntity> {
        val items = mutableListOf<RegionalAvailabilityEntity>()
        try {
            streamUrlReader(nexusRegionalJsonUrl, "IPTV Nexus Regional API") { reader ->
                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                    readRegionalArray(reader, items)
                } else if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        if ((key == "channels" || key == "regional" || key == "items") && reader.peek() == JsonToken.BEGIN_ARRAY) {
                            readRegionalArray(reader, items)
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "regional.json parse skipped: ${e.message}")
        }
        return items
    }

    private fun readRegionalArray(reader: JsonReader, out: MutableList<RegionalAvailabilityEntity>) {
        val now = System.currentTimeMillis()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var channelId = ""
            var country = "TR"
            var geoBlocked = false
            var allowed = ""
            var blocked = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "channel", "channel_id", "id" -> channelId = safeNextString(reader)
                    "country" -> country = safeNextString(reader)
                    "geo_blocked", "is_geo_blocked" -> geoBlocked = safeNextBoolean(reader)
                    "allowed_regions" -> allowed = readStringArrayJoined(reader)
                    "blocked_regions" -> blocked = readStringArrayJoined(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (channelId.isNotBlank()) {
                out.add(
                    RegionalAvailabilityEntity(
                        channelId = channelId.substringBefore('@'),
                        country = country.ifBlank { "TR" }.uppercase(Locale.ROOT),
                        isGeoBlocked = geoBlocked || blocked.split(',').any { it.trim().equals("TR", ignoreCase = true) },
                        allowedRegions = allowed,
                        blockedRegions = blocked,
                        lastUpdated = now,
                        verificationStatus = "UPSTREAM_HINT"
                    )
                )
            }
        }
        reader.endArray()
    }

    /**
     * Fetches IPTV Nexus upstream `health.json` strictly for source diagnostics (never overrides local probe).
     */
    private suspend fun fetchNexusUpstreamHealthSummary() {
        try {
            fetchUrlWithConditionalCache(nexusHealthJsonUrl, "IPTV Nexus Health API", acceptJson = true)
        } catch (_: Exception) {
        }
    }

    private suspend fun fetchDearbulutJsonChannels(
        metadataOut: MutableMap<String, ChannelMetadataEntry>
    ): Pair<PlaylistSourceSpec, List<Channel>>? {
        val spec = PlaylistSourceSpec(
            name = "IPTV Nexus (TR API)",
            url = nexusTrJsonUrl,
            priority = 1,
            reliability = 0.94f,
            sourceId = "iptv_nexus_tr_json"
        )
        val channels = mutableListOf<Channel>()
        try {
            streamUrlReader(spec.url, spec.name) { reader ->
                if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        if ((name == "channels" || name == "streams" || name == "items") && reader.peek() == JsonToken.BEGIN_ARRAY) {
                            parseDearbulutArray(reader, channels, metadataOut, spec.name, spec.sourceId, onlyTurkish = false)
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endObject()
                } else if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                    parseDearbulutArray(reader, channels, metadataOut, spec.name, spec.sourceId, onlyTurkish = false)
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "IPTV Nexus TR JSON parse error: ${e.message}")
        }
        return if (channels.isNotEmpty()) spec to channels else null
    }

    private suspend fun fetchDearbulutOnlineJsonChannels(
        includeInternational: Boolean,
        metadataOut: MutableMap<String, ChannelMetadataEntry>
    ): Pair<PlaylistSourceSpec, List<Channel>>? {
        val spec = PlaylistSourceSpec(
            name = "IPTV Nexus (Online API)",
            url = nexusOnlineJsonUrl,
            priority = 1,
            isGlobalPool = true,
            reliability = 0.93f,
            sourceId = "iptv_nexus_online_json"
        )
        val channels = mutableListOf<Channel>()
        try {
            streamUrlReader(spec.url, spec.name) { reader ->
                if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        if ((name == "channels" || name == "streams" || name == "items") && reader.peek() == JsonToken.BEGIN_ARRAY) {
                            parseDearbulutArray(reader, channels, metadataOut, spec.name, spec.sourceId, onlyTurkish = !includeInternational)
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endObject()
                } else if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                    parseDearbulutArray(reader, channels, metadataOut, spec.name, spec.sourceId, onlyTurkish = !includeInternational)
                }
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "IPTV Nexus Online JSON parse error: ${e.message}")
        }
        return if (channels.isNotEmpty()) spec to channels else null
    }

    private fun parseDearbulutArray(
        reader: JsonReader,
        out: MutableList<Channel>,
        metadataOut: MutableMap<String, ChannelMetadataEntry>,
        sourceName: String,
        sourceId: String,
        onlyTurkish: Boolean
    ) {
        val now = System.currentTimeMillis()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var id = ""
            var title = ""
            var url = ""
            var logo = ""
            var category = ""
            var quality = ""
            var country = "TR"
            var feed = ""
            var website = ""
            val extraStreamUrls = mutableListOf<String>()
            val altNames = mutableListOf<String>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id", "tvg_id", "channel_id", "channel" -> id = safeNextString(reader)
                    "name", "title", "tvg_name" -> title = safeNextString(reader)
                    "url", "stream_url" -> url = safeNextString(reader)
                    "logo", "tvg_logo" -> logo = safeNextString(reader)
                    "category", "group", "group_title" -> category = safeNextString(reader)
                    "quality" -> quality = safeNextString(reader)
                    "country" -> country = safeNextString(reader)
                    "feed" -> feed = safeNextString(reader)
                    "website", "official_web_url", "web_url" -> website = safeNextString(reader)
                    "alt_names" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val a = safeNextString(reader)
                                if (a.isNotBlank()) altNames.add(a)
                            }
                            reader.endArray()
                        } else reader.skipValue()
                    }
                    "streams" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                when (reader.peek()) {
                                    JsonToken.STRING -> extraStreamUrls.add(safeNextString(reader))
                                    JsonToken.BEGIN_OBJECT -> {
                                        var sUrl = ""
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            when (reader.nextName()) {
                                                "url", "stream_url" -> sUrl = safeNextString(reader)
                                                else -> reader.skipValue()
                                            }
                                        }
                                        reader.endObject()
                                        if (sUrl.isNotBlank()) extraStreamUrls.add(sUrl)
                                    }
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endArray()
                        } else reader.skipValue()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            val effectiveCountry = country.ifBlank {
                if (id.contains(".tr", ignoreCase = true)) "TR" else "TR"
            }.uppercase(Locale.ROOT)
            if (onlyTurkish && effectiveCountry != "TR" && !id.lowercase(Locale.ROOT).endsWith(".tr")) {
                continue
            }
            if (title.isBlank()) continue

            val safeUrls = (listOf(url) + extraStreamUrls)
                .map { UrlSecurityValidator.preferHttps(it.trim()) }
                .filter { UrlSecurityValidator.isSafeStreamUrl(it) }
                .distinct()

            val effectiveFeed = feed.ifBlank { id.substringAfter('@', "") }
            val cleanBaseId = id.substringBefore('@').ifBlank { M3uParser.normalizeKey(title) }
            val safeWeb = website.takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()

            if (cleanBaseId.contains(".")) {
                metadataOut.putIfAbsent(
                    cleanBaseId.lowercase(Locale.ROOT),
                    ChannelMetadataEntry(
                        id = cleanBaseId,
                        name = title,
                        country = effectiveCountry,
                        logoUrl = logo.takeIf { UrlSecurityValidator.isSafePlaylistUrl(it) },
                        feed = effectiveFeed,
                        altNames = altNames,
                        officialWebUrl = safeWeb
                    )
                )
            }

            val firstStream = safeUrls.firstOrNull().orEmpty()
            val backups = if (safeUrls.size > 1) safeUrls.drop(1).joinToString("|") else ""
            val initialStatus = when {
                firstStream.isNotBlank() -> ChannelStreamStatus.VERIFYING
                safeWeb.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                else -> ChannelStreamStatus.NO_STREAM
            }

            out.add(
                Channel(
                    id = cleanBaseId,
                    name = title,
                    groupName = M3uParser.mapGroup(category, title, id),
                    url = firstStream,
                    backupUrls = backups,
                    logoUrl = logo.takeIf { UrlSecurityValidator.isSafePlaylistUrl(it) },
                    isWorking = false,
                    quality = quality.ifBlank { "HD" },
                    country = effectiveCountry,
                    language = if (effectiveCountry == "TR") "TR" else "EN",
                    feed = effectiveFeed,
                    sourceName = sourceName,
                    streamStatus = initialStatus,
                    officialWebUrl = safeWeb,
                    sourceId = sourceId,
                    lastUpdated = now,
                    verificationStatus = "UNVERIFIED"
                )
            )
        }
        reader.endArray()
    }

    /**
     * Fetches continuously updated public TV streams from `famelack/famelack-data`,
     * always prioritizing Turkey (`countries/tr.json`) first and optionally loading
     * the global catalog (`categories/all.json`) with a conservative item cap.
     */
    private suspend fun fetchFamelackJsonChannels(
        includeInternational: Boolean,
        metadataOut: MutableMap<String, ChannelMetadataEntry>,
        syncHistoryEntries: MutableList<SourceSyncHistoryEntity>,
        generatedAt: String,
        fetchTurkey: Boolean = true
    ): List<Pair<PlaylistSourceSpec, List<Channel>>> {
        val results = mutableListOf<Pair<PlaylistSourceSpec, List<Channel>>>()

        // 1. Always fetch Turkey first (tries standard path, falls back to raw/ path if moved)
        if (fetchTurkey) {
            val trStartMs = System.currentTimeMillis()
            val trChannels = mutableListOf<Channel>()
            var trUsedUrl = famelackDataTrJsonUrl
            for (candidateUrl in listOf(famelackDataTrJsonUrl, famelackDataRawTrJsonUrl).distinct()) {
                if (!UrlSecurityValidator.isSafePlaylistUrl(candidateUrl)) continue
                val parsed = mutableListOf<Channel>()
                try {
                    streamUrlReader(candidateUrl, "Famelack Data (TR JSON)") { reader ->
                        readFamelackPayload(
                            reader = reader,
                            out = parsed,
                            metadataOut = metadataOut,
                            sourceName = "Famelack Data (TR)",
                            sourceId = "famelack_data_tr_json",
                            defaultCountry = "TR",
                            onlyTurkish = false,
                            maxItems = 1500
                        )
                    }
                } catch (e: Exception) {
                    Log.w("PlaylistSourceManager", "Famelack TR JSON skipped ($candidateUrl): ${e.message}")
                }
                if (parsed.isNotEmpty()) {
                    trUsedUrl = candidateUrl
                    trChannels.addAll(parsed)
                    break
                }
            }

            // Organically enrich TR channels using famelack-data/tv/categories/*.json
            if (trChannels.isNotEmpty()) {
                val categoryMap = fetchFamelackCategoryIndex()
                if (categoryMap.isNotEmpty()) {
                    for (i in trChannels.indices) {
                        val ch = trChannels[i]
                        val mappedCat = categoryMap[ch.id]
                            ?: categoryMap[M3uParser.normalizeKey(ch.name)]
                        if (!mappedCat.isNullOrBlank() && ch.groupName == "Genel" && mappedCat != "Genel") {
                            trChannels[i] = ch.copy(groupName = mappedCat)
                        }
                    }
                }
            }

            val trSpec = PlaylistSourceSpec(
                name = "Famelack Data (TR)",
                url = trUsedUrl,
                priority = 1,
                isGlobalPool = false,
                reliability = 0.94f,
                sourceId = "famelack_data_tr_json"
            )
            val trCache = runCatching { sourceCacheDao?.getByUrl(trUsedUrl) }.getOrNull()
            syncHistoryEntries.add(
                SourceSyncHistoryEntity(
                    sourceId = trSpec.sourceId,
                    sourceName = trSpec.name,
                    generatedAt = generatedAt,
                    syncedAt = System.currentTimeMillis(),
                    channelsTotal = trChannels.size,
                    httpStatus = trCache?.lastStatusCode ?: if (trChannels.isNotEmpty()) 200 else 0,
                    durationMs = System.currentTimeMillis() - trStartMs,
                    succeeded = trChannels.isNotEmpty(),
                    errorMessage = if (trChannels.isNotEmpty()) "" else (trCache?.lastError ?: "Famelack TR verisi alınamadı"),
                    lastUpdated = System.currentTimeMillis()
                )
            )
            if (trChannels.isNotEmpty()) {
                results.add(trSpec to trChannels)
            }
        }

        // 2. Global pool (`categories/all.json`) fetched only when international mode is enabled
        if (includeInternational && UrlSecurityValidator.isSafePlaylistUrl(famelackDataAllJsonUrl)) {
            val allStartMs = System.currentTimeMillis()
            val allChannels = mutableListOf<Channel>()
            val allSpec = PlaylistSourceSpec(
                name = "Famelack Data (Global)",
                url = famelackDataAllJsonUrl,
                priority = 6,
                isGlobalPool = true,
                reliability = 0.88f,
                sourceId = "famelack_data_all_json"
            )
            try {
                streamUrlReader(allSpec.url, allSpec.name) { reader ->
                    readFamelackPayload(
                        reader = reader,
                        out = allChannels,
                        metadataOut = metadataOut,
                        sourceName = allSpec.name,
                        sourceId = allSpec.sourceId,
                        defaultCountry = "INT",
                        onlyTurkish = false,
                        maxItems = 500
                    )
                }
            } catch (e: Exception) {
                Log.w("PlaylistSourceManager", "Famelack Global JSON skipped: ${e.message}")
            }
            val allCache = runCatching { sourceCacheDao?.getByUrl(allSpec.url) }.getOrNull()
            syncHistoryEntries.add(
                SourceSyncHistoryEntity(
                    sourceId = allSpec.sourceId,
                    sourceName = allSpec.name,
                    generatedAt = generatedAt,
                    syncedAt = System.currentTimeMillis(),
                    channelsTotal = allChannels.size,
                    httpStatus = allCache?.lastStatusCode ?: if (allChannels.isNotEmpty()) 200 else 0,
                    durationMs = System.currentTimeMillis() - allStartMs,
                    succeeded = allChannels.isNotEmpty(),
                    errorMessage = if (allChannels.isNotEmpty()) "" else (allCache?.lastError ?: "Famelack Global verisi alınamadı"),
                    lastUpdated = System.currentTimeMillis()
                )
            )
            if (allChannels.isNotEmpty()) {
                results.add(allSpec to normalizeGlobalPoolChannels(allChannels))
            }
        }

        return results
    }

    private fun readFamelackPayload(
        reader: JsonReader,
        out: MutableList<Channel>,
        metadataOut: MutableMap<String, ChannelMetadataEntry>,
        sourceName: String,
        sourceId: String,
        defaultCountry: String,
        onlyTurkish: Boolean,
        maxItems: Int
    ) {
        when (reader.peek()) {
            JsonToken.BEGIN_ARRAY -> parseFamelackArray(
                reader, out, metadataOut, sourceName, sourceId, defaultCountry, onlyTurkish, maxItems
            )
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if ((key == "channels" || key == "items" || key == "streams" || key == "data") &&
                        reader.peek() == JsonToken.BEGIN_ARRAY
                    ) {
                        parseFamelackArray(
                            reader, out, metadataOut, sourceName, sourceId, defaultCountry, onlyTurkish, maxItems
                        )
                    } else {
                        reader.skipValue()
                    }
                }
                reader.endObject()
            }
            else -> reader.skipValue()
        }
    }

    private fun parseFamelackArray(
        reader: JsonReader,
        out: MutableList<Channel>,
        metadataOut: MutableMap<String, ChannelMetadataEntry>,
        sourceName: String,
        sourceId: String,
        defaultCountry: String,
        onlyTurkish: Boolean,
        maxItems: Int
    ) {
        val now = System.currentTimeMillis()
        reader.beginArray()
        while (reader.hasNext()) {
            if (out.size >= maxItems || reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var id = ""
            var title = ""
            var singleUrl = ""
            var logo = ""
            var category = ""
            var country = ""
            var language = ""
            var website = ""
            var isGeoBlocked = false
            val streamCandidates = mutableListOf<String>()
            val altNames = mutableListOf<String>()

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "nanoid", "id", "channel_id", "tvg_id" -> {
                        val candidate = safeNextString(reader)
                        if (id.isBlank() && candidate.isNotBlank()) id = candidate
                    }
                    "name", "title", "tvg_name" -> title = safeNextString(reader)
                    "url", "stream_url" -> {
                        val u = safeNextString(reader)
                        if (u.isNotBlank()) singleUrl = u
                    }
                    "isGeoBlocked", "geo_blocked" -> {
                        isGeoBlocked = when (reader.peek()) {
                            JsonToken.BOOLEAN -> reader.nextBoolean()
                            else -> safeNextString(reader).equals("true", ignoreCase = true)
                        }
                    }
                    "sources" -> {
                        // Famelack v2 schema nests streams under sources: { "streams": [...], "youtube": [...] }
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "streams", "iptv_urls", "stream_urls" -> readFamelackStreamUrls(reader, streamCandidates)
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                        } else if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            readFamelackStreamUrls(reader, streamCandidates)
                        } else {
                            reader.skipValue()
                        }
                    }
                    "iptv_urls", "stream_urls", "streams" -> readFamelackStreamUrls(reader, streamCandidates)
                    "logo", "logo_url", "tvg_logo" -> logo = safeNextString(reader)
                    "category", "group", "group_title" -> category = safeNextString(reader)
                    "categories" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            if (reader.hasNext() && category.isBlank()) category = safeNextString(reader)
                            while (reader.hasNext()) reader.skipValue()
                            reader.endArray()
                        } else {
                            val c = safeNextString(reader)
                            if (category.isBlank()) category = c
                        }
                    }
                    "country", "country_code" -> country = safeNextString(reader)
                    "language", "lang" -> language = safeNextString(reader)
                    "languages" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            if (reader.hasNext() && language.isBlank()) language = safeNextString(reader)
                            while (reader.hasNext()) reader.skipValue()
                            reader.endArray()
                        } else {
                            val l = safeNextString(reader)
                            if (language.isBlank()) language = l
                        }
                    }
                    "website", "official_web_url", "web_url" -> website = safeNextString(reader)
                    "alt_names" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val a = safeNextString(reader)
                                if (a.isNotBlank()) altNames.add(a)
                            }
                            reader.endArray()
                        } else reader.skipValue()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (title.isBlank()) continue
            val effectiveCountry = country.ifBlank { defaultCountry }.uppercase(Locale.ROOT)
            val isTurkish = effectiveCountry == "TR" ||
                language.equals("tur", ignoreCase = true) ||
                language.equals("tr", ignoreCase = true) ||
                id.lowercase(Locale.ROOT).endsWith(".tr")
            if (onlyTurkish && !isTurkish) continue

            val foldedTitle = M3uParser.foldTurkishChars(title.lowercase(Locale.ROOT))
            val safeUrls = (listOf(singleUrl) + streamCandidates)
                .map { UrlSecurityValidator.preferHttps(it.trim()) }
                .filter { it.isNotBlank() && UrlSecurityValidator.isSafeStreamUrl(it) }
                .filterNot { candidate ->
                    val l = candidate.lowercase(Locale.ROOT)
                    l.contains("youtube.com/") ||
                        l.contains("youtube-nocookie.com/") ||
                        l.contains("youtu.be/") ||
                        // Skip known cross-channel misassigned Rehber TV stream attached to A Haber / A Spor in upstream tr.json
                        (l.contains("/rehbertv/") && !foldedTitle.contains("rehber"))
                }
                .distinct()

            if (safeUrls.isEmpty()) continue

            val cleanBaseId = id.substringBefore('@').ifBlank { M3uParser.normalizeKey(title) }
            val safeLogo = logo.takeIf { UrlSecurityValidator.isSafePlaylistUrl(it) }
            val safeWeb = website.takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()

            if (cleanBaseId.contains(".")) {
                metadataOut.putIfAbsent(
                    cleanBaseId.lowercase(Locale.ROOT),
                    ChannelMetadataEntry(
                        id = cleanBaseId,
                        name = title,
                        country = effectiveCountry,
                        logoUrl = safeLogo,
                        altNames = altNames,
                        officialWebUrl = safeWeb
                    )
                )
            }

            val mappedLang = when {
                isTurkish -> "TR"
                language.length == 2 -> language.uppercase(Locale.ROOT)
                language.equals("eng", ignoreCase = true) -> "EN"
                else -> if (effectiveCountry == "TR") "TR" else "EN"
            }
            val mappedGroup = M3uParser.mapGroup(category, title, id)
            val resolvedStatus = if (isGeoBlocked) {
                ChannelStreamStatus.REGIONAL_RESTRICTION
            } else {
                ChannelStreamStatus.VERIFYING
            }

            out.add(
                Channel(
                    id = cleanBaseId,
                    name = title,
                    groupName = mappedGroup,
                    url = safeUrls.first(),
                    backupUrls = if (safeUrls.size > 1) safeUrls.drop(1).joinToString("|") else "",
                    logoUrl = safeLogo,
                    isWorking = false,
                    quality = if (safeUrls.first().contains("1080")) "1080p FHD" else "HD",
                    country = effectiveCountry,
                    language = mappedLang,
                    sourceName = sourceName,
                    streamStatus = resolvedStatus,
                    officialWebUrl = safeWeb,
                    sourceId = sourceId,
                    lastUpdated = now,
                    verificationStatus = "UNVERIFIED"
                )
            )
        }
        reader.endArray()
    }

    /**
     * Parses `famelack-data/tv/categories/<cat>.json` files into a channel-id / normalized-name -> Turkish group map
     * so channels from `countries/tr.json` inherit accurate categories organically.
     */
    private suspend fun fetchFamelackCategoryIndex(): Map<String, String> = supervisorScope {
        val categoryFiles = listOf(
            "sports" to "Spor",
            "news" to "Haber",
            "movies" to "Sinema",
            "series" to "Dizi",
            "kids" to "Çocuk",
            "music" to "Müzik",
            "documentary" to "Belgesel",
            "business" to "Ekonomi",
            "education" to "Eğitim",
            "entertainment" to "Genel",
            "lifestyle" to "Genel"
        )
        val merged = ConcurrentHashMap<String, String>()
        val jobs = categoryFiles.map { (slug, trGroup) ->
            async(Dispatchers.IO) {
                val url = "$famelackDataBaseUrl/categories/$slug.json"
                if (!UrlSecurityValidator.isSafePlaylistUrl(url)) return@async
                try {
                    streamUrlReader(url, "Famelack Cat ($slug)") { reader ->
                        if (reader.peek() != JsonToken.BEGIN_ARRAY) return@streamUrlReader
                        reader.beginArray()
                        while (reader.hasNext()) {
                            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                reader.skipValue()
                                continue
                            }
                            var nanoid = ""
                            var name = ""
                            var country = ""
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "nanoid", "id" -> if (nanoid.isBlank()) nanoid = safeNextString(reader)
                                    "name", "title" -> if (name.isBlank()) name = safeNextString(reader)
                                    "country" -> if (country.isBlank()) country = safeNextString(reader)
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            if (country.equals("tr", ignoreCase = true) || country.isBlank()) {
                                if (nanoid.isNotBlank()) merged.putIfAbsent(nanoid, trGroup)
                                if (name.isNotBlank()) merged.putIfAbsent(M3uParser.normalizeKey(name), trGroup)
                            }
                        }
                        reader.endArray()
                    }
                } catch (_: Exception) {
                }
            }
        }
        jobs.awaitAll()
        merged
    }

    /**
     * Parses a bundled local `famelack_tr.json` InputStream synchronously for instant frame-1 seeding.
     */
    fun parseBundledFamelackTrJson(inputStream: java.io.InputStream): List<Channel> {
        val parsed = mutableListOf<Channel>()
        val dummyMeta = mutableMapOf<String, ChannelMetadataEntry>()
        JsonReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
            reader.isLenient = true
            readFamelackPayload(
                reader = reader,
                out = parsed,
                metadataOut = dummyMeta,
                sourceName = "Famelack Data (TR)",
                sourceId = "famelack_data_tr_json",
                defaultCountry = "TR",
                onlyTurkish = false,
                maxItems = 500
            )
        }
        return parsed
    }

    private fun readFamelackStreamUrls(reader: JsonReader, out: MutableList<String>) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return
        }
        reader.beginArray()
        while (reader.hasNext()) {
            when (reader.peek()) {
                JsonToken.STRING -> {
                    val u = safeNextString(reader)
                    if (u.isNotBlank()) out.add(u)
                }
                JsonToken.BEGIN_OBJECT -> {
                    var sUrl = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "url", "stream_url", "src" -> sUrl = safeNextString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (sUrl.isNotBlank()) out.add(sUrl)
                }
                else -> reader.skipValue()
            }
        }
        reader.endArray()
    }

    /**
     * Discovers live `.m3u`/`.m3u8` playlists in `DEvmIb/famelack-channels-m3u/tree/main/m3u`
     * via the GitHub Contents API, prioritizing Turkish filenames first so even renamed/split
     * playlists (`turkey.m3u`, `tur.m3u`, `turkiye.m3u`, etc.) are automatically ingested.
     */
    private suspend fun fetchFamelackM3uDiscovery(
        includeInternational: Boolean,
        alreadyQueuedUrls: Set<String>
    ): List<Pair<PlaylistSourceSpec, List<Channel>>> = supervisorScope {
        val results = mutableListOf<Pair<PlaylistSourceSpec, List<Channel>>>()
        try {
            val apiJson = fetchUrlWithConditionalCache(
                url = FAMELACK_M3U_CONTENTS_API,
                sourceName = "Famelack M3U GitHub API",
                acceptJson = true
            ) ?: return@supervisorScope emptyList()
            if (!apiJson.trimStart().startsWith("[")) return@supervisorScope emptyList()

            val arr = JSONArray(apiJson)
            val trFiles = mutableListOf<Pair<String, String>>()
            val intlFiles = mutableListOf<Pair<String, String>>()
            val trTokens = listOf("tr", "tur", "turkey", "turkiye", "türkiye")
            val preferredIntl = setOf("all.m3u", "world.m3u", "index.m3u", "de.m3u", "gb.m3u", "uk.m3u", "us.m3u", "az.m3u")

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "")
                val dlUrl = obj.optString("download_url", "")
                if (dlUrl.isBlank() || alreadyQueuedUrls.contains(dlUrl)) continue
                if (!name.endsWith(".m3u", ignoreCase = true) && !name.endsWith(".m3u8", ignoreCase = true)) continue
                if (!UrlSecurityValidator.isSafePlaylistUrl(dlUrl)) continue

                val baseName = name.substringBeforeLast('.').lowercase(Locale.ROOT)
                val isTrFile = trTokens.any { tok ->
                    baseName == tok ||
                        baseName.startsWith("${tok}_") ||
                        baseName.startsWith("${tok}-") ||
                        baseName.endsWith("_$tok") ||
                        baseName.endsWith("-$tok")
                }
                if (isTrFile) {
                    trFiles.add(name to dlUrl)
                } else if (includeInternational && preferredIntl.contains(name.lowercase(Locale.ROOT))) {
                    intlFiles.add(name to dlUrl)
                }
            }

            val targets = buildList {
                trFiles.take(4).forEach { add(Triple(it.first, it.second, false)) }
                if (includeInternational) {
                    intlFiles.take(4).forEach { add(Triple(it.first, it.second, true)) }
                }
            }

            val jobs = targets.map { (fileName, dlUrl, isGlobal) ->
                async {
                    concurrencySemaphore.withPermit {
                        val safeId = fileName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')
                        val spec = PlaylistSourceSpec(
                            name = "Famelack M3U ($fileName)",
                            url = dlUrl,
                            priority = if (isGlobal) 6 else 2,
                            isGlobalPool = isGlobal,
                            reliability = if (isGlobal) 0.85f else 0.90f,
                            sourceId = "famelack_m3u_$safeId"
                        )
                        val parsed = runCatching { fetchAndParseM3uStreaming(spec, includeInternational) }
                            .getOrDefault(emptyList())
                        if (parsed.isNotEmpty()) spec to parsed else null
                    }
                }
            }
            results.addAll(jobs.awaitAll().filterNotNull())
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "Famelack M3U discovery skipped: ${e.message}")
        }
        results
    }

    private suspend fun fetchIptvOrgStreamsJson(
        metadataMap: Map<String, ChannelMetadataEntry>,
        includeInternational: Boolean
    ): Pair<PlaylistSourceSpec, List<Channel>>? {
        val spec = PlaylistSourceSpec(
            name = "iptv-org Streams API",
            url = iptvOrgStreamsUrl,
            priority = 2,
            reliability = 0.90f,
            sourceId = "iptv_org_streams_json"
        )
        val channels = mutableListOf<Channel>()
        try {
            streamUrlReader(spec.url, spec.name) { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return@streamUrlReader
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var chId = ""
                    var feed = ""
                    var title = ""
                    var url = ""
                    var quality = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> chId = safeNextString(reader)
                            "feed" -> feed = safeNextString(reader)
                            "title" -> title = safeNextString(reader)
                            "url" -> url = safeNextString(reader)
                            "quality" -> quality = safeNextString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    val baseId = chId.substringBefore('@').lowercase(Locale.ROOT)
                    val meta = metadataMap[baseId]
                    val isTurkish = baseId.endsWith(".tr") || meta?.country.equals("TR", ignoreCase = true)
                    if (!isTurkish && !includeInternational) continue
                    if (channels.size >= (if (includeInternational) 600 else 250)) continue

                    val upgraded = UrlSecurityValidator.preferHttps(url)
                    if (UrlSecurityValidator.isSafeStreamUrl(upgraded)) {
                        val display = title.ifBlank { meta?.name ?: chId.substringBefore('.') }
                        if (display.isNotBlank()) {
                            channels.add(
                                Channel(
                                    id = chId.substringBefore('@').ifBlank { M3uParser.normalizeKey(display) },
                                    name = display,
                                    groupName = M3uParser.mapGroup("", display, chId),
                                    url = upgraded,
                                    logoUrl = meta?.logoUrl,
                                    isWorking = false,
                                    quality = quality.ifBlank { "HD" },
                                    country = meta?.country ?: if (isTurkish) "TR" else "INT",
                                    language = meta?.language ?: if (isTurkish) "TR" else "EN",
                                    feed = feed.ifBlank { chId.substringAfter('@', "") },
                                    sourceName = spec.name,
                                    streamStatus = ChannelStreamStatus.VERIFYING,
                                    officialWebUrl = meta?.officialWebUrl.orEmpty(),
                                    sourceId = spec.sourceId,
                                    lastUpdated = System.currentTimeMillis(),
                                    verificationStatus = "UNVERIFIED"
                                )
                            )
                        }
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("PlaylistSourceManager", "streams.json parse error: ${e.message}")
        }
        return if (channels.isNotEmpty()) spec to channels else null
    }

    private suspend fun fetchIpStreetTurkishPlaylists(): List<Pair<PlaylistSourceSpec, List<Channel>>> =
        supervisorScope {
            val results = mutableListOf<Pair<PlaylistSourceSpec, List<Channel>>>()
            try {
                val apiJson = fetchUrlWithConditionalCache(
                    url = "https://api.github.com/repos/ipstreet312/freeiptv/contents/ressources/tur",
                    sourceName = "ipstreet312 Directory",
                    acceptJson = true
                )
                val downloadUrls = mutableListOf<String>()
                if (!apiJson.isNullOrBlank() && apiJson.trimStart().startsWith("[")) {
                    val arr = JSONArray(apiJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name", "")
                        val downloadUrl = obj.optString("download_url", "")
                        if (downloadUrl.isNotBlank() &&
                            (name.endsWith(".m3u", ignoreCase = true) ||
                                name.endsWith(".m3u8", ignoreCase = true) ||
                                name.endsWith(".txt", ignoreCase = true))
                        ) {
                            downloadUrls.add(downloadUrl)
                        }
                    }
                }
                if (downloadUrls.isEmpty()) {
                    downloadUrls.addAll(
                        listOf(
                            "https://raw.githubusercontent.com/ipstreet312/freeiptv/master/ressources/tur/tur_1.m3u",
                            "https://raw.githubusercontent.com/ipstreet312/freeiptv/master/ressources/tur/tur.m3u",
                            "https://raw.githubusercontent.com/ipstreet312/freeiptv/master/ressources/tur/playlist_turkey.m3u8"
                        )
                    )
                }
                val jobs = downloadUrls.take(6).mapIndexed { index, dlUrl ->
                    async {
                        concurrencySemaphore.withPermit {
                            val content = fetchUrlWithConditionalCache(dlUrl, "ipstreet312 #$index")
                            if (content != null && content.contains("#EXTINF", ignoreCase = true)) {
                                val srcName = "ipstreet312 #$index"
                                val parsed = M3uParser.parse(content, sourceName = srcName, sourceId = "ipstreet312_$index")
                                if (parsed.isNotEmpty()) {
                                    PlaylistSourceSpec(srcName, dlUrl, priority = 5, reliability = 0.78f, sourceId = "ipstreet312_$index") to parsed
                                } else null
                            } else null
                        }
                    }
                }
                results.addAll(jobs.awaitAll().filterNotNull())
            } catch (e: Exception) {
                Log.w("PlaylistSourceManager", "ipstreet312 skipped: ${e.message}")
            }
            results
        }

    private fun isAcceptedGlobalChannel(ch: Channel, includeAllInternational: Boolean): Boolean {
        if (includeAllInternational) return true
        val trustedGlobalKeywords = listOf(
            "turk", "türk", "trt", "euronews", "france 24", "dw ", "deutsche welle",
            "al jazeera", "bbc", "cnn", "sky news", "nasa", "red bull", "bloomberg",
            "national geographic", "discovery", "cartoon"
        )
        val n = ch.name.lowercase(Locale.ROOT)
        val id = ch.id.lowercase(Locale.ROOT)
        return id.endsWith(".tr") ||
            ch.country.equals("TR", ignoreCase = true) ||
            trustedGlobalKeywords.any { kw -> n.contains(kw) }
    }

    private fun normalizeGlobalPoolChannels(channels: List<Channel>): List<Channel> {
        return channels.map { ch ->
            if (ch.id.endsWith(".tr", ignoreCase = true) || ch.country.equals("TR", ignoreCase = true)) {
                ch
            } else {
                val preservedGroup = if (ch.groupName.isBlank() || ch.groupName == "Genel") "Dünya" else ch.groupName
                ch.copy(groupName = preservedGroup, country = ch.country.ifBlank { "INT" })
            }
        }
    }

    private suspend fun fetchAndParseM3uStreaming(
        spec: PlaylistSourceSpec,
        includeInternational: Boolean
    ): List<Channel> {
        if (!UrlSecurityValidator.isSafePlaylistUrl(spec.url)) return emptyList()
        val maxItems = when {
            spec.isGlobalPool && includeInternational -> 350
            spec.isGlobalPool -> 60
            else -> 4000
        }
        val predicate: ((Channel) -> Boolean)? = if (spec.isGlobalPool) {
            { ch -> isAcceptedGlobalChannel(ch, includeInternational) }
        } else {
            null
        }
        fun parseInput(stream: java.io.InputStream): List<Channel> {
            val raw = M3uParser.parseStream(
                inputStream = stream,
                sourceName = spec.name,
                sourceId = spec.sourceId,
                maxChannels = maxItems,
                filterPredicate = predicate
            )
            return if (spec.isGlobalPool) normalizeGlobalPoolChannels(raw) else raw
        }

        return try {
            val cached = sourceCacheDao?.getByUrl(spec.url)
            val diskFile = bodyCacheDir?.let { File(it, "${sha256Short(spec.url)}.m3u") }
            for (attempt in 0..1) {
                val builder = Request.Builder()
                    .url(spec.url)
                    .header("User-Agent", "NisanTV/3.0 (Android; IPTV)")
                if (diskFile?.exists() == true) {
                    cached?.etag?.takeIf { it.isNotBlank() }?.let { builder.header("If-None-Match", it) }
                    cached?.lastModified?.takeIf { it.isNotBlank() }?.let { builder.header("If-Modified-Since", it) }
                }

                var shouldRetry429DelayMs: Long? = null
                val parsed = okHttpClient.newCall(builder.build()).execute().use { response ->
                    val code = response.code
                    if (code == 304 && diskFile?.exists() == true) {
                        cached?.let {
                            sourceCacheDao?.upsert(
                                it.copy(
                                    lastFetchedAt = System.currentTimeMillis(),
                                    lastStatusCode = 304,
                                    isHealthy = true,
                                    lastError = ""
                                )
                            )
                        }
                        return diskFile.inputStream().buffered().use { parseInput(it) }
                    }
                    if (code == 429 && attempt == 0) {
                        val retrySec = response.header("Retry-After")?.trim()?.toLongOrNull()
                        if (retrySec != null && retrySec in 0L..5L) {
                            shouldRetry429DelayMs = retrySec * 1000L
                            return@use null
                        }
                    }
                    if (!response.isSuccessful) {
                        sourceCacheDao?.upsert(
                            SourceCacheEntity(
                                url = spec.url,
                                sourceName = spec.name,
                                etag = cached?.etag,
                                lastModified = cached?.lastModified,
                                lastFetchedAt = System.currentTimeMillis(),
                                lastStatusCode = code,
                                isHealthy = false,
                                lastError = if (code == 429) "HTTP 429 (Hız sınırı)" else "HTTP $code"
                            )
                        )
                        return if (diskFile?.exists() == true) {
                            diskFile.inputStream().buffered().use { parseInput(it) }
                        } else {
                            emptyList()
                        }
                    }

                    val bodyStream = response.body?.byteStream() ?: return emptyList()
                    val channels = if (diskFile != null) {
                        val tmpFile = File(diskFile.parentFile, "${diskFile.name}.tmp")
                        var written = 0L
                        tmpFile.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = bodyStream.read(buf)
                                if (read <= 0) break
                                written += read
                                if (written > MAX_RESPONSE_BYTES) break
                                out.write(buf, 0, read)
                            }
                        }
                        if (written > 0L && written <= MAX_RESPONSE_BYTES) {
                            if (diskFile.exists()) diskFile.delete()
                            tmpFile.renameTo(diskFile)
                            diskFile.inputStream().buffered().use { parseInput(it) }
                        } else {
                            tmpFile.delete()
                            emptyList()
                        }
                    } else {
                        bodyStream.use { parseInput(it) }
                    }

                    sourceCacheDao?.upsert(
                        SourceCacheEntity(
                            url = spec.url,
                            sourceName = spec.name,
                            etag = response.header("ETag"),
                            lastModified = response.header("Last-Modified"),
                            lastFetchedAt = System.currentTimeMillis(),
                            lastStatusCode = code,
                            itemCount = channels.size,
                            contentHash = "${channels.size}",
                            isHealthy = true,
                            lastError = ""
                        )
                    )
                    channels
                }
                if (shouldRetry429DelayMs != null) {
                    if (shouldRetry429DelayMs!! > 0L) {
                        kotlinx.coroutines.delay(shouldRetry429DelayMs!!)
                    }
                    continue
                }
                return parsed ?: emptyList()
            }
            emptyList()
        } catch (e: Exception) {
            sourceCacheDao?.upsert(
                SourceCacheEntity(
                    url = spec.url,
                    sourceName = spec.name,
                    lastFetchedAt = System.currentTimeMillis(),
                    lastStatusCode = 0,
                    isHealthy = false,
                    lastError = e.message ?: "Bağlantı hatası"
                )
            )
            Log.w("PlaylistSourceManager", "Streaming M3U fetch failed for ${spec.url}: ${e.message}")
            emptyList()
        }
    }

    private suspend fun streamUrlReader(url: String, sourceName: String, block: (JsonReader) -> Unit) {
        if (!UrlSecurityValidator.isSafePlaylistUrl(url)) return
        val dir = bodyCacheDir
        if (dir == null) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "NisanTV/3.0 (Android; IPTV)")
                .header("Accept", "application/json")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val stream = resp.body?.byteStream() ?: return
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.isLenient = true
                    block(reader)
                }
            }
            return
        }

        val cacheFile = File(dir, "${sha256Short(url)}.json")
        val now = System.currentTimeMillis()
        val cached = sourceCacheDao?.getByUrl(url)
        val freshnessWindowMs = 2L * 3600_000L

        if (!hasCustomClient &&
            cacheFile.exists() &&
            cacheFile.length() > 16L &&
            cached != null &&
            (now - cached.lastFetchedAt) < freshnessWindowMs
        ) {
            cacheFile.inputStream().use { stream ->
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.isLenient = true
                    block(reader)
                }
            }
            return
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "NisanTV/3.0 (Android; IPTV)")
            .header("Accept", "application/json")
        if (cacheFile.exists()) {
            cached?.etag?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("If-None-Match", it) }
            cached?.lastModified?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("If-Modified-Since", it) }
        }

        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            if (code == 304 && cacheFile.exists()) {
                cached?.let {
                    sourceCacheDao?.upsert(
                        it.copy(lastFetchedAt = now, lastStatusCode = 304, isHealthy = true, lastError = "")
                    )
                }
                cacheFile.inputStream().use { stream ->
                    JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                        reader.isLenient = true
                        block(reader)
                    }
                }
                return
            }
            if (!resp.isSuccessful) {
                sourceCacheDao?.upsert(
                    SourceCacheEntity(
                        url = url,
                        sourceName = sourceName,
                        etag = cached?.etag,
                        lastModified = cached?.lastModified,
                        lastFetchedAt = now,
                        lastStatusCode = code,
                        itemCount = cached?.itemCount ?: 0,
                        isHealthy = false,
                        lastError = "HTTP $code"
                    )
                )
                if (cacheFile.exists()) {
                    cacheFile.inputStream().use { stream ->
                        JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                            reader.isLenient = true
                            block(reader)
                        }
                    }
                }
                return
            }

            val stream = resp.body?.byteStream() ?: return
            val tmpFile = File(dir, "${sha256Short(url)}.tmp")
            var written = 0L
            tmpFile.outputStream().use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    written += read
                    if (written > MAX_RESPONSE_BYTES * 2L) break
                    out.write(buf, 0, read)
                }
            }
            if (written > 16L) {
                if (cacheFile.exists()) cacheFile.delete()
                tmpFile.renameTo(cacheFile)
                sourceCacheDao?.upsert(
                    SourceCacheEntity(
                        url = url,
                        sourceName = sourceName,
                        etag = resp.header("ETag"),
                        lastModified = resp.header("Last-Modified"),
                        lastFetchedAt = now,
                        lastStatusCode = code,
                        itemCount = (written / 1024L).toInt(),
                        contentHash = written.toString(),
                        isHealthy = true,
                        lastError = ""
                    )
                )
                cacheFile.inputStream().use { fileIn ->
                    JsonReader(InputStreamReader(fileIn, Charsets.UTF_8)).use { reader ->
                        reader.isLenient = true
                        block(reader)
                    }
                }
            } else {
                tmpFile.delete()
            }
        }
    }

    suspend fun fetchUrlWithConditionalCache(
        url: String,
        sourceName: String = "Remote",
        acceptJson: Boolean = false
    ): String? {
        if (!UrlSecurityValidator.isSafePlaylistUrl(url)) return null
        return try {
            val cached = sourceCacheDao?.getByUrl(url)
            for (attempt in 0..1) {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "NisanTV/3.0 (Android; IPTV)")
                if (acceptJson) {
                    builder.header("Accept", "application/json")
                }
                if (!cached?.etag.isNullOrBlank()) {
                    builder.header("If-None-Match", cached!!.etag!!)
                }
                if (!cached?.lastModified.isNullOrBlank()) {
                    builder.header("If-Modified-Since", cached!!.lastModified!!)
                }

                var shouldRetry429DelayMs: Long? = null
                val result = okHttpClient.newCall(builder.build()).execute().use { response ->
                    val code = response.code
                    if (code == 304) {
                        cached?.let {
                            sourceCacheDao?.upsert(
                                it.copy(
                                    lastFetchedAt = System.currentTimeMillis(),
                                    lastStatusCode = 304,
                                    isHealthy = true,
                                    lastError = ""
                                )
                            )
                        }
                        return readCachedBody(url)
                    }
                    if (code == 429 && attempt == 0) {
                        val retrySec = response.header("Retry-After")?.trim()?.toLongOrNull()
                        if (retrySec != null && retrySec in 0L..5L) {
                            shouldRetry429DelayMs = retrySec * 1000L
                            return@use null
                        }
                    }
                    if (!response.isSuccessful) {
                        sourceCacheDao?.upsert(
                            SourceCacheEntity(
                                url = url,
                                sourceName = sourceName,
                                etag = cached?.etag,
                                lastModified = cached?.lastModified,
                                lastFetchedAt = System.currentTimeMillis(),
                                lastStatusCode = code,
                                isHealthy = false,
                                lastError = if (code == 429) "HTTP 429 (Hız sınırı)" else "HTTP $code"
                            )
                        )
                        return null
                    }

                    val contentLength = response.body?.contentLength() ?: -1L
                    if (contentLength > MAX_STRING_BODY_BYTES) {
                        return null
                    }

                    val stream = response.body?.byteStream() ?: return null
                    val text = readUtf8Bounded(stream, MAX_STRING_BODY_BYTES) ?: return null

                    writeCachedBody(url, text)
                    sourceCacheDao?.upsert(
                        SourceCacheEntity(
                            url = url,
                            sourceName = sourceName,
                            etag = response.header("ETag"),
                            lastModified = response.header("Last-Modified"),
                            lastFetchedAt = System.currentTimeMillis(),
                            lastStatusCode = code,
                            itemCount = text.lines().count { it.startsWith("#EXTINF") },
                            contentHash = sha256Short(text),
                            isHealthy = true,
                            lastError = ""
                        )
                    )
                    text
                }
                if (shouldRetry429DelayMs != null) {
                    if (shouldRetry429DelayMs!! > 0L) {
                        kotlinx.coroutines.delay(shouldRetry429DelayMs!!)
                    }
                    continue
                }
                return result
            }
            null
        } catch (e: Exception) {
            sourceCacheDao?.upsert(
                SourceCacheEntity(
                    url = url,
                    sourceName = sourceName,
                    lastFetchedAt = System.currentTimeMillis(),
                    lastStatusCode = 0,
                    isHealthy = false,
                    lastError = e.message ?: "Bağlantı hatası"
                )
            )
            Log.w("PlaylistSourceManager", "Failed to fetch $url: ${e.message}")
            null
        }
    }

    private fun readUtf8Bounded(stream: java.io.InputStream, maxBytes: Int): String? {
        val baos = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        stream.use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                baos.write(buf, 0, read)
            }
        }
        return baos.toString("UTF-8")
    }

    private fun readStringArrayJoined(reader: JsonReader): String {
        return when (reader.peek()) {
            JsonToken.BEGIN_ARRAY -> {
                val items = mutableListOf<String>()
                reader.beginArray()
                while (reader.hasNext()) {
                    val v = safeNextString(reader)
                    if (v.isNotBlank()) items.add(v)
                }
                reader.endArray()
                items.joinToString(",")
            }
            JsonToken.STRING -> reader.nextString()
            else -> {
                reader.skipValue()
                ""
            }
        }
    }

    private fun safeNextString(reader: JsonReader): String {
        return when (reader.peek()) {
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> reader.nextString()
            JsonToken.NULL -> {
                reader.nextNull()
                ""
            }
            else -> {
                reader.skipValue()
                ""
            }
        }
    }

    private fun safeNextBoolean(reader: JsonReader): Boolean {
        return when (reader.peek()) {
            JsonToken.BOOLEAN -> reader.nextBoolean()
            else -> {
                reader.skipValue()
                false
            }
        }
    }

    private fun readCachedBody(url: String): String? {
        memoryBodyCache[url]?.let { return it }
        val file = bodyCacheDir?.let { File(it, "${sha256Short(url)}.txt") } ?: return null
        if (!file.exists()) return null
        if (file.length() > MAX_STRING_BODY_BYTES) {
            try { file.delete() } catch (_: Exception) {}
            return null
        }
        return try {
            file.readText(Charsets.UTF_8).also {
                if (it.length <= 512 * 1024) memoryBodyCache[url] = it
            }
        } catch (_: OutOfMemoryError) {
            try { file.delete() } catch (_: Exception) {}
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCachedBody(url: String, text: String) {
        if (text.length > MAX_STRING_BODY_BYTES) return
        if (text.length <= 512 * 1024) {
            memoryBodyCache[url] = text
        }
        val dir = bodyCacheDir ?: return
        try {
            File(dir, "${sha256Short(url)}.txt").writeText(text, Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun isOnline(): Boolean {
        val ctx = appContext ?: return true
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    private fun sha256Short(text: String): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            digest.take(8).joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            text.hashCode().toString()
        }
    }
}
