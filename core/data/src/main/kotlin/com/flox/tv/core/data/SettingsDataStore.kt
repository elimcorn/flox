package com.flox.tv.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

private val Context.settingsDataStore by preferencesDataStore(name = "flox_user_settings")

@Serializable
enum class AppThemeMode(val label: String) {
    DARK("深色模式"),
    LIGHT("浅色模式"),
    SYSTEM("跟随系统")
}

@Serializable
enum class DecodeMode(val label: String) {
    AUTO_HW_FIRST("硬解码优先（推荐）"),
    FORCE_SW_FFMPEG("系统视频软解")
}

@Serializable
enum class BufferPreset(val label: String, val minBufferMs: Int, val maxBufferMs: Int, val startMs: Int, val rebufferMs: Int) {
    STANDARD("标准（推荐）", 15_000, 35_000, 1_000, 2_000),
    WEAK_NETWORK("弱网优化", 20_000, 50_000, 1_500, 3_000),
    HIGH_BITRATE("高码率 4K", 20_000, 60_000, 1_200, 2_500)
}

@Serializable
enum class DvProfile7Policy(val label: String) {
    AUTO("自动分级（推荐）"),
    PASSTHROUGH("优先硬件直通"),
    CONVERT_PROFILE_8_1("剥离 EL 转为 Profile 8.1"),
    FALLBACK_HDR10("降级为 HDR10 基础层")
}

@Serializable
enum class HdrToSdrMode(val label: String) {
    AUTO("自动色调映射"),
    LOCAL_TONEMAP("本地色调映射"),
    SERVER_TRANSCODE("服务器转码映射"),
    OFF("关闭")
}

@Serializable
enum class PlaybackInfoOverlayMode(val label: String) {
    AUTO_HIDE("随 OSD 显隐"),
    ALWAYS_ON("常驻显示"),
    OFF("关闭")
}

@Serializable
enum class SubtitleEdgeStyle(val label: String) {
    OUTLINE("黑色描边"),
    DROP_SHADOW("柔和阴影"),
    SEMI_BG("半透明底框"),
    NONE("无描边")
}

