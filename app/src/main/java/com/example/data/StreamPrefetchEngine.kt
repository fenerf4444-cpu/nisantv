package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class PrefetchStatus(
    val isActive: Boolean = false,
    val verifiedCount: Int = 0,
    val healthyChannelCount: Int = 0,
    val deadUrlCount: Int = 0,
    val lastUpdatedAtMs: Long = 0L
)

/**
 * High-speed Coroutines & Flow stream pre-fetch and health-ranking engine.
 * Continuously probes priority neighbor channels & active category feeds in the background,
 * stores results in Room `stream_health`, and promotes verified live links so channel transitions stay < 1s.
 */
class StreamPrefetchEngine(
    private val context: Context,
    private val channelDao: ChannelDao,
    private val streamHealthDao: StreamHealthDao,
    private val verifier: StreamHealthVerifier = StreamHealthVerifier.createFastPrefetchVerifier(),
    private val maxConcurrency: Int = 5,
    private val networkCheckOverride: (() -> Boolean)? = null,
    private val v3SyncDao: V3SyncDao? = null
) {

    companion object {
        private const val TAG = "StreamPrefetchEngine"
        private const val FRESHNESS_TTL_MS = 5 * 60_000L // 5 min cache window per URL
        private const val BACKGROUND_SWEEP_BATCH = 28
    }

    private val _status = MutableStateFlow(PrefetchStatus())
    val status: StateFlow<PrefetchStatus> = _status.asStateFlow()

    val healthMapFlow: Flow<Map<String, StreamHealthEntity>> =
        streamHealthDao.observeAllHealth().map { list ->
            list.associateBy { it.url }
        }

    private var continuousJob: Job? = null
    private var priorityJob: Job? = null

    fun startContinuousPrefetch(
        scope: CoroutineScope,
        selectedChannelFlow: StateFlow<Channel?>,
        visibleChannelsFlow: Flow<List<Channel>>
    ) {
        continuousJob?.cancel()
        continuousJob = scope.launch(Dispatchers.IO) {
            combine(
                selectedChannelFlow.map { it?.id }.distinctUntilChanged(),
                visibleChannelsFlow.distinctUntilChanged { old, new ->
                    old.size == new.size && old.map { it.id }.toSet() == new.map { it.id }.toSet()
                }
            ) { selectedId, channels ->
                selectedId to channels
            }.collect { (selectedId, channels) ->
                if (channels.isEmpty() || !isNetworkReady()) return@collect
                val focusIdx = channels.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
                val neighborWindow = buildPriorityWindow(channels, focusIdx, radiusBefore = 3, radiusAfter = 16)
                prefetchChannels(neighborWindow, maxUrlsPerChannel = 3)

                // Progressive catalog sweep for remaining stale entries in visible category
                val neighborIds = neighborWindow.map { it.id }.toHashSet()
                val remaining = channels.filter { !neighborIds.contains(it.id) }.take(BACKGROUND_SWEEP_BATCH)
                if (remaining.isNotEmpty()) {
                    delay(200)
                    prefetchChannels(remaining, maxUrlsPerChannel = 2)
                }
            }
        }
    }

    fun triggerPriorityPrefetch(
        scope: CoroutineScope,
        focusChannel: Channel?,
        orderedChannels: List<Channel>
    ) {
        if (orderedChannels.isEmpty() || !isNetworkReady()) return
        priorityJob?.cancel()
        priorityJob = scope.launch(Dispatchers.IO) {
            // Yield 380ms so the actively playing channel gets full network & CPU priority first
            delay(380)
            val focusIdx = orderedChannels.indexOfFirst { it.id == focusChannel?.id }.coerceAtLeast(0)
            val window = buildPriorityWindow(orderedChannels, focusIdx, radiusBefore = 3, radiusAfter = 16)
            prefetchChannels(window, maxUrlsPerChannel = 3)
        }
    }

    suspend fun prefetchChannels(
        channels: List<Channel>,
        maxUrlsPerChannel: Int = 3
    ): Int = withContext(Dispatchers.IO) {
        if (channels.isEmpty() || !isNetworkReady()) return@withContext 0

        _status.value = _status.value.copy(isActive = true)
        val now = System.currentTimeMillis()
        val semaphore = Semaphore(permits = maxConcurrency.coerceIn(1, 6))
        var checkedUrls = 0

        try {
            val allCandidateUrls = channels.flatMap { it.getAllStreamUrls().take(maxUrlsPerChannel) }.distinct()
            val existingMap = if (allCandidateUrls.isNotEmpty()) {
                allCandidateUrls.chunked(400)
                    .flatMap { batch -> streamHealthDao.getByUrls(batch) }
                    .associateBy { it.url }
                    .toMutableMap()
            } else {
                mutableMapOf()
            }

            val batchedHealthToUpsert = java.util.Collections.synchronizedList(mutableListOf<StreamHealthEntity>())
            val batchedPlaybackTests = java.util.Collections.synchronizedList(mutableListOf<StreamPlaybackTestEntity>())
            val batchedChannelUpdates = java.util.Collections.synchronizedList(mutableListOf<Channel>())

            coroutineScope {
                channels.map { channel ->
                    async {
                        semaphore.withPermit {
                            if (!isNetworkReady()) return@withPermit
                            val candidateUrls = channel.getAllStreamUrls().take(maxUrlsPerChannel)
                            val updatedEntities = mutableListOf<StreamHealthEntity>()

                            for (rawUrl in candidateUrls) {
                                val normalized = UrlSecurityValidator.preferHttps(rawUrl)
                                if (!UrlSecurityValidator.isSafeStreamUrl(normalized)) continue

                                val existing = existingMap[rawUrl] ?: existingMap[normalized]
                                val isFresh = existing != null && (now - existing.lastCheckedAt) < FRESHNESS_TTL_MS
                                if (isFresh || StreamQualityScorer.isCircuitOpen(existing, now)) {
                                    continue
                                }

                                val probeTime = System.currentTimeMillis()
                                val report = verifier.probeStream(normalized)
                                val entity = verifier.buildHealthFromReport(
                                    report = report,
                                    channelId = channel.id,
                                    sourceName = channel.sourceName,
                                    existing = existing,
                                    nowMs = probeTime,
                                    sourceId = channel.sourceId.ifBlank { "prefetch" }
                                )
                                updatedEntities.add(entity)
                                batchedPlaybackTests.add(
                                    report.toPlaybackTestEntity(
                                        channelId = channel.id,
                                        sourceId = channel.sourceId.ifBlank { "prefetch" },
                                        nowMs = probeTime
                                    )
                                )
                                checkedUrls++

                                // Smart short-circuit: once a channel has a fast live stream (<950ms),
                                // skip probing redundant backups so the prefetch sweep covers more channels faster.
                                if (report.isPlayable && report.startupMs in 1L..950L) {
                                    break
                                }
                            }

                            if (updatedEntities.isNotEmpty()) {
                                val updateNow = System.currentTimeMillis()
                                batchedHealthToUpsert.addAll(updatedEntities)
                                val combinedHealth = existingMap + updatedEntities.associateBy { it.url }
                                val allUrls = channel.getAllStreamUrls()
                                val ranked = StreamQualityScorer.rankUrls(
                                    urls = allUrls,
                                    healthByUrl = combinedHealth,
                                    nowMs = updateNow
                                )
                                val primary = ranked.firstOrNull() ?: channel.url
                                val backups = if (ranked.size > 1) ranked.drop(1).joinToString("|") else ""

                                val urlHealths = ranked.mapNotNull { combinedHealth[it] }
                                val anyVerifiedWorking = urlHealths.any { h ->
                                    h.successCount > 0 && !StreamQualityScorer.isKnownInactive(h, updateNow)
                                }
                                val allCheckedAndDead = ranked.isNotEmpty() &&
                                    urlHealths.size == ranked.size &&
                                    urlHealths.all { StreamQualityScorer.isKnownInactive(it, updateNow) }
                                val anyGeo = urlHealths.any {
                                    it.geoStatus == "GEO_BLOCKED" || it.lastHttpStatus == 403 || it.lastHttpStatus == 451
                                }

                                val derivedStatus = when {
                                    ranked.isEmpty() && channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                                    ranked.isEmpty() -> ChannelStreamStatus.NO_STREAM
                                    anyVerifiedWorking -> ChannelStreamStatus.WORKING
                                    allCheckedAndDead && anyGeo -> ChannelStreamStatus.REGIONAL_RESTRICTION
                                    allCheckedAndDead && channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                                    allCheckedAndDead -> ChannelStreamStatus.TEMPORARILY_UNREACHABLE
                                    else -> ChannelStreamStatus.VERIFYING
                                }
                                val topScore = combinedHealth[primary]?.qualityScore ?: channel.qualityScore
                                val meaningfulChange = primary != channel.url ||
                                    backups != channel.backupUrls ||
                                    derivedStatus != channel.streamStatus

                                if (meaningfulChange) {
                                    batchedChannelUpdates.add(
                                        channel.copy(
                                            url = primary,
                                            backupUrls = backups,
                                            qualityScore = topScore,
                                            isWorking = (derivedStatus == ChannelStreamStatus.WORKING),
                                            streamStatus = derivedStatus,
                                            verificationStatus = "VERIFIED",
                                            lastUpdated = updateNow
                                        )
                                    )
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            if (batchedHealthToUpsert.isNotEmpty()) {
                streamHealthDao.upsertAll(batchedHealthToUpsert.toList())
            }
            if (batchedPlaybackTests.isNotEmpty()) {
                try {
                    batchedPlaybackTests.toList().forEach { v3SyncDao?.insertPlaybackTest(it) }
                } catch (_: Exception) {
                }
            }
            if (batchedChannelUpdates.isNotEmpty()) {
                channelDao.insertChannels(batchedChannelUpdates.toList())
            }

            val allHealth = streamHealthDao.getAllSync()
            val deadCount = allHealth.count { StreamQualityScorer.isKnownInactive(it, System.currentTimeMillis()) }
            val healthyChannels = allHealth
                .filter { !StreamQualityScorer.isKnownInactive(it, System.currentTimeMillis()) && it.successCount > 0 }
                .map { it.channelId }
                .distinct()
                .size

            _status.value = PrefetchStatus(
                isActive = false,
                verifiedCount = allHealth.size,
                healthyChannelCount = healthyChannels,
                deadUrlCount = deadCount,
                lastUpdatedAtMs = System.currentTimeMillis()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Background prefetch skipped: ${e.message}")
            _status.value = _status.value.copy(isActive = false)
        }

        checkedUrls
    }

    fun selectBestActiveChannelIndex(
        channels: List<Channel>,
        healthByUrl: Map<String, StreamHealthEntity>,
        startIndex: Int,
        step: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (channels.isEmpty()) return 0
        val size = channels.size
        for (offset in 0 until size) {
            val idx = ((startIndex + offset * step) % size + size) % size
            val ch = channels[idx]
            val urls = ch.getAllStreamUrls()
            val hasActive = urls.any { !StreamQualityScorer.isKnownInactive(healthByUrl[it], nowMs) }
            if (hasActive) return idx
        }
        return ((startIndex % size) + size) % size
    }

    private fun buildPriorityWindow(
        channels: List<Channel>,
        focusIdx: Int,
        radiusBefore: Int,
        radiusAfter: Int
    ): List<Channel> {
        if (channels.isEmpty()) return emptyList()
        val start = (focusIdx - radiusBefore).coerceAtLeast(0)
        val end = (focusIdx + radiusAfter).coerceAtMost(channels.lastIndex)
        return channels.subList(start, end + 1)
    }

    @Suppress("DEPRECATION")
    private fun isNetworkReady(): Boolean {
        networkCheckOverride?.let { return it() }
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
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
}
