package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.Channel
import com.example.data.ChannelStreamStatus
import com.example.data.PlaylistSourceManager
import com.example.ui.BrowseView
import com.example.ui.IPTVPlayerView
import com.example.ui.MainViewModel
import com.example.ui.SettingsView
import com.example.ui.SmartCategoryTab
import com.example.ui.theme.MyApplicationTheme
import com.example.utils.SharedPlayerController
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land")
class FinalVersionUiTests {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun cleanup() {
        MainViewModel.skipBackgroundStartupForTests = false
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `fullscreen player OSD supports mute toggle, offline badge, sleep timer countdown, and vertical gesture HUD`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val controller = SharedPlayerController(app)
        val streamServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/trt1.m3u8") { ex ->
                val body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val streamUrl = "http://127.0.0.1:${streamServer.address.port}/trt1.m3u8"
        val channel = Channel(
            id = "trt1.tr",
            name = "TRT 1",
            groupName = "Genel",
            url = streamUrl,
            backupUrls = "",
            channelNumber = 1,
            streamStatus = ChannelStreamStatus.WORKING
        )

        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                MyApplicationTheme(darkTheme = true) {
                    IPTVPlayerView(
                        channel = channel,
                        viewModel = viewModel,
                        playerController = controller,
                        onBack = {}
                    )
                }
            }
            composeRule.mainClock.advanceTimeBy(220)
            composeRule.waitForIdle()

            // Mute button in top-right OSD toggles live mute state
            composeRule.onNodeWithTag("player_mute_button").assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            assertTrue(controller.isMuted)
            composeRule.onNodeWithTag("player_mute_button").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            assertFalse(controller.isMuted)

            // Offline status surfaces clear badge inside player OSD
            viewModel.setNetworkStatusForTests(online = false, label = "Çevrimdışı")
            ShadowLooper.idleMainLooper()
            composeRule.mainClock.advanceTimeBy(120)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("player_offline_badge", useUnmergedTree = true).assertIsDisplayed()

            // Active sleep timer countdown renders inside player OSD and tapping clears it
            viewModel.setSleepTimer(15)
            ShadowLooper.idleMainLooper()
            composeRule.mainClock.advanceTimeBy(120)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("player_sleep_timer_badge").assertIsDisplayed().performClick()
            ShadowLooper.idleMainLooper()
            composeRule.mainClock.advanceTimeBy(120)
            composeRule.waitForIdle()
            assertEquals(null, viewModel.sleepTimerRemainingSeconds.value)

