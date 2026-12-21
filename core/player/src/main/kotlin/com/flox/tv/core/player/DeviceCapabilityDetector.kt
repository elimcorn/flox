package com.flox.tv.core.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import com.flox.tv.core.data.UserSettings

data class DeviceCaps(
    val videoCodecs: Set<String>,
    val audioCodecs: Set<String>,
    val passthroughAudioCodecs: Set<String>,
    val supportsHdr10: Boolean,
    val supportsHdr10Plus: Boolean,
    val supportsHlg: Boolean,
    val supportsDolbyVision: Boolean,
    val supportsDolbyVisionDualLayer: Boolean = false,
    val supportsDolbyVisionSingleLayer: Boolean = supportsDolbyVision,
    val supportedRefreshRates: List<Float> = listOf(60f),
    val maxBitrate: Long = 120_000_000L,
    val maxVideoWidth: Int = 3840,
    val maxVideoHeight: Int = 2160,
    val maxVideoFramerate: Int = 60,
    val maxHevcLevel: Int = 153,
    val hasSystemSwHevcDecoder: Boolean = false,
    val hasSystemSwH264Decoder: Boolean = false,
    val supportsApi31HdrToneMap: Boolean = true,
    val hevcHwDecoderSummary: String = "未探测到 HEVC 硬解器"
) {
    val summaryLabel: String
        get() {
            val dv = when {
                supportsDolbyVisionDualLayer -> "DV双层(P7/P8/P5)"
                supportsDolbyVision -> "DV单层(P8/P5)"
                else -> "无DV"
            }
            val hdr = buildList {
                if (supportsHdr10Plus) add("HDR10+")
                if (supportsHdr10) add("HDR10")
                if (supportsHlg) add("HLG")
            }.ifEmpty { listOf("SDR") }.joinToString("/")
            val hz = supportedRefreshRates.distinct().sorted().joinToString("/") { "%.0fHz".format(it) }
            return "$dv · $hdr · ${maxVideoWidth}x${maxVideoHeight}@${maxVideoFramerate}fps · ${maxBitrate / 1_000_000}Mbps · $hz"
        }
}

class DeviceCapabilityDetector(private val context: Context) {

