package com.example.data

import java.util.Locale

data class ChannelMetadataEntry(
    val id: String,
    val name: String,
    val country: String = "TR",
    val language: String = "TR",
    val isNsfw: Boolean = false,
    val logoUrl: String? = null,
    val feed: String = "",
    val altNames: List<String> = emptyList(),
    val officialWebUrl: String = ""
)

data class ChannelMergeReport(
    val channels: List<Channel>,
    val aliases: List<ChannelAliasEntity>,
    val channelSources: List<ChannelSourceEntity>,
    val ambiguousCount: Int
)

object ChannelIdentityEngine {

    /**
     * Distinct channel pairs that share prefixes/substrings and MUST NEVER be merged together.
     * Always scoped by country in resolveIdentityKey so international broadcasters (e.g., foreign NOW/FOX)
     * never collide with Turkish channels.
     */
    private val distinctProtectedKeys = setOf(
        "trt1", "trt2", "trt3", "trthaber", "trtspor", "trtsporyildiz", "trtbelgesel",
        "trtcocuk", "trtdiyanetcocuk", "trtmuzik", "trtturk", "trtavaz", "trtkurdi", "trtarabi", "trtworld",
        "kanald", "eurod",
        "show", "showmax", "showturk",
        "star", "eurostar",
        "atv", "atvavrupa", "a2", "apara", "ahaber", "aspor",
        "now", "nowtv",
        "tv8", "tv85",
        "htspor", "haberturk",
        "powertv", "powerturk",
        "kraltv", "kralpop"
    )

    private val trOnlyNowAliasKeys = setOf(
        "now",
        "nowtv",
        "nowturkiye",
        "nowtvturkiye",
        "nowfoxturkiye",
        "nowfoksturkiye",
        "foxturkiye",
        "foxtv",
        "fox"
    )

    private val specialtyFeedTokens = setOf(
        "avrupa", "euro", "europe", "int", "international", "germany", "de", "uk", "us", "usa", "asia"
    )

    fun extractChannelFeed(channel: Channel): String {
        val explicit = channel.feed.trim()
        if (explicit.isNotBlank()) return explicit
        val fromId = channel.id.substringAfter('@', "").trim()
        return fromId
    }

    fun isTurkishNowTvAlias(rawNameOrId: String, country: String): Boolean {
        if (!country.equals("TR", ignoreCase = true)) return false
        val base = rawNameOrId.substringBefore('@')
        val withoutDotCountry = if (base.contains('.')) base.substringBefore('.') else base
        val norm = M3uParser.normalizeKey(withoutDotCountry)
        if (trOnlyNowAliasKeys.contains(norm)) return true
        val folded = M3uParser.foldTurkishChars(withoutDotCountry.lowercase(Locale.ROOT))
            .replace(Regex("[^a-z0-9]"), "")
        return trOnlyNowAliasKeys.contains(folded)
    }

