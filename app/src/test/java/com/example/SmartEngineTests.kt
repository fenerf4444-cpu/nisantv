package com.example

import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.Channel
import com.example.data.ChannelIdentityEngine
import com.example.data.ChannelMetadataEntry
import com.example.data.ChannelRepository
import com.example.data.DeviceProfileEntity
import com.example.data.EpgFetcher
import com.example.data.EpgParser
import com.example.data.FavoriteEntity
import com.example.data.PlaybackErrorEntity
import com.example.data.PlaybackSessionEntity
import com.example.data.PlaylistSourceManager
import com.example.data.SettingsManager
import com.example.data.SmartLogoResolver
import com.example.data.SourceRegistryEntity
import com.example.data.StreamCandidateEntity
import com.example.data.StreamHealthEntity
import com.example.data.StreamHealthVerifier
import com.example.data.StreamQualityScorer
import com.example.data.WatchHistoryEntity
import com.example.utils.DeviceProfileData
import com.example.utils.DeviceProfileProvider
import com.example.utils.FailoverDecision
import com.example.utils.FailoverErrorClass
import com.example.utils.SmartFailoverPolicy
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartEngineTests {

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
    fun teardown() {
        db.close()
    }

    // ==================== 1. CHANNEL IDENTITY ENGINE ====================

    @Test
    fun `identity engine strictly separates similar broadcaster channels`() {
        val trt1 = Channel(id = "TRT1.tr", name = "TRT 1 HD", groupName = "Genel", url = "https://a.example/1.m3u8")
        val trt2 = Channel(id = "TRT2.tr", name = "TRT 2 HD", groupName = "Genel", url = "https://a.example/2.m3u8")
        val trtSpor = Channel(id = "TRTSpor.tr", name = "TRT Spor", groupName = "Spor", url = "https://a.example/s.m3u8")
        val trtSporYildiz = Channel(id = "TRTSporYildiz.tr", name = "TRT Spor Yıldız", groupName = "Spor", url = "https://a.example/sy.m3u8")
        val kanalD = Channel(id = "KanalD.tr", name = "Kanal D", groupName = "Genel", url = "https://a.example/kd.m3u8")
        val euroD = Channel(id = "EuroD.tr", name = "Euro D", groupName = "Genel", url = "https://a.example/ed.m3u8")
        val showTv = Channel(id = "ShowTV.tr", name = "Show TV", groupName = "Genel", url = "https://a.example/sh.m3u8")
        val showMax = Channel(id = "ShowMax.tr", name = "Show Max", groupName = "Genel", url = "https://a.example/sm.m3u8")
        val tv8 = Channel(id = "TV8.tr", name = "TV8", groupName = "Genel", url = "https://a.example/8.m3u8")
        val tv85 = Channel(id = "TV85.tr", name = "TV8,5", groupName = "Spor", url = "https://a.example/85.m3u8")

        assertTrue(ChannelIdentityEngine.areDistinctChannels(trt1, trt2))
        assertTrue(ChannelIdentityEngine.areDistinctChannels(trtSpor, trtSporYildiz))
        assertTrue(ChannelIdentityEngine.areDistinctChannels(kanalD, euroD))
        assertTrue(ChannelIdentityEngine.areDistinctChannels(showTv, showMax))
        assertTrue(ChannelIdentityEngine.areDistinctChannels(tv8, tv85))
    }

    @Test
    fun `identity engine merges multi-repo channels into one card, deduplicates identical urls and filters blocklist`() {
        val curated = listOf(
            Channel(
                id = "TRT1.tr",
                name = "TRT 1",
                groupName = "Genel",
                url = "https://cdn1.example/trt1.m3u8",
                channelNumber = 1
            )
        )
        val repoA = listOf(
            Channel(
                id = "trt1",
                name = "TRT 1 (1080p)",
                groupName = "Genel",
                url = "https://cdn1.example/trt1.m3u8", // Duplicate URL across repos
                sourceName = "RepoA"
            ),
            Channel(
                id = "BlockedCh.tr",
                name = "Blocked Channel",
                groupName = "Genel",
                url = "https://cdn.example/blocked.m3u8"
            ),
            Channel(
                id = "NsfwCh.tr",
                name = "Adult Channel",
                groupName = "Genel",
                url = "https://cdn.example/nsfw.m3u8"
            )
        )
        val repoB = listOf(
            Channel(
                id = "TRT1.tr",
                name = "TRT 1 FHD",
                groupName = "Genel",
                url = "https://cdn2.example/trt1_backup.m3u8",
                sourceName = "RepoB"
            )
        )

        val merged = ChannelIdentityEngine.mergeAuthorizedCatalog(
            curated = curated,
            fetched = listOf(repoA, repoB),
            blocklistedChannelIds = setOf("blockedch.tr"),
            metadataMap = mapOf(
                "nsfwch.tr" to ChannelMetadataEntry(id = "NsfwCh.tr", name = "Adult Channel", isNsfw = true)
            )
        )

        assertEquals(1, merged.size)
        val urls = merged[0].getAllStreamUrls()
        assertEquals(2, urls.size)
        assertTrue(urls.contains("https://cdn1.example/trt1.m3u8"))
        assertTrue(urls.contains("https://cdn2.example/trt1_backup.m3u8"))
    }

    // ==================== 2. ADAPTIVE QUALITY SCORING ====================

    @Test
    fun `quality scorer starts neutral and favors smooth 720p over stuttering 4k`() {
        val now = 1_700_000_000_000L
        val neutralHttps = StreamQualityScorer.computeScore(null, "https://stream.example/a.m3u8", now)
        assertEquals(57f, neutralHttps, 0.01f)

        val smooth720 = StreamHealthEntity(
            url = "https://smooth720.example/live.m3u8",
            channelId = "TRT1.tr",
            sourceName = "RepoA",
            lastCheckedAt = now,
            lastSuccessAt = now - 60_000L,
            successCount = 12,
            failureCount = 0,
            consecutiveFailures = 0,
            firstFrameTimeMs = 450L,
            avgBufferingMs = 150L,
            width = 1280,
            height = 720,
            sourceReliability = 0.9f
        )
        val stuttering4k = StreamHealthEntity(
            url = "https://stutter4k.example/live.m3u8",
            channelId = "TRT1.tr",
            sourceName = "RepoB",
            lastCheckedAt = now,
            lastSuccessAt = now - 60_000L,
            successCount = 3,
            failureCount = 4,
            consecutiveFailures = 2,
            firstFrameTimeMs = 5200L,
            avgBufferingMs = 5500L,
            width = 3840,
            height = 2160,
            sourceReliability = 0.7f,
            circuitOpenUntil = now + 60_000L
        )

        val scoreSmooth = StreamQualityScorer.computeScore(smooth720, smooth720.url, now)
        val scoreStutter = StreamQualityScorer.computeScore(stuttering4k, stuttering4k.url, now)
        assertTrue("Smooth 720p ($scoreSmooth) should outscore stuttering 4K ($scoreStutter)", scoreSmooth > scoreStutter)

        val ranked = StreamQualityScorer.rankUrls(
            urls = listOf(stuttering4k.url, smooth720.url),
            healthByUrl = mapOf(
                smooth720.url to smooth720.copy(qualityScore = scoreSmooth),
                stuttering4k.url to stuttering4k.copy(qualityScore = scoreStutter)
            ),
            nowMs = now
        )
        assertEquals(smooth720.url, ranked.first())

        assertEquals(15_000L, StreamQualityScorer.computeNextBackoffMs(1))
        assertEquals(30_000L, StreamQualityScorer.computeNextBackoffMs(2))
        assertEquals(900_000L, StreamQualityScorer.computeNextBackoffMs(20))
    }

    // ==================== 3. SMART FAILOVER POLICY ====================

    @Test
    fun `smart failover classifies errors, retries transient then switches backup and respects cancellation reset`() {
        val policy = SmartFailoverPolicy(maxTransientRetriesPerSource = 2)
        val urls = listOf("https://u1.example/a.m3u8", "https://u2.example/b.m3u8", "https://u3.example/c.m3u8")

        assertEquals(
            FailoverErrorClass.TRANSIENT_NETWORK,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        )
        assertEquals(
            FailoverErrorClass.DECODER_RECOVERABLE,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
        )
        assertEquals(
            FailoverErrorClass.PERMANENT_SOURCE,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, httpStatus = 403)
        )
        assertEquals(
            FailoverErrorClass.PERMANENT_SOURCE,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, httpStatus = 401)
        )
        assertEquals(
            FailoverErrorClass.PERMANENT_SOURCE,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, httpStatus = 407)
        )
        assertTrue(
            StreamQualityScorer.isKnownInactive(
                StreamHealthEntity(
                    url = urls[0],
                    channelId = "ch",
                    sourceName = "s",
                    lastHttpStatus = 401,
                    lastCheckedAt = 2000L,
                    lastSuccessAt = 1000L
                ),
                nowMs = 2500L
            )
        )
        assertTrue(
            StreamQualityScorer.isKnownInactive(
                StreamHealthEntity(
                    url = urls[1],
                    channelId = "ch",
                    sourceName = "s",
                    consecutiveFailures = 1,
                    lastCheckedAt = 2000L,
                    lastSuccessAt = 1000L,
                    lastErrorReason = "Connection reset"
                ),
                nowMs = 2500L
            )
        )

        // Two transient retries on u1, then switches to u2 (or skips open circuit u2 -> u3)
        val r1 = policy.decideNextAction(FailoverErrorClass.TRANSIENT_NETWORK, 0, urls)
        assertTrue(r1 is FailoverDecision.RetryTransient && r1.attempt == 1)
        val r2 = policy.decideNextAction(FailoverErrorClass.TRANSIENT_NETWORK, 0, urls)
        assertTrue(r2 is FailoverDecision.RetryTransient && r2.attempt == 2)

        val now = System.currentTimeMillis()
        val openCircuitOnU2 = mapOf(
            urls[1] to StreamHealthEntity(
                url = urls[1],
                channelId = "ch",
                sourceName = "s",
                circuitOpenUntil = now + 120_000L
            )
        )
        val switchAfterExhaust = policy.decideNextAction(FailoverErrorClass.TRANSIENT_NETWORK, 0, urls, openCircuitOnU2, now)
        assertTrue(switchAfterExhaust is FailoverDecision.SwitchToSource)
        assertEquals(2, (switchAfterExhaust as FailoverDecision.SwitchToSource).nextIndex)

        // Resetting for channel switch clears failed state immediately
        policy.resetForNewChannel()
        val decRecover = policy.decideNextAction(FailoverErrorClass.DECODER_RECOVERABLE, 0, urls)
        assertTrue(decRecover is FailoverDecision.RecoverDecoder)

        policy.resetForNewChannel()
        assertEquals(
            FailoverErrorClass.DECODER_RECOVERABLE,
            policy.classifyPlaybackErrorCode(SmartFailoverPolicy.ERROR_CODE_DECODING_RESOURCES_RECLAIMED)
        )
        assertEquals(
            FailoverErrorClass.DECODER_RECOVERABLE,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_UNSPECIFIED, isResourceReclaimed = true)
        )
        val reclaimRecover = policy.decideNextAction(
            FailoverErrorClass.DECODER_RECOVERABLE,
            0,
            urls,
            isResourceReclaimed = true
        )
        assertEquals(FailoverDecision.RecoverDecoder(delayMs = 350L), reclaimRecover)

        val stallSwitch = policy.markStallAndAdvance(0, urls)
        assertTrue(stallSwitch is FailoverDecision.SwitchToSource)
        assertEquals(1, (stallSwitch as FailoverDecision.SwitchToSource).nextIndex)

        // Cleartext HTTP & UnknownHostException immediately trigger PERMANENT_SOURCE failover (zero transient retries)
        assertEquals(
            FailoverErrorClass.PERMANENT_SOURCE,
            policy.classifyPlaybackErrorCode(PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED)
        )
        assertEquals(
            FailoverErrorClass.PERMANENT_SOURCE,
            policy.classifyPlaybackErrorCode(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                isUnknownHost = true
            )
        )
        assertFalse(com.example.data.UrlSecurityValidator.isSafeStreamUrl("http://insecure-random-cdn.example/live.m3u8"))
        assertEquals(
            "https://trkvz-live.ercdn.net/atv/atv.m3u8",
            com.example.data.UrlSecurityValidator.preferHttps("http://trkvz-live.ercdn.net/atv/atv.m3u8")
        )
    }

    // ==================== 4. STREAM HEALTH VERIFIER & HTTP CACHE (LOCAL SERVER) ====================

    @Test
    fun `stream health verifier rejects fake 200 html and drm, accepts valid hls with ts segment`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/fake200.m3u8") { ex ->
            val body = "<html><body>Access Denied</body></html>".toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/drm.m3u8") { ex ->
            val body = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://widevine\"\n#EXTINF:4.0,\nseg0.ts\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/master.m3u8") { ex ->
            val body = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
                /variant.m3u8
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/variant.m3u8") { ex ->
            val body = """
                #EXTM3U
                #EXT-X-TARGETDURATION:4
                #EXTINF:4.0,
                /seg0.ts
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/seg0.ts") { ex ->
            // Valid MPEG-TS packet starting with 0x47 sync byte
            val tsBytes = ByteArray(188) { idx -> if (idx == 0) 0x47.toByte() else 0x11.toByte() }
            ex.sendResponseHeaders(200, tsBytes.size.toLong())
            ex.responseBody.use { it.write(tsBytes) }
        }
        server.start()

        try {
            val verifier = StreamHealthVerifier(
                OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
            )
            val fakeReport = verifier.probeStream("http://127.0.0.1:$port/fake200.m3u8")
            assertFalse(fakeReport.isPlayable)

            val drmReport = verifier.probeStream("http://127.0.0.1:$port/drm.m3u8")
            assertFalse(drmReport.isPlayable)

            val health = verifier.verifyAndBuildHealth(
                url = "http://127.0.0.1:$port/master.m3u8",
                channelId = "TRT1.tr",
                sourceName = "LocalTest"
            )
            assertEquals(1, health.successCount)
            assertEquals(200, health.lastHttpStatus)
            assertEquals("1920x1080", health.resolution)
            assertEquals("avc1.640028", health.videoCodec)
            assertEquals("mp4a.40.2", health.audioCodec)
            assertTrue(health.qualityScore > 65f)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `http cache handles 304 not modified and network failure preserves existing catalog`() = runTest {
        val requestCounter = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="TRT1.tr",TRT 1
            http://127.0.0.1:$port/live.m3u8
        """.trimIndent()

        server.createContext("/tr.m3u") { ex ->
            val callNum = requestCounter.incrementAndGet()
            val ifNoneMatch = ex.requestHeaders.getFirst("If-None-Match")
            if (callNum > 1 && ifNoneMatch == "\"v1-etag\"") {
                ex.sendResponseHeaders(304, -1)
                ex.close()
            } else {
                val bytes = sampleM3u.toByteArray()
                ex.responseHeaders.add("ETag", "\"v1-etag\"")
                ex.responseHeaders.add("Last-Modified", "Wed, 21 Oct 2025 07:28:00 GMT")
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }
        server.createContext("/error500.m3u") { ex ->
            ex.sendResponseHeaders(500, -1)
            ex.close()
        }
        server.start()

        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .build()
            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                streamHealthDao = db.streamHealthDao(),
                customClient = client
            )

            // 1. Initial 200 OK populates cache & ETag
            val first = manager.fetchUrlWithConditionalCache("http://127.0.0.1:$port/tr.m3u", "TestTR")
            assertNotNull(first)
            assertTrue(first!!.contains("TRT 1"))
            val cacheRow = db.sourceCacheDao().getByUrl("http://127.0.0.1:$port/tr.m3u")
            assertEquals("\"v1-etag\"", cacheRow?.etag)

            // 2. Conditional 304 Not Modified returns locally cached body cleanly
            val second = manager.fetchUrlWithConditionalCache("http://127.0.0.1:$port/tr.m3u", "TestTR")
            assertNotNull(second)
            assertEquals(304, db.sourceCacheDao().getByUrl("http://127.0.0.1:$port/tr.m3u")?.lastStatusCode)

            // 3. HTTP 500 records failure safely without throwing
            val failed = manager.fetchUrlWithConditionalCache("http://127.0.0.1:$port/error500.m3u", "BrokenSource")
            assertNull(failed)
            assertEquals(false, db.sourceCacheDao().getByUrl("http://127.0.0.1:$port/error500.m3u")?.isHealthy)
        } finally {
            server.stop(0)
        }

        // 4. Verify ChannelRepository preserves existing catalog when all remote sources are unreachable
        val unreachableClient = OkHttpClient.Builder()
            .connectTimeout(100, TimeUnit.MILLISECONDS)
            .readTimeout(100, TimeUnit.MILLISECONDS)
            .addInterceptor { throw java.io.IOException("Simulated offline network") }
            .build()
        val offlineSourceMgr = PlaylistSourceManager(
            context = context,
            sourceCacheDao = db.sourceCacheDao(),
            streamHealthDao = db.streamHealthDao(),
            customClient = unreachableClient
        )
        val offlineRepo = ChannelRepository(
            context = context,
            channelDao = db.channelDao(),
            epgDao = db.epgDao(),
            streamHealthDao = db.streamHealthDao(),
            sourceCacheDao = db.sourceCacheDao(),
            sourceManager = offlineSourceMgr,
            epgFetcher = EpgFetcher(okHttpClient = unreachableClient, sourceCacheDao = db.sourceCacheDao())
        )

        // Seed initial 12 channels with custom favorite marker
        val initialChannels = (1..12).map { i ->
            Channel(
                id = "custom_$i.tr",
                name = "Custom $i",
                groupName = "Genel",
                url = "https://example.com/$i.m3u8",
                isFavorite = (i == 1),
                channelNumber = i
            )
        }
        db.channelDao().replaceCatalogSafely(initialChannels)

        val syncResult = offlineRepo.syncLivePlaylists(includeInternational = false)
        assertTrue(syncResult.isFailure)
        val preserved = db.channelDao().getAllChannels().first()
        assertEquals(12, preserved.size)
        assertTrue(preserved.first { it.id == "custom_1.tr" }.isFavorite)
    }

    // ==================== 5. GZIP & XMLTV EPG PARSER ====================

    @Test
    fun `epg parser reads gzipped xmltv and survives truncated feeds`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <programme start="20261127080000 +0300" stop="20261127090000 +0300" channel="TRT1.tr">
                <title lang="tr">Sabah Haberleri</title>
                <desc lang="tr">Güncel gelişmeler</desc>
              </programme>
              <programme start="20261127090000 +0300" stop="20261127100000 +0300" channel="Other.uk">
                <title>Filtered Out</title>
              </programme>
            </tv>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(xml.toByteArray(Charsets.UTF_8)) }

        val parsed = EpgParser.parseStream(
            inputStream = baos.toByteArray().inputStream(),
            isGzipped = true,
            allowedChannelIds = setOf("TRT1.tr")
        )
        assertEquals(1, parsed.size)
        assertEquals("Sabah Haberleri", parsed[0].title)
        assertEquals("Güncel gelişmeler", parsed[0].description)

        val truncated = """<tv><programme start="20261127080000" stop="20261127090000" channel="TRT1.tr"><title>Tamamlanan</title></programme><programme><title>Yarim"""
        val partial = EpgParser.parse(truncated)
        assertEquals(1, partial.size)
        assertEquals("Tamamlanan", partial[0].title)
    }

    // ==================== 6. ROOM MIGRATION 3 -> 4 ====================

    @Test
    fun `room migration 3 to 4 preserves channels and favorites and creates health and cache tables`() {
        val dbName = "migration_v3_v4_test.db"
        context.deleteDatabase(dbName)

        // Build legacy v3 database directly via FrameworkSQLiteOpenHelperFactory
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `channels` (
                            `id` TEXT NOT NULL,
                            `name` TEXT NOT NULL,
                            `groupName` TEXT NOT NULL,
                            `url` TEXT NOT NULL,
                            `backupUrls` TEXT NOT NULL,
                            `logoUrl` TEXT,
                            `isFavorite` INTEGER NOT NULL,
                            `channelNumber` INTEGER NOT NULL,
                            `isWorking` INTEGER NOT NULL,
                            `quality` TEXT NOT NULL,
                            `language` TEXT NOT NULL,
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
                    db.execSQL(
                        """
                        INSERT INTO `channels` VALUES (
                            'TRT1.tr', 'TRT 1', 'Genel', 'https://cdn.example/trt1.m3u8', '', NULL, 1, 1, 1, '1080p FHD', 'TR'
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()

        try {
            val ch = migratedDb.channelDao().let { dao ->
                var found: Channel? = null
                runTest {
                    found = dao.getChannelById("TRT1.tr")
                    migratedDb.streamHealthDao().upsert(
                        StreamHealthEntity(url = "https://cdn.example/trt1.m3u8", channelId = "TRT1.tr", sourceName = "Migrated")
                    )
                }
                found
            }
            assertNotNull(ch)
            assertTrue(ch!!.isFavorite)
            assertEquals("TR", ch.country)
            assertEquals("LIVE", ch.contentType)
            assertEquals(55f, ch.qualityScore, 0.01f)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `curated catalog covers all core categories without fabricating fake streams or fake EPG`() = runTest {
        val channels = com.example.data.EnrichedChannelsData.ENRICHED_CHANNELS
        assertTrue(channels.size >= 50)
        assertTrue(channels.none { it.logoUrl?.endsWith(".svg", ignoreCase = true) == true })
        assertTrue(channels.none { it.isWorking })
        val groups = channels.map { it.groupName }.toSet()
        assertTrue(groups.containsAll(listOf("Genel", "Haber", "Spor", "Sinema", "Dizi", "Belgesel", "Müzik", "Çocuk", "Yerel", "Dünya", "Radyo")))

        val repo = ChannelRepository(
            context = context,
            channelDao = db.channelDao(),
            epgDao = db.epgDao(),
            streamHealthDao = db.streamHealthDao(),
            sourceCacheDao = db.sourceCacheDao(),
            v3SyncDao = db.v3SyncDao()
        )
        repo.ensureInitialSeed()
        val (emptyCur, emptyNext) = repo.getBatchedCurrentAndNextPrograms()
        assertTrue(emptyCur.isEmpty())
        assertTrue(emptyNext.isEmpty())

        val now = System.currentTimeMillis()
        db.epgDao().insertPrograms(
            listOf(
                com.example.data.EpgProgram(channelTvgId = "TRT1.tr", title = "Ana Haber", startTime = now - 60_000L, endTime = now + 600_000L),
                com.example.data.EpgProgram(channelTvgId = "TRT1.tr", title = "Dizi Kuşağı", startTime = now + 600_000L, endTime = now + 3_600_000L)
            )
        )
        val (curMap, nextMap) = repo.getBatchedCurrentAndNextPrograms()
        assertEquals("Ana Haber", curMap["TRT1.tr"]?.title)
        assertEquals("Dizi Kuşağı", nextMap["TRT1.tr"]?.title)
    }

    // ==================== 7. HIGH-SPEED PREFETCH & PRE-CHECKED DEAD-LINK SKIPPING ====================

    @Test
    fun `failover skips pre-checked inactive primary link upfront and switches immediately to healthy backup`() {
        val now = System.currentTimeMillis()
        val policy = SmartFailoverPolicy(maxTransientRetriesPerSource = 2)
        val deadPrimary = "https://dead.example/stream.m3u8"
        val healthyBackup = "https://healthy.example/stream.m3u8"
        val urls = listOf(deadPrimary, healthyBackup)

        val healthMap = mapOf(
            deadPrimary to StreamHealthEntity(
                url = deadPrimary,
                channelId = "TRT1.tr",
                lastCheckedAt = now - 5_000L,
                lastSuccessAt = 0L,
                successCount = 0,
                failureCount = 2,
                consecutiveFailures = 2,
                lastHttpStatus = 404,
                circuitOpenUntil = now + 60_000L,
                qualityScore = 5f
            ),
            healthyBackup to StreamHealthEntity(
                url = healthyBackup,
                channelId = "TRT1.tr",
                lastCheckedAt = now - 5_000L,
                lastSuccessAt = now - 5_000L,
                successCount = 5,
                failureCount = 0,
                consecutiveFailures = 0,
                lastHttpStatus = 200,
                firstFrameTimeMs = 280L,
                qualityScore = 92f
            )
        )

        // Upfront initial source selection automatically skips dead primary (index 0) and picks healthy backup (index 1)
        assertEquals(1, policy.selectBestInitialIndex(urls, healthMap, now))

        // Even on transient error when a healthy pre-checked alternative exists, switch immediately instead of retrying slow link
        val secondHealthy = "https://healthy2.example/stream.m3u8"
        val decision = policy.decideNextAction(
            errorClass = FailoverErrorClass.TRANSIENT_NETWORK,
            currentIndex = 0,
            streamUrls = listOf("https://flaky.example/a.m3u8", secondHealthy),
            healthByUrl = mapOf(
                secondHealthy to healthMap[healthyBackup]!!.copy(url = secondHealthy)
            ),
            nowMs = now
        )
        assertTrue(decision is FailoverDecision.SwitchToSource)
        assertEquals(1, (decision as FailoverDecision.SwitchToSource).nextIndex)
    }

    @Test
    fun `prefetch engine verifies streams via coroutines, promotes active backup and skips dead channel on zap`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/dead.m3u8") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/live_ok.m3u8") { ex ->
            val body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n/seg_ok.ts\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/seg_ok.ts") { ex ->
            val tsBytes = ByteArray(188) { idx -> if (idx == 0) 0x47.toByte() else 0x22.toByte() }
            ex.sendResponseHeaders(200, tsBytes.size.toLong())
            ex.responseBody.use { it.write(tsBytes) }
        }
        server.start()

        try {
            val deadPrimaryUrl = "http://127.0.0.1:$port/dead.m3u8"
            val liveBackupUrl = "http://127.0.0.1:$port/live_ok.m3u8"

            val ch1 = Channel(
                id = "CH1.tr",
                name = "Channel One",
                groupName = "Genel",
                url = deadPrimaryUrl,
                backupUrls = liveBackupUrl,
                channelNumber = 1
            )
            val chDeadOnly = Channel(
                id = "CH2.tr",
                name = "Channel Dead",
                groupName = "Genel",
                url = "http://127.0.0.1:$port/dead.m3u8?ch=2",
                channelNumber = 2
            )
            val ch3 = Channel(
                id = "CH3.tr",
                name = "Channel Three",
                groupName = "Genel",
                url = "http://127.0.0.1:$port/live_ok.m3u8?ch=3",
                channelNumber = 3
            )
            db.channelDao().insertChannels(listOf(ch1, chDeadOnly, ch3))

            val verifier = StreamHealthVerifier(
                OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            )
            val prefetchEngine = com.example.data.StreamPrefetchEngine(
                context = context,
                channelDao = db.channelDao(),
                streamHealthDao = db.streamHealthDao(),
                verifier = verifier,
                maxConcurrency = 3,
                networkCheckOverride = { true }
            )

            val checked = prefetchEngine.prefetchChannels(listOf(ch1, chDeadOnly, ch3), maxUrlsPerChannel = 2)
            assertTrue(checked >= 3)

            // CH1 should have promoted liveBackupUrl to primary and kept deadPrimaryUrl as backup
            val updatedCh1 = db.channelDao().getChannelById("CH1.tr")
            assertNotNull(updatedCh1)
            assertEquals(liveBackupUrl, updatedCh1!!.url)
            assertTrue(updatedCh1.isWorking)

            // CH2 (dead only) should be marked inactive so zapping skips straight to CH3
            val healthSnapshot = prefetchEngine.healthMapFlow.first()
            val updatedChannels = db.channelDao().getAllChannels().first()
            val nextActiveIdx = prefetchEngine.selectBestActiveChannelIndex(
                channels = updatedChannels,
                healthByUrl = healthSnapshot,
                startIndex = 1 // points at CH2 dead
            )
            assertEquals("CH3.tr", updatedChannels[nextActiveIdx].id)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `stream health verifier rejects master 200 when live-edge segment returns 503`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/master_503.m3u8") { ex ->
            val body = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
                /v360.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1920x1080
                /v1080.m3u8
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v360.m3u8") { ex ->
            val body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n/ok.ts\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v1080.m3u8") { ex ->
            val body = """
                #EXTM3U
                #EXT-X-TARGETDURATION:4
                #EXTINF:4.0,
                /ok.ts
                #EXTINF:4.0,
                /edge_503.ts
                #EXTINF:4.0,
                /ok.ts
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/ok.ts") { ex ->
            val tsBytes = ByteArray(188) { idx -> if (idx == 0) 0x47.toByte() else 0x33.toByte() }
            ex.sendResponseHeaders(200, tsBytes.size.toLong())
            ex.responseBody.use { it.write(tsBytes) }
        }
        server.createContext("/edge_503.ts") { ex ->
            ex.sendResponseHeaders(503, -1)
            ex.close()
        }
        server.start()

        try {
            val verifier = StreamHealthVerifier(
                OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            )
            val report = verifier.probeStream("http://127.0.0.1:$port/master_503.m3u8")
            assertFalse(report.isPlayable)
            assertEquals(503, report.httpStatus)
        } finally {
            server.stop(0)
        }
    }

    // ==================== 8. V2 MIGRATION 4 -> 5, DEVICE PROFILE & DASH MPD ====================

    @Test
    fun `room migration 4 to 5 preserves existing records and enables v2 catalog and telemetry tables`() {
        val dbName = "migration_v4_v5_test.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `channels` (
                            `id` TEXT NOT NULL,
                            `name` TEXT NOT NULL,
                            `groupName` TEXT NOT NULL,
                            `url` TEXT NOT NULL,
                            `backupUrls` TEXT NOT NULL,
                            `logoUrl` TEXT,
                            `isFavorite` INTEGER NOT NULL,
                            `channelNumber` INTEGER NOT NULL,
                            `isWorking` INTEGER NOT NULL,
                            `quality` TEXT NOT NULL,
                            `language` TEXT NOT NULL,
                            `country` TEXT NOT NULL DEFAULT 'TR',
                            `contentType` TEXT NOT NULL DEFAULT 'LIVE',
                            `feed` TEXT NOT NULL DEFAULT '',
                            `sourceName` TEXT NOT NULL DEFAULT 'Yerleşik',
                            `qualityScore` REAL NOT NULL DEFAULT 55.0,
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
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `stream_health` (
                            `url` TEXT NOT NULL,
                            `channelId` TEXT NOT NULL,
                            `sourceName` TEXT NOT NULL,
                            `lastCheckedAt` INTEGER NOT NULL,
                            `lastSuccessAt` INTEGER NOT NULL,
                            `successCount` INTEGER NOT NULL,
                            `failureCount` INTEGER NOT NULL,
                            `consecutiveFailures` INTEGER NOT NULL,
                            `lastHttpStatus` INTEGER NOT NULL,
                            `firstFrameTimeMs` INTEGER NOT NULL,
                            `avgBufferingMs` INTEGER NOT NULL,
                            `videoCodec` TEXT NOT NULL,
                            `audioCodec` TEXT NOT NULL,
                            `resolution` TEXT NOT NULL,
                            `width` INTEGER NOT NULL,
                            `height` INTEGER NOT NULL,
                            `bitrateBps` INTEGER NOT NULL,
                            `sourceReliability` REAL NOT NULL,
                            `geoStatus` TEXT NOT NULL,
                            `qualityScore` REAL NOT NULL,
                            `circuitOpenUntil` INTEGER NOT NULL,
                            `lastErrorReason` TEXT NOT NULL,
                            PRIMARY KEY(`url`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `source_caches` (
                            `url` TEXT NOT NULL,
                            `sourceName` TEXT NOT NULL,
                            `etag` TEXT,
                            `lastModified` TEXT,
                            `lastFetchedAt` INTEGER NOT NULL,
                            `lastStatusCode` INTEGER NOT NULL,
                            `itemCount` INTEGER NOT NULL,
                            `contentHash` TEXT NOT NULL,
                            `isHealthy` INTEGER NOT NULL,
                            `lastError` TEXT NOT NULL,
                            PRIMARY KEY(`url`)
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO `channels` VALUES (
                            'TRT1.tr', 'TRT 1 HD', 'Genel', 'https://cdn.example/trt1.m3u8', '', NULL, 1, 1, 1, '1080p FHD', 'TR', 'TR', 'LIVE', 'HD', 'Yerleşik', 88.0
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO `stream_health` VALUES (
                            'https://cdn.example/trt1.m3u8', 'TRT1.tr', 'Yerleşik', 1000, 1000, 5, 0, 0, 200, 320, 100, 'avc1.640028', 'mp4a.40.2', '1920x1080', 1920, 1080, 4500000, 0.95, 'ACCESSIBLE', 91.5, 0, ''
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()

        try {
            runTest {
                val ch = migratedDb.channelDao().getChannelById("TRT1.tr")
                assertNotNull(ch)
                assertTrue(ch!!.isFavorite)

                val health = migratedDb.streamHealthDao().getByUrl("https://cdn.example/trt1.m3u8")
                assertNotNull(health)
                assertEquals("UNKNOWN", health!!.healthState)
                assertEquals(0L, health.retryAfterUntil)

                // Verify all V2 catalog and telemetry tables accept inserts and queries
                migratedDb.v2CatalogDao().upsertSources(
                    listOf(SourceRegistryEntity(sourceId = "src_1", name = "TestRepo", url = "https://repo.example/tr.m3u", lastStatusCode = 200, itemCount = 10))
                )
                migratedDb.v2CatalogDao().upsertCandidates(
                    listOf(StreamCandidateEntity(candidateUrl = "https://cdn.example/trt1.m3u8", channelId = "TRT1.tr", isPrimary = true))
                )
                migratedDb.v2CatalogDao().upsertFavorite(FavoriteEntity(channelId = "TRT1.tr", addedAt = 2000L))
                migratedDb.v2CatalogDao().upsertWatchHistory(WatchHistoryEntity(channelId = "TRT1.tr", lastWatchedAt = 3000L, watchCount = 2))

                val sessionId = migratedDb.v2TelemetryDao().insertPlaybackSession(
                    PlaybackSessionEntity(channelId = "TRT1.tr", streamUrl = "https://cdn.example/trt1.m3u8", startedAt = 4000L, firstFrameMs = 310L)
                )
                assertTrue(sessionId > 0L)
                migratedDb.v2TelemetryDao().insertPlaybackError(
                    PlaybackErrorEntity(channelId = "TRT1.tr", streamUrl = "https://cdn.example/bad.m3u8", errorCode = 2004, httpStatus = 503, errorCategory = "HTTP", message = "HTTP 503", occurredAt = 4500L)
                )
                migratedDb.v2TelemetryDao().upsertDeviceProfile(
                    DeviceProfileEntity(id = "current", formFactor = "TV", sdkInt = 35, totalRamMb = 4096L, hardwareCodecs = "video/avc", screenResolution = "1920x1080", networkType = "ETHERNET", updatedAt = 5000L)
                )

                assertEquals(1, migratedDb.v2CatalogDao().observeSourceRegistry().first().size)
                assertEquals(1, migratedDb.v2CatalogDao().getActiveCandidatesForChannel("TRT1.tr").size)
                assertEquals(1, migratedDb.v2CatalogDao().observeFavorites().first().size)
                assertEquals(2, migratedDb.v2CatalogDao().getWatchHistoryForChannel("TRT1.tr")?.watchCount)
                assertEquals(1, migratedDb.v2TelemetryDao().observeRecentSessions().first().size)
                assertEquals(1, migratedDb.v2TelemetryDao().observeRecentErrors().first().size)
                assertEquals("TV", migratedDb.v2TelemetryDao().observeDeviceProfile().first()?.formFactor)
            }
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `v2 scorer classifies healthState, honors retryAfterUntil and adapts to device codecs`() {
        val now = 1_700_000_000_000L
        val profile = DeviceProfileProvider.collect(context)
        assertTrue(profile.formFactor in setOf("TV", "PHONE", "TABLET"))

        val strictDevice = DeviceProfileData(
            isTvDevice = false,
            formFactor = "PHONE",
            sdkInt = 35,
            totalRamMb = 2048L,
            isLowRamDevice = false,
            hardwareVideoCodecs = setOf("video/avc"),
            softwareVideoCodecs = emptySet(),
            supportedAudioCodecs = setOf("audio/mp4a-latm"),
            maxSupportedHeight = 1080,
            screenResolution = "1080x2400",
            networkType = "WIFI"
        )

        val avcStream = StreamHealthEntity(
            url = "https://cdn.example/avc.m3u8",
            channelId = "TRT1.tr",
            lastCheckedAt = now,
            lastSuccessAt = now,
            successCount = 10,
            firstFrameTimeMs = 350L,
            videoCodec = "avc1.640028",
            height = 1080
        )
        val unsupportedAv1Stream = avcStream.copy(
            url = "https://cdn.example/av1.m3u8",
            videoCodec = "av01.0.08M.08"
        )

        val avcScore = StreamQualityScorer.computeScore(avcStream, avcStream.url, now, strictDevice)
        val av1Score = StreamQualityScorer.computeScore(unsupportedAv1Stream, unsupportedAv1Stream.url, now, strictDevice)
        assertTrue("Supported AVC ($avcScore) must strongly beat unsupported AV1 ($av1Score)", avcScore > av1Score + 40f)

        assertEquals("HEALTHY", StreamQualityScorer.classifyHealthState(avcStream.copy(qualityScore = avcScore), now))
        assertEquals(
            "GEO_BLOCKED",
            StreamQualityScorer.classifyHealthState(
                avcStream.copy(lastCheckedAt = now + 1000L, lastHttpStatus = 403, geoStatus = "GEO_BLOCKED"),
                now + 1000L
            )
        )
        assertEquals(
            "UNSUPPORTED_FORMAT",
            StreamQualityScorer.classifyHealthState(
                avcStream.copy(lastCheckedAt = now + 1000L, lastErrorReason = "DRM korumalı DASH yayın"),
                now + 1000L
            )
        )

        val rateLimited = StreamHealthEntity(
            url = "https://cdn.example/429.m3u8",
            channelId = "TRT1.tr",
            lastCheckedAt = now,
            lastHttpStatus = 429,
            retryAfterUntil = now + 30_000L
        )
        assertTrue(StreamQualityScorer.isCircuitOpen(rateLimited, now))
        assertTrue(StreamQualityScorer.isKnownInactive(rateLimited, now))
        assertEquals("UNHEALTHY", StreamQualityScorer.classifyHealthState(rateLimited, now))
    }

    @Test
    fun `stream health verifier probes dash mpd manifests, rejects drm and parses retry-after`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/live.mpd") { ex ->
            val mpd = """
                <?xml version="1.0" encoding="utf-8"?>
                <MPD type="dynamic" minBufferTime="PT2S">
                  <Period>
                    <AdaptationSet mimeType="video/mp4">
                      <Representation id="1" bandwidth="3500000" width="1920" height="1080" />
                    </AdaptationSet>
                  </Period>
                </MPD>
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/dash+xml")
            ex.sendResponseHeaders(200, mpd.size.toLong())
            ex.responseBody.use { it.write(mpd) }
        }
        server.createContext("/drm.mpd") { ex ->
            val mpd = """
                <MPD type="static">
                  <Period>
                    <AdaptationSet>
                      <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" />
                    </AdaptationSet>
                  </Period>
                </MPD>
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/dash+xml")
            ex.sendResponseHeaders(200, mpd.size.toLong())
            ex.responseBody.use { it.write(mpd) }
        }
        server.createContext("/rate_limit.m3u8") { ex ->
            ex.responseHeaders.add("Retry-After", "45")
            ex.sendResponseHeaders(429, -1)
            ex.close()
        }
        server.start()

        try {
            val verifier = StreamHealthVerifier(
                OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
            )
            val now = 1_700_000_000_000L

            val dashHealth = verifier.verifyAndBuildHealth(
                url = "http://127.0.0.1:$port/live.mpd",
                channelId = "DASH.tr",
                sourceName = "DashTest",
                nowMs = now
            )
            assertEquals(1, dashHealth.successCount)
            assertEquals(1920, dashHealth.width)
            assertEquals(1080, dashHealth.height)
            assertEquals(3_500_000L, dashHealth.bitrateBps)
            assertEquals("HEALTHY", dashHealth.healthState)

            val drmHealth = verifier.verifyAndBuildHealth(
                url = "http://127.0.0.1:$port/drm.mpd",
                channelId = "DRM.tr",
                sourceName = "DashTest",
                nowMs = now
            )
            assertEquals(0, drmHealth.successCount)
            assertEquals("UNSUPPORTED_FORMAT", drmHealth.healthState)

            val limitedHealth = verifier.verifyAndBuildHealth(
                url = "http://127.0.0.1:$port/rate_limit.m3u8",
                channelId = "RL.tr",
                sourceName = "RateTest",
                nowMs = now
            )
            assertEquals(429, limitedHealth.lastHttpStatus)
            assertEquals(now + 45_000L, limitedHealth.retryAfterUntil)
            assertTrue(StreamQualityScorer.isCircuitOpen(limitedHealth, now + 10_000L))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `real logo catalog provides non-svg https png candidates for every curated channel and caches failures`() {
        com.example.ui.LogoResolutionCache.clear()
        val channels = com.example.data.EnrichedChannelsData.ENRICHED_CHANNELS

        for (ch in channels) {
            val primary = ch.logoUrl
            assertNotNull("Missing logoUrl on ${ch.id}", primary)
            assertTrue("Non-HTTPS logoUrl on ${ch.id}: $primary", primary!!.startsWith("https://"))
            assertFalse("SVG logoUrl disallowed on ${ch.id}: $primary", primary.substringBefore('?').endsWith(".svg", ignoreCase = true))

            val candidates = com.example.ui.RealLogoCatalog.candidatesFor(ch)
            assertTrue("No logo candidates for ${ch.id}", candidates.isNotEmpty())
            assertTrue(candidates.all { it.startsWith("https://") && !it.substringBefore('?').endsWith(".svg", ignoreCase = true) })
        }

        val nowTv = channels.first { it.id == "nowtv.tr" }
        val initialCandidates = com.example.ui.RealLogoCatalog.candidatesFor(nowTv)
        assertTrue(initialCandidates.size >= 3)

        com.example.ui.LogoResolutionCache.markFailed(initialCandidates[0])
        val afterFailure = com.example.ui.RealLogoCatalog.candidatesFor(nowTv)
        assertFalse(afterFailure.contains(initialCandidates[0]))
        assertEquals(initialCandidates[1], afterFailure.first())

        com.example.ui.LogoResolutionCache.markResolved("nowtv", initialCandidates[2])
        val afterResolve = com.example.ui.RealLogoCatalog.candidatesFor(nowTv)
        assertEquals(initialCandidates[2], afterResolve.first())
        com.example.ui.LogoResolutionCache.clear()
    }

    @Test
    fun `world tab includes international genres and resolves sub-categories cleanly`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.MainViewModel.skipBackgroundStartupForTests = true
        val vm = com.example.ui.MainViewModel(app)
        try {
            val worldChannels = vm.getChannelsForCategory(com.example.ui.SmartCategoryTab.DUNYA)
            assertTrue(worldChannels.any { it.id == "nhkworld.jp" })
            assertTrue(worldChannels.any { it.id == "euronews.tr" })
            assertTrue(worldChannels.any { it.id == "redbulltv.sports" })
            assertTrue(worldChannels.any { it.id == "nasatv.doc" })
            assertTrue(worldChannels.any { it.id == "trtturk.tr" })

            val subCategories = worldChannels.map { vm.resolveWorldSubCategory(it) }.toSet()
            assertTrue(subCategories.containsAll(listOf("Ulusal", "Haber", "Spor", "Belgesel")))

            assertEquals(
                "Müzik",
                vm.resolveWorldSubCategory(
                    Channel(id = "mtv.intl", name = "MTV Live HD", groupName = "Dünya", url = "https://example.com/mtv.m3u8", country = "US")
                )
            )
            assertEquals(
                "Çocuk",
                vm.resolveWorldSubCategory(
                    Channel(id = "cn.uk", name = "Cartoon Network UK", groupName = "Dünya", url = "https://example.com/cn.m3u8", country = "UK")
                )
            )
        } finally {
            vm.clearForTests()
            com.example.ui.MainViewModel.skipBackgroundStartupForTests = false
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `smart logo resolver matches tvg-id, in_use, feed, alt_names, rejects ambiguous, caches etag 304 and verifies bytes`() = runTest {
        com.example.ui.LogoResolutionCache.clear()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        var channelsHits = 0
        var logosHits = 0
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        val validPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52, 0x01, 0x02)
        val validSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 40\"><rect width=\"100\" height=\"40\"/></svg>".toByteArray()

        server.createContext("/api/channels.json") { ex ->
            channelsHits++
            if (ex.requestHeaders.getFirst("If-None-Match") == "\"ch-etag-1\"") {
                ex.sendResponseHeaders(304, -1)
                ex.close()
                return@createContext
            }
            val body = """
                [
                  {"id": "TRT1.tr", "name": "TRT 1", "alt_names": ["TRT Bir"], "country": "TR", "is_nsfw": false},
                  {"id": "NOW.tr", "name": "NOW", "alt_names": ["FOX Turkiye", "Now TV"], "country": "TR", "is_nsfw": false},
                  {"id": "RegionalOne.tr", "name": "Kent TV", "alt_names": ["Sehir TV"], "country": "TR", "is_nsfw": false},
                  {"id": "RegionalTwo.tr", "name": "Kent TV", "alt_names": ["Sehir TV"], "country": "TR", "is_nsfw": false},
                  {"id": "ForeignFox.us", "name": "NOW", "alt_names": ["FOX"], "country": "US", "is_nsfw": false}
                ]
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("ETag", "\"ch-etag-1\"")
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/feeds.json") { ex ->
            val body = """
                [
                  {"channel": "TRT1.tr", "id": "HD", "is_main": true, "languages": ["tur"]},
                  {"channel": "TRT1.tr", "id": "Avrupa", "is_main": false, "languages": ["tur"]}
                ]
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/api/logos.json") { ex ->
            logosHits++
            if (ex.requestHeaders.getFirst("If-None-Match") == "\"logo-etag-1\"") {
                ex.sendResponseHeaders(304, -1)
                ex.close()
                return@createContext
            }
            val body = """
                [
                  {"channel": "TRT1.tr", "feed": "", "url": "http://127.0.0.1:$port/logos/trt1_old.png", "format": "PNG", "width": 512, "height": 256, "in_use": false},
                  {"channel": "TRT1.tr", "feed": "", "url": "http://127.0.0.1:$port/logos/trt1_general.svg", "format": "SVG", "width": 512, "height": 256, "in_use": true},
                  {"channel": "TRT1.tr", "feed": "Avrupa", "url": "http://127.0.0.1:$port/logos/trt1_avrupa.png", "format": "PNG", "width": 512, "height": 256, "in_use": true},
                  {"channel": "NOW.tr", "feed": "", "url": "http://127.0.0.1:$port/logos/broken_404.png", "format": "PNG", "width": 512, "height": 256, "in_use": true},
                  {"channel": "NOW.tr", "feed": "", "url": "http://127.0.0.1:$port/logos/now_valid.png", "format": "PNG", "width": 512, "height": 256, "in_use": true},
                  {"channel": "RegionalOne.tr", "feed": "", "url": "http://127.0.0.1:$port/logos/regional1.png", "format": "PNG", "width": 512, "height": 256, "in_use": true}
                ]
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("ETag", "\"logo-etag-1\"")
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/backup/tree") { ex ->
            val body = """{"tree": [{"path": "countries/turkey/show-tv-tr.png"}]}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/logos/trt1_general.svg") { ex ->
            ex.responseHeaders.add("Content-Type", "image/svg+xml")
            ex.sendResponseHeaders(200, validSvg.size.toLong())
            ex.responseBody.use { it.write(validSvg) }
        }
        server.createContext("/logos/trt1_avrupa.png") { ex ->
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, validPng.size.toLong())
            ex.responseBody.use { it.write(validPng) }
        }
        server.createContext("/logos/now_valid.png") { ex ->
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, validPng.size.toLong())
            ex.responseBody.use { it.write(validPng) }
        }
        server.createContext("/logos/broken_404.png") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/logos/html_error.png") { ex ->
            val html = "<html><body>Not an image</body></html>".toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }

        server.start()

        try {
            val resolver = SmartLogoResolver(
                context = context,
                logoRegistryDao = db.logoRegistryDao(),
                sourceCacheDao = db.sourceCacheDao(),
                v2CatalogDao = db.v2CatalogDao(),
                customClient = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build(),
                channelsApiUrl = "http://127.0.0.1:$port/api/channels.json",
                feedsApiUrl = "http://127.0.0.1:$port/api/feeds.json",
                logosApiUrl = "http://127.0.0.1:$port/api/logos.json",
                backupRepoTreeUrl = "http://127.0.0.1:$port/backup/tree"
            )

            val trtGeneral = Channel(id = "TRT1.tr", name = "TRT 1 HD", groupName = "Genel", url = "https://stream.example/trt1.m3u8", country = "TR")
            val trtAvrupa = Channel(id = "TRT1.tr@Avrupa", name = "TRT 1 Avrupa", groupName = "Dünya", url = "https://stream.example/trt1eu.m3u8", country = "TR", feed = "Avrupa")
            val nowByAltName = Channel(id = "ch_now_no_tvgid", name = "FOX Türkiye", groupName = "Genel", url = "https://stream.example/now.m3u8", country = "TR")
            val ambiguousRegional = Channel(id = "ch_ambiguous_kent", name = "Kent TV", groupName = "Yerel", url = "https://stream.example/kent.m3u8", country = "TR")

            resolver.syncAndVerifyChannelLogos(
                channels = listOf(trtGeneral, trtAvrupa, nowByAltName, ambiguousRegional),
                includeInternational = false,
                forceRefresh = true
            )

            // 1. TRT1.tr matched general in_use=true SVG logo & verified bytes
            val trtSaved = db.logoRegistryDao().getByChannelId("TRT1.tr")
            assertNotNull(trtSaved)
            assertTrue(trtSaved!!.isVerified)
            assertEquals("http://127.0.0.1:$port/logos/trt1_general.svg", trtSaved.lastWorkingLogoUrl)
            assertEquals("SVG", trtSaved.format)

            // 2. TRT1.tr@Avrupa matched exact Avrupa feed logo separately without merging
            val trtAvrupaSaved = db.logoRegistryDao().getByChannelId("TRT1.tr@Avrupa")
            assertNotNull(trtAvrupaSaved)
            assertTrue(trtAvrupaSaved!!.isVerified)
            assertEquals("http://127.0.0.1:$port/logos/trt1_avrupa.png", trtAvrupaSaved.lastWorkingLogoUrl)

            // 3. Controlled alt_names match resolved NOW.tr, skipped 404 candidate, verified now_valid.png
            val nowSaved = db.logoRegistryDao().getByChannelId("ch_now_no_tvgid")
            assertNotNull(nowSaved)
            assertTrue(nowSaved!!.isVerified)
            assertEquals("http://127.0.0.1:$port/logos/now_valid.png", nowSaved.lastWorkingLogoUrl)

            // 4. Ambiguous name "Kent TV" (two distinct channels) was rejected from auto-matching
            val ambSaved = db.logoRegistryDao().getByChannelId("ch_ambiguous_kent")
            assertNotNull(ambSaved)
            assertEquals("", ambSaved!!.canonicalIptvOrgId)
            assertFalse(ambSaved.isVerified)

            // 5. Reject HTML masquerading as PNG during real verification
            val htmlOutcome = resolver.probeLogoUrl("http://127.0.0.1:$port/logos/html_error.png")
            assertFalse(htmlOutcome.isVerified)

            // 6. Second sync with forceRefresh=false uses disk cache (no re-download); forceRefresh=true hits 304 Not Modified
            val hitsBefore = channelsHits
            resolver.syncAndVerifyChannelLogos(channels = listOf(trtGeneral), forceRefresh = false)
            assertEquals(hitsBefore, channelsHits)

            resolver.syncAndVerifyChannelLogos(channels = listOf(trtGeneral), forceRefresh = true)
            assertEquals(hitsBefore + 1, channelsHits)
            val cacheRow = db.sourceCacheDao().getByUrl("http://127.0.0.1:$port/api/channels.json")
            assertEquals(304, cacheRow?.lastStatusCode)

            // 7. Failing UI render preserves lastWorkingLogoUrl untouched
            resolver.recordUiVerificationResult("TRT1.tr", "http://127.0.0.1:$port/logos/broken_404.png", succeeded = false)
            val preserved = db.logoRegistryDao().getByChannelId("TRT1.tr")
            assertEquals("http://127.0.0.1:$port/logos/trt1_general.svg", preserved?.lastWorkingLogoUrl)
        } finally {
            server.stop(0)
            db.close()
            com.example.ui.LogoResolutionCache.clear()
        }
    }

    @Test
    fun `channel browse mode defaults to uydu first and persists full last state`() = runTest {
        assertEquals(com.example.ui.ChannelBrowseMode.UYDU, com.example.ui.ChannelBrowseMode.entries.first())
        assertEquals(com.example.ui.ChannelBrowseMode.UYDU, com.example.ui.ChannelBrowseMode.fromStored(null))

        val settings = SettingsManager(context)
        assertEquals("UYDU", settings.channelBrowseMode.first())

        settings.setChannelBrowseMode(com.example.ui.ChannelBrowseMode.ROW.name)
        assertEquals("ROW", settings.channelBrowseMode.first())

        settings.setChannelBrowseMode(com.example.ui.ChannelBrowseMode.GRID.name)
        assertEquals("GRID", settings.channelBrowseMode.first())

        settings.setChannelBrowseMode(com.example.ui.ChannelBrowseMode.UYDU.name)
        assertEquals("UYDU", settings.channelBrowseMode.first())

        settings.setLastCategoryTab(com.example.ui.SmartCategoryTab.SPOR.name)
        assertEquals("SPOR", settings.lastCategoryTab.first())

        settings.setWorldFilters("Haber", "EN", "1080p+")
        assertEquals("Haber", settings.lastWorldSubFilter.first())
        assertEquals("EN", settings.lastIntlLangFilter.first())
        assertEquals("1080p+", settings.lastIntlQualityFilter.first())

        settings.setLastChannelId("nowtv.tr")
        assertEquals("nowtv.tr", settings.lastChannelId.first())
    }

    @Test
    fun `logo resolution cache prioritizes iptv-org verified and backup candidates over fallback`() {
        com.example.ui.LogoResolutionCache.clear()
        val ch = com.example.data.EnrichedChannelsData.ENRICHED_CHANNELS.first { it.id == "nowtv.tr" }
        val iptvOrgSvg = "https://upload.wikimedia.org/wikipedia/commons/test/now_iptvorg.svg"
        val backupPng = "https://raw.githubusercontent.com/IPTVtuner/TV-Logos/main/countries/turkey/now-tr.png"

        com.example.ui.LogoResolutionCache.registerCandidates(ch.id, listOf(iptvOrgSvg, backupPng))
        val effective = com.example.ui.LogoResolutionCache.getEffectiveCandidates(ch)
        assertEquals(iptvOrgSvg, effective[0])
        assertEquals(backupPng, effective[1])

        com.example.ui.LogoResolutionCache.markChannelVerified(ch.id, backupPng)
        val afterVerified = com.example.ui.LogoResolutionCache.getEffectiveCandidates(ch)
        assertEquals(backupPng, afterVerified.first())
        com.example.ui.LogoResolutionCache.clear()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun `discontinuity tolerant audio sink absorbs unexpected timestamp discontinuity without firing audio sink error`() {
        var capturedListener: androidx.media3.exoplayer.audio.AudioSink.Listener? = null
        val stubSink = object : androidx.media3.exoplayer.audio.AudioSink {
            override fun setListener(listener: androidx.media3.exoplayer.audio.AudioSink.Listener) {
                capturedListener = listener
            }
            override fun supportsFormat(format: androidx.media3.common.Format) = true
            override fun getFormatSupport(format: androidx.media3.common.Format) =
                androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            override fun getCurrentPositionUs(sourceEnded: Boolean) = 0L
            override fun configure(format: androidx.media3.common.Format, specifiedBufferSize: Int, outputChannels: IntArray?) {}
            override fun play() {}
            override fun handleDiscontinuity() {}
            override fun handleBuffer(buffer: java.nio.ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int) = true
            override fun playToEndOfStream() {}
            override fun isEnded() = false
            override fun hasPendingData() = false
            override fun setPlaybackParameters(playbackParameters: androidx.media3.common.PlaybackParameters) {}
            override fun getPlaybackParameters() = androidx.media3.common.PlaybackParameters.DEFAULT
            override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {}
            override fun getSkipSilenceEnabled() = false
            override fun setAudioAttributes(audioAttributes: androidx.media3.common.AudioAttributes) {}
            override fun getAudioAttributes() = androidx.media3.common.AudioAttributes.DEFAULT
            override fun setAudioSessionId(audioSessionId: Int) {}
            override fun setAuxEffectInfo(auxEffectInfo: androidx.media3.common.AuxEffectInfo) {}
            override fun enableTunnelingV21() {}
            override fun disableTunneling() {}
            override fun setVolume(volume: Float) {}
            override fun pause() {}
            override fun flush() {}
            override fun reset() {}
        }

        val sink = com.example.utils.DiscontinuityTolerantAudioSink(stubSink)
        var discontinuities = 0
        val forwardedErrors = mutableListOf<Exception>()
        sink.setListener(object : androidx.media3.exoplayer.audio.AudioSink.Listener {
            override fun onPositionDiscontinuity() { discontinuities++ }
            override fun onUnderrun(bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {}
            override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {}
            override fun onAudioSinkError(audioSinkError: Exception) {
                forwardedErrors.add(audioSinkError)
            }
        })

        // 6-second PTS discontinuity should be absorbed as position discontinuity, not logged as audio sink error
        capturedListener!!.onAudioSinkError(
            androidx.media3.exoplayer.audio.AudioSink.UnexpectedDiscontinuityException(1086118021813L, 1086112031056L)
        )
        assertEquals(1, discontinuities)
        assertTrue(forwardedErrors.isEmpty())

        // Genuine non-discontinuity errors still surface normally
        val realErr = IllegalStateException("AudioTrack failure")
        capturedListener!!.onAudioSinkError(realErr)
        assertEquals(1, forwardedErrors.size)
        assertEquals(realErr, forwardedErrors.first())
    }

    @Test
    fun `channel smart sorter ranks healthy working streams ahead of unverified and unreachable and uses turkish collation`() {
        val now = 1_750_000_000_000L
        val unreachable = Channel(
            id = "dead.tr",
            name = "Adana TV",
            groupName = "Genel",
            url = "https://stream.example/dead.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.TEMPORARILY_UNREACHABLE,
            qualityScore = 95f,
            country = "TR"
        )
        val unverified = Channel(
            id = "verify.tr",
            name = "Bursa TV",
            groupName = "Genel",
            url = "https://stream.example/verify.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.VERIFYING,
            qualityScore = 70f,
            country = "TR"
        )
        val workingLowRes = Channel(
            id = "work720.tr",
            name = "Çankırı TV",
            groupName = "Genel",
            url = "https://stream.example/work720.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.WORKING,
            quality = "720p",
            qualityScore = 88f,
            country = "TR"
        )
        val workingHighResFast = Channel(
            id = "work1080.tr",
            name = "Şanlıurfa TV",
            groupName = "Genel",
            url = "https://stream.example/work1080.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.WORKING,
            quality = "1080p",
            qualityScore = 89f,
            country = "TR"
        )
        val turkishA = Channel(
            id = "same_a.tr",
            name = "Açık TV",
            groupName = "Genel",
            url = "https://stream.example/a.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.VERIFYING,
            qualityScore = 50f,
            country = "TR"
        )
        val turkishC = Channel(
            id = "same_c.tr",
            name = "Çınar TV",
            groupName = "Genel",
            url = "https://stream.example/c.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.VERIFYING,
            qualityScore = 50f,
            country = "TR"
        )
        val turkishD = Channel(
            id = "same_d.tr",
            name = "Deniz TV",
            groupName = "Genel",
            url = "https://stream.example/d.m3u8",
            streamStatus = com.example.data.ChannelStreamStatus.VERIFYING,
            qualityScore = 50f,
            country = "TR"
        )

        val healthMap = mapOf(
            workingLowRes.url to StreamHealthEntity(
                url = workingLowRes.url,
                channelId = workingLowRes.id,
                successCount = 3,
                lastCheckedAt = now - 5_000L,
                lastSuccessAt = now - 5_000L,
                firstFrameTimeMs = 600L,
                height = 720,
                qualityScore = 88f
            ),
            workingHighResFast.url to StreamHealthEntity(
                url = workingHighResFast.url,
                channelId = workingHighResFast.id,
                successCount = 5,
                lastCheckedAt = now - 5_000L,
                lastSuccessAt = now - 5_000L,
                firstFrameTimeMs = 240L,
                height = 1080,
                qualityScore = 89f
            )
        )

        val sorted = com.example.ui.ChannelSmartSorter.sort(
            listOf(unreachable, turkishD, workingLowRes, turkishC, unverified, workingHighResFast, turkishA),
            healthMap,
            now
        )

        assertEquals("work1080.tr", sorted[0].id)
        assertEquals("work720.tr", sorted[1].id)
        assertEquals("verify.tr", sorted[2].id)
        assertEquals("same_a.tr", sorted[3].id)
        assertEquals("same_c.tr", sorted[4].id)
        assertEquals("same_d.tr", sorted[5].id)
        assertEquals("dead.tr", sorted[6].id)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun `computeProportionalResizeMode zooms matching ratios and fits distinct aspect ratios without cropping`() {
        // AspectMode 0 (Otomatik Tam Oran): 16:9 stream in 16:9 or 18:9 screen fills screen proportionally (ZOOM)
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            com.example.utils.computeProportionalResizeMode(
                aspectMode = 0,
                containerWidth = 1920f,
                containerHeight = 1080f,
                videoWidth = 1280,
                videoHeight = 720
            )
        )
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            com.example.utils.computeProportionalResizeMode(
                aspectMode = 0,
                containerWidth = 2160f,
                containerHeight = 1080f,
                videoWidth = 1920,
                videoHeight = 1080
            )
        )
        // AspectMode 0: 4:3 classic stream on 16:9 screen stays FIT so heads/titles are never cropped
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
            com.example.utils.computeProportionalResizeMode(
                aspectMode = 0,
                containerWidth = 1920f,
                containerHeight = 1080f,
                videoWidth = 720,
                videoHeight = 540
            )
        )
        // Explicit user overrides 1..4
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            com.example.utils.computeProportionalResizeMode(1, 1920f, 1080f, 720, 540)
        )
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
            com.example.utils.computeProportionalResizeMode(2, 1920f, 1080f, 1920, 1080)
        )
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
            com.example.utils.computeProportionalResizeMode(3, 1920f, 1080f, 1920, 1080)
        )
        assertEquals(
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT,
            com.example.utils.computeProportionalResizeMode(4, 1920f, 1080f, 1920, 1080)
        )
    }

    @Test
    fun `viewModel classifies all 13 world sub-categories and keeps current channel uninterrupted on category switch`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.MainViewModel.skipBackgroundStartupForTests = true
        val vm = com.example.ui.MainViewModel(app)
        try {
            val expectations = listOf(
                Channel(id = "w1", name = "BBC World News", groupName = "Dünya", url = "https://a/1") to "Haber",
                Channel(id = "w2", name = "Eurosport 1 International", groupName = "Dünya", url = "https://a/2") to "Spor",
                Channel(id = "w3", name = "Discovery Science", groupName = "Dünya", url = "https://a/3") to "Belgesel",
                Channel(id = "w4", name = "Paramount Movie Channel", groupName = "Dünya", url = "https://a/4") to "Sinema",
                Channel(id = "w5", name = "Drama Series TV", groupName = "Dünya", url = "https://a/5") to "Dizi",
                Channel(id = "w6", name = "MTV Hits Europe", groupName = "Dünya", url = "https://a/6") to "Müzik",
                Channel(id = "w7", name = "Cartoon Network Global", groupName = "Dünya", url = "https://a/7") to "Çocuk",
                Channel(id = "w8", name = "Bloomberg TV", groupName = "Dünya", url = "https://a/8") to "Ekonomi",
                Channel(id = "w9", name = "University Academy TV", groupName = "Dünya", url = "https://a/9") to "Eğitim",
                Channel(id = "w10", name = "Arte Culture Lifestyle", groupName = "Dünya", url = "https://a/10") to "Yaşam",
                Channel(id = "w11", name = "Hamburg Regional City TV", groupName = "Dünya", url = "https://a/11") to "Yerel",
                Channel(id = "w12", name = "France Inter FM", groupName = "Dünya", url = "https://a/12", contentType = "RADIO") to "Radyo",
                Channel(id = "w13", name = "France 2", groupName = "Dünya", url = "https://a/13", country = "FR") to "Ulusal"
            )
            expectations.forEach { (channel, expectedSub) ->
                assertEquals("Failed sub-category for ${channel.name}", expectedSub, vm.resolveWorldSubCategory(channel))
            }

            val initialChannelId = vm.selectedChannel.value?.id
            assertNotNull("Initial channel must be selected on startup", initialChannelId)

            vm.setActiveCategory(com.example.ui.SmartCategoryTab.SPOR)
            assertEquals(com.example.ui.SmartCategoryTab.SPOR, vm.activeCategoryTab.value)
            assertEquals(initialChannelId, vm.selectedChannel.value?.id)

            vm.setActiveCategory(com.example.ui.SmartCategoryTab.HABER)
            assertEquals(com.example.ui.SmartCategoryTab.HABER, vm.activeCategoryTab.value)
            assertEquals(initialChannelId, vm.selectedChannel.value?.id)

            val mixedChannels = listOf(
                Channel(id = "de_news.de", name = "DW Deutsch", groupName = "Haber", country = "DE", language = "DE", url = "https://dw.example/live.m3u8", streamStatus = com.example.data.ChannelStreamStatus.WORKING),
                Channel(id = "espn.us", name = "ESPN Global", groupName = "Spor", country = "US", language = "EN", url = "https://espn.example/live.m3u8", streamStatus = com.example.data.ChannelStreamStatus.WORKING),
                Channel(id = "trtspor.tr", name = "TRT Spor", groupName = "Spor", country = "TR", language = "TR", url = "https://trtspor.example/live.m3u8", streamStatus = com.example.data.ChannelStreamStatus.WORKING),
                Channel(id = "trthaber.tr", name = "TRT Haber", groupName = "Haber", country = "TR", language = "TR", url = "https://trthaber.example/live.m3u8", streamStatus = com.example.data.ChannelStreamStatus.WORKING),
                Channel(id = "trt1.tr", name = "TRT 1", groupName = "Genel", country = "TR", language = "TR", url = "https://trt1.example/live.m3u8", streamStatus = com.example.data.ChannelStreamStatus.WORKING)
            )
            val sortedMixed = com.example.ui.ChannelSmartSorter.sort(mixedChannels, emptyMap())
            assertEquals("trt1.tr", sortedMixed[0].id)
            assertTrue(sortedMixed.take(3).all { it.country == "TR" })
        } finally {
            vm.clearForTests()
            com.example.ui.MainViewModel.skipBackgroundStartupForTests = false
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `logo resolution cache handles concurrent background updates safely and streams backup github tree`() {
        com.example.ui.LogoResolutionCache.clear()
        val initialRev = com.example.ui.LogoResolutionCache.revision

        val workers = (1..8).map { workerIdx ->
            Thread {
                for (i in 1..25) {
                    val chId = "ch_${workerIdx}_$i.tr"
                    val url = "https://cdn.example/$chId.png"
                    com.example.ui.LogoResolutionCache.registerCandidates(chId, listOf(url))
                    com.example.ui.LogoResolutionCache.markChannelVerified(chId, url)
                }
            }
        }
        workers.forEach { it.start() }
        workers.forEach { it.join() }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        assertTrue(com.example.ui.LogoResolutionCache.revision > initialRev)

        val tempTreeFile = java.io.File.createTempFile("github_tree_test", ".json")
        try {
            tempTreeFile.writeText(
                """
                {
                  "sha": "abc123",
                  "tree": [
                    {"path": "countries/turkey/trt-1-tr.png", "type": "blob"},
                    {"path": "countries/turkey/now-tr.svg", "type": "blob"},
                    {"path": "README.md", "type": "blob"}
                  ]
                }
                """.trimIndent()
            )
            val resolver = SmartLogoResolver(context)
            val parsed = resolver.parseGithubBackupTree(tempTreeFile)
            assertTrue(parsed.containsKey("trt1tr"))
            assertTrue(parsed.containsKey("nowtr"))
            assertFalse(parsed.containsKey("readme"))
        } finally {
            tempTreeFile.delete()
            com.example.ui.LogoResolutionCache.clear()
        }
    }

    @Test
    fun `player controller keeps PlayerView attached across channel switches and viewModel starts ready immediately`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.MainViewModel.skipBackgroundStartupForTests = true
        val vm = com.example.ui.MainViewModel(app)
        val controller = com.example.utils.SharedPlayerController(app)
        try {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Catalog should become ready immediately on startup", vm.isCatalogReady.value)
            assertNotNull("Initial channel should be selected immediately", vm.selectedChannel.value)

            val playerView = android.view.LayoutInflater.from(app)
                .inflate(R.layout.player_texture_view, null, false) as androidx.media3.ui.PlayerView
            controller.attachPlayerView(playerView)
            assertEquals(controller.exoPlayer, playerView.player)

            val testChannel = Channel(
                id = "test_switch_1",
                name = "Test TV 1",
                groupName = "Genel",
                url = "https://cdn1.example/live.m3u8",
                backupUrls = "https://cdn2.example/backup.m3u8"
            )
            controller.bindChannel(testChannel, playWhenReady = false)
            controller.switchToSource(1)
            controller.retry()
            controller.ensureSurfaceBound(playerView)

            assertEquals(controller.exoPlayer, playerView.player)
            controller.detachPlayerView(playerView)
            assertNull(playerView.player)
        } finally {
            controller.release()
            vm.clearForTests()
            com.example.ui.MainViewModel.skipBackgroundStartupForTests = false
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `viewModel reorders channels UP DOWN TOP BOTTOM and persists custom order and design settings across restarts`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.MainViewModel.skipBackgroundStartupForTests = true
        val vm = com.example.ui.MainViewModel(app)
        try {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            val tab = com.example.ui.SmartCategoryTab.GENEL
            val initialList = vm.getChannelsForCategory(tab)
            assertTrue("GENEL tab should have at least 4 channels", initialList.size >= 4)

            val thirdChannel = initialList[2]
            val fourthChannel = initialList[3]

            // Move third channel to TOP (En Başa)
            assertTrue(vm.moveChannelInCategory(thirdChannel.id, tab, com.example.ui.ChannelMoveDirection.TOP))
            assertEquals(thirdChannel.id, vm.getChannelsForCategory(tab).first().id)

            // Move it DOWN by 1 (now index 1)
            assertTrue(vm.moveChannelInCategory(thirdChannel.id, tab, com.example.ui.ChannelMoveDirection.DOWN))
            assertEquals(thirdChannel.id, vm.getChannelsForCategory(tab)[1].id)

            // Move it UP back to index 0
            assertTrue(vm.moveChannelInCategory(thirdChannel.id, tab, com.example.ui.ChannelMoveDirection.UP))
            assertEquals(thirdChannel.id, vm.getChannelsForCategory(tab).first().id)

            // Move fourth channel to BOTTOM (En Sona)
            assertTrue(vm.moveChannelInCategory(fourthChannel.id, tab, com.example.ui.ChannelMoveDirection.BOTTOM))
            assertEquals(fourthChannel.id, vm.getChannelsForCategory(tab).last().id)

            // Persist UI design style, audio, brightness, productivity, hardware & last channel
            vm.setUiDesignStyle(com.example.data.UiDesignStyle.TACTILE_INDUSTRIAL)
            vm.setAudioVolumePercent(65)
            vm.setAudioProfile("Sinema")
            vm.setScreenBrightnessPercent(80)
            vm.setAutoPipEnabled(false)
            vm.setAutoResumeFullscreen(true)
            vm.setZappingDelayMs(1000)
            vm.setHapticFeedbackEnabled(false)
            vm.setBufferProfile("Kararlı")
            vm.selectChannel(fourthChannel)
            vm.setActiveCategory(com.example.ui.SmartCategoryTab.SPOR)

            // Pump Main Looper so viewModelScope coroutines & DataStore IO complete without starving Main
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                val allSynced = vm.uiDesignStyle.value == com.example.data.UiDesignStyle.TACTILE_INDUSTRIAL &&
                    vm.audioVolumePercent.value == 65 &&
                    vm.audioProfile.value == "Sinema" &&
                    vm.screenBrightnessPercent.value == 80 &&
                    !vm.autoPipEnabled.value &&
                    vm.autoResumeFullscreen.value &&
                    vm.zappingDelayMs.value == 1000 &&
                    !vm.hapticFeedbackEnabled.value &&
                    vm.bufferProfile.value == "Kararlı" &&
                    vm.customChannelOrder.value.firstOrNull() == thirdChannel.id
                if (allSynced) break
                Thread.sleep(20)
            }

            val settings = SettingsManager(app)
            kotlinx.coroutines.runBlocking {
                assertEquals(com.example.data.UiDesignStyle.TACTILE_INDUSTRIAL, settings.uiDesignStyle.first())
                assertEquals(65, settings.audioVolumePercent.first())
                assertEquals("Sinema", settings.audioProfile.first())
                assertEquals(80, settings.screenBrightnessPercent.first())
                assertEquals(false, settings.autoPipEnabled.first())
                assertEquals(true, settings.autoResumeFullscreen.first())
                assertEquals(1000, settings.zappingDelayMs.first())
                assertEquals(false, settings.hapticFeedbackEnabled.first())
                assertEquals("Kararlı", settings.bufferProfile.first())
                assertEquals(fourthChannel.id, settings.lastChannelId.first())
                assertEquals(com.example.ui.SmartCategoryTab.SPOR.name, settings.lastCategoryTab.first())
                assertEquals(thirdChannel.id, settings.customChannelOrder.first().first())
            }

            // Reset custom order and verify restoration
            vm.resetCustomChannelOrder()
            val resetDeadline = System.currentTimeMillis() + 3_000L
            var persistedEmpty = false
            while (System.currentTimeMillis() < resetDeadline) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                persistedEmpty = kotlinx.coroutines.runBlocking { settings.customChannelOrder.first().isEmpty() }
                if (persistedEmpty && vm.customChannelOrder.value.isEmpty()) break
                Thread.sleep(25)
            }
            assertTrue("DataStore customChannelOrder should be cleared after reset", persistedEmpty)
            assertEquals(initialList.first().id, vm.getChannelsForCategory(tab).first().id)
        } finally {
            vm.clearForTests()
            com.example.ui.MainViewModel.skipBackgroundStartupForTests = false
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `now tv header resolution, html tokenized m3u8 extraction, and single auto-size toggle work properly`() {
        val nowHeaders = com.example.data.UrlSecurityValidator.resolveStreamHeaders(
            streamUrl = "https://nowtv-live-ad.ercdn.net/nowtv/playlist.m3u8",
            officialWebUrl = "https://www.nowtv.com.tr/canli-yayin"
        )
        assertEquals("https://www.nowtv.com.tr", nowHeaders["Origin"])
        assertEquals("https://www.nowtv.com.tr/", nowHeaders["Referer"])

        val fallbackNowHeaders = com.example.data.UrlSecurityValidator.resolveStreamHeaders(
            streamUrl = "https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv_720p.m3u8"
        )
        assertEquals("https://www.nowtv.com.tr", fallbackNowHeaders["Origin"])
        assertEquals("https://www.nowtv.com.tr/", fallbackNowHeaders["Referer"])

        val mockHtml = """
            <script>
              window.__PLAYER_CFG__ = {
                "backup": "https:\/\/cdn.example.net\/nowtv\/chunk_480.m3u8",
                "primary": "https:\/\/uycyyuuzyh.turknet.ercdn.net\/nphindgytw\/nowtv\/nowtv.m3u8?st=abc123\u0026e=1999999999"
              };
            </script>
        """.trimIndent()
        val extracted = com.example.data.UrlSecurityValidator.extractPlayableM3u8FromHtml(
            html = mockHtml,
            baseUrl = "https://www.nowtv.com.tr/canli-yayin"
        )
        assertEquals(2, extracted.size)
        assertEquals(
            "https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv.m3u8?st=abc123&e=1999999999",
            extracted.first()
        )

        val nowTvChannel = com.example.data.EnrichedChannelsData.ENRICHED_CHANNELS.firstOrNull { it.id == "nowtv.tr" }
        assertNotNull(nowTvChannel)
        assertTrue(nowTvChannel!!.getAllStreamUrls().any { it.contains("nowtv-live-ad.ercdn.net") })

        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.MainViewModel.skipBackgroundStartupForTests = true
        val vm = com.example.ui.MainViewModel(app)
        try {
            vm.setAspectRatioMode(0)
            var waitUntil = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < waitUntil && vm.aspectRatio.value != 0) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                Thread.sleep(15)
            }
            assertEquals("Oto Boyut", vm.aspectRatioModeLabel(vm.aspectRatio.value))

            vm.cycleAspectRatio()
            waitUntil = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < waitUntil && vm.aspectRatio.value != 1) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                Thread.sleep(15)
            }
            assertEquals(1, vm.aspectRatio.value)
            assertEquals("Tam Doldur", vm.aspectRatioModeLabel(vm.aspectRatio.value))

            vm.cycleAspectRatio()
            waitUntil = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < waitUntil && vm.aspectRatio.value != 0) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                Thread.sleep(15)
            }
            assertEquals(0, vm.aspectRatio.value)
        } finally {
            vm.clearForTests()
            com.example.ui.MainViewModel.skipBackgroundStartupForTests = false
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `multi-tab category cache reuses sorted instances cleanly and channel binding starts immediately without blocking`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.MainViewModel.skipBackgroundStartupForTests = true
        val vm = com.example.ui.MainViewModel(app)
        val controller = com.example.utils.SharedPlayerController(app)
        try {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            val genelFirst = vm.getChannelsForCategory(com.example.ui.SmartCategoryTab.GENEL)
            val sporFirst = vm.getChannelsForCategory(com.example.ui.SmartCategoryTab.SPOR)
            val genelSecond = vm.getChannelsForCategory(com.example.ui.SmartCategoryTab.GENEL)
            val sporSecond = vm.getChannelsForCategory(com.example.ui.SmartCategoryTab.SPOR)

            assertTrue("GENEL should contain channels", genelFirst.isNotEmpty())
            assertEquals("trt1.tr", genelFirst.first().id)
            assertTrue("Multi-tab cache should preserve distinct tab results concurrently", genelFirst === genelSecond)
            assertTrue("Switching back to SPOR should also hit cached instance in O(1)", sporFirst === sporSecond)
            assertTrue("getTvOrderedSections(GENEL) should reuse cached list in O(1)", vm.getTvOrderedSections(com.example.ui.SmartCategoryTab.GENEL).combined === genelFirst)

            // Switching channels updates recent list but must NOT invalidate GENEL/SPOR category caches
            if (genelFirst.size > 1) {
                vm.selectChannel(genelFirst[1])
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                assertTrue("GENEL cache should survive channel zaps without re-sorting", vm.getChannelsForCategory(com.example.ui.SmartCategoryTab.GENEL) === genelFirst)
            }

            val multiSource = Channel(
                id = "fast_bind_test",
                name = "Fast TV",
                groupName = "Genel",
                url = "http://127.0.0.1:18080/live.m3u8",
                backupUrls = "http://127.0.0.1:18080/backup.m3u8"
            )
            controller.bindChannel(multiSource, playWhenReady = false)
            assertEquals("fast_bind_test", controller.activeChannel?.id)
            assertEquals(2, controller.streamUrls.size)
            assertEquals(0, controller.currentSourceIndex)
            assertTrue("Optimistic immediate prepare should arm player with active media item", controller.exoPlayer.mediaItemCount > 0)
        } finally {
            controller.release()
            vm.clearForTests()
            com.example.ui.MainViewModel.skipBackgroundStartupForTests = false
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
    }
}
