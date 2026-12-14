package com.example.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "source_registry")
data class SourceRegistryEntity(
    @PrimaryKey val sourceId: String,
    val name: String,
    val url: String,
    val kind: String = "M3U", // M3U, JSON, EPG
    val priority: Int = 5,
    val reliability: Float = 0.8f,
    val isEnabled: Boolean = true,
    val isGlobalPool: Boolean = false,
    val lastSyncAt: Long = 0L,
    val lastStatusCode: Int = 0,
    val itemCount: Int = 0,
    val lastError: String = ""
)

@Entity(tableName = "stream_candidates")
data class StreamCandidateEntity(
    @PrimaryKey val candidateUrl: String,
    val channelId: String,
    val sourceName: String = "Bilinmeyen",
    val protocol: String = "HLS", // HLS, DASH, MP4, AUDIO
    val isPrimary: Boolean = false,
    val isDisabled: Boolean = false,
    val disableReason: String = "",
    val priorityOrder: Int = 0,
    val addedAt: Long = 0L,
    val sourceId: String = "unknown",
    val lastUpdated: Long = 0L,
    val verificationStatus: String = "UNVERIFIED",
    val bitrateBps: Long = 0L,
    val resolution: String = "",
    val codec: String = ""
)

@Entity(tableName = "playback_sessions")
data class PlaybackSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val channelId: String,
    val streamUrl: String,
    val startedAt: Long,
    val endedAt: Long = 0L,
    val firstFrameMs: Long = 0L,
    val bufferingCount: Int = 0,
    val totalBufferingMs: Long = 0L,
    val resolution: String = "",
    val bitrateBps: Long = 0L,
    val deviceFormFactor: String = "TV",
    val endedCleanly: Boolean = true
)

@Entity(tableName = "playback_errors")
data class PlaybackErrorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val channelId: String,
    val streamUrl: String,
    val errorCode: Int = 0,
    val httpStatus: Int = 0,
    val errorCategory: String = "NETWORK",
    val message: String = "",
    val occurredAt: Long = 0L
)

@Entity(tableName = "channel_aliases")
data class ChannelAliasEntity(
    @PrimaryKey val aliasKey: String,
    val canonicalChannelId: String,
    val displayName: String,
    val confidence: Float = 1.0f,
    val isAmbiguous: Boolean = false,
    val needsManualReview: Boolean = false
)

@Entity(tableName = "channel_categories")
data class ChannelCategoryEntity(
    @PrimaryKey val categoryId: String,
    val label: String,
    val sortOrder: Int = 0,
    val channelCount: Int = 0
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val channelId: String,
    val addedAt: Long = 0L
)

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val channelId: String,
    val lastWatchedAt: Long = 0L,
    val watchCount: Int = 1,
    val lastStreamUrl: String = ""
)

@Entity(tableName = "device_profiles")
data class DeviceProfileEntity(
    @PrimaryKey val id: String = "current",
    val formFactor: String = "TV",
    val sdkInt: Int = 0,
    val totalRamMb: Long = 0L,
    val hardwareCodecs: String = "",
    val softwareCodecs: String = "",
    val screenResolution: String = "",
    val networkType: String = "WIFI",
    val updatedAt: Long = 0L
)

@Entity(tableName = "channel_sources")
data class ChannelSourceEntity(
    @PrimaryKey val id: String, // "${channelId}::${sourceId}"
    val channelId: String,
    val sourceId: String,
    val sourceName: String,
    val externalChannelId: String = "",
    val feed: String = "",
    val lastUpdated: Long = 0L,
    val verificationStatus: String = "UNVERIFIED"
)

@Entity(tableName = "stream_playback_tests")
data class StreamPlaybackTestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val channelId: String,
    val streamUrl: String,
    val stageReached: Int = 1,
    val stageName: String = "DNS_URL",
    val dnsResolved: Boolean = false,
    val httpStatus: Int = 0,
    val manifestValid: Boolean = false,
    val mediaPlaylistValid: Boolean = false,
    val segmentBytesRead: Int = 0,
    val resolution: String = "",
    val videoCodec: String = "",
    val audioCodec: String = "",
    val firstFrameMs: Long = 0L,
    val bufferingCount: Int = 0,
    val succeeded: Boolean = false,
    val errorReason: String = "",
    val sourceId: String = "unknown",
    val lastUpdated: Long = 0L,
    val verificationStatus: String = "UNVERIFIED"
)