    fun detect(settings: UserSettings): DeviceCaps {
        val hwProbe = detectHardwareVideoCodecsAndDvProfiles()
        val videoCodecs = hwProbe.videoCodecs
        val dvDualLayer = hwProbe.dvDualLayer
        val dvSingleLayer = hwProbe.dvSingleLayer
        val passthrough = detectPassthroughCodecs(settings)
        val baseAudio = mutableSetOf("aac", "mp3", "flac", "opus", "vorbis", "pcm", "ac3", "eac3", "dts", "truehd", "mlp", "alac", "pcm_bluray", "pcm_s16le", "pcm_s24le", "dca", "wma")
        baseAudio.addAll(passthrough)

        var hdr10 = false
        var hdr10Plus = false
        var hlg = false
        var displayDolbyVision = false
        var refreshRates = listOf(60f)

        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val types = display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
            hdr10 = types.contains(Display.HdrCapabilities.HDR_TYPE_HDR10)
            hlg = types.contains(Display.HdrCapabilities.HDR_TYPE_HLG)
            displayDolbyVision = types.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                hdr10Plus = types.contains(Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS)
            }
            val modes = runCatching { display.supportedModes.map { it.refreshRate }.distinct().sorted() }
                .getOrNull().orEmpty()
            if (modes.isNotEmpty()) refreshRates = modes
        }

        val effectiveDv = displayDolbyVision && (dvSingleLayer || dvDualLayer || videoCodecs.contains("dvhe"))
        return DeviceCaps(
            videoCodecs = videoCodecs,
            audioCodecs = baseAudio,
            passthroughAudioCodecs = passthrough,
            supportsHdr10 = hdr10,
            supportsHdr10Plus = hdr10Plus,
            supportsHlg = hlg,
            supportsDolbyVision = effectiveDv,
            supportsDolbyVisionDualLayer = effectiveDv && dvDualLayer,
            supportsDolbyVisionSingleLayer = effectiveDv && (dvSingleLayer || !dvDualLayer),
            supportedRefreshRates = refreshRates,
            maxBitrate = hwProbe.maxBitrate,
            maxVideoWidth = hwProbe.maxVideoWidth,
            maxVideoHeight = hwProbe.maxVideoHeight,
            maxVideoFramerate = hwProbe.maxVideoFramerate,
            maxHevcLevel = hwProbe.maxHevcLevel,
            hasSystemSwHevcDecoder = hwProbe.hasSystemSwHevcDecoder,
            hasSystemSwH264Decoder = hwProbe.hasSystemSwH264Decoder,
            supportsApi31HdrToneMap = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            hevcHwDecoderSummary = hwProbe.hevcHwDecoderSummary
        )
    }

    private data class HwVideoProbe(
        val videoCodecs: Set<String>,
        val dvDualLayer: Boolean,
        val dvSingleLayer: Boolean,
        val maxVideoWidth: Int,
        val maxVideoHeight: Int,
        val maxVideoFramerate: Int,
        val maxBitrate: Long,
        val maxHevcLevel: Int,
        val hasSystemSwHevcDecoder: Boolean,
        val hasSystemSwH264Decoder: Boolean,
        val hevcHwDecoderSummary: String
    )

    private data class CodecLimits(
        val maxWidth: Int,
        val maxHeight: Int,
        val maxFps: Int,
        val maxBitrate: Long,
        val maxHevcLevel: Int,
        val summary: String
    )

    private fun detectHardwareVideoCodecsAndDvProfiles(): HwVideoProbe {
        val result = mutableSetOf("h264")
        var dvDualLayer = false
        var dvSingleLayer = false
        var primaryHevcLimits: CodecLimits? = null
        var primaryAvcLimits: CodecLimits? = null
        var dvHwDecoderName: String? = null
        var hasSwHevc = false
        var hasSwH264 = false

        val codecList = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }
            .getOrDefault(emptyArray())
        for (info in codecList) {
            if (info.isEncoder) continue
            val isSoftware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isSoftwareOnly
            } else {
                FloxMediaCodecSelector.isSoftwareDecoderName(info.name)
            }
            for (mime in info.supportedTypes) {
                when (mime.lowercase()) {
                    "video/avc" -> {
                        if (isSoftware) {
                            hasSwH264 = true
                        } else {
                            result.add("h264")
                            if (primaryAvcLimits == null) {
                                primaryAvcLimits = probeVideoCodecLimits(info, mime, isHevc = false)
                            }
                        }
                    }
                    "video/hevc" -> {
                        if (isSoftware) {
                            hasSwHevc = true
                        } else {
                            result.add("hevc")
                            if (primaryHevcLimits == null) {
                                primaryHevcLimits = probeVideoCodecLimits(info, mime, isHevc = true)
                            }
                        }
                    }
                    "video/av01" -> if (!isSoftware) result.add("av1")
                    "video/x-vnd.on2.vp9" -> if (!isSoftware) result.add("vp9")
                    "video/mpeg2" -> if (!isSoftware) result.add("mpeg2video")
                    "video/dolby-vision" -> if (!isSoftware) {
                        result.add("dvhe")
                        if (dvHwDecoderName == null) dvHwDecoderName = info.name
                        val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull()
                        val profiles = caps?.profileLevels?.map { it.profile }.orEmpty()
                        if (profiles.any {
                                it == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtr ||
                                    it == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb
                            }
                        ) {
                            dvDualLayer = true
                        }
                        if (profiles.any {
                                it == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt ||
                                    it == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn ||
                                    it == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvavSe
                            }
                        ) {
                            dvSingleLayer = true
                        }
                    }
                }
            }
        }

        // Use real probed HEVC HW limits (falling back to AVC HW limits, never over-declaring 200Mbps/4K)
        val effectiveLimits = primaryHevcLimits ?: primaryAvcLimits
        val probedWidth = effectiveLimits?.maxWidth ?: 1920
        val probedHeight = effectiveLimits?.maxHeight ?: 1080
        val probedFps = effectiveLimits?.maxFps ?: 60
        val probedBitrate = effectiveLimits?.maxBitrate ?: 40_000_000L
        val probedHevcLevel = primaryHevcLimits?.maxHevcLevel ?: 123

        val hevcSummary = buildString {
            append(primaryHevcLimits?.summary ?: "未探测到 HEVC 硬解器")
            if (dvHwDecoderName != null) {
                val dvTag = when {
                    dvDualLayer -> "DV双层"
                    dvSingleLayer -> "DV单层"
                    else -> "DV"
                }
                append(" | $dvTag($dvHwDecoderName)")
            }
            append(if (hasSwHevc) " | 系统软解:可用" else " | 系统软解:无")
        }
        return HwVideoProbe(
            videoCodecs = result,
            dvDualLayer = dvDualLayer,
            dvSingleLayer = dvSingleLayer,
            maxVideoWidth = probedWidth,
            maxVideoHeight = probedHeight,
            maxVideoFramerate = probedFps,
            maxBitrate = probedBitrate,
            maxHevcLevel = probedHevcLevel,
            hasSystemSwHevcDecoder = hasSwHevc,
            hasSystemSwH264Decoder = hasSwH264,
            hevcHwDecoderSummary = hevcSummary
        )
    }

    private fun probeVideoCodecLimits(info: MediaCodecInfo, mime: String, isHevc: Boolean): CodecLimits {
        val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull()
        val videoCaps = caps?.videoCapabilities
        val maxWidth = (videoCaps?.supportedWidths?.upper ?: 1920).coerceIn(720, 7680)
        val maxHeight = (videoCaps?.supportedHeights?.upper ?: 1080).coerceIn(480, 4320)
        val rawBitrate = videoCaps?.bitrateRange?.upper?.toLong() ?: 0L
        val maxBitrate = if (rawBitrate > 0L) rawBitrate.coerceIn(8_000_000L, 160_000_000L) else 40_000_000L
        val maxFpsAtMaxRes = runCatching {
            videoCaps?.getSupportedFrameRatesFor(maxWidth, maxHeight)?.upper?.toInt()
        }.getOrNull()
        val maxFps = (maxFpsAtMaxRes ?: videoCaps?.supportedFrameRates?.upper?.toInt() ?: 60).coerceIn(24, 120)

        val maxRawLevel = caps?.profileLevels?.maxOfOrNull { it.level } ?: 0
        val hevcNumericLevel = if (isHevc) hevcLevelToEmbyNumeric(maxRawLevel) else 153
        val levelLabel = if (isHevc) hevcLevelToLabel(maxRawLevel) else null

        val profileSet = caps?.profileLevels?.map { it.profile }?.toSet().orEmpty()
        val profileNames = if (isHevc) {
            buildList {
                if (MediaCodecInfo.CodecProfileLevel.HEVCProfileMain in profileSet) add("Main")
                if (MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 in profileSet) add("Main10")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 in profileSet
                ) add("HDR10")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus in profileSet
                ) add("HDR10+")
            }.ifEmpty { listOf("未知Profile") }.joinToString("/")
        } else null

        val summary = listOfNotNull(
            info.name,
            "${maxWidth}x${maxHeight}@${maxFps}fps",
            profileNames,
            levelLabel,
            "最大${maxBitrate / 1_000_000}Mbps"
        ).joinToString(" · ")

        return CodecLimits(
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            maxFps = maxFps,
            maxBitrate = maxBitrate,
            maxHevcLevel = hevcNumericLevel,
            summary = summary
        )
    }

    private fun hevcLevelToLabel(level: Int): String? = when {
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel62 -> "L6.2"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel61 -> "L6.1"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel6 -> "L6.0"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel52 -> "L5.2"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51 -> "L5.1"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel5 -> "L5.0"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel41 -> "L4.1"
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel4 -> "L4.0"
        level > 0 -> "L3.x"
        else -> null
    }

    private fun hevcLevelToEmbyNumeric(level: Int): Int = when {
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel62 -> 186
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel61 -> 183
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel6 -> 180
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel52 -> 156
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51 -> 153
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel5 -> 150
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel41 -> 123
        level >= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel4 -> 120
        else -> 120
    }

    private fun detectPassthroughCodecs(settings: UserSettings): Set<String> {
        if (!settings.audioPassthroughEnabled) return emptySet()
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return emptySet()
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val rawEncodings = mutableSetOf<Int>()
        for (dev in outputs) {
            val isHdmiOrOptical = dev.type == AudioDeviceInfo.TYPE_HDMI ||
                dev.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                dev.type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_HDMI_EARC)
            if (isHdmiOrOptical) {
                rawEncodings.addAll(dev.encodings.toList())
            }
        }

        val supported = mutableSetOf<String>()
        if (settings.passthroughAc3 && rawEncodings.contains(AudioFormat.ENCODING_AC3)) {
            supported.add("ac3")
        }
        if (settings.passthroughEac3 &&
            (rawEncodings.contains(AudioFormat.ENCODING_E_AC3) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && rawEncodings.contains(AudioFormat.ENCODING_E_AC3_JOC)))
        ) {
            supported.add("eac3")
        }
        if (settings.passthroughDts &&
            (rawEncodings.contains(AudioFormat.ENCODING_DTS) || rawEncodings.contains(AudioFormat.ENCODING_DTS_HD))
        ) {
            supported.add("dts")
        }
        if (settings.passthroughTrueHd &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            rawEncodings.contains(AudioFormat.ENCODING_DOLBY_TRUEHD)
        ) {
            supported.add("truehd")
        }
        return supported
    }
}
