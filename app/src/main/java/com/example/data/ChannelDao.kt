package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels ORDER BY channelNumber ASC")
    fun getAllChannels(): Flow<List<Channel>>

    @Query("SELECT * FROM channels WHERE contentType = 'LIVE' ORDER BY channelNumber ASC")
    fun getLiveChannels(): Flow<List<Channel>>

    @Query("SELECT * FROM channels WHERE isFavorite = 1 ORDER BY channelNumber ASC")
    fun getFavoriteChannels(): Flow<List<Channel>>

    @Query("SELECT * FROM channels WHERE groupName = :groupName ORDER BY channelNumber ASC")
    fun getChannelsByGroup(groupName: String): Flow<List<Channel>>

    @Query("SELECT * FROM channels WHERE id IN (:ids)")
    suspend fun getChannelsByIds(ids: List<String>): List<Channel>

    @Query("SELECT * FROM channels WHERE name LIKE '%' || :query || '%' OR channelNumber = :numQuery ORDER BY channelNumber ASC")
    fun searchChannels(query: String, numQuery: Int = -1): Flow<List<Channel>>

    /**
     * Low-RAM paged query for large international/VOD catalogs.
     */
    @Query(
        """
        SELECT * FROM channels
        WHERE (:includeInternational = 1 OR country = 'TR' OR groupName = 'Dünya')
          AND (:includeVod = 1 OR contentType != 'VOD')
          AND (:hideDead = 0 OR isWorking = 1 OR streamStatus IN ('WORKING', 'VERIFYING'))
          AND (:showAdult = 1 OR groupName != 'Yetişkin')
        ORDER BY channelNumber ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getPagedChannels(
        includeInternational: Boolean,
        includeVod: Boolean,
        hideDead: Boolean,
        showAdult: Boolean,
        limit: Int,
        offset: Int
    ): List<Channel>

    @Query("SELECT * FROM channels ORDER BY channelNumber ASC")
    suspend fun getAllChannelsSync(): List<Channel>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<Channel>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannel(channel: Channel)

    @Transaction
    suspend fun replaceCatalogSafely(channels: List<Channel>) {
        if (channels.isEmpty()) return
        clearAllChannels()
        insertChannels(channels)
    }

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE id = :channelId")
    suspend fun updateFavorite(channelId: String, isFavorite: Boolean)

    @Query("UPDATE channels SET isWorking = :isWorking WHERE id = :channelId")
    suspend fun updateWorkingStatus(channelId: String, isWorking: Boolean)

    @Query("UPDATE channels SET streamStatus = :streamStatus, isWorking = :isWorking, verificationStatus = :verificationStatus, lastUpdated = :lastUpdated WHERE id = :channelId")
    suspend fun updateChannelStreamStatus(
        channelId: String,
        streamStatus: String,
        isWorking: Boolean,
        verificationStatus: String,
        lastUpdated: Long
    )

    @Query("UPDATE channels SET url = :primaryUrl, backupUrls = :backupUrls, qualityScore = :score, isWorking = :isWorking, streamStatus = :streamStatus, verificationStatus = :verificationStatus, lastUpdated = :lastUpdated WHERE id = :channelId")
    suspend fun updateRankedUrlsAndStatus(
        channelId: String,
        primaryUrl: String,
        backupUrls: String,
        score: Float,
        isWorking: Boolean,
        streamStatus: String,
        verificationStatus: String,
        lastUpdated: Long
    )

    @Query("UPDATE channels SET url = :primaryUrl, backupUrls = :backupUrls, qualityScore = :score, isWorking = :isWorking WHERE id = :channelId")
    suspend fun updateRankedUrls(
        channelId: String,
        primaryUrl: String,
        backupUrls: String,
        score: Float,
        isWorking: Boolean
    )

    @Query("DELETE FROM channels WHERE id = :channelId")
    suspend fun deleteChannelById(channelId: String)

    @Query("DELETE FROM channels")
    suspend fun clearAllChannels()

    @Query("SELECT COUNT(*) FROM channels")
    suspend fun getCount(): Int

    @Query("SELECT * FROM channels WHERE channelNumber = :num LIMIT 1")
    suspend fun getChannelByNumber(num: Int): Channel?

    @Query("SELECT * FROM channels WHERE id = :channelId LIMIT 1")
    suspend fun getChannelById(channelId: String): Channel?
}
