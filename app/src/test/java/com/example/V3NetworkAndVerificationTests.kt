package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.data.AppDatabase
import com.example.data.Channel
import com.example.data.ChannelIdentityEngine
import com.example.data.ChannelMetadataEntry
import com.example.data.ChannelRepository
import com.example.data.ChannelSourceEntity
import com.example.data.ChannelStreamStatus
import com.example.data.EnrichedChannelsData
import com.example.data.EpgFetcher
import com.example.data.EpgParser
import com.example.data.M3uParser
import com.example.data.PlaylistSourceManager
import com.example.data.PlaylistSourceSpec
import com.example.data.SettingsManager
import com.example.data.StreamHealthChecker
import com.example.data.StreamHealthVerifier
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V3NetworkAndVerificationTests {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ==================== 1. IPTV NEXUS ENDPOINTS + SYNC HISTORY ====================

    @Test
    fun `nexus index tr slice online health regional and incremental changes sync accurately`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val baseUrl = "http://127.0.0.1:$port"

        server.createContext("/api/v1/index.json") { ex ->
            val body = """
                {
                  "generated_at": "2026-11-30T18:00:00Z",
                  "total_channels": 3200,
                  "online_channels": 2100,
                  "turkey_channels": 180
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/by-country/tr.json") { ex ->
            val body = """
                [
                  {
                    "id": "NOW.tr@SD",
                    "name": "NOW TV",
                    "country": "TR",
                    "categories": ["general"],
                    "website": "https://www.nowtv.com.tr/canli-yayin",
                    "logo": "https://cdn.example/now.png",
                    "streams": [
                      {"url": "https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv_720p.m3u8"}
                    ]
                  },
                  {
                    "id": "EmptyWebOnly.tr",
                    "name": "Web Sadece Kanal TR",
                    "country": "TR",
                    "categories": ["general"],
                    "website": "https://www.websadece.example.tr/canli",
                    "streams": []
                  }
                ]
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/channels.online.json") { ex ->
            val body = """[{"id": "NOW.tr", "url": "https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv_720p.m3u8"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/health.json") { ex ->
            val body = """{"online": 2100, "offline": 400}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/regional.json") { ex ->
            val body = """
                [
                  {
                    "channel_id": "GeoTest.tr",
                    "country": "TR",
                    "geo_blocked": true,
                    "blocked_regions": ["US", "DE"],
                    "allowed_regions": ["TR"]
                  }
                ]
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/v1/changes.json") { ex ->
            val body = """
                {
                  "generated_at": "2026-11-30T19:00:00Z",
                  "added": [{"id": "NewDiscovery.tr", "name": "Yeni Kanal TR", "country": "TR", "url": "https://cdn.example/new.m3u8"}],
                  "updated": [],
                  "removed": []
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/playlists/country/tr.m3u") { ex ->
            val body = """
                #EXTM3U
                #EXTINF:-1 tvg-id="TRT1.tr" tvg-country="TR" group-title="Genel",TRT 1
                https://cdn.example/trt1.m3u8
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.start()
        try {
            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                streamHealthDao = db.streamHealthDao(),
                customClient = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build(),
                v2CatalogDao = db.v2CatalogDao(),
                v3SyncDao = db.v3SyncDao(),
                nexusBaseUrl = baseUrl,
                iptvOrgApiBaseUrl = "$baseUrl/org"
            )

            val idx = manager.fetchNexusIndex()
            assertNotNull(idx)
            assertEquals("2026-11-30T18:00:00Z", idx!!.generatedAt)
            assertEquals(180, idx.turkeyChannels)

            val trSliceSpec = PlaylistSourceSpec(
                name = "IPTV Nexus Türkiye M3U",
                url = "$baseUrl/playlists/country/tr.m3u",
                priority = 1,
                sourceId = "iptv_nexus_tr_m3u"
            )
            val merged = manager.fetchAndMergeAllSources(
                existingFavorites = emptySet(),
                includeInternational = false,
                customSpecsOverride = listOf(trSliceSpec)
            )

            assertEquals("2026-11-30T18:00:00Z", merged.nexusGeneratedAt)
            assertTrue(merged.syncHistoryEntries.isNotEmpty())
            assertTrue(merged.regionalEntries.any { it.channelId == "GeoTest.tr" && it.isGeoBlocked })
            assertTrue(merged.channelSources.isNotEmpty())

            // EmptyWebOnly.tr has empty streams[] + website -> MUST NOT be dropped (Catalog decoupling)
            val webOnly = merged.channels.find { it.id == "EmptyWebOnly.tr" || it.name == "Web Sadece Kanal TR" }
            assertNotNull(webOnly)
            assertEquals("", webOnly!!.url)
            assertEquals(ChannelStreamStatus.OFFICIAL_WEB_ALTERNATIVE, webOnly.streamStatus)
            assertEquals("https://www.websadece.example.tr/canli", webOnly.officialWebUrl)

            // Untested stream must never start marked as WORKING
            val trt = merged.channels.find { it.id == "trt1.tr" }
            assertNotNull(trt)
            assertFalse(trt!!.isWorking)
            assertEquals(ChannelStreamStatus.VERIFYING, trt.streamStatus)

            // Incremental changes.json check
            val (genAt, delta) = manager.fetchIncrementalNexusChanges(lastKnownGeneratedAt = null)
            assertEquals("2026-11-30T18:00:00Z", genAt)
            assertTrue(delta.any { it.id == "NewDiscovery.tr" && it.isNewDiscovery })
        } finally {
            server.stop(0)
        }
    }

    // ==================== 2. NOW TV (TURKEY) VERIFICATION SUITE ====================

    @Test
    fun `now tv turkey identity aliases feed split candidate and web fallback are strictly isolated from foreign now`() = runTest {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="NOW.tr@SD" tvg-country="TR" group-title="Genel",NOW (FOX Türkiye)
            https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv_720p.m3u8
            #EXTINF:-1 tvg-id="NOW.us" tvg-country="US" group-title="Dünya",NOW
            https://cdn.us.example/now_us.m3u8
            #EXTINF:-1 tvg-id="NOWTV.uk" tvg-country="GB" group-title="Dünya",NOW TV
            https://cdn.uk.example/now_uk.m3u8
            #EXTINF:-1 tvg-id="Fox.tr" tvg-country="TR" group-title="Genel",FOX Türkiye
            https://backup.tr.example/fox_tr.m3u8
        """.trimIndent()

        val parsed = M3uParser.parse(m3u, sourceName = "TestM3U", sourceId = "src_test")

        // 1. Verify feed splitting on NOW.tr@SD
        val nowSd = parsed.first { it.name.contains("FOX Türkiye") }
        assertEquals("NOW.tr", nowSd.id)
        assertEquals("SD", nowSd.feed)
        assertFalse(nowSd.isWorking)
        assertEquals(ChannelStreamStatus.VERIFYING, nowSd.streamStatus)

        // 2. Merge with EnrichedChannelsData nowtv.tr
        val seedNow = EnrichedChannelsData.ENRICHED_CHANNELS.first { it.id == "nowtv.tr" }
        val report = ChannelIdentityEngine.mergeAuthorizedCatalogWithReport(
            curated = listOf(seedNow),
            fetched = listOf(parsed),
            metadataMap = mapOf(
                "nowtv.tr" to ChannelMetadataEntry(
                    id = "nowtv.tr",
                    name = "NOW TV",
                    altNames = listOf("NOW", "NOW Türkiye", "NOW (FOX Türkiye)", "FOX Türkiye", "FOX TV", "NOW.tr", "NOWTV.tr", "Fox.tr"),
                    country = "TR",
                    officialWebUrl = "https://www.nowtv.com.tr/canli-yayin"
                )
            ),
            includeInternational = true
        )

        // 3. Turkish NOW aliases merged into canonical nowtv.tr
        val mergedNowTr = report.channels.find { it.id == "nowtv.tr" }
        assertNotNull(mergedNowTr)
        assertEquals("TR", mergedNowTr!!.country)
        assertEquals("https://www.nowtv.com.tr/canli-yayin", mergedNowTr.officialWebUrl)

        val candidates = mergedNowTr.getAllStreamUrls()
        assertTrue(candidates.contains("https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv_720p.m3u8"))
        assertTrue(candidates.contains("https://backup.tr.example/fox_tr.m3u8"))

        // 4. Foreign NOW channels (US & GB) MUST remain separate and NEVER collide with nowtv.tr
        assertFalse(candidates.contains("https://cdn.us.example/now_us.m3u8"))
        assertFalse(candidates.contains("https://cdn.uk.example/now_uk.m3u8"))
        val foreignUs = report.channels.find { it.id == "NOW.us" }
        val foreignUk = report.channels.find { it.id == "NOWTV.uk" }
        assertNotNull(foreignUs)
        assertNotNull(foreignUk)
        assertNotEquals(foreignUs?.id, mergedNowTr.id)
        assertNotEquals(foreignUk?.id, mergedNowTr.id)

        // 5. Alias map seeds all Turkish NOW TV variants cleanly
        assertTrue(report.aliases.any { it.canonicalChannelId == "nowtv.tr" && it.displayName == "NOW (FOX Türkiye)" })

        // 6. EPGFetcher resolves NOW.tr / NOWTV.tr / Fox.tr -> nowtv.tr
        val epgServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        epgServer.createContext("/epg.xml") { ex ->
            val xml = """
                <tv>
                  <programme start="20261130090000 +0300" stop="20261130100000 +0300" channel="NOW.tr">
                    <title>Çalar Saat</title>
                  </programme>
                  <programme start="20261130120000 +0300" stop="20261130130000 +0300" channel="NOWTV.tr">
                    <title>Orta Sayfa</title>
                  </programme>
                  <programme start="20261130190000 +0300" stop="20261130200000 +0300" channel="Fox.tr">
                    <title>Ana Haber</title>
                  </programme>
                </tv>
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, xml.size.toLong())
            ex.responseBody.use { it.write(xml) }
        }
        epgServer.start()
        try {
            val fetcher = EpgFetcher(
                okHttpClient = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build(),
                epgSourcesOverride = listOf("http://127.0.0.1:${epgServer.address.port}/epg.xml")
            )
            val programs = fetcher.fetchAndMergeEpg(listOf(mergedNowTr))
            assertEquals(3, programs.size)
            assertTrue(programs.all { it.channelTvgId == "nowtv.tr" })
        } finally {
            epgServer.stop(0)
        }
    }

    // ==================== 3. 7-STAGE STREAM PROBE & RETRY/BACKOFF ====================

    @Test
    fun `7 stage verifier validates healthy stream rejects html masquerade and logs StreamPlaybackTestEntity`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/ok.m3u8") { ex ->
            val body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n/seg.ts\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/seg.ts") { ex ->
            val tsBytes = ByteArray(188) { idx -> if (idx == 0) 0x47.toByte() else 0x11.toByte() }
            ex.sendResponseHeaders(200, tsBytes.size.toLong())
            ex.responseBody.use { it.write(tsBytes) }
        }
        server.createContext("/fake_seg.m3u8") { ex ->
            val body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n/error.html\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/error.html") { ex ->
            val body = "<!DOCTYPE html><html><body>Access Denied</body></html>".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/geo_blocked.m3u8") { ex ->
            ex.sendResponseHeaders(403, -1)
            ex.close()
        }
        server.start()

        try {
            val verifier = StreamHealthVerifier(
                OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            )

            // Healthy stream reaches stage 6
            val okReport = verifier.probeStream("http://127.0.0.1:$port/ok.m3u8")
            assertTrue(okReport.isPlayable)
            assertTrue(okReport.stageReached >= 5)
            assertTrue(okReport.dnsResolved)
            assertTrue(okReport.manifestValid)
            assertTrue(okReport.mediaPlaylistValid)
            assertTrue(okReport.segmentBytesRead >= 188)
            val okEntity = okReport.toPlaybackTestEntity("nowtv.tr", "iptv_nexus")
            db.v3SyncDao().insertPlaybackTest(okEntity)

            // HTML masquerading as segment fails Stage 5
            val htmlReport = verifier.probeStream("http://127.0.0.1:$port/fake_seg.m3u8")
            assertFalse(htmlReport.isPlayable)
            assertEquals(5, htmlReport.stageReached)
            assertTrue(htmlReport.stageName.startsWith("SEGMENT_BYTES"))

            // 403 classified as GEO_BLOCKED / REGIONAL_RESTRICTION
            val geoReport = verifier.probeStream("http://127.0.0.1:$port/geo_blocked.m3u8")
            assertFalse(geoReport.isPlayable)
            assertEquals("GEO_BLOCKED", geoReport.geoStatus)
            assertEquals(403, geoReport.httpStatus)
            val geoHealth = verifier.buildHealthFromReport(
                report = geoReport,
                channelId = "nowtv.tr",
                sourceName = "Test"
            )
            assertEquals("GEO_BLOCKED", geoHealth.geoStatus)

            val tests = db.v3SyncDao().observeRecentPlaybackTests().first()
            assertEquals(1, tests.size)
            assertTrue(tests.first().succeeded)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `http 429 rate limit with retry-after recovers cleanly on retry and records verifier backoff`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val attempts = AtomicInteger(0)

        server.createContext("/ratelimited.m3u") { ex ->
            val n = attempts.incrementAndGet()
            if (n == 1) {
                ex.responseHeaders.add("Retry-After", "0")
                ex.sendResponseHeaders(429, -1)
                ex.close()
            } else {
                val body = "#EXTM3U\n#EXTINF:-1 tvg-id=\"RateTest.tr\" tvg-country=\"TR\",Rate Test TR\nhttps://cdn.example/ratetest.m3u8\n".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }
        server.createContext("/stream429.m3u8") { ex ->
            ex.responseHeaders.add("Retry-After", "15")
            ex.sendResponseHeaders(429, -1)
            ex.close()
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:$port"
            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                customClient = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build(),
                nexusBaseUrl = baseUrl,
                iptvOrgApiBaseUrl = "$baseUrl/org"
            )
            val spec = PlaylistSourceSpec("RateLimitSrc", "$baseUrl/ratelimited.m3u", 1, sourceId = "src_ratelimit")
            val merged = manager.fetchAndMergeAllSources(
                existingFavorites = emptySet(),
                includeInternational = false,
                customSpecsOverride = listOf(spec)
            )
            assertTrue(attempts.get() >= 2)
            assertTrue(merged.channels.any { it.id == "RateTest.tr" || it.name == "Rate Test TR" })

            // Verifier honors Retry-After header when computing circuitOpenUntil & retryAfterUntil
            val verifier = StreamHealthVerifier(OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build())
            val report429 = verifier.probeStream("$baseUrl/stream429.m3u8")
            assertEquals(429, report429.httpStatus)
            assertEquals(15_000L, report429.retryAfterMs)
            val nowMs = 1_000_000L
            val health429 = verifier.buildHealthFromReport(
                report = report429,
                channelId = "RateTest.tr",
                sourceName = "RateLimitSrc",
                nowMs = nowMs
            )
            assertEquals(nowMs + 15_000L, health429.retryAfterUntil)
            assertTrue(health429.circuitOpenUntil >= nowMs + 15_000L)
        } finally {
            server.stop(0)
        }
    }

    // ==================== 4. SAFE SOURCE REMOVAL, SEARCH.JSON & ROLLBACK ====================

    @Test
    fun `corrupt json rollback preserves existing channels and remote search imports channel detail`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val baseUrl = "http://127.0.0.1:$port"

        server.createContext("/api/v1/index.json") { ex ->
            val body = """{"generated_at": "2026-11-30T20:00:00Z", "total_channels": 10}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/v1/by-country/tr.json") { ex ->
            val broken = "{not_valid_json_array".toByteArray()
            ex.sendResponseHeaders(200, broken.size.toLong())
            ex.responseBody.use { it.write(broken) }
        }
        server.createContext("/api/v1/changes.json") { ex ->
            val broken = "{broken_changes".toByteArray()
            ex.sendResponseHeaders(200, broken.size.toLong())
            ex.responseBody.use { it.write(broken) }
        }
        server.createContext("/api/v1/search.json") { ex ->
            val body = """
                [
                  {
                    "id": "Haberturk.tr",
                    "name": "Habertürk TV",
                    "country": "TR",
                    "group": "Haber",
                    "website": "https://www.haberturk.com/canliyayin",
                    "url": "https://cdn.example/haberturk.m3u8",
                    "online": true
                  }
                ]
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/v1/channels/Haberturk.tr.json") { ex ->
            val body = """
                {
                  "id": "Haberturk.tr",
                  "name": "Habertürk TV",
                  "country": "TR",
                  "categories": ["news"],
                  "website": "https://www.haberturk.com/canliyayin",
                  "streams": ["https://cdn.example/haberturk.m3u8"]
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val seedChannel = Channel(
                id = "TRT1.tr",
                name = "TRT 1",
                groupName = "Genel",
                url = "https://cdn.example/trt1.m3u8",
                isFavorite = true,
                channelNumber = 1,
                sourceId = "src_keep"
            )
            db.channelDao().insertChannels(listOf(seedChannel))

            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                customClient = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build(),
                v2CatalogDao = db.v2CatalogDao(),
                v3SyncDao = db.v3SyncDao(),
                nexusBaseUrl = baseUrl,
                iptvOrgApiBaseUrl = "$baseUrl/org"
            )
            val repo = ChannelRepository(
                context = context,
                channelDao = db.channelDao(),
                epgDao = db.epgDao(),
                streamHealthDao = db.streamHealthDao(),
                sourceCacheDao = db.sourceCacheDao(),
                sourceManager = manager,
                v2CatalogDao = db.v2CatalogDao(),
                v3SyncDao = db.v3SyncDao()
            )

            // Corrupt JSON must NOT delete existing TRT1.tr
            val syncRes = repo.runIncrementalNexusSync()
            assertTrue(syncRes.isSuccess)
            assertNotNull(db.channelDao().getChannelById("TRT1.tr"))

            // Remote search.json + detail import
            val hits = repo.searchRemoteChannels("habertürk")
            assertEquals(1, hits.size)
            assertEquals("Haberturk.tr", hits.first().id)

            val imported = repo.importRemoteChannel("Haberturk.tr")
            assertNotNull(imported)
            assertTrue(imported!!.isNewDiscovery)
            assertEquals("https://www.haberturk.com/canliyayin", imported.officialWebUrl)
            assertFalse(imported.isWorking)

            // Safe source removal preserves favorite/other channels while removing orphaned channel
            db.v3SyncDao().upsertChannelSources(
                listOf(
                    ChannelSourceEntity("TRT1.tr::src_keep", "TRT1.tr", "src_keep", "KeepSource"),
                    ChannelSourceEntity("Other.tr::src_remove", "Other.tr", "src_remove", "RemoveSource")
                )
            )
            db.channelDao().insertChannels(
                listOf(
                    Channel(id = "Other.tr", name = "Other", groupName = "Genel", url = "https://cdn.example/other.m3u8", sourceId = "src_remove")
                )
            )
            repo.removeSourceSafely("src_remove")
            assertNull(db.channelDao().getChannelById("Other.tr"))
            assertNotNull(db.channelDao().getChannelById("TRT1.tr"))
        } finally {
            server.stop(0)
        }
    }

    // ==================== 5. MIGRATION 6 -> 7, EPG TZ & WORKMANAGER ====================

    @Test
    fun `room migration 6 to 7 preserves favorites watch history and creates v3 tables`() {
        val dbName = "migration_v6_v7_test.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `channels` (
                            `id` TEXT NOT NULL, `name` TEXT NOT NULL, `groupName` TEXT NOT NULL,
                            `url` TEXT NOT NULL, `backupUrls` TEXT NOT NULL, `logoUrl` TEXT,
                            `isFavorite` INTEGER NOT NULL, `channelNumber` INTEGER NOT NULL,
                            `isWorking` INTEGER NOT NULL, `quality` TEXT NOT NULL, `language` TEXT NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `epg_programs` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `channelTvgId` TEXT NOT NULL,
                            `title` TEXT NOT NULL,
                            `startTime` INTEGER NOT NULL,
                            `endTime` INTEGER NOT NULL,
                            `description` TEXT
                        )
                        """.trimIndent()
                    )
                    AppDatabase.MIGRATION_3_4.migrate(db)
                    AppDatabase.MIGRATION_4_5.migrate(db)
                    AppDatabase.MIGRATION_5_6.migrate(db)
                    db.execSQL("INSERT INTO `channels` VALUES ('nowtv.tr','NOW TV','Genel','https://cdn.example/now.m3u8','',NULL,1,4,0,'720p','TR','TR','LIVE','','Yerleşik',55.0)")
                    db.execSQL("INSERT INTO `favorites` VALUES ('nowtv.tr', 1000)")
                    db.execSQL("INSERT INTO `watch_history` VALUES ('nowtv.tr', 2000, 3, 'https://cdn.example/now.m3u8')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()
        try {
            runTest {
                val ch = migrated.channelDao().getChannelById("nowtv.tr")
                assertNotNull(ch)
                assertTrue(ch!!.isFavorite)
                assertEquals(4, ch.channelNumber)
                assertEquals(ChannelStreamStatus.VERIFYING, ch.streamStatus)
                assertEquals(1, migrated.v2CatalogDao().getAllFavoritesSync().size)
                assertEquals(3, migrated.v2CatalogDao().getWatchHistoryForChannel("nowtv.tr")?.watchCount)
                assertEquals(0, migrated.v3SyncDao().getSyncHistorySync().size)
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `epg parser uses Europe Istanbul timezone when offset absent and rejects missing stop`() {
        val xmlNoTz = """
            <tv>
              <programme start="20261130120000" stop="20261130130000" channel="NOW.tr">
                <title>Öğle Haberleri</title>
              </programme>
              <programme start="20261130130000" channel="NOW.tr">
                <title>Eksik Bitişli Program</title>
              </programme>
            </tv>
        """.trimIndent()
        val xmlExplicitIstanbul = """
            <tv>
              <programme start="20261130120000 +0300" stop="20261130130000 +0300" channel="NOW.tr">
                <title>Öğle Haberleri</title>
              </programme>
            </tv>
        """.trimIndent()

        val parsedNoTz = EpgParser.parse(xmlNoTz)
        val parsedExplicit = EpgParser.parse(xmlExplicitIstanbul)

        assertEquals(1, parsedNoTz.size)
        assertEquals("Öğle Haberleri", parsedNoTz.first().title)
        assertEquals(3_600_000L, parsedNoTz.first().endTime - parsedNoTz.first().startTime)
        assertEquals(parsedExplicit.first().startTime, parsedNoTz.first().startTime)
    }

    @Test
    fun `settings sync interval defaults to 12h clamped 6 to 24 and workmanager runs cleanly`() = runTest {
        val settings = SettingsManager(context)
        assertEquals(12, settings.syncIntervalHours.first())
        settings.setSyncIntervalHours(6)
        assertEquals(6, settings.syncIntervalHours.first())
        settings.setSyncIntervalHours(99)
        assertEquals(24, settings.syncIntervalHours.first())
        settings.setAutoSyncEnabled(false)

        val worker = TestListenableWorkerBuilder<StreamHealthChecker>(context).build()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `oversized cached body does not cause OutOfMemoryError and streaming m3u parser stays bounded`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val baseUrl = "http://127.0.0.1:$port"

        // Simulate a 6MB+ M3U response to prove streaming parser handles large playlists without string OOM
        val largeM3uBuilder = StringBuilder("#EXTM3U\n")
        repeat(65_000) { idx ->
            largeM3uBuilder.append("#EXTINF:-1 tvg-id=\"Ch$idx.us\" tvg-country=\"US\" group-title=\"World\",Channel $idx\n")
            largeM3uBuilder.append("https://cdn.example/ch_$idx.m3u8\n")
        }
        largeM3uBuilder.append("#EXTINF:-1 tvg-id=\"TRT1.tr\" tvg-country=\"TR\" group-title=\"Genel\",TRT 1\n")
        largeM3uBuilder.append("https://cdn.example/trt1.m3u8\n")
        val largeM3uBytes = largeM3uBuilder.toString().toByteArray()

        server.createContext("/huge_pool.m3u") { ex ->
            ex.sendResponseHeaders(200, largeM3uBytes.size.toLong())
            ex.responseBody.use { it.write(largeM3uBytes) }
        }
        server.createContext("/api/v1/small.json") { ex ->
            ex.sendResponseHeaders(304, -1)
            ex.close()
        }
        server.start()

        try {
            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                customClient = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build(),
                nexusBaseUrl = baseUrl,
                iptvOrgApiBaseUrl = "$baseUrl/org"
            )

            // 1. Streaming M3U global pool handles >6MB payload via BufferedReader without loading a multi-MB String
            val globalSpec = PlaylistSourceSpec(
                name = "HugeGlobalPool",
                url = "$baseUrl/huge_pool.m3u",
                priority = 6,
                isGlobalPool = true,
                sourceId = "huge_pool"
            )
            val merged = manager.fetchAndMergeAllSources(
                existingFavorites = emptySet(),
                includeInternational = false,
                customSpecsOverride = listOf(globalSpec)
            )
            assertTrue(merged.channels.any { it.id == "trt1.tr" })

            // 2. Oversized legacy .txt cache file (>4MB) on 304 Not Modified is evicted instead of throwing OOM
            val cacheDir = java.io.File(context.cacheDir, "playlist_bodies").apply { mkdirs() }
            val smallUrl = "$baseUrl/api/v1/small.json"
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(smallUrl.toByteArray())
            val hash = digest.take(8).joinToString("") { "%02x".format(it) }
            val oversizedFile = java.io.File(cacheDir, "$hash.txt")
            oversizedFile.outputStream().use { out ->
                val chunk = ByteArray(1024 * 1024) { 'a'.code.toByte() }
                repeat(5) { out.write(chunk) } // 5 MB > 4 MB MAX_STRING_BODY_BYTES
            }
            assertTrue(oversizedFile.exists())
            val body = manager.fetchUrlWithConditionalCache(smallUrl, "SmallJson", acceptJson = true)
            assertNull(body)
            assertFalse(oversizedFile.exists())
        } finally {
            server.stop(0)
        }
    }
}
