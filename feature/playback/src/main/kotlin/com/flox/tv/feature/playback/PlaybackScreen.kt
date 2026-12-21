package com.flox.tv.feature.playback

import android.app.Activity
import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import coil.compose.SubcomposeAsyncImage
import com.flox.tv.core.data.DanmakuEpisodeOption
import com.flox.tv.core.data.DvProfile7Policy
import com.flox.tv.core.data.HdrToSdrMode
import com.flox.tv.core.data.PlaybackInfoOverlayMode
import com.flox.tv.core.data.SegmentType
import com.flox.tv.core.data.SettingsRepository
import com.flox.tv.core.data.SubtitleEdgeStyle
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.player.PlaybackDiagnostics
import com.flox.tv.core.player.PlaybackSessionManager
import com.flox.tv.core.player.RefreshRateController
import com.flox.tv.core.ui.ErrorRetryView
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxClickableSurface
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTextFieldWithQr
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.DarkFloxPalette
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.LocalPlaybackKeyInterceptor
import com.flox.tv.core.ui.ProvideStableFormScroll
import io.github.peerless2012.ass.media.widget.AssSubtitleView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * v0.5.2 Single-panel playback drawer: clicking 音轨 / 字幕 / 弹幕 / 更多
 * opens ONLY that single panel (never stacking 3 tabs together).
 */
enum class PlaybackDrawerPanel(val title: String) {
    EPISODES("选集"),
    AUDIO("音轨选择"),
    SUBTITLES("字幕设置"),
    DANMAKU("弹幕设置"),
    MORE("播放设置")
}

private enum class VideoAspectMode(val label: String) {
    FIT("适应屏幕"),
    FILL("铺满裁剪"),
    ORIGINAL("原始比例")
}

