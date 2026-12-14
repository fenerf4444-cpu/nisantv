package com.example.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "stream_health")
data class StreamHealthEntity(
    @PrimaryKey val url: String,
    val channelId: String,
    val sourceName: String = "Bilinmeyen",
    val lastCheckedAt: Long = 0L,
    val lastSuccessAt: Long = 0L,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastHttpStatus: Int = 0,
    val firstFrameTimeMs: Long = 0L,
    val avgBufferingMs: Long = 0L,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val resolution: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val bitrateBps: Long = 0L,
    val sourceReliability: Float = 0.7f,
    val geoStatus: String = "UNKNOWN", // ACCESSIBLE, GEO_BLOCKED, UNKNOWN
    val qualityScore: Float = 55f,
    val circuitOpenUntil: Long = 0L,
    val lastErrorReason: String = "",
    val healthState: String = "UNKNOWN", // HEALTHY, DEGRADED, UNHEALTHY, GEO_BLOCKED, UNSUPPORTED_FORMAT, UNKNOWN
    val retryAfterUntil: Long = 0L,
    val uptimeRatio: Float = 0f,
    val deviceCompatibilityScore: Float = 100f,
    val lastUpdated: Long = 0L,
    val sourceId: String = "unknown",
    val verificationStatus: String = "UNVERIFIED"
)

@Entity(tableName = "source_caches")
data class SourceCacheEntity(
    @PrimaryKey val url: String,
    val sourceName: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastFetchedAt: Long = 0L,
    val lastStatusCode: Int = 0,
    val itemCount: Int = 0,
    val contentHash: String = "",
    val isHealthy: Boolean = true,
    val lastError: String = ""
)

@Dao
interface StreamHealthDao {
    @Query("SELECT * FROM stream_health ORDER BY qualityScore DESC")
    fun observeAllHealth(): Flow<List<StreamHealthEntity>>

    @Query("SELECT * FROM stream_health WHERE channelId = :channelId ORDER BY qualityScore DESC")
    suspend fun getHealthForChannel(channelId: String): List<StreamHealthEntity>

    @Query("SELECT * FROM stream_health WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): StreamHealthEntity?

    @Query("SELECT * FROM stream_health WHERE url IN (:urls)")
    suspend fun getByUrls(urls: List<String>): List<StreamHealthEntity>

    @Query("SELECT * FROM stream_health")
    suspend fun getAllSync(): List<StreamHealthEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: StreamHealthEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<StreamHealthEntity>)

    @Query("DELETE FROM stream_health WHERE lastCheckedAt < :cutoff AND successCount = 0")
    suspend fun pruneStaleFailedEntries(cutoff: Long)
}

@Dao
interface SourceCacheDao {
    @Query("SELECT * FROM source_caches ORDER BY lastFetchedAt DESC")
    fun observeAllCaches(): Flow<List<SourceCacheEntity>>

    @Query("SELECT * FROM source_caches WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): SourceCacheEntity?

    @Query("SELECT * FROM source_caches")
    suspend fun getAllSync(): List<SourceCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cache: SourceCacheEntity)
}
