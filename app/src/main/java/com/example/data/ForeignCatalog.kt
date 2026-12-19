package com.example.data

import java.util.Locale

/**
 * Organises non-Turkish channels for the "Yabancı Kanallar" tab as a three level tree:
 * country -> genre -> channel list. Pure Kotlin so it is cheap to unit test.
 */
object ForeignCatalog {

    const val INTERNATIONAL = "INT"

    data class CountryInfo(val code: String, val name: String, val flag: String)

    data class CountryEntry(val country: CountryInfo, val channelCount: Int)

    data class GenreEntry(val genre: Genre, val channelCount: Int)

    enum class Genre(val label: String, val emoji: String) {
        HABER("Haber", "📰"),
        SPOR("Spor", "⚽"),
        SINEMA("Film & Sinema", "🎬"),
        DIZI("Dizi", "🎭"),
        BELGESEL("Belgesel", "🌿"),
        COCUK("Çocuk", "🧸"),
        MUZIK("Müzik", "🎵"),
        EKONOMI("Ekonomi", "📈"),
        EGITIM("Eğitim & Bilim", "🎓"),
        DIN("Din & İnanç", "🕌"),
        YASAM("Yaşam & Eğlence", "✨"),
        RADYO("Radyo", "📻"),
        GENEL("Genel", "📺");

        companion object {
            fun fromName(raw: String?): Genre? = entries.firstOrNull { it.name == raw }
        }
    }

    private val turkishLocale = Locale("tr", "TR")

    /** Turkish display names for the countries that matter most; anything else falls back to Locale. */
    private val countryNames = mapOf(
        "DE" to "Almanya", "GB" to "Birleşik Krallık", "US" to "ABD", "FR" to "Fransa",
        "IT" to "İtalya", "ES" to "İspanya", "NL" to "Hollanda", "BE" to "Belçika",
        "AT" to "Avusturya", "CH" to "İsviçre", "AZ" to "Azerbaycan", "CY" to "Kıbrıs",
        "RU" to "Rusya", "UA" to "Ukrayna", "GR" to "Yunanistan", "BG" to "Bulgaristan",
        "RO" to "Romanya", "AL" to "Arnavutluk", "XK" to "Kosova", "MK" to "Kuzey Makedonya",
        "BA" to "Bosna-Hersek", "RS" to "Sırbistan", "HR" to "Hırvatistan", "PL" to "Polonya",
        "SE" to "İsveç", "NO" to "Norveç", "DK" to "Danimarka", "FI" to "Finlandiya",
        "PT" to "Portekiz", "IE" to "İrlanda", "CA" to "Kanada", "AU" to "Avustralya",
        "JP" to "Japonya", "KR" to "Güney Kore", "CN" to "Çin", "IN" to "Hindistan",
        "PK" to "Pakistan", "IR" to "İran", "IQ" to "Irak", "SY" to "Suriye", "SA" to "Suudi Arabistan",
        "AE" to "Birleşik Arap Emirlikleri", "QA" to "Katar", "EG" to "Mısır", "MA" to "Fas",
        "DZ" to "Cezayir", "TN" to "Tunus", "LB" to "Lübnan", "JO" to "Ürdün", "IL" to "İsrail",
        "GE" to "Gürcistan", "AM" to "Ermenistan", "KZ" to "Kazakistan", "UZ" to "Özbekistan",
        "TM" to "Türkmenistan", "KG" to "Kırgızistan", "TJ" to "Tacikistan", "BR" to "Brezilya",
        "AR" to "Arjantin", "MX" to "Meksika", "CL" to "Şili", "CO" to "Kolombiya",
        INTERNATIONAL to "Uluslararası"
    )

    /** Countries shown first (Turkish diaspora & neighbours), the rest sorted by channel count. */
    private val pinnedOrder = listOf("AZ", "CY", "DE", "GB", "US", "FR", "NL", "RU")

    fun normalizeCountry(raw: String?): String {
        val code = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return when {
            code.isEmpty() || code == "INT" || code == "WW" || code == "ALL" || code == "GLOBAL" -> INTERNATIONAL
            code == "UK" -> "GB"
            code.length > 2 && code.contains('-') -> normalizeCountry(code.substringBefore('-'))
            else -> code
        }
    }

    fun isForeign(channel: Channel): Boolean {
        if (channel.groupName == "Yetişkin") return false
        return normalizeCountry(channel.country) != "TR"
    }

    fun countryInfo(rawCode: String): CountryInfo {
        val code = normalizeCountry(rawCode)
        val name = countryNames[code]
            ?: runCatching { Locale("", code).getDisplayCountry(turkishLocale) }.getOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
            ?: code
        return CountryInfo(code = code, name = name, flag = flagEmoji(code))
    }