@Serializable
data class UserSettings(
    val bufferPreset: BufferPreset = BufferPreset.STANDARD,
    val dvProfile7Policy: DvProfile7Policy = DvProfile7Policy.AUTO,
    val hdrToSdrMode: HdrToSdrMode = HdrToSdrMode.AUTO,
    val allowServerTranscodeFallback: Boolean = false,
    val audioPassthroughEnabled: Boolean = true,
    val passthroughAc3: Boolean = true,
    val passthroughEac3: Boolean = true,
    val passthroughDts: Boolean = true,
    val passthroughTrueHd: Boolean = false,
    val preferredAudioLang: String = "chi",
    val preferredSubtitleLang: String = "chi",
    val autoPlayNextEpisode: Boolean = true,

    // Screen calibration & appearance (persisted for side-projection projectors & overscan TVs)
    val overscanPercent: Int = 0,
    val uiScalePercent: Int = 100,
    val screenOffsetXDp: Int = 0,
    val screenOffsetYDp: Int = 0,
    val heroCarouselIntervalSec: Int = 7,
    val showWhoIsWatchingOnLaunch: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val decodeMode: DecodeMode = DecodeMode.AUTO_HW_FIRST,

    // Subtitle styling & delays (primary + secondary, both persisted)
    val subtitleSizeSp: Int = 22,
    val subtitleColorHex: String = "#FFFFFF",
    val subtitleEdgeStyle: SubtitleEdgeStyle = SubtitleEdgeStyle.OUTLINE,
    val subtitleBottomMarginPercent: Int = 8,
    val primarySubtitleDelayMs: Long = 0L,
    val subtitleDelayMs: Long = 0L,

    // Danmaku (dandanplay protocol, multi-source)
    val danmakuDefaultEnabled: Boolean = false,
    val danmakuSourcesRaw: String = "https://api.dandanplay.net",
    val danmakuMaxLines: Int = 8,
    val danmakuSpeed: Float = 1.0f,
    val danmakuAlpha: Float = 0.85f,
    val danmakuFontSizeSp: Int = 20,
    val danmakuAreaPercent: Int = 45,
    val danmakuBlockKeywords: String = "",

    // Intro / Outro auto-skip
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,

    // OSD & Top-Right Playback Info Overlay
    val osdAutoHideSec: Int = 5,
    val infoOverlayMode: PlaybackInfoOverlayMode = PlaybackInfoOverlayMode.AUTO_HIDE,
    val infoShowNetworkSpeed: Boolean = true,
    val infoShowBitrate: Boolean = true,
    val infoShowResolution: Boolean = true,
    val infoShowFps: Boolean = true,
    val infoShowCodec: Boolean = true,
    val infoShowHdrType: Boolean = true,
    val infoShowDecoder: Boolean = true,

    // Configurable external metadata, ratings, charts, trailers, refresh rate, update, TV channel
    // Strictly ZERO hardcoded API keys!
    val omdbApiUrl: String = "https://www.omdbapi.com",
    val omdbApiKey: String = "",
    val doubanApiUrl: String = "",
    val doubanApiKey: String = "",
    val tmdbApiUrl: String = "https://api.themoviedb.org/3",
    val tmdbImageBaseUrl: String = "https://image.tmdb.org/t/p/w780",
    val tmdbApiKey: String = "",
    val chartSourceUrl: String = "",
    val chartSourceApiKey: String = "",
    val trailerApiUrl: String = "",
    val autoMatchRefreshRate: Boolean = false,
    val updateFeedUrl: String = "",
    val tvHomeChannelEnabled: Boolean = true,
    // MITNC-1.0 v0.5.16: Flow-aligned settings fields
    val hdrPreference: String = "DOLBY_VISION", // DOLBY_VISION/HDR/HDR10_BASE/SDR
    val strmDirectPlayback: Boolean = true,
    val preferFfmpegAudio: Boolean = false,
    val seekrApiKey: String = ""
) {
    val danmakuSourceItems: List<DanmakuSourceItem>
        get() = parseDanmakuSources(danmakuSourcesRaw)

    val danmakuSources: List<String>
        get() = danmakuSourceItems
            .filter { it.enabled }
            .map { it.url.trim().trimEnd('/') }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .distinct()
            .ifEmpty { listOf("https://api.dandanplay.net") }

    val blockKeywordList: List<String>
        get() = danmakuBlockKeywords.lines()
            .flatMap { it.split(",", "，") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}

class SettingsRepository(private val context: Context) {
    private val kBuffer = stringPreferencesKey("buffer_preset")
    private val kDv7 = stringPreferencesKey("dv_profile7_policy")
    private val kHdrSdr = stringPreferencesKey("hdr_to_sdr_mode")
    private val kAllowTranscode = booleanPreferencesKey("allow_server_transcode_fallback")
    private val kPassthrough = booleanPreferencesKey("audio_passthrough")
    private val kAc3 = booleanPreferencesKey("passthrough_ac3")
    private val kEac3 = booleanPreferencesKey("passthrough_eac3")
    private val kDts = booleanPreferencesKey("passthrough_dts")
    private val kTrueHd = booleanPreferencesKey("passthrough_truehd")
    private val kAudioLang = stringPreferencesKey("preferred_audio_lang")
    private val kSubLang = stringPreferencesKey("preferred_sub_lang")
    private val kAutoNext = booleanPreferencesKey("auto_play_next")
    private val kOverscan = intPreferencesKey("overscan_percent")
    private val kUiScale = intPreferencesKey("ui_scale_percent")
    private val kOffsetX = intPreferencesKey("screen_offset_x_dp")
    private val kOffsetY = intPreferencesKey("screen_offset_y_dp")
    private val kCarouselInterval = intPreferencesKey("hero_carousel_interval_sec")
    private val kWhoIsWatching = booleanPreferencesKey("show_who_is_watching_on_launch")
    private val kThemeMode = stringPreferencesKey("app_theme_mode")
    private val kDecodeMode = stringPreferencesKey("decode_mode")

    private val kSubSize = intPreferencesKey("sub_size_sp")
    private val kSubColor = stringPreferencesKey("sub_color_hex")
    private val kSubEdge = stringPreferencesKey("sub_edge_style")
    private val kSubMargin = intPreferencesKey("sub_bottom_margin_pct")
    private val kPrimarySubDelay = longPreferencesKey("primary_sub_delay_ms")
    private val kSubDelay = longPreferencesKey("sub_delay_ms")

    private val kDanmuEnabled = booleanPreferencesKey("danmu_default_enabled")
    private val kDanmuSources = stringPreferencesKey("danmu_sources_raw")
    private val kDanmuMaxLines = intPreferencesKey("danmu_max_lines")
    private val kDanmuSpeed = floatPreferencesKey("danmu_speed")
    private val kDanmuAlpha = floatPreferencesKey("danmu_alpha")
    private val kDanmuFontSize = intPreferencesKey("danmu_font_size_sp")
    private val kDanmuArea = intPreferencesKey("danmu_area_percent")
    private val kDanmuBlock = stringPreferencesKey("danmu_block_keywords")

    private val kAutoSkipIntro = booleanPreferencesKey("auto_skip_intro")
    private val kAutoSkipOutro = booleanPreferencesKey("auto_skip_outro")

    private val kOsdAutoHide = intPreferencesKey("osd_auto_hide_sec")
    private val kInfoMode = stringPreferencesKey("info_overlay_mode")
    private val kInfoSpeed = booleanPreferencesKey("info_show_network_speed")
    private val kInfoBitrate = booleanPreferencesKey("info_show_bitrate")
    private val kInfoRes = booleanPreferencesKey("info_show_resolution")
    private val kInfoFps = booleanPreferencesKey("info_show_fps")
    private val kInfoCodec = booleanPreferencesKey("info_show_codec")
    private val kInfoHdr = booleanPreferencesKey("info_show_hdr_type")
    private val kInfoDecoder = booleanPreferencesKey("info_show_decoder")

    private val kOmdbUrl = stringPreferencesKey("omdb_api_url")
    private val kOmdbKey = stringPreferencesKey("omdb_api_key")
    private val kDoubanUrl = stringPreferencesKey("douban_api_url")
    private val kDoubanKey = stringPreferencesKey("douban_api_key")
    private val kTmdbUrl = stringPreferencesKey("tmdb_api_url")
    private val kTmdbImgUrl = stringPreferencesKey("tmdb_image_base_url")
    private val kTmdbKey = stringPreferencesKey("tmdb_api_key")
    private val kChartUrl = stringPreferencesKey("chart_source_url")
    private val kChartKey = stringPreferencesKey("chart_source_api_key")
    private val kTrailerUrl = stringPreferencesKey("trailer_api_url")
    private val kAutoRefreshRate = booleanPreferencesKey("auto_match_refresh_rate")
    private val kUpdateFeedUrl = stringPreferencesKey("update_feed_url")
    private val kTvChannelEnabled = booleanPreferencesKey("tv_home_channel_enabled")
    private val kHdrPreference = stringPreferencesKey("hdr_preference")
    private val kStrmDirect = booleanPreferencesKey("strm_direct_playback")
    private val kPreferFfmpegAudio = booleanPreferencesKey("prefer_ffmpeg_audio")
    private val kSeekrKey = stringPreferencesKey("seekr_api_key")

    private fun readSettings(p: androidx.datastore.preferences.core.Preferences): UserSettings =
        UserSettings(
            bufferPreset = runCatching { BufferPreset.valueOf(p[kBuffer] ?: "") }.getOrDefault(BufferPreset.STANDARD),
            dvProfile7Policy = runCatching { DvProfile7Policy.valueOf(p[kDv7] ?: "") }.getOrDefault(DvProfile7Policy.AUTO),
            hdrToSdrMode = runCatching { HdrToSdrMode.valueOf(p[kHdrSdr] ?: "") }.getOrDefault(HdrToSdrMode.AUTO),
            allowServerTranscodeFallback = p[kAllowTranscode] ?: false,
            audioPassthroughEnabled = p[kPassthrough] ?: true,
            passthroughAc3 = p[kAc3] ?: true,
            passthroughEac3 = p[kEac3] ?: true,
            passthroughDts = p[kDts] ?: true,
            passthroughTrueHd = p[kTrueHd] ?: false,
            preferredAudioLang = p[kAudioLang] ?: "chi",
            preferredSubtitleLang = p[kSubLang] ?: "chi",
            autoPlayNextEpisode = p[kAutoNext] ?: true,
            overscanPercent = (p[kOverscan] ?: 0).coerceIn(0, 8),
            uiScalePercent = (p[kUiScale] ?: 100).coerceIn(85, 115),
            screenOffsetXDp = (p[kOffsetX] ?: 0).coerceIn(-40, 40),
            screenOffsetYDp = (p[kOffsetY] ?: 0).coerceIn(-40, 40),
            heroCarouselIntervalSec = (p[kCarouselInterval] ?: 7).coerceIn(0, 20),
            showWhoIsWatchingOnLaunch = p[kWhoIsWatching] ?: false,
            themeMode = runCatching { AppThemeMode.valueOf(p[kThemeMode] ?: "") }.getOrDefault(AppThemeMode.DARK),
            decodeMode = runCatching { DecodeMode.valueOf(p[kDecodeMode] ?: "") }.getOrDefault(DecodeMode.AUTO_HW_FIRST),
            subtitleSizeSp = (p[kSubSize] ?: 22).coerceIn(14, 40),
            subtitleColorHex = p[kSubColor] ?: "#FFFFFF",
            subtitleEdgeStyle = runCatching { SubtitleEdgeStyle.valueOf(p[kSubEdge] ?: "") }.getOrDefault(SubtitleEdgeStyle.OUTLINE),
            subtitleBottomMarginPercent = (p[kSubMargin] ?: 8).coerceIn(0, 30),
            primarySubtitleDelayMs = (p[kPrimarySubDelay] ?: 0L).coerceIn(-10_000L, 10_000L),
            subtitleDelayMs = (p[kSubDelay] ?: 0L).coerceIn(-10_000L, 10_000L),
            danmakuDefaultEnabled = p[kDanmuEnabled] ?: false,
            danmakuSourcesRaw = p[kDanmuSources] ?: "https://api.dandanplay.net",
            danmakuMaxLines = (p[kDanmuMaxLines] ?: 8).coerceIn(2, 16),
            danmakuSpeed = (p[kDanmuSpeed] ?: 1.0f).coerceIn(0.6f, 1.8f),
            danmakuAlpha = (p[kDanmuAlpha] ?: 0.85f).coerceIn(0.25f, 1.0f),
            danmakuFontSizeSp = (p[kDanmuFontSize] ?: 20).coerceIn(14, 32),
            danmakuAreaPercent = (p[kDanmuArea] ?: 45).coerceIn(20, 80),
            danmakuBlockKeywords = p[kDanmuBlock] ?: "",
            autoSkipIntro = p[kAutoSkipIntro] ?: false,
            autoSkipOutro = p[kAutoSkipOutro] ?: false,
            osdAutoHideSec = (p[kOsdAutoHide] ?: 5).coerceIn(3, 15),
            infoOverlayMode = runCatching { PlaybackInfoOverlayMode.valueOf(p[kInfoMode] ?: "") }
                .getOrDefault(PlaybackInfoOverlayMode.AUTO_HIDE),
            infoShowNetworkSpeed = p[kInfoSpeed] ?: true,
            infoShowBitrate = p[kInfoBitrate] ?: true,
            infoShowResolution = p[kInfoRes] ?: true,
            infoShowFps = p[kInfoFps] ?: true,
            infoShowCodec = p[kInfoCodec] ?: true,
            infoShowHdrType = p[kInfoHdr] ?: true,
            infoShowDecoder = p[kInfoDecoder] ?: true,
            omdbApiUrl = p[kOmdbUrl] ?: "https://www.omdbapi.com",
            omdbApiKey = p[kOmdbKey] ?: "",
            doubanApiUrl = p[kDoubanUrl] ?: "",
            doubanApiKey = p[kDoubanKey] ?: "",
            tmdbApiUrl = p[kTmdbUrl] ?: "https://api.themoviedb.org/3",
            tmdbImageBaseUrl = p[kTmdbImgUrl] ?: "https://image.tmdb.org/t/p/w780",
            tmdbApiKey = p[kTmdbKey] ?: "",
            chartSourceUrl = p[kChartUrl] ?: "",
            chartSourceApiKey = p[kChartKey] ?: "",
            trailerApiUrl = p[kTrailerUrl] ?: "",
            autoMatchRefreshRate = p[kAutoRefreshRate] ?: false,
            updateFeedUrl = p[kUpdateFeedUrl] ?: "",
            tvHomeChannelEnabled = p[kTvChannelEnabled] ?: true,
            hdrPreference = p[kHdrPreference] ?: "DOLBY_VISION",
            strmDirectPlayback = p[kStrmDirect] ?: true,
            preferFfmpegAudio = p[kPreferFfmpegAudio] ?: false,
            seekrApiKey = p[kSeekrKey] ?: ""
        )

    val settings: Flow<UserSettings> = context.settingsDataStore.data.map { readSettings(it) }

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.settingsDataStore.edit { p ->
            val next = transform(readSettings(p))
            p[kBuffer] = next.bufferPreset.name
            p[kDv7] = next.dvProfile7Policy.name
            p[kHdrSdr] = next.hdrToSdrMode.name
            p[kAllowTranscode] = next.allowServerTranscodeFallback
            p[kPassthrough] = next.audioPassthroughEnabled
            p[kAc3] = next.passthroughAc3
            p[kEac3] = next.passthroughEac3
            p[kDts] = next.passthroughDts
            p[kTrueHd] = next.passthroughTrueHd
            p[kAudioLang] = next.preferredAudioLang
            p[kSubLang] = next.preferredSubtitleLang
            p[kAutoNext] = next.autoPlayNextEpisode
            p[kOverscan] = next.overscanPercent.coerceIn(0, 8)
            p[kUiScale] = next.uiScalePercent.coerceIn(85, 115)
            p[kOffsetX] = next.screenOffsetXDp.coerceIn(-40, 40)
            p[kOffsetY] = next.screenOffsetYDp.coerceIn(-40, 40)
            p[kCarouselInterval] = next.heroCarouselIntervalSec.coerceIn(0, 20)
            p[kWhoIsWatching] = next.showWhoIsWatchingOnLaunch
            p[kThemeMode] = next.themeMode.name
            p[kDecodeMode] = next.decodeMode.name
            p[kSubSize] = next.subtitleSizeSp.coerceIn(14, 40)
            p[kSubColor] = next.subtitleColorHex
            p[kSubEdge] = next.subtitleEdgeStyle.name
            p[kSubMargin] = next.subtitleBottomMarginPercent.coerceIn(0, 30)
            p[kPrimarySubDelay] = next.primarySubtitleDelayMs.coerceIn(-10_000L, 10_000L)
            p[kSubDelay] = next.subtitleDelayMs.coerceIn(-10_000L, 10_000L)
            p[kDanmuEnabled] = next.danmakuDefaultEnabled
            p[kDanmuSources] = next.danmakuSourcesRaw
            p[kDanmuMaxLines] = next.danmakuMaxLines.coerceIn(2, 16)
            p[kDanmuSpeed] = next.danmakuSpeed.coerceIn(0.6f, 1.8f)
            p[kDanmuAlpha] = next.danmakuAlpha.coerceIn(0.25f, 1.0f)
            p[kDanmuFontSize] = next.danmakuFontSizeSp.coerceIn(14, 32)
            p[kDanmuArea] = next.danmakuAreaPercent.coerceIn(20, 80)
            p[kDanmuBlock] = next.danmakuBlockKeywords
            p[kAutoSkipIntro] = next.autoSkipIntro
            p[kAutoSkipOutro] = next.autoSkipOutro
            p[kOsdAutoHide] = next.osdAutoHideSec.coerceIn(3, 15)
            p[kInfoMode] = next.infoOverlayMode.name
            p[kInfoSpeed] = next.infoShowNetworkSpeed
            p[kInfoBitrate] = next.infoShowBitrate
            p[kInfoRes] = next.infoShowResolution
            p[kInfoFps] = next.infoShowFps
            p[kInfoCodec] = next.infoShowCodec
            p[kInfoHdr] = next.infoShowHdrType
            p[kInfoDecoder] = next.infoShowDecoder
            p[kOmdbUrl] = next.omdbApiUrl
            p[kOmdbKey] = next.omdbApiKey
            p[kDoubanUrl] = next.doubanApiUrl
            p[kDoubanKey] = next.doubanApiKey
            p[kTmdbUrl] = next.tmdbApiUrl
            p[kTmdbImgUrl] = next.tmdbImageBaseUrl
            p[kTmdbKey] = next.tmdbApiKey
            p[kChartUrl] = next.chartSourceUrl
            p[kChartKey] = next.chartSourceApiKey
            p[kTrailerUrl] = next.trailerApiUrl
            p[kAutoRefreshRate] = next.autoMatchRefreshRate
            p[kUpdateFeedUrl] = next.updateFeedUrl
            p[kTvChannelEnabled] = next.tvHomeChannelEnabled
            p[kHdrPreference] = next.hdrPreference
            p[kStrmDirect] = next.strmDirectPlayback
            p[kPreferFfmpegAudio] = next.preferFfmpegAudio
            p[kSeekrKey] = next.seekrApiKey
        }
    }

}

