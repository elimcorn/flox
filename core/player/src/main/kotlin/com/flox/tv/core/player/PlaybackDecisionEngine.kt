package com.flox.tv.core.player

import com.flox.tv.core.data.CodecProfileDto
import com.flox.tv.core.data.DeviceProfileDto
import com.flox.tv.core.data.DirectPlayProfileDto
import com.flox.tv.core.data.MediaSourceModel
import com.flox.tv.core.data.ProfileConditionDto
import com.flox.tv.core.data.SubtitleProfileDto
import com.flox.tv.core.data.TranscodingProfileDto
import com.flox.tv.core.data.UserSettings

enum class PlayMethod(val embyName: String, val displayLabel: String) {
    DIRECT_PLAY("DirectPlay", "直连播放"),
    DIRECT_STREAM("DirectStream", "直通流"),
    TRANSCODE("Transcode", "服务端转码")
}

data class PlaybackDecision(
    val method: PlayMethod,
    val reason: String,
    val hdrNote: String = "",
    val hdrPlan: HdrPlan? = null,
    val isDiscMainFeature: Boolean = false,
    val needsTranscodeReRequest: Boolean = false
)

/**
 * Pure, unit-testable playback decision engine & Emby DeviceProfile builder.
 * v0.5.7: Declares real runtime-probed hardware decoder limits (width, height, fps, bitrate, level)
 * in Emby DeviceProfile CodecProfiles so out-of-spec media (e.g. 4K 74Mbps on a 1080p/52Mbps
 * HiSilicon TV) triggers Emby server auto-transcoding while in-spec media stays DirectPlay.
 */
object PlaybackDecisionEngine {

    private val supportedContainers = setOf("mp4", "mkv", "m4v", "ts", "m2ts", "webm", "mov")
    private val discContainers = setOf("iso", "bluray", "bdmv", "dvd", "img")

    fun isDiscSource(source: MediaSourceModel, videoType: String? = null): Boolean {
        val vt = videoType.orEmpty().lowercase()
        if (vt in setOf("iso", "bluray", "dvd")) return true
        val containerTokens = source.container.lowercase().split(",").map { it.trim() }
        if (containerTokens.any { it in discContainers }) return true
        val lowerName = source.name.lowercase()
        return lowerName.endsWith(".iso") || lowerName.contains("bdmv")
    }

