package com.example.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class ChannelRepository(
    private val context: Context,
    private val channelDao: ChannelDao,
    private val epgDao: EpgDao,
    private val streamHealthDao: StreamHealthDao = AppDatabase.getDatabase(context).streamHealthDao(),
    private val sourceCacheDao: SourceCacheDao = AppDatabase.getDatabase(context).sourceCacheDao(),
    sourceManager: PlaylistSourceManager? = null,
    epgFetcher: EpgFetcher? = null,
    private val v2CatalogDao: V2CatalogDao? = AppDatabase.getDatabase(context).v2CatalogDao(),
    private val v2TelemetryDao: V2TelemetryDao? = AppDatabase.getDatabase(context).v2TelemetryDao(),
    private val logoRegistryDao: LogoRegistryDao? = AppDatabase.getDatabase(context).logoRegistryDao(),
    smartLogoResolver: SmartLogoResolver? = null,
    private val v3SyncDao: V3SyncDao? = AppDatabase.getDatabase(context).v3SyncDao()
) {

    private val lazySourceManager: PlaylistSourceManager by lazy {
        sourceManager ?: PlaylistSourceManager(
            context = context,
            sourceCacheDao = sourceCacheDao,
            streamHealthDao = streamHealthDao,
            v2CatalogDao = v2CatalogDao,
            v3SyncDao = v3SyncDao
        )
    }

    private val lazyEpgFetcher: EpgFetcher by lazy {
        epgFetcher ?: EpgFetcher(sourceCacheDao = sourceCacheDao)
    }

    val logoResolver: SmartLogoResolver by lazy {
        smartLogoResolver ?: SmartLogoResolver(
            context = context,
            logoRegistryDao = logoRegistryDao,
            sourceCacheDao = sourceCacheDao,
            v2CatalogDao = v2CatalogDao
        )
    }

    val prefetchEngine: StreamPrefetchEngine by lazy {
        StreamPrefetchEngine(
            context = context.applicationContext,
            channelDao = channelDao,
            streamHealthDao = streamHealthDao,
            v3SyncDao = v3SyncDao
        )
    }

    val allChannels: Flow<List<Channel>> = channelDao.getAllChannels()
    val favoriteChannels: Flow<List<Channel>> = channelDao.getFavoriteChannels()
    val allStreamHealth: Flow<List<StreamHealthEntity>> = streamHealthDao.observeAllHealth()
    val streamHealthMap: Flow<Map<String, StreamHealthEntity>> = prefetchEngine.healthMapFlow
    val allSourceCaches: Flow<List<SourceCacheEntity>> = sourceCacheDao.observeAllCaches()
    val sourceRegistry: Flow<List<SourceRegistryEntity>>? = v2CatalogDao?.observeSourceRegistry()
    val recentSessions: Flow<List<PlaybackSessionEntity>>? = v2TelemetryDao?.observeRecentSessions()
    val recentErrors: Flow<List<PlaybackErrorEntity>>? = v2TelemetryDao?.observeRecentErrors()
    val deviceProfile: Flow<DeviceProfileEntity?>? = v2TelemetryDao?.observeDeviceProfile()
    val syncHistory: Flow<List<SourceSyncHistoryEntity>>? = v3SyncDao?.observeSyncHistory()
    val regionalAvailability: Flow<List<RegionalAvailabilityEntity>>? = v3SyncDao?.observeRegionalAvailability()
    val recentPlaybackTests: Flow<List<StreamPlaybackTestEntity>>? = v3SyncDao?.observeRecentPlaybackTests()
    val ambiguousAliases: Flow<List<ChannelAliasEntity>>? = v2CatalogDao?.observeAmbiguousAliases()

    suspend fun ensureInitialSeed(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val existingList = channelDao.getAllChannelsSync()
            val curated = EnrichedChannelsData.ENRICHED_CHANNELS
            val existingFavIds = try {
                (existingList.filter { it.isFavorite }.map { it.id } +
                    (v2CatalogDao?.getAllFavoritesSync()?.map { it.channelId } ?: emptyList())).toSet()
            } catch (_: Exception) {
                existingList.filter { it.isFavorite }.map { it.id }.toSet()
            }

            var catalogMutated = false
            if (existingList.size < 10) {
                val seeded = curated.map { ch ->
                    val isFav = existingFavIds.contains(ch.id) || ch.isFavorite
                    ch.copy(
                        isFavorite = isFav,
                        isWorking = false,
                        streamStatus = ChannelStreamStatus.VERIFYING,
                        verificationStatus = "UNVERIFIED"
                    )
                }
                channelDao.replaceCatalogSafely(seeded)
                catalogMutated = true
            } else {
                val existingById = existingList.associateBy { it.id }
                val toUpsert = mutableListOf<Channel>()
                for (seedCh in curated) {
                    val existing = existingById[seedCh.id]
                    if (existing == null) {
                        toUpsert.add(
                            seedCh.copy(
                                isFavorite = existingFavIds.contains(seedCh.id) || seedCh.isFavorite,
                                isWorking = false,
                                streamStatus = ChannelStreamStatus.VERIFYING,
                                verificationStatus = "UNVERIFIED"
                            )
                        )
                    } else {
                        val hasBrokenLogo = existing.logoUrl.isNullOrBlank() ||
                            existing.logoUrl.endsWith(".svg", ignoreCase = true) ||
                            (existing.logoUrl.contains("upload.wikimedia.org", ignoreCase = true) &&
                                !seedCh.logoUrl.isNullOrBlank() &&
                                seedCh.logoUrl != existing.logoUrl)
                        val hasDeadNowTvUrl = seedCh.id == "nowtv.tr" &&
                            (existing.url.contains("uycyyzyh.rocketcdn.com", ignoreCase = true) ||
                                existing.url.contains("nowtv-live.ercdn.net", ignoreCase = true) ||
                                !existing.backupUrls.contains("nowtv-live-ad.ercdn.net") ||
                                !existing.backupUrls.contains("nowtv_720p.m3u8"))
                        val missingWebUrl = existing.officialWebUrl.isBlank() && seedCh.officialWebUrl.isNotBlank()

                        if (hasBrokenLogo || hasDeadNowTvUrl || missingWebUrl) {
                            toUpsert.add(
                                existing.copy(
                                    url = if (hasDeadNowTvUrl) seedCh.url else existing.url,
                                    backupUrls = if (hasDeadNowTvUrl) seedCh.backupUrls else existing.backupUrls,
                                    logoUrl = if (hasBrokenLogo) seedCh.logoUrl else existing.logoUrl,
                                    officialWebUrl = if (missingWebUrl) seedCh.officialWebUrl else existing.officialWebUrl,
                                    streamStatus = if (hasDeadNowTvUrl) ChannelStreamStatus.VERIFYING else existing.streamStatus,
                                    isWorking = if (hasDeadNowTvUrl) false else existing.isWorking
                                )
                            )
                        }
                    }
                }
                if (toUpsert.isNotEmpty()) {
                    channelDao.insertChannels(toUpsert)
                    catalogMutated = true
                }
            }

            // Organically enrich initial catalog from bundled Famelack TR snapshot (assets/famelack_tr.json)
            try {
                val bundledFamelack = context.assets.open("famelack_tr.json").use { stream ->
                    lazySourceManager.parseBundledFamelackTrJson(stream)
                }
                if (bundledFamelack.isNotEmpty()) {
                    val currentList = channelDao.getAllChannelsSync()
                    val byNormKey = currentList.associateBy { M3uParser.normalizeKey(it.name) }.toMutableMap()
                    val byId = currentList.associateBy { it.id.lowercase() }.toMutableMap()
                    val famelackUpdates = mutableListOf<Channel>()
                    var nextNum = (currentList.maxOfOrNull { it.channelNumber } ?: 700) + 1

                    for (fCh in bundledFamelack) {
                        val normKey = M3uParser.normalizeKey(fCh.name)
                        val match = byId[fCh.id.lowercase()] ?: byNormKey[normKey]
                        val fUrls = fCh.getAllStreamUrls()
                        if (match != null) {
                            val existingUrls = match.getAllStreamUrls()
                            val existingCanon = existingUrls.map { UrlSecurityValidator.canonicalizeStreamUrl(it) }.toHashSet()
                            val newExtras = fUrls.filter {
                                UrlSecurityValidator.isSafeStreamUrl(it) &&
                                    existingCanon.add(UrlSecurityValidator.canonicalizeStreamUrl(it))
                            }
                            if (newExtras.isNotEmpty()) {
                                val combined = (existingUrls + newExtras).distinct()
                                val updated = match.copy(
                                    url = combined.first(),
                                    backupUrls = if (combined.size > 1) combined.drop(1).joinToString("|") else ""
                                )
                                famelackUpdates.add(updated)
                                byNormKey[normKey] = updated
                                byId[updated.id.lowercase()] = updated
                            }
                        } else if (fUrls.isNotEmpty()) {
                            val added = fCh.copy(
                                channelNumber = nextNum++,
                                isFavorite = existingFavIds.contains(fCh.id)
                            )
                            famelackUpdates.add(added)
                            byNormKey[normKey] = added
                            byId[added.id.lowercase()] = added
                        }
                    }
                    if (famelackUpdates.isNotEmpty()) {
                        channelDao.insertChannels(famelackUpdates)
                        catalogMutated = true
                    }
                }
            } catch (e: Exception) {
                Log.w("ChannelRepository", "Bundled famelack_tr.json skipped: ${e.message}")
            }

            val needsMetadataIndex = catalogMutated || run {
                val firstId = existingList.firstOrNull()?.id ?: return@run true
                v2CatalogDao?.getAllCandidatesForChannel(firstId).isNullOrEmpty()
            }
            if (needsMetadataIndex) {
                val currentCatalog = channelDao.getAllChannelsSync()
                syncV2CatalogMetadata(currentCatalog)
                v3SyncDao?.upsertChannelSources(
                    currentCatalog.map { ch ->
                        ChannelSourceEntity(
                            id = "${ch.id}::${ch.sourceId.ifBlank { "built_in" }}",
                            channelId = ch.id,
                            sourceId = ch.sourceId.ifBlank { "built_in" },
                            sourceName = ch.sourceName.ifBlank { "Yerleşik" },
                            externalChannelId = ch.id,
                            feed = ch.feed,
                            lastUpdated = System.currentTimeMillis(),
                            verificationStatus = ch.verificationStatus
                        )
                    }
                )
            }
            logoResolver.warmMemoryCacheFromDb()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("ChannelRepository", "Initial seed error", e)
            Result.failure(e)
        }
    }

    suspend fun syncSmartLogos(includeInternational: Boolean, forceRefresh: Boolean = false) {
        withContext(Dispatchers.IO) {
            try {
                val channels = channelDao.getAllChannels().first()
                logoResolver.syncAndVerifyChannelLogos(
                    channels = channels,
                    includeInternational = includeInternational,
                    forceRefresh = forceRefresh
                )
            } catch (_: Exception) {
            }
        }
    }

    suspend fun recordLogoUiOutcome(channelId: String, url: String, succeeded: Boolean) {
        logoResolver.recordUiVerificationResult(channelId, url, succeeded)
    }

    fun getCatalogSourceSpecs(includeInternational: Boolean = true): List<PlaylistSourceSpec> =
        lazySourceManager.getCatalogSourceSpecs(includeInternational = includeInternational)

    suspend fun importLocalM3uContent(sourceName: String, content: String): Int =
        withContext(Dispatchers.IO) {
            val cleanName = sourceName.trim().ifBlank { "Yerel M3U" }
            val safeId = "local_${cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24)}"
            val parsed = M3uParser.parse(content, sourceName = cleanName, sourceId = safeId)
                .filter { UrlSecurityValidator.isSafeStreamUrl(it.url) }
            if (parsed.isEmpty()) return@withContext 0
            val existing = channelDao.getAllChannels().first()
            val maxNum = existing.maxOfOrNull { it.channelNumber } ?: 0
            val existingById = existing.associateBy { it.id }
            val toInsert = parsed.mapIndexed { idx, ch ->
                val prev = existingById[ch.id]
                if (prev != null) {
                    val backups = (prev.getAllStreamUrls() + ch.getAllStreamUrls()).distinct()
                    prev.copy(
                        url = backups.first(),
                        backupUrls = if (backups.size > 1) backups.drop(1).joinToString("|") else ""
                    )
                } else {
                    ch.copy(channelNumber = maxNum + idx + 1, isWorking = true)
                }
            }
            channelDao.insertChannels(toInsert)
            toInsert.size
        }

    suspend fun syncLivePlaylists(
        includeInternational: Boolean = false,
        customM3uUrl: String = "",
        customM3uSources: List<PlaylistSourceSpec> = emptyList(),
        disabledSourceIds: Set<String> = emptySet()
    ): Result<MergedPlaylistResult> =
        withContext(Dispatchers.IO) {
            try {
                val existingList = channelDao.getAllChannels().first()
                val existingFavorites = try {
                    (existingList.filter { it.isFavorite }.map { it.id } +
                        (v2CatalogDao?.getAllFavoritesSync()?.map { it.channelId } ?: emptyList())).toSet()
                } catch (_: Exception) {
                    existingList.filter { it.isFavorite }.map { it.id }.toSet()
                }
                val existingNumbersById = existingList.associate { it.id to it.channelNumber }

                val mergedResult = lazySourceManager.fetchAndMergeAllSources(
                    existingFavorites = existingFavorites,
                    includeInternational = includeInternational,
                    customM3uUrl = customM3uUrl,
                    customM3uSources = customM3uSources,
                    disabledSourceIds = disabledSourceIds
                )

                mergedResult.syncHistoryEntries.forEach { entry ->
                    try {
                        v3SyncDao?.insertSyncHistory(entry)
                    } catch (_: Exception) {
                    }
                }

                // Safe catalog rollback guarantee: never wipe working DB if all remote sources failed or yielded too few items
                if (mergedResult.activeSourceCount == 0 && channelDao.getCount() >= 10) {
                    return@withContext Result.failure(
                        java.io.IOException("Uzak kaynaklara ulaşılamadı, mevcut katalog korundu")
                    )
                }

                if (mergedResult.channels.size >= 10) {
                    val numberPreservedChannels = mergedResult.channels.map { ch ->
                        val prevNum = existingNumbersById[ch.id]
                        if (prevNum != null && prevNum > 0) ch.copy(channelNumber = prevNum) else ch
                    }
                    channelDao.replaceCatalogSafely(numberPreservedChannels)
                    syncV2CatalogMetadata(numberPreservedChannels)
                    if (mergedResult.aliases.isNotEmpty()) {
                        v2CatalogDao?.upsertAliases(mergedResult.aliases)
                    }
                    if (mergedResult.channelSources.isNotEmpty()) {
                        v3SyncDao?.upsertChannelSources(mergedResult.channelSources)
                    }
                    if (mergedResult.regionalEntries.isNotEmpty()) {
                        v3SyncDao?.upsertRegionalAvailability(mergedResult.regionalEntries)
                    }

                    // Honest EPG: only persist real XMLTV programs (NEVER fabricate fake titles)
                    val epgPrograms = try {
                        lazyEpgFetcher.fetchAndMergeEpg(numberPreservedChannels)
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (epgPrograms.isNotEmpty()) {
                        epgDao.deleteAllPrograms()
                        epgDao.insertPrograms(epgPrograms)
                    }
                }
                Result.success(mergedResult)
            } catch (e: Exception) {
                Log.e("ChannelRepository", "Live playlist sync failed, keeping healthy catalog", e)
                Result.failure(e)
            }
        }

    /**
     * Background delta sync used by WorkManager (default 12h interval).
     */
    suspend fun runIncrementalNexusSync(includeInternational: Boolean = false): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                val lastSyncedGen = v3SyncDao?.getSyncHistorySync()
                    ?.firstOrNull { it.succeeded && it.generatedAt.isNotBlank() }
                    ?.generatedAt
                val (newGen, deltaChannels) = lazySourceManager.fetchIncrementalNexusChanges(lastSyncedGen)
                if (deltaChannels.isEmpty()) {
                    return@withContext Result.success(0)
                }
                val existing = channelDao.getAllChannelsSync()
                val existingFavs = existing.filter { it.isFavorite }.map { it.id }.toSet()
                val healthMap = streamHealthDao.getAllSync().associateBy { it.url }
                val regionalMap = v3SyncDao?.getAllRegionalAvailabilitySync()?.associateBy { it.channelId } ?: emptyMap()

                val mergeReport = ChannelIdentityEngine.mergeAuthorizedCatalogWithReport(
                    curated = existing,
                    fetched = listOf(deltaChannels),
                    healthByUrl = healthMap,
                    existingFavorites = existingFavs,
                    includeInternational = includeInternational,
                    regionalMap = regionalMap
                )
                if (mergeReport.channels.size >= existing.size) {
                    channelDao.insertChannels(mergeReport.channels)
                    syncV2CatalogMetadata(mergeReport.channels)
                    if (mergeReport.channelSources.isNotEmpty()) {
                        v3SyncDao?.upsertChannelSources(mergeReport.channelSources)
                    }
                    v3SyncDao?.insertSyncHistory(
                        SourceSyncHistoryEntity(
                            sourceId = "iptv_nexus_delta",
                            sourceName = "IPTV Nexus Artımlı Eşitleme",
                            generatedAt = newGen,
                            syncedAt = System.currentTimeMillis(),
                            channelsTotal = mergeReport.channels.size,
                            newlyDiscovered = (mergeReport.channels.size - existing.size).coerceAtLeast(0),
                            updatedCount = deltaChannels.size,
                            httpStatus = 200,
                            succeeded = true,
                            lastUpdated = System.currentTimeMillis()
                        )
                    )
                }
                Result.success(deltaChannels.size)
            } catch (e: Exception) {
                v3SyncDao?.insertSyncHistory(
                    SourceSyncHistoryEntity(
                        sourceId = "iptv_nexus_delta",
                        sourceName = "IPTV Nexus Artımlı Eşitleme",
                        syncedAt = System.currentTimeMillis(),
                        succeeded = false,
                        errorMessage = e.message ?: "Eşitleme hatası",
                        lastUpdated = System.currentTimeMillis()
                    )
                )
                Result.failure(e)
            }
        }

    /**
     * Removes a source cleanly while preserving channels still backed by other sources,
     * user favorites, or watch history.
     */
    suspend fun removeSourceSafely(sourceId: String) = withContext(Dispatchers.IO) {
        val affectedLinks = v3SyncDao?.getChannelsForSource(sourceId) ?: emptyList()
        v3SyncDao?.deleteChannelSourcesBySource(sourceId)
        v2CatalogDao?.deleteCandidatesBySourceId(sourceId)

        val favorites = (channelDao.getFavoriteChannels().first().map { it.id } +
            (v2CatalogDao?.getAllFavoritesSync()?.map { it.channelId } ?: emptyList())).toSet()
        val historyIds = (v2CatalogDao?.getAllWatchHistorySync()?.map { it.channelId } ?: emptyList()).toSet()

        for (link in affectedLinks) {
            val ch = channelDao.getChannelById(link.channelId) ?: continue
            val remainingSources = v3SyncDao?.getSourcesForChannel(link.channelId) ?: emptyList()
            val remainingCandidates = v2CatalogDao?.getAllCandidatesForChannel(link.channelId) ?: emptyList()
            val isProtectedUserData = favorites.contains(ch.id) || historyIds.contains(ch.id)

            if (remainingSources.isEmpty() && remainingCandidates.isEmpty() && !isProtectedUserData) {
                channelDao.deleteChannelById(ch.id)
            } else if (remainingCandidates.isEmpty()) {
                val fallbackStatus = if (ch.officialWebUrl.isNotBlank()) {
                    ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                } else {
                    ChannelStreamStatus.NO_STREAM
                }
                channelDao.updateRankedUrlsAndStatus(
                    channelId = ch.id,
                    primaryUrl = "",
                    backupUrls = "",
                    score = 0f,
                    isWorking = false,
                    streamStatus = fallbackStatus,
                    verificationStatus = "VERIFIED",
                    lastUpdated = System.currentTimeMillis()
                )
            } else {
                val newPrimary = remainingCandidates.first().candidateUrl
                val newBackups = remainingCandidates.drop(1).joinToString("|") { it.candidateUrl }
                channelDao.updateRankedUrlsAndStatus(
                    channelId = ch.id,
                    primaryUrl = newPrimary,
                    backupUrls = newBackups,
                    score = ch.qualityScore,
                    isWorking = ch.isWorking,
                    streamStatus = ch.streamStatus,
                    verificationStatus = ch.verificationStatus,
                    lastUpdated = System.currentTimeMillis()
                )
            }
        }
    }

    suspend fun searchRemoteChannels(query: String): List<NexusSearchHit> =
        lazySourceManager.searchRemoteNexus(query)

    suspend fun importRemoteChannel(channelId: String): Channel? = withContext(Dispatchers.IO) {
        val existing = channelDao.getChannelById(channelId)
        if (existing != null) return@withContext existing

        val fetched = lazySourceManager.fetchRemoteChannelDetail(channelId) ?: return@withContext null
        val maxNum = channelDao.getAllChannelsSync().maxOfOrNull { it.channelNumber } ?: 700
        val toSave = fetched.copy(channelNumber = maxNum + 1)
        channelDao.upsertChannel(toSave)
        syncV2CatalogMetadata(listOf(toSave))
        v3SyncDao?.upsertChannelSources(
            listOf(
                ChannelSourceEntity(
                    id = "${toSave.id}::${toSave.sourceId}",
                    channelId = toSave.id,
                    sourceId = toSave.sourceId,
                    sourceName = toSave.sourceName,
                    externalChannelId = toSave.id,
                    feed = toSave.feed,
                    lastUpdated = System.currentTimeMillis(),
                    verificationStatus = toSave.verificationStatus
                )
            )
        )
        toSave
    }

    suspend fun refreshPlaylist(force: Boolean = false, includeInternational: Boolean = false): Result<Unit> =
        withContext(Dispatchers.IO) {
            ensureInitialSeed()
            if (force) {
                syncLivePlaylists(includeInternational)
            }
            Result.success(Unit)
        }

    suspend fun refreshEpg(channelsList: List<Channel>? = null): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val channels = channelsList ?: channelDao.getAllChannels().first()
            val programs = lazyEpgFetcher.fetchAndMergeEpg(channels)
            if (programs.isNotEmpty()) {
                epgDao.deleteAllPrograms()
                epgDao.insertPrograms(programs)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("ChannelRepository", "EPG refresh error", e)
            Result.success(Unit)
        }
    }

    suspend fun getPagedChannels(
        includeInternational: Boolean,
        includeVod: Boolean,
        hideDead: Boolean,
        showAdult: Boolean,
        limit: Int = 60,
        offset: Int = 0
    ): List<Channel> = withContext(Dispatchers.IO) {
        channelDao.getPagedChannels(includeInternational, includeVod, hideDead, showAdult, limit, offset)
    }

    suspend fun getHealthMapForUrls(urls: List<String>): Map<String, StreamHealthEntity> =
        withContext(Dispatchers.IO) {
            val distinct = urls.distinct()
            if (distinct.isEmpty()) emptyMap()
            else distinct.chunked(400)
                .flatMap { batch -> streamHealthDao.getByUrls(batch) }
                .associateBy { it.url }
        }

    suspend fun recordPlaybackTelemetry(
        channelId: String,
        url: String,
        sourceName: String,
        succeeded: Boolean,
        httpStatus: Int = 0,
        firstFrameMs: Long = 0L,
        bufferingMs: Long = 0L,
        width: Int = 0,
        height: Int = 0,
        videoCodec: String = "",
        audioCodec: String = "",
        bitrateBps: Long = 0L,
        errorReason: String = ""
    ) = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val existing = streamHealthDao.getByUrl(url)
            val newSuccess = (existing?.successCount ?: 0) + if (succeeded) 1 else 0
            val newFailure = (existing?.failureCount ?: 0) + if (succeeded) 0 else 1
            val newConsecutive = if (succeeded) 0 else (existing?.consecutiveFailures ?: 0) + 1
            val circuitUntil = if (succeeded) 0L else now + StreamQualityScorer.computeNextBackoffMs(newConsecutive)
            val totalChecks = (newSuccess + newFailure).coerceAtLeast(1)
            val uptime = newSuccess.toFloat() / totalChecks.toFloat()

            val avgBuf = if (bufferingMs > 0L) {
                val prev = existing?.avgBufferingMs ?: bufferingMs
                (prev * 2 + bufferingMs) / 3
            } else {
                existing?.avgBufferingMs ?: 0L
            }

            val resolvedW = if (width > 0) width else (existing?.width ?: 0)
            val resolvedH = if (height > 0) height else (existing?.height ?: 0)
            val resolvedRes = if (resolvedW > 0 && resolvedH > 0) "${resolvedW}x${resolvedH}" else (existing?.resolution ?: "")

            val resolvedHttpStatus = when {
                succeeded -> 200
                httpStatus > 0 -> httpStatus
                else -> existing?.lastHttpStatus ?: 0
            }

            val draft = StreamHealthEntity(
                url = url,
                channelId = channelId,
                sourceName = existing?.sourceName?.takeIf { it.isNotBlank() } ?: sourceName,
                lastCheckedAt = now,
                lastSuccessAt = if (succeeded) now else (existing?.lastSuccessAt ?: 0L),
                successCount = newSuccess,
                failureCount = newFailure,
                consecutiveFailures = newConsecutive,
                lastHttpStatus = resolvedHttpStatus,
                firstFrameTimeMs = if (firstFrameMs > 0L) firstFrameMs else (existing?.firstFrameTimeMs ?: 0L),
                avgBufferingMs = avgBuf,
                videoCodec = videoCodec.ifBlank { existing?.videoCodec ?: "" },
                audioCodec = audioCodec.ifBlank { existing?.audioCodec ?: "" },
                resolution = resolvedRes,
                width = resolvedW,
                height = resolvedH,
                bitrateBps = if (bitrateBps > 0L) bitrateBps else (existing?.bitrateBps ?: 0L),
                sourceReliability = existing?.sourceReliability ?: 0.8f,
                geoStatus = if (succeeded) "ACCESSIBLE" else if (resolvedHttpStatus == 403 || resolvedHttpStatus == 451) "GEO_BLOCKED" else (existing?.geoStatus ?: "UNKNOWN"),
                qualityScore = 0f,
                circuitOpenUntil = circuitUntil,
                lastErrorReason = if (succeeded) "" else errorReason,
                uptimeRatio = uptime,
                deviceCompatibilityScore = existing?.deviceCompatibilityScore ?: 100f,
                lastUpdated = now,
                sourceId = existing?.sourceId ?: "player",
                verificationStatus = "VERIFIED"
            )
            val scored = draft.copy(qualityScore = StreamQualityScorer.computeScore(draft, url, now))
            val classified = scored.copy(healthState = StreamQualityScorer.classifyHealthState(scored, now))
            streamHealthDao.upsert(classified)

            // Record Stage 7 playback test result in stream_playback_tests
            v3SyncDao?.insertPlaybackTest(
                StreamPlaybackTestEntity(
                    channelId = channelId,
                    streamUrl = url,
                    stageReached = 7,
                    stageName = "PLAYER_FEEDBACK",
                    dnsResolved = true,
                    httpStatus = resolvedHttpStatus,
                    manifestValid = succeeded,
                    mediaPlaylistValid = succeeded,
                    segmentBytesRead = if (succeeded) 188 else 0,
                    resolution = resolvedRes,
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    firstFrameMs = firstFrameMs,
                    bufferingCount = if (bufferingMs > 0L) 1 else 0,
                    succeeded = succeeded,
                    errorReason = errorReason,
                    sourceId = classified.sourceId,
                    lastUpdated = now,
                    verificationStatus = "VERIFIED"
                )
            )
            v3SyncDao?.pruneOldPlaybackTests(now - 7L * 24L * 3600_000L)

            if (!succeeded && resolvedHttpStatus in listOf(403, 404, 410, 451)) {
                v2CatalogDao?.setCandidateDisabled(url, true, errorReason.ifBlank { "HTTP $resolvedHttpStatus" })
            } else if (succeeded) {
                v2CatalogDao?.setCandidateDisabled(url, false, "")
            }

            val channel = channelDao.getChannelById(channelId)
            if (channel != null) {
                val allUrls = channel.getAllStreamUrls()
                val regional = v3SyncDao?.getRegionalAvailability(channelId)
                val healthMap = if (allUrls.isEmpty()) emptyMap()
                else allUrls.distinct().chunked(400)
                    .flatMap { batch -> streamHealthDao.getByUrls(batch) }
                    .associateBy { it.url }
                val ranked = StreamQualityScorer.rankUrls(
                    urls = allUrls,
                    healthByUrl = healthMap,
                    lastWorkingUrl = if (succeeded) url else null,
                    nowMs = now
                )
                val topUrl = ranked.firstOrNull() ?: channel.url
                val backups = if (ranked.size > 1) ranked.drop(1).joinToString("|") else ""
                val topScore = healthMap[topUrl]?.qualityScore ?: scored.qualityScore

                val urlHealths = allUrls.mapNotNull { healthMap[it] }
                val anyWorking = succeeded || urlHealths.any { h ->
                    h.successCount > 0 && !StreamQualityScorer.isKnownInactive(h, now)
                }
                val anyGeo = regional?.isGeoBlocked == true ||
                    urlHealths.any { it.geoStatus == "GEO_BLOCKED" || it.lastHttpStatus == 403 || it.lastHttpStatus == 451 }

                val derivedStatus = when {
                    anyWorking -> ChannelStreamStatus.WORKING
                    allUrls.isEmpty() && channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                    allUrls.isEmpty() -> ChannelStreamStatus.NO_STREAM
                    anyGeo -> ChannelStreamStatus.REGIONAL_RESTRICTION
                    channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                    else -> ChannelStreamStatus.TEMPORARILY_UNREACHABLE
                }

                channelDao.updateRankedUrlsAndStatus(
                    channelId = channelId,
                    primaryUrl = topUrl,
                    backupUrls = backups,
                    score = topScore,
                    isWorking = (derivedStatus == ChannelStreamStatus.WORKING),
                    streamStatus = derivedStatus,
                    verificationStatus = "VERIFIED",
                    lastUpdated = now
                )
            }
        } catch (e: Exception) {
            Log.w("ChannelRepository", "Telemetry record skipped: ${e.message}")
        }
    }

    suspend fun saveDeviceProfile(profile: com.example.utils.DeviceProfileData) = withContext(Dispatchers.IO) {
        try {
            v2TelemetryDao?.upsertDeviceProfile(
                DeviceProfileEntity(
                    id = "current",
                    formFactor = profile.formFactor,
                    sdkInt = profile.sdkInt,
                    totalRamMb = profile.totalRamMb,
                    hardwareCodecs = profile.hardwareVideoCodecs.joinToString(","),
                    softwareCodecs = profile.softwareVideoCodecs.joinToString(","),
                    screenResolution = profile.screenResolution,
                    networkType = profile.networkType,
                    updatedAt = System.currentTimeMillis()
                )
            )
        } catch (_: Exception) {
        }
    }

    suspend fun recordPlaybackSession(session: PlaybackSessionEntity) = withContext(Dispatchers.IO) {
        try {
            v2TelemetryDao?.insertPlaybackSession(session)
        } catch (_: Exception) {
        }
    }

    suspend fun recordPlaybackError(error: PlaybackErrorEntity) = withContext(Dispatchers.IO) {
        try {
            v2TelemetryDao?.insertPlaybackError(error)
            v2TelemetryDao?.pruneOldErrors(System.currentTimeMillis() - 7L * 24L * 3600_000L)
        } catch (_: Exception) {
        }
    }

    suspend fun recordWatchHistory(channel: Channel) = withContext(Dispatchers.IO) {
        try {
            val prev = v2CatalogDao?.getWatchHistoryForChannel(channel.id)
            v2CatalogDao?.upsertWatchHistory(
                WatchHistoryEntity(
                    channelId = channel.id,
                    lastWatchedAt = System.currentTimeMillis(),
                    watchCount = (prev?.watchCount ?: 0) + 1,
                    lastStreamUrl = channel.url
                )
            )
        } catch (_: Exception) {
        }
    }

    suspend fun clearWatchHistory() = withContext(Dispatchers.IO) {
        try {
            v2CatalogDao?.clearWatchHistory()
        } catch (_: Exception) {
        }
    }

    private suspend fun syncV2CatalogMetadata(channels: List<Channel>) {
        if (v2CatalogDao == null || channels.isEmpty()) return
        try {
            val now = System.currentTimeMillis()
            val categories = channels
                .groupBy { it.groupName }
                .entries
                .mapIndexed { idx, (group, list) ->
                    ChannelCategoryEntity(
                        categoryId = group.lowercase(),
                        label = group,
                        sortOrder = idx,
                        channelCount = list.size
                    )
                }
            v2CatalogDao.upsertCategories(categories)

            val candidates = channels.flatMap { ch ->
                ch.getAllStreamUrls().mapIndexed { idx, u ->
                    val proto = when {
                        u.contains(".mpd", ignoreCase = true) -> "DASH"
                        u.endsWith(".mp4", ignoreCase = true) -> "MP4"
                        ch.contentType == "RADIO" -> "AUDIO"
                        else -> "HLS"
                    }
                    StreamCandidateEntity(
                        candidateUrl = u,
                        channelId = ch.id,
                        sourceName = ch.sourceName,
                        protocol = proto,
                        isPrimary = idx == 0,
                        priorityOrder = idx,
                        addedAt = now,
                        sourceId = ch.sourceId.ifBlank { "built_in" },
                        lastUpdated = now,
                        verificationStatus = ch.verificationStatus
                    )
                }
            }
            v2CatalogDao.upsertCandidates(candidates)
        } catch (_: Exception) {
        }
    }

    suspend fun updateFavorite(channelId: String, isFavorite: Boolean) {
        channelDao.updateFavorite(channelId, isFavorite)
        try {
            if (isFavorite) {
                v2CatalogDao?.upsertFavorite(FavoriteEntity(channelId = channelId, addedAt = System.currentTimeMillis()))
            } else {
                v2CatalogDao?.removeFavorite(channelId)
            }
        } catch (_: Exception) {
        }
    }

    suspend fun updateWorkingStatus(channelId: String, isWorking: Boolean) {
        channelDao.updateWorkingStatus(channelId, isWorking)
    }

    suspend fun getChannelByNumber(channelNumber: Int): Channel? = withContext(Dispatchers.IO) {
        channelDao.getChannelByNumber(channelNumber)
    }

    suspend fun getChannelById(channelId: String): Channel? = withContext(Dispatchers.IO) {
        channelDao.getChannelById(channelId)
    }

    suspend fun getCurrentProgram(channelId: String): EpgProgram? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        epgDao.getCurrentProgram(channelId, now)
    }

    suspend fun getNextProgram(channelId: String): EpgProgram? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        epgDao.getNextProgram(channelId, now)
    }

    suspend fun getProgramsForChannel(channelId: String): List<EpgProgram> = withContext(Dispatchers.IO) {
        epgDao.getProgramsForChannel(channelId)
    }

    suspend fun getBatchedCurrentAndNextPrograms(): Pair<Map<String, EpgProgram>, Map<String, EpgProgram>> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val currentMap = epgDao.getAllCurrentPrograms(now)
                .associateBy { it.channelTvgId }
            val nextMap = HashMap<String, EpgProgram>()
            for (prog in epgDao.getAllUpcomingPrograms(now)) {
                if (!nextMap.containsKey(prog.channelTvgId)) {
                    nextMap[prog.channelTvgId] = prog
                }
            }
            currentMap to nextMap
        }
}
