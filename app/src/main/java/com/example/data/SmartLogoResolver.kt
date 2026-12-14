package com.example.data

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import com.example.ui.ChannelBrandRegistry
import com.example.ui.LogoResolutionCache
import com.example.ui.RealLogoCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class IptvOrgChannelRecord(
    val id: String,
    val name: String,
    val altNames: List<String>,
    val country: String,
    val isNsfw: Boolean
)

data class IptvOrgLogoRecord(
    val channelId: String,
    val feed: String,
    val url: String,
    val format: String,
    val width: Int,
    val height: Int,
    val inUse: Boolean?,
    val tags: List<String>
)

data class LogoMatchResult(
    val channelId: String,
    val canonicalIptvOrgId: String,
    val matchedFeed: String,
    val orderedCandidates: List<String>,
    val primaryFormat: String,
    val sourceKind: String,
    val isInUse: Boolean,
    val rejectedAmbiguousMatch: Boolean = false
)

data class LogoProbeOutcome(
    val url: String,
    val isVerified: Boolean,
    val httpStatus: Int,
    val detectedFormat: String = ""
)

class SmartLogoResolver(
    context: Context? = null,
    private val logoRegistryDao: LogoRegistryDao? = null,
    private val sourceCacheDao: SourceCacheDao? = null,
    private val v2CatalogDao: V2CatalogDao? = null,
    private val customClient: OkHttpClient? = null,
    private val channelsApiUrl: String = PlaylistSourceManager.IPTV_ORG_CHANNELS_JSON,
    private val feedsApiUrl: String = PlaylistSourceManager.IPTV_ORG_FEEDS_JSON,
    private val logosApiUrl: String = PlaylistSourceManager.IPTV_ORG_LOGOS_JSON,
    private val backupRepoTreeUrl: String = IPTVTUNER_TREE_API_MAIN
) {
    private val appContext: Context? = context?.applicationContext

    private val okHttpClient: OkHttpClient by lazy {
        customClient ?: OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(8, 60, TimeUnit.SECONDS))
            .followRedirects(true)
            .followSslRedirects(true)
            .apply {
                appContext?.let { ctx ->
                    cache(Cache(File(ctx.cacheDir, "logo_api_http_cache"), 24L * 1024L * 1024L))
                }
            }
            .build()
    }

    private val apiCacheDir: File? by lazy {
        appContext?.let { File(it.cacheDir, "logo_api_files").apply { mkdirs() } }
    }

    private val verifySemaphore = Semaphore(permits = 4)
    private val syncMutex = Mutex()

    companion object {
        const val IPTVTUNER_REPO_WEB = "https://github.com/IPTVtuner/TV-Logos"
        const val IPTVTUNER_RAW_MAIN = "https://raw.githubusercontent.com/IPTVtuner/TV-Logos/main/"
        const val IPTVTUNER_RAW_MASTER = "https://raw.githubusercontent.com/IPTVtuner/TV-Logos/master/"
        const val IPTVTUNER_TREE_API_MAIN = "https://api.github.com/repos/IPTVtuner/TV-Logos/git/trees/main?recursive=1"
        const val IPTVTUNER_TREE_API_MASTER = "https://api.github.com/repos/IPTVtuner/TV-Logos/git/trees/master?recursive=1"
        private const val API_CACHE_FRESHNESS_MS = 6L * 3600_000L
        private const val LOGO_REVERIFY_INTERVAL_MS = 7L * 24L * 3600_000L
        private const val MAX_API_FILE_BYTES = 64L * 1024L * 1024L
    }

    /**
     * Hydrates in-memory UI cache from persisted Room verified_logos immediately on startup
     * without making any network calls.
     */
    suspend fun warmMemoryCacheFromDb() = withContext(Dispatchers.IO) {
        val dao = logoRegistryDao ?: return@withContext
        try {
            val saved = dao.getAllLogosSync()
            saved.forEach { entity ->
                val bestWorking = entity.lastWorkingLogoUrl.takeIf { it.isNotBlank() && entity.isVerified }
                if (bestWorking != null) {
                    LogoResolutionCache.markChannelVerified(entity.channelId, bestWorking, bumpRevision = false)
                }
                val candidates = entity.candidateUrls
                    .split("|")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                if (candidates.isNotEmpty()) {
                    LogoResolutionCache.registerCandidates(entity.channelId, candidates, bumpRevision = false)
                }
            }
            if (saved.isNotEmpty()) {
                LogoResolutionCache.bumpRevisionOnce()
            }
        } catch (e: Exception) {
            Log.w("SmartLogoResolver", "DB warm skipped: ${e.message}")
        }
    }

    /**
     * Resolves and persists logo candidates for all channels using iptv-org APIs + backup repo,
     * then verifies candidate URLs in the background with controlled concurrency.
     * Failures never affect stream playback.
     */
    suspend fun syncAndVerifyChannelLogos(
        channels: List<Channel>,
        includeInternational: Boolean = false,
        forceRefresh: Boolean = false,
        maxBackgroundProbes: Int = 45
    ) = withContext(Dispatchers.IO) {
        if (channels.isEmpty()) return@withContext
        syncMutex.withLock {
        try {
            val knownIds = channels
                .map { it.id.substringBefore('@').lowercase(Locale.ROOT).trim() }
                .filter { it.isNotBlank() }
                .toSet()
            val knownNormNames = channels
                .map { normalizeStrictName(it.name) }
                .filter { it.length >= 2 }
                .toSet()

            // Fetch all 4 metadata sources concurrently so large JSONs never stall one another
            val (channelsFile, feedsFile, logosFile, backupTreePair) = coroutineScope {
                val chJob = async {
                    fetchFileWithConditionalCache(
                        url = channelsApiUrl,
                        sourceName = "iptv-org Channels API (CC0)",
                        forceRefresh = forceRefresh
                    )
                }
                val fdJob = async {
                    fetchFileWithConditionalCache(
                        url = feedsApiUrl,
                        sourceName = "iptv-org Feeds API (CC0)",
                        forceRefresh = forceRefresh
                    )
                }
                val lgJob = async {
                    fetchFileWithConditionalCache(
                        url = logosApiUrl,
                        sourceName = "iptv-org Logos API (CC0)",
                        forceRefresh = forceRefresh
                    )
                }
                val bkJob = async {
                    val mainTree = fetchFileWithConditionalCache(
                        url = backupRepoTreeUrl,
                        sourceName = "IPTVtuner/TV-Logos (Backup Repo)",
                        forceRefresh = forceRefresh,
                        maxAgeMs = 24L * 3600_000L,
                        acceptHeader = "application/vnd.github.v3+json"
                    )
                    if (mainTree != null) {
                        mainTree to IPTVTUNER_RAW_MAIN
                    } else if (backupRepoTreeUrl == IPTVTUNER_TREE_API_MAIN) {
                        val masterTree = fetchFileWithConditionalCache(
                            url = IPTVTUNER_TREE_API_MASTER,
                            sourceName = "IPTVtuner/TV-Logos (Backup Repo Master)",
                            forceRefresh = forceRefresh,
                            maxAgeMs = 24L * 3600_000L,
                            acceptHeader = "application/vnd.github.v3+json"
                        )
                        masterTree to IPTVTUNER_RAW_MASTER
                    } else {
                        null to IPTVTUNER_RAW_MAIN
                    }
                }
                listOf(chJob.await(), fdJob.await(), lgJob.await(), bkJob.await())
            }.let { results ->
                @Suppress("UNCHECKED_CAST")
                Quad(
                    results[0] as File?,
                    results[1] as File?,
                    results[2] as File?,
                    results[3] as Pair<File?, String>
                )
            }

            val backupTreeFile = backupTreePair.first
            val backupRawBase = backupTreePair.second
            recordSourceAttributions(channelsFile, feedsFile, logosFile, backupTreeFile)

            val parsedChannels = if (channelsFile != null) {
                parseChannelsFile(channelsFile, knownIds, knownNormNames, includeInternational)
            } else {
                emptyList()
            }

            val mainFeedsByChannel = if (feedsFile != null) {
                parseMainFeedsFile(feedsFile)
            } else {
                emptyMap()
            }

            val channelIdsNeeded = (knownIds + parsedChannels.map { it.id.lowercase(Locale.ROOT) }).toSet()
            val logosByChannel = if (logosFile != null) {
                parseLogosFile(logosFile, channelIdsNeeded)
            } else {
                emptyMap()
            }

            val backupPathsByNormSlug = if (backupTreeFile != null) {
                parseGithubBackupTree(backupTreeFile)
            } else {
                emptyMap()
            }

            val existingMap = logoRegistryDao?.getAllLogosSync()?.associateBy { it.channelId } ?: emptyMap()
            val now = System.currentTimeMillis()
            val toPersist = mutableListOf<VerifiedLogoEntity>()

            val index = buildControlledChannelIndex(parsedChannels)

            for (ch in channels) {
                val match = matchChannelLogos(
                    channel = ch,
                    index = index,
                    mainFeedsByChannel = mainFeedsByChannel,
                    logosByChannel = logosByChannel,
                    backupPathsByNormSlug = backupPathsByNormSlug,
                    backupRawBase = backupRawBase
                )

                val existing = existingMap[ch.id]
                val preservedWorking = existing?.lastWorkingLogoUrl?.takeIf { it.isNotBlank() } ?: ""
                val activeCandidate = match.orderedCandidates.firstOrNull() ?: preservedWorking
                val sameVerifiedUrl = existing?.isVerified == true &&
                    preservedWorking.isNotBlank() &&
                    (activeCandidate == preservedWorking || match.orderedCandidates.contains(preservedWorking))

                if (match.orderedCandidates.isNotEmpty()) {
                    LogoResolutionCache.registerCandidates(ch.id, match.orderedCandidates, bumpRevision = false)
                }
                if (preservedWorking.isNotBlank() && existing?.isVerified == true) {
                    LogoResolutionCache.markChannelVerified(ch.id, preservedWorking, bumpRevision = false)
                }

                toPersist.add(
                    VerifiedLogoEntity(
                        channelId = ch.id,
                        canonicalIptvOrgId = match.canonicalIptvOrgId,
                        feedId = match.matchedFeed,
                        country = ch.country.ifBlank { "TR" },
                        activeLogoUrl = activeCandidate,
                        // Preserve last known working logo until new verified replacement succeeds
                        lastWorkingLogoUrl = preservedWorking,
                        candidateUrls = match.orderedCandidates.take(8).joinToString("|"),
                        format = match.primaryFormat,
                        sourceKind = match.sourceKind,
                        isInUse = match.isInUse,
                        isVerified = sameVerifiedUrl,
                        lastHttpStatus = existing?.lastHttpStatus ?: 0,
                        failureCount = existing?.failureCount ?: 0,
                        lastCheckedAt = existing?.lastCheckedAt ?: 0L,
                        lastVerifiedAt = existing?.lastVerifiedAt ?: 0L
                    )
                )
            }

            if (toPersist.isNotEmpty()) {
                logoRegistryDao?.upsertAll(toPersist)
                LogoResolutionCache.bumpRevisionOnce()
            }

            // Background real verification with controlled concurrency
            val pendingVerification = toPersist.filter { entity ->
                entity.candidateUrls.isNotBlank() &&
                    (!entity.isVerified ||
                        entity.lastWorkingLogoUrl.isBlank() ||
                        (entity.activeLogoUrl.isNotBlank() && entity.activeLogoUrl != entity.lastWorkingLogoUrl) ||
                        (now - entity.lastVerifiedAt > LOGO_REVERIFY_INTERVAL_MS))
            }.take(maxBackgroundProbes)

            verifyEntitiesConcurrently(pendingVerification)
        } catch (e: Exception) {
            Log.w("SmartLogoResolver", "Logo sync skipped safely: ${e.message}")
        }
        }
    }

    /**
     * Records a UI Coil render verification/failure back into Room so TV, Phone & Tablet stay in sync.
     */
    suspend fun recordUiVerificationResult(channelId: String, url: String, succeeded: Boolean) {
        val dao = logoRegistryDao ?: return
        withContext(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                val existing = dao.getByChannelId(channelId)
                if (succeeded) {
                    LogoResolutionCache.markChannelVerified(channelId, url)
                    dao.upsert(
                        (existing ?: VerifiedLogoEntity(channelId = channelId)).copy(
                            activeLogoUrl = url,
                            lastWorkingLogoUrl = url,
                            format = detectFormatFromUrl(url),
                            isVerified = true,
                            lastHttpStatus = 200,
                            failureCount = 0,
                            lastCheckedAt = now,
                            lastVerifiedAt = now
                        )
                    )
                } else {
                    LogoResolutionCache.markFailed(url)
                    if (existing != null) {
                        val remaining = existing.candidateUrls
                            .split("|")
                            .map { it.trim() }
                            .filter { it.isNotBlank() && it != url && !LogoResolutionCache.isFailed(it) }
                        dao.upsert(
                            existing.copy(
                                activeLogoUrl = remaining.firstOrNull() ?: existing.lastWorkingLogoUrl,
                                // Keep lastWorkingLogoUrl untouched on failure
                                isVerified = existing.lastWorkingLogoUrl.isNotBlank() && existing.lastWorkingLogoUrl != url && existing.isVerified,
                                failureCount = existing.failureCount + 1,
                                lastCheckedAt = now
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    suspend fun verifyEntitiesConcurrently(entities: List<VerifiedLogoEntity>) = coroutineScope {
        if (entities.isEmpty()) return@coroutineScope
        entities.map { entity ->
            async {
                verifySemaphore.withPermit {
                    verifySingleEntity(entity)
                }
            }
        }.awaitAll()
        LogoResolutionCache.bumpRevisionOnce()
    }

    private suspend fun verifySingleEntity(entity: VerifiedLogoEntity) {
        val candidates = entity.candidateUrls
            .split("|")
            .map { it.trim() }
            .filter { it.isNotBlank() && !LogoResolutionCache.isFailed(it) }
            .distinct()

        if (candidates.isEmpty()) return

        val now = System.currentTimeMillis()
        var lastStatus = entity.lastHttpStatus
        var failures = entity.failureCount

        for (candidateUrl in candidates.take(4)) {
            val outcome = probeLogoUrl(candidateUrl)
            lastStatus = outcome.httpStatus
            if (outcome.isVerified) {
                LogoResolutionCache.markChannelVerified(entity.channelId, candidateUrl, bumpRevision = false)
                logoRegistryDao?.upsert(
                    entity.copy(
                        activeLogoUrl = candidateUrl,
                        lastWorkingLogoUrl = candidateUrl,
                        format = outcome.detectedFormat.ifBlank { detectFormatFromUrl(candidateUrl) },
                        isVerified = true,
                        lastHttpStatus = outcome.httpStatus,
                        failureCount = 0,
                        lastCheckedAt = now,
                        lastVerifiedAt = now
                    )
                )
                return
            } else {
                LogoResolutionCache.markFailed(candidateUrl)
                failures++
            }
        }

        // All candidates in this pass failed -> preserve lastWorkingLogoUrl untouched
        logoRegistryDao?.upsert(
            entity.copy(
                activeLogoUrl = entity.lastWorkingLogoUrl.ifBlank { "" },
                lastHttpStatus = lastStatus,
                failureCount = failures,
                lastCheckedAt = now,
                isVerified = entity.lastWorkingLogoUrl.isNotBlank() && entity.isVerified
            )
        )
    }

    /**
     * Performs a real HTTP GET and checks image header magic bytes (PNG/WebP/JPEG/SVG).
     * Never marks an untested or HTML/404 response as verified.
     */
    fun probeLogoUrl(url: String): LogoProbeOutcome {
        if (!UrlSecurityValidator.isSafePlaylistUrl(url)) {
            return LogoProbeOutcome(url = url, isVerified = false, httpStatus = 0)
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "NisanTV/2.0 (Android; LogoVerifier)")
                .header("Accept", "image/svg+xml,image/webp,image/png,image/jpeg,image/*")
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                val code = resp.code
                if (!resp.isSuccessful) {
                    return LogoProbeOutcome(url = url, isVerified = false, httpStatus = code)
                }
                val contentType = (resp.header("Content-Type") ?: "").lowercase(Locale.ROOT)
                if (contentType.contains("text/html")) {
                    return LogoProbeOutcome(url = url, isVerified = false, httpStatus = code)
                }
                val stream = resp.body?.byteStream()
                    ?: return LogoProbeOutcome(url = url, isVerified = false, httpStatus = code)

                val buf = ByteArray(8192)
                var totalRead = 0
                while (totalRead < buf.size) {
                    val read = stream.read(buf, totalRead, buf.size - totalRead)
                    if (read <= 0) break
                    totalRead += read
                }
                if (totalRead < 12) {
                    return LogoProbeOutcome(url = url, isVerified = false, httpStatus = code)
                }
                val detected = detectImageSignature(buf, totalRead, contentType)
                if (detected.isNotBlank()) {
                    LogoProbeOutcome(
                        url = url,
                        isVerified = true,
                        httpStatus = code,
                        detectedFormat = detected
                    )
                } else {
                    LogoProbeOutcome(url = url, isVerified = false, httpStatus = code)
                }
            }
        } catch (_: Exception) {
            LogoProbeOutcome(url = url, isVerified = false, httpStatus = 0)
        }
    }

    internal fun detectImageSignature(bytes: ByteArray, length: Int, contentType: String = ""): String {
        if (length >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return "PNG"
        }
        if (length >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return "JPEG"
        }
        if (length >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "WEBP"
        }
        val textHead = String(bytes, 0, length.coerceAtMost(8192), Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase(Locale.ROOT)
        if (textHead.contains("<svg") || (contentType.contains("svg") && textHead.contains("xmlns"))) {
            return "SVG"
        }
        return ""
    }

    class ControlledChannelIndex(
        val channelsById: Map<String, IptvOrgChannelRecord>,
        val uniqueNameKeyToChannel: Map<String, IptvOrgChannelRecord>,
        val ambiguousNameKeys: Set<String>
    )

    fun buildControlledChannelIndex(records: List<IptvOrgChannelRecord>): ControlledChannelIndex {
        val byId = HashMap<String, IptvOrgChannelRecord>(records.size)
        val nameBuckets = HashMap<String, MutableSet<String>>()

        for (rec in records) {
            val idKey = rec.id.lowercase(Locale.ROOT).trim()
            if (idKey.isBlank()) continue
            byId[idKey] = rec

            val country = rec.country.uppercase(Locale.ROOT).ifBlank { "TR" }
            val allNames = buildList {
                if (rec.name.isNotBlank()) add(rec.name)
                addAll(rec.altNames)
            }
            for (rawName in allNames) {
                val norm = normalizeStrictName(rawName)
                if (norm.length < 2) continue
                val scopedKey = "$country|$norm"
                nameBuckets.getOrPut(scopedKey) { linkedSetOf() }.add(idKey)
            }
        }

        val uniqueMap = HashMap<String, IptvOrgChannelRecord>()
        val ambiguousKeys = HashSet<String>()
        for ((scopedKey, ids) in nameBuckets) {
            if (ids.size == 1) {
                val matched = byId[ids.first()]
                if (matched != null) uniqueMap[scopedKey] = matched
            } else if (ids.size > 1) {
                ambiguousKeys.add(scopedKey)
            }
        }

        return ControlledChannelIndex(
            channelsById = byId,
            uniqueNameKeyToChannel = uniqueMap,
            ambiguousNameKeys = ambiguousKeys
        )
    }

    fun matchChannelLogos(
        channel: Channel,
        index: ControlledChannelIndex,
        mainFeedsByChannel: Map<String, String>,
        logosByChannel: Map<String, List<IptvOrgLogoRecord>>,
        backupPathsByNormSlug: Map<String, List<String>> = emptyMap(),
        backupRawBase: String = IPTVTUNER_RAW_MAIN
    ): LogoMatchResult {
        val rawId = channel.id.substringBefore('@').trim()
        val idLower = rawId.lowercase(Locale.ROOT)
        val channelFeed = channel.feed.trim()
            .ifBlank { channel.id.substringAfter('@', "").trim() }

        // 1. Match M3U tvg-id with channels.json id (never merge differing countries)
        val directChannelMatch = index.channelsById[idLower]?.takeIf { rec ->
            channel.country.isBlank() ||
                rec.country.isBlank() ||
                rec.country.equals(channel.country, ignoreCase = true) ||
                channel.country.equals("INT", ignoreCase = true)
        }

        // 2. Controlled fallback via name & alt_names ONLY when tvg-id is absent/unmatched and match is unambiguous
        var rejectedAmbiguous = false
        val controlledFallbackMatch = if (directChannelMatch == null) {
            val targetCountry = channel.country.uppercase(Locale.ROOT).ifBlank { "TR" }
            val normName = normalizeStrictName(channel.name)
            val scopedKey = "$targetCountry|$normName"
            val exactCandidate = if (index.ambiguousNameKeys.contains(scopedKey)) {
                rejectedAmbiguous = true
                null
            } else {
                index.uniqueNameKeyToChannel[scopedKey]
            }
            exactCandidate ?: run {
                if (rejectedAmbiguous) {
                    null
                } else {
                    val trimmedTv = normName.removeSuffix("tv").trim()
                    val altScoped = "$targetCountry|$trimmedTv"
                    if (trimmedTv.length >= 3 && trimmedTv != normName && !index.ambiguousNameKeys.contains(altScoped)) {
                        index.uniqueNameKeyToChannel[altScoped]
                    } else {
                        null
                    }
                }
            }
        } else {
            null
        }

        val matchedRecord = directChannelMatch ?: controlledFallbackMatch
        val canonicalId = matchedRecord?.id ?: ""
        val canonicalIdLower = canonicalId.lowercase(Locale.ROOT)
        val mainFeedId = mainFeedsByChannel[canonicalIdLower] ?: ""

        // 3 & 4. Rank logos.json entries by in_use=true, feed match -> general logo, format
        val apiLogos = if (canonicalIdLower.isNotBlank()) {
            logosByChannel[canonicalIdLower].orEmpty()
        } else {
            emptyList()
        }

        val rankedApiLogos = apiLogos
            .filter { UrlSecurityValidator.isSafePlaylistUrl(it.url) }
            .sortedWith(
                compareByDescending<IptvOrgLogoRecord> { logo ->
                    scoreLogoRecord(
                        logo = logo,
                        requestedFeed = channelFeed,
                        mainFeedId = mainFeedId
                    )
                }
            )

        val candidates = LinkedHashSet<String>()
        var primarySourceKind = ""
        var primaryInUse = false
        var matchedFeed = ""

        for (logo in rankedApiLogos) {
            val safeUrl = UrlSecurityValidator.preferHttps(logo.url.trim())
            if (safeUrl.isNotBlank() && !LogoResolutionCache.isFailed(safeUrl)) {
                candidates.add(safeUrl)
                if (primarySourceKind.isBlank()) {
                    primaryInUse = logo.inUse == true
                    matchedFeed = logo.feed
                    primarySourceKind = when {
                        channelFeed.isNotBlank() && logo.feed.equals(channelFeed, ignoreCase = true) -> "IPTV_ORG_FEED"
                        logo.inUse == true -> "IPTV_ORG_IN_USE"
                        else -> "IPTV_ORG_GENERAL"
                    }
                }
            }
        }

        // Backup repository: https://github.com/IPTVtuner/TV-Logos (checked right after iptv-org logos.json)
        val brandSlug = normalizeRepoSlug(channel.name)
        val idSlug = normalizeRepoSlug(rawId.substringBefore('.'))
        val countryTag = channel.country.lowercase(Locale.ROOT).ifBlank { "tr" }
        val treeMatches = buildList {
            backupPathsByNormSlug[idSlug]?.let { addAll(it) }
            backupPathsByNormSlug["${idSlug}$countryTag"]?.let { addAll(it) }
            backupPathsByNormSlug[brandSlug]?.let { addAll(it) }
            backupPathsByNormSlug["${brandSlug}$countryTag"]?.let { addAll(it) }
        }.distinct()
        for (repoPath in treeMatches) {
            val encodedPath = encodeRepoPath(repoPath)
            val rawUrl = "$backupRawBase$encodedPath"
            if (!LogoResolutionCache.isFailed(rawUrl)) {
                candidates.add(rawUrl)
                if (primarySourceKind.isBlank()) primarySourceKind = "IPTVTUNER_BACKUP"
            }
        }

        // 7. Valid M3U tvg-logo / channel.logoUrl as alternative candidate
        val m3uLogo = channel.logoUrl?.trim()?.let { UrlSecurityValidator.preferHttps(it) }
        if (!m3uLogo.isNullOrBlank() &&
            UrlSecurityValidator.isSafePlaylistUrl(m3uLogo) &&
            !LogoResolutionCache.isFailed(m3uLogo)
        ) {
            candidates.add(m3uLogo)
            if (primarySourceKind.isBlank()) primarySourceKind = "M3U_TVG_LOGO"
        }

        // Curated & tv-logo/tv-logos non-SVG fallback candidates
        for (curatedUrl in RealLogoCatalog.candidatesFor(channel)) {
            if (!LogoResolutionCache.isFailed(curatedUrl)) {
                candidates.add(curatedUrl)
                if (primarySourceKind.isBlank()) primarySourceKind = "CURATED"
            }
        }

        val orderedList = candidates.toList()
        val firstUrl = orderedList.firstOrNull().orEmpty()
        return LogoMatchResult(
            channelId = channel.id,
            canonicalIptvOrgId = canonicalId,
            matchedFeed = matchedFeed,
            orderedCandidates = orderedList,
            primaryFormat = detectFormatFromUrl(firstUrl),
            sourceKind = primarySourceKind.ifBlank { "PLACEHOLDER" },
            isInUse = primaryInUse,
            rejectedAmbiguousMatch = rejectedAmbiguous
        )
    }

    internal fun scoreLogoRecord(
        logo: IptvOrgLogoRecord,
        requestedFeed: String,
        mainFeedId: String
    ): Int {
        var score = 0
        score += when (logo.inUse) {
            true -> 10_000
            null -> 2_000
            false -> -4_000
        }

        val logoFeed = logo.feed.trim()
        score += when {
            requestedFeed.isNotBlank() && logoFeed.equals(requestedFeed, ignoreCase = true) -> 5_000
            requestedFeed.isNotBlank() && logoFeed.isBlank() -> 2_500 // General channel logo fallback
            requestedFeed.isBlank() && logoFeed.isBlank() -> 3_500   // General channel logo preferred
            mainFeedId.isNotBlank() && logoFeed.equals(mainFeedId, ignoreCase = true) -> 3_000
            else -> 500
        }

        val fmt = logo.format.ifBlank { detectFormatFromUrl(logo.url) }.uppercase(Locale.ROOT)
        score += when (fmt) {
            "SVG" -> 450
            "PNG" -> 400
            "WEBP" -> 350
            "JPEG", "JPG" -> 200
            else -> 100
        }

        if (logo.width in 96..2048) score += 80
        if (logo.tags.any { it.equals("horizontal", ignoreCase = true) || it.equals("white", ignoreCase = true) }) {
            score += 40
        }
        return score
    }

    fun parseChannelsFile(
        file: File,
        knownIds: Set<String>,
        knownNormNames: Set<String> = emptySet(),
        includeInternational: Boolean
    ): List<IptvOrgChannelRecord> {
        val out = mutableListOf<IptvOrgChannelRecord>()
        try {
            JsonReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return out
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
                    val altNames = mutableListOf<String>()

                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "id" -> id = safeNextString(reader)
                            "name" -> name = safeNextString(reader)
                            "country" -> country = safeNextString(reader)
                            "is_nsfw" -> isNsfw = safeNextBoolean(reader) == true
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

                    val idLower = id.lowercase(Locale.ROOT).trim()
                    val isTurkish = country.equals("TR", ignoreCase = true)
                    val matchesKnownName = knownNormNames.isNotEmpty() && (
                        knownNormNames.contains(normalizeStrictName(name)) ||
                            altNames.any { knownNormNames.contains(normalizeStrictName(it)) }
                        )
                    if (id.isNotBlank() && !isNsfw && (isTurkish || knownIds.contains(idLower) || matchesKnownName || includeInternational)) {
                        out.add(
                            IptvOrgChannelRecord(
                                id = id.trim(),
                                name = name.trim(),
                                altNames = altNames,
                                country = country.uppercase(Locale.ROOT).ifBlank { if (idLower.endsWith(".tr")) "TR" else "INT" },
                                isNsfw = false
                            )
                        )
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("SmartLogoResolver", "parseChannelsFile error: ${e.message}")
        }
        return out
    }

    fun parseMainFeedsFile(file: File): Map<String, String> {
        val mainMap = HashMap<String, String>()
        try {
            JsonReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return mainMap
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var channelId = ""
                    var feedId = ""
                    var isMain = false
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> channelId = safeNextString(reader)
                            "id" -> feedId = safeNextString(reader)
                            "is_main" -> isMain = safeNextBoolean(reader) == true
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (channelId.isNotBlank() && feedId.isNotBlank()) {
                        val key = channelId.lowercase(Locale.ROOT).trim()
                        if (isMain || !mainMap.containsKey(key)) {
                            mainMap[key] = feedId.trim()
                        }
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("SmartLogoResolver", "parseMainFeedsFile error: ${e.message}")
        }
        return mainMap
    }

    fun parseLogosFile(
        file: File,
        channelIdsFilter: Set<String>
    ): Map<String, List<IptvOrgLogoRecord>> {
        val grouped = HashMap<String, MutableList<IptvOrgLogoRecord>>()
        try {
            JsonReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return grouped
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var channelId = ""
                    var feed = ""
                    var url = ""
                    var format = ""
                    var width = 0
                    var height = 0
                    var inUse: Boolean? = null
                    val tags = mutableListOf<String>()

                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "channel" -> channelId = safeNextString(reader)
                            "feed" -> feed = safeNextString(reader)
                            "url" -> url = safeNextString(reader)
                            "format" -> format = safeNextString(reader)
                            "width" -> width = safeNextInt(reader)
                            "height" -> height = safeNextInt(reader)
                            "in_use" -> inUse = safeNextBoolean(reader)
                            "tags" -> {
                                if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                                    reader.beginArray()
                                    while (reader.hasNext()) {
                                        val tag = safeNextString(reader)
                                        if (tag.isNotBlank()) tags.add(tag)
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

                    val key = channelId.substringBefore('@').lowercase(Locale.ROOT).trim()
                    if (key.isNotBlank() &&
                        (channelIdsFilter.isEmpty() || channelIdsFilter.contains(key) || key.endsWith(".tr")) &&
                        UrlSecurityValidator.isSafePlaylistUrl(url)
                    ) {
                        grouped.getOrPut(key) { mutableListOf() }.add(
                            IptvOrgLogoRecord(
                                channelId = channelId.trim(),
                                feed = feed.trim(),
                                url = url.trim(),
                                format = format.trim(),
                                width = width,
                                height = height,
                                inUse = inUse,
                                tags = tags
                            )
                        )
                    }
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            Log.w("SmartLogoResolver", "parseLogosFile error: ${e.message}")
        }
        return grouped
    }

    internal fun parseGithubBackupTree(file: File): Map<String, List<String>> {
        val map = HashMap<String, MutableList<String>>()
        try {
            JsonReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_OBJECT) return map
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (key == "tree" && reader.peek() == JsonToken.BEGIN_ARRAY) {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                reader.skipValue()
                                continue
                            }
                            reader.beginObject()
                            var path = ""
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "path" -> if (reader.peek() == JsonToken.STRING) path = reader.nextString() else reader.skipValue()
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            val lower = path.lowercase(Locale.ROOT)
                            if (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".svg")) {
                                val fileName = path.substringAfterLast('/').substringBeforeLast('.')
                                val slug = normalizeRepoSlug(fileName)
                                if (slug.isNotBlank()) {
                                    map.getOrPut(slug) { mutableListOf() }.add(path)
                                }
                            }
                        }
                        reader.endArray()
                    } else {
                        reader.skipValue()
                    }
                }
                reader.endObject()
            }
        } catch (_: Exception) {
        }
        return map
    }

    private suspend fun fetchFileWithConditionalCache(
        url: String,
        sourceName: String,
        forceRefresh: Boolean,
        maxAgeMs: Long = API_CACHE_FRESHNESS_MS,
        acceptHeader: String = "application/json"
    ): File? {
        if (!UrlSecurityValidator.isSafePlaylistUrl(url)) return null
        val dir = apiCacheDir ?: return null
        val targetFile = File(dir, "${sha256Short(url)}.json")
        val now = System.currentTimeMillis()
        val cachedMeta = sourceCacheDao?.getByUrl(url)

        if (!forceRefresh &&
            targetFile.exists() &&
            targetFile.length() > 16L &&
            cachedMeta != null &&
            (now - cachedMeta.lastFetchedAt) < maxAgeMs
        ) {
            return targetFile
        }

        return try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "NisanTV/2.0 (Android; SmartLogoSync)")
                .header("Accept", acceptHeader)

            if (targetFile.exists()) {
                cachedMeta?.etag?.takeIf { it.isNotBlank() }?.let {
                    reqBuilder.header("If-None-Match", it)
                }
                cachedMeta?.lastModified?.takeIf { it.isNotBlank() }?.let {
                    reqBuilder.header("If-Modified-Since", it)
                }
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                if (code == 304 && targetFile.exists()) {
                    cachedMeta?.let {
                        sourceCacheDao?.upsert(
                            it.copy(
                                lastFetchedAt = now,
                                lastStatusCode = 304,
                                isHealthy = true,
                                lastError = ""
                            )
                        )
                    }
                    return targetFile
                }

                if (!resp.isSuccessful) {
                    sourceCacheDao?.upsert(
                        SourceCacheEntity(
                            url = url,
                            sourceName = sourceName,
                            etag = cachedMeta?.etag,
                            lastModified = cachedMeta?.lastModified,
                            lastFetchedAt = now,
                            lastStatusCode = code,
                            itemCount = cachedMeta?.itemCount ?: 0,
                            contentHash = cachedMeta?.contentHash ?: "",
                            isHealthy = false,
                            lastError = "HTTP $code"
                        )
                    )
                    return if (targetFile.exists()) targetFile else null
                }

                val contentLength = resp.body?.contentLength() ?: -1L
                if (contentLength > MAX_API_FILE_BYTES) {
                    return if (targetFile.exists()) targetFile else null
                }

                val stream = resp.body?.byteStream() ?: return if (targetFile.exists()) targetFile else null
                val tempFile = File(dir, "${sha256Short(url)}.tmp")
                var totalBytes = 0L
                FileOutputStream(tempFile).use { out ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_API_FILE_BYTES) {
                            tempFile.delete()
                            return if (targetFile.exists()) targetFile else null
                        }
                        out.write(buffer, 0, read)
                    }
                }

                if (totalBytes > 16L) {
                    if (targetFile.exists()) targetFile.delete()
                    tempFile.renameTo(targetFile)
                    sourceCacheDao?.upsert(
                        SourceCacheEntity(
                            url = url,
                            sourceName = sourceName,
                            etag = resp.header("ETag"),
                            lastModified = resp.header("Last-Modified"),
                            lastFetchedAt = now,
                            lastStatusCode = code,
                            itemCount = (totalBytes / 1024L).toInt(),
                            contentHash = totalBytes.toString(),
                            isHealthy = true,
                            lastError = ""
                        )
                    )
                    targetFile
                } else {
                    tempFile.delete()
                    if (targetFile.exists()) targetFile else null
                }
            }
        } catch (e: Exception) {
            sourceCacheDao?.upsert(
                SourceCacheEntity(
                    url = url,
                    sourceName = sourceName,
                    etag = cachedMeta?.etag,
                    lastModified = cachedMeta?.lastModified,
                    lastFetchedAt = now,
                    lastStatusCode = 0,
                    itemCount = cachedMeta?.itemCount ?: 0,
                    isHealthy = false,
                    lastError = e.message ?: "Bağlantı hatası"
                )
            )
            if (targetFile.exists()) targetFile else null
        }
    }

    private suspend fun recordSourceAttributions(
        channelsFile: File?,
        feedsFile: File?,
        logosFile: File?,
        backupFile: File?
    ) {
        val dao = v2CatalogDao ?: return
        try {
            val now = System.currentTimeMillis()
            val specs = listOf(
                Triple("iptv-org Channels (CC0)", channelsApiUrl, channelsFile != null),
                Triple("iptv-org Feeds (CC0)", feedsApiUrl, feedsFile != null),
                Triple("iptv-org Logos (CC0)", logosApiUrl, logosFile != null),
                Triple("IPTVtuner/TV-Logos (Backup)", IPTVTUNER_REPO_WEB, backupFile != null)
            )
            val rows = specs.mapIndexed { idx, (name, url, ok) ->
                SourceRegistryEntity(
                    sourceId = "logo_${sha256Short(url)}",
                    name = name,
                    url = url,
                    kind = if (url.contains("github.com/IPTVtuner")) "LOGO_REPO" else "LOGO_API",
                    priority = 1 + idx,
                    reliability = if (ok) 0.96f else 0.75f,
                    isEnabled = true,
                    isGlobalPool = false,
                    lastSyncAt = now,
                    lastStatusCode = if (ok) 200 else 0,
                    itemCount = if (ok) 1 else 0
                )
            }
            dao.upsertSources(rows)
        } catch (_: Exception) {
        }
    }

    private fun normalizeStrictName(raw: String): String {
        return M3uParser.foldTurkishChars(raw.lowercase(Locale.ROOT))
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*]"), " ")
            .replace("8,5", "85")
            .replace("8.5", "85")
            .replace(Regex("\\b(hd|fhd|uhd|sd|4k|1080p|720p|canli|live)\\b"), " ")
            .replace(Regex("[^a-z0-9]"), "")
            .trim()
    }

    private fun normalizeRepoSlug(raw: String): String {
        return ChannelBrandRegistry.normalizeBrandKey(raw)
    }

    private fun encodeRepoPath(repoPath: String): String {
        return repoPath.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun detectFormatFromUrl(url: String): String {
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        return when {
            path.endsWith(".svg") -> "SVG"
            path.endsWith(".webp") -> "WEBP"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "JPEG"
            path.endsWith(".png") -> "PNG"
            else -> ""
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

    private fun safeNextBoolean(reader: JsonReader): Boolean? {
        return when (reader.peek()) {
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun safeNextInt(reader: JsonReader): Int {
        return when (reader.peek()) {
            JsonToken.NUMBER -> try { reader.nextInt() } catch (_: Exception) { 0 }
            JsonToken.STRING -> reader.nextString().toIntOrNull() ?: 0
            else -> {
                reader.skipValue()
                0
            }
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
