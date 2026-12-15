package com.example.data

import java.util.Locale

/**
 * Cheap, offline quality hints for a stream URL that has never been played yet.
 * Official broadcaster CDNs and HD variants start ahead; low-res / mobile / unstable mirrors start behind.
 * Once real playback health exists it always wins over these hints.
 */
object StreamUrlHints {

    /** Host fragments of official Turkish broadcaster / CDN origins (stable, full-quality feeds). */
    private val officialHostFragments = listOf(
        "medya.trt.com.tr", "trt.com.tr", "trkvz", "turkuvaz", "ercdn.net", "duhnet.tv", "dogannet.tv",
        "daioncdn.net", "ciner", "tv8.com.tr", "acunmedya", "startv.com.tr", "showtv.com.tr", "ntv.com.tr",
        "nowtv.com.tr", "kanal7.com", "beyaztv.com.tr", "sozcu.com.tr", "halktv.com.tr", "tgrthaber",
        "tv100.com", "haberglobal", "cnnturk.com", "haberturk.com", "teve2.com.tr", "kanald.com.tr",
        "atv.com.tr", "ahaber.com.tr", "aspor.com.tr", "tv360.com.tr", "ulke.com.tr", "tele1.com.tr",
        "24tv.com.tr", "krttv", "akittv", "kralmuzik", "powerapp.com.tr", "dreamturk", "number1",
        "tjk.org", "minika", "cartoonnetwork", "disney"
    )

    private val hdMarkers = Regex("(?<![a-z0-9])(1080|fhd|fullhd|hd)(?![a-z0-9])")
    private val lowMarkers = Regex("(?<![a-z0-9])(240|360|480|sd|low|mobile|lq|audio)(?![a-z0-9])")

    fun isOfficialHost(url: String): Boolean {
        val host = hostOf(url)
        return host.isNotEmpty() && officialHostFragments.any { host.contains(it) }
    }

    /** Score adjustment in points (about -12..+14) for a not-yet-measured URL. */
    fun priorBoost(url: String): Float {
        if (url.isBlank()) return 0f
        val lower = url.lowercase(Locale.ROOT)
        var boost = 0f
        if (isOfficialHost(lower)) boost += 10f
        val path = lower.substringAfter("://").substringAfter('/', "")
        if (hdMarkers.containsMatchIn(path)) boost += 4f
        if (lowMarkers.containsMatchIn(path)) boost -= 6f
        if (lower.contains("tinyurl") || lower.contains("bit.ly")) boost -= 6f
        return boost
    }

    private fun hostOf(url: String): String =
        url.lowercase(Locale.ROOT).substringAfter("://", "").substringBefore('/').substringBefore(':')
}
