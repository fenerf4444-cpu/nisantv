package com.example.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.Channel
import com.example.data.PlaybackErrorEntity
import com.example.data.PlaybackSessionEntity
import com.example.data.StreamHealthEntity
import com.example.data.UrlSecurityValidator
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
fun computeProportionalResizeMode(
    aspectMode: Int,
    containerWidth: Float,
    containerHeight: Float,
    videoWidth: Int,
    videoHeight: Int
): Int {
    return when (aspectMode) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        4 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
        else -> {
            if (containerWidth <= 0f || containerHeight <= 0f || videoWidth <= 0 || videoHeight <= 0) {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            } else {
                val containerRatio = containerWidth / containerHeight
                val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
                val diff = kotlin.math.abs(videoRatio - containerRatio) / maxOf(videoRatio, containerRatio)
                if (diff <= 0.21f) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            }
        }
    }
}

object StreamPlayerFactory {

    const val STREAM_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    val streamOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(SmartDnsResolver)
            .connectTimeout(7000, TimeUnit.MILLISECONDS)
            .readTimeout(10000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectionPool(okhttp3.ConnectionPool(8, 60, TimeUnit.SECONDS))
            .build()
    }

    @OptIn(UnstableApi::class)
    fun createHttpDataSourceFactory(): HttpDataSource.Factory {
        return OkHttpStreamDataSource.Factory(streamOkHttpClient)
            .setUserAgent(STREAM_USER_AGENT)
    }

    @OptIn(UnstableApi::class)
    private fun createHeaderAwareDataSourceFactory(
        context: Context,
        headersProvider: ((Uri) -> Map<String, String>)? = null
    ): DataSource.Factory {
        val httpFactory = createHttpDataSourceFactory()
        val baseFactory = DefaultDataSource.Factory(context, httpFactory)
        if (headersProvider == null) return baseFactory
        return DataSource.Factory {
            HeaderAwareDataSource(baseFactory.createDataSource(), headersProvider)
        }
    }

    @OptIn(UnstableApi::class)
    fun create(
        context: Context,
        deviceProfile: DeviceProfileData? = null,
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy? = null,
        headersProvider: ((Uri) -> Map<String, String>)? = null
    ): ExoPlayer {
        val dataSourceFactory = createHeaderAwareDataSourceFactory(context, headersProvider)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory).apply {
            if (loadErrorHandlingPolicy != null) {
                setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            }
        }

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink? {
                val baseSink = super.buildAudioSink(
                    context,
                    enableFloatOutput,
                    enableAudioTrackPlaybackParams
                ) ?: return null
                return DiscontinuityTolerantAudioSink(baseSink)
            }
        }.setEnableDecoderFallback(true)

        // Ultra-fast start live buffer profile: ~240ms playback threshold + enough segment headroom to avoid mid-stream stalls
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2200, 22000, 240, 900)
            .setBackBuffer(2500, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val maxHeight = deviceProfile?.maxSupportedHeight ?: 1080
        val maxWidth = if (maxHeight >= 2160) 3840 else 1920

        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                trackSelectionParameters = trackSelectionParameters
                    .buildUpon()
                    .setMaxVideoSize(maxWidth, maxHeight)
                    .build()
            }
    }

    @OptIn(UnstableApi::class)
    fun createFastHlsSourceFactory(
        context: Context,
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy? = null,
        headersProvider: ((Uri) -> Map<String, String>)? = null
    ): HlsMediaSource.Factory {
        val dataSourceFactory = createHeaderAwareDataSourceFactory(context, headersProvider)
        return HlsMediaSource.Factory(dataSourceFactory)
            .setAllowChunklessPreparation(true)
            .apply {
                if (loadErrorHandlingPolicy != null) {
                    setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                }
            }
    }

    @OptIn(UnstableApi::class)
    fun createDashSourceFactory(
        context: Context,
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy? = null,
        headersProvider: ((Uri) -> Map<String, String>)? = null
    ): DashMediaSource.Factory {
        val dataSourceFactory = createHeaderAwareDataSourceFactory(context, headersProvider)
        return DashMediaSource.Factory(dataSourceFactory)
            .apply {
                if (loadErrorHandlingPolicy != null) {
                    setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                }
            }
    }

    @OptIn(UnstableApi::class)
    fun createFastHlsSource(context: Context, url: String): HlsMediaSource {
        return createFastHlsSourceFactory(context).createMediaSource(MediaItem.fromUri(url))
    }
}

@OptIn(UnstableApi::class)
private class HeaderAwareDataSource(
    private val upstream: DataSource,
    private val headersProvider: (Uri) -> Map<String, String>
) : DataSource by upstream {
    override fun open(dataSpec: DataSpec): Long {
        val dynamic = headersProvider(dataSpec.uri)
        val resolvedSpec = if (dynamic.isEmpty()) {
            dataSpec
        } else {
            val merged = LinkedHashMap<String, String>(dynamic.size + dataSpec.httpRequestHeaders.size)
            merged.putAll(dynamic)
            merged.putAll(dataSpec.httpRequestHeaders)
            dataSpec.buildUpon().setHttpRequestHeaders(merged).build()
        }
        return upstream.open(resolvedSpec)
    }
}

/**
 * Wraps Media3 AudioSink so un-tagged HLS/MPEG-TS PTS jumps (+/- 1 segment) are absorbed via
 * onPositionDiscontinuity() after DefaultAudioSink re-anchors its clock, avoiding spurious
 * MediaCodecAudioRenderer UnexpectedDiscontinuityException errors.
 */
@OptIn(UnstableApi::class)
internal class DiscontinuityTolerantAudioSink(
    delegate: AudioSink
) : ForwardingAudioSink(delegate) {
    override fun setListener(listener: AudioSink.Listener) {
        super.setListener(object : AudioSink.Listener by listener {
            override fun onAudioSinkError(audioSinkError: Exception) {
                if (audioSinkError is AudioSink.UnexpectedDiscontinuityException) {
                    listener.onPositionDiscontinuity()
                    return
                }
                listener.onAudioSinkError(audioSinkError)
            }
        })
    }
}

data class SelectableTrackOption(
    val trackType: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val isSelected: Boolean
)

data class PlaybackTelemetryEvent(
    val channelId: String,
    val url: String,
    val sourceName: String,
    val succeeded: Boolean,
    val httpStatus: Int = 0,
    val firstFrameMs: Long = 0L,
    val bufferingMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val bitrateBps: Long = 0L,
    val errorReason: String = "",
    val errorCode: Int = 0,
    val errorCategory: String = ""
)