    fun resolveIdentityKey(
        channel: Channel,
        metadataMap: Map<String, ChannelMetadataEntry> = emptyMap(),
        ambiguousNormalizedNames: Set<String> = emptySet()
    ): String {
        val rawId = channel.id.trim()
        val baseId = rawId.substringBefore('@').lowercase(Locale.ROOT)
        val hasValidTvgId = baseId.contains(".") && !baseId.startsWith("ch_") && baseId.length > 4
        val mappedMeta = metadataMap[baseId]
        val country = (mappedMeta?.country ?: channel.country).uppercase(Locale.ROOT).ifBlank { "TR" }
        val countryTag = country.lowercase(Locale.ROOT)
        val rawFeed = extractChannelFeed(channel).lowercase(Locale.ROOT)
        val specialtyFeed = rawFeed.takeIf { it.isNotBlank() && specialtyFeedTokens.contains(it) }

        // Priority 1 & 2: Canonical channel ID + country + specialty feed
        if (hasValidTvgId) {
            if (isTurkishNowTvAlias(baseId, country)) {
                return if (specialtyFeed != null) "nowtv_tr_$specialtyFeed" else "nowtv_tr"
            }
            val rawIdKey = M3uParser.normalizeKey(baseId.substringBefore('.'))
            val normalizedFromId = if (country == "TR" && trOnlyNowAliasKeys.contains(rawIdKey)) {
                "nowtv"
            } else {
                rawIdKey
            }
            if (distinctProtectedKeys.contains(normalizedFromId)) {
                return if (specialtyFeed != null) {
                    "${normalizedFromId}_${countryTag}_$specialtyFeed"
                } else {
                    "${normalizedFromId}_$countryTag"
                }
            }
            return if (specialtyFeed != null) {
                "${baseId}_${countryTag}_$specialtyFeed"
            } else {
                "${baseId}_$countryTag"
            }
        }

        // Priority 3/4/5: Turkish NOW alias isolation + Normalized name matching
        if (isTurkishNowTvAlias(channel.name, country) || isTurkishNowTvAlias(rawId, country)) {
            return if (specialtyFeed != null) "nowtv_tr_$specialtyFeed" else "nowtv_tr"
        }

        val rawNormName = M3uParser.normalizeKey(channel.name)
        if (rawNormName.isNotBlank()) {
            // Priority 6: Ambiguous names (multiple distinct broadcasters with same name in same country) MUST NOT auto-merge
            if (ambiguousNormalizedNames.contains("${rawNormName}_$countryTag")) {
                return "ambig_${rawNormName}_${countryTag}_${rawId.lowercase(Locale.ROOT).hashCode()}"
            }

            if (distinctProtectedKeys.contains(rawNormName)) {
                return if (specialtyFeed != null) {
                    "${rawNormName}_${countryTag}_$specialtyFeed"
                } else {
                    "${rawNormName}_$countryTag"
                }
            }
            return if (specialtyFeed != null) {
                "${rawNormName}_${countryTag}_$specialtyFeed"
            } else if (country != "TR" && channel.contentType == "LIVE") {
                "${rawNormName}_$countryTag"
            } else {
                rawNormName
            }
        }

        return "ch_${UrlSecurityValidator.canonicalizeStreamUrl(channel.url).hashCode()}"
    }

    fun areDistinctChannels(first: Channel, second: Channel): Boolean {
        val k1 = resolveIdentityKey(first)
        val k2 = resolveIdentityKey(second)
        if (k1 != k2) return true

        if (!first.country.equals(second.country, ignoreCase = true) &&
            first.country.isNotBlank() && second.country.isNotBlank()
        ) {
            return true
        }
        return false
    }

    fun mergeAuthorizedCatalog(
        curated: List<Channel>,
        fetched: List<List<Channel>>,
        blocklistedChannelIds: Set<String> = emptySet(),
        metadataMap: Map<String, ChannelMetadataEntry> = emptyMap(),
        logoOverrides: Map<String, String> = emptyMap(),
        healthByUrl: Map<String, StreamHealthEntity> = emptyMap(),
        existingFavorites: Set<String> = emptySet(),
        includeInternational: Boolean = false,
        regionalMap: Map<String, RegionalAvailabilityEntity> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): List<Channel> {
        return mergeAuthorizedCatalogWithReport(
            curated = curated,
            fetched = fetched,
            blocklistedChannelIds = blocklistedChannelIds,
            metadataMap = metadataMap,
            logoOverrides = logoOverrides,
            healthByUrl = healthByUrl,
            existingFavorites = existingFavorites,
            includeInternational = includeInternational,
            regionalMap = regionalMap,
            nowMs = nowMs
        ).channels
    }

    fun mergeAuthorizedCatalogWithReport(
        curated: List<Channel>,
        fetched: List<List<Channel>>,
        blocklistedChannelIds: Set<String> = emptySet(),
        metadataMap: Map<String, ChannelMetadataEntry> = emptyMap(),
        logoOverrides: Map<String, String> = emptyMap(),
        healthByUrl: Map<String, StreamHealthEntity> = emptyMap(),
        existingFavorites: Set<String> = emptySet(),
        includeInternational: Boolean = false,
        regionalMap: Map<String, RegionalAvailabilityEntity> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): ChannelMergeReport {
        class ChannelBucket(
            var primary: Channel,
            val urls: LinkedHashSet<String> = linkedSetOf(),
            val seenCanonicalUrls: HashSet<String> = hashSetOf(),
            val sources: LinkedHashMap<String, ChannelSourceEntity> = linkedMapOf()
        ) {
            fun addUrl(raw: String) {
                val upgraded = UrlSecurityValidator.preferHttps(raw.trim())
                if (!UrlSecurityValidator.isSafeStreamUrl(upgraded)) return
                val canonical = UrlSecurityValidator.canonicalizeStreamUrl(upgraded)
                if (seenCanonicalUrls.add(canonical)) {
                    urls.add(upgraded)
                }
            }

            fun recordSource(ch: Channel) {
                val sId = ch.sourceId.ifBlank {
                    ch.sourceName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "_")
                }
                val key = "${primary.id}::$sId"
                sources[key] = ChannelSourceEntity(
                    id = key,
                    channelId = primary.id,
                    sourceId = sId,
                    sourceName = ch.sourceName.ifBlank { "Yerleşik" },
                    externalChannelId = ch.id,
                    feed = extractChannelFeed(ch),
                    lastUpdated = nowMs,
                    verificationStatus = ch.verificationStatus
                )
            }
        }

