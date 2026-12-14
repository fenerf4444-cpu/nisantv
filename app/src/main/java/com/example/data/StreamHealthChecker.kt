package com.example.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class StreamHealthChecker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val database = AppDatabase.getDatabase(applicationContext)
        val settings = SettingsManager(applicationContext)
        val autoSyncEnabled = try { settings.isAutoSyncEnabled.first() } catch (_: Exception) { true }
        val isDataSaver = try { settings.isDataSaverEnabled.first() } catch (_: Exception) { false }
        val includeIntl = try { settings.isInternationalEnabled.first() } catch (_: Exception) { false }

        val channelDao = database.channelDao()
        val healthDao = database.streamHealthDao()
        val v3SyncDao = database.v3SyncDao()

        // 1. Incremental IPTV Nexus index.json + changes.json delta sync when auto-sync is enabled
        if (autoSyncEnabled) {
            try {
                val repo = ChannelRepository(
                    context = applicationContext,
                    channelDao = channelDao,
                    epgDao = database.epgDao(),
                    streamHealthDao = healthDao,
                    sourceCacheDao = database.sourceCacheDao(),
                    v2CatalogDao = database.v2CatalogDao(),
                    v2TelemetryDao = database.v2TelemetryDao(),
                    logoRegistryDao = database.logoRegistryDao(),
                    v3SyncDao = v3SyncDao
                )
                repo.runIncrementalNexusSync(includeInternational = includeIntl)
            } catch (_: Exception) {
            }
        }

        val verifier = StreamHealthVerifier()
        val semaphore = Semaphore(permits = if (isDataSaver) 2 else 3)

        val channels = try {
            channelDao.getAllChannels().first()
        } catch (_: Exception) {
            emptyList()
        }

        if (channels.isEmpty()) return@withContext Result.success()

        val now = System.currentTimeMillis()
        val existingHealth = healthDao.getAllSync().associateBy { it.url }.toMutableMap()
        val maxBatch = if (isDataSaver) 25 else 75

        val candidatesToCheck = channels
            .filter { ch ->
                val h = existingHealth[ch.url]
                ch.url.isNotBlank() && (h == null || (now - h.lastCheckedAt) > 10 * 60_000L)
            }
            .take(maxBatch)

        coroutineScope {
            candidatesToCheck.map { channel ->
                async {
                    semaphore.withPermit {
                        val urls = channel.getAllStreamUrls().take(if (isDataSaver) 2 else 3)
                        val updatedEntities = mutableListOf<StreamHealthEntity>()

                        for (url in urls) {
                            val current = existingHealth[url]
                            if (StreamQualityScorer.isCircuitOpen(current, now)) {
                                continue
                            }
                            val probeTime = System.currentTimeMillis()
                            val report = verifier.probeStream(url)
                            val verified = verifier.buildHealthFromReport(
                                report = report,
                                channelId = channel.id,
                                sourceName = channel.sourceName,
                                existing = current,
                                nowMs = probeTime,
                                sourceId = channel.sourceId.ifBlank { "worker" }
                            )
                            updatedEntities.add(verified)
                            try {
                                v3SyncDao.insertPlaybackTest(
                                    report.toPlaybackTestEntity(
                                        channelId = channel.id,
                                        sourceId = channel.sourceId.ifBlank { "worker" },
                                        nowMs = probeTime
                                    )
                                )
                            } catch (_: Exception) {
                            }
                        }

                        if (updatedEntities.isNotEmpty()) {
                            val updateNow = System.currentTimeMillis()
                            healthDao.upsertAll(updatedEntities)
                            val healthMapForChannel = existingHealth + updatedEntities.associateBy { it.url }
                            val ranked = StreamQualityScorer.rankUrls(
                                urls = channel.getAllStreamUrls(),
                                healthByUrl = healthMapForChannel,
                                nowMs = updateNow
                            )
                            val primary = ranked.firstOrNull() ?: channel.url
                            val backups = if (ranked.size > 1) ranked.drop(1).joinToString("|") else ""
                            val bestHealth = healthMapForChannel[primary]
                            val urlHealths = ranked.mapNotNull { healthMapForChannel[it] }
                            val anyPlayable = urlHealths.any { h ->
                                h.successCount > 0 && !StreamQualityScorer.isKnownInactive(h, updateNow)
                            }
                            val allDead = ranked.isNotEmpty() &&
                                urlHealths.size == ranked.size &&
                                urlHealths.all { StreamQualityScorer.isKnownInactive(it, updateNow) }
                            val anyGeo = urlHealths.any {
                                it.geoStatus == "GEO_BLOCKED" || it.lastHttpStatus == 403 || it.lastHttpStatus == 451
                            }

                            val derivedStatus = when {
                                ranked.isEmpty() && channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                                ranked.isEmpty() -> ChannelStreamStatus.NO_STREAM
                                anyPlayable -> ChannelStreamStatus.WORKING
                                allDead && anyGeo -> ChannelStreamStatus.REGIONAL_RESTRICTION
                                allDead && channel.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                                allDead -> ChannelStreamStatus.TEMPORARILY_UNREACHABLE
                                else -> ChannelStreamStatus.VERIFYING
                            }
                            val score = bestHealth?.qualityScore ?: channel.qualityScore

                            channelDao.updateRankedUrlsAndStatus(
                                channelId = channel.id,
                                primaryUrl = primary,
                                backupUrls = backups,
                                score = score,
                                isWorking = (derivedStatus == ChannelStreamStatus.WORKING),
                                streamStatus = derivedStatus,
                                verificationStatus = "VERIFIED",
                                lastUpdated = updateNow
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        Result.success()
    }
}
