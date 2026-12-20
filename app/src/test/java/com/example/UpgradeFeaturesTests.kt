package com.example

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.Channel
import com.example.data.ChannelStreamStatus
import com.example.data.EpgProgram
import com.example.data.PlaylistSourceManager
import com.example.data.SettingsManager
import com.example.ui.IPTVPlayerView
import com.example.ui.MainViewModel
import com.example.ui.SettingsView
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
@Config(sdk = [23], qualifiers = "w1024dp-h600dp-land")
class Android6CompatibilityTests {

    @Test
    fun `settings manager, source toggles, multi-M3U, backup round-trip, and reminders work on Android 6 API 23`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        try {
            // 1. SettingsManager cache does not hit API 24+ computeIfAbsent on API 23
            SettingsManager(app)
            SettingsManager(app)

            // 2. Built-in source toggle
            val catalog = viewModel.availableBuiltInSources
            assertTrue(catalog.isNotEmpty())
            val firstId = catalog.first().sourceId
            viewModel.toggleBuiltInSourceEnabled(firstId, enabled = false)
            ShadowLooper.idleMainLooper()
            assertTrue(viewModel.disabledSourceIds.value.contains(firstId))

            // 3. Multi-M3U add / toggle / remove
            assertTrue(viewModel.addCustomM3uSource("Test TR", "https://example.org/test.m3u"))
            ShadowLooper.idleMainLooper()
            val added = viewModel.customM3uSources.value.firstOrNull { it.name == "Test TR" }
            assertTrue(added != null)
            viewModel.toggleCustomM3uSource(added!!.id, enabled = false)
            ShadowLooper.idleMainLooper()
            assertFalse(viewModel.customM3uSources.value.first { it.id == added.id }.isEnabled)

            // 4. Backup JSON round-trip preserves disabled sources & custom M3U list
            val backupJson = viewModel.exportBackupJson()
            assertTrue(backupJson.contains(firstId))
            assertTrue(backupJson.contains("Test TR"))
            viewModel.toggleBuiltInSourceEnabled(firstId, enabled = true)
            viewModel.removeCustomM3uSource(added.id)
            ShadowLooper.idleMainLooper()
            assertFalse(viewModel.disabledSourceIds.value.contains(firstId))

            val imported = viewModel.importBackupJson(backupJson)
            ShadowLooper.idleMainLooper()
            assertTrue(imported)
            assertTrue(viewModel.disabledSourceIds.value.contains(firstId))
            assertTrue(viewModel.customM3uSources.value.any { it.name == "Test TR" })

            // 5. Reminder toggle sets and clears without API 26+/33+ crashes
            val channel = Channel(
                id = "trt1.tr",
                name = "TRT 1",
                groupName = "Genel",
                url = "https://cdn.example/trt1.m3u8",
                channelNumber = 1,
                streamStatus = ChannelStreamStatus.WORKING
            )
            val now = System.currentTimeMillis()
            val futureProg = EpgProgram(
                channelTvgId = "trt1.tr",
                title = "Ana Haber",
                startTime = now + 20 * 60_000L,
                endTime = now + 80 * 60_000L
            )
            val addedRem = viewModel.toggleProgramReminder(channel, futureProg)
            assertTrue(addedRem)
            assertTrue(viewModel.isReminderSet(channel.id, futureProg.startTime))
            val removedRem = viewModel.toggleProgramReminder(channel, futureProg)
            assertFalse(removedRem)
            assertFalse(viewModel.isReminderSet(channel.id, futureProg.startTime))
        } finally {
            MainViewModel.skipBackgroundStartupForTests = false
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceManagerToggleTests {

    @Test
    fun `disabledSourceIds excludes matching built-in sources during fetchAndMergeAllSources`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val requestedUrls = mutableListOf<String>()
            val client = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    synchronized(requestedUrls) { requestedUrls.add(url) }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("#EXTM3U\n".toResponseBody(null))
                        .build()
                }
                .build()

            val manager = PlaylistSourceManager(
                context = ctx,
                sourceCacheDao = db.sourceCacheDao(),
                streamHealthDao = db.streamHealthDao(),
                customClient = client
            )
            val specs = manager.getCatalogSourceSpecs(includeInternational = false)
            assertTrue(specs.isNotEmpty())
            val disabledSpec = specs.first()
            manager.fetchAndMergeAllSources(
                includeInternational = false,
                customM3uUrl = "",
                customM3uSources = emptyList(),
                disabledSourceIds = setOf(disabledSpec.sourceId)
            )
            assertFalse(
                "Disabled source URL should not be fetched: ${disabledSpec.url}",
                requestedUrls.any { it.contains(disabledSpec.url) }
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `importLocalM3uContent ignores blank payloads safely`() = runTest {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        try {
            assertEquals(0, viewModel.importLocalM3uContent("Boş Liste", "   "))
            val parsed = viewModel.importLocalM3uContent(
                "Yerel Test",
                """
                #EXTM3U
                #EXTINF:-1 tvg-id="yerel1.tr" group-title="Genel",Yerel Kanal 1
                https://cdn.example.org/yerel1.m3u8
                """.trimIndent()
            )
            assertEquals(1, parsed)
        } finally {
            MainViewModel.skipBackgroundStartupForTests = false
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land")
class UpgradeFeaturesUiTests {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun cleanup() {
        MainViewModel.skipBackgroundStartupForTests = false
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `settings sources manager dialog opens and toggles a built-in source`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val controller = SharedPlayerController(app)
        val firstSourceId = viewModel.availableBuiltInSources.first().sourceId

        try {
            composeRule.setContent {
                MyApplicationTheme(darkTheme = true) {
                    SettingsView(
                        viewModel = viewModel,
                        playerController = controller,
                        onBack = {},
                        onOpenPlayer = {},
                        onOpenDiagnostics = {}
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(hasTestTag("settings_sources_manager_row"))
            composeRule.onNodeWithTag("settings_sources_manager_row").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("sources_manager_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("source_toggle_row_$firstSourceId").assertIsDisplayed().performClick()
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            assertTrue(viewModel.disabledSourceIds.value.contains(firstSourceId))
        } finally {
            controller.release()
            viewModel.clearForTests()
            ShadowLooper.idleMainLooper()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `player bottom dock exposes upgraded quick controls and toggles mute`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val controller = SharedPlayerController(app)
        val streamServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/test.m3u8") { ex ->
                val body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val streamUrl = "http://127.0.0.1:${streamServer.address.port}/test.m3u8"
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

            composeRule.onNodeWithTag("player_bottom_aspect_button").assertIsDisplayed()
            composeRule.onNodeWithTag("player_bottom_mute_button").assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            assertTrue(controller.isMuted)
            composeRule.onNodeWithTag("player_bottom_channels_button").assertIsDisplayed()
        } finally {
            controller.release()
            viewModel.clearForTests()
            streamServer.stop(0)
            ShadowLooper.idleMainLooper()
        }
    }
}