        // Detect ambiguous normalized names in metadataMap (e.g. two distinct IDs sharing the exact same name in one country)
        val idsByNormNameCountry = mutableMapOf<String, MutableSet<String>>()
        metadataMap.values.forEach { entry ->
            val countryTag = entry.country.uppercase(Locale.ROOT).ifBlank { "TR" }.lowercase(Locale.ROOT)
            val norm = M3uParser.normalizeKey(entry.name)
            if (norm.isNotBlank() && !trOnlyNowAliasKeys.contains(norm)) {
                idsByNormNameCountry.getOrPut("${norm}_$countryTag") { mutableSetOf() }
                    .add(entry.id.substringBefore('@').lowercase(Locale.ROOT))
            }
        }
        val ambiguousNormalizedNames = idsByNormNameCountry
            .filterValues { it.size > 1 }
            .keys

        // Also build controlled alt_names lookup per country (skipping ambiguous names)
        val uniqueAltNameToBaseId = mutableMapOf<String, String>()
        val altNameCollisions = mutableSetOf<String>()
        metadataMap.values.forEach { entry ->
            val countryTag = entry.country.uppercase(Locale.ROOT).ifBlank { "TR" }.lowercase(Locale.ROOT)
            val baseId = entry.id.substringBefore('@').lowercase(Locale.ROOT)
            (listOf(entry.name) + entry.altNames).forEach { candidateName ->
                val norm = M3uParser.normalizeKey(candidateName)
                if (norm.isBlank()) return@forEach
                val lookupKey = "${norm}_$countryTag"
                val existing = uniqueAltNameToBaseId[lookupKey]
                if (existing != null && existing != baseId) {
                    altNameCollisions.add(lookupKey)
                } else {
                    uniqueAltNameToBaseId[lookupKey] = baseId
                }
            }
        }
        altNameCollisions.forEach { uniqueAltNameToBaseId.remove(it) }

        val buckets = LinkedHashMap<String, ChannelBucket>()
        val aliases = LinkedHashMap<String, ChannelAliasEntity>()

        fun isBlocked(ch: Channel): Boolean {
            val baseId = ch.id.substringBefore('@').lowercase(Locale.ROOT)
            if (blocklistedChannelIds.contains(baseId) || blocklistedChannelIds.contains(ch.id.lowercase(Locale.ROOT))) {
                return true
            }
            val meta = metadataMap[baseId]
            if (meta?.isNsfw == true) return true
            return false
        }

        // Seed TR NOW TV known aliases
        listOf(
            "NOW", "NOW TV", "NOW Türkiye", "NOW (FOX Türkiye)",
            "FOX Türkiye", "FOX TV", "NOW.tr", "NOW.tr@SD", "NOWTV.tr", "Fox.tr"
        ).forEach { alias ->
            val key = "nowtv_tr::${alias.lowercase(Locale.ROOT)}"
            aliases[key] = ChannelAliasEntity(
                aliasKey = key,
                canonicalChannelId = "nowtv.tr",
                displayName = alias,
                confidence = 1.0f,
                isAmbiguous = false,
                needsManualReview = false
            )
        }

