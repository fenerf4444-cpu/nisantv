package com.example

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.example.ui.MainViewModel
import com.example.ui.SettingsView
import com.example.ui.theme.MyApplicationTheme
import com.example.utils.SharedPlayerController
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Opens Settings exactly like an Android TV box would (television ui mode, 960x540dp) and walks every row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvSettingsCrashTests {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun cleanup() {
        MainViewModel.skipBackgroundStartupForTests = false
        ShadowLooper.idleMainLooper()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings opens on TV and every row can be scrolled to and navigated with the remote`() {
        MainViewModel.skipBackgroundStartupForTests = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val controller = SharedPlayerController(app)
        try {
            composeRule.setContent {
                MyApplicationTheme(darkTheme = true) {
                    SettingsView(viewModel = viewModel, playerController = controller, onBack = {})
                }
            }
            composeRule.waitForIdle()
            for (i in 0 until 60) {
                runCatching { composeRule.onNodeWithTag("settings_list").performScrollToIndex(i) }
                    .onFailure { if (it !is IllegalArgumentException) throw it }
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithTag("settings_list").performScrollToIndex(0)
            composeRule.onNodeWithTag("settings_back_button").performKeyInput {
                repeat(40) { pressKey(Key.DirectionDown) }
                repeat(4) { pressKey(Key.DirectionRight) }
                repeat(40) { pressKey(Key.DirectionUp) }
            }
            composeRule.waitForIdle()
        } finally {
            controller.release()
            viewModel.clearForTests()
            ShadowLooper.idleMainLooper()
        }
    }
}