    fun buildDeviceProfile(caps: DeviceCaps, forTranscodeFallback: Boolean = false): DeviceProfileDto {
        // v0.5.12 H15: Never advertise dvhe/dvh1 unless device genuinely supports Dolby Vision and we are not forcing SDR transcode.
        val filteredVideoCodecs = caps.videoCodecs.filter { codec ->
            val lc = codec.lowercase()
            val isDv = lc == "dvhe" || lc == "dvh1" || lc == "dolbyvision"
            if (forTranscodeFallback) {
                lc == "h264"
            } else {
                !isDv || caps.supportsDolbyVision
            }
        }.ifEmpty { listOf("h264") }
        val videoList = filteredVideoCodecs.joinToString(",")
        val audioList = caps.audioCodecs.joinToString(",")
        val requireLimits = forTranscodeFallback

        val codecProfiles = buildList {
            if (filteredVideoCodecs.contains("hevc")) {
                add(
                    CodecProfileDto(
                        type = "Video",
                        codec = "hevc",
                        conditions = listOf(
                            ProfileConditionDto(
                                condition = "LessThanEqual",
                                property = "Width",
                                value = caps.maxVideoWidth.toString(),
                                isRequired = true
                            ),
                            ProfileConditionDto(
                                condition = "LessThanEqual",
                                property = "Height",
                                value = caps.maxVideoHeight.toString(),
                                isRequired = true
                            ),
                            ProfileConditionDto(
                                condition = "LessThanEqual",
                                property = "VideoFramerate",
                                value = caps.maxVideoFramerate.toString(),
                                isRequired = requireLimits
                            ),
                            ProfileConditionDto(
                                condition = "LessThanEqual",
                                property = "VideoBitrate",
                                value = caps.maxBitrate.toString(),
                                isRequired = requireLimits
                            ),
                            ProfileConditionDto(
                                condition = "LessThanEqual",
                                property = "VideoLevel",
                                value = caps.maxHevcLevel.toString(),
                                isRequired = requireLimits
                            )
                        )
                    )
                )
            }
            add(
                CodecProfileDto(
                    type = "Video",
                    codec = "h264",
                    conditions = listOf(
                        ProfileConditionDto(
                            condition = "LessThanEqual",
                            property = "Width",
                            value = caps.maxVideoWidth.toString(),
                            isRequired = true
                        ),
                        ProfileConditionDto(
                            condition = "LessThanEqual",
                            property = "Height",
                            value = caps.maxVideoHeight.toString(),
                            isRequired = true
                        ),
                        ProfileConditionDto(
                            condition = "LessThanEqual",
                            property = "VideoFramerate",
                            value = caps.maxVideoFramerate.toString(),
                            isRequired = requireLimits
                        ),
                        ProfileConditionDto(
                            condition = "LessThanEqual",
                            property = "VideoBitrate",
                            value = caps.maxBitrate.toString(),
                            isRequired = requireLimits
                        )
                    )
                )
            )
        }

        return DeviceProfileDto(
            name = "Flox Android TV",
            maxStreamingBitrate = caps.maxBitrate,
            directPlayProfiles = if (forTranscodeFallback) emptyList() else listOf(
                DirectPlayProfileDto(
                    container = supportedContainers.joinToString(","),
                    type = "Video",
                    videoCodec = videoList,
                    audioCodec = audioList
                )
            ),
            transcodingProfiles = listOf(
                TranscodingProfileDto(
                    container = "ts",
                    type = "Video",
                    protocol = "hls",
                    videoCodec = if (forTranscodeFallback) "h264" else if (filteredVideoCodecs.contains("hevc")) "hevc,h264" else "h264",
                    audioCodec = "aac"
                )
            ),
            codecProfiles = codecProfiles,
            subtitleProfiles = listOf(
                SubtitleProfileDto(format = "srt", method = "Embed"),
                SubtitleProfileDto(format = "subrip", method = "Embed"),
                SubtitleProfileDto(format = "ass", method = "Embed"),
                SubtitleProfileDto(format = "ssa", method = "Embed"),
                SubtitleProfileDto(format = "vtt", method = "Embed"),
                SubtitleProfileDto(format = "pgssub", method = "Embed"),
                SubtitleProfileDto(format = "dvdsub", method = "Embed"),
                SubtitleProfileDto(format = "srt", method = "External"),
                SubtitleProfileDto(format = "ass", method = "External"),
                SubtitleProfileDto(format = "vtt", method = "External")
            )
        )
    }

