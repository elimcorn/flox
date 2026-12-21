package com.flox.tv.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.flox.tv.core.auth.AuthRepository
import com.flox.tv.core.data.AppThemeMode
import com.flox.tv.core.data.AppUpdateInfo
import com.flox.tv.core.data.AppUpdateManager
import com.flox.tv.core.data.BackupRestoreManager
import com.flox.tv.core.data.BufferPreset
import com.flox.tv.core.data.DanmakuSourceItem
import com.flox.tv.core.data.DecodeMode
import com.flox.tv.core.data.encodeDanmakuSources
import com.flox.tv.core.data.DvProfile7Policy
import com.flox.tv.core.data.EmbyRepository
import com.flox.tv.core.data.HdrToSdrMode
import com.flox.tv.core.data.HomeSectionConfig
import com.flox.tv.core.data.PlaybackInfoOverlayMode
import com.flox.tv.core.data.SettingsRepository
import com.flox.tv.core.data.SubtitleEdgeStyle
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxChip
import com.flox.tv.core.ui.FloxClickableSurface
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTextFieldWithQr
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.core.ui.LocalFloxPalette
import com.flox.tv.core.ui.OverscanBox
import com.flox.tv.core.ui.isPhoneLayout
import com.flox.tv.core.ui.ProvideStableFormScroll
import com.flox.tv.core.ui.generateQrCodeBitmap
import kotlinx.coroutines.launch

/**
 * v0.5.3 Settings categories (Account & Routes moved to 媒体库 Server Manager).
 */
enum class SettingsCategory(val title: String, val icon: ImageVector, val badgeColor: Color) {
    APPEARANCE("外观与画面校准", Icons.Default.Palette, Color(0xFFAF52DE)),
    PLAYBACK("播放与杜比视界", Icons.Default.PlayCircle, Color(0xFFFF9F0A)),
    DANMAKU("弹幕", Icons.Default.Comment, Color(0xFF30D158)),
    SUBTITLE("字幕", Icons.Default.Subtitles, Color(0xFF5AC8FA)),
    CACHE_BACKUP("缓存与备份", Icons.Default.Storage, Color(0xFF64D2FF)),
    EXTERNAL_SOURCES("外部数据源", Icons.Default.CloudDownload, Color(0xFFFF375F)),
    ABOUT("关于与更新", Icons.Default.Info, Color(0xFF8E8E93))
}

@Composable
fun SettingsScreen(
    authRepository: AuthRepository,
    embyRepository: EmbyRepository,
    settingsRepository: SettingsRepository,
    backupRestoreManager: BackupRestoreManager,
    appUpdateManager: AppUpdateManager,
    currentVersionCode: Int,
    crashLogSummary: String? = null,
    onExportCrashLogs: () -> String = { "" },
    onSyncTvChannel: () -> Unit = {},
    onOpenWhoIsWatching: () -> Unit = {},
    onOpenAppearance: (String) -> Unit = {},
    onOpenRoutes: () -> Unit = {},
    onLoggedOut: () -> Unit = {},
    onBack: () -> Unit
) {
    val settings by settingsRepository.settings.collectAsState(initial = UserSettings())
    val logoutScope = rememberCoroutineScope()
    CinemaBackground {
        OverscanBox(overscanPercent = settings.overscanPercent) {
            SettingsContent(
                embyRepository = embyRepository,
                settingsRepository = settingsRepository,
                backupRestoreManager = backupRestoreManager,
                appUpdateManager = appUpdateManager,
                currentVersionCode = currentVersionCode,
                crashLogSummary = crashLogSummary,
                onExportCrashLogs = onExportCrashLogs,
                onSyncTvChannel = onSyncTvChannel,
                onOpenWhoIsWatching = onOpenWhoIsWatching,
                onOpenRoutes = onOpenRoutes,
                onLoggedOut = {
                    // v0.5.15: really clear session before navigating (was a no-op).
                    logoutScope.launch {
                        runCatching { authRepository.logout() }
                        onLoggedOut()
                    }
                },
                embeddedInTopNav = false,
                onBack = onBack
            )
        }
    }
}

/**
 * Embeddable SenPlayer-style centered narrow Settings panel (maxWidth = 760dp).
 * Used BOTH inline inside the top-nav「设置」tab and in standalone Route.Settings.
 * Enforces strict step-by-step BackHandler: Calibration -> L2 -> L1 -> onBack.
 */
