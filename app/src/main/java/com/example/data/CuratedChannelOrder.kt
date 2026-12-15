package com.example.data

import java.util.Locale

/**
 * Editor-defined channel order for the main Turkish categories. Channels in these lists are shown
 * first, in exactly this order; every other channel follows in the normal smart (health/quality) order.
 * Matching is tolerant: case, Turkish characters, punctuation, "TV" suffix and HD/FHD/4K tags are ignored.
 */
object CuratedChannelOrder {

    enum class Category { ULUSAL, HABER, SPOR, COCUK, MUZIK }

    /** Each entry: display name followed by optional extra aliases. */
    private val lists: Map<Category, List<List<String>>> = mapOf(
        Category.ULUSAL to listOf(
            listOf("TRT 1"), listOf("Kanal D"), listOf("ATV"), listOf("Show TV"), listOf("NOW", "NOW TV", "FOX TV", "FOX"),
            listOf("TV8", "TV 8"), listOf("Star TV"), listOf("Kanal 7"), listOf("Beyaz TV"), listOf("Teve2", "Teve 2"),
            listOf("TLC"), listOf("DMAX"), listOf("TV8,5", "TV8.5", "TV 8.5", "TV 8,5", "TV85"), listOf("a2", "a2 TV"),
            listOf("CNBC-e", "CNBCe"), listOf("TRT 2"), listOf("360", "360 TV", "TV 360"), listOf("TV4", "TV 4"),
            listOf("Flash Haber TV", "Flash Haber", "Flash TV"), listOf("Ulusal Kanal")
        ),
        Category.HABER to listOf(
            listOf("CNN Türk"), listOf("TRT Haber"), listOf("A Haber"), listOf("Habertürk TV", "Habertürk"), listOf("NTV"),
            listOf("Sözcü TV", "Sözcü"), listOf("Halk TV"), listOf("TV100", "TV 100"), listOf("Haber Global"),
            listOf("TGRT Haber"), listOf("Ülke TV"), listOf("Tele1", "Tele 1"), listOf("24 TV", "TV24", "Kanal 24"),
            listOf("KRT TV", "KRT"), listOf("Akit TV", "Akit")
        ),
        Category.SPOR to listOf(
            listOf("TRT Spor"), listOf("A Spor"), listOf("TRT Spor Yıldız", "TRT Spor 2"),
            listOf("beIN Sports Haber", "beIN Sport Haber"), listOf("HT Spor"), listOf("FB TV", "Fenerbahçe TV"),
            listOf("GS TV", "Galatasaray TV"), listOf("BJK TV", "Beşiktaş TV"), listOf("Sports TV"), listOf("TJK TV"),
            listOf("Tay TV")
        ),
        Category.COCUK to listOf(
            listOf("TRT Çocuk"), listOf("Cartoon Network", "Cartoon Network Türkiye"), listOf("MinikaGO", "Minika GO"),
            listOf("Minika Çocuk"), listOf("TRT Diyanet Çocuk", "Diyanet Çocuk"),
            listOf("Disney Junior", "Disney Channel", "Disney Junior Türkiye", "Disney Channel Türkiye"),
            listOf("Spacetoon Türkiye", "Spacetoon")
        ),
        Category.MUZIK to listOf(
            listOf("Kral Pop TV", "Kral Pop"), listOf("TRT Müzik"), listOf("PowerTürk TV", "PowerTürk", "Power Türk TV"),
            listOf("Dream Türk", "Dream Türk TV"), listOf("Number1 Türk TV", "Number1 Türk", "Number One Türk"),
            listOf("Kral TV"), listOf("Power TV"), listOf("Number1 TV", "Number1", "Number One TV"),
            listOf("Milyon TV"), listOf("Tempo TV", "Tempo T", "Tempo")
        )
    )

    /** normalized alias -> rank, per category */
    private val rankIndex: Map<Category, Map<String, Int>> = lists.mapValues { (_, entries) ->
        val map = HashMap<String, Int>()
        entries.forEachIndexed { rank, aliases -> aliases.forEach { map.putIfAbsent(normalize(it), rank) } }
        map
    }

    fun normalize(raw: String): String {
        var s = M3uParser.foldTurkishChars(raw.lowercase(Locale("tr", "TR")))
        s = s.replace(Regex("\\(.*?\\)|\\[.*?\\]"), " ")
        s = s.replace(',', '.')
        // quality / noise words
        s = s.replace(Regex("\\b(hd|fhd|uhd|sd|4k|1080p|720p|576p|480p|canli|yayin|live|turkiye|turkey|sifresiz)\\b"), " ")
        s = s.replace(Regex("[^a-z0-9.]"), "")
        s = s.trim('.')
        if (s.length > 2 && s.endsWith("tv")) s = s.removeSuffix("tv")
        return s
    }

    /** Candidate keys for a channel: its name and the base of its tvg-id (e.g. "trt1.tr@SD" -> "trt1"). */
    private fun keysOf(channel: Channel): List<String> {
        val idBase = channel.id.substringBefore('@').substringBefore('.')
        return listOf(normalize(channel.name), normalize(idBase)).filter { it.isNotEmpty() }.distinct()
    }

    fun rankOf(channel: Channel, category: Category): Int? {
        val index = rankIndex[category] ?: return null
        val nameKey = normalize(channel.name)
        index[nameKey]?.let { return it }
        // Only fall back to the id when the name gave nothing (ids are less reliable).
        // Very short id keys (e.g. "a") would collide with short names like ATV -> "a", so skip them.
        return keysOf(channel).filter { it != nameKey && it.length >= 3 }.firstNotNullOfOrNull { index[it] }
    }

    fun matches(channel: Channel, category: Category): Boolean = rankOf(channel, category) != null

    /**
     * Stable reorder: curated channels first in list order (ties keep the incoming smart order),
     * then everything else unchanged.
     */
    fun apply(sorted: List<Channel>, categories: List<Category>): List<Channel> {
        if (sorted.size <= 1 || categories.isEmpty()) return sorted
        val ranked = ArrayList<Pair<Int, Channel>>()
        val rest = ArrayList<Channel>(sorted.size)
        var offset = 0
        val offsets = categories.map { cat -> offset.also { offset += (lists[cat]?.size ?: 0) } }
        for (ch in sorted) {
            var best: Int? = null
            categories.forEachIndexed { i, cat ->
                if (best == null) rankOf(ch, cat)?.let { best = offsets[i] + it }
            }
            val b = best
            if (b != null) ranked.add(b to ch) else rest.add(ch)
        }
        if (ranked.isEmpty()) return sorted
        return ranked.sortedBy { it.first }.map { it.second } + rest
    }
}
