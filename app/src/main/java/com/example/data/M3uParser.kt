package com.example.data

import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale

object M3uParser {

    fun parse(
        m3uContent: String,
        defaultGroupOverride: String? = null,
        sourceName: String = "M3U",
        sourceId: String = "m3u_${sourceName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "_")}"
    ): List<Channel> {
        if (m3uContent.isBlank()) return emptyList()
        return parseStream(
            inputStream = ByteArrayInputStream(m3uContent.toByteArray(Charsets.UTF_8)),
            defaultGroupOverride = defaultGroupOverride,
            sourceName = sourceName,
            sourceId = sourceId
        )
    }

    fun parseStream(
        inputStream: InputStream,
        defaultGroupOverride: String? = null,
        sourceName: String = "M3U",
        sourceId: String = "m3u_${sourceName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "_")}",
        maxChannels: Int = 8000,
        filterPredicate: ((Channel) -> Boolean)? = null
    ): List<Channel> {
        val channels = mutableListOf<Channel>()
        var currentExtInf: String? = null

        val categoryOffsets = mapOf(
            "Genel" to 1,
            "Haber" to 101,
            "Ekonomi" to 151,
            "Spor" to 201,
            "Sinema" to 301,
            "Dizi" to 351,
            "Belgesel" to 401,
            "Eğitim" to 451,
            "Müzik" to 501,
            "Yaşam" to 551,
            "Çocuk" to 601,
            "Yerel" to 651,
            "Dünya" to 701,
            "Radyo" to 751,
            "Yetişkin" to 801
        )
        val categoryCounters = mutableMapOf<String, Int>()
        val nowMs = System.currentTimeMillis()

        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024).use { reader ->
            while (true) {
                val rawLine = reader.readLine() ?: break
                val line = rawLine.trim()
                if (line.isEmpty()) continue

                when {
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        currentExtInf = line
                    }
                    line.startsWith("#") -> {
                        // Safely ignore #EXTM3U, #EXTVLCOPT, #EXTGRP, etc. Never execute directives.
                        continue
                    }
                    else -> {
                        val extInf = currentExtInf
                        currentExtInf = null
                        if (extInf == null) continue

                        val candidateUrl = UrlSecurityValidator.preferHttps(line)
                        if (!UrlSecurityValidator.isSafeStreamUrl(candidateUrl)) continue

                        val tvgId = extractAttribute(extInf, "tvg-id")
                        val tvgName = extractAttribute(extInf, "tvg-name")
                        val logoUrl = extractAttribute(extInf, "tvg-logo")
                        val parsedGroup = extractAttribute(extInf, "group-title") ?: ""
                        val tvgCountry = extractAttribute(extInf, "tvg-country")
                            ?: inferCountry(tvgId, parsedGroup)
                        val tvgLanguage = extractAttribute(extInf, "tvg-language")
                            ?: inferLanguage(tvgCountry, parsedGroup)
                        val feedAttr = extractAttribute(extInf, "feed") ?: ""
                        val tvgFeed = tvgId?.substringAfter('@', "")?.trim().orEmpty()
                        val effectiveFeed = feedAttr.ifBlank { tvgFeed }

                        val lastCommaIndex = extInf.lastIndexOf(',')
                        val rawName = if (lastCommaIndex != -1 && lastCommaIndex < extInf.length - 1) {
                            extInf.substring(lastCommaIndex + 1).trim()
                        } else {
                            tvgName ?: "Kanal ${channels.size + 1}"
                        }

                        val quality = detectQuality(rawName, candidateUrl)
                        val cleanName = cleanDisplayName(rawName).ifBlank { tvgName ?: "Kanal ${channels.size + 1}" }
                        val cleanGroup = defaultGroupOverride ?: mapGroup(parsedGroup, cleanName, tvgId)
                        val contentType = detectContentType(cleanGroup, parsedGroup, cleanName, candidateUrl)

                        val baseNum = categoryOffsets[cleanGroup] ?: 50
                        val count = categoryCounters.getOrPut(cleanGroup) { 0 }
                        val channelNum = baseNum + count

                        val resolvedId = (tvgId?.substringBefore('@')?.takeIf { it.isNotBlank() } ?: normalizeKey(cleanName))
                            .ifBlank { "ch_${candidateUrl.hashCode()}" }

                        val safeLogo = logoUrl?.takeIf {
                            UrlSecurityValidator.isSafePlaylistUrl(it)
                        }

                        val channel = Channel(
                            id = resolvedId,
                            name = cleanName,
                            groupName = cleanGroup,
                            url = candidateUrl,
                            logoUrl = safeLogo,
                            isFavorite = false,
                            channelNumber = channelNum,
                            isWorking = false,
                            quality = quality,
                            language = tvgLanguage,
                            country = tvgCountry,
                            contentType = contentType,
                            feed = effectiveFeed,
                            sourceName = sourceName,
                            qualityScore = 55f,
                            streamStatus = ChannelStreamStatus.VERIFYING,
                            sourceId = sourceId,
                            lastUpdated = nowMs,
                            verificationStatus = "UNVERIFIED"
                        )
                        if (filterPredicate == null || filterPredicate(channel)) {
                            categoryCounters[cleanGroup] = count + 1
                            channels.add(channel)
                            if (channels.size >= maxChannels) break
                        }
                    }
                }
            }
        }
        return channels
    }

    fun normalizeKey(name: String): String {
        val cleaned = foldTurkishChars(name.lowercase(Locale.ROOT))
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*]"), " ")
            .replace("8,5", "85")
            .replace("8.5", "85")
            .replace(Regex("\\b(hd|fhd|uhd|sd|4k|1080p|720p|576p|480p|360p|tr|turk|turkey|canli|live|tv)\\b"), " ")
            .replace(Regex("[^a-z0-9]"), "")
            .trim()

        return when (cleaned) {
            // Strict disambiguation between similar Turkish broadcaster channels
            "trt1" -> "trt1"
            "trt2" -> "trt2"
            "trt3" -> "trt3"
            "trthaber" -> "trthaber"
            "trtspor" -> "trtspor"
            "trtspor2", "trtsporyildiz" -> "trtsporyildiz"
            "trtbelgesel" -> "trtbelgesel"
            "trtcocuk" -> "trtcocuk"
            "trtmuzik" -> "trtmuzik"
            "trtturk" -> "trtturk"
            "trtavaz" -> "trtavaz"
            "trtkurdi" -> "trtkurdi"
            "trtarabiya", "trtarabi" -> "trtarabi"
            "trtworld" -> "trtworld"
            "kanald" -> "kanald"
            "eurod" -> "eurod"
            "start", "star" -> "star"
            "eurostar" -> "eurostar"
            "show" -> "show"
            "showmax" -> "showmax"
            "showturk" -> "showturk"
            "atv" -> "atv"
            "atvavrupa" -> "atvavrupa"
            "now", "fox", "foxturkiye", "nowturkiye" -> "now"
            "tv8" -> "tv8"
            "tv85", "tv8bucuk" -> "tv85"
            "kanal7" -> "kanal7"
            "beyaz" -> "beyaz"
            "teve2" -> "teve2"
            "tlc", "tlcturkiye" -> "tlc"
            "dmax" -> "dmax"
            "ntv" -> "ntv"
            "cnnturk" -> "cnnturk"
            "haberturk" -> "haberturk"
            "ahaber" -> "ahaber"
            "aspor" -> "aspor"
            "apara" -> "apara"
            "bloomberght" -> "bloomberght"
            "halk" -> "halk"
            "sozcu", "szc" -> "sozcu"
            "tele1" -> "tele1"
            "krt" -> "krt"
            "haberglobal" -> "haberglobal"
            "24" -> "24"
            "360" -> "360"
            "tgrthaber" -> "tgrthaber"
            "ulke" -> "ulke"
            "tvnet" -> "tvnet"
            "benguturk" -> "benguturk"
            "ekoturk" -> "ekoturk"
            "flashhaber", "flash" -> "flashhaber"
            "fb", "fenerbahce" -> "fenerbahce"
            "gs", "galatasaray" -> "galatasaray"
            "sports" -> "sportstv"
            "beinsporthaber", "beinsportshaber" -> "beinsportshaber"
            "minikacocuk" -> "minikacocuk"
            "minikago" -> "minikago"
            "cartoonnetwork" -> "cartoonnetwork"
            "power" -> "powertv"
            "powerturk" -> "powerturk"
            "kralpop" -> "kralpop"
            "kral" -> "kraltv"
            "number1", "nr1" -> "nr1"
            "euronewsturkce", "euronewsturkish" -> "euronewsturkce"
            "france24english", "france24en" -> "france24"
            "dwenglish", "dwen", "deutschewelle" -> "dwenglish"
            "aljazeeraenglish", "aljazeeraen" -> "aljazeera"
            "nasa" -> "nasa"
            "redbull" -> "redbull"
            else -> cleaned
        }
    }

    fun foldTurkishChars(input: String): String {
        return input
            .replace("ı", "i")
            .replace("İ", "i")
            .replace("ğ", "g")
            .replace("Ğ", "g")
            .replace("ü", "u")
            .replace("Ü", "u")
            .replace("ş", "s")
            .replace("Ş", "s")
            .replace("ö", "o")
            .replace("Ö", "o")
            .replace("ç", "c")
            .replace("Ç", "c")
            .replace("î", "i")
            .replace("â", "a")
            .replace("ê", "e")
    }

    private fun cleanDisplayName(rawName: String): String {
        return rawName
            .replace(Regex("\\s*\\[[^]]*]"), "")
            .replace(Regex("\\s*\\((1080p|720p|576p|480p|360p|Geo-blocked|Not 24/7)\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun detectQuality(name: String, url: String): String {
        val combined = "$name $url".lowercase(Locale.ROOT)
        return when {
            combined.contains("4k") || combined.contains("2160") || combined.contains("uhd") -> "4K UHD"
            combined.contains("1080") || combined.contains("fhd") -> "1080p FHD"
            combined.contains("720") -> "720p HD"
            combined.contains("480") || combined.contains("576") || combined.contains("sd") -> "SD"
            else -> "HD"
        }
    }

    private fun inferCountry(tvgId: String?, group: String): String {
        if (!tvgId.isNullOrBlank()) {
            val dot = tvgId.lastIndexOf('.')
            if (dot != -1 && dot < tvgId.length - 1) {
                val suffix = tvgId.substring(dot + 1).substringBefore('@').uppercase(Locale.ROOT)
                if (suffix.length == 2 && suffix.all { it.isLetter() }) {
                    return suffix
                }
            }
        }
        val g = foldTurkishChars(group.lowercase(Locale.ROOT))
        return if (g.contains("dunya") || g.contains("world") || g.contains("international")) "INT" else "TR"
    }

    private fun inferLanguage(country: String, group: String): String {
        return if (country == "TR") "TR" else {
            val g = foldTurkishChars(group.lowercase(Locale.ROOT))
            if (g.contains("turk")) "TR" else "EN"
        }
    }

    private fun detectContentType(mappedGroup: String, parsedGroup: String, name: String, url: String): String {
        val g = foldTurkishChars("$mappedGroup $parsedGroup $name".lowercase(Locale.ROOT))
        val u = url.lowercase(Locale.ROOT)
        return when {
            mappedGroup == "Radyo" || g.contains("radio") || g.contains("radyo") || u.endsWith(".mp3") || u.endsWith(".aac") -> "RADIO"
            g.contains("vod") || u.endsWith(".mp4") || u.endsWith(".mkv") || u.endsWith(".avi") -> "VOD"
            else -> "LIVE"
        }
    }

    fun mapGroup(parsedGroup: String, channelName: String, tvgId: String?): String {
        val g = foldTurkishChars(parsedGroup.lowercase(Locale.ROOT))
        val n = foldTurkishChars(channelName.lowercase(Locale.ROOT))

        return when {
            g.contains("adult") || g.contains("xxx") || g.contains("+18") || g.contains("yetiskin") -> "Yetişkin"
            g.contains("radyo") || g.contains("radio") || n.startsWith("radyo ") || n.contains(" fm") -> "Radyo"
            g.contains("yerel") || g.contains("regional") || g.contains("local") || n.contains("yerel") || n.contains("tv konya") || n.contains("bursa") || n.contains("izmir") -> "Yerel"
            g.contains("egitim") || g.contains("education") || g.contains("akademi") || g.contains("universite") || n.contains("egitim") || n.contains("university") || n.contains("akademi") -> "Eğitim"
            g.contains("yasam") || g.contains("lifestyle") || g.contains("cooking") || g.contains("food") || g.contains("fashion") || g.contains("travel") || n.contains("lifestyle") || n.contains("fashion") || n.contains("cooking") -> "Yaşam"
            g.contains("dizi") || g.contains("series") || g.contains("drama") || n.contains("dizi") -> "Dizi"
            g.contains("spor") || g.contains("sport") || n.contains("spor") || n.contains("sport") || n.contains("fb tv") || n.contains("gs tv") || n.contains("beinsports") -> "Spor"
            g.contains("belgesel") || g.contains("documentary") || g.contains("nature") || g.contains("science") || n.contains("belgesel") || n.contains("nasa") || n.contains("nat geo") || n.contains("discovery") -> "Belgesel"
            g.contains("cocuk") || g.contains("kids") || g.contains("cartoon") || g.contains("animation") || n.contains("cocuk") || n.contains("minika") || n.contains("cartoon") -> "Çocuk"
            g.contains("muzik") || g.contains("music") || n.contains("muzik") || n.contains("turku") || n.contains("pop") || n.contains("power") || n.contains("kral") || n.contains("nr1") -> "Müzik"
            g.contains("ekonomi") || g.contains("economy") || g.contains("finance") || g.contains("business") || n.contains("cnbc") || n.contains("fox business") -> "Ekonomi"
            g.contains("haber") || g.contains("news") || n.contains("haber") || n.contains("ntv") || n.contains("cnn") || n.contains("bloomberg") || n.contains("halk") || n.contains("sozcu") || n.contains("tele1") || n.contains("ekoturk") || n.contains("apara") -> "Haber"
            g.contains("sinema") || g.contains("movie") || g.contains("cinema") || g.contains("film") || n.contains("sinema") || n.contains("film") -> "Sinema"
            g.contains("international") || g.contains("world") || g.contains("dunya") || g.contains("english") || (tvgId != null && !tvgId.endsWith(".tr", ignoreCase = true) && !n.contains("trt") && !n.contains("turk") && (n.contains("france") || n.contains("aljazeera") || n.contains("dw ") || n.contains("bbc"))) -> "Dünya"
            else -> "Genel"
        }
    }

    private fun extractAttribute(line: String, attrName: String): String? {
        val pattern = """$attrName\s*=\s*"([^"]*)"""".toRegex(RegexOption.IGNORE_CASE)
        return pattern.find(line)?.groupValues?.getOrNull(1)?.trim()
    }
}