            // Vertical swipe on player left zone opens transient Liquid Glass volume gesture HUD
            composeRule.onNodeWithTag("player_root").performTouchInput {
                swipe(
                    start = androidx.compose.ui.geometry.Offset(left + width * 0.25f, centerY + 80f),
                    end = androidx.compose.ui.geometry.Offset(left + width * 0.25f, centerY - 80f),
                    durationMillis = 120L
                )
            }
            ShadowLooper.idleMainLooper()
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            composeRule.mainClock.advanceTimeBy(200)
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("player_gesture_hud", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            composeRule.mainClock.autoAdvance = true
            controller.release()
            viewModel.clearForTests()
            streamServer.stop(0)
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `browse view displays offline banner and actionable empty state recovers to live channels`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val controller = SharedPlayerController(app)

        try {
            viewModel.setNetworkStatusForTests(online = false, label = "Çevrimdışı")
            viewModel.setActiveCategory(SmartCategoryTab.ALL)

            composeRule.setContent {
                MyApplicationTheme(darkTheme = true) {
                    BrowseView(
                        viewModel = viewModel,
                        playerController = controller,
                        onSelectChannel = {},
                        onOpenSettings = {}
                    )
                }
            }
            composeRule.waitForIdle()

            // Offline banner & retry control render cleanly when device loses connectivity
            composeRule.onNodeWithTag("offline_status_banner").assertIsDisplayed()
            composeRule.onNodeWithTag("offline_retry_button").assertIsDisplayed()

            // Switch to GRID mode & clear watch history so RECENT tab is guaranteed empty
            viewModel.clearWatchHistory()
            composeRule.onNodeWithTag("browse_mode_grid").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("tab_RECENT").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("empty_state_card").assertIsDisplayed()
            composeRule.onNodeWithTag("empty_state_action_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            assertEquals(SmartCategoryTab.ALL, viewModel.activeCategoryTab.value)
            assertEquals(0, composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().size)

            // Search query with zero matches shows actionable clear-search empty state
            viewModel.setSearchQuery("zzzz_olmayan_kanal_999")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("empty_state_card").assertIsDisplayed()
            composeRule.onNodeWithTag("empty_state_action_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals("", viewModel.searchQuery.value)
            assertEquals(0, composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().size)
        } finally {
            controller.release()
            viewModel.clearForTests()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `settings custom M3U validates HTTPS URL and reset defaults dialog restores theme and volume`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val controller = SharedPlayerController(app)

        try {
            viewModel.toggleDarkMode(false)
            viewModel.setAudioVolumePercent(60)

            composeRule.setContent {
                MyApplicationTheme(darkTheme = false) {
                    SettingsView(
                        viewModel = viewModel,
                        playerController = controller,
                        onBack = {}
                    )
                }
            }
            composeRule.waitForIdle()

            // Custom M3U modal validates HTTPS URL and rejects plain insecure URLs
            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(hasTestTag("settings_custom_m3u_row"))
            composeRule.onNodeWithTag("settings_custom_m3u_row").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("custom_m3u_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("custom_m3u_input")
                .performTextReplacement("http://insecure.example/tv.m3u")
            composeRule.onNodeWithTag("custom_m3u_save_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("custom_m3u_error").assertIsDisplayed()

            composeRule.onNodeWithTag("custom_m3u_input")
                .performTextReplacement("https://secure.example/tv.m3u8")
            composeRule.onNodeWithTag("custom_m3u_save_button").performClick()
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("custom_m3u_dialog").fetchSemanticsNodes().size)
            assertEquals("https://secure.example/tv.m3u8", viewModel.customM3uUrl.value)

            // Clean up custom URL for test isolation
            assertTrue(viewModel.setCustomM3uUrl(""))

            // Reset-to-defaults confirmation dialog restores factory dark theme and full volume
            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(hasTestTag("settings_reset_defaults_row"))
            composeRule.onNodeWithTag("settings_reset_defaults_row").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("reset_defaults_confirm_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("reset_defaults_confirm_button").performClick()
            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 3000) {
                ShadowLooper.idleMainLooper()
                viewModel.isDarkMode.value && viewModel.audioVolumePercent.value == 100
            }

            assertTrue(viewModel.isDarkMode.value)
            assertEquals(100, viewModel.audioVolumePercent.value)
        } finally {
            controller.release()
            viewModel.clearForTests()
            ShadowLooper.idleMainLooper()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FinalVersionInfraTests {

    @After
    fun cleanup() {
        MainViewModel.skipBackgroundStartupForTests = false
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `custom M3U url merges at priority 0 in PlaylistSourceManager and buffer profile adapts startup ABR`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val playlistBody = """
            #EXTM3U
            #EXTINF:-1 tvg-id="OzelTest.tr" group-title="Genel",Özel Test TV
            https://cdn.example/ozel_test.m3u8
        """.trimIndent().toByteArray()

        server.createContext("/user.m3u") { ex ->
            ex.sendResponseHeaders(200, playlistBody.size.toLong())
            ex.responseBody.use { it.write(playlistBody) }
        }
        server.start()

        val app = ApplicationProvider.getApplicationContext<Application>()
        val controller = SharedPlayerController(app)

        try {
            // Only forward 127.0.0.1 to local HttpServer; short-circuit external URLs to instant 404
            val isolatedClient = OkHttpClient.Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request()
                    if (req.url.host == "127.0.0.1") {
                        chain.proceed(req)
                    } else {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Isolated test")
                            .body("".toResponseBody(null))
                            .build()
                    }
                }
                .build()

            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                streamHealthDao = db.streamHealthDao(),
                customClient = isolatedClient
            )

            val merged = manager.fetchAndMergeAllSources(
                customM3uUrl = "http://127.0.0.1:$port/user.m3u"
            )
            assertTrue(merged.activeSourceCount >= 1)
            assertTrue(merged.channels.any { it.name.contains("Özel Test TV") })

            // Verify buffer profiles tune initial stage-0 ABR thresholds cleanly
            val chFast = Channel(
                id = "fast_1.tr",
                name = "Hızlı Test",
                groupName = "Genel",
                url = "https://cdn.example/fast.m3u8"
            )
            controller.applyBufferProfile("Hızlı")
            controller.bindChannel(chFast, playWhenReady = false)
            assertEquals(360, controller.exoPlayer.trackSelectionParameters.maxVideoHeight)
            assertEquals(650_000, controller.exoPlayer.trackSelectionParameters.maxVideoBitrate)

            val chStable = chFast.copy(id = "stable_1.tr", name = "Kararlı Test")
            controller.applyBufferProfile("Kararlı")
            controller.bindChannel(chStable, playWhenReady = false)
            assertEquals(480, controller.exoPlayer.trackSelectionParameters.maxVideoHeight)
            assertEquals(1_100_000, controller.exoPlayer.trackSelectionParameters.maxVideoBitrate)
        } finally {
            controller.release()
            server.stop(0)
            db.close()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `famelack data JSON and channels M3U ingest Turkey first and filter YouTube links`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        val trJson = """
            [
              {
                "nanoid": "fame_tr_1",
                "name": "Famelack Haber TR",
                "category": "News",
                "iptv_urls": ["https://cdn.example/famelack_haber_tr.m3u8"],
                "youtube_urls": ["https://www.youtube.com/watch?v=dQw4w9WgXcQ"]
              },
              {
                "nanoid": "fame_yt_only",
                "name": "Famelack YT Only",
                "youtube_urls": ["https://youtu.be/abc123"]
              }
            ]
        """.trimIndent().toByteArray()

        val allJson = """
            [
              {
                "nanoid": "fame_de_1",
                "name": "Famelack Berlin TV",
                "country": "DE",
                "stream_urls": ["https://cdn.example/famelack_de.m3u8"]
              }
            ]
        """.trimIndent().toByteArray()

        val trM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="FamelackM3u.tr" group-title="Belgesel",Famelack Belgesel TR
            https://cdn.example/famelack_m3u_tr.m3u8
        """.trimIndent().toByteArray()

        val allM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="FamelackWorld.gb" group-title="World",Famelack London TV
            https://cdn.example/famelack_london.m3u8
        """.trimIndent().toByteArray()

        server.createContext("/tv/countries/tr.json") { ex ->
            ex.sendResponseHeaders(200, trJson.size.toLong())
            ex.responseBody.use { it.write(trJson) }
        }
        server.createContext("/tv/categories/all.json") { ex ->
            ex.sendResponseHeaders(200, allJson.size.toLong())
            ex.responseBody.use { it.write(allJson) }
        }
        server.createContext("/m3u/tr.m3u") { ex ->
            ex.sendResponseHeaders(200, trM3u.size.toLong())
            ex.responseBody.use { it.write(trM3u) }
        }
        server.createContext("/m3u/all.m3u") { ex ->
            ex.sendResponseHeaders(200, allM3u.size.toLong())
            ex.responseBody.use { it.write(allM3u) }
        }
        server.start()

        try {
            val isolatedClient = OkHttpClient.Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request()
                    if (req.url.host == "127.0.0.1") {
                        chain.proceed(req)
                    } else {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Isolated test")
                            .body("".toResponseBody(null))
                            .build()
                    }
                }
                .build()

            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                streamHealthDao = db.streamHealthDao(),
                customClient = isolatedClient,
                famelackDataBaseUrl = "http://127.0.0.1:$port/tv",
                famelackM3uBaseUrl = "http://127.0.0.1:$port/m3u"
            )

            val trOnly = manager.fetchAndMergeAllSources(includeInternational = false)
            assertTrue(trOnly.channels.any { it.name == "Famelack Haber TR" && it.country == "TR" })
            assertTrue(trOnly.channels.any { it.name == "Famelack Belgesel TR" && it.country == "TR" })
            assertFalse(trOnly.channels.any { it.name == "Famelack YT Only" })
            assertFalse(trOnly.channels.any { it.name == "Famelack Berlin TV" })
            assertTrue(trOnly.syncHistoryEntries.any { it.sourceId == "famelack_data_tr_json" && it.succeeded })
            assertTrue(trOnly.syncHistoryEntries.any { it.sourceId == "famelack_m3u_tr" && it.succeeded })

            val withIntl = manager.fetchAndMergeAllSources(includeInternational = true)
            assertTrue(withIntl.channels.any { it.name == "Famelack Haber TR" })
            assertTrue(withIntl.channels.any { it.name == "Famelack Berlin TV" })
            assertTrue(withIntl.channels.any { it.name == "Famelack London TV" })
        } finally {
            server.stop(0)
            db.close()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `bundled famelack tr json parses nested streams filters youtube and rehbertv defects`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val manager = PlaylistSourceManager(
                context = context,
                sourceCacheDao = db.sourceCacheDao(),
                streamHealthDao = db.streamHealthDao()
            )
            val parsed = context.assets.open("famelack_tr.json").use { input ->
                manager.parseBundledFamelackTrJson(input)
            }
            assertTrue("Expected >100 live TR streams from famelack_tr.json, got ${parsed.size}", parsed.size > 100)
            assertFalse(
                "YouTube embeds must never be parsed as native streams",
                parsed.any { ch ->
                    val all = ch.url + "|" + ch.backupUrls
                    all.contains("youtube-nocookie", ignoreCase = true) ||
                        all.contains("youtu.be", ignoreCase = true) ||
                        all.contains("youtube.com", ignoreCase = true)
                }
            )
            parsed.filter {
                val lower = it.name.lowercase(java.util.Locale.ROOT)
                lower.contains("a haber") || lower.contains("a spor")
            }.forEach { ch ->
                val all = (ch.url + "|" + ch.backupUrls).lowercase(java.util.Locale.ROOT)
                assertFalse("${ch.name} must not receive misassigned /rehbertv/ stream", all.contains("/rehbertv/"))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `http 5xx classifies as permanent source for immediate failover and spor ranks watched first`() {
        val policy = com.example.utils.SmartFailoverPolicy()
        listOf(500, 502, 503, 504).forEach { status ->
            assertEquals(
                "HTTP $status should fail over immediately",
                com.example.utils.FailoverErrorClass.PERMANENT_SOURCE,
                policy.classifyPlaybackErrorCode(
                    errorCode = androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    httpStatus = status
                )
            )
        }

        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MainViewModel(app)
        try {
            ShadowLooper.idleMainLooper()
            val initialSpor = vm.getChannelsForCategory(SmartCategoryTab.SPOR)
            assertTrue("Expected SPOR channels", initialSpor.size >= 3)
            val third = initialSpor[2]
            vm.selectChannel(third)
            vm.selectChannel(third)
            ShadowLooper.idleMainLooper()

            val afterWatch = vm.getChannelsForCategory(SmartCategoryTab.SPOR)
            assertEquals("Most-watched sports channel should float to top", third.id, afterWatch.first().id)

            // Drag-reordering persists explicit custom order over watch-count sort
            val targetSecond = afterWatch[1]
            vm.reorderChannelToPosition(targetSecond.id, SmartCategoryTab.SPOR, 0)
            ShadowLooper.idleMainLooper()
            val reordered = vm.getChannelsForCategory(SmartCategoryTab.SPOR)
            assertEquals(targetSecond.id, reordered.first().id)
        } finally {
            vm.clearForTests()
            MainViewModel.skipBackgroundStartupForTests = false
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `smart dns resolver orders ipv4 first parses doh json and falls back on system dns failure`() {
        val resolver = com.example.utils.SmartDnsResolver
        val origSys = resolver.systemDnsDelegate
        val origDoh = resolver.dohFetcherDelegate
        val origMode = resolver.activeMode
        try {
            resolver.clearCache()
            resolver.setMode(com.example.utils.DnsProtectionMode.AUTO)

            // IPv4-first ordering
            val ipv6 = java.net.InetAddress.getByName("2001:db8::1")
            val ipv4 = java.net.InetAddress.getByName("185.10.20.30")
            val sorted = resolver.sortIpv4First(listOf(ipv6, ipv4))
            assertTrue("IPv4 must come before IPv6", sorted.first() is java.net.Inet4Address)

            // DoH JSON parsing
            val parsed = resolver.parseDohJsonAnswers(
                "live.example.com",
                """{"Status":0,"Answer":[{"name":"live.example.com","type":1,"TTL":300,"data":"91.220.1.5"}]}"""
            )
            assertEquals(1, parsed.size)
            assertEquals("91.220.1.5", parsed.first().hostAddress)

            // AUTO falls back to DoH when system DNS fails
            var dohCalled = false
            resolver.systemDnsDelegate = { throw java.net.UnknownHostException("ISP DNS timeout") }
            resolver.dohFetcherDelegate = { endpoint, host ->
                dohCalled = true
                if (endpoint.contains("1.1.1.1")) {
                    listOf(java.net.InetAddress.getByAddress(host, byteArrayOf(104, 16, 1, 2)))
                } else emptyList()
            }
            val fallback = resolver.lookup("cdn.turk-test.example")
            assertTrue("AUTO mode should fall back to DoH", dohCalled)
            assertEquals("104.16.1.2", fallback.first().hostAddress)

            // Expanded Turkish CDN headers
            val ahaberHeaders = com.example.data.UrlSecurityValidator.resolveStreamHeaders("https://rnttwmjcin.turknet.ercdn.net/ahaber/playlist.m3u8")
            assertEquals("https://www.ahaber.com.tr", ahaberHeaders["Origin"])
            assertEquals("https://www.ahaber.com.tr/", ahaberHeaders["Referer"])

            val daionHeaders = com.example.data.UrlSecurityValidator.resolveStreamHeaders("https://tv100-live.daioncdn.net/tv100/tv100.m3u8")
            assertEquals("https://www.tv100.com", daionHeaders["Origin"])

            val powerHeaders = com.example.data.UrlSecurityValidator.resolveStreamHeaders("https://livetv.powerapp.com.tr/powerturk/playlist.m3u8")
            assertEquals("https://www.powerapp.com.tr", powerHeaders["Origin"])
        } finally {
            resolver.systemDnsDelegate = origSys
            resolver.dohFetcherDelegate = origDoh
            resolver.setMode(origMode)
            resolver.clearCache()
        }
    }

    @Test
    fun `smart host health tracker cools down failing cdns boosts fast ones and guides ranking`() {
        val tracker = com.example.utils.SmartHostHealthTracker
        try {
            tracker.clear()
            val now = System.currentTimeMillis()
            val deadCdnUrl1 = "https://dead-relay.example/ch1.m3u8"
            val deadCdnUrl2 = "https://dead-relay.example/ch2.m3u8"
            val fastCdnUrl = "https://fast-cdn.example/ch2.m3u8"

            // Two hard failures on dead-relay put the ENTIRE CDN on cooldown
            tracker.recordFailure(deadCdnUrl1, isHardFailure = true, nowMs = now)
            tracker.recordFailure(deadCdnUrl1, isHardFailure = true, nowMs = now + 100)
            assertTrue("Host should cool down after 2 hard failures", tracker.isHostCoolingDown(deadCdnUrl2, now + 200))

            // Fast healthy CDN gets proven-fast status and positive boost
            tracker.recordSuccess(fastCdnUrl, rttMs = 240L, nowMs = now + 200)
            assertTrue("Host under 450ms should be proven fast", tracker.isHostProvenFast(fastCdnUrl, now + 300))
            assertTrue(tracker.hostScoreAdjustment(fastCdnUrl, now + 300) > 0f)
            assertTrue(tracker.hostScoreAdjustment(deadCdnUrl2, now + 300) < -100f)

            // Even on a brand-new channel with no per-URL history, rankUrls & selectBestActiveUrlIndex skip dead-relay
            val ranked = com.example.data.StreamQualityScorer.rankUrls(
                urls = listOf(deadCdnUrl2, fastCdnUrl),
                healthByUrl = emptyMap(),
                nowMs = now + 300
            )
            assertEquals(fastCdnUrl, ranked.first())
            assertEquals(
                1,
                com.example.data.StreamQualityScorer.selectBestActiveUrlIndex(
                    urls = listOf(deadCdnUrl2, fastCdnUrl),
                    healthByUrl = emptyMap(),
                    nowMs = now + 300
                )
            )

            // Any fresh success immediately clears the cooldown
            tracker.recordSuccess(deadCdnUrl2, rttMs = 310L, nowMs = now + 500)
            assertFalse("Cooldown must clear immediately on success", tracker.isHostCoolingDown(deadCdnUrl1, now + 600))
        } finally {
            tracker.clear()
        }
    }
}