    fun decide(
        caps: DeviceCaps,
        source: MediaSourceModel,
        settings: UserSettings,
        forcedMaxMethod: PlayMethod = PlayMethod.DIRECT_PLAY,
        videoType: String? = null,
        overrideHdrPlan: HdrPlan? = null
    ): PlaybackDecision {
        val sourceHdr = DolbyVisionTierPlanner.detectSourceHdr(source.videoStream)
        val hdrPlan = overrideHdrPlan ?: DolbyVisionTierPlanner.plan(sourceHdr, caps, settings)
        val hdrNote = "${hdrPlan.diagnosticsSummary}（${hdrPlan.reason}）"
        val isDisc = isDiscSource(source, videoType)
        val canServerTranscode = !source.transcodingUrl.isNullOrBlank()

        if ((forcedMaxMethod == PlayMethod.TRANSCODE || hdrPlan.executionPath.requiresServerTranscode) && canServerTranscode) {
            val reason = when {
                hdrPlan.executionPath.requiresServerTranscode -> hdrPlan.reason
                isDisc -> "原盘主片流降级为服务端转码播放"
                else -> "直连/直通流失败后已自动降级为服务端转码"
            }
            return PlaybackDecision(
                method = PlayMethod.TRANSCODE,
                reason = reason,
                hdrNote = hdrNote,
                hdrPlan = hdrPlan,
                isDiscMainFeature = isDisc
            )
        }

        // v0.5.12 H14: If HDR/DV plan requires server SDR transcode (e.g. DV P5 on non-DV projector)
        // but initial PlaybackInfo did not return a transcodingUrl, trigger a force-transcode re-request!
        if (hdrPlan.executionPath.requiresServerTranscode && !canServerTranscode && forcedMaxMethod != PlayMethod.TRANSCODE) {
            return PlaybackDecision(
                method = PlayMethod.TRANSCODE,
                reason = "${hdrPlan.reason}（首次未下发转码地址，触发强制转码重请求）",
                hdrNote = hdrNote,
                hdrPlan = hdrPlan,
                isDiscMainFeature = isDisc,
                needsTranscodeReRequest = true
            )
        }

        if (isDisc) {
            if (!source.directStreamUrl.isNullOrBlank() && source.supportsDirectStream) {
                return PlaybackDecision(
                    method = PlayMethod.DIRECT_STREAM,
                    reason = "检测到 ISO/BDMV 原盘，已切至 Emby 主片播放列表直通流（无光盘交互菜单）",
                    hdrNote = hdrNote,
                    hdrPlan = hdrPlan,
                    isDiscMainFeature = true
                )
            }
            return PlaybackDecision(
                method = PlayMethod.TRANSCODE,
                reason = "检测到 ISO/BDMV 原盘，由 Emby 提取主片播放列表流式输出（音轨/字幕沿用现有逻辑）",
                hdrNote = hdrNote,
                hdrPlan = hdrPlan,
                isDiscMainFeature = true
            )
        }

        // MITNC-1.0 v0.5.16: STRM 直连偏好（Flow StrmDirectPlaybackPreference）
        if (settings.strmDirectPlayback &&
            (source.container.contains("strm", ignoreCase = true) ||
                source.path.endsWith(".strm", ignoreCase = true))
        ) {
            return PlaybackDecision(
                method = PlayMethod.DIRECT_PLAY,
                reason = "STRM 直连偏好开启，直接播放 STRM 指向的地址",
                hdrNote = hdrNote,
                hdrPlan = hdrPlan,
                isDiscMainFeature = false
            )
        }

        val video = source.videoStream
        val videoCodec = video?.codec.orEmpty().lowercase()
        val container = source.container.lowercase()
        val defaultAudio = source.audioStreams.firstOrNull { it.isDefault } ?: source.audioStreams.firstOrNull()
        val audioCodec = defaultAudio?.codec.orEmpty().lowercase()

        val videoSupported = videoCodec.isBlank() ||
            caps.videoCodecs.contains(normalizeVideoCodec(videoCodec)) ||
            (hdrPlan.forceHevcBaseLayerMime && caps.videoCodecs.contains("hevc"))
        val containerSupported = container.isBlank() || container.split(",").any { it.trim() in supportedContainers }
        val videoWidth = video?.width ?: 0
        val videoHeight = video?.height ?: 0
        val videoFps = video?.fps ?: 0f
        val resolutionOk = (videoWidth <= 0 || videoWidth <= caps.maxVideoWidth) &&
            (videoHeight <= 0 || videoHeight <= caps.maxVideoHeight)
        val fpsOk = videoFps <= 0f || videoFps <= caps.maxVideoFramerate + 1f
        val effectiveBitrate = source.bitrate.takeIf { it > 0 } ?: (video?.bitrate ?: 0)
        val bitrateOk = effectiveBitrate <= 0 || effectiveBitrate <= caps.maxBitrate
        val hwLimitsOk = resolutionOk && fpsOk && bitrateOk
        val audioSupported = audioCodec.isBlank() || caps.audioCodecs.contains(normalizeAudioCodec(audioCodec))

        // Mature Emby/Jellyfin TV player strategy (DirectPlay-first):
        // On 302 cloud-drive servers (e.g. emby.example.com), forcing server transcode up-front causes
        // heavily compressed blurry video or 0 KB/s HLS stalls, and many TV chips under-report
        // MediaCodecInfo width (e.g. 1920x1088) while still decoding 4K HEVC fine in hardware.
        // Always try DirectPlay first when container & codec are supported (unless user explicitly
        // enabled allowServerTranscodeFallback for out-of-spec media), and auto-fallback to
        // server transcode immediately if MediaCodec actually throws a decode error!
        val allowDirectPlayTry = hwLimitsOk || !settings.allowServerTranscodeFallback
        if (forcedMaxMethod == PlayMethod.DIRECT_PLAY &&
            source.supportsDirectPlay &&
            videoSupported &&
            containerSupported &&
            allowDirectPlayTry &&
            audioSupported
        ) {
            val reasonText = if (hwLimitsOk) {
                "设备硬解规格（${caps.maxVideoWidth}x${caps.maxVideoHeight} · ${caps.maxBitrate / 1_000_000}Mbps）与片源匹配，已启用原画直连"
            } else {
                "原画直连优先（避开网盘服低码率转码，若硬解异常将自动降级）"
            }
            return PlaybackDecision(
                method = PlayMethod.DIRECT_PLAY,
                reason = reasonText,
                hdrNote = hdrNote,
                hdrPlan = hdrPlan
            )
        }

        // If source exceeds real HW decoder limits, prefer server transcode instead of DirectStream
        if (!hwLimitsOk && canServerTranscode) {
            val exceedParts = buildList {
                if (!resolutionOk) add("分辨率 ${videoWidth}x${videoHeight} > ${caps.maxVideoWidth}x${caps.maxVideoHeight}")
                if (!fpsOk) add("帧率 %.1ffps > ${caps.maxVideoFramerate}fps".format(videoFps))
                if (!bitrateOk) add("码率 %.1fMbps > ${caps.maxBitrate / 1_000_000}Mbps".format(effectiveBitrate / 1_000_000f))
            }.joinToString("，")
            return PlaybackDecision(
                method = PlayMethod.TRANSCODE,
                reason = "片源超出本机硬解上限（$exceedParts），已自动切换服务端转码",
                hdrNote = hdrNote,
                hdrPlan = hdrPlan
            )
        }

        if ((forcedMaxMethod == PlayMethod.DIRECT_PLAY || forcedMaxMethod == PlayMethod.DIRECT_STREAM) &&
            source.supportsDirectStream &&
            !source.directStreamUrl.isNullOrBlank() &&
            videoSupported &&
            hwLimitsOk
        ) {
            val reason = when {
                !containerSupported -> "容器（$container）不支持直接解析，切换为直通流封装"
                !audioSupported -> "音频编码（$audioCodec）需重封装/转换，切换为直通流"
                else -> "优先走服务器直通流播放"
            }
            return PlaybackDecision(PlayMethod.DIRECT_STREAM, reason, hdrNote, hdrPlan)
        }

        if (!canServerTranscode) {
            val fallbackMethod = if (!source.directStreamUrl.isNullOrBlank()) PlayMethod.DIRECT_STREAM else PlayMethod.DIRECT_PLAY
            val reason = if (!hwLimitsOk) {
                "片源超出硬解上限且服务器未开放转码，尝试直连本地解码"
            } else {
                "服务器未开放转码，保持直连流本地解码"
            }
            return PlaybackDecision(
                method = fallbackMethod,
                reason = reason,
                hdrNote = hdrNote,
                hdrPlan = hdrPlan,
                isDiscMainFeature = isDisc
            )
        }

        val transcodeReason = when {
            !videoSupported -> "设备不支持 $videoCodec 硬解，转由服务端转码"
            !resolutionOk -> "分辨率超出设备硬解上限（${caps.maxVideoWidth}x${caps.maxVideoHeight}），转由服务端转码"
            !fpsOk -> "帧率超出设备硬解上限（${caps.maxVideoFramerate}fps），转由服务端转码"
            !bitrateOk -> "码率超过设备上限（${caps.maxBitrate / 1_000_000}Mbps），转由服务端转码"
            !audioSupported -> "音频编码（$audioCodec）不支持直通或本地解码，转由服务端转码"
            else -> "服务器要求转码播放"
        }
        return PlaybackDecision(PlayMethod.TRANSCODE, transcodeReason, hdrNote, hdrPlan)
    }

    fun nextFallback(current: PlayMethod): PlayMethod? = when (current) {
        PlayMethod.DIRECT_PLAY -> PlayMethod.DIRECT_STREAM
        PlayMethod.DIRECT_STREAM -> PlayMethod.TRANSCODE
        PlayMethod.TRANSCODE -> null
    }

    private fun normalizeVideoCodec(raw: String): String = when (raw) {
        "avc", "avc1", "x264" -> "h264"
        "h265", "hev1", "hvc1", "x265" -> "hevc"
        "av01" -> "av1"
        else -> raw
    }

    private fun normalizeAudioCodec(raw: String): String = when (raw) {
        "dca", "dts-hd", "dtshd" -> "dts"
        "ec-3", "eac-3" -> "eac3"
        "ac-3" -> "ac3"
        "mp4a" -> "aac"
        else -> raw
    }
}
