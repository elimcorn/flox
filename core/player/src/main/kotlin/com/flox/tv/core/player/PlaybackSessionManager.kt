package com.flox.tv.core.player

import android.content.Context
import android.os.SystemClock
import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.data.DanmakuComment
import com.flox.tv.core.data.DanmakuEpisodeOption
import com.flox.tv.core.data.DanmakuRepository
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.MediaSegmentModel
import com.flox.tv.core.data.MediaSourceModel
import com.flox.tv.core.data.PlaybackInfoRequestDto
import com.flox.tv.core.data.PlaybackProgressInfoDto
import com.flox.tv.core.data.PlaybackStartInfoDto
import com.flox.tv.core.data.PlaybackStopInfoDto
import com.flox.tv.core.data.SegmentType
import com.flox.tv.core.data.DecodeMode
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.data.toDomain
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

data class TrackOption(
    val id: String,
    val label: String,
    val language: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean,
    val mimeType: String = ""
)

data class SecondarySubtitleOption(
    val streamIndex: Int,
    val label: String,
    val language: String,
    val codec: String,
    val downloadUrl: String
)

data class PlaybackDiagnostics(
    val playMethod: String = "-",
    val engineName: String = "Media3 ExoPlayer + FFmpeg + libass",
    val decisionReason: String = "",
    val hdrNote: String = "",
    val sourceHdrBadge: String = "SDR",
    val activeHdrPath: String = "SDR 直出",
    val deviceCapsSummary: String = "-",
    val videoCodec: String = "-",
    val resolution: String = "-",
    val bitrateMbps: String = "-",
    val networkSpeedLabel: String = "0.0 MB/s",
    val fps: String = "-",
    val audioInfo: String = "-",
    val bufferedSec: Long = 0L,
    val routeUrl: String = "-",
    val versionName: String = "-",
    val decoderModeLabel: String = "HW",
    val startupDurationMs: Long = 0L,
    val dvPipelineStats: String = "",
    val activeDecoderName: String = "-",
    val lastHttpStatusCode: Int? = null,
    val lastSanitizedUrl: String = "-",
    val fallbackHistory: List<String> = emptyList(),
    val requestCount: Int = 0,
    val sourceVideoSpecSummary: String = "-",
    val hwDecoderCapsSummary: String = "-"
)

data class PlaybackProgressSnapshot(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val bufferedSec: Long = 0L,
    val networkSpeedLabel: String = "0 KB/s"
)

data class PlaybackUiSnapshot(
    val isLoading: Boolean = true,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val seekVersion: Int = 0,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val subtitlesDisabled: Boolean = false,
    val secondarySubtitleOptions: List<SecondarySubtitleOption> = emptyList(),
    val activeSecondarySubtitleIndex: Int? = null,
    val secondarySubtitleText: String? = null,
    val segments: List<MediaSegmentModel> = emptyList(),
    val activeSegment: MediaSegmentModel? = null,
    val manualIntroStartMs: Long? = null,
    val manualIntroEndMs: Long? = null,
    val manualOutroStartMs: Long? = null,
    val manualOutroEndMs: Long? = null,
    val danmakuEnabled: Boolean = false,
    val danmakuComments: List<DanmakuComment> = emptyList(),
    val danmakuStatus: String = "未开启",
    val danmakuMatchedTitle: String? = null,
    val danmakuSourceUrl: String? = null,
    val diagnostics: PlaybackDiagnostics = PlaybackDiagnostics(),
    val videoFrameRate: Float = 0f,
    val currentItemId: String = "",
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val seasonEpisodes: List<com.flox.tv.core.data.MediaItem> = emptyList(),
    val dvProfile5Warning: String? = null,
    val itemOverview: String = "",
    val activeServerName: String = "",
    val isDiscMainFeature: Boolean = false,
    val playerInstanceId: Int = 0,
    val availableVersions: List<Pair<String, String>> = emptyList(),
    val activeMediaSourceId: String = "",
    val decodeMode: DecodeMode = DecodeMode.AUTO_HW_FIRST,
    val errorMessage: String? = null,
    val playbackEnded: Boolean = false
)

