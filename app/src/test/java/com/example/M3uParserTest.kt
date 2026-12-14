package com.example

import com.example.data.Channel
import com.example.data.M3uParser
import com.example.data.UrlSecurityValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test
    fun `parse standard m3u channels with quality, category and metadata`() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="TRT1.tr" tvg-name="TRT 1" tvg-country="TR" tvg-language="TR" group-title="Ulusal",TRT 1 (1080p)
            https://d1u68oyra9spme.cloudfront.net/master.m3u8
            #EXTINF:-1 tvg-id="KanalD.tr" tvg-name="KANAL D" group-title="Ulusal",KANAL D
            http://demiroren-live.daioncdn.net/kanald/kanald_1080p.m3u8
        """.trimIndent()

        val parsed = M3uParser.parse(sample, sourceName = "TestRepo")
        assertEquals(2, parsed.size)
        assertEquals("TRT 1", parsed[0].name)
        assertEquals("Genel", parsed[0].groupName)
        assertEquals("1080p FHD", parsed[0].quality)
        assertEquals("TR", parsed[0].country)
        assertEquals("LIVE", parsed[0].contentType)
        assertEquals("TestRepo", parsed[0].sourceName)
        assertEquals("https://d1u68oyra9spme.cloudfront.net/master.m3u8", parsed[0].url)

        assertEquals("KANAL D", parsed[1].name)
        // Prefer HTTPS upgrade for known CDN
        assertEquals("https://demiroren-live.daioncdn.net/kanald/kanald_1080p.m3u8", parsed[1].url)
    }

    @Test
    fun `parse separates live, radio and vod content types cleanly`() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="TRT1.tr" group-title="Ulusal",TRT 1
            https://example.com/trt1.m3u8
            #EXTINF:-1 tvg-id="PowerFM.tr" group-title="Radyo",Power FM
            https://example.com/powerfm.mp3
            #EXTINF:-1 tvg-id="Film1.tr" group-title="VOD Sinema",Ornek Film VOD
            https://example.com/movie.mp4
        """.trimIndent()

        val parsed = M3uParser.parse(sample)
        assertEquals(3, parsed.size)
        assertEquals("LIVE", parsed[0].contentType)
        assertEquals("RADIO", parsed[1].contentType)
        assertEquals("Radyo", parsed[1].groupName)
        assertEquals("VOD", parsed[2].contentType)
    }

    @Test
    fun `rejects unsafe schemes, drm manifests, private hosts and ignores directives`() {
        val sample = """
            #EXTM3U
            #EXTVLCOPT:http-user-agent=malicious;rm -rf /
            #EXTINF:-1,Bad File Scheme
            file:///etc/passwd
            #EXTINF:-1,Bad Javascript
            javascript:alert(1)
            #EXTINF:-1,Widevine DRM Stream
            https://cdn.example.com/stream.mpd?drm=widevine
            #EXTINF:-1,Private IP Metadata Attack
            http://169.254.169.254/latest/meta-data/
            #EXTINF:-1,Valid Channel
            https://stream.example.com/live.m3u8
            orphaned-url-without-extinf.m3u8
        """.trimIndent()

        val parsed = M3uParser.parse(sample)
        assertEquals(1, parsed.size)
        assertEquals("Valid Channel", parsed[0].name)

        assertFalse(UrlSecurityValidator.isSafeStreamUrl("intent://foo#Intent"))
        assertTrue(UrlSecurityValidator.hasDrmManifestDirectives("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key\""))
    }

    @Test
    fun `handles empty or corrupted manifests gracefully`() {
        assertTrue(M3uParser.parse("").isEmpty())
        assertTrue(M3uParser.parse("   \n#EXTM3U\n#EXTINF:-1,NoUrlOnly\n").isEmpty())
        assertTrue(M3uParser.parse("<html><body>404 Not Found</body></html>").isEmpty())
    }

    @Test
    fun `normalizeKey folds Turkish characters and strips quality suffixes`() {
        assertEquals("trt1", M3uParser.normalizeKey("TRT 1 (1080p)"))
        assertEquals("trt1", M3uParser.normalizeKey("TRT 1 HD"))
        assertEquals("kanald", M3uParser.normalizeKey("KANAL D (1080p) [Geo-blocked]"))
        assertEquals("trtsporyildiz", M3uParser.normalizeKey("TRT Spor Yıldız"))
        assertEquals("cocuk", M3uParser.foldTurkishChars("ÇOCUK".lowercase()))
    }

    @Test
    fun `getAllStreamUrls deduplicates canonical https and http duplicates`() {
        val ch = Channel(
            id = "trt1.tr",
            name = "TRT 1 HD",
            groupName = "Genel",
            url = "https://iptv-org.github.io/stream/master.m3u8",
            backupUrls = "http://iptv-org.github.io/stream/master.m3u8|https://backup1.example/a.m3u8|https://backup1.example/a.m3u8/"
        )
        assertEquals(
            listOf(
                "https://iptv-org.github.io/stream/master.m3u8",
                "https://backup1.example/a.m3u8"
            ),
            ch.getAllStreamUrls()
        )
    }
}