@kotlinx.serialization.Serializable
data class DanmakuSourceItem(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true
)

fun parseDanmakuSources(raw: String): List<DanmakuSourceItem> {
    val parsed = raw.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .flatMap { line ->
            if (line.contains("|")) {
                val parts = line.split("|")
                val id = parts.getOrNull(0)?.trim().orEmpty().ifBlank { "src_${line.hashCode()}" }
                val name = parts.getOrNull(1)?.trim().orEmpty()
                val url = parts.getOrNull(2)?.trim()?.trimEnd('/').orEmpty()
                val enabled = parts.getOrNull(3)?.trim()?.toBooleanStrictOrNull() ?: true
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    listOf(DanmakuSourceItem(id = id, name = name.ifBlank { url }, url = url, enabled = enabled))
                } else emptyList()
            } else {
                // Backward compatibility with legacy plain URL lines
                line.split(",")
                    .map { it.trim().trimEnd('/') }
                    .filter { it.startsWith("http://") || it.startsWith("https://") }
                    .mapIndexed { idx, u ->
                        val defaultName = if (u.contains("dandanplay.net", ignoreCase = true)) "弹弹Play 官方源" else "弹幕源 ${idx + 1}"
                        DanmakuSourceItem(id = "legacy_${u.hashCode()}", name = defaultName, url = u, enabled = true)
                    }
            }
        }
        .distinctBy { it.url.lowercase() }
    return parsed.ifEmpty {
        listOf(DanmakuSourceItem(id = "default_dandan", name = "弹弹Play 官方源", url = "https://api.dandanplay.net", enabled = true))
    }
}

fun encodeDanmakuSources(items: List<DanmakuSourceItem>): String {
    return items
        .filter { it.url.trim().startsWith("http://") || it.url.trim().startsWith("https://") }
        .joinToString("\n") { item ->
            val safeName = item.name.trim().replace("|", " ").ifBlank { item.url.trim() }
            val safeUrl = item.url.trim().trimEnd('/').replace("|", "")
            "${item.id}|$safeName|$safeUrl|${item.enabled}"
        }
}
