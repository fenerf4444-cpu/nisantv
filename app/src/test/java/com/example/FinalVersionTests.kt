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
                    start = androidx.compose.ui.geometry.Offset(left + width * 0.12f, centerY + 80f),
                    end = androidx.compose.ui.geometry.Offset(left + width * 0.12f, centerY - 80f),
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

            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("empty_state_card").assertIsDisplayed()
            composeRule.onNodeWithTag("empty_state_action_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            assertEquals(SmartCategoryTab.ALL, viewModel.activeCategoryTab.value)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().isEmpty() }
            assertEquals(0, composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().size)

            // Search query with zero matches shows actionable clear-search empty state
            viewModel.setSearchQuery("zzzz_olmayan_kanal_999")
            composeRule.waitForIdle()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("empty_state_card").assertIsDisplayed()
            composeRule.onNodeWithTag("empty_state_action_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals("", viewModel.searchQuery.value)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("empty_state_card").fetchSemanticsNodes().isEmpty() }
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
            // DataStore writes are asynchronous; wait for the persisted value to flow back.
            composeRule.waitUntil(5_000) { viewModel.customM3uUrl.value == "https://secure.example/tv.m3u8" }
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
}
