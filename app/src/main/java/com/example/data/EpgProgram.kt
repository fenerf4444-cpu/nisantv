package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "epg_programs")
data class EpgProgram(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelTvgId: String, // Maps to channel.id (tvg-id)
    val title: String,
    val startTime: Long, // Epoch millis
    val endTime: Long, // Epoch millis
    val description: String? = null
)
