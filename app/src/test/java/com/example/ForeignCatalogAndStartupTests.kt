package com.example

import com.example.data.Channel
import com.example.data.ForeignCatalog
import com.example.ui.StartupSyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForeignCatalogAndStartupTests {

    private fun ch(id: String, name: String, country: String, group: String = "Genel", type: String = "LIVE") =
        Channel(id = id, name = name, groupName = group, url = "https://example.com/$id.m3u8", country = country, contentType = type)

    private val sample = listOf(
        ch("trt1.tr", "TRT 1", "TR"),
        ch("dw.de", "DW Deutsch", "DE", group = "News"),
        ch("zdf.de", "ZDF", "de"),
        ch("kika.de", "KiKA", "DE", group = "Kids"),
        ch("bbcnews.uk", "BBC News", "UK", group = "News"),
        ch("redbull.at", "Red Bull TV", "AT", group = "Sports"),
        ch("adult.xx", "X", "US", group = "Yetişkin"),
        ch("ctv.az", "CBC Sport", "AZ", group = "Sports"),
        ch("global.int", "Fashion TV", "", group = "Lifestyle")
    )

    @Test
    fun turkishAndAdultChannelsAreNotForeign() {
        assertFalse(ForeignCatalog.isForeign(sample[0]))
        assertFalse(ForeignCatalog.isForeign(sample[6]))
        assertTrue(ForeignCatalog.isForeign(sample[1]))
    }

    @Test
    fun countriesAreNormalisedGroupedAndPinned() {
        val countries = ForeignCatalog.countries(sample)
        val codes = countries.map { it.country.code }
        assertEquals(listOf("AZ", "DE", "GB", "AT", "INT"), codes)
        assertEquals(3, countries.first { it.country.code == "DE" }.channelCount)
        assertEquals("Almanya", countries.first { it.country.code == "DE" }.country.name)
        assertEquals("🇩🇪", ForeignCatalog.flagEmoji("DE"))
    }

    @Test
    fun genresAreResolvedPerCountry() {
        val genres = ForeignCatalog.genres(sample, "DE").map { it.genre }
        assertEquals(listOf(ForeignCatalog.Genre.HABER, ForeignCatalog.Genre.COCUK, ForeignCatalog.Genre.GENEL), genres)
        assertEquals(ForeignCatalog.Genre.SPOR, ForeignCatalog.genreOf(sample[5]))
        val news = ForeignCatalog.filter(sample, "DE", ForeignCatalog.Genre.HABER)
        assertEquals(listOf("dw.de"), news.map { it.id })
    }

    @Test
    fun startupSyncOnlyRunsWhenCatalogIsStaleOrSmall() {
        val hour = 3_600_000L
        val now = 100 * hour
        assertTrue(StartupSyncPolicy.shouldSync(now, 0L, 12 * hour, 500))
        assertTrue(StartupSyncPolicy.shouldSync(now, now - hour, 12 * hour, 10))
        assertFalse(StartupSyncPolicy.shouldSync(now, now - hour, 12 * hour, 500))
        assertTrue(StartupSyncPolicy.shouldSync(now, now - 13 * hour, 12 * hour, 500))
    }
}