        fun resolveBucketKey(ch: Channel): String {
            val baseId = ch.id.substringBefore('@').lowercase(Locale.ROOT)
            val countryTag = (metadataMap[baseId]?.country ?: ch.country).uppercase(Locale.ROOT).ifBlank { "TR" }.lowercase(Locale.ROOT)
            val hasValidTvgId = baseId.contains(".") && !baseId.startsWith("ch_") && baseId.length > 4
            if (!hasValidTvgId) {
                val normName = M3uParser.normalizeKey(ch.name)
                val lookupKey = "${normName}_$countryTag"
                if (ambiguousNormalizedNames.contains(lookupKey) || altNameCollisions.contains(lookupKey)) {
                    val ambKey = "ambig::${lookupKey}::${ch.id.lowercase(Locale.ROOT)}"
                    aliases[ambKey] = ChannelAliasEntity(
                        aliasKey = ambKey,
                        canonicalChannelId = ch.id,
                        displayName = ch.name,
                        confidence = 0.4f,
                        isAmbiguous = true,
                        needsManualReview = true
                    )
                } else {
                    val matchedBaseId = uniqueAltNameToBaseId[lookupKey]
                    if (matchedBaseId != null) {
                        val synthetic = ch.copy(id = matchedBaseId)
                        return resolveIdentityKey(synthetic, metadataMap, ambiguousNormalizedNames)
                    }
                }
            }
            return resolveIdentityKey(ch, metadataMap, ambiguousNormalizedNames)
        }

        // 1. Seed curated catalog first (clean channel numbering, icons, categories, officialWebUrl)
        for (ch in curated) {
            if (isBlocked(ch)) continue
            val key = resolveBucketKey(ch)
            val bucket = buckets.getOrPut(key) { ChannelBucket(ch) }
            ch.getAllStreamUrls().forEach { bucket.addUrl(it) }
            bucket.recordSource(ch)
        }

        val nextNumByGroup = mutableMapOf(
            "Genel" to 25,
            "Haber" to 118,
            "Spor" to 212,
            "Sinema" to 312,
            "Dizi" to 360,
            "Belgesel" to 412,
            "Müzik" to 512,
            "Çocuk" to 612,
            "Yerel" to 660,
            "Dünya" to 712,
            "Radyo" to 760,
            "Yetişkin" to 805
        )

        // 2. Merge fetched repositories WITHOUT dropping no-stream/unverified catalog entries
        for (repoList in fetched) {
            for (ch in repoList) {
                if (isBlocked(ch)) continue
                if (!includeInternational && ch.country != "TR" && ch.groupName != "Dünya" && ch.contentType == "LIVE") {
                    continue
                }

                val key = resolveBucketKey(ch)
                val existing = buckets[key]
                if (existing != null) {
                    existing.addUrl(ch.url)
                    ch.getAllStreamUrls().forEach { existing.addUrl(it) }
                    existing.recordSource(ch)

                    val baseId = ch.id.substringBefore('@').lowercase(Locale.ROOT)
                    val primaryId = existing.primary.id.substringBefore('@').lowercase(Locale.ROOT)
                    val officialWeb = existing.primary.officialWebUrl.ifBlank {
                        ch.officialWebUrl.ifBlank { metadataMap[baseId]?.officialWebUrl.orEmpty() }
                    }
                    if (officialWeb.isNotBlank() && existing.primary.officialWebUrl.isBlank()) {
                        existing.primary = existing.primary.copy(officialWebUrl = officialWeb)
                    }

                    val curLogo = existing.primary.logoUrl
                    val candidateRemoteLogo = listOfNotNull(
                        logoOverrides[primaryId],
                        logoOverrides[baseId],
                        ch.logoUrl,
                        metadataMap[baseId]?.logoUrl
                    ).firstOrNull { url ->
                        url.isNotBlank() && !url.substringBefore('?').endsWith(".svg", ignoreCase = true)
                    }
                    val shouldReplaceCur = curLogo.isNullOrBlank() ||
                        curLogo.substringBefore('?').endsWith(".svg", ignoreCase = true) ||
                        curLogo.contains("upload.wikimedia.org", ignoreCase = true)
                    if (candidateRemoteLogo != null && shouldReplaceCur) {
                        existing.primary = existing.primary.copy(logoUrl = candidateRemoteLogo)
                    }
                } else {
                    val assignedNum = nextNumByGroup[ch.groupName] ?: 55
                    nextNumByGroup[ch.groupName] = assignedNum + 1
                    val baseId = ch.id.substringBefore('@').lowercase(Locale.ROOT)
                    val resolvedLogo = ch.logoUrl?.takeIf { it.isNotBlank() }
                        ?: logoOverrides[baseId]
                        ?: metadataMap[baseId]?.logoUrl
                    val resolvedWeb = ch.officialWebUrl.ifBlank { metadataMap[baseId]?.officialWebUrl.orEmpty() }
                    val resolvedFeed = extractChannelFeed(ch)

                    val newCh = ch.copy(
                        channelNumber = assignedNum,
                        logoUrl = resolvedLogo,
                        feed = resolvedFeed,
                        officialWebUrl = resolvedWeb,
                        isNewDiscovery = ch.sourceId != "built_in"
                    )
                    val bucket = ChannelBucket(newCh)
                    newCh.getAllStreamUrls().forEach { bucket.addUrl(it) }
                    bucket.recordSource(newCh)
                    buckets[key] = bucket
                }
            }
        }

