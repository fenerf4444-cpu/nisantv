package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface EpgDao {
    @Query("SELECT * FROM epg_programs WHERE channelTvgId = :tvgId ORDER BY startTime ASC")
    suspend fun getProgramsForChannel(tvgId: String): List<EpgProgram>

    @Query("SELECT * FROM epg_programs WHERE channelTvgId = :tvgId AND startTime <= :currentTime AND endTime > :currentTime LIMIT 1")
    suspend fun getCurrentProgram(tvgId: String, currentTime: Long): EpgProgram?

    @Query("SELECT * FROM epg_programs WHERE channelTvgId = :tvgId AND startTime > :currentTime ORDER BY startTime ASC LIMIT 1")
    suspend fun getNextProgram(tvgId: String, currentTime: Long): EpgProgram?

    @Query("SELECT * FROM epg_programs WHERE startTime <= :currentTime AND endTime > :currentTime")
    suspend fun getAllCurrentPrograms(currentTime: Long): List<EpgProgram>

    @Query("SELECT * FROM epg_programs WHERE startTime > :currentTime ORDER BY startTime ASC")
    suspend fun getAllUpcomingPrograms(currentTime: Long): List<EpgProgram>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<EpgProgram>)

    @Query("DELETE FROM epg_programs WHERE endTime < :cutoff")
    suspend fun clearOldPrograms(cutoff: Long)

    @Query("DELETE FROM epg_programs")
    suspend fun deleteAllPrograms()

    @Query("SELECT COUNT(*) FROM epg_programs")
    suspend fun getProgramCount(): Int
}