@Entity(tableName = "source_sync_history")
data class SourceSyncHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceId: String,
    val sourceName: String,
    val generatedAt: String = "",
    val syncedAt: Long = 0L,
    val channelsTotal: Int = 0,
    val newlyDiscovered: Int = 0,
    val updatedCount: Int = 0,
    val failedCount: Int = 0,
    val httpStatus: Int = 0,
    val durationMs: Long = 0L,
    val succeeded: Boolean = true,
    val errorMessage: String = "",
    val lastUpdated: Long = 0L,
    val verificationStatus: String = "VERIFIED"
)

@Entity(tableName = "regional_availability")
data class RegionalAvailabilityEntity(
    @PrimaryKey val channelId: String,
    val country: String = "TR",
    val isGeoBlocked: Boolean = false,
    val allowedRegions: String = "",
    val blockedRegions: String = "",
    val sourceId: String = "iptv_nexus_regional",
    val lastUpdated: Long = 0L,
    val verificationStatus: String = "UNVERIFIED"
)

@Dao
interface V2CatalogDao {
    @Query("SELECT * FROM source_registry ORDER BY priority ASC")
    fun observeSourceRegistry(): Flow<List<SourceRegistryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSources(sources: List<SourceRegistryEntity>)

    @Query("SELECT * FROM stream_candidates WHERE channelId = :channelId AND isDisabled = 0 ORDER BY priorityOrder ASC")
    suspend fun getActiveCandidatesForChannel(channelId: String): List<StreamCandidateEntity>

    @Query("SELECT * FROM stream_candidates WHERE channelId = :channelId ORDER BY priorityOrder ASC")
    suspend fun getAllCandidatesForChannel(channelId: String): List<StreamCandidateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCandidates(candidates: List<StreamCandidateEntity>)

    @Query("UPDATE stream_candidates SET isDisabled = :disabled, disableReason = :reason WHERE candidateUrl = :url")
    suspend fun setCandidateDisabled(url: String, disabled: Boolean, reason: String)

