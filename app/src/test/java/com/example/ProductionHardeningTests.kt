package com.example

import android.app.Application
import android.content.Context
import android.view.LayoutInflater
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.media3.ui.PlayerView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.Channel
import com.example.data.ChannelRepository
import com.example.data.ChannelStreamStatus
import com.example.data.StreamHealthEntity
import com.example.data.StreamHealthVerifier
import com.example.data.StreamPrefetchEngine
import com.example.ui.ChannelSmartSorter
import com.example.ui.ClassicUyduChannelList
import com.example.ui.LogoResolutionCache
import com.example.ui.MainViewModel
import com.example.ui.theme.MyApplicationTheme
import com.example.utils.DeviceProfileProvider
import com.example.utils.SharedPlayerController
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land")
class ProductionHardeningTests {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @After
    fun resetFlags() {
        MainViewModel.skipBackgroundStartupForTests = false
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `startup splash finishes quickly and launches directly into fullscreen player then wide Browse menu`() {
        MainViewModel.skipBackgroundStartupForTests = true
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
            // Advance clock past splash (~760ms entrance + up to 260ms readiness + 110ms fade)
            composeRule.mainClock.advanceTimeBy(1_600)
            composeRule.waitForIdle()

            // Splash overlay should be dismissed and cold launch starts directly in fullscreen Player
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("nisan_splash_overlay").fetchSemanticsNodes().size
            )
            // Left-side Kanallar trigger button sits right beside channel name in fullscreen OSD,
            // while single auto-sizing button stays in top-right OSD group
            composeRule.onNodeWithTag("player_channels_button").assertIsDisplayed()
            composeRule.onNodeWithTag("player_aspect_button").assertIsDisplayed()
            val channelsBounds = composeRule.onNodeWithTag("player_channels_button").fetchSemanticsNode().boundsInRoot
            val aspectBounds = composeRule.onNodeWithTag("player_aspect_button").fetchSemanticsNode().boundsInRoot
            val backBounds = composeRule.onNodeWithTag("player_back_button").fetchSemanticsNode().boundsInRoot
            val exitBounds = composeRule.onNodeWithTag("player_fullscreen_exit_button").fetchSemanticsNode().boundsInRoot
            assertTrue(
                "player_channels_button should be on the left half beside channel badge (left=${channelsBounds.left}, exitLeft=${exitBounds.left})",
                channelsBounds.left > backBounds.left && channelsBounds.right < exitBounds.left
            )
            assertTrue(
                "player_aspect_button should sit on the top-right OSD next to exit button (aspectLeft=${aspectBounds.left}, channelsRight=${channelsBounds.right})",
                aspectBounds.left > channelsBounds.right
            )
            composeRule.onNodeWithTag("player_aspect_button").performClick()
            composeRule.waitForIdle()

            // Tapping the channel name pill directly opens the left channel overlay
            composeRule.onNodeWithTag("player_channels_button").performClick()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(350)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("fullscreen_uydu_overlay", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("fullscreen_satellite_pane").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Kapat").performClick()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(350)
            composeRule.waitForIdle()
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("fullscreen_uydu_overlay", useUnmergedTree = true).fetchSemanticsNodes().size
            )

            // Bring OSD back and exit fullscreen to Browse
            composeRule.onNodeWithTag("player_root").performClick()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(350)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("player_back_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // Wide TV Browse main menu has left channel panel and top settings/diagnostics actions
            composeRule.onNodeWithTag("tv_left_channel_panel").assertIsDisplayed()
            composeRule.onNodeWithTag("open_settings_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // Design language selector & rotary controls render cleanly in SettingsView
            composeRule.onNodeWithTag("design_style_liquid_glass").assertIsDisplayed()
            composeRule.onNodeWithTag("design_style_tactile_industrial").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(hasTestTag("knob_audio_volume"))
            composeRule.onNodeWithTag("knob_audio_volume").assertIsDisplayed()
            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(hasTestTag("knob_screen_brightness"))
            composeRule.onNodeWithTag("knob_screen_brightness").assertIsDisplayed()
            composeRule.onNodeWithTag("aspect_auto_chip").assertIsDisplayed()
            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(hasTestTag("knob_zapping_delay"))
            composeRule.onNodeWithTag("knob_zapping_delay").assertIsDisplayed()

            composeRule.onNodeWithTag("settings_back_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // Long-pressing a channel opens the reorder modal (Yukarı/Aşağı/En Başa/En Sona)
            composeRule.onAllNodesWithTag("uydu_row_trt1.tr").onFirst().performTouchInput { longClick() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("channel_reorder_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("reorder_move_bottom").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reorder_close_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("open_diagnostics_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("diagnostics_back_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onAllNodesWithContentDescription("Tam Ekran").onFirst().assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("player_back_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("open_settings_button").assertIsDisplayed()
        }
    }

    @Test
    fun `sqlite chunking prevents too many SQL variables crash above 1200 urls`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ChannelRepository(
                context = context,
                channelDao = db.channelDao(),
                epgDao = db.epgDao(),
                streamHealthDao = db.streamHealthDao(),
                sourceCacheDao = db.sourceCacheDao(),
                v2CatalogDao = db.v2CatalogDao(),
                v2TelemetryDao = db.v2TelemetryDao(),
                logoRegistryDao = db.logoRegistryDao(),
                v3SyncDao = db.v3SyncDao()
            )
            val urls = (1..1250).map { "https://cdn.example.invalid/live/stream_$it.m3u8" }
            db.streamHealthDao().upsertAll(
                listOf(
                    StreamHealthEntity(
                        url = urls.first(),
                        channelId = "ch_1",
                        successCount = 3,
                        qualityScore = 92f
                    ),
                    StreamHealthEntity(
                        url = urls.last(),
                        channelId = "ch_1250",
                        successCount = 2,
                        qualityScore = 88f
                    )
                )
            )

            val healthMap = repo.getHealthMapForUrls(urls)
            assertEquals(2, healthMap.size)
            assertTrue(healthMap.containsKey(urls.first()))
            assertTrue(healthMap.containsKey(urls.last()))

            val largeChannels = urls.mapIndexed { idx, streamUrl ->
                Channel(
                    id = "bulk_$idx",
                    name = "Kanal $idx",
                    groupName = "Genel",
                    url = streamUrl
                )
            }
            val prefetchEngine = StreamPrefetchEngine(
                context = context,
                channelDao = db.channelDao(),
                streamHealthDao = db.streamHealthDao(),
                verifier = StreamHealthVerifier(),
                networkCheckOverride = { false }
            )
            prefetchEngine.prefetchChannels(largeChannels, maxUrlsPerChannel = 1)
        } finally {
            db.close()
        }
    }

    @Test
    fun `device profile fast collector and SharedPlayerController rapid channel switches remain stable`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val fastProfile = DeviceProfileProvider.collectFast(app)
        assertTrue(fastProfile.formFactor in setOf("TV", "PHONE", "TABLET"))
        assertTrue(fastProfile.maxSupportedHeight >= 720)

        val controller = SharedPlayerController(app)
        try {
            val playerView = LayoutInflater.from(app)
                .inflate(R.layout.player_texture_view, null, false) as PlayerView
            controller.attachPlayerView(playerView)
            assertEquals(controller.exoPlayer, playerView.player)

            val ch1 = Channel(
                id = "rapid_1",
                name = "Hızlı Kanal 1",
                groupName = "Genel",
                url = "https://cdn1.example/stream1.m3u8",
                backupUrls = "https://cdn2.example/stream1b.m3u8"
            )
            val ch2 = Channel(
                id = "rapid_2",
                name = "Hızlı Kanal 2",
                groupName = "Haber",
                url = "https://cdn1.example/stream2.m3u8"
            )

            controller.bindChannel(ch1, playWhenReady = false)
            controller.bindChannel(ch2, playWhenReady = false)
            assertEquals("Hızlı Başlangıç (480p)", controller.adaptiveQualityStageLabel)
            controller.switchToSource(0)
            controller.retry()
            controller.ensureSurfaceBound(playerView)
            assertNotNull(controller.activeChannel)
            assertEquals("rapid_2", controller.activeChannel?.id)

            controller.detachPlayerView(playerView)
            assertNull(playerView.player)
        } finally {
            controller.release()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun `smart sorter scales cleanly on 1500 channels and logo render outcome avoids global revision storm`() {
        val channels = (1..1500).map { idx ->
            Channel(
                id = "perf_$idx.tr",
                name = "Kanal $idx",
                groupName = "Genel",
                url = "https://cdn.example.invalid/live/$idx.m3u8",
                backupUrls = "https://backup.example.invalid/live/$idx.m3u8",
                channelNumber = idx,
                quality = if (idx % 2 == 0) "1080p FHD" else "720p HD",
                streamStatus = ChannelStreamStatus.WORKING
            )
        }
        val sorted = ChannelSmartSorter.sort(channels, emptyMap())
        assertEquals(1500, sorted.size)

        val revBefore = LogoResolutionCache.revision
        LogoResolutionCache.notifyRenderOutcome(
            channelId = "perf_1.tr",
            url = "https://cdn.example.invalid/logo/1.png",
            succeeded = true
        )
        assertEquals(revBefore, LogoResolutionCache.revision)
        LogoResolutionCache.clear()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposeListResilienceTests {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `ClassicUyduChannelList handles duplicate channel ids without LazyColumn key crash`() {
        val duplicateChannels = listOf(
            Channel(
                id = "TRT1.tr",
                name = "TRT 1",
                groupName = "Genel",
                url = "https://cdn.example/trt1.m3u8",
                channelNumber = 1,
                streamStatus = ChannelStreamStatus.WORKING
            ),
            Channel(
                id = "TRT1.tr",
                name = "TRT 1 Yedek",
                groupName = "Genel",
                url = "https://cdn.example/trt1_hd.m3u8",
                channelNumber = 2,
                streamStatus = ChannelStreamStatus.WORKING
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme(darkTheme = true) {
                ClassicUyduChannelList(
                    channels = duplicateChannels,
                    selectedChannel = duplicateChannels.first(),
                    categoryLabel = "Ulusal",
                    streamHealthMap = emptyMap(),
                    currentPrograms = emptyMap(),
                    nextPrograms = emptyMap(),
                    onSelectChannel = {},
                    onToggleFavorite = {},
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("classic_uydu_panel").assertIsDisplayed()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port")
class PhonePortraitAndLiquidGlassTests {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @After
    fun resetFlags() {
        MainViewModel.skipBackgroundStartupForTests = false
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `phone portrait cold launches in fullscreen player then renders symmetrical 16_9 browse deck`() {
        MainViewModel.skipBackgroundStartupForTests = true
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(1_600)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("player_back_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("open_settings_button").assertIsDisplayed()
            composeRule.onNodeWithTag("open_diagnostics_button").assertIsDisplayed()
            composeRule.onAllNodesWithContentDescription("Tam Ekran").onFirst().assertIsDisplayed()
        }
    }
}