@Composable
fun SettingsContent(
    embyRepository: EmbyRepository,
    settingsRepository: SettingsRepository,
    backupRestoreManager: BackupRestoreManager,
    appUpdateManager: AppUpdateManager,
    currentVersionCode: Int,
    crashLogSummary: String? = null,
    onExportCrashLogs: () -> String = { "" },
    onSyncTvChannel: () -> Unit = {},
    onOpenWhoIsWatching: (() -> Unit)? = null,
    onOpenRoutes: (() -> Unit)? = null,
    onLoggedOut: (() -> Unit)? = null,
    embeddedInTopNav: Boolean = true,
    onSubPageActiveChanged: (Boolean) -> Unit = {},
    onBack: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    val settings by settingsRepository.settings.collectAsState(initial = UserSettings())
    var homeSections by remember { mutableStateOf<List<HomeSectionConfig>>(emptyList()) }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = selectedCategoryName?.let { name ->
        SettingsCategory.entries.firstOrNull { it.name == name }
    }
    var lastOpenedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var showCalibrationOverlay by rememberSaveable { mutableStateOf(false) }
    val l2BackFocus = remember { FocusRequester() }
    val l1FocusMap = remember { SettingsCategory.entries.associateWith { FocusRequester() } }

    fun openCategory(cat: SettingsCategory) {
        // Notify parent SYNCHRONOUSLY before unmounting L1 so TopNavBar unmounts in the same frame
        // and cannot catch fallback focus and flash back to Home.
        onSubPageActiveChanged(true)
        lastOpenedCategoryName = cat.name
        selectedCategoryName = cat.name
    }

    fun closeToCategoryList() {
        selectedCategoryName = null
        onSubPageActiveChanged(false)
    }

    LaunchedEffect(selectedCategory, showCalibrationOverlay) {
        onSubPageActiveChanged(selectedCategory != null || showCalibrationOverlay)
        if (!showCalibrationOverlay) {
            if (selectedCategory != null) {
                runCatching { l2BackFocus.requestFocus() }
            } else {
                val restoreCat = lastOpenedCategoryName?.let { n ->
                    SettingsCategory.entries.firstOrNull { it.name == n }
                }
                if (restoreCat != null) {
                    runCatching { l1FocusMap[restoreCat]?.requestFocus() }
                }
            }
        }
    }

    // Drafts for editable text fields (zero hardcoded keys)
    var danmakuEditingId by remember { mutableStateOf<String?>(null) }
    var danmakuNewName by remember { mutableStateOf("") }
    var danmakuNewUrl by remember { mutableStateOf("") }
    var danmakuBlockDraft by remember(settings.danmakuBlockKeywords) { mutableStateOf(settings.danmakuBlockKeywords) }
    var danmakuSavedHint by remember { mutableStateOf<String?>(null) }

    var omdbUrlDraft by remember(settings.omdbApiUrl) { mutableStateOf(settings.omdbApiUrl) }
    var omdbKeyDraft by remember(settings.omdbApiKey) { mutableStateOf(settings.omdbApiKey) }
    var doubanUrlDraft by remember(settings.doubanApiUrl) { mutableStateOf(settings.doubanApiUrl) }
    var doubanKeyDraft by remember(settings.doubanApiKey) { mutableStateOf(settings.doubanApiKey) }
    var tmdbUrlDraft by remember(settings.tmdbApiUrl) { mutableStateOf(settings.tmdbApiUrl) }
    var tmdbKeyDraft by remember(settings.tmdbApiKey) { mutableStateOf(settings.tmdbApiKey) }
    var chartUrlDraft by remember(settings.chartSourceUrl) { mutableStateOf(settings.chartSourceUrl) }
    var chartKeyDraft by remember(settings.chartSourceApiKey) { mutableStateOf(settings.chartSourceApiKey) }
    var trailerUrlDraft by remember(settings.trailerApiUrl) { mutableStateOf(settings.trailerApiUrl) }
    var seekrKeyDraft by remember(settings.seekrApiKey) { mutableStateOf(settings.seekrApiKey) }
    var extSavedHint by remember { mutableStateOf<String?>(null) }

    var updateFeedDraft by remember(settings.updateFeedUrl) { mutableStateOf(settings.updateFeedUrl) }
    var updateCheckStatus by remember { mutableStateOf<String?>(null) }
    var foundUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupLanUrl by remember { mutableStateOf<String?>(null) }
    var pendingRestoreJson by remember { mutableStateOf<String?>(null) }
    var crashExportMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        homeSections = embyRepository.getHomeSectionConfigs()
    }

    DisposableEffect(Unit) {
        onDispose { backupRestoreManager.stopLanPortal() }
    }

    // Strict step-by-step BackHandler: Calibration -> L2 -> L1 (NEVER jumps directly to Home from L2!)
    BackHandler(enabled = showCalibrationOverlay) {
        showCalibrationOverlay = false
    }
    BackHandler(enabled = !showCalibrationOverlay && selectedCategory != null) {
        closeToCategoryList()
    }

    if (showCalibrationOverlay) {
        ScreenCalibrationScreen(
            settings = settings,
            onUpdate = { transform -> scope.launch { settingsRepository.update(transform) } },
            onClose = { showCalibrationOverlay = false }
        )
        return
    }


    ProvideStableFormScroll {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .fillMaxSize()
            ) {
                // Header row (in embedded mode, only show back button when inside L2!)
                if (!embeddedInTopNav || selectedCategory != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp)
                    ) {
                        FloxButton(
                            text = if (selectedCategory != null) "返回分类" else "返回",
                            onClick = {
                                if (selectedCategory != null) closeToCategoryList() else onBack()
                            },
                            modifier = Modifier.focusRequester(l2BackFocus)
                        )
                        Text(
                            text = selectedCategory?.title ?: "设置",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (selectedCategory == null) {
                    // Level 1: SenPlayer-style centered narrow grouped category list
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SettingsCategory.entries.forEach { cat ->
                            FloxClickableSurface(
                                onClick = { openCategory(cat) },
                                shape = RoundedCornerShape(FloxTokens.RadiusMedium),
                                containerColor = palette.surface,
                                focusedContainerColor = palette.focusedBg,
                                contentColor = palette.textPrimary,
                                focusedContentColor = palette.focusedText,
                                borderColor = palette.borderSubtle,
                                focusedBorderColor = palette.borderFocus,
                                focusedScale = 1.015f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(l1FocusMap.getValue(cat))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = if (isPhoneLayout()) 16.dp else 22.dp, vertical = if (isPhoneLayout()) 14.dp else 18.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(cat.badgeColor),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(cat.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                                        }
                                        Text(cat.title, style = MaterialTheme.typography.titleLarge)
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(24.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                } else {
                    // Level 2: Clean SenPlayer narrow grouped settings with right-aligned < value > steppers
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when (selectedCategory!!) {
                            SettingsCategory.APPEARANCE -> {
                                SettingCycleStepperRow(
                                    label = "外观主题模式",
                                    options = AppThemeMode.entries.map { it to it.label },
                                    current = settings.themeMode,
                                    onSelect = { mode -> scope.launch { settingsRepository.update { it.copy(themeMode = mode) } } }
                                )
                                SettingCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("投影仪 / 电视画面校准（${settings.uiScalePercent}%）", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        FloxButton(text = "打开校准框", primary = true, onClick = { onSubPageActiveChanged(true); showCalibrationOverlay = true })
                                    }
                                }
                                SettingToggleRow(
                                    label = "启动时选择观看者",
                                    checked = settings.showWhoIsWatchingOnLaunch,
                                    onToggle = { scope.launch { settingsRepository.update { it.copy(showWhoIsWatchingOnLaunch = !it.showWhoIsWatchingOnLaunch) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "首页轮播自动切换",
                                    options = listOf(0 to "关闭", 5 to "5 秒", 7 to "7 秒", 10 to "10 秒", 15 to "15 秒"),
                                    current = settings.heroCarouselIntervalSec,
                                    onSelect = { sec -> scope.launch { settingsRepository.update { it.copy(heroCarouselIntervalSec = sec) } } }
                                )
                                SettingCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("首页栏目显示与排序", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        homeSections.forEachIndexed { index, sec ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(sec.title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    FloxChip(
                                                        text = if (sec.enabled) "显示" else "隐藏",
                                                        selected = sec.enabled,
                                                        onClick = {
                                                            val updated = homeSections.map {
                                                                if (it.sectionId == sec.sectionId) it.copy(enabled = !it.enabled) else it
                                                            }
                                                            homeSections = updated
                                                            scope.launch { embyRepository.saveHomeSectionConfigs(updated) }
                                                        }
                                                    )
                                                    if (index > 0) {
                                                        FloxChip(text = "上移", onClick = {
                                                            val m = homeSections.toMutableList()
                                                            val tmp = m[index - 1]
                                                            m[index - 1] = m[index].copy(sortOrder = index - 1)
                                                            m[index] = tmp.copy(sortOrder = index)
                                                            homeSections = m
                                                            scope.launch { embyRepository.saveHomeSectionConfigs(m) }
                                                        })
                                                    }
                                                    if (index < homeSections.lastIndex) {
                                                        FloxChip(text = "下移", onClick = {
                                                            val m = homeSections.toMutableList()
                                                            val tmp = m[index + 1]
                                                            m[index + 1] = m[index].copy(sortOrder = index + 1)
                                                            m[index] = tmp.copy(sortOrder = index)
                                                            homeSections = m
                                                            scope.launch { embyRepository.saveHomeSectionConfigs(m) }
                                                        })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            SettingsCategory.PLAYBACK -> {
                                SettingCycleStepperRow(
                                    label = "默认解码方式",
                                    options = DecodeMode.entries.map { it to it.label },
                                    current = settings.decodeMode,
                                    onSelect = { m -> scope.launch { settingsRepository.update { it.copy(decodeMode = m) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "杜比视界 Profile 7 策略",
                                    options = DvProfile7Policy.entries.map { it to it.label },
                                    current = settings.dvProfile7Policy,
                                    onSelect = { p -> scope.launch { settingsRepository.update { it.copy(dvProfile7Policy = p) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "HDR → SDR 色调映射",
                                    options = HdrToSdrMode.entries.map { it to it.label },
                                    current = settings.hdrToSdrMode,
                                    onSelect = { m -> scope.launch { settingsRepository.update { it.copy(hdrToSdrMode = m) } } }
                                )
                                SettingToggleRow(
                                    label = "允许服务端转码兜底",
                                    checked = settings.allowServerTranscodeFallback,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(allowServerTranscodeFallback = !it.allowServerTranscodeFallback) } }
                                    }
                                )
                                SettingCycleStepperRow(
                                    label = "缓冲档位",
                                    options = BufferPreset.entries.map { it to it.label },
                                    current = settings.bufferPreset,
                                    onSelect = { p -> scope.launch { settingsRepository.update { it.copy(bufferPreset = p) } } }
                                )
                                SettingToggleRow(
                                    label = "刷新率自动匹配",
                                    checked = settings.autoMatchRefreshRate,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(autoMatchRefreshRate = !it.autoMatchRefreshRate) } }
                                    }
                                )
                                SettingToggleRow(
                                    label = "自动连播下一集",
                                    checked = settings.autoPlayNextEpisode,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(autoPlayNextEpisode = !it.autoPlayNextEpisode) } }
                                    }
                                )
                                SettingToggleRow(
                                    label = "自动跳过片头",
                                    checked = settings.autoSkipIntro,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(autoSkipIntro = !it.autoSkipIntro) } }
                                    }
                                )
                                SettingToggleRow(
                                    label = "自动跳过片尾",
                                    checked = settings.autoSkipOutro,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(autoSkipOutro = !it.autoSkipOutro) } }
                                    }
                                )
                                SettingCycleStepperRow(
                                    label = "OSD 自动隐藏时间",
                                    options = listOf(3, 5, 8, 10, 15).map { it to "${it} 秒" },
                                    current = settings.osdAutoHideSec,
                                    onSelect = { sec -> scope.launch { settingsRepository.update { it.copy(osdAutoHideSec = sec) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "右上角播放信息浮层",
                                    options = PlaybackInfoOverlayMode.entries.map { it to it.label },
                                    current = settings.infoOverlayMode,
                                    onSelect = { m -> scope.launch { settingsRepository.update { it.copy(infoOverlayMode = m) } } }
                                )
                                // MITNC-1.0 v0.5.16: Flow-aligned playback settings
                                SettingCycleStepperRow(
                                    label = "杜比/HDR 优先序",
                                    options = listOf(
                                        "DOLBY_VISION" to "Dolby Vision 优先",
                                        "HDR" to "HDR 优先",
                                        "HDR10_BASE" to "HDR10 基础层",
                                        "SDR" to "SDR 优先"
                                    ),
                                    current = settings.hdrPreference,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(hdrPreference = v) } } }
                                )
                                SettingToggleRow(
                                    label = "STRM 直连播放",
                                    checked = settings.strmDirectPlayback,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(strmDirectPlayback = !it.strmDirectPlayback) } }
                                    }
                                )
                                SettingToggleRow(
                                    label = "优先 FFmpeg 音频解码",
                                    checked = settings.preferFfmpegAudio,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(preferFfmpegAudio = !it.preferFfmpegAudio) } }
                                    }
                                )
                                SettingToggleRow(
                                    label = "音频直通 (AC3/EAC3/DTS/TrueHD)",
                                    checked = settings.audioPassthroughEnabled,
                                    onToggle = {
                                        scope.launch { settingsRepository.update { it.copy(audioPassthroughEnabled = !it.audioPassthroughEnabled) } }
                                    }
                                )
                                // MITNC-1.0 v0.5.16: 写死项补 UI
                                SettingToggleRow(label = "直通 AC3", checked = settings.passthroughAc3, onToggle = { scope.launch { settingsRepository.update { it.copy(passthroughAc3 = !it.passthroughAc3) } } })
                                SettingToggleRow(label = "直通 EAC3", checked = settings.passthroughEac3, onToggle = { scope.launch { settingsRepository.update { it.copy(passthroughEac3 = !it.passthroughEac3) } } })
                                SettingToggleRow(label = "直通 DTS", checked = settings.passthroughDts, onToggle = { scope.launch { settingsRepository.update { it.copy(passthroughDts = !it.passthroughDts) } } })
                                SettingToggleRow(label = "直通 TrueHD", checked = settings.passthroughTrueHd, onToggle = { scope.launch { settingsRepository.update { it.copy(passthroughTrueHd = !it.passthroughTrueHd) } } })
                                SettingCycleStepperRow(
                                    label = "首选音频语言",
                                    options = listOf("chi" to "中文", "eng" to "英语", "jpn" to "日语", "kor" to "韩语", "" to "不指定"),
                                    current = settings.preferredAudioLang,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(preferredAudioLang = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "首选字幕语言",
                                    options = listOf("chi" to "中文", "eng" to "英语", "jpn" to "日语", "kor" to "韩语", "" to "不指定"),
                                    current = settings.preferredSubtitleLang,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(preferredSubtitleLang = v) } } }
                                )
                            }

                            SettingsCategory.DANMAKU -> {
                                // Live Danmaku visual preview (updates instantly on size / alpha / area changes)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(148.dp)
                                        .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .background(Color(0xFF10131C))
                                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                ) {
                                    val previewAlpha = settings.danmakuAlpha.coerceIn(0.25f, 1.0f)
                                    val previewSp = settings.danmakuFontSizeSp.coerceIn(14, 30).sp
                                    val previewAreaFrac = (settings.danmakuAreaPercent.coerceIn(25, 85) / 100f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height((148f * previewAreaFrac).dp)
                                            .background(accent.copy(alpha = 0.08f))
                                            .padding(horizontal = 18.dp, vertical = 10.dp)
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "前方高能预警！！！  ·  实时弹幕预览",
                                                color = Color.White.copy(alpha = previewAlpha),
                                                fontSize = previewSp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TextStyle(shadow = Shadow(Color.Black, Offset(1.5f, 1.5f), 3f)),
                                                maxLines = 1
                                            )
                                            Text(
                                                text = "4K 杜比视界画质太顶了  ·  实时字号与透明度预览",
                                                color = Color(0xFFFDE68A).copy(alpha = previewAlpha),
                                                fontSize = previewSp,
                                                fontWeight = FontWeight.Medium,
                                                style = TextStyle(shadow = Shadow(Color.Black, Offset(1.5f, 1.5f), 3f)),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                SettingToggleRow(
                                    label = "播放默认开启弹幕",
                                    checked = settings.danmakuDefaultEnabled,
                                    onToggle = { scope.launch { settingsRepository.update { it.copy(danmakuDefaultEnabled = !it.danmakuDefaultEnabled) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "最大同屏行数",
                                    options = listOf(4 to "极简", 6 to "偏少", 8 to "适中", 12 to "丰富", 16 to "满屏"),
                                    current = settings.danmakuMaxLines,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(danmakuMaxLines = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "弹幕字号",
                                    options = listOf(16 to "极小", 18 to "小", 20 to "标准", 22 to "偏大", 24 to "大", 28 to "超大"),
                                    current = settings.danmakuFontSizeSp,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(danmakuFontSizeSp = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "弹幕透明度",
                                    options = listOf(0.5f to "淡雅", 0.75f to "半透明", 0.85f to "清晰", 1.0f to "不透明"),
                                    current = settings.danmakuAlpha,
                                    equalsFn = { a, b -> kotlin.math.abs(a - b) < 0.05f },
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(danmakuAlpha = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "弹幕速度",
                                    options = listOf(0.8f to "慢速", 1.0f to "标准", 1.25f to "较快", 1.5f to "极速"),
                                    current = settings.danmakuSpeed,
                                    equalsFn = { a, b -> kotlin.math.abs(a - b) < 0.05f },
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(danmakuSpeed = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "显示区域",
                                    options = listOf(25 to "顶部", 45 to "上半屏", 65 to "大半屏", 80 to "全屏"),
                                    current = settings.danmakuAreaPercent,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(danmakuAreaPercent = v) } } }
                                )
                                // v0.5.10: Per-source Danmaku API management (Name + URL, enable toggle, edit, delete, QR scan)
                                SettingCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(
                                            text = "弹幕源列表（共 ${settings.danmakuSourceItems.size} 个）",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.textPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        settings.danmakuSourceItems.forEach { srcItem ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(FloxTokens.RadiusSmall))
                                                    .background(palette.surfaceElevated)
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = srcItem.name,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = srcItem.url,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = palette.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    FloxChip(
                                                        text = if (srcItem.enabled) "已启用" else "已停用",
                                                        selected = srcItem.enabled,
                                                        onClick = {
                                                            scope.launch {
                                                                val updated = settings.danmakuSourceItems.map {
                                                                    if (it.id == srcItem.id) it.copy(enabled = !it.enabled) else it
                                                                }
                                                                settingsRepository.update { it.copy(danmakuSourcesRaw = encodeDanmakuSources(updated)) }
                                                            }
                                                        }
                                                    )
                                                    FloxButton(
                                                        text = "编辑",
                                                        onClick = {
                                                            danmakuEditingId = srcItem.id
                                                            danmakuNewName = srcItem.name
                                                            danmakuNewUrl = srcItem.url
                                                            danmakuSavedHint = null
                                                        }
                                                    )
                                                    FloxButton(
                                                        text = "删除",
                                                        onClick = {
                                                            scope.launch {
                                                                val updated = settings.danmakuSourceItems.filterNot { it.id == srcItem.id }
                                                                settingsRepository.update { it.copy(danmakuSourcesRaw = encodeDanmakuSources(updated)) }
                                                                if (danmakuEditingId == srcItem.id) {
                                                                    danmakuEditingId = null
                                                                    danmakuNewName = ""
                                                                    danmakuNewUrl = ""
                                                                }
                                                                danmakuSavedHint = "已删除弹幕源"
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (danmakuEditingId != null) "编辑弹幕源" else "添加新弹幕源",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.textPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        FloxTextFieldWithQr(
                                            value = danmakuNewName,
                                            onValueChange = { danmakuNewName = it; danmakuSavedHint = null },
                                            label = "弹幕源名称（例如：自建弹幕库）"
                                        )
                                        FloxTextFieldWithQr(
                                            value = danmakuNewUrl,
                                            onValueChange = { danmakuNewUrl = it; danmakuSavedHint = null },
                                            label = "弹幕源地址（支持扫码填写，以 http:// 或 https:// 开头）"
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            FloxButton(
                                                text = if (danmakuEditingId != null) "保存修改" else "添加弹幕源",
                                                primary = true,
                                                onClick = {
                                                    val cleanUrl = danmakuNewUrl.trim().trimEnd('/')
                                                    if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                                                        danmakuSavedHint = "地址需以 http:// 或 https:// 开头"
                                                        return@FloxButton
                                                    }
                                                    val cleanName = danmakuNewName.trim().ifBlank { cleanUrl }
                                                    scope.launch {
                                                        val currentList = settings.danmakuSourceItems
                                                        val updated = if (danmakuEditingId != null) {
                                                            currentList.map {
                                                                if (it.id == danmakuEditingId) it.copy(name = cleanName, url = cleanUrl) else it
                                                            }
                                                        } else {
                                                            currentList + DanmakuSourceItem(
                                                                id = "src_${System.currentTimeMillis()}",
                                                                name = cleanName,
                                                                url = cleanUrl,
                                                                enabled = true
                                                            )
                                                        }
                                                        settingsRepository.update { it.copy(danmakuSourcesRaw = encodeDanmakuSources(updated)) }
                                                        danmakuEditingId = null
                                                        danmakuNewName = ""
                                                        danmakuNewUrl = ""
                                                        danmakuSavedHint = "已保存弹幕源"
                                                    }
                                                }
                                            )
                                            if (danmakuEditingId != null) {
                                                FloxButton(
                                                    text = "取消编辑",
                                                    onClick = {
                                                        danmakuEditingId = null
                                                        danmakuNewName = ""
                                                        danmakuNewUrl = ""
                                                    }
                                                )
                                            }
                                        }
                                        FloxTextFieldWithQr(
                                            value = danmakuBlockDraft,
                                            onValueChange = { danmakuBlockDraft = it; danmakuSavedHint = null },
                                            label = "屏蔽关键词（逗号分隔）"
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            FloxButton(
                                                text = "保存屏蔽词",
                                                onClick = {
                                                    scope.launch {
                                                        settingsRepository.update {
                                                            it.copy(danmakuBlockKeywords = danmakuBlockDraft.trim())
                                                        }
                                                        danmakuSavedHint = "已保存屏蔽词"
                                                    }
                                                }
                                            )
                                            danmakuSavedHint?.let { Text(it, color = palette.textPrimary, style = MaterialTheme.typography.labelLarge) }
                                        }
                                    }
                                }
                            }

                            SettingsCategory.SUBTITLE -> {
                                // Live Subtitle visual preview (updates instantly on size / color / edge style changes)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(148.dp)
                                        .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .background(Color(0xFF10131C))
                                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
                                        .padding(16.dp),
                                    contentAlignment = Alignment.BottomCenter
                                ) {
                                    val subColor = runCatching {
                                        Color(android.graphics.Color.parseColor(settings.subtitleColorHex))
                                    }.getOrDefault(Color.White)
                                    val subBg = if (settings.subtitleEdgeStyle == SubtitleEdgeStyle.SEMI_BG) {
                                        Color.Black.copy(alpha = 0.65f)
                                    } else Color.Transparent
                                    val subShadow = if (settings.subtitleEdgeStyle == SubtitleEdgeStyle.NONE) null
                                        else Shadow(Color.Black, Offset(2f, 2f), 4f)
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(subBg)
                                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "Secondary subtitle preview · 副字幕示例",
                                                color = subColor.copy(alpha = 0.88f),
                                                fontSize = (settings.subtitleSizeSp - 4).coerceAtLeast(13).sp,
                                                style = TextStyle(shadow = subShadow),
                                                maxLines = 1
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(subBg)
                                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "主字幕实时样式预览 · Flox TV",
                                                color = subColor,
                                                fontSize = settings.subtitleSizeSp.coerceIn(16, 34).sp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TextStyle(shadow = subShadow),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                SettingCycleStepperRow(
                                    label = "字幕字号",
                                    options = listOf(18 to "小", 22 to "标准", 26 to "偏大", 30 to "大", 34 to "超大"),
                                    current = settings.subtitleSizeSp,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(subtitleSizeSp = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "字幕底部边距",
                                    options = listOf(0, 4, 8, 12, 16, 20).map { it to "${it}%" },
                                    current = settings.subtitleBottomMarginPercent,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(subtitleBottomMarginPercent = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "字幕描边",
                                    options = SubtitleEdgeStyle.entries.map { it to it.label },
                                    current = settings.subtitleEdgeStyle,
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(subtitleEdgeStyle = v) } } }
                                )
                                SettingCycleStepperRow(
                                    label = "字幕颜色",
                                    options = listOf("#FFFFFF" to "纯白", "#FFF07C" to "暖黄", "#7DD3FC" to "浅蓝"),
                                    current = settings.subtitleColorHex,
                                    equalsFn = { a, b -> a.equals(b, ignoreCase = true) },
                                    onSelect = { v -> scope.launch { settingsRepository.update { it.copy(subtitleColorHex = v) } } }
                                )
                                SettingNumericStepperRow(
                                    label = "主字幕延迟",
                                    valueText = "${settings.primarySubtitleDelayMs} ms",
                                    onMinus = { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = it.primarySubtitleDelayMs - 100L) } } },
                                    onPlus = { scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = it.primarySubtitleDelayMs + 100L) } } },
                                    onReset = if (settings.primarySubtitleDelayMs != 0L) ({
                                        scope.launch { settingsRepository.update { it.copy(primarySubtitleDelayMs = 0L) } }
                                    }) else null
                                )
                                SettingNumericStepperRow(
                                    label = "副字幕延迟",
                                    valueText = "${settings.subtitleDelayMs} ms",
                                    onMinus = { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = it.subtitleDelayMs - 100L) } } },
                                    onPlus = { scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = it.subtitleDelayMs + 100L) } } },
                                    onReset = if (settings.subtitleDelayMs != 0L) ({
                                        scope.launch { settingsRepository.update { it.copy(subtitleDelayMs = 0L) } }
                                    }) else null
                                )
                            }

                            SettingsCategory.CACHE_BACKUP -> {
                                SettingToggleRow(
                                    label = "Android TV 主屏频道同步",
                                    checked = settings.tvHomeChannelEnabled,
                                    onToggle = {
                                        scope.launch {
                                            settingsRepository.update { it.copy(tvHomeChannelEnabled = !it.tvHomeChannelEnabled) }
                                            onSyncTvChannel()
                                        }
                                    }
                                )
                                SettingCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text("配置备份与局域网扫码导入（不含明文密码）", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            FloxButton(
                                                text = "导出本地备份",
                                                onClick = {
                                                    scope.launch {
                                                        runCatching { backupRestoreManager.exportToFile() }
                                                            .onSuccess { f -> backupStatus = "已导出：${f.name}" }
                                                            .onFailure { e -> backupStatus = "导出失败：${e.message}" }
                                                    }
                                                }
                                            )
                                            FloxButton(
                                                text = if (backupLanUrl == null) "局域网扫码备份/恢复" else "关闭扫码服务",
                                                primary = true,
                                                onClick = {
                                                    if (backupLanUrl != null) {
                                                        backupRestoreManager.stopLanPortal()
                                                        backupLanUrl = null
                                                    } else {
                                                        scope.launch {
                                                            val snapshot = runCatching { backupRestoreManager.exportToJson() }.getOrDefault("{}")
                                                            backupLanUrl = backupRestoreManager.startLanPortal(
                                                                exportJsonSnapshot = snapshot,
                                                                onImportedJson = { raw ->
                                                                    // v0.5.15: TV-side confirmation before overwriting.
                                                                    pendingRestoreJson = raw
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        backupStatus?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = FloxColors.WatchedGreen) }
                                        pendingRestoreJson?.let { raw ->
                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text("收到局域网恢复请求，确认覆盖当前账号与设置？", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    FloxButton(text = "确认恢复", primary = true, onClick = {
                                                        pendingRestoreJson = null
                                                        scope.launch {
                                                            backupRestoreManager.importFromJson(raw)
                                                                .onSuccess { backupStatus = it }
                                                                .onFailure { backupStatus = "导入失败：${it.message}" }
                                                        }
                                                    })
                                                    FloxButton(text = "取消", onClick = { pendingRestoreJson = null })
                                                }
                                            }
                                        }
                                        backupLanUrl?.let { url ->
                                            val bmp = remember(url) { generateQrCodeBitmap(url, 300) }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                bmp?.let {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(Color.White)
                                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp))
                                                            .padding(8.dp)
                                                    ) {
                                                        Image(it.asImageBitmap(), "备份恢复二维码", modifier = Modifier.size(160.dp))
                                                    }
                                                }
                                                Text("手机扫码访问（链接含一次性令牌，不在屏幕显示）", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                            }
                                        }
                                    }
                                }
                            }

                            SettingsCategory.EXTERNAL_SOURCES -> {
                                SettingCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        FloxTextFieldWithQr(tmdbUrlDraft, { tmdbUrlDraft = it }, "TMDB API 地址")
                                        FloxTextFieldWithQr(tmdbKeyDraft, { tmdbKeyDraft = it }, "TMDB API Key（用于海报与简介补全）")
                                        FloxTextFieldWithQr(omdbUrlDraft, { omdbUrlDraft = it }, "OMDb API 地址")
                                        FloxTextFieldWithQr(omdbKeyDraft, { omdbKeyDraft = it }, "OMDb API Key（IMDb / 烂番茄评分）")
                                        FloxTextFieldWithQr(doubanUrlDraft, { doubanUrlDraft = it }, "豆瓣评分与资料代理地址")
                                        FloxTextFieldWithQr(doubanKeyDraft, { doubanKeyDraft = it }, "豆瓣接口 Key（可选）")
                                        FloxTextFieldWithQr(chartUrlDraft, { chartUrlDraft = it }, "首页榜单数据源地址")
                                        FloxTextFieldWithQr(chartKeyDraft, { chartKeyDraft = it }, "榜单接口 Key（可选）")
                                        FloxTextFieldWithQr(trailerUrlDraft, { trailerUrlDraft = it }, "外部预告片接口地址（可选）")
                                        FloxTextFieldWithQr(seekrKeyDraft, { seekrKeyDraft = it }, "Seekr 进度缩略图 API Key（自备）")
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            FloxButton(
                                                text = "保存全部外部数据源",
                                                primary = true,
                                                onClick = {
                                                    scope.launch {
                                                        settingsRepository.update {
                                                            it.copy(
                                                                tmdbApiUrl = tmdbUrlDraft.trim(),
                                                                tmdbApiKey = tmdbKeyDraft.trim(),
                                                                omdbApiUrl = omdbUrlDraft.trim(),
                                                                omdbApiKey = omdbKeyDraft.trim(),
                                                                doubanApiUrl = doubanUrlDraft.trim(),
                                                                doubanApiKey = doubanKeyDraft.trim(),
                                                                chartSourceUrl = chartUrlDraft.trim(),
                                                                chartSourceApiKey = chartKeyDraft.trim(),
                                                                trailerApiUrl = trailerUrlDraft.trim(),
                                                                seekrApiKey = seekrKeyDraft.trim()
                                                            )
                                                        }
                                                        extSavedHint = "已保存外部数据源配置"
                                                    }
                                                }
                                            )
                                            extSavedHint?.let { Text(it, color = FloxColors.WatchedGreen) }
                                        }
                                    }
                                }
                            }

                            SettingsCategory.ABOUT -> {
                                SettingCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Flox for Android TV", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                                            val abiLabel = remember { android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "armeabi-v7a" }
                                            val ctx = androidx.compose.ui.platform.LocalContext.current
                                            val currentVersionName = remember {
                                                runCatching {
                                                    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                                                }.getOrNull() ?: "?"
                                            }
                                            Text("v$currentVersionName (Build $currentVersionCode · $abiLabel)", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                                        }
                                        if (onOpenWhoIsWatching != null || onOpenRoutes != null || onLoggedOut != null) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                onOpenWhoIsWatching?.let { cb ->
                                                    FloxButton(text = "切换账号", onClick = cb)
                                                }
                                                onOpenRoutes?.let { cb ->
                                                    FloxButton(text = "管理线路", onClick = cb)
                                                }
                                                onLoggedOut?.let { cb ->
                                                    FloxButton(text = "退出登录", onClick = cb)
                                                }
                                            }
                                        }
                                        FloxTextFieldWithQr(
                                            value = updateFeedDraft,
                                            onValueChange = { updateFeedDraft = it },
                                            label = "应用内更新源地址 (JSON)"
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            FloxButton(
                                                text = "保存并检查更新",
                                                primary = true,
                                                onClick = {
                                                    scope.launch {
                                                        foundUpdate = null
                                                        updateCheckStatus = "正在检查..."
                                                        runCatching {
                                                            settingsRepository.update { it.copy(updateFeedUrl = updateFeedDraft.trim()) }
                                                            appUpdateManager.checkForUpdate(updateFeedDraft.trim(), currentVersionCode)
                                                        }.onSuccess { info ->
                                                            foundUpdate = info
                                                            updateCheckStatus = if (info != null) {
                                                                "发现新版本 ${info.versionName}：${info.changelog}"
                                                            } else {
                                                                "当前已是最新版本"
                                                            }
                                                        }.onFailure { err ->
                                                            updateCheckStatus = "检查更新失败：${err.message ?: err.javaClass.simpleName}"
                                                        }
                                                    }
                                                }
                                            )
                                            foundUpdate?.let { info ->
                                                FloxButton(
                                                    text = "下载并安装 ${info.versionName}",
                                                    onClick = {
                                                        scope.launch {
                                                            updateCheckStatus = "正在下载安装包..."
                                                            val res = appUpdateManager.downloadAndLaunchInstaller(info)
                                                            updateCheckStatus = res.fold(
                                                                onSuccess = { "已唤起系统安装器" },
                                                                onFailure = { "下载失败：${it.message}" }
                                                            )
                                                        }
                                                    }
                                                )
                                            }
                                            FloxButton(
                                                text = "导出崩溃日志",
                                                onClick = { crashExportMsg = onExportCrashLogs() }
                                            )
                                        }
                                        updateCheckStatus?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary) }
                                        crashExportMsg?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = FloxColors.WatchedGreen) }
                                        if (!crashLogSummary.isNullOrBlank()) {
                                            Text(crashLogSummary, style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenCalibrationScreen(
    settings: UserSettings,
    onUpdate: ((UserSettings) -> UserSettings) -> Unit,
    onClose: () -> Unit
) {
    val accent = LocalAccentColor.current
    val palette = LocalFloxPalette.current
    Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
        OverscanBox(overscanPercent = settings.overscanPercent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.5.dp, accent, RoundedCornerShape(8.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val corner = 36.dp.toPx()
                    val stroke = 4.dp.toPx()
                    val markerColor = palette.textPrimary
                    val pts = listOf(
                        Offset(0f, corner) to Offset(0f, 0f),
                        Offset(0f, 0f) to Offset(corner, 0f),
                        Offset(size.width - corner, 0f) to Offset(size.width, 0f),
                        Offset(size.width, 0f) to Offset(size.width, corner),
                        Offset(0f, size.height - corner) to Offset(0f, size.height),
                        Offset(0f, size.height) to Offset(corner, size.height),
                        Offset(size.width - corner, size.height) to Offset(size.width, size.height),
                        Offset(size.width, size.height) to Offset(size.width, size.height - corner)
                    )
                    pts.forEach { (a, b) -> drawLine(markerColor, a, b, strokeWidth = stroke) }
                    drawRect(
                        color = markerColor.copy(alpha = 0.25f),
                        topLeft = Offset(20f, 20f),
                        size = androidx.compose.ui.geometry.Size(size.width - 40f, size.height - 40f),
                        style = Stroke(width = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(640.dp)
                        .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                        .background(palette.surfaceOverlay)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(FloxTokens.RadiusLarge))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("画面校准参照框（对齐四角标线）", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                        FloxButton(text = "完成", primary = true, onClick = onClose)
                    }

                    CalibrationStepperRow("界面缩放", "${settings.uiScalePercent}%",
                        onMinus = { onUpdate { it.copy(uiScalePercent = (it.uiScalePercent - 5).coerceIn(85, 115)) } },
                        onPlus = { onUpdate { it.copy(uiScalePercent = (it.uiScalePercent + 5).coerceIn(85, 115)) } }
                    )
                    CalibrationStepperRow("水平偏移 (X)", "${settings.screenOffsetXDp} dp",
                        onMinus = { onUpdate { it.copy(screenOffsetXDp = (it.screenOffsetXDp - 4).coerceIn(-40, 40)) } },
                        onPlus = { onUpdate { it.copy(screenOffsetXDp = (it.screenOffsetXDp + 4).coerceIn(-40, 40)) } }
                    )
                    CalibrationStepperRow("垂直偏移 (Y)", "${settings.screenOffsetYDp} dp",
                        onMinus = { onUpdate { it.copy(screenOffsetYDp = (it.screenOffsetYDp - 4).coerceIn(-40, 40)) } },
                        onPlus = { onUpdate { it.copy(screenOffsetYDp = (it.screenOffsetYDp + 4).coerceIn(-40, 40)) } }
                    )
                    CalibrationStepperRow("过扫描安全边距", "${settings.overscanPercent}%",
                        onMinus = { onUpdate { it.copy(overscanPercent = (it.overscanPercent - 1).coerceIn(0, 8)) } },
                        onPlus = { onUpdate { it.copy(overscanPercent = (it.overscanPercent + 1).coerceIn(0, 8)) } }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FloxButton(
                            text = "一键恢复默认",
                            onClick = {
                                onUpdate {
                                    it.copy(uiScalePercent = 100, screenOffsetXDp = 0, screenOffsetYDp = 0, overscanPercent = 0)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalibrationStepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = LocalFloxPalette.current.textPrimary)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FloxChip(text = "－", onClick = onMinus)
            Text(
                valueText,
                style = MaterialTheme.typography.titleMedium,
                color = LocalFloxPalette.current.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(84.dp)
            )
            FloxChip(text = "＋", onClick = onPlus)
        }
    }
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    val p = LocalFloxPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FloxTokens.RadiusMedium))
            .background(p.surface)
            .border(1.dp, p.borderSubtle, RoundedCornerShape(FloxTokens.RadiusMedium))
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        content()
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    SettingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = LocalFloxPalette.current.textPrimary)
            FloxChip(text = if (checked) "已开启" else "已关闭", selected = checked, onClick = onToggle)
        }
    }
}

/**
 * SenPlayer-style compact left-label + right `< value >` stepper selector
 * (completely replaces v0.5.1's cluttered rows of 5–6 tiny number pills).
 */
@Composable
private fun <T> SettingCycleStepperRow(
    label: String,
    options: List<Pair<T, String>>,
    current: T,
    equalsFn: (T, T) -> Boolean = { a, b -> a == b },
    onSelect: (T) -> Unit
) {
    val palette = LocalFloxPalette.current
    val currentIdx = options.indexOfFirst { equalsFn(it.first, current) }.coerceAtLeast(0)
    val currentLabel = options.getOrNull(currentIdx)?.second ?: current.toString()

    SettingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FloxChip(
                    text = "‹",
                    onClick = {
                        val prev = if (currentIdx > 0) currentIdx - 1 else options.lastIndex
                        onSelect(options[prev].first)
                    }
                )
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 104.dp)
                )
                FloxChip(
                    text = "›",
                    onClick = {
                        val next = (currentIdx + 1) % options.size
                        onSelect(options[next].first)
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingNumericStepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onReset: (() -> Unit)? = null
) {
    val palette = LocalFloxPalette.current
    SettingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onReset != null) {
                    FloxChip(text = "归零", onClick = onReset)
                }
                FloxChip(text = "－", onClick = onMinus)
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 84.dp)
                )
                FloxChip(text = "＋", onClick = onPlus)
            }
        }
    }
}