    @Query("DELETE FROM stream_candidates WHERE sourceId = :sourceId")
    suspend fun deleteCandidatesBySourceId(sourceId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAliases(aliases: List<ChannelAliasEntity>)

    @Query("SELECT * FROM channel_aliases WHERE needsManualReview = 1")
    fun observeAmbiguousAliases(): Flow<List<ChannelAliasEntity>>

    @Query("SELECT * FROM channel_aliases")
    suspend fun getAllAliasesSync(): List<ChannelAliasEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategories(categories: List<ChannelCategoryEntity>)

    @Query("SELECT * FROM channel_categories ORDER BY sortOrder ASC")
    fun observeCategories(): Flow<List<ChannelCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(fav: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE channelId = :channelId")
    suspend fun removeFavorite(channelId: String)

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun getAllFavoritesSync(): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchHistory(entry: WatchHistoryEntity)

    @Query("SELECT * FROM watch_history WHERE channelId = :channelId LIMIT 1")
    suspend fun getWatchHistoryForChannel(channelId: String): WatchHistoryEntity?

    @Query("SELECT * FROM watch_history ORDER BY lastWatchedAt DESC LIMIT 30")
    fun observeRecentWatchHistory(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history")
    suspend fun getAllWatchHistorySync(): List<WatchHistoryEntity>

    @Query("DELETE FROM watch_history")
    suspend fun clearWatchHistory()
}

@Dao
interface V3SyncDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannelSources(sources: List<ChannelSourceEntity>)

    @Query("SELECT * FROM channel_sources WHERE channelId = :channelId")
    suspend fun getSourcesForChannel(channelId: String): List<ChannelSourceEntity>

    @Query("SELECT * FROM channel_sources WHERE sourceId = :sourceId")
    suspend fun getChannelsForSource(sourceId: String): List<ChannelSourceEntity>

    @Query("DELETE FROM channel_sources WHERE sourceId = :sourceId")
    suspend fun deleteChannelSourcesBySource(sourceId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaybackTest(test: StreamPlaybackTestEntity)

    @Query("SELECT * FROM stream_playback_tests ORDER BY lastUpdated DESC LIMIT 100")
    fun observeRecentPlaybackTests(): Flow<List<StreamPlaybackTestEntity>>

    @Query("SELECT * FROM stream_playback_tests WHERE channelId = :channelId ORDER BY lastUpdated DESC LIMIT 20")
    suspend fun getPlaybackTestsForChannel(channelId: String): List<StreamPlaybackTestEntity>

    @Query("DELETE FROM stream_playback_tests WHERE lastUpdated < :cutoff")
    suspend fun pruneOldPlaybackTests(cutoff: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncHistory(entry: SourceSyncHistoryEntity)

    @Query("SELECT * FROM source_sync_history ORDER BY syncedAt DESC LIMIT 50")
    fun observeSyncHistory(): Flow<List<SourceSyncHistoryEntity>>

    @Query("SELECT * FROM source_sync_history ORDER BY syncedAt DESC LIMIT 50")
    suspend fun getSyncHistorySync(): List<SourceSyncHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegionalAvailability(items: List<RegionalAvailabilityEntity>)

    @Query("SELECT * FROM regional_availability")
    fun observeRegionalAvailability(): Flow<List<RegionalAvailabilityEntity>>

    @Query("SELECT * FROM regional_availability WHERE channelId = :channelId LIMIT 1")
    suspend fun getRegionalAvailability(channelId: String): RegionalAvailabilityEntity?

    @Query("SELECT * FROM regional_availability")
    suspend fun getAllRegionalAvailabilitySync(): List<RegionalAvailabilityEntity>
}

@Dao
interface V2TelemetryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaybackSession(session: PlaybackSessionEntity): Long

    @Query("SELECT * FROM playback_sessions ORDER BY startedAt DESC LIMIT 50")
    fun observeRecentSessions(): Flow<List<PlaybackSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaybackError(error: PlaybackErrorEntity)

    @Query("SELECT * FROM playback_errors ORDER BY occurredAt DESC LIMIT 60")
    fun observeRecentErrors(): Flow<List<PlaybackErrorEntity>>

    @Query("DELETE FROM playback_errors WHERE occurredAt < :cutoff")
    suspend fun pruneOldErrors(cutoff: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeviceProfile(profile: DeviceProfileEntity)

    @Query("SELECT * FROM device_profiles WHERE id = 'current' LIMIT 1")
    fun observeDeviceProfile(): Flow<DeviceProfileEntity?>
}

@Entity(tableName = "verified_logos")
data class VerifiedLogoEntity(
    @PrimaryKey val channelId: String,
    val canonicalIptvOrgId: String = "",
    val feedId: String = "",
    val country: String = "TR",
    val activeLogoUrl: String = "",
    val lastWorkingLogoUrl: String = "",
    val candidateUrls: String = "",
    val format: String = "",
    val sourceKind: String = "",
    val isInUse: Boolean = false,
    val isVerified: Boolean = false,
    val lastHttpStatus: Int = 0,
    val failureCount: Int = 0,
    val lastCheckedAt: Long = 0L,
    val lastVerifiedAt: Long = 0L
)

@Dao
interface LogoRegistryDao {
    @Query("SELECT * FROM verified_logos")
    fun observeAllLogos(): Flow<List<VerifiedLogoEntity>>

    @Query("SELECT * FROM verified_logos")
    suspend fun getAllLogosSync(): List<VerifiedLogoEntity>

    @Query("SELECT * FROM verified_logos WHERE channelId = :channelId LIMIT 1")
    suspend fun getByChannelId(channelId: String): VerifiedLogoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logos: List<VerifiedLogoEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(logo: VerifiedLogoEntity)
}
