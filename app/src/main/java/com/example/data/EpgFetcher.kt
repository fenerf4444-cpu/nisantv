package com.example.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

class EpgFetcher(
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val sourceCacheDao: SourceCacheDao? = null,
    private val epgSourcesOverride: List<String>? = null
) {

    private val defaultEpgSources = listOf(
        "https://dearbulut.github.io/iptv/epg/tr.xml.gz",
        "https://dearbulut.github.io/iptv/epg/guide.xml.gz",
        "https://iptv-epg.org/files/epg-tr.xml.gz"
    )

    suspend fun fetchAndMergeEpg(channels: List<Channel>): List<EpgProgram> = withContext(Dispatchers.IO) {
        val sources = epgSourcesOverride ?: defaultEpgSources
        val channelByLookup = buildChannelLookupMap(channels)
        val allowedIds = buildAllowedIdSet(channels)

        val collectedByChannel = mutableMapOf<String, MutableList<EpgProgram>>()

        for (epgUrl in sources) {
            if (!UrlSecurityValidator.isSafePlaylistUrl(epgUrl)) continue
            try {
                val cached = sourceCacheDao?.getByUrl(epgUrl)
                val reqBuilder = Request.Builder()
                    .url(epgUrl)
                    .header("User-Agent", "NisanTV/3.0 (Android; IPTV)")
                if (!cached?.etag.isNullOrBlank()) {
                    reqBuilder.header("If-None-Match", cached!!.etag!!)
                }
                if (!cached?.lastModified.isNullOrBlank()) {
                    reqBuilder.header("If-Modified-Since", cached!!.lastModified!!)
                }

                okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.code == 304) {
                        cached?.let {
                            sourceCacheDao?.upsert(
                                it.copy(
                                    lastFetchedAt = System.currentTimeMillis(),
                                    lastStatusCode = 304,
                                    isHealthy = true,
                                    lastError = ""
                                )
                            )
                        }
                        return@use
                    }
                    if (response.isSuccessful) {
                        val stream = response.body?.byteStream() ?: return@use
                        val isGzip = epgUrl.endsWith(".gz", ignoreCase = true) ||
                            response.header("Content-Encoding")?.contains("gzip", ignoreCase = true) == true
                        val parsed = EpgParser.parseStream(
                            inputStream = stream,
                            isGzipped = isGzip,
                            allowedChannelIds = allowedIds,
                            maxPrograms = 4000
                        )
                        parsed.forEach { prog ->
                            val rawLower = prog.channelTvgId.lowercase(Locale.ROOT)
                            val matchedChannel = channelByLookup[rawLower]
                                ?: channelByLookup[rawLower.substringBefore('@')]
                                ?: channelByLookup[rawLower.substringBefore('.')]
                            val targetId = matchedChannel?.id ?: prog.channelTvgId
                            val mappedProg = prog.copy(channelTvgId = targetId)
                            collectedByChannel.getOrPut(targetId.lowercase(Locale.ROOT)) { mutableListOf() }
                                .add(mappedProg)
                        }
                        sourceCacheDao?.upsert(
                            SourceCacheEntity(
                                url = epgUrl,
                                sourceName = "IPTV Nexus XMLTV EPG",
                                etag = response.header("ETag"),
                                lastModified = response.header("Last-Modified"),
                                lastFetchedAt = System.currentTimeMillis(),
                                lastStatusCode = response.code,
                                itemCount = parsed.size,
                                isHealthy = true,
                                lastError = ""
                            )
                        )
                    } else {
                        sourceCacheDao?.upsert(
                            SourceCacheEntity(
                                url = epgUrl,
                                sourceName = "IPTV Nexus XMLTV EPG",
                                etag = cached?.etag,
                                lastModified = cached?.lastModified,
                                lastFetchedAt = System.currentTimeMillis(),
                                lastStatusCode = response.code,
                                isHealthy = false,
                                lastError = "HTTP ${response.code}"
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w("EpgFetcher", "EPG fetch skipped for $epgUrl: ${e.message}")
            }
        }

        // Strict V3 honesty: NEVER fabricate placeholder programs when real XMLTV data is unavailable.
        val finalPrograms = mutableListOf<EpgProgram>()
        collectedByChannel.values.forEach { list ->
            finalPrograms.addAll(list.distinctBy { "${it.channelTvgId}|${it.startTime}|${it.title}" })
        }
        finalPrograms
    }

    private fun buildAllowedIdSet(channels: List<Channel>): Set<String> {
        val set = HashSet<String>()
        for (ch in channels) {
            set.add(ch.id)
            set.add(ch.id.substringBefore('@'))
            set.add(ch.id.substringBefore('.'))
            set.add(M3uParser.normalizeKey(ch.name))
            if (ch.id.equals("nowtv.tr", ignoreCase = true)) {
                set.add("NOW.tr")
                set.add("NOWTV.tr")
                set.add("Fox.tr")
            }
        }
        return set.filter { it.isNotBlank() }.toSet()
    }

    private fun buildChannelLookupMap(channels: List<Channel>): Map<String, Channel> {
        val map = HashMap<String, Channel>()
        for (ch in channels) {
            val idLow = ch.id.lowercase(Locale.ROOT)
            map[idLow] = ch
            map.putIfAbsent(idLow.substringBefore('@'), ch)
            map.putIfAbsent(idLow.substringBefore('.'), ch)
            if (ch.id.equals("nowtv.tr", ignoreCase = true)) {
                map["now.tr"] = ch
                map["nowtv.tr"] = ch
                map["fox.tr"] = ch
            }
        }
        return map
    }
}
