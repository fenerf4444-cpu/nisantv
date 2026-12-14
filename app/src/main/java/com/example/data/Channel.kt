package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class Channel(
    @PrimaryKey val id: String, // tvg-id, falling back to canonical key if empty
    val name: String,
    val groupName: String, // e.g., Genel, Spor, Haber, Sinema, Dizi, Belgesel, Müzik, Çocuk, Yerel, Dünya, Radyo, Yetişkin
    val url: String,
    val logoUrl: String? = null,
    val isFavorite: Boolean = false,
    val channelNumber: Int = 0, // Assigned for keypad d-pad navigation
    val isWorking: Boolean = true, // False if verified offline
    val quality: String = "1080p FHD", // e.g. "4K UHD", "1080p FHD", "720p HD", "HD", "SD"
    val language: String = "TR",
    val backupUrls: String = "", // Pipe-separated deduplicated fallback stream URLs
    val country: String = "TR",
    val contentType: String = "LIVE", // LIVE, VOD, RADIO
    val feed: String = "",
    val sourceName: String = "Yerleşik",
    val qualityScore: Float = 55f,
    val streamStatus: String = ChannelStreamStatus.VERIFYING,
    val officialWebUrl: String = "",
    val sourceId: String = "built_in",
    val lastUpdated: Long = 0L,
    val verificationStatus: String = "UNVERIFIED",
    val isNewDiscovery: Boolean = false
) {
    fun getAllStreamUrls(): List<String> {
        val urls = LinkedHashSet<String>()
        val seenCanonical = HashSet<String>()

        fun addIfUnique(raw: String) {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return
            val upgraded = UrlSecurityValidator.preferHttps(trimmed)
            if (!UrlSecurityValidator.isSafeStreamUrl(upgraded)) return
            val canonical = UrlSecurityValidator.canonicalizeStreamUrl(upgraded)
            if (seenCanonical.add(canonical)) {
                urls.add(upgraded)
            }
        }

        if (url.isNotBlank()) addIfUnique(url)
        if (backupUrls.isNotBlank()) {
            backupUrls.split("|").forEach { addIfUnique(it) }
        }
        return urls.toList()
    }
}