@OptIn(UnstableApi::class)
class SharedPlayerController(
    context: Context,
    private val onTelemetry: ((PlaybackTelemetryEvent) -> Unit)? = null,
    private val onSessionRecorded: ((PlaybackSessionEntity) -> Unit)? = null,
    private val onErrorRecorded: ((PlaybackErrorEntity) -> Unit)? = null
) {

    private val appContext = context.applicationContext
    private val processStartMs = System.currentTimeMillis()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    @Volatile
    private var isReleased = false
    @Volatile
    private var dnsOfflineUntilMs = 0L
    @Volatile
    private var channelSessionToken = 0L
    @Volatile
    private var sourcePrepareSeq = 0L
    @Volatile
    private var lastInterceptedPrepareSeq = -1L
    @Volatile
    private var isPreFlightPending = false

    private val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
        override fun getMinimumLoadableRetryCount(dataType: Int): Int = 2

        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val exc = loadErrorInfo.exception
            val uhe = findCause<UnknownHostException>(exc)
            val httpCause = findCause<HttpDataSource.InvalidResponseCodeException>(exc)
            val httpCode = httpCause?.responseCode ?: 0
            val socketCause = findCause<java.net.SocketException>(exc)
            val isConnReset = socketCause?.message?.contains("reset", ignoreCase = true) == true ||
                socketCause?.message?.contains("abort", ignoreCase = true) == true ||
                findCause<java.io.EOFException>(exc) != null
            val isNetworkDrop = uhe != null || !isNetworkAvailable()
            val isFatalHttp = httpCode in listOf(400, 401, 403, 404, 407, 410, 429, 451, 500, 502, 503, 504)

            // Give keep-alive connection resets 1 quick retry (350ms) because Turkish CDNs often drop idle sockets.
            if (isConnReset && !isFatalHttp && !isNetworkDrop && loadErrorInfo.errorCount == 1) {
                return 350L
            }

            val shouldIntercept =
                ((isNetworkDrop || isFatalHttp) && loadErrorInfo.errorCount == 1) ||
                    (isConnReset && loadErrorInfo.errorCount >= 2)

            if (shouldIntercept) {
                val tokenAtError = channelSessionToken
                val seqAtError = sourcePrepareSeq
                if (lastInterceptedPrepareSeq != seqAtError) {
                    lastInterceptedPrepareSeq = seqAtError
                    val isOffline = uhe?.message?.contains("no network", ignoreCase = true) == true || !isNetworkAvailable()
                    mainHandler.post {
                        if (isReleased || tokenAtError != channelSessionToken || seqAtError != sourcePrepareSeq) return@post
                        if (isOffline) {
                            dnsOfflineUntilMs = System.currentTimeMillis() + 5_000L
                            verifiedUrlCache.clear()
                            emitTelemetry(succeeded = false, errorReason = "Ağ bağlantısı yok", errorCategory = "NETWORK")
                            enterOfflineState()
                        } else if (uhe != null) {
                            consecutiveUnknownHostCount++
                            val host = extractHost(streamUrls.getOrNull(currentSourceIndex) ?: "")
                            emitTelemetry(succeeded = false, errorReason = "Sunucu bulunamadı (DNS)", errorCategory = "NETWORK")
                            advanceAfterPreFlightFailure(
                                autoPlay = exoPlayer.playWhenReady,
                                statusLabel = "Sunucu Bulunamadı",
                                exhaustTitle = "Bağlantı Hatası",
                                exhaustReason = "Sunucu adresi çözümlenemedi ($host). Ayarlardan DNS modunu değiştirmeyi deneyin."
                            )
                        } else if (isConnReset) {
                            emitTelemetry(succeeded = false, errorReason = "Bağlantı sıfırlandı (Connection reset)", errorCategory = "NETWORK")
                            advanceAfterPreFlightFailure(
                                autoPlay = exoPlayer.playWhenReady,
                                statusLabel = "Bağlantı Sıfırlandı",
                                exhaustTitle = "Bağlantı Hatası",
                                exhaustReason = "Yayın sunucusu bağlantıyı sıfırladı."
                            )
                        } else {
                            emitTelemetry(succeeded = false, httpStatus = httpCode, errorReason = "HTTP $httpCode", errorCategory = "HTTP")
                            advanceAfterPreFlightFailure(
                                autoPlay = exoPlayer.playWhenReady,
                                statusLabel = "HTTP $httpCode",
                                exhaustTitle = "Yayın Hatası ($httpCode)",
                                exhaustReason = if (httpCode == 401 || httpCode == 403 || httpCode == 451) {
                                    "Bu yayın kaynağı yetki veya bölge kısıtlaması döndürdü (HTTP $httpCode)."
                                } else {
                                    "Yayın sunucusu yanıt vermiyor (HTTP $httpCode)."
                                }
                            )
                        }
                    }
                }
                // Buffer delay gives mainHandler time to stop/switch ExoPlayer cleanly before ExoPlayerImplInternal logs Playback error
                return 4_500L
            }
            return super.getRetryDelayMsFor(loadErrorInfo)
        }
    }

    private val dynamicStreamHeadersProvider: (Uri) -> Map<String, String> = { uri ->
        UrlSecurityValidator.resolveStreamHeaders(
            streamUrl = uri.toString(),
            officialWebUrl = activeChannel?.officialWebUrl.orEmpty()
        )
    }

    var deviceProfile: DeviceProfileData by mutableStateOf(DeviceProfileProvider.collectFast(appContext))
        private set
    val exoPlayer: ExoPlayer = StreamPlayerFactory.create(
        appContext,
        deviceProfile,
        loadErrorHandlingPolicy,
        dynamicStreamHeadersProvider
    )
    private val mediaSession: MediaSession? = try {
        MediaSession.Builder(appContext, exoPlayer).build()
    } catch (_: Exception) {
        null
    }
    private val sharedHlsSourceFactory: HlsMediaSource.Factory =
        StreamPlayerFactory.createFastHlsSourceFactory(
            appContext,
            loadErrorHandlingPolicy,
            dynamicStreamHeadersProvider
        )
    private val sharedDashSourceFactory: DashMediaSource.Factory =
        StreamPlayerFactory.createDashSourceFactory(
            appContext,
            loadErrorHandlingPolicy,
            dynamicStreamHeadersProvider
        )

    var activeChannel by mutableStateOf<Channel?>(null)
        private set

    var streamUrls by mutableStateOf<List<String>>(emptyList())
        private set

    var currentSourceIndex by mutableIntStateOf(0)
        private set

    var isBuffering by mutableStateOf(true)
        private set

    var hasRenderedCurrentChannelFrame by mutableStateOf(false)
        private set

    var playbackError by mutableStateOf<String?>(null)
        private set

    // Live Stream Telemetry Readout for Player OSD
    var realResolutionLabel by mutableStateOf("")
        private set

    var videoWidth by mutableIntStateOf(0)
        private set

    var videoHeight by mutableIntStateOf(0)
        private set

    var isMuted by mutableStateOf(false)
        @JvmName("setIsMutedState")
        private set

    var realCodecLabel by mutableStateOf("")
        private set

    var realBitrateKbps by mutableIntStateOf(0)
        private set

    var playbackStatusLabel by mutableStateOf("Bağlanıyor")
        private set

    var firstFrameLatencyMs by mutableLongStateOf(0L)
        private set

    var healthMap by mutableStateOf<Map<String, StreamHealthEntity>>(emptyMap())
        private set

    var audioTracks by mutableStateOf<List<SelectableTrackOption>>(emptyList())
        private set

    var subtitleTracks by mutableStateOf<List<SelectableTrackOption>>(emptyList())
        private set

    private val failoverPolicy = SmartFailoverPolicy(maxTransientRetriesPerSource = 1)
    private val preFlightExecutor = Executors.newFixedThreadPool(4)
    private val activePreFlightCalls = java.util.Collections.synchronizedSet(mutableSetOf<okhttp3.Call>())
    private val verifiedUrlCache = ConcurrentHashMap<String, Long>()
    private val preFlightHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(SmartDnsResolver)
        .connectTimeout(2800, TimeUnit.MILLISECONDS)
        .readTimeout(3500, TimeUnit.MILLISECONDS)
        .callTimeout(4500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    @Volatile
    private var hasAttemptedOfficialWebExtract = false
    @Volatile
    private var currentDataSaverEnabled = false
    private var lastNetworkHandle: Long? = null

    private var networkCallbackRegistered = false
    private var pausedDueToOffline = false
    private var attachedPlayerView: PlayerView? = null
    private var lastAppliedMaxW: Int = -1
    private var lastAppliedMaxH: Int = -1
    private var lastAppliedMaxBitrate: Int = -1
    private var pendingActionRunnable: Runnable? = null
    private var watchdogRunnable: Runnable? = null
    private val qualityRampRunnables = mutableListOf<Runnable>()
    @Volatile
    private var activeRampStage: Int = 0
    var adaptiveQualityStageLabel by mutableStateOf("Hızlı Başlangıç (SD)")
        private set

    var currentVolumePercent by mutableIntStateOf(100)
        private set

    var currentAudioProfile by mutableStateOf("Standart")
        private set

    var currentBufferProfile by mutableStateOf("Dengeli")
        private set

    private var prepareStartMs = 0L
    private var bufferStartMs = 0L
    private var lastObservedPositionMs = -1L
    private var stallTickCount = 0
    private var lastObservedRenderedFrames = -1
    private var videoFreezeTickCount = 0

    private var activeSessionStartMs = 0L
    private var activeSessionFirstFrameMs = 0L
    private var activeSessionBufferingCount = 0
    private var activeSessionBufferingMs = 0L

    private var detectedWidth = 0
    private var detectedHeight = 0
    private var detectedVideoCodec = ""
    private var detectedAudioCodec = ""
    private var detectedBitrateBps = 0L
    private var consecutiveUnknownHostCount = 0

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val handle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) network.networkHandle else null
            if (handle == null || handle != lastNetworkHandle) {
                lastNetworkHandle = handle
                dnsOfflineUntilMs = 0L
                verifiedUrlCache.clear()
            }
            maybeResumeWhenNetworkReady(ignoreOfflineCooldown = true)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            maybeResumeWhenNetworkReady(ignoreOfflineCooldown = false)
        }

        override fun onLost(network: Network) {
            verifiedUrlCache.clear()
            mainHandler.post {
                if (!isReleased && !isNetworkAvailable() && activeChannel != null) {
                    dnsOfflineUntilMs = System.currentTimeMillis() + 3_000L
                    enterOfflineState()
                }
            }
        }
    }

    private fun maybeResumeWhenNetworkReady(ignoreOfflineCooldown: Boolean = false) {
        mainHandler.post {
            if (isReleased) return@post
            val cooldownExpired = ignoreOfflineCooldown || System.currentTimeMillis() >= dnsOfflineUntilMs
            if (pausedDueToOffline && cooldownExpired && activeChannel != null && exoPlayer.playWhenReady && isNetworkAvailable()) {
                pausedDueToOffline = false
                retry()
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> {
                    isBuffering = true
                    if (bufferStartMs == 0L) {
                        bufferStartMs = System.currentTimeMillis()
                        activeSessionBufferingCount++
                    }
                    playbackStatusLabel = if (currentSourceIndex > 0) {
                        "Yedek Kaynak ${currentSourceIndex + 1} Yükleniyor"
                    } else {
                        "Tamponlanıyor"
                    }
                }
                Player.STATE_READY -> {
                    isBuffering = false
                    playbackError = null
                    consecutiveUnknownHostCount = 0
                    playbackStatusLabel = "Canlı • Stabil"
                    ensureSurfaceBound()
                    scheduleAdaptiveQualityRamp(channelSessionToken)
                    val hasSelectedVideo = exoPlayer.currentTracks.groups.any {
                        it.type == C.TRACK_TYPE_VIDEO && it.isSelected
                    }
                    val isAudioOnly = activeChannel?.contentType == "RADIO" ||
                        (exoPlayer.currentTracks.groups.isNotEmpty() && !hasSelectedVideo)
                    if (isAudioOnly || exoPlayer.videoSize.width > 0 || videoWidth > 0 || playbackError == null) {
                        hasRenderedCurrentChannelFrame = true
                    }
                    val startup = if (prepareStartMs > 0L) (System.currentTimeMillis() - prepareStartMs).coerceAtLeast(1L) else 0L
                    if (firstFrameLatencyMs == 0L && startup > 0L) {
                        firstFrameLatencyMs = startup
                        activeSessionFirstFrameMs = startup
                    }
                    streamUrls.getOrNull(currentSourceIndex)?.let { activeUrl ->
                        SmartHostHealthTracker.recordSuccess(activeUrl, if (startup > 0L) startup else 400L)
                    }
                    val bufDur = if (bufferStartMs > 0L) (System.currentTimeMillis() - bufferStartMs).coerceAtLeast(0L) else 0L
                    activeSessionBufferingMs += bufDur
                    bufferStartMs = 0L
                    stallTickCount = 0

                    emitTelemetry(
                        succeeded = true,
                        firstFrameMs = startup,
                        bufferingMs = bufDur
                    )
                }
                Player.STATE_ENDED -> {
                    isBuffering = false
                    if (activeChannel?.contentType == "LIVE") {
                        triggerStallOrEndFailover("Yayın akışı kesildi")
                    }
                }
                Player.STATE_IDLE -> {
                    if (!isPreFlightPending) {
                        isBuffering = false
                    }
                }
            }
        }

        override fun onRenderedFirstFrame() {
            hasRenderedCurrentChannelFrame = true
            isBuffering = false
            if (prepareStartMs > 0L && firstFrameLatencyMs == 0L) {
                firstFrameLatencyMs = (System.currentTimeMillis() - prepareStartMs).coerceAtLeast(1L)
                activeSessionFirstFrameMs = firstFrameLatencyMs
            }
            playbackStatusLabel = "Canlı • Stabil"
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                detectedWidth = videoSize.width
                detectedHeight = videoSize.height
                videoWidth = videoSize.width
                videoHeight = videoSize.height
                realResolutionLabel = "${videoSize.width}x${videoSize.height}"
                if (exoPlayer.playbackState == Player.STATE_READY) {
                    ensureSurfaceBound()
                    hasRenderedCurrentChannelFrame = true
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val foundAudio = mutableListOf<SelectableTrackOption>()
            val foundSubtitles = mutableListOf<SelectableTrackOption>()
            tracks.groups.forEachIndexed { groupIdx, group ->
                for (i in 0 until group.length) {
                    val fmt = group.getTrackFormat(i)
                    val selected = group.isSelected && group.isTrackSelected(i)
                    when (group.type) {
                        C.TRACK_TYPE_VIDEO -> {
                            if (selected) {
                                detectedVideoCodec = fmt.codecs ?: fmt.sampleMimeType.orEmpty()
                                if (fmt.bitrate > 0) {
                                    detectedBitrateBps = fmt.bitrate.toLong()
                                    realBitrateKbps = fmt.bitrate / 1000
                                }
                                if (fmt.width > 0 && fmt.height > 0) {
                                    detectedWidth = fmt.width
                                    detectedHeight = fmt.height
                                    videoWidth = fmt.width
                                    videoHeight = fmt.height
                                    realResolutionLabel = "${fmt.width}x${fmt.height}"
                                }
                            }
                        }
                        C.TRACK_TYPE_AUDIO -> {
                            val lang = fmt.language?.uppercase() ?: "TR"
                            val lbl = fmt.label?.takeIf { it.isNotBlank() } ?: "Ses ${foundAudio.size + 1} ($lang)"
                            foundAudio.add(SelectableTrackOption(C.TRACK_TYPE_AUDIO, groupIdx, i, lbl, lang, selected))
                            if (selected) {
                                detectedAudioCodec = fmt.codecs ?: fmt.sampleMimeType.orEmpty()
                            }
                        }
                        C.TRACK_TYPE_TEXT -> {
                            val lang = fmt.language?.uppercase() ?: "TR"
                            val lbl = fmt.label?.takeIf { it.isNotBlank() } ?: "Altyazı ${foundSubtitles.size + 1} ($lang)"
                            foundSubtitles.add(SelectableTrackOption(C.TRACK_TYPE_TEXT, groupIdx, i, lbl, lang, selected))
                        }
                    }
                }
            }
            audioTracks = foundAudio
            subtitleTracks = foundSubtitles
            realCodecLabel = listOf(detectedVideoCodec, detectedAudioCodec)
                .filter { it.isNotBlank() }
                .joinToString(" / ")
        }

        override fun onPlayerError(error: PlaybackException) {
            val httpCause = findCause<HttpDataSource.InvalidResponseCodeException>(error)
            val httpStatus = httpCause?.responseCode ?: 0
            val unknownHostCause = findCause<UnknownHostException>(error)
            val cleartextCause = findCause<HttpDataSource.CleartextNotPermittedException>(error)
            val isCleartextError = error.errorCode == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ||
                cleartextCause != null
            val isUnknownHost = unknownHostCause != null
            if (isUnknownHost) {
                consecutiveUnknownHostCount++
            } else {
                consecutiveUnknownHostCount = 0
            }
            val currentUrl = streamUrls.getOrNull(currentSourceIndex) ?: ""
            if (currentUrl.isNotBlank()) {
                verifiedUrlCache.remove(currentUrl)
                verifiedUrlCache.remove(UrlSecurityValidator.preferHttps(currentUrl))
            }
            val offlineNow = !isLocalhostUrl(currentUrl) && (
                !isNetworkAvailable() ||
                    unknownHostCause?.message?.contains("no network", ignoreCase = true) == true ||
                    (isUnknownHost && (streamUrls.size <= 1 || consecutiveUnknownHostCount >= 2))
                )

            val isResourceReclaimed = isMediaCodecResourceReclaimed(error)
            val category = when {
                offlineNow || isUnknownHost -> "NETWORK"
                httpStatus > 0 -> "HTTP"
                isResourceReclaimed || error.errorCode in listOf(
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
                    SmartFailoverPolicy.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
                ) -> "DECODER"
                else -> "PARSER"
            }

            if (!offlineNow && (isUnknownHost || httpStatus in listOf(500, 502, 503, 504))) {
                streamUrls.getOrNull(currentSourceIndex)?.let { failedUrl ->
                    SmartHostHealthTracker.recordFailure(failedUrl, isHardFailure = true)
                }
            }

            emitTelemetry(
                succeeded = false,
                httpStatus = httpStatus,
                errorReason = when {
                    offlineNow -> "Ağ bağlantısı yok"
                    isCleartextError -> "Şifresiz HTTP engellendi"
                    isUnknownHost -> "Sunucu bulunamadı (DNS)"
                    isResourceReclaimed -> "Video çözücü yeniden başlatılıyor"
                    httpStatus > 0 -> "Err ${error.errorCode} (HTTP $httpStatus)"
                    else -> "Err ${error.errorCode}"
                },
                errorCode = error.errorCode,
                errorCategory = category
            )

            if (offlineNow) {
                dnsOfflineUntilMs = System.currentTimeMillis() + 12_000L
                verifiedUrlCache.clear()
                enterOfflineState()
                return
            }

            val errClass = failoverPolicy.classifyPlaybackErrorCode(
                errorCode = error.errorCode,
                httpStatus = httpStatus,
                isUnknownHost = isUnknownHost,
                isCleartextError = isCleartextError,
                isResourceReclaimed = isResourceReclaimed
            )
            val decision = failoverPolicy.decideNextAction(
                errorClass = errClass,
                currentIndex = currentSourceIndex,
                streamUrls = streamUrls,
                healthByUrl = healthMap,
                isResourceReclaimed = isResourceReclaimed
            )

            val activeToken = channelSessionToken
            when (decision) {
                is FailoverDecision.RecoverDecoder -> {
                    isBuffering = true
                    playbackError = null
                    playbackStatusLabel = if (isResourceReclaimed) {
                        "Çözücü Yeniden Başlatılıyor..."
                    } else {
                        "Çözücü Kurtarılıyor..."
                    }
                    // Proactively release the reclaimed codec instance right away and lower decode pressure
                    resetForCleanChannelSwitch(stopPlayback = true)
                    if (isResourceReclaimed) {
                        val targetH = if (lastAppliedMaxH <= 720) 480 else 720
                        val targetW = if (targetH <= 480) 854 else 1280
                        val targetBitrate = if (targetH <= 480) 1_100_000 else 2_500_000
                        applyTrackQualityCap(maxW = targetW, maxH = targetH, maxBitrate = targetBitrate, stage = 0)
                    }
                    schedulePendingAction(decision.delayMs) {
                        if (activeToken != channelSessionToken) return@schedulePendingAction
                        val shouldPlay = exoPlayer.playWhenReady
                        prepareCurrentSource(autoPlay = shouldPlay)
                    }
                }
                is FailoverDecision.RetryTransient -> {
                    isBuffering = true
                    playbackError = null
                    playbackStatusLabel = "Yeniden Deneniyor (${decision.attempt})"
                    schedulePendingAction(decision.delayMs) {
                        if (activeToken != channelSessionToken) return@schedulePendingAction
                        prepareCurrentSource(autoPlay = exoPlayer.playWhenReady)
                    }
                }
                is FailoverDecision.SwitchToSource -> {
                    val shouldPlay = exoPlayer.playWhenReady
                    resetForCleanChannelSwitch()
                    currentSourceIndex = decision.nextIndex
                    playbackStatusLabel = "Yedek Kaynak ${decision.nextIndex + 1}/${streamUrls.size}"
                    prepareCurrentSource(autoPlay = shouldPlay)
                }
                is FailoverDecision.Exhausted -> {
                    tryExtractOfficialWebStreamsAndRecover(
                        autoPlay = exoPlayer.playWhenReady,
                        statusLabel = "Bağlantı Hatası",
                        exhaustTitle = "Bağlantı Hatası",
                        exhaustReason = decision.reason
                    )
                }
            }
        }
    }

    init {
        exoPlayer.addListener(listener)
        try {
            preFlightExecutor.execute {
                if (isReleased) return@execute
                val fullProfile = DeviceProfileProvider.collect(appContext)
                mainHandler.post {
                    if (isReleased) return@post
                    deviceProfile = fullProfile
                    val targetMaxH = if (currentDataSaverEnabled) minOf(720, fullProfile.maxSupportedHeight) else fullProfile.maxSupportedHeight
                    val targetMaxW = when {
                        targetMaxH >= 2160 -> 3840
                        targetMaxH >= 1080 -> 1920
                        else -> 1280
                    }
                    if (targetMaxW != lastAppliedMaxW || targetMaxH != lastAppliedMaxH) {
                        lastAppliedMaxW = targetMaxW
                        lastAppliedMaxH = targetMaxH
                        try {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setMaxVideoSize(targetMaxW, targetMaxH)
                                .build()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            val cm = connectivityManager
            if (cm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    cm.registerDefaultNetworkCallback(networkCallback)
                } else {
                    val req = NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build()
                    cm.registerNetworkCallback(req, networkCallback)
                }
                networkCallbackRegistered = true
            }
        } catch (_: Exception) {
            networkCallbackRegistered = false
        }
    }

    fun attachPlayerView(view: PlayerView) {
        val previous = attachedPlayerView
        if (previous === view) {
            ensureSurfaceBound(view)
            return
        }
        // Unbind previous viewport cleanly first; PlayerView.player = null releases its EGL surface internally
        if (previous != null && previous.player === exoPlayer) {
            previous.player = null
        }
        attachedPlayerView = view
        if (view.player !== exoPlayer) {
            view.player = exoPlayer
        }
    }

    fun detachPlayerView(view: PlayerView) {
        if (attachedPlayerView === view) {
            if (view.player === exoPlayer) {
                view.player = null
            }
            attachedPlayerView = null
        } else if (view.player === exoPlayer) {
            view.player = null
        }
    }

    internal fun ensureSurfaceBound(targetView: PlayerView? = attachedPlayerView) {
        val view = targetView ?: return
        try {
            // Let PlayerView remain the single owner of TextureView/SurfaceView EGL surface attachment
            // to prevent duplicate setVideoTextureView() calls and EGL_BAD_ATTRIBUTE context churn.
            if (view.player !== exoPlayer) {
                view.player = exoPlayer
            }
        } catch (_: Exception) {
        }
    }

    fun selectAudioTrack(option: SelectableTrackOption) {
        val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
            .build()
    }

    fun selectSubtitleTrack(option: SelectableTrackOption?) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun updateHealthSnapshot(snapshot: Map<String, StreamHealthEntity>) {
        healthMap = snapshot
        val now = System.currentTimeMillis()
        snapshot.forEach { (url, entity) ->
            val normalized = UrlSecurityValidator.preferHttps(url)
            if (entity.successCount > 0 &&
                entity.consecutiveFailures == 0 &&
                !com.example.data.StreamQualityScorer.isKnownInactive(entity, now) &&
                (now - entity.lastSuccessAt) in 0L until 5 * 60_000L
            ) {
                verifiedUrlCache[url] = entity.lastSuccessAt
                verifiedUrlCache[normalized] = entity.lastSuccessAt
            } else if (com.example.data.StreamQualityScorer.isKnownInactive(entity, now)) {
                verifiedUrlCache.remove(url)
                verifiedUrlCache.remove(normalized)
            }
        }
    }

    private fun resetForCleanChannelSwitch(stopPlayback: Boolean = true) {
        hasRenderedCurrentChannelFrame = false
        isBuffering = true
        playbackError = null
        lastObservedPositionMs = -1L
        stallTickCount = 0
        lastObservedRenderedFrames = -1
        videoFreezeTickCount = 0
        if (stopPlayback) {
            try {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
            } catch (_: Exception) {
            }
        }
    }

    fun bindChannel(channel: Channel, playWhenReady: Boolean, dataSaverEnabled: Boolean = false) {
        val urls = channel.getAllStreamUrls()
        val sameChannel = activeChannel?.id == channel.id
        if (!sameChannel) {
            flushActivePlaybackSession(endedCleanly = playbackError == null)
        }
        activeChannel = channel
        streamUrls = urls

        currentDataSaverEnabled = dataSaverEnabled
        if (!sameChannel) {
            // Smart HD Start: skip blurry 360p/480p start whenever the host is already proven fast
            // or verified healthy (unless Data Saver is active). Fall back to fast 480p only for unknown/slow hosts.
            val candidateIdx = failoverPolicy.selectBestInitialIndex(urls, healthMap)
            val candidateUrl = urls.getOrNull(candidateIdx).orEmpty()
            val candidateNorm = UrlSecurityValidator.preferHttps(candidateUrl)
            val nowCheck = System.currentTimeMillis()
            val startFastHd = !dataSaverEnabled && (
                isUrlRecentlyVerified(candidateNorm, nowCheck) ||
                    SmartHostHealthTracker.isHostProvenFast(candidateNorm, nowCheck)
                )
            when {
                startFastHd && deviceProfile.maxSupportedHeight >= 720 -> {
                    val hdBitrate = if (currentBufferProfile == "Kararlı") 4_200_000 else 3_600_000
                    applyTrackQualityCap(maxW = 1280, maxH = 720, maxBitrate = hdBitrate, stage = 1)
                }
                currentBufferProfile == "Hızlı" -> applyTrackQualityCap(maxW = 854, maxH = 480, maxBitrate = 950_000, stage = 0)
                currentBufferProfile == "Kararlı" -> applyTrackQualityCap(maxW = 854, maxH = 480, maxBitrate = 1_200_000, stage = 0)
                else -> applyTrackQualityCap(maxW = 854, maxH = 480, maxBitrate = 1_100_000, stage = 0)
            }
        } else {
            // Re-apply cap if dataSaver toggled while channel was already active
            val devMaxH = deviceProfile.maxSupportedHeight
            val targetMaxH = if (dataSaverEnabled) minOf(720, devMaxH) else devMaxH
            val targetMaxW = when {
                targetMaxH >= 2160 -> 3840
                targetMaxH >= 1080 -> 1920
                else -> 1280
            }
            val targetMaxBitrate = if (dataSaverEnabled) 1_500_000 else Int.MAX_VALUE
            applyTrackQualityCap(maxW = targetMaxW, maxH = targetMaxH, maxBitrate = targetMaxBitrate, stage = activeRampStage)
        }

        if (!sameChannel) {
            // Immediately cancel old channel tasks/watchdogs and replace media source seamlessly for rapid zapping
            channelSessionToken++
            cancelActivePreFlightCalls()
            cancelTimers()
            resetForCleanChannelSwitch(stopPlayback = true)
            failoverPolicy.resetForNewChannel()
            consecutiveUnknownHostCount = 0
            hasAttemptedOfficialWebExtract = false
            // Automatically skip pre-checked inactive/dead links upfront for <1s transition
            currentSourceIndex = failoverPolicy.selectBestInitialIndex(urls, healthMap)
            pausedDueToOffline = false
            activeSessionStartMs = System.currentTimeMillis()
            activeSessionFirstFrameMs = 0L
            activeSessionBufferingCount = 0
            activeSessionBufferingMs = 0L
            audioTracks = emptyList()
            subtitleTracks = emptyList()
            resetTelemetryIndicators()
            prepareCurrentSource(autoPlay = playWhenReady)
        } else {
            if (exoPlayer.playWhenReady != playWhenReady) {
                exoPlayer.playWhenReady = playWhenReady
            }
            if (pausedDueToOffline && playWhenReady && isNetworkAvailable()) {
                pausedDueToOffline = false
                prepareCurrentSource(autoPlay = true)
            }
        }
    }

    fun setPlaying(playing: Boolean) {
        exoPlayer.playWhenReady = playing
        if (playing && exoPlayer.playbackState == Player.STATE_IDLE && activeChannel != null) {
            prepareCurrentSource(autoPlay = true)
        } else if (!playing) {
            playbackStatusLabel = "Duraklatıldı"
        }
    }

    private fun computeTargetExoVolume(): Float {
        if (isMuted) return 0f
        val base = (currentVolumePercent / 100f).coerceIn(0f, 1f)
        val profileMultiplier = when (currentAudioProfile) {
            "Gece" -> 0.72f
            "Konuşma" -> 0.96f
            else -> 1.0f
        }
        return (base * profileMultiplier).coerceIn(0f, 1f)
    }

    fun applyAudioSettings(volumePercent: Int, profile: String) {
        val validVol = volumePercent.coerceIn(0, 100)
        val profileChanged = currentAudioProfile != profile
        currentVolumePercent = validVol
        currentAudioProfile = profile
        exoPlayer.volume = computeTargetExoVolume()
        if (profileChanged) {
            val contentType = when (profile) {
                "Konuşma", "Gece" -> C.AUDIO_CONTENT_TYPE_SPEECH
                else -> C.AUDIO_CONTENT_TYPE_MOVIE
            }
            try {
                exoPlayer.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(contentType)
                        .build(),
                    true
                )
            } catch (_: Exception) {
            }
        }
    }

    fun applyBufferProfile(profile: String) {
        val changed = currentBufferProfile != profile
        currentBufferProfile = profile
        if (activeChannel != null && (changed || exoPlayer.playbackState == Player.STATE_READY)) {
            if (activeRampStage < 2 && exoPlayer.playbackState == Player.STATE_READY) {
                scheduleAdaptiveQualityRamp(channelSessionToken)
            } else if (profile == "Kararlı" && !currentDataSaverEnabled && activeRampStage >= 2) {
                val devMaxH = deviceProfile.maxSupportedHeight
                val maxW = if (devMaxH >= 2160) 3840 else 1920
                applyTrackQualityCap(maxW = maxW, maxH = devMaxH, maxBitrate = 6_000_000, stage = 2)
            } else if (!currentDataSaverEnabled && activeRampStage >= 2) {
                val devMaxH = deviceProfile.maxSupportedHeight
                val maxW = if (devMaxH >= 2160) 3840 else 1920
                applyTrackQualityCap(maxW = maxW, maxH = devMaxH, maxBitrate = Int.MAX_VALUE, stage = 2)
            }
        }
    }

    fun setMuted(muted: Boolean) {
        isMuted = muted
        exoPlayer.volume = computeTargetExoVolume()
    }

    fun switchToNextSource() {
        if (streamUrls.size > 1) {
            val next = (currentSourceIndex + 1) % streamUrls.size
            switchToSource(next)
        }
    }

    fun switchToSource(index: Int) {
        if (index in streamUrls.indices) {
            channelSessionToken++
            cancelActivePreFlightCalls()
            cancelTimers()
            resetForCleanChannelSwitch()
            consecutiveUnknownHostCount = 0
            dnsOfflineUntilMs = 0L
            currentSourceIndex = index
            resetTelemetryIndicators()
            playbackStatusLabel = "Kaynak ${index + 1}/${streamUrls.size} Seçildi"
            prepareCurrentSource(autoPlay = true)
        }
    }

    fun retry() {
        channelSessionToken++
        cancelActivePreFlightCalls()
        cancelTimers()
        resetForCleanChannelSwitch()
        failoverPolicy.resetForNewChannel()
        consecutiveUnknownHostCount = 0
        hasAttemptedOfficialWebExtract = false
        dnsOfflineUntilMs = 0L
        verifiedUrlCache.clear()
        currentSourceIndex = failoverPolicy.selectBestInitialIndex(streamUrls, healthMap)
        resetTelemetryIndicators()
        prepareCurrentSource(autoPlay = true)
    }

    fun pauseAndReleaseCodecForBackground() {
        channelSessionToken++
        cancelActivePreFlightCalls()
        cancelTimers()
        isPreFlightPending = false
        hasRenderedCurrentChannelFrame = false
        try {
            exoPlayer.playWhenReady = false
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        } catch (_: Exception) {
        }
    }

    fun resumeFromBackground(shouldPlay: Boolean) {
        ensureSurfaceBound()
        if (activeChannel != null && shouldPlay && exoPlayer.playbackState == Player.STATE_IDLE) {
            prepareCurrentSource(autoPlay = true)
        }
    }

    private sealed class PreFlightResult {
        object Ok : PreFlightResult()
        object NoNetwork : PreFlightResult()
        data class DnsFailed(val host: String) : PreFlightResult()
        data class HttpFailed(val statusCode: Int, val message: String) : PreFlightResult()
    }

    private fun prepareCurrentSource(autoPlay: Boolean) {
        if (isReleased) return
        val rawTarget = streamUrls.getOrNull(currentSourceIndex)
            ?: activeChannel?.url
            ?: return
        val targetUrl = UrlSecurityValidator.preferHttps(rawTarget)

        if (!UrlSecurityValidator.isSafeStreamUrl(targetUrl)) {
            advanceAfterPreFlightFailure(autoPlay, "Güvenli olmayan URL", "Güvenli Kaynak Yok", "Bu kanal için güvenli HTTPS yayın kaynağı bulunamadı.")
            return
        }

        val now = System.currentTimeMillis()
        val isLocal = isLocalhostUrl(targetUrl)
        if (!isLocal && (!isNetworkAvailable() || now < dnsOfflineUntilMs)) {
            enterOfflineState()
            return
        }

        val token = channelSessionToken
        // Launch ExoPlayer immediately on frame 0 without blocking behind a redundant serial pre-flight handshake.
        // loadErrorHandlingPolicy intercepts HTTP/DNS failures immediately on first error; meanwhile backups pre-warm in parallel.
        launchExoPlayerSource(targetUrl, autoPlay, token)

        if (!isLocal && streamUrls.size > 1) {
            preWarmBackupSourcesInBackground(token, currentSourceIndex, streamUrls)
        }
    }

    private fun preWarmBackupSourcesInBackground(token: Long, activeIdx: Int, urls: List<String>) {
        val now = System.currentTimeMillis()
        val maxHeight = if (currentDataSaverEnabled) 720 else 1080
        val primaryRaw = urls.getOrNull(activeIdx).orEmpty()
        val primaryNorm = UrlSecurityValidator.preferHttps(primaryRaw)
        val primaryHostCooling = SmartHostHealthTracker.isHostCoolingDown(primaryNorm, now)
        val shouldHedgeRace = !isUrlRecentlyVerified(primaryNorm, now) || primaryHostCooling

        // Prioritize backups on healthy, non-cooling CDNs first during the parallel race.
        val candidateIndices = urls.indices
            .filter { it != activeIdx }
            .sortedByDescending { idx ->
                val n = UrlSecurityValidator.preferHttps(urls[idx])
                SmartHostHealthTracker.hostScoreAdjustment(n, now)
            }

        var queued = 0
        for (idx in candidateIndices) {
            if (queued >= 2) break
            val raw = urls[idx]
            val normalized = UrlSecurityValidator.preferHttps(raw)
            if (!UrlSecurityValidator.isSafeStreamUrl(normalized)) continue
            val alreadyVerified = isUrlRecentlyVerified(normalized, now)
            if (alreadyVerified && !shouldHedgeRace) continue
            val health = healthMap[raw] ?: healthMap[normalized]
            if (com.example.data.StreamQualityScorer.isKnownInactive(health, now)) continue
            queued++
            try {
                preFlightExecutor.execute {
                    if (isReleased || token != channelSessionToken) return@execute
                    val host = extractHost(normalized)
                    val probeStart = System.currentTimeMillis()
                    val res = probeBeforePlayback(normalized, host, maxHeight, token)
                    val elapsed = (System.currentTimeMillis() - probeStart).coerceAtLeast(1L)
                    if (res is PreFlightResult.Ok) {
                        SmartHostHealthTracker.recordSuccess(normalized, elapsed)
                        if (token == channelSessionToken && !isReleased) {
                            verifiedUrlCache[normalized] = System.currentTimeMillis()
                            // Happy Eyeballs hedged switch: if primary is still spinning without a frame
                            // while this healthy backup answered first, silently hot-swap straight into it.
                            if (shouldHedgeRace) {
                                mainHandler.post {
                                    if (isReleased || token != channelSessionToken) return@post
                                    if (hasRenderedCurrentChannelFrame || currentSourceIndex != activeIdx) return@post
                                    val waitedMs = if (prepareStartMs > 0L) System.currentTimeMillis() - prepareStartMs else 0L
                                    if (primaryHostCooling || waitedMs >= 650L) {
                                        currentSourceIndex = idx
                                        playbackStatusLabel = "Hızlı Yedek ${idx + 1}/${urls.size}"
                                        resetForCleanChannelSwitch(stopPlayback = true)
                                        launchExoPlayerSource(normalized, exoPlayer.playWhenReady, token)
                                    }
                                }
                            }
                        }
                    } else if (res is PreFlightResult.DnsFailed ||
                        (res is PreFlightResult.HttpFailed && res.statusCode in listOf(500, 502, 503, 504))
                    ) {
                        SmartHostHealthTracker.recordFailure(normalized, isHardFailure = true)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun verifyHostDnsQuick(host: String): PreFlightResult {
        if (!isNetworkAvailable()) return PreFlightResult.NoNetwork
        if (host.isBlank()) return PreFlightResult.DnsFailed(host)
        return try {
            val addrs = InetAddress.getAllByName(host)
            if (addrs.isNotEmpty()) PreFlightResult.Ok else PreFlightResult.DnsFailed(host)
        } catch (uhe: UnknownHostException) {
            val msg = uhe.message.orEmpty()
            if (msg.contains("no network", ignoreCase = true) || !isNetworkAvailable()) {
                PreFlightResult.NoNetwork
            } else {
                PreFlightResult.DnsFailed(host)
            }
        } catch (_: Exception) {
            if (!isNetworkAvailable()) PreFlightResult.NoNetwork else PreFlightResult.DnsFailed(host)
        }
    }

    private data class PreFlightVariant(
        val url: String,
        val width: Int,
        val height: Int,
        val bandwidth: Long,
        val audioGroupId: String?
    )

    private fun executeTrackedCall(request: Request, token: Long): okhttp3.Response {
        val call = preFlightHttpClient.newCall(request)
        activePreFlightCalls.add(call)
        try {
            if (isReleased || token != channelSessionToken) {
                call.cancel()
                throw IOException("Kanal değişti")
            }
            return call.execute()
        } finally {
            activePreFlightCalls.remove(call)
        }
    }

    private fun cancelActivePreFlightCalls() {
        val snapshot = synchronized(activePreFlightCalls) { activePreFlightCalls.toList() }
        snapshot.forEach {
            try {
                it.cancel()
            } catch (_: Exception) {
            }
        }
    }

    private fun probeBeforePlayback(
        targetUrl: String,
        host: String,
        maxVideoHeight: Int,
        token: Long
    ): PreFlightResult {
        return try {
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", StreamPlayerFactory.STREAM_USER_AGENT)
            UrlSecurityValidator.resolveStreamHeaders(
                streamUrl = targetUrl,
                officialWebUrl = activeChannel?.officialWebUrl.orEmpty()
            ).forEach { (k, v) ->
                reqBuilder.header(k, v)
            }
            val req = reqBuilder.get().build()

            executeTrackedCall(req, token).use { resp ->
                val code = resp.code
                if (!resp.isSuccessful && code != 206) {
                    return PreFlightResult.HttpFailed(code, "HTTP $code")
                }

                val finalUrl = resp.request.url.toString()
                if (!UrlSecurityValidator.isSafeStreamUrl(finalUrl)) {
                    return PreFlightResult.HttpFailed(403, "Güvenli olmayan yönlendirme")
                }

                val contentType = resp.header("Content-Type")?.lowercase(java.util.Locale.ROOT) ?: ""
                val isDirectMedia = finalUrl.lowercase(java.util.Locale.ROOT).let {
                    it.endsWith(".mp4") || it.endsWith(".mp3") || it.endsWith(".aac") || it.endsWith(".ts")
                } || ((contentType.startsWith("video/") || contentType.startsWith("audio/")) && !contentType.contains("mpegurl"))

                if (isDirectMedia) {
                    val peek = readBoundedBytes(resp.body?.byteStream(), 2048)
                    return if (peek.isNotEmpty()) {
                        PreFlightResult.Ok
                    } else {
                        PreFlightResult.HttpFailed(503, "Boş medya akışı")
                    }
                }

                val manifestText = readBoundedBytes(resp.body?.byteStream(), 131_072).toString(Charsets.UTF_8)
                val lowerPeek = manifestText.lowercase(java.util.Locale.ROOT)
                if (lowerPeek.contains("<html") || lowerPeek.contains("<!doctype")) {
                    return PreFlightResult.HttpFailed(503, "Geçersiz yayın sayfası")
                }

                val isDash = finalUrl.substringBefore('?').endsWith(".mpd", ignoreCase = true) ||
                    contentType.contains("dash+xml") ||
                    manifestText.contains("<MPD", ignoreCase = true)

                if (isDash) {
                    if (!manifestText.contains("<MPD", ignoreCase = true)) {
                        return PreFlightResult.HttpFailed(503, "Geçersiz DASH manifest")
                    }
                    if (manifestText.contains("ContentProtection", ignoreCase = true) &&
                        !manifestText.contains("clearkey", ignoreCase = true)
                    ) {
                        return PreFlightResult.HttpFailed(403, "DRM korumalı DASH yayın")
                    }
                    return PreFlightResult.Ok
                }

                if (!manifestText.contains("#EXTM3U", ignoreCase = true)) {
                    return PreFlightResult.HttpFailed(503, "Geçersiz HLS manifest")
                }
                if (UrlSecurityValidator.hasDrmManifestDirectives(manifestText)) {
                    return PreFlightResult.HttpFailed(403, "DRM korumalı yayın")
                }

                // Fast single-hop manifest/stream validation: avoid chaining multiple serial variant/segment HTTP calls
                // before ExoPlayer.prepare() so channel startup stays under ~1s.
                if (manifestText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val variants = parseMasterVariants(manifestText, finalUrl)
                    val selectedVariant = variants
                        .filter { it.height in 1..maxVideoHeight }
                        .maxByOrNull { it.height * 1_000_000L + it.bandwidth }
                        ?: variants.firstOrNull { it.height == 0 }
                        ?: variants.minByOrNull { it.height }
                        ?: return PreFlightResult.HttpFailed(503, "Yayın varyantı bulunamadı")

                    if (!UrlSecurityValidator.isSafeStreamUrl(selectedVariant.url)) {
                        return PreFlightResult.HttpFailed(403, "Güvenli olmayan varyant")
                    }
                    return PreFlightResult.Ok
                }

                // Direct Media HLS playlist
                if (!manifestText.contains("#EXTINF", ignoreCase = true)) {
                    return PreFlightResult.HttpFailed(503, "HLS segmenti bulunamadı")
                }
                return PreFlightResult.Ok
            }
        } catch (uhe: UnknownHostException) {
            val msg = uhe.message.orEmpty()
            if (msg.contains("no network", ignoreCase = true) || !isNetworkAvailable()) {
                PreFlightResult.NoNetwork
            } else {
                PreFlightResult.DnsFailed(host)
            }
        } catch (ioe: IOException) {
            if (!isNetworkAvailable()) {
                PreFlightResult.NoNetwork
            } else {
                PreFlightResult.HttpFailed(503, ioe.message ?: "Bağlantı zaman aşımı")
            }
        } catch (e: Exception) {
            PreFlightResult.HttpFailed(503, e.message ?: "Akış doğrulama hatası")
        }
    }

    private fun parseMasterVariants(masterText: String, baseUrl: String): List<PreFlightVariant> {
        val variants = mutableListOf<PreFlightVariant>()
        var pendingInf: String? = null
        for (rawLine in masterText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                pendingInf = line
            } else if (!line.startsWith("#") && pendingInf != null) {
                val bw = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE).find(pendingInf)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val res = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE).find(pendingInf)
                val w = res?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val h = res?.groupValues?.get(2)?.toIntOrNull() ?: 0
                val audioGroup = Regex("AUDIO=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(pendingInf)?.groupValues?.get(1)
                variants.add(PreFlightVariant(resolveRelativeUrl(baseUrl, line), w, h, bw, audioGroup))
                pendingInf = null
            }
        }
        return variants
    }

    private fun findAudioRenditionUrl(masterText: String, baseUrl: String, groupId: String): String? {
        for (rawLine in masterText.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("#EXT-X-MEDIA", ignoreCase = true)) continue
            if (!line.contains("TYPE=AUDIO", ignoreCase = true)) continue
            val grp = Regex("GROUP-ID=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)
            if (grp == groupId) {
                val uri = Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)
                if (!uri.isNullOrBlank()) return resolveRelativeUrl(baseUrl, uri)
            }
        }
        return null
    }

    private fun probeMediaPlaylistAndSegments(
        mediaUrl: String,
        token: Long,
        isAudioRendition: Boolean
    ): PreFlightResult {
        val req = Request.Builder()
            .url(mediaUrl)
            .header("User-Agent", StreamPlayerFactory.STREAM_USER_AGENT)
            .get()
            .build()

        executeTrackedCall(req, token).use { resp ->
            val code = resp.code
            if (!resp.isSuccessful && code != 206) {
                val label = if (isAudioRendition) "Ses akışı HTTP $code" else "Yayın akışı HTTP $code"
                return PreFlightResult.HttpFailed(code, label)
            }
            val finalUrl = resp.request.url.toString()
            if (!UrlSecurityValidator.isSafeStreamUrl(finalUrl)) {
                return PreFlightResult.HttpFailed(403, "Güvenli olmayan varyant yönlendirmesi")
            }
            val mediaText = readBoundedBytes(resp.body?.byteStream(), 131_072).toString(Charsets.UTF_8)
            return verifyMediaPlaylistTextAndSegments(mediaText, finalUrl, token)
        }
    }

    private fun verifyMediaPlaylistTextAndSegments(
        mediaText: String,
        baseUrl: String,
        token: Long
    ): PreFlightResult {
        val lower = mediaText.lowercase(java.util.Locale.ROOT)
        if (lower.contains("<html") || lower.contains("<!doctype")) {
            return PreFlightResult.HttpFailed(503, "Geçersiz medya playlist")
        }
        if (!mediaText.contains("#EXTM3U", ignoreCase = true) || !mediaText.contains("#EXTINF", ignoreCase = true)) {
            return PreFlightResult.HttpFailed(503, "HLS segmenti bulunamadı")
        }
        if (UrlSecurityValidator.hasDrmManifestDirectives(mediaText)) {
            return PreFlightResult.HttpFailed(403, "DRM korumalı medya playlist")
        }

        val mapRel = Regex("""#EXT-X-MAP:[^\n]*URI="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(mediaText)?.groupValues?.get(1)
        val segmentLines = mediaText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        val firstSeg = segmentLines.firstOrNull()
        val liveEdgeSeg = if (segmentLines.size >= 2) {
            segmentLines[(segmentLines.size - 2).coerceAtLeast(0)]
        } else {
            null
        }
        val toProbe = listOfNotNull(mapRel, firstSeg, liveEdgeSeg).distinct()
        if (toProbe.isEmpty()) {
            return PreFlightResult.HttpFailed(503, "Segment URI eksik")
        }

        for (rel in toProbe) {
            val segUrl = resolveRelativeUrl(baseUrl, rel)
            if (!UrlSecurityValidator.isSafeStreamUrl(segUrl)) {
                return PreFlightResult.HttpFailed(403, "Güvensiz segment URL")
            }
            val segReq = Request.Builder()
                .url(segUrl)
                .header("User-Agent", StreamPlayerFactory.STREAM_USER_AGENT)
                .header("Range", "bytes=0-4095")
                .get()
                .build()
            executeTrackedCall(segReq, token).use { segResp ->
                val segCode = segResp.code
                if (!segResp.isSuccessful && segCode != 206) {
                    return PreFlightResult.HttpFailed(segCode, "Segment HTTP $segCode")
                }
                val bytes = readBoundedBytes(segResp.body?.byteStream(), 4096)
                if (bytes.isEmpty()) {
                    return PreFlightResult.HttpFailed(503, "Boş medya segmenti")
                }
                val peekText = String(bytes, 0, bytes.size.coerceAtMost(64), Charsets.UTF_8).lowercase(java.util.Locale.ROOT)
                if (peekText.contains("<html") || peekText.contains("<!doctype")) {
                    return PreFlightResult.HttpFailed(503, "Geçersiz segment yanıtı")
                }
            }
        }
        return PreFlightResult.Ok
    }

    private fun readBoundedBytes(stream: java.io.InputStream?, limit: Int): ByteArray {
        if (stream == null) return ByteArray(0)
        val buf = ByteArray(2048)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < limit) {
            val r = stream.read(buf, 0, minOf(buf.size, limit - total))
            if (r <= 0) break
            out.write(buf, 0, r)
            total += r
        }
        return out.toByteArray()
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", ignoreCase = true) || relative.startsWith("https://", ignoreCase = true)) {
            return relative
        }
        return try {
            URI(baseUrl).resolve(relative).toString()
        } catch (_: Exception) {
            "${baseUrl.substringBeforeLast('/')}/${relative.trimStart('/')}"
        }
    }

    private fun launchExoPlayerSource(targetUrl: String, autoPlay: Boolean, token: Long) {
        if (isReleased || token != channelSessionToken) return
        isPreFlightPending = false
        hasRenderedCurrentChannelFrame = false
        sourcePrepareSeq++
        pausedDueToOffline = false
        playbackError = null
        isBuffering = true
        prepareStartMs = System.currentTimeMillis()
        bufferStartMs = prepareStartMs
        lastObservedPositionMs = -1L
        stallTickCount = 0
        lastObservedRenderedFrames = -1
        videoFreezeTickCount = 0

        val ch = activeChannel
        val mediaItemBuilder = MediaItem.Builder().setUri(targetUrl)
        if (ch != null) {
            mediaItemBuilder.setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(ch.name)
                    .setArtist(ch.groupName)
                    .apply {
                        ch.logoUrl?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
                    }
                    .build()
            )
        }
        val mediaItem = mediaItemBuilder.build()

        val lower = targetUrl.lowercase()
        when {
            lower.substringBefore('?').endsWith(".mpd") -> {
                exoPlayer.setMediaSource(sharedDashSourceFactory.createMediaSource(mediaItem), true)
            }
            lower.contains(".m3u8") || lower.contains("hls") || lower.contains("m3u") -> {
                exoPlayer.setMediaSource(sharedHlsSourceFactory.createMediaSource(mediaItem), true)
            }
            else -> {
                exoPlayer.setMediaItem(mediaItem, true)
            }
        }
        ensureSurfaceBound()
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay
        startPlaybackWatchdog(token)
    }

    private fun enterOfflineState() {
        isPreFlightPending = false
        hasRenderedCurrentChannelFrame = false
        cancelTimers()
        try {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        } catch (_: Exception) {
        }
        pausedDueToOffline = true
        isBuffering = false
        playbackStatusLabel = "İnternet Bağlantısı Yok"
        playbackError = "Ağ bağlantısı yok. İnternet bağlandığında yayın otomatik başlatılacak."
    }

    private fun advanceAfterPreFlightFailure(
        autoPlay: Boolean,
        statusLabel: String,
        exhaustTitle: String,
        exhaustReason: String
    ) {
        val decision = failoverPolicy.decideNextAction(
            errorClass = FailoverErrorClass.PERMANENT_SOURCE,
            currentIndex = currentSourceIndex,
            streamUrls = streamUrls,
            healthByUrl = healthMap
        )
        when (decision) {
            is FailoverDecision.SwitchToSource -> {
                resetForCleanChannelSwitch()
                currentSourceIndex = decision.nextIndex
                playbackStatusLabel = "Yedek Kaynak ${decision.nextIndex + 1}/${streamUrls.size}"
                prepareCurrentSource(autoPlay = autoPlay)
            }
            else -> {
                tryExtractOfficialWebStreamsAndRecover(
                    autoPlay = autoPlay,
                    statusLabel = statusLabel,
                    exhaustTitle = exhaustTitle,
                    exhaustReason = exhaustReason.ifBlank { statusLabel }
                )
            }
        }
    }

    private fun tryExtractOfficialWebStreamsAndRecover(
        autoPlay: Boolean,
        statusLabel: String,
        exhaustTitle: String,
        exhaustReason: String
    ) {
        val ch = activeChannel
        val webUrl = ch?.officialWebUrl?.trim().orEmpty()
        val token = channelSessionToken
        val canExtract = ch != null &&
            webUrl.isNotBlank() &&
            UrlSecurityValidator.isSafeStreamUrl(webUrl) &&
            !hasAttemptedOfficialWebExtract &&
            isNetworkAvailable() &&
            !isLocalhostUrl(ch.url)

        if (!canExtract) {
            finalizePlaybackExhausted(exhaustTitle, exhaustReason.ifBlank { statusLabel })
            return
        }

        hasAttemptedOfficialWebExtract = true
        isPreFlightPending = true
        isBuffering = true
        playbackError = null
        playbackStatusLabel = "Resmî Yayına Bağlanıyor..."

        try {
            preFlightExecutor.execute {
                if (isReleased || token != channelSessionToken) return@execute
                val extracted = fetchLiveStreamsFromOfficialWeb(webUrl, token)
                val existingCanon = streamUrls.map { UrlSecurityValidator.canonicalizeStreamUrl(it) }.toHashSet()
                val freshUrls = extracted.filter { candidate ->
                    UrlSecurityValidator.isSafeStreamUrl(candidate) &&
                        existingCanon.add(UrlSecurityValidator.canonicalizeStreamUrl(candidate))
                }
                mainHandler.post {
                    if (isReleased || token != channelSessionToken || activeChannel?.id != ch?.id) return@post
                    if (freshUrls.isNotEmpty()) {
                        val firstNewIndex = streamUrls.size
                        streamUrls = streamUrls + freshUrls
                        currentSourceIndex = firstNewIndex
                        isPreFlightPending = false
                        playbackStatusLabel = "Resmî Akış Bulundu"
                        resetForCleanChannelSwitch()
                        prepareCurrentSource(autoPlay = autoPlay)
                    } else {
                        finalizePlaybackExhausted(exhaustTitle, exhaustReason.ifBlank { statusLabel })
                    }
                }
            }
        } catch (_: Exception) {
            finalizePlaybackExhausted(exhaustTitle, exhaustReason.ifBlank { statusLabel })
        }
    }

    private fun fetchLiveStreamsFromOfficialWeb(officialWebUrl: String, token: Long): List<String> {
        return try {
            val req = Request.Builder()
                .url(officialWebUrl)
                .header("User-Agent", StreamPlayerFactory.STREAM_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8")
                .header("Referer", officialWebUrl)
                .get()
                .build()
            executeTrackedCall(req, token).use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = readBoundedBytes(resp.body?.byteStream(), 512_000).toString(Charsets.UTF_8)
                UrlSecurityValidator.extractPlayableM3u8FromHtml(html, officialWebUrl)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun finalizePlaybackExhausted(title: String, reason: String) {
        isPreFlightPending = false
        cancelTimers()
        try {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        } catch (_: Exception) {
        }
        isBuffering = false
        playbackStatusLabel = title
        playbackError = reason
    }

    private fun extractHost(url: String): String {
        return try {
            URI(url).host?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun isUrlRecentlyVerified(url: String, nowMs: Long): Boolean {
        val cachedAt = verifiedUrlCache[url]
        if (cachedAt != null && cachedAt >= processStartMs && (nowMs - cachedAt) in 0L until 90_000L) {
            return true
        }
        val health = healthMap[url] ?: return false
        return health.successCount > 0 &&
            health.consecutiveFailures == 0 &&
            health.lastSuccessAt >= processStartMs &&
            !com.example.data.StreamQualityScorer.isKnownInactive(health, nowMs) &&
            (nowMs - health.lastSuccessAt) in 0L until 90_000L
    }

    @Suppress("DEPRECATION")
    private fun isNetworkAvailable(): Boolean {
        val cm = connectivityManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val activeNetwork = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    private fun isLocalhostUrl(url: String): Boolean {
        val host = try {
            URI(url).host?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
        return host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2"
    }

    private fun isMediaCodecResourceReclaimed(error: PlaybackException): Boolean {
        if (error.errorCode == SmartFailoverPolicy.ERROR_CODE_DECODING_RESOURCES_RECLAIMED) return true
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 12) {
            val msg = cur.message?.lowercase(java.util.Locale.ROOT).orEmpty()
            if (msg.contains("resource manager") ||
                msg.contains("released by resource") ||
                msg.contains("resources_reclaimed") ||
                msg.contains("error_reclaimed") ||
                msg.contains("codec reclaimed")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private inline fun <reified T : Throwable> findCause(root: Throwable?): T? {
        var cur = root
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is T) return cur
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun startPlaybackWatchdog(token: Long) {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                if (token != channelSessionToken || activeChannel == null) return
                if (!exoPlayer.playWhenReady) {
                    mainHandler.postDelayed(this, 900L)
                    return
                }

                val now = System.currentTimeMillis()
                val state = exoPlayer.playbackState

                // 1) Fast first-frame / startup watchdog (adapts to buffer profile: Hızlı fails over aggressively, Kararlı tolerates jitter)
                val startupFailoverMs = when (currentBufferProfile) {
                    "Hızlı" -> if (streamUrls.size > 1) 1900L else 2800L
                    "Kararlı" -> if (streamUrls.size > 1) 3400L else 4800L
                    else -> if (streamUrls.size > 1) 2400L else 3600L
                }
                if (state == Player.STATE_BUFFERING && bufferStartMs > 0L && (now - bufferStartMs) > startupFailoverMs) {
                    triggerStallOrEndFailover("Yavaş açılış • yedek kaynağa geçiliyor")
                    return
                }

                // 2) Ensure video surface stays bound, detect audio-only frozen-video stalls, and recover cleanly
                if (state == Player.STATE_READY) {
                    val hasVideoTrack = activeChannel?.contentType != "RADIO" && exoPlayer.videoFormat != null
                    if (!hasRenderedCurrentChannelFrame && prepareStartMs > 0L) {
                        val elapsed = now - prepareStartMs
                        if (!hasVideoTrack || videoWidth > 0 || elapsed > 1200L) {
                            ensureSurfaceBound()
                            hasRenderedCurrentChannelFrame = true
                        } else if (elapsed > 260L) {
                            ensureSurfaceBound()
                        }
                    }
                    if (activeChannel?.contentType == "LIVE") {
                        val pos = exoPlayer.currentPosition
                        if (lastObservedPositionMs >= 0L && pos == lastObservedPositionMs) {
                            stallTickCount++
                            if (stallTickCount >= 6) {
                                triggerStallOrEndFailover("Yayın karesi dondu")
                                return
                            }
                        } else {
                            stallTickCount = 0
                        }
                        lastObservedPositionMs = pos

                        // Catch MediaCodec/TextureView freeze where audio advances position while video stops rendering frames
                        if (hasVideoTrack && hasRenderedCurrentChannelFrame) {
                            val renderedFrames = exoPlayer.videoDecoderCounters?.renderedOutputBufferCount ?: -1
                            if (renderedFrames >= 0) {
                                if (lastObservedRenderedFrames >= 0 && renderedFrames == lastObservedRenderedFrames) {
                                    videoFreezeTickCount++
                                    if (videoFreezeTickCount == 4) {
                                        val view = attachedPlayerView
                                        if (view != null && view.player === exoPlayer) {
                                            view.player = null
                                            view.player = exoPlayer
                                        }
                                    } else if (videoFreezeTickCount >= 8) {
                                        triggerStallOrEndFailover("Video karesi dondu")
                                        return
                                    }
                                } else {
                                    videoFreezeTickCount = 0
                                }
                                lastObservedRenderedFrames = renderedFrames
                            }
                        }
                    }
                }

                mainHandler.postDelayed(this, 450L)
            }
        }
        watchdogRunnable = runnable
        mainHandler.postDelayed(runnable, 280L)
    }

    private fun triggerStallOrEndFailover(reason: String) {
        val currentUrl = streamUrls.getOrNull(currentSourceIndex) ?: ""
        if (currentUrl.isNotBlank()) {
            verifiedUrlCache.remove(currentUrl)
            verifiedUrlCache.remove(UrlSecurityValidator.preferHttps(currentUrl))
        }
        emitTelemetry(succeeded = false, bufferingMs = 9000L, errorReason = reason)
        val decision = failoverPolicy.markStallAndAdvance(
            currentIndex = currentSourceIndex,
            streamUrls = streamUrls,
            healthByUrl = healthMap
        )
        when (decision) {
            is FailoverDecision.SwitchToSource -> {
                val shouldPlay = exoPlayer.playWhenReady
                resetForCleanChannelSwitch()
                currentSourceIndex = decision.nextIndex
                playbackStatusLabel = "Yedek Kaynak ${decision.nextIndex + 1}/${streamUrls.size}"
                prepareCurrentSource(autoPlay = shouldPlay)
            }
            is FailoverDecision.Exhausted -> {
                tryExtractOfficialWebStreamsAndRecover(
                    autoPlay = exoPlayer.playWhenReady,
                    statusLabel = "Akış Dondu",
                    exhaustTitle = "Akış Dondu",
                    exhaustReason = decision.reason
                )
            }
            else -> Unit
        }
    }

    private fun schedulePendingAction(delayMs: Long, block: () -> Unit) {
        pendingActionRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable(block)
        pendingActionRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun applyTrackQualityCap(maxW: Int, maxH: Int, maxBitrate: Int, stage: Int) {
        activeRampStage = stage
        adaptiveQualityStageLabel = when {
            stage == 0 -> "Hızlı Başlangıç (480p)"
            currentDataSaverEnabled || maxH <= 720 -> "HD Akış (720p)"
            maxH >= 2160 -> "Maksimum Kalite (4K UHD)"
            else -> "Maksimum Kalite (1080p FHD)"
        }
        if (maxW != lastAppliedMaxW || maxH != lastAppliedMaxH || maxBitrate != lastAppliedMaxBitrate) {
            lastAppliedMaxW = maxW
            lastAppliedMaxH = maxH
            lastAppliedMaxBitrate = maxBitrate
            try {
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setMaxVideoSize(maxW, maxH)
                    .setMaxVideoBitrate(maxBitrate)
                    .build()
            } catch (_: Exception) {
            }
        }
    }

    private fun scheduleAdaptiveQualityRamp(token: Long) {
        if (activeRampStage >= 2) return
        cancelQualityRamps()

        val devMaxH = deviceProfile.maxSupportedHeight
        val finalMaxH = if (currentDataSaverEnabled) minOf(720, devMaxH) else devMaxH
        val finalMaxW = when {
            finalMaxH >= 2160 -> 3840
            finalMaxH >= 1080 -> 1920
            else -> 1280
        }
        val finalMaxBitrate = when {
            currentDataSaverEnabled -> 1_500_000
            currentBufferProfile == "Kararlı" && finalMaxH <= 1080 -> 6_000_000
            else -> Int.MAX_VALUE
        }

        val hdDelayMs = when (currentBufferProfile) {
            "Hızlı" -> 250L
            "Kararlı" -> 700L
            else -> 400L
        }
        val maxDelayMs = when (currentBufferProfile) {
            "Hızlı" -> if (finalMaxH > 720) 650L else 400L
            "Kararlı" -> if (finalMaxH > 720) 1_450L else 950L
            else -> if (finalMaxH > 720) 950L else 600L
        }

        // Step 1: Ramp quickly from 480p fast-start to smooth 720p HD
        if (finalMaxH > 480 && activeRampStage < 1) {
            val stepHd = Runnable {
                if (isReleased || token != channelSessionToken) return@Runnable
                val hdBitrate = if (currentDataSaverEnabled) 1_500_000 else 3_400_000
                applyTrackQualityCap(maxW = 1280, maxH = minOf(720, finalMaxH), maxBitrate = hdBitrate, stage = 1)
            }
            qualityRampRunnables.add(stepHd)
            mainHandler.postDelayed(stepHd, hdDelayMs)
        }

        // Step 2: Promote to highest supported resolution (1080p FHD / 4K UHD) smoothly
        val stepMax = Runnable {
            if (isReleased || token != channelSessionToken) return@Runnable
            applyTrackQualityCap(maxW = finalMaxW, maxH = finalMaxH, maxBitrate = finalMaxBitrate, stage = 2)
        }
        qualityRampRunnables.add(stepMax)
        mainHandler.postDelayed(stepMax, maxDelayMs)
    }

    private fun cancelQualityRamps() {
        qualityRampRunnables.forEach { mainHandler.removeCallbacks(it) }
        qualityRampRunnables.clear()
    }

    private fun cancelTimers() {
        pendingActionRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        cancelQualityRamps()
        pendingActionRunnable = null
        watchdogRunnable = null
    }

    private fun resetTelemetryIndicators() {
        realResolutionLabel = ""
        realCodecLabel = ""
        realBitrateKbps = 0
        firstFrameLatencyMs = 0L
        detectedWidth = 0
        detectedHeight = 0
        videoWidth = 0
        videoHeight = 0
        detectedVideoCodec = ""
        detectedAudioCodec = ""
        detectedBitrateBps = 0L
        playbackStatusLabel = "Bağlanıyor"
    }

    private fun emitTelemetry(
        succeeded: Boolean,
        httpStatus: Int = 0,
        firstFrameMs: Long = 0L,
        bufferingMs: Long = 0L,
        errorReason: String = "",
        errorCode: Int = 0,
        errorCategory: String = ""
    ) {
        val ch = activeChannel ?: return
        val url = streamUrls.getOrNull(currentSourceIndex) ?: return
        val cat = errorCategory.ifBlank {
            when {
                httpStatus > 0 -> "HTTP"
                errorReason.contains("DNS", ignoreCase = true) || errorReason.contains("Ağ", ignoreCase = true) -> "NETWORK"
                else -> "STREAM"
            }
        }
        onTelemetry?.invoke(
            PlaybackTelemetryEvent(
                channelId = ch.id,
                url = url,
                sourceName = ch.sourceName,
                succeeded = succeeded,
                httpStatus = httpStatus,
                firstFrameMs = firstFrameMs,
                bufferingMs = bufferingMs,
                width = detectedWidth,
                height = detectedHeight,
                videoCodec = detectedVideoCodec,
                audioCodec = detectedAudioCodec,
                bitrateBps = detectedBitrateBps,
                errorReason = errorReason,
                errorCode = errorCode,
                errorCategory = cat
            )
        )
        if (!succeeded && errorReason.isNotBlank()) {
            onErrorRecorded?.invoke(
                PlaybackErrorEntity(
                    channelId = ch.id,
                    streamUrl = url,
                    errorCode = errorCode,
                    httpStatus = httpStatus,
                    errorCategory = cat,
                    message = errorReason,
                    occurredAt = System.currentTimeMillis()
                )
            )
        }
    }

    private fun flushActivePlaybackSession(endedCleanly: Boolean) {
        val ch = activeChannel ?: return
        val url = streamUrls.getOrNull(currentSourceIndex) ?: ch.url
        if (activeSessionStartMs <= 0L) return
        val now = System.currentTimeMillis()
        onSessionRecorded?.invoke(
            PlaybackSessionEntity(
                channelId = ch.id,
                streamUrl = url,
                startedAt = activeSessionStartMs,
                endedAt = now,
                firstFrameMs = activeSessionFirstFrameMs,
                bufferingCount = activeSessionBufferingCount,
                totalBufferingMs = activeSessionBufferingMs,
                resolution = realResolutionLabel.ifBlank { "${detectedWidth}x${detectedHeight}".takeIf { detectedWidth > 0 } ?: "" },
                bitrateBps = detectedBitrateBps,
                deviceFormFactor = deviceProfile.formFactor,
                endedCleanly = endedCleanly
            )
        )
        activeSessionStartMs = 0L
    }

    fun release() {
        flushActivePlaybackSession(endedCleanly = playbackError == null)
        isReleased = true
        channelSessionToken++
        cancelActivePreFlightCalls()
        cancelTimers()
        try {
            preFlightExecutor.shutdownNow()
        } catch (_: Exception) {
        }
        try {
            preFlightHttpClient.dispatcher.executorService.shutdown()
            preFlightHttpClient.connectionPool.evictAll()
        } catch (_: Exception) {
        }
        if (networkCallbackRegistered) {
            try {
                connectivityManager?.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            networkCallbackRegistered = false
        }
        try {
            mediaSession?.release()
        } catch (_: Exception) {
        }
        exoPlayer.removeListener(listener)
        exoPlayer.release()
    }
}