@OptIn(UnstableApi::class)
class PlaybackSessionManager(
    private val context: Context,
    private val embyRepository: EmbyRepository,
    private val authRepository: AuthRepository,
    private val capabilityDetector: DeviceCapabilityDetector,
    private val danmakuRepository: DanmakuRepository
) {
    private var exoPlayer: ExoPlayer? = null
    private var assHandler: AssHandler? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var progressJob: Job? = null
    private var startupWatchdogJob: Job? = null
    private var scope: CoroutineScope? = null
    private var dvExtractorsFactory: DolbyVisionP7ToP8ExtractorsFactory? = null
    private var startElapsedMs: Long = 0L
    private var firstFrameRendered: Boolean = false
    private var activeDecodeMode: DecodeMode = DecodeMode.AUTO_HW_FIRST
    private var activeOverrideAccountId: String? = null
    private var playerSeq: Int = 0
    @Volatile private var lastObservedHttpCode: Int? = null
    @Volatile private var lastObservedHttpHint: String? = null
    @Volatile private var midPlaybackRetryCount: Int = 0
    @Volatile private var sessionGeneration: Long = 0L
    @Volatile private var lastObservedSanitizedUrl: String = "-"
    @Volatile private var lastVideoDecoderName: String = "-"
    @Volatile private var playbackRequestCount: Int = 0
    @Volatile private var runtimeDvP5FallbackTriggered: Boolean = false
    @Volatile private var droppedFramesWindowCount: Int = 0
    @Volatile private var droppedFramesWindowStartMs: Long = 0L
    @Volatile private var droppedFrameFallbackTriggered: Boolean = false
    private val failedVideoDecoders = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private var activeSession: com.flox.tv.core.auth.ActiveSession? = null
    private val reportJson = kotlinx.serialization.json.Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private var currentItemId: String = ""
    private var currentItemDomain: com.flox.tv.core.data.MediaItem? = null
    private var currentPreferredMediaSourceId: String? = null
    private var currentSource: MediaSourceModel? = null
    private var currentPlaySessionId: String = ""
    private var currentMethod: PlayMethod = PlayMethod.DIRECT_PLAY
    private var currentHdrPlan: HdrPlan? = null
    private var currentSettings: UserSettings = UserSettings()
    private var currentCaps: DeviceCaps? = null
    // v0.5.15: last GPU effect mode applied to the current player (0 = none/direct).
    // SDR direct playback must never call setVideoEffects: enabling the Media3 frame
    // processor routes every frame through GL and made all playback a slideshow.
    private var appliedGpuEffectMode: Int = 0
    private var fallbackLog = mutableListOf<String>()

    private var secondaryCues: List<SecondarySubtitleCue> = emptyList()
    private var rawDanmakuComments: List<DanmakuComment> = emptyList()
    private var autoSkippedSegments = mutableSetOf<SegmentType>()
    private var pendingRestoredMemory: com.flox.tv.core.data.MediaSelectionEntity? = null
    private var restoredTracksApplied = false

    private val _state = MutableStateFlow(PlaybackUiSnapshot())
    val state: StateFlow<PlaybackUiSnapshot> = _state
    private val _progressState = MutableStateFlow(PlaybackProgressSnapshot())
    val progressState: StateFlow<PlaybackProgressSnapshot> = _progressState.asStateFlow()

    fun getPlayer(): ExoPlayer? = exoPlayer
    fun getAssHandler(): AssHandler? = assHandler

    fun buildTrickplayThumbUrl(positionMs: Long): String? {
        val sess = activeSession ?: authRepository.session.value ?: return null
        if (positionMs < 0L || currentItemId.isBlank()) return null
        val index = (positionMs / 10_000L).toInt().coerceAtLeast(0)
        val base = sess.baseUrl.trimEnd('/')
        val msPart = currentSource?.id?.takeIf { it.isNotBlank() }?.let { "&mediaSourceId=$it" }.orEmpty()
        return "$base/Videos/$currentItemId/Trickplay/320/$index.jpg?api_key=${sess.accessToken}$msPart"
    }

    fun updateSettings(newSettings: UserSettings) {
        currentSettings = newSettings
        val filtered = DanmakuRepository.filterBlocked(rawDanmakuComments, newSettings.blockKeywordList)
        _state.value = _state.value.copy(danmakuComments = filtered)
    }

    fun start(
        itemId: String,
        startPositionMs: Long,
        settings: UserSettings,
        coroutineScope: CoroutineScope,
        preferredMediaSourceId: String? = null,
        overrideAccountId: String? = null
    ) {
        release()
        scope = coroutineScope
        currentItemId = itemId
        currentItemDomain = null
        currentPreferredMediaSourceId = preferredMediaSourceId
        currentSettings = settings
        activeDecodeMode = settings.decodeMode
        activeOverrideAccountId = overrideAccountId
        startElapsedMs = SystemClock.elapsedRealtime()
        playbackRequestCount = 0
        runtimeDvP5FallbackTriggered = false
        droppedFramesWindowCount = 0
        droppedFramesWindowStartMs = 0L
        droppedFrameFallbackTriggered = false
        midPlaybackRetryCount = 0
        _progressState.value = PlaybackProgressSnapshot()
        lastObservedHttpHint = null
        lastVideoDecoderName = "-"
        failedVideoDecoders.clear()
        firstFrameRendered = false
        currentHdrPlan = null
        fallbackLog = mutableListOf()
        secondaryCues = emptyList()
        rawDanmakuComments = emptyList()
        autoSkippedSegments.clear()
        pendingRestoredMemory = null
        restoredTracksApplied = false
        _state.value = PlaybackUiSnapshot(isLoading = true)

        val caps = capabilityDetector.detect(settings)
        currentCaps = caps

        coroutineScope.launch {
            val resolvedSession = if (!overrideAccountId.isNullOrBlank() &&
                overrideAccountId != authRepository.session.value?.accountId
            ) {
                authRepository.resolveSessionForAccount(overrideAccountId)
            } else {
                authRepository.session.value
            }
            if (resolvedSession == null) {
                _state.value = _state.value.copy(isLoading = false, errorMessage = "当前未登录 Emby 账号或目标服务器会话无效")
                return@launch
            }
            activeSession = resolvedSession
            _state.value = _state.value.copy(activeServerName = resolvedSession.serverName)
            initializePlayerAndStart(resolvedSession, itemId, startPositionMs, settings, coroutineScope, overrideAccountId)
        }
    }

    private suspend fun initializePlayerAndStart(
        session: com.flox.tv.core.auth.ActiveSession,
        itemId: String,
        startPositionMs: Long,
        settings: UserSettings,
        coroutineScope: CoroutineScope,
        overrideAccountId: String?
    ) {
        val activeGen = sessionGeneration
        val dataSourceFactory = EmbyRedirectHttpDataSource.Factory(
            embyBaseUrl = session.baseUrl,
            accessToken = session.accessToken,
            deviceAuthHeader = authRepository.buildAuthorizationHeader(session.deviceId, session.accessToken),
            onHttpStatusObserved = { code, sanitizedUrl ->
                lastObservedHttpCode = code
                lastObservedSanitizedUrl = sanitizedUrl
            },
            onHttpErrorDetailObserved = { code, sanitizedUrl, hint ->
                lastObservedHttpCode = code
                lastObservedSanitizedUrl = sanitizedUrl
                lastObservedHttpHint = hint
            }
        )

        val preset = settings.bufferPreset
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val isLowRamDevice = am?.isLowRamDevice == true || (am?.memoryClass ?: 256) <= 192
        val targetBufferBytes = if (isLowRamDevice) 24 * 1024 * 1024 else 48 * 1024 * 1024
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                preset.minBufferMs,
                preset.maxBufferMs,
                preset.startMs,
                preset.rebufferMs
            )
            .setTargetBufferBytes(targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(5_000, true)
            .build()

        val selector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguage(settings.preferredAudioLang)
                .setPreferredTextLanguage(settings.preferredSubtitleLang)
                .build()
        }
        trackSelector = selector

        val localAssHandler = AssHandler(AssRenderType.OVERLAY_CANVAS, AssHandlerConfig())
        assHandler = localAssHandler

        // MITNC-1.0 v0.5.16: preferFfmpegAudio 设置消费
        val extMode = if (activeDecodeMode == DecodeMode.FORCE_SW_FFMPEG || settings.preferFfmpegAudio) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }
        val codecSelector = FloxMediaCodecSelector(
            decodeModeProvider = { activeDecodeMode },
            excludedVideoDecodersProvider = { failedVideoDecoders.toSet() }
        )
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildVideoRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: ArrayList<androidx.media3.exoplayer.Renderer>
            ) {
                val videoRenderer = object : androidx.media3.exoplayer.video.MediaCodecVideoRenderer(
                    context,
                    codecAdapterFactory,
                    mediaCodecSelector,
                    allowedVideoJoiningTimeMs,
                    enableDecoderFallback,
                    eventHandler,
                    eventListener,
                    MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
                ) {
                    override fun getMediaFormat(
                        format: androidx.media3.common.Format,
                        codecMimeType: String,
                        codecMaxValues: CodecMaxValues,
                        codecOperatingRate: Float,
                        deviceNeedsNoPostProcessWorkaround: Boolean,
                        tunnelingAudioSessionId: Int
                    ): android.media.MediaFormat {
                        val mf = super.getMediaFormat(
                            format,
                            codecMimeType,
                            codecMaxValues,
                            codecOperatingRate,
                            deviceNeedsNoPostProcessWorkaround,
                            tunnelingAudioSessionId
                        )
                        val needSdrToneMap = currentHdrPlan?.executionPath == DvExecutionPath.LOCAL_SDR_TONEMAP ||
                            currentSettings.hdrToSdrMode == com.flox.tv.core.data.HdrToSdrMode.LOCAL_TONEMAP
                        if (needSdrToneMap && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            mf.setInteger(
                                android.media.MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
                                android.media.MediaFormat.COLOR_TRANSFER_SDR_VIDEO
                            )
                        }
                        return mf
                    }
                }
                out.add(videoRenderer)
            }
        }
            .setMediaCodecSelector(codecSelector)
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)
            .withAssSupport(localAssHandler)

        val rawSubtitleParserFactory = AssSubtitleParserFactory(localAssHandler)
        val subtitleParserFactory = DelayableSubtitleParserFactory(rawSubtitleParserFactory) {
            currentSettings.primarySubtitleDelayMs
        }
        val baseExtractorsFactory = DefaultExtractorsFactory()
            .withAssMkvSupport(rawSubtitleParserFactory, localAssHandler)
        val dvFactory = DolbyVisionP7ToP8ExtractorsFactory(
            delegate = baseExtractorsFactory,
            executionPathProvider = { currentHdrPlan?.executionPath ?: DvExecutionPath.SDR_DIRECT },
            onRuntimeDvProfile5Detected = {
                coroutineScope.launch(Dispatchers.Main) {
                    if (activeGen != sessionGeneration || runtimeDvP5FallbackTriggered) return@launch
                    if (currentCaps?.supportsDolbyVision == true) return@launch
                    runtimeDvP5FallbackTriggered = true
                    if (currentMethod != PlayMethod.TRANSCODE && playbackRequestCount < 4) {
                        fallbackLog.add("容器轨实时检出杜比视界 Profile 5 (IPTPQc2) 且本机不支持杜比视界 → 本地 GPU IPT 转换")
                        val resumeAt = exoPlayer?.currentPosition?.coerceAtLeast(startPositionMs) ?: startPositionMs
                        loadAndPrepare(
                            itemId = itemId,
                            startPositionMs = resumeAt,
                            forcedMaxMethod = PlayMethod.DIRECT_PLAY,
                            overrideHdrPlan = HdrPlan(
                                sourceHdr = SourceHdrType.DV_P5,
                                executionPath = DvExecutionPath.LOCAL_GPU_IPT_P5,
                                stripEnhancementLayer = true,
                                forceHevcBaseLayerMime = true,
                                reason = "容器轨实测杜比 P5 (IPTPQc2)，本地 GPU IPT 转换"
                            )
                        )
                    } else {
                        fallbackLog.add("容器轨实时检出杜比视界 Profile 5 (IPTPQc2)，当前设备不支持且服务器未提供转码")
                        _state.value = _state.value.copy(
                            dvProfile5Warning = "检测到杜比视界 Profile 5 (IPTPQc2)，当前设备不支持杜比视界且服务器未提供转码，画面可能偏绿/偏紫",
                            diagnostics = _state.value.diagnostics.copy(
                                sourceHdrBadge = "杜比 P5",
                                activeHdrPath = "容器实测杜比 P5 (IPTPQc2) · 无可用服务端转码",
                                hdrNote = "容器实测杜比 P5 (IPTPQc2)，非杜比设备直出可能偏绿/偏紫",
                                fallbackHistory = fallbackLog.toList()
                            )
                        )
                    }
                }
            }
        )
        dvExtractorsFactory = dvFactory

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, dvFactory)
            .setSubtitleParserFactory(subtitleParserFactory)

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setTrackSelector(selector)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()

        localAssHandler.init(player)

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                lastVideoDecoderName = decoderName
                val isSw = FloxMediaCodecSelector.isSoftwareDecoderName(decoderName)
                _state.value = _state.value.copy(
                    diagnostics = _state.value.diagnostics.copy(
                        activeDecoderName = decoderName,
                        decoderModeLabel = if (isSw) "SW" else "HW"
                    )
                )
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                if (activeGen != sessionGeneration || droppedFrameFallbackTriggered) return
                if (currentMethod != PlayMethod.DIRECT_PLAY || playbackRequestCount >= 4) return
                val now = SystemClock.elapsedRealtime()
                if (now - droppedFramesWindowStartMs > 3500L) {
                    droppedFramesWindowStartMs = now
                    droppedFramesWindowCount = droppedFrames
                } else {
                    droppedFramesWindowCount += droppedFrames
                }
                if (droppedFramesWindowCount >= 30) {
                    droppedFrameFallbackTriggered = true
                    coroutineScope.launch(Dispatchers.Main) {
                        if (activeGen != sessionGeneration) return@launch
                        fallbackLog.add("硬解持续丢帧（${droppedFramesWindowCount} 帧/3.5秒）→ 自动降级服务端转码")
                        val resumeAt = exoPlayer?.currentPosition?.coerceAtLeast(startPositionMs) ?: startPositionMs
                        loadAndPrepare(
                            itemId = itemId,
                            startPositionMs = resumeAt,
                            forcedMaxMethod = PlayMethod.TRANSCODE
                        )
                    }
                }
            }
        })

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
                reportProgressNow()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        _state.value = _state.value.copy(
                            isLoading = false,
                            durationMs = player.duration.coerceAtLeast(0L),
                            errorMessage = null
                        )
                    }
                    Player.STATE_BUFFERING -> {
                        _state.value = _state.value.copy(isLoading = true)
                    }
                    Player.STATE_ENDED -> {
                        _state.value = _state.value.copy(isLoading = false, isPlaying = false, playbackEnded = true)
                        reportStoppedNow()
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onRenderedFirstFrame() {
                if (!firstFrameRendered) {
                    firstFrameRendered = true
                    startupWatchdogJob?.cancel()
                    val elapsed = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L)
                    val decName = when {
                        lastVideoDecoderName != "-" && FloxMediaCodecSelector.isSoftwareDecoderName(lastVideoDecoderName) -> "SW"
                        lastVideoDecoderName != "-" -> "HW"
                        else -> "待初始化"
                    }
                    val dvStats = dvExtractorsFactory?.stats?.diagnosticSummary().orEmpty()
                    _state.value = _state.value.copy(
                        isLoading = false,
                        errorMessage = null,
                        diagnostics = _state.value.diagnostics.copy(
                            startupDurationMs = elapsed,
                            decoderModeLabel = decName,
                            dvPipelineStats = dvStats
                        )
                    )
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                updateTrackOptions(tracks)
                applyPendingTrackMemoryIfNeeded(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (activeGen != sessionGeneration) return
                val resumePos = player.currentPosition.coerceAtLeast(startPositionMs)
                val caps = currentCaps
                val activePlan = currentHdrPlan
                val httpEx = findInvalidResponseCodeException(error)
                val httpCode = httpEx?.responseCode ?: lastObservedHttpCode
                val isAuthOrForbidden = httpCode == 403 || httpCode == 401
                val isTransientIo = !isAuthOrForbidden && (
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
                        (httpCode != null && (httpCode >= 500 || httpCode == 408 || httpCode == 429))
                    )
                val isDecodeFailure = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED

                // 0. Mid-playback transient IO error: silently refresh 302 cache & resume without error modal
                if (firstFrameRendered && isTransientIo && midPlaybackRetryCount < 3) {
                    midPlaybackRetryCount += 1
                    EmbyRedirectHttpDataSource.clearRedirectCache()
                    fallbackLog.add("播放中网络抖动(${httpCode ?: error.errorCodeName}) → 自动静默重连 #$midPlaybackRetryCount")
                    coroutineScope.launch {
                        delay(800L)
                        if (activeGen != sessionGeneration) return@launch
                        val p = exoPlayer ?: return@launch
                        _state.value = _state.value.copy(isLoading = true, errorMessage = null)
                        p.seekTo(resumePos)
                        p.prepare()
                        p.playWhenReady = true
                    }
                    return
                }

                // 0.5 Fail fast on HTTP 401/403 from origin so we NEVER hammer the Emby server and trigger bans
                if (isAuthOrForbidden) {
                    startupWatchdogJob?.cancel()
                    fallbackLog.add("收到 HTTP $httpCode，已立即中止重试以避免触发服务器风控")
                } else {
                    // 1. Try DV/HDR step-down first (restrained request budget)
                    if (caps != null && activePlan != null && currentSource != null && playbackRequestCount < 4) {
                        val stepped = DolbyVisionTierPlanner.stepDown(activePlan, caps, currentSettings)
                        if (stepped != null) {
                            fallbackLog.add("${activePlan.executionPath.displayLabel}失败(${error.errorCodeName}) → ${stepped.executionPath.displayLabel}")
                            currentHdrPlan = stepped
                            val targetMethod = if (stepped.executionPath.requiresServerTranscode && !currentSource?.transcodingUrl.isNullOrBlank()) {
                                PlayMethod.TRANSCODE
                            } else currentMethod
                            coroutineScope.launch {
                                loadAndPrepare(itemId, resumePos, forcedMaxMethod = targetMethod, overrideHdrPlan = stepped)
                            }
                            return
                        }
                    }

                    // 2. Smart decode-failure fallback: if server transcode is available & no system SW HEVC decoder, go straight to TRANSCODE
                    if (isDecodeFailure && activeDecodeMode == DecodeMode.AUTO_HW_FIRST) {
                        val failedName = lastVideoDecoderName
                        if (failedName.isNotBlank() && failedName != "-" && !FloxMediaCodecSelector.isSoftwareDecoderName(failedName)) {
                            failedVideoDecoders.add(failedName)
                        }
                        if (caps?.hasSystemSwHevcDecoder != true && !currentSource?.transcodingUrl.isNullOrBlank() && currentMethod != PlayMethod.TRANSCODE && playbackRequestCount < 4) {
                            fallbackLog.add("硬解失败($failedName)且本机无视频软解器 → 自动切换服务端转码")
                            coroutineScope.launch {
                                loadAndPrepare(itemId, resumePos, forcedMaxMethod = PlayMethod.TRANSCODE, overrideHdrPlan = currentHdrPlan)
                            }
                            return
                        }
                        if (caps?.hasSystemSwHevcDecoder == true) {
                            fallbackLog.add("硬解失败($failedName/${error.errorCodeName}) → 自动切换系统视频软解")
                            switchDecodeMode(DecodeMode.FORCE_SW_FFMPEG)
                            return
                        }
                    }

                    // 3. Fallback playback method (DirectPlay -> DirectStream -> Transcode ONLY if server provides transcodingUrl, capped at 2 requests)
                    val rawNext = PlaybackDecisionEngine.nextFallback(currentMethod)
                    val next = if (rawNext == PlayMethod.TRANSCODE && currentSource?.transcodingUrl.isNullOrBlank()) {
                        null
                    } else rawNext
                    if (next != null && currentSource != null && playbackRequestCount < 4) {
                        fallbackLog.add("${currentMethod.displayLabel}失败(${error.errorCodeName}) → 降级为${next.displayLabel}")
                        coroutineScope.launch {
                            loadAndPrepare(itemId, resumePos, forcedMaxMethod = next, overrideHdrPlan = currentHdrPlan)
                        }
                        return
                    }
                }

                // Final failure diagnostics
                val reqUrl = EmbyStreamUrlBuilder.sanitizeForDiagnostics(
                    httpEx?.dataSpec?.uri?.toString() ?: lastObservedSanitizedUrl
                )
                val decLabel = when {
                    lastVideoDecoderName != "-" && FloxMediaCodecSelector.isSoftwareDecoderName(lastVideoDecoderName) ->
                        "SW 软解（$lastVideoDecoderName）"
                    lastVideoDecoderName != "-" ->
                        "HW 硬解（$lastVideoDecoderName）"
                    activeDecodeMode == DecodeMode.FORCE_SW_FFMPEG ->
                        "SW 软解（无可用软件视频解码器）"
                    else ->
                        "HW 硬解优先（未初始化）"
                }
                val statusText = if (httpCode != null) "HTTP $httpCode" else error.errorCodeName
                val diagNow = _state.value.diagnostics
                val detailMsg = buildString {
                    appendLine("播放失败：$statusText（${error.errorCodeName}）")
                    if (!lastObservedHttpHint.isNullOrBlank()) {
                        appendLine("HTTP 诊断：$lastObservedHttpHint")
                    }
                    appendLine("实际 UA：${EmbyRedirectHttpDataSource.buildStreamUserAgent()}")
                    appendLine("请求地址：$reqUrl")
                    appendLine("选路结果：${currentMethod.displayLabel}（${diagNow.decisionReason.ifBlank { "-" }}）")
                    appendLine("片源规格：${diagNow.sourceVideoSpecSummary}")
                    appendLine("硬件解码能力：${caps?.hevcHwDecoderSummary ?: diagNow.hwDecoderCapsSummary}")
                    appendLine("本次请求数：$playbackRequestCount")
                    append("解码方式：$decLabel")
                    if (fallbackLog.isNotEmpty()) {
                        appendLine()
                        append("降级轨迹：${fallbackLog.takeLast(4).joinToString(" → ")}")
                    }
                }
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = detailMsg,
                    diagnostics = diagNow.copy(
                        lastHttpStatusCode = httpCode,
                        lastSanitizedUrl = reqUrl,
                        activeDecoderName = lastVideoDecoderName,
                        decoderModeLabel = if (FloxMediaCodecSelector.isSoftwareDecoderName(lastVideoDecoderName)) "SW" else "HW",
                        fallbackHistory = fallbackLog.toList(),
                        requestCount = playbackRequestCount
                    )
                )
            }
        })

        exoPlayer = player
        playerSeq += 1
        _state.value = _state.value.copy(
            playerInstanceId = playerSeq,
            decodeMode = activeDecodeMode,
            diagnostics = _state.value.diagnostics.copy(
                decoderModeLabel = "待初始化"
            )
        )

        // Start playback preparation IMMEDIATELY without blocking on secondary metadata/danmaku calls
        val fastMemory = runCatching { embyRepository.getSelectionMemory(itemId, null) }.getOrNull()
        pendingRestoredMemory = fastMemory
        loadAndPrepare(itemId, startPositionMs, forcedMaxMethod = PlayMethod.DIRECT_PLAY)
        startProgressTicker()
        armStartupWatchdog(itemId, startPositionMs, coroutineScope)

        // Fetch item detail, segments & danmaku concurrently in background
        val isCrossServer = !overrideAccountId.isNullOrBlank() &&
            overrideAccountId != authRepository.session.value?.accountId
        coroutineScope.launch {
            val detail = if (!isCrossServer && currentItemDomain == null) {
                runCatching { embyRepository.getItemDetail(itemId) }.getOrNull()
            } else null
            currentItemDomain = detail
            if (detail != null) {
                _state.value = _state.value.copy(
                    currentItemId = detail.id,
                    seriesId = detail.seriesId,
                    seriesName = detail.seriesName,
                    seasonId = detail.seasonId,
                    seasonNumber = detail.seasonNumber,
                    episodeNumber = detail.episodeNumber,
                    episodeTitle = detail.title,
                    itemOverview = detail.overview
                )
                val targetSeriesId = detail.seriesId
                if (detail.type == com.flox.tv.core.data.MediaType.EPISODE && !targetSeriesId.isNullOrBlank()) {
                    launch {
                        val resolvedSeasonId = detail.seasonId ?: runCatching {
                            val seasons = embyRepository.getSeasons(targetSeriesId)
                            seasons.firstOrNull { it.seasonNumber == detail.seasonNumber }?.id
                                ?: seasons.firstOrNull()?.id
                        }.getOrNull()
                        if (!resolvedSeasonId.isNullOrBlank()) {
                            val eps = runCatching {
                                embyRepository.getEpisodes(targetSeriesId, resolvedSeasonId)
                            }.getOrDefault(emptyList())
                            if (eps.isNotEmpty() && activeGen == sessionGeneration) {
                                _state.value = _state.value.copy(
                                    seasonId = resolvedSeasonId,
                                    seasonEpisodes = eps
                                )
                            }
                        }
                    }
                }
                val fullMemory = embyRepository.getSelectionMemory(itemId, detail.seriesId)
                if (fullMemory != null && pendingRestoredMemory == null) {
                    pendingRestoredMemory = fullMemory
                }
                launch { loadSegments(detail) }
                val shouldEnableDanmaku = (fullMemory ?: fastMemory)?.danmakuEnabled ?: currentSettings.danmakuDefaultEnabled
                if (shouldEnableDanmaku) {
                    launch { loadDanmakuAuto(detail, fullMemory ?: fastMemory) }
                } else {
                    _state.value = _state.value.copy(danmakuEnabled = false, danmakuStatus = "未开启")
                }
            }
        }
    }

    private suspend fun loadAndPrepare(
        itemId: String,
        startPositionMs: Long,
        forcedMaxMethod: PlayMethod,
        overrideHdrPlan: HdrPlan? = null
    ) {
        val loadGen = sessionGeneration
        val caps = currentCaps ?: return
        val session = activeSession ?: authRepository.session.value ?: return
        _state.value = _state.value.copy(isLoading = true, errorMessage = null)

        val resolvedMediaSourceId = currentPreferredMediaSourceId
            ?: pendingRestoredMemory?.mediaSourceId
            ?: embyRepository.getSavedMediaSourceId(itemId)

        playbackRequestCount += 1
        val playbackInfo = try {
            embyRepository.getPlaybackInfoForSession(
                session = session,
                itemId = itemId,
                request = PlaybackInfoRequestDto(
                    userId = session.userId,
                    mediaSourceId = resolvedMediaSourceId,
                    startTimeTicks = startPositionMs * 10_000L,
                    maxStreamingBitrate = caps.maxBitrate,
                    enableDirectPlay = forcedMaxMethod == PlayMethod.DIRECT_PLAY,
                    enableDirectStream = forcedMaxMethod != PlayMethod.TRANSCODE,
                    enableTranscoding = true,
                    deviceProfile = PlaybackDecisionEngine.buildDeviceProfile(caps, forTranscodeFallback = forcedMaxMethod == PlayMethod.TRANSCODE)
                )
            )
        } catch (e: HttpException) {
            _state.value = _state.value.copy(
                isLoading = false,
                errorMessage = "获取播放信息失败（HTTP ${e.code()}）：${e.message()}"
            )
            return
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isLoading = false,
                errorMessage = "获取播放信息失败：${e.message ?: "网络异常"}"
            )
            return
        }

        if (loadGen != sessionGeneration) return
        val sourceDto = if (!resolvedMediaSourceId.isNullOrBlank()) {
            playbackInfo.mediaSources.firstOrNull { it.id == resolvedMediaSourceId }
                ?: playbackInfo.mediaSources.firstOrNull()
        } else {
            playbackInfo.mediaSources.firstOrNull()
        }
        if (sourceDto == null) {
            _state.value = _state.value.copy(isLoading = false, errorMessage = "服务器未返回可用的媒体源")
            return
        }

        val source = sourceDto.toDomain()
        currentSource = source
        currentPlaySessionId = playbackInfo.playSessionId

        if (!currentPreferredMediaSourceId.isNullOrBlank()) {
            embyRepository.updateSelectionMemory(itemId, currentItemDomain?.seriesId) {
                it.copy(mediaSourceId = source.id)
            }
        }

        var decision = PlaybackDecisionEngine.decide(
            caps = caps,
            source = source,
            settings = currentSettings,
            forcedMaxMethod = forcedMaxMethod,
            videoType = currentItemDomain?.videoType,
            overrideHdrPlan = overrideHdrPlan
        )
        // v0.5.12 H14: Force transcode re-request when DV/HDR plan requires SDR transcode and first response lacked transcodingUrl
        if (decision.needsTranscodeReRequest && forcedMaxMethod != PlayMethod.TRANSCODE && playbackRequestCount < 4) {
            fallbackLog.add("检测到片源需服务端 SDR 转码且首次未下发转码流 → 以强制转码 Profile 重请求")
            loadAndPrepare(
                itemId = itemId,
                startPositionMs = startPositionMs,
                forcedMaxMethod = PlayMethod.TRANSCODE,
                overrideHdrPlan = decision.hdrPlan
            )
            return
        }
        // DV P5 + server refuses transcoding: fall back to local GPU IPT conversion
        // and direct play instead of stopping with a failure report.
        if (decision.hdrPlan?.sourceHdr == SourceHdrType.DV_P5 &&
            !caps.supportsDolbyVision &&
            source.transcodingUrl.isNullOrBlank() &&
            decision.hdrPlan?.executionPath == DvExecutionPath.SERVER_SDR_TRANSCODE
        ) {
            fallbackLog.add("服务端未下发转码地址 → 杜比 P5 改走本地 GPU IPT 转换直连播放")
            decision = decision.copy(
                method = PlayMethod.DIRECT_PLAY,
                needsTranscodeReRequest = false,
                hdrPlan = HdrPlan(
                    sourceHdr = SourceHdrType.DV_P5,
                    executionPath = DvExecutionPath.LOCAL_GPU_IPT_P5,
                    stripEnhancementLayer = true,
                    forceHevcBaseLayerMime = true,
                    reason = "服务端不转码，本地 GPU IPT 转换"
                )
            )
        }
        currentMethod = decision.method
        currentHdrPlan = decision.hdrPlan

        val activeBase = if (session.accountId == authRepository.session.value?.accountId) {
            authRepository.session.value?.baseUrl?.trimEnd('/') ?: session.baseUrl.trimEnd('/')
        } else {
            session.baseUrl.trimEnd('/')
        }
        val streamUrl = EmbyStreamUrlBuilder.buildStreamUrl(
            baseUrl = activeBase,
            itemId = itemId,
            mediaSourceId = source.id,
            playSessionId = playbackInfo.playSessionId,
            accessToken = session.accessToken,
            method = decision.method,
            directStreamUrl = source.directStreamUrl,
            transcodingUrl = source.transcodingUrl
        )
        lastObservedHttpCode = null
        lastObservedSanitizedUrl = EmbyStreamUrlBuilder.sanitizeForDiagnostics(streamUrl)

        val prefSubLang = currentSettings.preferredSubtitleLang.lowercase()
        val subtitleConfigs = source.subtitleStreams
            .filter { it.isExternal && !it.deliveryUrl.isNullOrBlank() }
            .sortedByDescending { sub ->
                val lang = sub.language.lowercase()
                val title = sub.title.lowercase()
                when {
                    sub.isDefault -> 100
                    prefSubLang.isNotBlank() && (lang.startsWith(prefSubLang) || title.contains(prefSubLang)) -> 90
                    lang in setOf("chi", "zho", "zh", "chs", "cht", "cmn") || title.contains("中") || title.contains("简") || title.contains("繁") -> 80
                    lang in setOf("eng", "en") -> 50
                    else -> 10
                }
            }
            .take(1)
            .mapNotNull { sub ->
                val subUrl = EmbyStreamUrlBuilder.buildSubtitleUrl(activeBase, sub.deliveryUrl, itemId, source.id, sub.index, session.accessToken) ?: return@mapNotNull null
                val mime = when (sub.codec.lowercase()) {
                    "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    "vtt", "webvtt" -> MimeTypes.TEXT_VTT
                    "ttml" -> MimeTypes.APPLICATION_TTML
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(mime)
                    .setLanguage(sub.language.ifBlank { "und" })
                    .setLabel(sub.title.ifBlank { "外挂字幕 #${sub.index}" })
                    .build()
            }

        val secondaryOptions = source.subtitleStreams
            .filter { sub ->
                val c = sub.codec.lowercase()
                c !in setOf("pgssub", "hdmv_pgs_subtitle", "dvdsub", "vobsub", "dvbsub")
            }
            .mapNotNull { sub ->
                val url = EmbyStreamUrlBuilder.buildSubtitleUrl(
                    activeBase, sub.deliveryUrl, itemId, source.id, sub.index, session.accessToken
                ) ?: return@mapNotNull null
                val label = listOfNotNull(
                    sub.title.takeIf { it.isNotBlank() },
                    sub.language.takeIf { it.isNotBlank() },
                    sub.codec.uppercase().takeIf { it.isNotBlank() }
                ).distinct().joinToString(" · ").ifBlank { "字幕 #${sub.index}" }
                SecondarySubtitleOption(
                    streamIndex = sub.index,
                    label = label,
                    language = sub.language,
                    codec = sub.codec,
                    downloadUrl = url
                )
            }

        val mediaItem = MediaItem.Builder()
            .setUri(streamUrl)
            .setSubtitleConfigurations(subtitleConfigs)
            .build()

        val video = source.videoStream
        val audio = source.audioStreams.firstOrNull { it.isDefault } ?: source.audioStreams.firstOrNull()
        val hdrPlan = decision.hdrPlan
        val dvP5Warn = if (hdrPlan?.sourceHdr == SourceHdrType.DV_P5 && !caps.supportsDolbyVision && decision.method != PlayMethod.TRANSCODE) {
            "当前片源为杜比视界 Profile 5，设备不支持杜比直通且服务端未提供转码，若画面发绿/偏紫请切换非杜比版本"
        } else null
        _state.value = _state.value.copy(
            currentItemId = itemId,
            dvProfile5Warning = dvP5Warn,
            secondarySubtitleOptions = secondaryOptions,
            videoFrameRate = video?.fps ?: 0f,
            isDiscMainFeature = decision.isDiscMainFeature,
            diagnostics = PlaybackDiagnostics(
                playMethod = decision.method.displayLabel,
                decisionReason = decision.reason,
                hdrNote = decision.hdrNote,
                sourceHdrBadge = hdrPlan?.sourceHdr?.shortBadge ?: "SDR",
                activeHdrPath = hdrPlan?.executionPath?.displayLabel ?: "SDR 直出",
                deviceCapsSummary = caps.summaryLabel,
                videoCodec = video?.codec?.uppercase().orEmpty().ifBlank { "-" },
                resolution = if (video != null && video.width > 0) "${video.width}x${video.height}" else "-",
                bitrateMbps = if (source.bitrate > 0) "%.1f Mbps".format(source.bitrate / 1_000_000f) else "-",
                networkSpeedLabel = _state.value.diagnostics.networkSpeedLabel,
                fps = if (video != null && video.fps > 0f) "%.2f fps".format(video.fps) else "-",
                audioInfo = if (audio != null) "${audio.codec.uppercase()} ${audio.channels}ch" else "-",
                routeUrl = activeBase,
                lastSanitizedUrl = lastObservedSanitizedUrl,
                activeDecoderName = lastVideoDecoderName,
                versionName = source.name,
                fallbackHistory = fallbackLog.toList(),
                requestCount = playbackRequestCount,
                sourceVideoSpecSummary = listOfNotNull(
                    video?.codec?.uppercase()?.takeIf { it.isNotBlank() },
                    if (video != null && video.width > 0) "${video.width}x${video.height}" else null,
                    if (video != null && video.fps > 0f) "%.2ffps".format(video.fps) else null,
                    if (source.bitrate > 0) "%.1fMbps".format(source.bitrate / 1_000_000f) else null,
                    hdrPlan?.sourceHdr?.shortBadge
                ).joinToString(" · ").ifBlank { "-" },
                hwDecoderCapsSummary = caps.hevcHwDecoderSummary
            )
        )

        val mem = pendingRestoredMemory
        if (mem != null && (mem.secondarySubtitleIndex != null || !mem.secondarySubtitleLang.isNullOrBlank())) {
            val matchedSec = secondaryOptions.firstOrNull { it.streamIndex == mem.secondarySubtitleIndex }
                ?: mem.secondarySubtitleLang?.let { lang ->
                    secondaryOptions.firstOrNull { it.language.equals(lang, ignoreCase = true) }
                }
            if (matchedSec != null) {
                scope?.launch { selectSecondarySubtitle(matchedSec, persist = false) }
            }
        }

        withContext(Dispatchers.Main) {
            val player = exoPlayer ?: return@withContext
            // Local GPU color conversion: DV P5 IPT -> SDR, or HDR10/P8 base layer
            // tone mapping on SDR displays. Other paths clear effects (direct output).
            // v0.5.15 gating: GPU effect ONLY for DV P5, or HDR->SDR on Android < 12
            // (API 31+ uses decoder KEY_COLOR_TRANSFER_REQUEST, zero GL). Plain SDR and
            // HDR passthrough stay on the direct hardware path, untouched.
            val gpuMode = when (decision.hdrPlan?.executionPath) {
                DvExecutionPath.LOCAL_GPU_IPT_P5 -> DvGpuColorEffect.MODE_IPT_P5
                DvExecutionPath.LOCAL_SDR_TONEMAP ->
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) 0
                    else DvGpuColorEffect.MODE_PQ_TONEMAP
                else -> 0
            }
            if (gpuMode != appliedGpuEffectMode) {
                val effects = if (gpuMode == 0) emptyList() else listOf(DvGpuColorEffect(gpuMode))
                runCatching { player.setVideoEffects(effects) }
                    .onSuccess { appliedGpuEffectMode = gpuMode }
                    .onFailure { fallbackLog.add("GPU 色彩转换启用失败：${it.message}") }
            }
            player.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
            player.prepare()
            player.playWhenReady = true
        }

        val startDto = PlaybackStartInfoDto(
            itemId = itemId,
            mediaSourceId = source.id,
            playSessionId = currentPlaySessionId,
            positionTicks = startPositionMs * 10_000L,
            isPaused = false,
            playMethod = decision.method.embyName
        )
        scope?.launch(Dispatchers.IO) {
            runCatching {
                if (session.accountId == authRepository.session.value?.accountId) {
                    embyRepository.reportPlaying(startDto)
                } else {
                    embyRepository.reportPlaybackForSession(
                        session, "Sessions/Playing", reportJson.encodeToString(PlaybackStartInfoDto.serializer(), startDto)
                    )
                }
            }
        }
    }

    private fun applyPendingTrackMemoryIfNeeded(tracks: Tracks) {
        if (restoredTracksApplied) return
        val mem = pendingRestoredMemory ?: return
        val player = exoPlayer ?: return
        val stateNow = _state.value
        if (stateNow.audioTracks.isEmpty() && stateNow.subtitleTracks.isEmpty()) return
        restoredTracksApplied = true

        val builder = player.trackSelectionParameters.buildUpon()
        var changed = false

        if (!mem.audioTrackTitle.isNullOrBlank() || !mem.audioLanguage.isNullOrBlank()) {
            val targetAudio = stateNow.audioTracks.firstOrNull {
                !mem.audioTrackTitle.isNullOrBlank() && it.label.equals(mem.audioTrackTitle, ignoreCase = true)
            } ?: stateNow.audioTracks.firstOrNull {
                !mem.audioLanguage.isNullOrBlank() && it.language.equals(mem.audioLanguage, ignoreCase = true)
            }
            if (targetAudio != null) {
                tracks.groups.getOrNull(targetAudio.groupIndex)?.let { g ->
                    builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .addOverride(TrackSelectionOverride(g.mediaTrackGroup, targetAudio.trackIndex))
                    changed = true
                }
            }
        }

        if (mem.subtitlesDisabled) {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            _state.value = _state.value.copy(subtitlesDisabled = true)
            changed = true
        } else if (!mem.subtitleTrackTitle.isNullOrBlank() || !mem.subtitleLanguage.isNullOrBlank()) {
            val targetSub = stateNow.subtitleTracks.firstOrNull {
                !mem.subtitleTrackTitle.isNullOrBlank() && it.label.equals(mem.subtitleTrackTitle, ignoreCase = true)
            } ?: stateNow.subtitleTracks.firstOrNull {
                !mem.subtitleLanguage.isNullOrBlank() && it.language.equals(mem.subtitleLanguage, ignoreCase = true)
            }
            if (targetSub != null) {
                tracks.groups.getOrNull(targetSub.groupIndex)?.let { g ->
                    builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .addOverride(TrackSelectionOverride(g.mediaTrackGroup, targetSub.trackIndex))
                    _state.value = _state.value.copy(subtitlesDisabled = false)
                    changed = true
                }
            }
        }

        if (changed) {
            player.trackSelectionParameters = builder.build()
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope?.launch {
            var tickCount = 0
            val uid = Process.myUid()
            var lastDsBytes = EmbyRedirectHttpDataSource.getTotalBytesRead()
            var lastUidBytes = runCatching { TrafficStats.getUidRxBytes(uid) }.getOrDefault(-1L)
            var lastRxTimeMs = System.currentTimeMillis()
            var cachedSpeedLabel = "0 KB/s"

            while (isActive) {
                delay(250L)
                val player = exoPlayer ?: break
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)
                val buf = player.bufferedPosition.coerceAtLeast(0L)
                val bufSec = ((buf - pos) / 1000L).coerceAtLeast(0L)

                if (tickCount % 4 == 0) {
                    val nowMs = System.currentTimeMillis()
                    val nowDsBytes = EmbyRedirectHttpDataSource.getTotalBytesRead()
                    val nowUidBytes = runCatching { TrafficStats.getUidRxBytes(uid) }.getOrDefault(-1L)
                    val dtMs = (nowMs - lastRxTimeMs).coerceAtLeast(1L)
                    val dsDelta = (nowDsBytes - lastDsBytes).coerceAtLeast(0L)
                    val uidDelta = if (nowUidBytes >= 0L && lastUidBytes >= 0L) (nowUidBytes - lastUidBytes).coerceAtLeast(0L) else 0L
                    val effectiveDelta = if (dsDelta > 0L) dsDelta else uidDelta
                    val bytesPerSec = effectiveDelta * 1000.0 / dtMs
                    cachedSpeedLabel = formatSpeed(bytesPerSec)
                    lastDsBytes = nowDsBytes
                    lastUidBytes = nowUidBytes
                    lastRxTimeMs = nowMs
                }

                val secText = if (secondaryCues.isNotEmpty()) {
                    SecondarySubtitleParser.findActiveText(secondaryCues, pos, currentSettings.subtitleDelayMs)
                } else null

                val activeSeg = _state.value.segments.firstOrNull { pos in it.startMs until it.endMs }
                if (activeSeg != null && activeSeg.type !in autoSkippedSegments) {
                    val shouldAutoSkip = when (activeSeg.type) {
                        SegmentType.INTRO -> currentSettings.autoSkipIntro
                        SegmentType.OUTRO -> currentSettings.autoSkipOutro
                    }
                    if (shouldAutoSkip) {
                        autoSkippedSegments.add(activeSeg.type)
                        seekTo(activeSeg.endMs)
                    }
                }

                _progressState.value = PlaybackProgressSnapshot(
                    positionMs = pos,
                    durationMs = dur,
                    bufferedPositionMs = buf,
                    bufferedSec = bufSec,
                    networkSpeedLabel = cachedSpeedLabel
                )
                val cur = _state.value
                val needHeavyUpdate = cur.secondarySubtitleText != secText ||
                    cur.activeSegment != activeSeg ||
                    tickCount % 4 == 0
                if (needHeavyUpdate) {
                    _state.value = cur.copy(
                        positionMs = pos,
                        durationMs = dur,
                        bufferedPositionMs = buf,
                        secondarySubtitleText = secText,
                        activeSegment = activeSeg,
                        diagnostics = cur.diagnostics.copy(
                            bufferedSec = bufSec,
                            networkSpeedLabel = cachedSpeedLabel
                        )
                    )
                }
                tickCount++
                if (tickCount % 60 == 0) {
                    reportProgressNow()
                }
            }
        }
    }

    private fun formatSpeed(bytesPerSec: Double): String = when {
        bytesPerSec >= 1_048_576.0 -> "%.1f MB/s".format(bytesPerSec / 1_048_576.0)
        bytesPerSec >= 1_024.0 -> "%.0f KB/s".format(bytesPerSec / 1_024.0)
        else -> "0 KB/s"
    }

    // ---- Intro / Outro Segments ----

    private suspend fun loadSegments(item: com.flox.tv.core.data.MediaItem) {
        val segments = embyRepository.getResolvedSegments(item)
        val savedManual = item.seriesId?.takeIf { it.isNotBlank() }?.let {
            embyRepository.getSeasonSegment(it, item.seasonNumber ?: 1)
        }
        _state.value = _state.value.copy(
            segments = segments,
            manualIntroStartMs = savedManual?.introStartMs,
            manualIntroEndMs = savedManual?.introEndMs,
            manualOutroStartMs = savedManual?.outroStartMs,
            manualOutroEndMs = savedManual?.outroEndMs
        )
    }

    fun skipActiveSegment() {
        val seg = _state.value.activeSegment ?: return
        autoSkippedSegments.add(seg.type)
        seekTo(seg.endMs)
    }

    fun markManualSegment(type: SegmentType, isStart: Boolean) {
        val player = exoPlayer ?: return
        val item = currentItemDomain ?: return
        val seriesKeyId = item.seriesId?.takeIf { it.isNotBlank() } ?: item.id
        val seasonNum = item.seasonNumber ?: 1
        val nowMs = player.currentPosition.coerceAtLeast(0L)

        scope?.launch {
            val updated = embyRepository.saveSeasonSegment(seriesKeyId, seasonNum) { cur ->
                when (type) {
                    SegmentType.INTRO -> if (isStart) cur.copy(introStartMs = nowMs) else cur.copy(introEndMs = nowMs)
                    SegmentType.OUTRO -> if (isStart) cur.copy(outroStartMs = nowMs) else cur.copy(outroEndMs = nowMs)
                }
            }
            if (updated != null) {
                val refreshed = embyRepository.getResolvedSegments(
                    item.copy(seriesId = seriesKeyId, seasonNumber = seasonNum)
                )
                _state.value = _state.value.copy(
                    segments = refreshed,
                    manualIntroStartMs = updated.introStartMs,
                    manualIntroEndMs = updated.introEndMs,
                    manualOutroStartMs = updated.outroStartMs,
                    manualOutroEndMs = updated.outroEndMs
                )
            }
        }
    }

    // ---- Dual Subtitle Selection ----

    fun selectSecondarySubtitle(option: SecondarySubtitleOption?, persist: Boolean = true) {
        if (option == null) {
            secondaryCues = emptyList()
            _state.value = _state.value.copy(
                activeSecondarySubtitleIndex = null,
                secondarySubtitleText = null
            )
            if (persist) {
                scope?.launch {
                    embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                        it.copy(secondarySubtitleIndex = null, secondarySubtitleLang = null)
                    }
                }
            }
            return
        }

        _state.value = _state.value.copy(activeSecondarySubtitleIndex = option.streamIndex)
        scope?.launch {
            val raw = embyRepository.fetchSubtitleText(option.downloadUrl)
            secondaryCues = if (!raw.isNullOrBlank()) {
                SecondarySubtitleParser.parse(raw, option.codec)
            } else {
                emptyList()
            }
            if (persist) {
                embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                    it.copy(
                        secondarySubtitleIndex = option.streamIndex,
                        secondarySubtitleLang = option.language
                    )
                }
            }
        }
    }

    // ---- Danmaku (dandanplay protocol) ----

    private fun buildFallbackMediaItem(): com.flox.tv.core.data.MediaItem {
        val st = _state.value
        val fallbackTitle = st.danmakuMatchedTitle?.substringBefore(" ·")?.trim().orEmpty().ifBlank { currentItemId }
        return com.flox.tv.core.data.MediaItem(
            id = currentItemId,
            title = fallbackTitle,
            type = if (st.episodeNumber != null) com.flox.tv.core.data.MediaType.EPISODE else com.flox.tv.core.data.MediaType.MOVIE,
            seriesId = null,
            seriesName = fallbackTitle.takeIf { it.isNotBlank() },
            seasonNumber = st.seasonNumber,
            episodeNumber = st.episodeNumber,
            runtimeMs = st.durationMs
        )
    }

    private suspend fun loadDanmakuAuto(
        item: com.flox.tv.core.data.MediaItem,
        memory: com.flox.tv.core.data.MediaSelectionEntity?,
        preferredSource: String? = null,
        strictSourceOnly: Boolean = false
    ) {
        val cleanPreferred = preferredSource?.trim()?.trimEnd('/')
        _state.value = _state.value.copy(
            danmakuEnabled = true,
            danmakuStatus = if (strictSourceOnly && !cleanPreferred.isNullOrBlank()) {
                "正在切换弹幕源：${cleanPreferred.removePrefix("https://").removePrefix("http://")}..."
            } else {
                "正在匹配弹幕..."
            }
        )
        val orderedSources = if (strictSourceOnly && !cleanPreferred.isNullOrBlank()) {
            listOf(cleanPreferred)
        } else if (!cleanPreferred.isNullOrBlank()) {
            listOf(cleanPreferred) + currentSettings.danmakuSources.filterNot { it.trimEnd('/').equals(cleanPreferred, ignoreCase = true) }
        } else {
            currentSettings.danmakuSources
        }
        if (orderedSources.isEmpty()) {
            _state.value = _state.value.copy(
                danmakuEnabled = true,
                danmakuStatus = "未配置可用弹幕源，请先在设置中添加"
            )
            return
        }
        val result = runCatching {
            danmakuRepository.autoMatchAndLoad(
                seriesTitle = item.seriesName,
                itemTitle = item.title,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                runtimeMs = item.runtimeMs,
                sources = orderedSources,
                savedAnimeId = if (strictSourceOnly) null else memory?.dandanAnimeId,
                savedSourceUrl = cleanPreferred ?: memory?.danmakuSourceUrl,
                episodeOffset = memory?.dandanEpisodeOffset ?: 0
            )
        }.getOrNull()
        if (result != null) {
            rawDanmakuComments = result.comments
            val filtered = DanmakuRepository.filterBlocked(rawDanmakuComments, currentSettings.blockKeywordList)
            _state.value = _state.value.copy(
                danmakuEnabled = true,
                danmakuComments = filtered,
                danmakuStatus = "已加载 ${filtered.size} 条弹幕",
                danmakuMatchedTitle = "${result.animeTitle} · ${result.episodeTitle}".trim(' ', '·'),
                danmakuSourceUrl = result.sourceUrl.trimEnd('/')
            )
        } else if (strictSourceOnly && !cleanPreferred.isNullOrBlank()) {
            val hostLabel = cleanPreferred.removePrefix("https://").removePrefix("http://")
            _state.value = _state.value.copy(
                danmakuEnabled = true,
                danmakuStatus = "切换失败：$hostLabel 未匹配到弹幕（已保留原弹幕）"
            )
        } else {
            rawDanmakuComments = emptyList()
            _state.value = _state.value.copy(
                danmakuEnabled = true,
                danmakuComments = emptyList(),
                danmakuStatus = "未自动匹配到弹幕，请手动搜索绑定"
            )
        }
    }

    fun switchDanmakuSource(sourceUrl: String) {
        val cleanUrl = sourceUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank()) return
        val item = currentItemDomain ?: buildFallbackMediaItem()
        scope?.launch {
            embyRepository.updateSelectionMemory(currentItemId, item.seriesId) {
                it.copy(danmakuEnabled = true, danmakuSourceUrl = cleanUrl, dandanAnimeId = null)
            }
            val mem = embyRepository.getSelectionMemory(currentItemId, item.seriesId)
            loadDanmakuAuto(item, mem, preferredSource = cleanUrl, strictSourceOnly = true)
        }
    }

    fun toggleDanmaku() {
        val nextEnabled = !_state.value.danmakuEnabled
        _state.value = _state.value.copy(
            danmakuEnabled = nextEnabled,
            danmakuStatus = if (nextEnabled) "正在匹配弹幕..." else "已关闭"
        )
        scope?.launch {
            embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                it.copy(danmakuEnabled = nextEnabled)
            }
            if (nextEnabled && rawDanmakuComments.isEmpty()) {
                val item = currentItemDomain ?: return@launch
                val mem = embyRepository.getSelectionMemory(currentItemId, item.seriesId)
                loadDanmakuAuto(item, mem)
            }
        }
    }

    suspend fun searchDanmakuEpisodes(keyword: String, episode: String? = null): List<DanmakuEpisodeOption> {
        return danmakuRepository.searchEpisodes(keyword, episode, currentSettings.danmakuSources)
    }

    fun bindDanmakuEpisode(option: DanmakuEpisodeOption) {
        _state.value = _state.value.copy(danmakuEnabled = true, danmakuStatus = "正在拉取弹幕...")
        scope?.launch {
            val comments = danmakuRepository.fetchComments(option.sourceUrl, option.episodeId)
            rawDanmakuComments = comments
            val filtered = DanmakuRepository.filterBlocked(comments, currentSettings.blockKeywordList)
            _state.value = _state.value.copy(
                danmakuEnabled = true,
                danmakuComments = filtered,
                danmakuStatus = "已手动绑定（${filtered.size} 条）",
                danmakuMatchedTitle = "${option.animeTitle} · ${option.episodeTitle}".trim(' ', '·'),
                danmakuSourceUrl = option.sourceUrl
            )
            embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                it.copy(
                    danmakuEnabled = true,
                    danmakuSourceUrl = option.sourceUrl,
                    dandanAnimeId = option.animeId,
                    dandanAnimeTitle = option.animeTitle
                )
            }
        }
    }

    // ---- Standard Playback Controls ----

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        val target = (player.currentPosition + deltaMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        _state.value = _state.value.copy(positionMs = target, seekVersion = _state.value.seekVersion + 1)
        reportProgressNow()
    }

    fun seekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        val target = positionMs.coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        _state.value = _state.value.copy(positionMs = target, seekVersion = _state.value.seekVersion + 1)
        reportProgressNow()
    }

    fun setPlaybackSpeed(speed: Float) {
        val player = exoPlayer ?: return
        player.playbackParameters = PlaybackParameters(speed)
        _state.value = _state.value.copy(playbackSpeed = speed)
    }

    fun selectAudioTrack(option: TrackOption) {
        val player = exoPlayer ?: return
        val groups = player.currentTracks.groups
        val group = groups.getOrNull(option.groupIndex) ?: return
        val params = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        player.trackSelectionParameters = params
        scope?.launch {
            embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                it.copy(audioLanguage = option.language, audioTrackTitle = option.label)
            }
        }
    }

    fun selectSubtitleTrack(option: TrackOption?) {
        val player = exoPlayer ?: return
        val builder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            _state.value = _state.value.copy(subtitlesDisabled = true)
            scope?.launch {
                embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                    it.copy(subtitlesDisabled = true)
                }
            }
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .addOverride(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            _state.value = _state.value.copy(subtitlesDisabled = false)
            scope?.launch {
                embyRepository.updateSelectionMemory(currentItemId, currentItemDomain?.seriesId) {
                    it.copy(
                        subtitlesDisabled = false,
                        subtitleLanguage = option.language,
                        subtitleTrackTitle = option.label
                    )
                }
            }
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun updateTrackOptions(tracks: Tracks) {
        val audios = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { gIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lang = fmt.language.orEmpty().ifBlank { "未知" }
                        val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        val codec = fmt.sampleMimeType?.substringAfter("/")?.uppercase().orEmpty()
                        val label = listOfNotNull(
                            fmt.label?.takeIf { it.isNotBlank() },
                            "$lang $codec $ch".trim().takeIf { it.isNotBlank() }
                        ).distinct().joinToString(" · ")
                        audios.add(
                            TrackOption(
                                id = "a_${gIdx}_$tIdx",
                                label = label.ifBlank { "音轨 ${audios.size + 1}" },
                                language = lang,
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                isSelected = group.isTrackSelected(tIdx),
                                mimeType = fmt.sampleMimeType.orEmpty()
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lang = fmt.language.orEmpty().ifBlank { "未知" }
                        val mime = fmt.sampleMimeType.orEmpty()
                        val tag = when (mime) {
                            MimeTypes.TEXT_SSA -> "ASS"
                            MimeTypes.APPLICATION_PGS -> "PGS"
                            MimeTypes.APPLICATION_SUBRIP -> "SRT"
                            MimeTypes.TEXT_VTT -> "VTT"
                            else -> ""
                        }
                        val baseLabel = fmt.label?.takeIf { it.isNotBlank() } ?: "字幕 ${subs.size + 1} ($lang)"
                        val label = if (tag.isNotBlank() && !baseLabel.contains(tag, ignoreCase = true)) {
                            "$baseLabel [$tag]"
                        } else baseLabel
                        subs.add(
                            TrackOption(
                                id = "s_${gIdx}_$tIdx",
                                label = label,
                                language = lang,
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                isSelected = group.isTrackSelected(tIdx),
                                mimeType = mime
                            )
                        )
                    }
                }
            }
        }
        _state.value = _state.value.copy(audioTracks = audios, subtitleTracks = subs)
    }

    private fun reportProgressNow() {
        val player = exoPlayer ?: return
        val src = currentSource ?: return
        val posTicks = player.currentPosition.coerceAtLeast(0L) * 10_000L
        val paused = !player.isPlaying
        val sess = activeSession ?: authRepository.session.value
        scope?.launch {
            val dto = PlaybackProgressInfoDto(
                itemId = currentItemId,
                mediaSourceId = src.id,
                playSessionId = currentPlaySessionId,
                positionTicks = posTicks,
                isPaused = paused,
                playMethod = currentMethod.embyName
            )
            if (sess == null || sess.accountId == authRepository.session.value?.accountId) {
                embyRepository.reportProgress(dto)
            } else {
                embyRepository.reportPlaybackForSession(
                    sess, "Sessions/Playing/Progress", reportJson.encodeToString(PlaybackProgressInfoDto.serializer(), dto)
                )
            }
        }
    }

    private fun reportStoppedNow() {
        val player = exoPlayer ?: return
        val src = currentSource ?: return
        val posTicks = player.currentPosition.coerceAtLeast(0L) * 10_000L
        val wasTranscode = currentMethod == PlayMethod.TRANSCODE
        val sess = activeSession ?: authRepository.session.value
        scope?.launch {
            val dto = PlaybackStopInfoDto(
                itemId = currentItemId,
                mediaSourceId = src.id,
                playSessionId = currentPlaySessionId,
                positionTicks = posTicks
            )
            if (sess == null || sess.accountId == authRepository.session.value?.accountId) {
                embyRepository.reportStopped(dto, wasTranscoding = wasTranscode)
            } else {
                embyRepository.reportPlaybackForSession(
                    sess, "Sessions/Playing/Stopped", reportJson.encodeToString(PlaybackStopInfoDto.serializer(), dto)
                )
            }
        }
    }

    fun release() {
        sessionGeneration += 1
        startupWatchdogJob?.cancel()
        startupWatchdogJob = null
        progressJob?.cancel()
        progressJob = null
        if (exoPlayer != null && currentSource != null) {
            reportStoppedNow()
        }
        exoPlayer?.release()
        exoPlayer = null
        appliedGpuEffectMode = 0
        assHandler = null
        trackSelector = null
        currentSource = null
        lastObservedHttpHint = null
        _state.value = PlaybackUiSnapshot()
    }

    private fun findInvalidResponseCodeException(err: Throwable?): HttpDataSource.InvalidResponseCodeException? {
        var cur = err
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is HttpDataSource.InvalidResponseCodeException) return cur
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun resolveUrl(base: String, raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else {
            base + if (raw.startsWith("/")) raw else "/$raw"
        }
    }

    private fun armStartupWatchdog(itemId: String, startPositionMs: Long, coroutineScope: CoroutineScope) {
        val wdGen = sessionGeneration
        startupWatchdogJob?.cancel()
        startupWatchdogJob = coroutineScope.launch {
            delay(15_000L)
            if (wdGen != sessionGeneration || firstFrameRendered) return@launch
            if (_state.value.errorMessage != null) return@launch
            val p = exoPlayer ?: return@launch
            if (p.playbackState == Player.STATE_READY && p.isPlaying) return@launch
            if (playbackRequestCount >= 2) return@launch

            val resumePos = p.currentPosition.coerceAtLeast(startPositionMs)
            val caps = currentCaps
            val activePlan = currentHdrPlan
            // 1. Step down DV/HDR tier first
            if (caps != null && activePlan != null && currentSource != null) {
                val stepped = DolbyVisionTierPlanner.stepDown(activePlan, caps, currentSettings)
                if (stepped != null) {
                    fallbackLog.add("起播超时(15s) → HDR 降级 ${stepped.executionPath.displayLabel}")
                    currentHdrPlan = stepped
                    val targetMethod = if (stepped.executionPath.requiresServerTranscode && !currentSource?.transcodingUrl.isNullOrBlank()) {
                        PlayMethod.TRANSCODE
                    } else currentMethod
                    loadAndPrepare(itemId, resumePos, forcedMaxMethod = targetMethod, overrideHdrPlan = stepped)
                    armStartupWatchdog(itemId, resumePos, coroutineScope)
                    return@launch
                }
            }
            val bufferedAheadMs = (p.bufferedPosition - p.currentPosition).coerceAtLeast(0L)
            // 2. If buffer is empty (network/302 CDN stall), refresh redirect cache & retry stream WITHOUT switching to laggy CPU SW decode
            if (bufferedAheadMs < 1500L) {
                EmbyRedirectHttpDataSource.clearRedirectCache()
                fallbackLog.add("起播缓冲停滞(15s，缓冲=${bufferedAheadMs}ms) → 刷新302直链重连")
                withContext(Dispatchers.Main) {
                    val pl = exoPlayer ?: return@withContext
                    pl.seekTo(resumePos)
                    pl.prepare()
                    pl.playWhenReady = true
                }
                return@launch
            }
            // 3. Buffer has data (>= 1.5s) but still no first frame -> true HW decoder hang; prefer server transcode if available
            if (currentMethod != PlayMethod.TRANSCODE && !currentSource?.transcodingUrl.isNullOrBlank()) {
                fallbackLog.add("已缓冲但硬解未出画(15s) → 自动切换服务端转码")
                loadAndPrepare(itemId, resumePos, forcedMaxMethod = PlayMethod.TRANSCODE, overrideHdrPlan = currentHdrPlan)
                return@launch
            }
            // 4. Only if server cannot transcode AND buffer is full with decoder hang, fall back to system SW decode
            if (activeDecodeMode == DecodeMode.AUTO_HW_FIRST && caps?.hasSystemSwHevcDecoder == true) {
                fallbackLog.add("硬解未出画且无服务端转码 → 降级系统视频软解")
                switchDecodeMode(DecodeMode.FORCE_SW_FFMPEG)
            }
        }
    }

    fun switchDecodeMode(newMode: DecodeMode) {
        val sc = scope ?: return
        val sess = activeSession ?: return
        val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        sessionGeneration += 1
        activeDecodeMode = newMode
        if (newMode == DecodeMode.AUTO_HW_FIRST) {
            failedVideoDecoders.clear()
        }
        lastVideoDecoderName = "-"
        firstFrameRendered = false
        startElapsedMs = SystemClock.elapsedRealtime()
        sc.launch(Dispatchers.Main) {
            startupWatchdogJob?.cancel()
            progressJob?.cancel()
            runCatching { exoPlayer?.release() }
            exoPlayer = null
            assHandler = null
            initializePlayerAndStart(
                session = sess,
                itemId = currentItemId,
                startPositionMs = resumePos,
                settings = currentSettings.copy(decodeMode = newMode),
                coroutineScope = sc,
                overrideAccountId = activeOverrideAccountId
            )
        }
    }

    fun switchVersion(mediaSourceId: String) {
        val sc = scope ?: return
        val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        sessionGeneration += 1
        currentPreferredMediaSourceId = mediaSourceId
        playbackRequestCount = 0
        runtimeDvP5FallbackTriggered = false
        droppedFrameFallbackTriggered = false
        firstFrameRendered = false
        startElapsedMs = SystemClock.elapsedRealtime()
        sc.launch(Dispatchers.Main) {
            loadAndPrepare(currentItemId, resumePos, forcedMaxMethod = PlayMethod.DIRECT_PLAY)
            armStartupWatchdog(currentItemId, resumePos, sc)
        }
    }
}