@OptIn(UnstableApi::class)
@Composable
fun PlaybackScreen(
    sessionManager: PlaybackSessionManager,
    settingsRepository: SettingsRepository,
    itemId: String,
    title: String,
    startPositionMs: Long,
    nextEpisodeId: String?,
    mediaSourceId: String? = null,
    overrideAccountId: String? = null,
    settings: UserSettings,
    onPlayNextEpisode: (String) -> Unit,
    onSwitchEpisode: (itemId: String, title: String, startPositionMs: Long, nextEpisodeId: String?) -> Unit = { id, _, _, _ ->
        onPlayNextEpisode(id)
    },
    onExit: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current
    val context = LocalContext.current
    val activity = remember(context) { context as? Activity }
    val refreshRateController = remember { RefreshRateController() }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
    var matchedRefreshHz by remember { mutableStateOf<Float?>(null) }
    var seekFeedbackLabel by remember { mutableStateOf<String?>(null) }
    var seekPreviewPosMs by remember { mutableStateOf<Long?>(null) }
    val uiState by sessionManager.state.collectAsState()

    var isExiting by remember { mutableStateOf(false) }
    fun exitPlayback() {
        if (!isExiting) {
            isExiting = true
            sessionManager.release()
            onExit()
        }
    }
    var showControls by remember { mutableStateOf(true) }
    var activePanel by remember { mutableStateOf<PlaybackDrawerPanel?>(null) }
    val showSettingsPanel = activePanel != null
    var aspectMode by remember { mutableStateOf(VideoAspectMode.FIT) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val rootFocus = remember { FocusRequester() }

    // In-player Danmaku search & block keyword state
    var danmakuKeyword by remember(title) { mutableStateOf(title.substringBefore(" ·").trim()) }
    var danmakuEpisodeQuery by remember { mutableStateOf("") }
    var danmakuSearchResults by remember { mutableStateOf<List<DanmakuEpisodeOption>>(emptyList()) }
    var danmakuSearching by remember { mutableStateOf(false) }
    var blockKeywordsDraft by remember(settings.danmakuBlockKeywords) { mutableStateOf(settings.danmakuBlockKeywords) }
    var danmakuAdvancedExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(activePanel) {
        if (activePanel != PlaybackDrawerPanel.DANMAKU) {
            danmakuAdvancedExpanded = false
        }
    }

    LaunchedEffect(settings) {
        sessionManager.updateSettings(settings)
    }

    LaunchedEffect(itemId, mediaSourceId, overrideAccountId) {
        sessionManager.start(
            itemId = itemId,
            startPositionMs = startPositionMs,
            settings = settings,
            coroutineScope = scope,
            preferredMediaSourceId = mediaSourceId,
            overrideAccountId = overrideAccountId
        )
    }

    // Activate Android SurfaceFlinger HDR color mode (API 26+) when playing HDR/DV on HDR-capable displays
    DisposableEffect(uiState.diagnostics.sourceHdrBadge, activity) {
        val win = activity?.window
        if (win != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val isHdrContent = uiState.diagnostics.sourceHdrBadge != "SDR" && uiState.diagnostics.sourceHdrBadge.isNotBlank()
            if (isHdrContent) {
                runCatching {
                    win.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_HDR
                }
            }
        }
        onDispose {
            if (win != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                runCatching {
                    win.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
                }
            }
        }
    }

    LaunchedEffect(uiState.videoFrameRate, settings.autoMatchRefreshRate, surfaceViewRef) {
        if (uiState.videoFrameRate > 1f) {
            matchedRefreshHz = refreshRateController.applyForVideoFrameRate(
                activity = activity,
                surface = surfaceViewRef?.holder?.surface,
                videoFps = uiState.videoFrameRate,
                enabled = settings.autoMatchRefreshRate
            )
        }
    }

    LaunchedEffect(seekFeedbackLabel, seekPreviewPosMs) {
        if (seekFeedbackLabel != null || seekPreviewPosMs != null) {
            delay(1800L)
            seekFeedbackLabel = null
            seekPreviewPosMs = null
        }
    }

    LaunchedEffect(uiState.playbackEnded) {
        if (uiState.playbackEnded) {
            if (settings.autoPlayNextEpisode && !nextEpisodeId.isNullOrBlank()) {
                onPlayNextEpisode(nextEpisodeId)
            } else {
                exitPlayback()
            }
        }
    }

    // Strict OSD auto-hide after configurable seconds when playing & panel closed
    LaunchedEffect(showControls, activePanel, uiState.isPlaying, lastInteractionMs, settings.osdAutoHideSec) {
        if (showControls && activePanel == null && uiState.isPlaying) {
            delay(settings.osdAutoHideSec.coerceIn(3, 15) * 1000L)
            showControls = false
            runCatching { rootFocus.requestFocus() }
        }
    }

    val osdPlayFocus = remember { FocusRequester() }
    val episodesBtnFocus = remember { FocusRequester() }
    val audioBtnFocus = remember { FocusRequester() }
    val subBtnFocus = remember { FocusRequester() }
    val danmakuBtnFocus = remember { FocusRequester() }
    val moreBtnFocus = remember { FocusRequester() }
    var lastOpenedPanel by remember { mutableStateOf<PlaybackDrawerPanel?>(null) }
    var primarySubExpanded by remember { mutableStateOf(false) }
    var secondarySubExpanded by remember { mutableStateOf(false) }
    val drawerInitialFocus = remember { FocusRequester() }
    val errorRetryFocus = remember { FocusRequester() }
    var subtitleViewRef by remember { mutableStateOf<SubtitleView?>(null) }
    val keyInterceptor = LocalPlaybackKeyInterceptor.current

    // v0.5.12 H7: Always-on BackHandler — Panel -> OSD -> Exit Playback
    BackHandler(enabled = true) {
        when {
            uiState.errorMessage != null -> exitPlayback()
            activePanel != null -> {
                activePanel = null
                lastInteractionMs = System.currentTimeMillis()
            }
            showControls -> {
                showControls = false
                runCatching { rootFocus.requestFocus() }
            }
            else -> exitPlayback()
        }
    }

    fun handlePlaybackKeyDown(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                when {
                    uiState.errorMessage != null -> {
                        exitPlayback()
                        true
                    }
                    activePanel != null -> {
                        activePanel = null
                        lastInteractionMs = System.currentTimeMillis()
                        true
                    }
                    showControls -> {
                        showControls = false
                        runCatching { rootFocus.requestFocus() }
                        true
                    }
                    else -> {
                        exitPlayback()
                        true
                    }
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!showControls && activePanel == null) {
                    val target = (uiState.positionMs - 10_000L).coerceAtLeast(0L)
                    sessionManager.seekBy(-10_000L)
                    seekFeedbackLabel = "⏪ -10秒 · ${formatDuration(target)} / ${formatDuration(uiState.durationMs)}"
                    seekPreviewPosMs = target
                    true
                } else {
                    lastInteractionMs = System.currentTimeMillis()
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!showControls && activePanel == null) {
                    val target = (uiState.positionMs + 10_000L).coerceAtMost(uiState.durationMs.coerceAtLeast(0L))
                    sessionManager.seekBy(10_000L)
                    seekFeedbackLabel = "⏩ +10秒 · ${formatDuration(target)} / ${formatDuration(uiState.durationMs)}"
                    seekPreviewPosMs = target
                    true
                } else {
                    lastInteractionMs = System.currentTimeMillis()
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                lastInteractionMs = System.currentTimeMillis()
                if (!showControls && activePanel == null) {
                    showControls = true
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                lastInteractionMs = System.currentTimeMillis()
                val wasPlaying = uiState.isPlaying
                sessionManager.togglePlayPause()
                if (wasPlaying) showControls = true
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!showControls && activePanel == null) {
                    lastInteractionMs = System.currentTimeMillis()
                    val wasPlaying = uiState.isPlaying
                    sessionManager.togglePlayPause()
                    if (wasPlaying) showControls = true
                    true
                } else {
                    lastInteractionMs = System.currentTimeMillis()
                    false
                }
            }
            KeyEvent.KEYCODE_MENU -> {
                lastInteractionMs = System.currentTimeMillis()
                activePanel = if (activePanel == null) PlaybackDrawerPanel.MORE else null
                true
            }
            else -> false
        }
    }

    val latestKeyDown by rememberUpdatedState(::handlePlaybackKeyDown)
    DisposableEffect(keyInterceptor) {
        keyInterceptor?.handler = { nativeEvent ->
            if (nativeEvent.action == KeyEvent.ACTION_DOWN) {
                latestKeyDown(nativeEvent.keyCode)
            } else false
        }
        onDispose {
            keyInterceptor?.handler = null
        }
    }

    LaunchedEffect(showControls, activePanel) {
        delay(50L)
        when {
            activePanel != null -> {
                lastOpenedPanel = activePanel
                if (activePanel == PlaybackDrawerPanel.SUBTITLES) {
                    primarySubExpanded = false
                    secondarySubExpanded = false
                }
                runCatching { drawerInitialFocus.requestFocus() }
            }
            showControls -> {
                val restoreTarget = when (lastOpenedPanel) {
                    PlaybackDrawerPanel.EPISODES -> episodesBtnFocus
                    PlaybackDrawerPanel.AUDIO -> audioBtnFocus
                    PlaybackDrawerPanel.SUBTITLES -> subBtnFocus
                    PlaybackDrawerPanel.DANMAKU -> danmakuBtnFocus
                    PlaybackDrawerPanel.MORE -> moreBtnFocus
                    null -> osdPlayFocus
                }
                lastOpenedPanel = null
                runCatching { restoreTarget.requestFocus() }
            }
            else -> runCatching { rootFocus.requestFocus() }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            keyInterceptor?.handler = null
            refreshRateController.restore(activity)
            sessionManager.release()
        }
    }

    val showInfoOverlay = when (settings.infoOverlayMode) {
        PlaybackInfoOverlayMode.OFF -> false
        PlaybackInfoOverlayMode.ALWAYS_ON -> true
        PlaybackInfoOverlayMode.AUTO_HIDE -> showControls || showSettingsPanel
    }

    val assHandler = sessionManager.getAssHandler()

    // Always force DarkFloxPalette inside the dark video playback overlay so Light Mode
    // never inverts selected/unselected chip highlights over video.
    CompositionLocalProvider(LocalFloxPalette provides DarkFloxPalette) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                handlePlaybackKeyDown(keyEvent.nativeKeyEvent.keyCode)
            }
    ) {
        // 1. Hardware Video SurfaceView (bound ONCE per player instance).
        // v0.5.15: real aspect handling from actual video resolution (was fixed
        // 1.33/0.88 fake scale). FIT: view matches video aspect. FILL: cover screen
        // by computed scale. ORIGINAL: video pixel size at 2px=1dp, capped to screen.
        val (videoW, videoH) = remember(uiState.diagnostics.resolution) {
            val parts = uiState.diagnostics.resolution.split("x")
            val w = parts.getOrNull(0)?.toIntOrNull() ?: 0
            val h = parts.getOrNull(1)?.toIntOrNull() ?: 0
            w to h
        }
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 16f / 9f
        val videoAspect = if (videoW > 0 && videoH > 0) videoW.toFloat() / videoH else screenAspect
        val videoScale = when (aspectMode) {
            VideoAspectMode.FIT -> 1.0f
            VideoAspectMode.FILL -> maxOf(screenAspect / videoAspect, videoAspect / screenAspect)
            VideoAspectMode.ORIGINAL -> 1.0f
        }
        val surfaceModifier = when (aspectMode) {
            VideoAspectMode.FIT -> Modifier.fillMaxSize().aspectRatio(videoAspect, matchHeightConstraintsFirst = screenAspect < videoAspect)
            VideoAspectMode.FILL -> Modifier.fillMaxSize()
            VideoAspectMode.ORIGINAL -> if (videoW > 0 && videoH > 0) {
                Modifier.size(
                    width = minOf(maxWidth, (videoW / 2).dp),
                    height = minOf(maxHeight, (videoH / 2).dp)
                )
            } else Modifier.fillMaxSize()
        }
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    surfaceViewRef = this
                }
            },
            modifier = surfaceModifier
                .align(androidx.compose.ui.Alignment.Center)
                .graphicsLayer {
                    scaleX = videoScale
                    scaleY = videoScale
                }
        )
        }
        DisposableEffect(uiState.playerInstanceId, surfaceViewRef) {
            val sv = surfaceViewRef
            val pInstance = sessionManager.getPlayer()
            if (sv != null && pInstance != null) {
                pInstance.setVideoSurfaceView(sv)
            }
            onDispose {
                if (sv != null) {
                    runCatching { pInstance?.clearVideoSurfaceView(sv) }
                }
            }
        }

        // 2. Native libass ASS/SSA Canvas Overlay (M68: keyed on assHandler to prevent episode subtitle bleed)
        if (assHandler != null) {
            key(assHandler) {
                AndroidView(
                    factory = { ctx ->
                        AssSubtitleView(ctx, assHandler).apply {
                            isFocusable = false
                            isFocusableInTouchMode = false
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 3. Media3 SubtitleView (SRT / VTT / PGS)
        AndroidView(
            factory = { ctx ->
                SubtitleView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    isFocusable = false
                    isFocusableInTouchMode = false
                    applySubtitleStyle(this, settings)
                    subtitleViewRef = this
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = (settings.subtitleBottomMarginPercent * 4).dp)
        )
        LaunchedEffect(settings.subtitleSizeSp, settings.subtitleColorHex, settings.subtitleEdgeStyle, subtitleViewRef) {
            subtitleViewRef?.let { applySubtitleStyle(it, settings) }
        }
        DisposableEffect(uiState.playerInstanceId, subtitleViewRef) {
            val subView = subtitleViewRef
            val pInstance = sessionManager.getPlayer()
            val listener = object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    subView?.setCues(cueGroup.cues)
                }
            }
            if (pInstance != null && subView != null) {
                subView.setCues(pInstance.currentCues.cues)
                pInstance.addListener(listener)
            }
            onDispose { pInstance?.removeListener(listener) }
        }

        // 4. Dual-Subtitle Secondary Track Overlay
        if (!uiState.secondarySubtitleText.isNullOrBlank()) {
            val subColor = runCatching { Color(android.graphics.Color.parseColor(settings.subtitleColorHex)) }
                .getOrDefault(Color.White)
            val secondaryFontSize = (settings.subtitleSizeSp - 2).coerceAtLeast(14).sp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 56.dp, vertical = (settings.subtitleBottomMarginPercent * 5 + 78).dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (settings.subtitleEdgeStyle == SubtitleEdgeStyle.SEMI_BG) {
                            Color.Black.copy(alpha = 0.62f)
                        } else Color.Transparent
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = uiState.secondarySubtitleText!!,
                    color = subColor.copy(alpha = 0.94f),
                    fontSize = secondaryFontSize,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.92f),
                            offset = Offset(1.5f, 1.5f),
                            blurRadius = 4f
                        )
                    )
                )
            }
        }

        // 5. Danmaku Canvas Overlay
        if (uiState.danmakuEnabled && uiState.danmakuComments.isNotEmpty()) {
            DanmakuOverlay(
                comments = uiState.danmakuComments,
                positionMs = uiState.positionMs,
                isPlaying = uiState.isPlaying,
                seekVersion = uiState.seekVersion,
                enabled = uiState.danmakuEnabled,
                densityLevel = settings.danmakuMaxLines.coerceIn(2, 16),
                speedMultiplier = settings.danmakuSpeed,
                alpha = settings.danmakuAlpha,
                fontSizeSp = settings.danmakuFontSizeSp,
                areaPercent = settings.danmakuAreaPercent,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 6. Single Bottom-Left Playback Info HUD (deleted duplicate Top-Right overlay per v0.5.3 #5)
        AnimatedVisibility(
            visible = showInfoOverlay && !showSettingsPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 36.dp, bottom = if (showControls) 162.dp else 28.dp)
        ) {
            BottomLeftPlaybackInfoHud(
                diagnostics = uiState.diagnostics,
                settings = settings
            )
        }

        // 7. Compact Seek Feedback Pill + Optional Trickplay Thumb
        AnimatedVisibility(
            visible = seekFeedbackLabel != null && !showControls && !showSettingsPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val thumbUrl = seekPreviewPosMs?.let { sessionManager.buildTrickplayThumbUrl(it) }
                if (!thumbUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = thumbUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        error = {},
                        modifier = Modifier
                            .width(208.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                        .background(FloxColors.SurfaceGlassStrong)
                        .border(1.dp, FloxColors.BorderSubtle, RoundedCornerShape(FloxTokens.RadiusPill))
                        .padding(horizontal = 20.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = seekFeedbackLabel.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 8. Skip Intro / Outro Floating Button
        uiState.activeSegment?.let { seg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 38.dp, bottom = if (showControls) 168.dp else 44.dp)
            ) {
                FloxButton(
                    text = if (seg.type == SegmentType.INTRO) "跳过片头 ⏭" else "跳过片尾 ⏭",
                    primary = true,
                    onClick = { sessionManager.skipActiveSegment() }
                )
            }
        }

        // 9. Loading Spinner
        if (uiState.isLoading && uiState.errorMessage == null) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 10. Structured Error Diagnostics Overlay (HTTP status, sanitized URL, route, decoder)
        LaunchedEffect(uiState.errorMessage) {
            if (uiState.errorMessage != null) {
                delay(60L)
                runCatching { errorRetryFocus.requestFocus() }
            }
        }
        if (!isExiting) uiState.errorMessage?.let { err ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(680.dp)
                    .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                    .background(Color(0xEE14171F))
                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(FloxTokens.RadiusLarge))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("播放诊断失败报告", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                Text(err, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.92f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FloxButton(
                        text = "重新加载",
                        primary = true,
                        modifier = Modifier.focusRequester(errorRetryFocus),
                        onClick = {
                            sessionManager.start(
                                itemId = itemId,
                                startPositionMs = uiState.positionMs.coerceAtLeast(startPositionMs),
                                settings = settings,
                                coroutineScope = scope,
                                preferredMediaSourceId = mediaSourceId,
                                overrideAccountId = overrideAccountId
                            )
                        }
                    )
                    FloxButton(text = "返回", onClick = { exitPlayback() })
                }
            }
        }

        val seasonEps = uiState.seasonEpisodes
        val currentEpIdx = seasonEps.indexOfFirst { it.id == itemId }
        val prevEpisode = if (currentEpIdx > 0) seasonEps[currentEpIdx - 1] else null
        val nextEpisode = if (currentEpIdx in 0 until seasonEps.lastIndex) seasonEps[currentEpIdx + 1] else null
        val seasonEpBadge = formatSeasonEpisodeBadge(uiState.seasonNumber, uiState.episodeNumber)
        val hasSeriesEpisodes = seasonEps.isNotEmpty() || !nextEpisodeId.isNullOrBlank() || seasonEpBadge != null

        fun switchToEpisode(ep: com.flox.tv.core.data.MediaItem) {
            val idx = seasonEps.indexOfFirst { it.id == ep.id }
            val followingId = if (idx in 0 until seasonEps.lastIndex) seasonEps[idx + 1].id else null
            val epBadge = formatSeasonEpisodeBadge(ep.seasonNumber ?: uiState.seasonNumber, ep.episodeNumber)
            val sName = ep.seriesName?.takeIf { it.isNotBlank() } ?: uiState.seriesName
            val fullTitle = listOfNotNull(sName, epBadge, ep.title.takeIf { it.isNotBlank() }).distinct().joinToString(" · ")
                .ifBlank { ep.displayTitle }
            val startPos = if (ep.played) 0L else ep.playbackPositionMs
            activePanel = null
            onSwitchEpisode(ep.id, fullTitle, startPos, followingId)
        }

        // DV Profile 5 non-DV device warning banner
        uiState.dvProfile5Warning?.let { warn ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp)
                    .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                    .background(Color(0xD93B2500))
                    .border(1.dp, FloxColors.RatingGold.copy(alpha = 0.7f), RoundedCornerShape(FloxTokens.RadiusPill))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Text(
                    text = warn,
                    style = MaterialTheme.typography.labelLarge,
                    color = FloxColors.RatingGold
                )
            }
        }


        // MITNC-1.0 v0.5.16: 手机播放手势（左半屏上下=亮度，右半屏上下=音量，
        // 横滑=进度，单击=显隐控制条，双击=播放/暂停）。TV 遥控不受影响。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var totalX = 0f
                    var totalY = 0f
                    var startX = 0f
                    detectDragGestures(
                        onDragStart = { offset -> totalX = 0f; totalY = 0f; startX = offset.x },
                        onDragEnd = {
                            if (kotlin.math.abs(totalX) > kotlin.math.abs(totalY) && kotlin.math.abs(totalX) > 60f) {
                                val deltaMs = (totalX / size.width * 120_000f).toLong()
                                sessionManager.seekBy(deltaMs)
                                seekFeedbackLabel = if (deltaMs >= 0) "快进 ${deltaMs / 1000} 秒" else "快退 ${-deltaMs / 1000} 秒"
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalX += dragAmount.x
                            totalY += dragAmount.y
                            if (kotlin.math.abs(totalY) > kotlin.math.abs(totalX)) {
                                val frac = -dragAmount.y / size.height
                                if (startX < size.width / 2f) {
                                    activity?.let { act ->
                                        val lp = act.window.attributes
                                        val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                        lp.screenBrightness = (cur + frac).coerceIn(0.01f, 1f)
                                        act.window.attributes = lp
                                        seekFeedbackLabel = "亮度 ${(lp.screenBrightness * 100).toInt()}%"
                                    }
                                } else {
                                    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
                                    am?.let {
                                        val max = it.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                                        val cur = it.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                                        val next = (cur + (frac * max * 2).toInt()).coerceIn(0, max)
                                        if (next != cur) it.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, next, 0)
                                        seekFeedbackLabel = "音量 ${(next * 100 / max.coerceAtLeast(1))}%"
                                    }
                                }
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { sessionManager.togglePlayPause() }
                    )
                }
        )

        // 11. Frosted OSD Overlay (Top Season/Episode Header + Right-Center Play/Pause + Bottom Bar)
        AnimatedVisibility(
            visible = showControls && !showSettingsPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top-Left Detailed Title & Season/Episode Info
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)))
                        .padding(horizontal = 36.dp, vertical = 22.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(0.75f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val headlineText = uiState.seriesName?.takeIf { it.isNotBlank() && seasonEpBadge != null } ?: title
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = headlineText,
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (seasonEpBadge != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                                        .background(accent.copy(alpha = 0.92f))
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = seasonEpBadge,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        val epNameDistinct = uiState.episodeTitle?.takeIf {
                            it.isNotBlank() && it != headlineText && seasonEpBadge != null
                        }
                        val subLine = buildList {
                            if (epNameDistinct != null) add(epNameDistinct)
                            if (uiState.activeServerName.isNotBlank()) add(uiState.activeServerName)
                            if (uiState.isDiscMainFeature) add("原盘主片")
                            matchedRefreshHz?.let { add("%.2fHz".format(it)) }
                        }.joinToString(" · ")
                        if (subLine.isNotBlank()) {
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Bottom Control Bar: Isolated progress section + non-overlapping transport & tools rows (H26, M6)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE080A0F))))
                        .padding(horizontal = 36.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PlaybackProgressBarSection(
                        sessionManager = sessionManager,
                        seasonEpBadge = seasonEpBadge,
                        playbackSpeed = uiState.playbackSpeed
                    )
                    // Row 1: Bottom-Center pure-icon transport controls (Prev | Play/Pause | Next)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasSeriesEpisodes) {
                                PlaybackIconButton(
                                    icon = Icons.Filled.SkipPrevious,
                                    contentDescription = "上一集",
                                    enabled = prevEpisode != null,
                                    onClick = {
                                        lastInteractionMs = System.currentTimeMillis()
                                        prevEpisode?.let { switchToEpisode(it) }
                                    }
                                )
                            }
                            PlaybackIconButton(
                                icon = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (uiState.isPlaying) "暂停" else "播放",
                                primary = true,
                                onClick = {
                                    lastInteractionMs = System.currentTimeMillis()
                                    sessionManager.togglePlayPause()
                                },
                                modifier = Modifier.focusRequester(osdPlayFocus)
                            )
                            if (hasSeriesEpisodes) {
                                PlaybackIconButton(
                                    icon = Icons.Filled.SkipNext,
                                    contentDescription = "下一集",
                                    enabled = nextEpisode != null || !nextEpisodeId.isNullOrBlank(),
                                    onClick = {
                                        lastInteractionMs = System.currentTimeMillis()
                                        if (nextEpisode != null) {
                                            switchToEpisode(nextEpisode)
                                        } else if (!nextEpisodeId.isNullOrBlank()) {
                                            onPlayNextEpisode(nextEpisodeId)
                                        }
                                    }
                                )
                            }
                        }
                    }
                    // Row 2: Bottom-Right compact short-label tools (zero overlap, strict left-to-right focus order)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (seasonEps.isNotEmpty()) {
                                FloxButton(
                                    text = "选集",
                                    onClick = {
                                        lastInteractionMs = System.currentTimeMillis()
                                        lastOpenedPanel = PlaybackDrawerPanel.EPISODES
                                        activePanel = PlaybackDrawerPanel.EPISODES
                                    },
                                    modifier = Modifier.focusRequester(episodesBtnFocus)
                                )
                            }
                            FloxButton(
                                text = "音轨",
                                onClick = {
                                    lastOpenedPanel = PlaybackDrawerPanel.AUDIO
                                    activePanel = PlaybackDrawerPanel.AUDIO
                                },
                                modifier = Modifier.focusRequester(audioBtnFocus)
                            )
                            FloxButton(
                                text = "字幕",
                                onClick = {
                                    lastOpenedPanel = PlaybackDrawerPanel.SUBTITLES
                                    activePanel = PlaybackDrawerPanel.SUBTITLES
                                },
                                modifier = Modifier.focusRequester(subBtnFocus)
                            )
                            FloxButton(
                                text = "弹幕",
                                onClick = {
                                    lastOpenedPanel = PlaybackDrawerPanel.DANMAKU
                                    activePanel = PlaybackDrawerPanel.DANMAKU
                                },
                                modifier = Modifier.focusRequester(danmakuBtnFocus)
                            )
                            FloxButton(
                                text = "更多",
                                onClick = {
                                    lastOpenedPanel = PlaybackDrawerPanel.MORE
                                    activePanel = PlaybackDrawerPanel.MORE
                                },
                                modifier = Modifier.focusRequester(moreBtnFocus)
                            )
                        }
                    }
                }
            }
        }

        // 12. Dedicated Single-Panel Playback Drawer (opens ONLY the clicked panel!)
        AnimatedVisibility(
            visible = activePanel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            val panel = activePanel ?: return@AnimatedVisibility
            ProvideStableFormScroll {
                val drawerShape = RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)
                val isEpisodesPanel = panel == PlaybackDrawerPanel.EPISODES
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(480.dp)
                        .clip(drawerShape)
                        .background(Color(0xF0161618))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), drawerShape)
                        .padding(24.dp)
                        .then(if (isEpisodesPanel) Modifier else Modifier.verticalScroll(key(panel) { rememberScrollState() })),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = panel.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        FloxChip(
                            text = "关闭",
                            onClick = { activePanel = null },
                            modifier = Modifier.focusRequester(drawerInitialFocus)
                        )
                    }

                    when (panel) {
                        PlaybackDrawerPanel.EPISODES -> {
                            val seasonTitleText = uiState.seasonNumber?.let { sn ->
                                if (sn == 0) "特别篇 · 共 ${seasonEps.size} 集" else "第${sn}季 · 共 ${seasonEps.size} 集"
                            } ?: "当前剧集 · 共 ${seasonEps.size} 集"
                            DrawerSectionTitle(seasonTitleText)
                            if (seasonEps.isEmpty()) {
                                Text("暂无可选剧集", style = MaterialTheme.typography.bodyMedium, color = FloxColors.TextMuted)
                            } else {
                                val epListState = rememberLazyListState(
                                    initialFirstVisibleItemIndex = currentEpIdx.coerceAtLeast(0)
                                )
                                LazyColumn(
                                    state = epListState,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) {
                                    itemsIndexed(seasonEps, key = { _, ep -> ep.id }) { idx, ep ->
                                        val isCurrent = ep.id == itemId
                                        val epNumText = ep.episodeNumber?.let { "第${it}集" } ?: "第${idx + 1}集"
                                        val durText = ep.runtimeMs.takeIf { it > 0L }?.let { " · ${it / 60_000L}m" }.orEmpty()
                                        val statusText = when {
                                            isCurrent -> " · 正在播放"
                                            ep.played -> " · 已看"
                                            else -> ""
                                        }
                                        val rowLabel = "$epNumText · ${ep.title}$durText$statusText"
                                        FloxChip(
                                            text = rowLabel,
                                            selected = isCurrent,
                                            onClick = {
                                                if (!isCurrent) {
                                                    switchToEpisode(ep)
                                                } else {
                                                    activePanel = null
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        PlaybackDrawerPanel.AUDIO -> {
                            DrawerSectionTitle("可选音轨")
                            if (uiState.audioTracks.isEmpty()) {
                                Text("暂无可选音轨", style = MaterialTheme.typography.bodyMedium, color = FloxColors.TextMuted)
                            } else {
                                uiState.audioTracks.forEach { track ->
                                    FloxChip(
                                        text = track.label,
                                        selected = track.isSelected,
                                        onClick = { sessionManager.selectAudioTrack(track) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        PlaybackDrawerPanel.SUBTITLES -> {
                            val activePrimaryName = if (uiState.subtitlesDisabled) {
                                "已关闭"
                            } else {
                                uiState.subtitleTracks.firstOrNull { it.isSelected }?.label ?: "默认"
                            }
                            DrawerSectionTitle("主字幕")
                            FloxChip(
                                text = "${if (primarySubExpanded) "▾ 收起" else "▸ 展开"} · $activePrimaryName（共 ${uiState.subtitleTracks.size} 条）",
                                selected = primarySubExpanded,
                                onClick = { primarySubExpanded = !primarySubExpanded },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (primarySubExpanded) {
                                FloxChip(
                                    text = "关闭主字幕",
                                    selected = uiState.subtitlesDisabled,
                                    onClick = {
                                        sessionManager.selectSubtitleTrack(null)
                                        primarySubExpanded = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                uiState.subtitleTracks.forEach { sub ->
                                    FloxChip(
                                        text = sub.label,
                                        selected = !uiState.subtitlesDisabled && sub.isSelected,
                                        onClick = {
                                            sessionManager.selectSubtitleTrack(sub)
                                            primarySubExpanded = false
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            val activeSecondaryName = uiState.secondarySubtitleOptions
                                .firstOrNull { it.streamIndex == uiState.activeSecondarySubtitleIndex }?.label ?: "已关闭"
                            DrawerSectionTitle("副字幕（双字幕）")
                            FloxChip(
                                text = "${if (secondarySubExpanded) "▾ 收起" else "▸ 展开"} · $activeSecondaryName（共 ${uiState.secondarySubtitleOptions.size} 条）",
                                selected = secondarySubExpanded,
                                onClick = { secondarySubExpanded = !secondarySubExpanded },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (secondarySubExpanded) {
                                FloxChip(
                                    text = "关闭副字幕",
                                    selected = uiState.activeSecondarySubtitleIndex == null,
                                    onClick = {
                                        sessionManager.selectSecondarySubtitle(null)
                                        secondarySubExpanded = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                uiState.secondarySubtitleOptions.forEach { sec ->
                                    FloxChip(
                                        text = sec.label,
                                        selected = uiState.activeSecondarySubtitleIndex == sec.streamIndex,
                                        onClick = {
                                            sessionManager.selectSecondarySubtitle(sec)
                                            secondarySubExpanded = false
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            DrawerSectionTitle("字幕字号")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(18 to "小", 22 to "标准", 26 to "偏大", 30 to "大", 34 to "超大").forEach { (sz, lbl) ->
                                    FloxChip(lbl, settings.subtitleSizeSp == sz, {
                                        scope.launch { settingsRepository.update { it.copy(subtitleSizeSp = sz) } }
                                    })
                                }
                            }

                            DrawerSectionTitle("主字幕延迟 · ${settings.primarySubtitleDelayMs}ms")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip("-500", false, { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = it.primarySubtitleDelayMs - 500L) } } })
                                FloxChip("-100", false, { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = it.primarySubtitleDelayMs - 100L) } } })
                                FloxChip("0", settings.primarySubtitleDelayMs == 0L, { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = 0L) } } })
                                FloxChip("+100", false, { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = it.primarySubtitleDelayMs + 100L) } } })
                                FloxChip("+500", false, { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = it.primarySubtitleDelayMs + 500L) } } })
                            }

                            DrawerSectionTitle("副字幕延迟 · ${settings.subtitleDelayMs}ms")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip("-500", false, { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = (it.subtitleDelayMs - 500L).coerceIn(-10_000L, 10_000L)) } } })
                                FloxChip("-100", false, { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = (it.subtitleDelayMs - 100L).coerceIn(-10_000L, 10_000L)) } } })
                                FloxChip("0", settings.subtitleDelayMs == 0L, { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = 0L) } } })
                                FloxChip("+100", false, { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = (it.subtitleDelayMs + 100L).coerceIn(-10_000L, 10_000L)) } } })
                                FloxChip("+500", false, { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = (it.subtitleDelayMs + 500L).coerceIn(-10_000L, 10_000L)) } } })
                            }

                            DrawerSectionTitle("描边样式")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SubtitleEdgeStyle.entries.forEach { style ->
                                    FloxChip(style.label, settings.subtitleEdgeStyle == style, {
                                        scope.launch { settingsRepository.update { it.copy(subtitleEdgeStyle = style) } }
                                    })
                                }
                            }
                        }

                        PlaybackDrawerPanel.DANMAKU -> {
                            // 1. 弹幕源（开关 + 用户配置的名称与地址）
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(uiState.danmakuStatus, style = MaterialTheme.typography.labelLarge, color = Color.White)
                                FloxChip(
                                    text = if (uiState.danmakuEnabled) "已开启" else "已关闭",
                                    selected = uiState.danmakuEnabled,
                                    onClick = { sessionManager.toggleDanmaku() }
                                )
                            }
                            uiState.danmakuMatchedTitle?.let {
                                Text("当前匹配：$it", style = MaterialTheme.typography.labelMedium, color = FloxColors.TextSecondary)
                            }

                            DrawerSectionTitle("弹幕源")
                            val normalizedActive = uiState.danmakuSourceUrl?.trim()?.trimEnd('/')
                            val configuredSources = settings.danmakuSourceItems.filter { it.enabled && it.url.isNotBlank() }
                            if (configuredSources.isNotEmpty()) {
                                configuredSources.forEach { srcItem ->
                                    val normalizedItem = srcItem.url.trim().trimEnd('/')
                                    val cleanUrl = normalizedItem.removePrefix("https://").removePrefix("http://")
                                    val label = if (srcItem.name.isNotBlank()) "${srcItem.name} · $cleanUrl" else cleanUrl
                                    FloxChip(
                                        text = label,
                                        selected = normalizedActive != null && normalizedActive.equals(normalizedItem, ignoreCase = true),
                                        onClick = { sessionManager.switchDanmakuSource(normalizedItem) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else if (settings.danmakuSources.isNotEmpty()) {
                                settings.danmakuSources.forEach { src ->
                                    val normalizedItem = src.trim().trimEnd('/')
                                    FloxChip(
                                        text = normalizedItem.removePrefix("https://").removePrefix("http://"),
                                        selected = normalizedActive != null && normalizedActive.equals(normalizedItem, ignoreCase = true),
                                        onClick = { sessionManager.switchDanmakuSource(normalizedItem) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else {
                                Text(
                                    text = "尚未配置启用的弹幕源，请在「设置 → 弹幕」中添加",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FloxColors.TextSecondary
                                )
                            }

                            // 2. 字体大小
                            DrawerSectionTitle("字体大小")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(16 to "极小", 20 to "标准", 24 to "大", 28 to "超大").forEach { (sz, lbl) ->
                                    FloxChip(lbl, settings.danmakuFontSizeSp == sz, {
                                        scope.launch { settingsRepository.update { it.copy(danmakuFontSizeSp = sz) } }
                                    })
                                }
                            }

                            // 3. 显示多少（同屏密度）
                            DrawerSectionTitle("显示多少")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(4 to "极简", 6 to "偏少", 8 to "适中", 12 to "丰富", 16 to "满屏").forEach { (lines, lbl) ->
                                    FloxChip(lbl, settings.danmakuMaxLines == lines, {
                                        scope.launch { settingsRepository.update { it.copy(danmakuMaxLines = lines) } }
                                    })
                                }
                            }

                            // 4. 透明度
                            DrawerSectionTitle("透明度")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0.5f to "淡雅", 0.75f to "半透明", 0.85f to "清晰", 1.0f to "不透明").forEach { (a, lbl) ->
                                    FloxChip(lbl, kotlin.math.abs(settings.danmakuAlpha - a) < 0.05f, {
                                        scope.launch { settingsRepository.update { it.copy(danmakuAlpha = a) } }
                                    })
                                }
                            }

                            // 默认折叠的高级设置（速度/显示区域/屏蔽词/手动搜索）
                            FloxChip(
                                text = if (danmakuAdvancedExpanded) "▾ 高级设置" else "▸ 高级设置",
                                selected = danmakuAdvancedExpanded,
                                onClick = { danmakuAdvancedExpanded = !danmakuAdvancedExpanded },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (danmakuAdvancedExpanded) {
                                DrawerSectionTitle("速度与显示区域")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0.8f to "慢速", 1.0f to "标准", 1.25f to "较快").forEach { (sp, lbl) ->
                                        FloxChip(lbl, kotlin.math.abs(settings.danmakuSpeed - sp) < 0.08f, {
                                            scope.launch { settingsRepository.update { it.copy(danmakuSpeed = sp) } }
                                        })
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(25 to "顶部", 45 to "上半屏", 65 to "大半屏", 80 to "全屏").forEach { (area, lbl) ->
                                        FloxChip(lbl, settings.danmakuAreaPercent == area, {
                                            scope.launch { settingsRepository.update { it.copy(danmakuAreaPercent = area) } }
                                        })
                                    }
                                }

                                DrawerSectionTitle("屏蔽关键词（支持扫码输入）")
                                FloxTextFieldWithQr(
                                    value = blockKeywordsDraft,
                                    onValueChange = { blockKeywordsDraft = it },
                                    label = "屏蔽词（逗号分隔）",
                                    onQrValueSubmitted = { text ->
                                        scope.launch { settingsRepository.update { it.copy(danmakuBlockKeywords = text.trim()) } }
                                    }
                                )
                                FloxButton(
                                    text = "应用屏蔽词",
                                    onClick = { scope.launch { settingsRepository.update { it.copy(danmakuBlockKeywords = blockKeywordsDraft.trim()) } } }
                                )

                                DrawerSectionTitle("播放内弹幕搜索与手动纠偏")
                                FloxTextFieldWithQr(
                                    value = danmakuKeyword,
                                    onValueChange = { danmakuKeyword = it },
                                    label = "剧名关键词"
                                )
                                FloxTextFieldWithQr(
                                    value = danmakuEpisodeQuery,
                                    onValueChange = { danmakuEpisodeQuery = it },
                                    label = "集数（可选）"
                                )
                                FloxButton(
                                    text = if (danmakuSearching) "搜索中..." else "搜索弹幕分集",
                                    primary = true,
                                    enabled = !danmakuSearching && danmakuKeyword.isNotBlank(),
                                    onClick = {
                                        danmakuSearching = true
                                        scope.launch {
                                            danmakuSearchResults = sessionManager.searchDanmakuEpisodes(
                                                danmakuKeyword.trim(),
                                                danmakuEpisodeQuery.trim().ifBlank { null }
                                            )
                                            danmakuSearching = false
                                        }
                                    }
                                )
                                danmakuSearchResults.take(8).forEach { opt ->
                                    FloxChip(
                                        text = "${opt.animeTitle} · ${opt.episodeTitle}",
                                        onClick = { sessionManager.bindDanmakuEpisode(opt) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        PlaybackDrawerPanel.MORE -> {
                            DrawerSectionTitle("倍速 · ${uiState.playbackSpeed}x")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                    FloxChip("${spd}x", kotlin.math.abs(uiState.playbackSpeed - spd) < 0.02f, {
                                        sessionManager.setPlaybackSpeed(spd)
                                    })
                                }
                            }

                            DrawerSectionTitle("画面比例 · ${aspectMode.label}")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VideoAspectMode.entries.forEach { m ->
                                    FloxChip(m.label, aspectMode == m, { aspectMode = m })
                                }
                            }

                            DrawerSectionTitle("片头片尾跳过")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip(
                                    text = if (settings.autoSkipIntro) "自动跳片头: 开" else "自动跳片头: 关",
                                    selected = settings.autoSkipIntro,
                                    onClick = { scope.launch { settingsRepository.update { it.copy(autoSkipIntro = !it.autoSkipIntro) } } }
                                )
                                FloxChip(
                                    text = if (settings.autoSkipOutro) "自动跳片尾: 开" else "自动跳片尾: 关",
                                    selected = settings.autoSkipOutro,
                                    onClick = { scope.launch { settingsRepository.update { it.copy(autoSkipOutro = !it.autoSkipOutro) } } }
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip("标片头起", false, { sessionManager.markManualSegment(SegmentType.INTRO, true) })
                                FloxChip("标片头止", false, { sessionManager.markManualSegment(SegmentType.INTRO, false) })
                                FloxChip("标片尾起", false, { sessionManager.markManualSegment(SegmentType.OUTRO, true) })
                                FloxChip("标片尾止", false, { sessionManager.markManualSegment(SegmentType.OUTRO, false) })
                            }

                            DrawerSectionTitle("刷新率与信息浮层")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FloxChip(
                                    text = if (settings.autoMatchRefreshRate) "刷新率匹配: 开" else "刷新率匹配: 关",
                                    selected = settings.autoMatchRefreshRate,
                                    onClick = { scope.launch { settingsRepository.update { it.copy(autoMatchRefreshRate = !it.autoMatchRefreshRate) } } }
                                )
                                PlaybackInfoOverlayMode.entries.forEach { mode ->
                                    FloxChip(mode.label, settings.infoOverlayMode == mode, {
                                        scope.launch { settingsRepository.update { it.copy(infoOverlayMode = mode) } }
                                    })
                                }
                            }

                            DrawerSectionTitle("杜比视界与解码策略")
                            DvProfile7Policy.entries.forEach { p ->
                                FloxChip(
                                    text = p.label,
                                    selected = settings.dvProfile7Policy == p,
                                    onClick = { scope.launch { settingsRepository.update { it.copy(dvProfile7Policy = p) } } },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HdrToSdrMode.entries.forEach { m ->
                                    FloxChip(m.label, settings.hdrToSdrMode == m, {
                                        scope.launch { settingsRepository.update { it.copy(hdrToSdrMode = m) } }
                                    })
                                }
                            }

                            DrawerSectionTitle("播放诊断信息")
                            DiagnosticsCard(uiState.diagnostics)
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun BottomLeftPlaybackInfoHud(
    diagnostics: PlaybackDiagnostics,
    settings: UserSettings
) {
    val items = buildList {
        if (settings.infoShowDecoder) add(diagnostics.decoderModeLabel)
        if (settings.infoShowCodec && diagnostics.videoCodec != "-") add(diagnostics.videoCodec.uppercase())
        if (settings.infoShowHdrType) add(diagnostics.sourceHdrBadge)
        if (settings.infoShowResolution && diagnostics.resolution != "-") add(diagnostics.resolution)
        if (settings.infoShowFps && diagnostics.fps != "-") add(diagnostics.fps)
        if (settings.infoShowBitrate && diagnostics.bitrateMbps != "-") add(diagnostics.bitrateMbps)
        if (settings.infoShowNetworkSpeed) add("↓ ${diagnostics.networkSpeedLabel}")
    }
    if (items.isEmpty()) return

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(FloxTokens.RadiusPill))
            .background(Color(0xC20A0C10))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(FloxTokens.RadiusPill))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        items.forEachIndexed { idx, text ->
            if (idx > 0) {
                Text("·", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.45f))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun hdrBadgeColor(badge: String): Color = when {
    badge.contains("杜比") -> FloxColors.BadgeDv
    badge.contains("HDR") || badge.contains("HLG") -> FloxColors.BadgeHdr
    else -> FloxColors.TextSecondary
}

@Composable
private fun DrawerSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = Color.White,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun DiagnosticsCard(d: PlaybackDiagnostics) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
            .background(Color.Black.copy(alpha = 0.48f))
            .border(1.dp, FloxColors.BorderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("播放模式：${d.playMethod}（${d.engineName}）", style = MaterialTheme.typography.labelMedium, color = Color.White)
        if (d.startupDurationMs > 0L) {
            Text("首帧起播耗时：${d.startupDurationMs} ms", style = MaterialTheme.typography.labelMedium, color = FloxColors.WatchedGreen)
        }
        Text("原片杜比/HDR：${d.sourceHdrBadge} → 实际路径：${d.activeHdrPath}", style = MaterialTheme.typography.labelMedium, color = Color.White)
        Text("解码器：${d.decoderModeLabel}（${d.activeDecoderName}）", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
        if (d.dvPipelineStats.isNotBlank()) {
            Text("杜比管线：${d.dvPipelineStats}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
        }
        if (d.lastSanitizedUrl != "-") {
            val httpStr = d.lastHttpStatusCode?.let { "HTTP $it · " }.orEmpty()
            Text("流地址：${httpStr}${d.lastSanitizedUrl}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.72f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("设备能力：${d.deviceCapsSummary}", style = MaterialTheme.typography.labelSmall, color = FloxColors.TextSecondary)
        Text("视频：${d.videoCodec} · ${d.resolution} · ${d.fps} · ${d.bitrateMbps}", style = MaterialTheme.typography.labelSmall, color = FloxColors.TextSecondary)
        Text("音频：${d.audioInfo} · 缓冲：${d.bufferedSec}s · 网速：${d.networkSpeedLabel}", style = MaterialTheme.typography.labelSmall, color = FloxColors.TextSecondary)
        if (d.decisionReason.isNotBlank()) {
            Text("决策：${d.decisionReason}", style = MaterialTheme.typography.labelSmall, color = FloxColors.TextMuted)
        }
        if (d.fallbackHistory.isNotEmpty()) {
            Text("降级记录：${d.fallbackHistory.joinToString(" → ")}", style = MaterialTheme.typography.labelSmall, color = FloxColors.RatingGold)
        }
    }
}

@OptIn(UnstableApi::class)
private fun applySubtitleStyle(view: SubtitleView, settings: UserSettings) {
    val textColor = runCatching { android.graphics.Color.parseColor(settings.subtitleColorHex) }
        .getOrDefault(android.graphics.Color.WHITE)
    val edgeType = when (settings.subtitleEdgeStyle) {
        SubtitleEdgeStyle.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        SubtitleEdgeStyle.DROP_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        SubtitleEdgeStyle.SEMI_BG, SubtitleEdgeStyle.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
    }
    val bgColor = if (settings.subtitleEdgeStyle == SubtitleEdgeStyle.SEMI_BG) {
        android.graphics.Color.argb(155, 0, 0, 0)
    } else android.graphics.Color.TRANSPARENT

    view.setStyle(
        CaptionStyleCompat(
            textColor,
            bgColor,
            android.graphics.Color.TRANSPARENT,
            edgeType,
            android.graphics.Color.BLACK,
            Typeface.SANS_SERIF
        )
    )
    view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, settings.subtitleSizeSp.toFloat())
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

internal fun formatSeasonEpisodeBadge(seasonNumber: Int?, episodeNumber: Int?): String? {
    val sPart = when {
        seasonNumber == null -> null
        seasonNumber == 0 -> "特别篇"
        seasonNumber > 0 -> "第${seasonNumber}季"
        else -> null
    }
    val ePart = episodeNumber?.takeIf { it > 0 }?.let { "第${it}集" }
    val combined = listOfNotNull(sPart, ePart).joinToString(" ")
    return combined.ifBlank { null }
}


@Composable
private fun PlaybackIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true
) {
    val accent = LocalAccentColor.current
    val buttonSize = if (primary) 56.dp else 48.dp
    val iconSize = if (primary) 32.dp else 26.dp
    val bgColor = when {
        !enabled -> Color.White.copy(alpha = 0.08f)
        primary -> accent.copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val focusedBg = when {
        !enabled -> Color.White.copy(alpha = 0.12f)
        primary -> accent
        else -> Color.White.copy(alpha = 0.28f)
    }
    val tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)
    FloxClickableSurface(
        onClick = { if (enabled) onClick() },
        modifier = modifier
            .size(buttonSize)
            .focusProperties { canFocus = enabled },
        shape = CircleShape,
        containerColor = bgColor,
        focusedContainerColor = focusedBg,
        focusedScale = 1.12f
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}


@Composable
private fun PlaybackProgressBarSection(
    sessionManager: PlaybackSessionManager,
    seasonEpBadge: String?,
    playbackSpeed: Float
) {
    val progressSnap by sessionManager.progressState.collectAsState()
    val progress = if (progressSnap.durationMs > 0L) {
        (progressSnap.positionMs.toFloat() / progressSnap.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        color = Color.White,
        trackColor = Color.White.copy(alpha = 0.22f)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val leftPill = buildList {
            add(formatDuration(progressSnap.positionMs))
            seasonEpBadge?.let { add(it) }
            if (kotlin.math.abs(playbackSpeed - 1.0f) >= 0.05f) {
                add("${playbackSpeed}x")
            }
        }.joinToString(" · ")
        Text(leftPill, style = MaterialTheme.typography.labelLarge, color = Color.White)
        Text(formatDuration(progressSnap.durationMs), style = MaterialTheme.typography.labelLarge, color = FloxColors.TextSecondary)
    }
}