        // 3. Rank URLs adaptively per channel and compute honest decoupled streamStatus
        val mergedChannels = buckets.values.map { bucket ->
            val uniqueUrls = bucket.urls.toList()
            val isFav = existingFavorites.contains(bucket.primary.id) || bucket.primary.isFavorite
            val regional = regionalMap[bucket.primary.id]
                ?: regionalMap[bucket.primary.id.substringBefore('@')]
                ?: regionalMap[bucket.primary.id.lowercase(Locale.ROOT)]

            if (uniqueUrls.isEmpty()) {
                val status = if (bucket.primary.officialWebUrl.isNotBlank()) {
                    ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                } else {
                    ChannelStreamStatus.NO_STREAM
                }
                return@map bucket.primary.copy(
                    url = "",
                    backupUrls = "",
                    isFavorite = isFav,
                    qualityScore = 0f,
                    isWorking = false,
                    streamStatus = status,
                    verificationStatus = "VERIFIED",
                    lastUpdated = nowMs
                )
            }

            val ranked = StreamQualityScorer.rankUrls(
                urls = uniqueUrls,
                healthByUrl = healthByUrl,
                nowMs = nowMs
            )
            val bestUrl = ranked.first()
            val bestHealth = healthByUrl[bestUrl]
            val bestScore = bestHealth?.qualityScore
                ?: StreamQualityScorer.computeScore(bestHealth, bestUrl, nowMs)
            val backups = if (ranked.size > 1) ranked.drop(1).take(8).joinToString("|") else ""

            val urlHealths = ranked.mapNotNull { healthByUrl[it] }
            val anyVerifiedWorking = urlHealths.any { h ->
                h.successCount > 0 && !StreamQualityScorer.isKnownInactive(h, nowMs)
            }
            val allCheckedAndDead = urlHealths.size == ranked.size &&
                urlHealths.isNotEmpty() &&
                urlHealths.all { StreamQualityScorer.isKnownInactive(it, nowMs) }
            val anyGeoBlocked = regional?.isGeoBlocked == true ||
                urlHealths.any { it.geoStatus == "GEO_BLOCKED" || it.lastHttpStatus == 403 || it.lastHttpStatus == 451 }

            val derivedStatus = when {
                anyVerifiedWorking -> ChannelStreamStatus.WORKING
                allCheckedAndDead && anyGeoBlocked -> ChannelStreamStatus.REGIONAL_RESTRICTION
                allCheckedAndDead && bucket.primary.officialWebUrl.isNotBlank() -> ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE
                allCheckedAndDead -> ChannelStreamStatus.TEMPORARILY_UNREACHABLE
                regional?.isGeoBlocked == true -> ChannelStreamStatus.REGIONAL_RESTRICTION
                else -> ChannelStreamStatus.VERIFYING
            }

            bucket.primary.copy(
                url = bestUrl,
                backupUrls = backups,
                isFavorite = isFav,
                qualityScore = bestScore,
                isWorking = derivedStatus == ChannelStreamStatus.WORKING,
                streamStatus = derivedStatus,
                verificationStatus = if (derivedStatus == ChannelStreamStatus.VERIFYING) "UNVERIFIED" else "VERIFIED",
                lastUpdated = nowMs
            )
        }

        val allSources = buckets.values.flatMap { it.sources.values }
        return ChannelMergeReport(
            channels = mergedChannels,
            aliases = aliases.values.toList(),
            channelSources = allSources,
            ambiguousCount = aliases.values.count { it.needsManualReview }
        )
    }
}