    fun flagEmoji(code: String): String {
        if (code.length != 2 || !code.all { it in 'A'..'Z' }) return "🌐"
        val first = Character.codePointAt(code, 0) - 'A'.code + 0x1F1E6
        val second = Character.codePointAt(code, 1) - 'A'.code + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    fun genreOf(channel: Channel): Genre {
        if (channel.contentType == "RADIO") return Genre.RADYO
        val text = " " + M3uParser.foldTurkishChars(
            "${channel.groupName} ${channel.name} ${channel.id}".lowercase(turkishLocale)
        ) + " "
        fun has(vararg keys: String) = keys.any { text.contains(it) }
        return when {
            has("radyo", "radio", " fm ") -> Genre.RADYO
            has("haber", "news", "nachrichten", "noticias", "info", "cnn", "bbc world", "al jazeera",
                "aljazeera", "euronews", "france 24", "france24", "dw ", "sky news", "rt ", "trt world",
                "legislative", "parliament", "weather") -> Genre.HABER
            has("spor", "sport", "espn", "eurosport", "bein", "dazn", "nba", "nfl", "fifa", "ufc",
                "golf", "tennis", "racing", "motor", "f1 ", "futbol", "football", "fight", "wrestling") -> Genre.SPOR
            has("cocuk", "kids", "kid ", "children", "cartoon", "disney", "nick", "baby", "boomerang",
                "cbeebies", "junior", "anime", "animation", "kinder") -> Genre.COCUK
            has("belgesel", "documentary", "docu", " doc ", "discovery", "nat geo", "national geographic",
                "history", "animal", "wild", "nature", "outdoor", "travel", "smithsonian", "curiosity", "nasa") -> Genre.BELGESEL
            has("muzik", "music", "mtv", "vh1", "mezzo", "trace", "vevo", "hits", "rock", "jazz", "classic", "pop ") -> Genre.MUZIK
            has("sinema", "cinema", "movie", "movies", "film", "kino", "hbo", "paramount", "tcm", "action") -> Genre.SINEMA
            has("dizi", "series", "drama", "sitcom", "novela", "comedy", "serie") -> Genre.DIZI
            has("ekonomi", "economy", "business", "finance", "financial", "cnbc", "bloomberg", "market", "borsa") -> Genre.EKONOMI
            has("egitim", "education", "educational", "science", "learn", "academy", "university", "bilim") -> Genre.EGITIM
            has("din", "relig", "islam", "quran", "kuran", "christian", "church", "gospel", "catholic", "bible", "dini") -> Genre.DIN
            has("lifestyle", "yasam", "entertainment", "eglence", "cooking", "food", "shop", "fashion", "auto", "culture", "kultur") -> Genre.YASAM
            else -> Genre.GENEL
        }
    }

    fun foreignChannels(channels: List<Channel>): List<Channel> = channels.filter { isForeign(it) }

    fun countries(channels: List<Channel>): List<CountryEntry> {
        val counts = HashMap<String, Int>()
        channels.forEach { ch ->
            if (isForeign(ch)) {
                val code = normalizeCountry(ch.country)
                counts[code] = (counts[code] ?: 0) + 1
            }
        }
        return counts.entries
            .map { CountryEntry(countryInfo(it.key), it.value) }
            .sortedWith(
                compareBy<CountryEntry> { entry ->
                    val pin = pinnedOrder.indexOf(entry.country.code)
                    if (pin >= 0) pin else Int.MAX_VALUE
                }
                    .thenBy { if (it.country.code == INTERNATIONAL) 1 else 0 }
                    .thenByDescending { it.channelCount }
                    .thenBy { it.country.name }
            )
    }

    fun genres(channels: List<Channel>, countryCode: String): List<GenreEntry> {
        val code = normalizeCountry(countryCode)
        val counts = IntArray(Genre.entries.size)
        channels.forEach { ch ->
            if (isForeign(ch) && normalizeCountry(ch.country) == code) {
                counts[genreOf(ch).ordinal]++
            }
        }
        return Genre.entries.filter { counts[it.ordinal] > 0 }.map { GenreEntry(it, counts[it.ordinal]) }
    }

    fun filter(channels: List<Channel>, countryCode: String?, genre: Genre?): List<Channel> {
        val code = countryCode?.let { normalizeCountry(it) }
        return channels.filter { ch ->
            isForeign(ch) &&
                (code == null || normalizeCountry(ch.country) == code) &&
                (genre == null || genreOf(ch) == genre)
        }
    }
}
