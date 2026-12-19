package com.example

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.zIndex
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.Coil
import coil.ImageLoaderFactory
import com.example.data.Channel
import com.example.ui.*
import com.example.ui.theme.MyApplicationTheme
import com.example.utils.CrashReporter
import com.example.utils.LogoImageLoader
import com.example.utils.SharedPlayerController

sealed interface Screen {
    object Browse : Screen
    object Settings : Screen
    object Diagnostics : Screen
    data class Player(val channel: Channel) : Screen
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var canAutoEnterPip: Boolean = false
    private val inPipState = mutableStateOf(false)

    private fun canUsePip(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private fun updatePipParams(autoEnter: Boolean) {
        if (!canUsePip() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(autoEnter)
            }
            setPictureInPictureParams(builder.build())
        } catch (_: Exception) {
        }
    }

    private fun triggerPipMode() {
        if (!canUsePip() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
            enterPictureInPictureMode(builder.build())
        } catch (_: Exception) {
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (canAutoEnterPip && Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            triggerPipMode()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashReporter.install(applicationContext)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Coil.setImageLoader(ImageLoaderFactory { LogoImageLoader.get(applicationContext) })
        inPipState.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            isInPictureInPictureMode
        } else {
            false
        }

        setContent {
            val darkMode by viewModel.isDarkMode.collectAsState()
            val uiDesignStyle by viewModel.uiDesignStyle.collectAsState()
            val audioVolumePercent by viewModel.audioVolumePercent.collectAsState()
            val audioProfile by viewModel.audioProfile.collectAsState()
            val bufferProfile by viewModel.bufferProfile.collectAsState()
            val screenBrightnessPercent by viewModel.screenBrightnessPercent.collectAsState()
            val autoPipEnabled by viewModel.autoPipEnabled.collectAsState()
            val autoResumeFullscreen by viewModel.autoResumeFullscreen.collectAsState()
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val isInPipMode by inPipState

            DisposableEffect(Unit) {
                val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
                    inPipState.value = info.isInPictureInPictureMode
                }
                addOnPictureInPictureModeChangedListener(listener)
                onDispose {
                    removeOnPictureInPictureModeChangedListener(listener)
                }
            }

            val playerController = remember {
                SharedPlayerController(
                    context = context.applicationContext,
                    onTelemetry = { telemetry -> viewModel.recordPlaybackTelemetry(telemetry) },
                    onSessionRecorded = { session -> viewModel.recordPlaybackSession(session) },
                    onErrorRecorded = { error -> viewModel.recordPlaybackError(error) }
                )
            }

            LaunchedEffect(playerController) {
                viewModel.streamHealthMap.collect { snapshot ->
                    playerController.updateHealthSnapshot(snapshot)
                }
            }

            LaunchedEffect(playerController, audioVolumePercent, audioProfile) {
                playerController.applyAudioSettings(audioVolumePercent, audioProfile)
            }

            LaunchedEffect(playerController, bufferProfile) {
                playerController.applyBufferProfile(bufferProfile)
            }

            LaunchedEffect(screenBrightnessPercent) {
                try {
                    val attrs = window.attributes
                    attrs.screenBrightness = if (screenBrightnessPercent <= 0) {
                        android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    } else {
                        (screenBrightnessPercent / 100f).coerceIn(0.12f, 1f)
                    }
                    window.attributes = attrs
                } catch (_: Exception) {
                }
            }

            DisposableEffect(Unit) {
                onDispose {
                    playerController.release()
                }
            }

            MyApplicationTheme(darkTheme = darkMode, designStyle = uiDesignStyle) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val selectedChannelForLaunch by viewModel.selectedChannel.collectAsState()
                    var didAutoLaunchPlayer by remember { mutableStateOf(false) }
                    var currentScreen by remember {
                        val initialCh = selectedChannelForLaunch
                        if (initialCh != null && autoResumeFullscreen) {
                            didAutoLaunchPlayer = true
                            mutableStateOf<Screen>(Screen.Player(initialCh))
                        } else {
                            mutableStateOf<Screen>(Screen.Browse)
                        }
                    }
                    var previousScreenBeforeDiagnostics by remember { mutableStateOf<Screen>(Screen.Browse) }
                    var showSplash by remember { mutableStateOf(!isInPipMode) }
                    val isCatalogReady by viewModel.isCatalogReady.collectAsState()

                    // As soon as DataStore/Room restores the user's last watched channel during launch,
                    // immediately bind/open Screen.Player behind the splash overlay if autoResumeFullscreen is enabled.
                    LaunchedEffect(selectedChannelForLaunch?.id, isCatalogReady, autoResumeFullscreen) {
                        val ch = selectedChannelForLaunch
                        if (!didAutoLaunchPlayer && ch != null && autoResumeFullscreen) {
                            didAutoLaunchPlayer = true
                            currentScreen = Screen.Player(ch)
                        }
                    }

                    val shouldEnablePip = autoPipEnabled &&
                        currentScreen is Screen.Player &&
                        viewModel.isPlayerPlaying &&
                        !playerController.deviceProfile.isTvDevice
                    LaunchedEffect(shouldEnablePip) {
                        canAutoEnterPip = shouldEnablePip
                        updatePipParams(shouldEnablePip)
                    }

                    var wasStoppedByLifecycle by remember { mutableStateOf(false) }
                    var wasPausedForDiagnostics by remember { mutableStateOf(false) }

                    DisposableEffect(lifecycleOwner, currentScreen, showSplash) {
                        val observer = LifecycleEventObserver { _, event ->
                            when (event) {
                                Lifecycle.Event.ON_STOP -> {
                                    wasStoppedByLifecycle = true
                                    playerController.pauseAndReleaseCodecForBackground()
                                }
                                Lifecycle.Event.ON_START -> {
                                    if (wasStoppedByLifecycle) {
                                        wasStoppedByLifecycle = false
                                        if (!showSplash && currentScreen !is Screen.Diagnostics) {
                                            playerController.resumeFromBackground(viewModel.isPlayerPlaying)
                                        }
                                    }
                                }
                                else -> Unit
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                        }
                    }

                    LaunchedEffect(currentScreen, showSplash) {
                        if (showSplash) return@LaunchedEffect
                        if (currentScreen is Screen.Diagnostics) {
                            wasPausedForDiagnostics = true
                            playerController.pauseAndReleaseCodecForBackground()
                        } else if (wasPausedForDiagnostics) {
                            wasPausedForDiagnostics = false
                            playerController.resumeFromBackground(viewModel.isPlayerPlaying)
                        }
                    }

                    BackHandler(enabled = currentScreen != Screen.Browse) {
                        currentScreen = if (currentScreen is Screen.Diagnostics) {
                            previousScreenBeforeDiagnostics
                        } else {
                            Screen.Browse
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        when (val screen = currentScreen) {
                            is Screen.Browse -> {
                                BrowseView(
                                    viewModel = viewModel,
                                    playerController = playerController,
                                    deviceProfile = playerController.deviceProfile,
                                    isSplashVisible = showSplash,
                                    onSelectChannel = { channel ->
                                        viewModel.selectChannel(channel)
                                        currentScreen = Screen.Player(channel)
                                    },
                                    onOpenSettings = {
                                        currentScreen = Screen.Settings
                                    },
                                    onOpenDiagnostics = {
                                        previousScreenBeforeDiagnostics = Screen.Browse
                                        currentScreen = Screen.Diagnostics
                                    }
                                )
                            }
                            is Screen.Settings -> {
                                val activeChannel by viewModel.selectedChannel.collectAsState()
                                SettingsView(
                                    viewModel = viewModel,
                                    playerController = playerController,
                                    onBack = { currentScreen = Screen.Browse },
                                    onOpenPlayer = {
                                        val ch = activeChannel
                                        if (ch != null) {
                                            currentScreen = Screen.Player(ch)
                                        } else {
                                            currentScreen = Screen.Browse
                                        }
                                    },
                                    onOpenDiagnostics = {
                                        previousScreenBeforeDiagnostics = Screen.Settings
                                        currentScreen = Screen.Diagnostics
                                    }
                                )
                            }
                            is Screen.Diagnostics -> {
                                DiagnosticsView(
                                    viewModel = viewModel,
                                    onBack = { currentScreen = previousScreenBeforeDiagnostics }
                                )
                            }
                            is Screen.Player -> {
                                val activeChannel by viewModel.selectedChannel.collectAsState()
                                val targetToPlay = activeChannel ?: screen.channel

                                IPTVPlayerView(
                                    channel = targetToPlay,
                                    viewModel = viewModel,
                                    playerController = playerController,
                                    isInPipMode = isInPipMode,
                                    isSplashVisible = showSplash,
                                    canEnterPip = canUsePip() && !playerController.deviceProfile.isTvDevice,
                                    onEnterPip = { triggerPipMode() },
                                    onBack = {
                                        viewModel.clearZappingBuffer()
                                        currentScreen = Screen.Browse
                                    }
                                )
                            }
                        }

                        var lastCrashReport by remember { mutableStateOf(CrashReporter.readLastCrash(context)) }
                        lastCrashReport?.let { report ->
                            if (!showSplash) {
                                CrashReportDialog(
                                    report = report,
                                    onDismiss = {
                                        CrashReporter.clear(context)
                                        lastCrashReport = null
                                    }
                                )
                            }
                        }

                        if (showSplash && !isInPipMode) {
                            Box(modifier = Modifier.fillMaxSize().zIndex(20f)) {
                                NisanSplashOverlay(
                                    visible = true,
                                    isCatalogReady = isCatalogReady,
                                    preloadingChannelName = selectedChannelForLaunch?.name,
                                    onSplashComplete = { showSplash = false }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CrashReportDialog(report: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tamam") }
        },
        title = { Text("Uygulama son kullanımda beklenmedik şekilde kapandı") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Bu ekranın fotoğrafını geliştiriciye gönderirsen sorun hızlıca düzeltilir.",
                    fontSize = 13.sp
                )
                Text(report, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }
        }
    )
}
